package local.pocketchat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure-JVM FZU CAS SSO authentication: password login, off-campus interactive SMS 2FA
 * (with exact {@code Csrf-Key}/{@code Csrf-Value} headers), and 4-format browser Cookie exchange.
 */
final class RollCallAuth {
  private RollCallAuth() {}

  private static final String UA_SSO =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
          + "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
  private static final int TIMEOUT_MS = 25_000;
  private static final int MAX_REDIRECTS = 6;
  private static final int MIN_TOKEN_LEN = 20;
  private static final String SMS_BUSINESS_NO = "0008";
  private static final String[] SESSION_COOKIE_NAMES = {
    "SESSION", "JSESSIONID", "CASTGC", "TGC", "iPlanetDirectoryPro"
  };
  private static final String[] KNOWN_ERRORS = {
    "用户名或密码错误", "账号或密码错误", "密码错误", "用户不存在", "账号不存在",
    "账号已被锁定", "账号已锁定", "验证码错误", "账号未激活"
  };

  static final class SmsSendResult {
    final int intervalSecs;
    final int expireSecs;

    SmsSendResult(int intervalSecs, int expireSecs) {
      this.intervalSecs = intervalSecs;
      this.expireSecs = expireSecs;
    }
  }

  static final class AuthOutcome {
    final String token;
    final PendingSecondAuth pendingSms;

    AuthOutcome(String token, PendingSecondAuth pendingSms) {
      this.token = token;
      this.pendingSms = pendingSms;
    }
  }

  static final class PendingSecondAuth {
    final String loginUrl;
    final String service;
    final Map<String, String> cookies;
    String flowKey;
    String phone;
    String userId;
    String tip;
    final long createdAtMs;
    long lastSendAtMs;
    int intervalSecs = 120;
    int expireSecs = 300;

    PendingSecondAuth(
        String loginUrl,
        String service,
        Map<String, String> cookies,
        String flowKey,
        String phone,
        String userId,
        String tip) {
      this.loginUrl = loginUrl;
      this.service = service;
      this.cookies = cookies;
      this.flowKey = flowKey == null ? "" : flowKey;
      this.phone = phone == null ? "" : phone;
      this.userId = userId == null ? "" : userId;
      this.tip = tip == null ? "" : tip;
      this.createdAtMs = System.currentTimeMillis();
    }

    String phoneMasked() {
      return RollCallModel.maskPhone(phone);
    }

    int resendAfterSecs() {
      if (lastSendAtMs <= 0) return 0;
      long elapsed = (System.currentTimeMillis() - lastSendAtMs) / 1000L;
      return (int) Math.max(0L, intervalSecs - elapsed);
    }

    synchronized SmsSendResult sendCode() throws Exception {
      if (phone.isEmpty()) throw new IOException("该账号未绑定手机号，无法使用短信二次验证");
      String endpoint = siblingOrigin(loginUrl) + "/api/protected/sms/publicNoToken/sendSmsCode";
      JSONObject reqBody = new JSONObject();
      reqBody.put("phone", phone);
      reqBody.put("businessNo", SMS_BUSINESS_NO);
      String raw = postProtectedJson(endpoint, reqBody.toString(), loginUrl, cookies);
      JSONObject env = new JSONObject(raw);
      int code = codeInt(env.opt("code"));
      JSONObject data = env.optJSONObject("data");
      if (code == 200 && data != null && data.optBoolean("result", false)) {
        int iv = data.optInt("sendInterval", 120);
        int ex = data.optInt("expireTime", 300);
        intervalSecs = iv > 0 ? iv : 120;
        expireSecs = ex > 0 ? ex : 300;
        lastSendAtMs = System.currentTimeMillis();
        return new SmsSendResult(intervalSecs, expireSecs);
      }
      int errCode = envelopeErrorCode(env);
      if (errCode == 8000068) {
        int rem = remainingSeconds(env);
        throw new IOException(rem > 0 ? "验证码发送太频繁，请等待 " + rem + " 秒后重试" : "验证码发送太频繁");
      }
      if (errCode == 1320010) throw new IOException("该账号未绑定手机号");
      if (errCode == 1320012) throw new IOException("学校短信发送服务暂时异常（1320012），稍后再试");
      if (errCode == 13001016 || errCode == 60008 || errCode == 10000001) {
        throw new IOException("学校短信通道限流（错误码 " + errCode + "），请稍后再试或直接粘贴 token");
      }
      throw new IOException("发验证码失败（code=" + code + "）：" + RollCallClient.truncate(raw, 160));
    }

    synchronized String verifyCode(String smsCode) throws Exception {
      String code = smsCode == null ? "" : smsCode.trim();
      if (code.isEmpty()) throw new IOException("验证码不能为空");
      String endpoint = siblingOrigin(loginUrl) + "/api/protected/sms/checkTokenResult";
      JSONObject reqBody = new JSONObject();
      reqBody.put("phone", phone);
      reqBody.put("token", code);
      reqBody.put("delete", false);
      String raw = postProtectedJson(endpoint, reqBody.toString(), loginUrl, cookies);
      JSONObject env = new JSONObject(raw);
      int errCode = envelopeErrorCode(env);
      if (errCode == 1320009) throw new IOException("短信验证码不正确或已过期");
      if (errCode == 1320010) throw new IOException("该账号未绑定手机号");
      if (codeInt(env.opt("code")) != 200) {
        throw new IOException("校验验证码失败：" + RollCallClient.truncate(raw, 160));
      }

      String target = loginTarget(loginUrl, service);
      FollowResult ticketAttempt = followForToken("GET", target, null, null, null, cookies);
      if (ticketAttempt.token != null) return ticketAttempt.token;
      adoptIfSecondAuth(ticketAttempt.body);

      List<String> candidates = new ArrayList<>();
      if (!phone.isEmpty()) candidates.add(phone);
      if (!userId.isEmpty() && !userId.equals(phone)) candidates.add(userId);
      String origin = siblingOrigin(loginUrl);
      for (String uname : candidates) {
        if (flowKey.isEmpty()) break;
        String form =
            "type=smsLogin&_eventId=submit&geolocation="
                + "&execution="
                + enc(flowKey)
                + "&username="
                + enc(uname)
                + "&password="
                + enc(code);
        FollowResult res = followForToken("POST", target, form, origin, target, cookies);
        if (res.token != null) return res.token;
        adoptIfSecondAuth(res.body);
      }
      throw new IOException("验证码已校验但换票未成功，请重新发起登录");
    }

    private void adoptIfSecondAuth(String page) {
      SecondAuthInfo sa = secondAuthFrom(page);
      if (sa != null) {
        if (!sa.phoneRaw.isEmpty()) phone = sa.phoneRaw;
        if (!sa.userId.isEmpty()) userId = sa.userId;
        if (!sa.tip.isEmpty()) tip = sa.tip;
        String fk = extractElementText(page, "login-page-flowkey");
        if (fk != null && !fk.isEmpty()) flowKey = fk;
      }
    }
  }

  private static final class SecondAuthInfo {
    final String tip, phoneRaw, userId;

    SecondAuthInfo(String tip, String phoneRaw, String userId) {
      this.tip = tip;
      this.phoneRaw = phoneRaw;
      this.userId = userId;
    }
  }

  private static final class FollowResult {
    final String token;
    final String body;

    FollowResult(String token, String body) {
      this.token = token;
      this.body = body == null ? "" : body;
    }
  }

  static AuthOutcome startSsoLogin(String username, String password) throws Exception {
    return startSsoLoginAt(
        RollCallModel.DEFAULT_SSO_URL, RollCallModel.DEFAULT_SERVICE_URL, username, password);
  }

  static AuthOutcome startSsoLoginAt(
      String ssoBase, String serviceUrl, String username, String password) throws Exception {
    String loginUrl = (ssoBase == null || ssoBase.trim().isEmpty()) ? RollCallModel.DEFAULT_SSO_URL : ssoBase.trim();
    String service = (serviceUrl == null || serviceUrl.trim().isEmpty()) ? RollCallModel.DEFAULT_SERVICE_URL : serviceUrl.trim();
    String user = username == null ? "" : username.trim();
    if (user.isEmpty() || password == null || password.isEmpty()) {
      throw new IOException("SSO 登录需要填写学号与密码");
    }
    Map<String, String> cookies = new LinkedHashMap<>();
    String target = loginTarget(loginUrl, service);
    FollowResult getRes = followForToken("GET", target, null, null, null, cookies);
    if (getRes.token != null) return new AuthOutcome(getRes.token, null);

    SecondAuthInfo preSa = secondAuthFrom(getRes.body);
    if (preSa != null) {
      String fk = extractElementText(getRes.body, "login-page-flowkey");
      return new AuthOutcome(
          null, new PendingSecondAuth(loginUrl, service, cookies, fk, preSa.phoneRaw, preSa.userId, preSa.tip));
    }

    String croypto = extractElementText(getRes.body, "login-croypto");
    String execution = extractElementText(getRes.body, "login-page-flowkey");
    if (croypto == null || execution == null) {
      throw new IOException("登录页缺少 #login-croypto 或 #login-page-flowkey（可能触发风控或页面变化）");
    }
    byte[] key = Base64.getDecoder().decode(croypto.trim());
    String encPwd =
        Base64.getEncoder()
            .encodeToString(
                RollCallCrypto.encryptEcbBlock(key, password.getBytes(StandardCharsets.UTF_8)));

    String form =
        "type=UsernamePassword&_eventId=submit&geolocation="
            + "&execution="
            + enc(execution)
            + "&croypto="
            + enc(croypto)
            + "&username="
            + enc(user)
            + "&password="
            + enc(encPwd);
    String origin = siblingOrigin(loginUrl);
    FollowResult postRes = followForToken("POST", target, form, origin, target, cookies);
    if (postRes.token != null) return new AuthOutcome(postRes.token, null);

    SecondAuthInfo sa = secondAuthFrom(postRes.body);
    if (sa != null) {
      String fk = extractElementText(postRes.body, "login-page-flowkey");
      if (fk == null || fk.isEmpty()) {
        throw new IOException("二次认证页缺少 #login-page-flowkey，无法提交短信验证码");
      }
      return new AuthOutcome(
          null, new PendingSecondAuth(loginUrl, service, cookies, fk, sa.phoneRaw, sa.userId, sa.tip));
    }
    throw new IOException("SSO 登录失败：" + loginErrorHint(postRes.body));
  }

  static String cookieLogin(String rawCookie) throws Exception {
    return cookieLoginAt(RollCallModel.DEFAULT_SSO_URL, RollCallModel.DEFAULT_SERVICE_URL, rawCookie);
  }

  static String cookieLoginAt(String ssoBase, String serviceUrl, String rawCookie) throws Exception {
    String loginUrl = (ssoBase == null || ssoBase.trim().isEmpty()) ? RollCallModel.DEFAULT_SSO_URL : ssoBase.trim();
    String service = (serviceUrl == null || serviceUrl.trim().isEmpty()) ? RollCallModel.DEFAULT_SERVICE_URL : serviceUrl.trim();
    String cookieHeader = parseCookieBundle(rawCookie);
    Map<String, String> cookies = new LinkedHashMap<>();
    for (String pair : cookieHeader.split(";")) {
      int eq = pair.indexOf('=');
      if (eq > 0) cookies.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
    }
    String target = loginTarget(loginUrl, service);
    FollowResult res = followForToken("GET", target, null, null, null, cookies);
    if (res.token != null) return res.token;
    SecondAuthInfo sa = secondAuthFrom(res.body);
    if (sa != null) {
      throw new IOException(
          "校外网络需要短信二次验证（" + RollCallModel.maskPhone(sa.phoneRaw) + "），请使用账号密码+短信验证登录");
    }
    String redirectCode = findRedirectRule(res.body);
    if (redirectCode != null) {
      String redirUrl =
          siblingOrigin(loginUrl)
              + "/clientredirect?client_name="
              + enc(redirectCode)
              + "&service="
              + enc(service);
      FollowResult r2 = followForToken("GET", redirUrl, null, null, null, cookies);
      if (r2.token != null) return r2.token;
    }
    throw new IOException("浏览器 Cookie 已失效或未登录，请重新粘贴有效 Cookie 或改用账密/短信登录");
  }

  /** Normalizes header, {@code cookies.json}, Netscape {@code cookies.txt}, or bare SESSION value. */
  static String parseCookieBundle(String raw) throws IOException {
    String text = raw == null ? "" : raw.trim();
    if (text.isEmpty()) throw new IOException("Cookie 不能为空");
    if (text.length() > 7 && text.substring(0, 7).equalsIgnoreCase("cookie:")) {
      text = text.substring(7).trim();
    }
    List<String[]> pairs = new ArrayList<>();
    if (text.startsWith("[") || text.startsWith("{")) {
      parseCookieJson(text, pairs);
    } else if (looksNetscape(text)) {
      for (String line : text.split("\n")) {
        String l = line.replace("\r", "");
        if (l.startsWith("#HttpOnly_")) l = l.substring("#HttpOnly_".length());
        if (l.trim().isEmpty() || l.startsWith("#")) continue;
        String[] f = l.split("\t", -1);
        if (f.length >= 7) pairs.add(new String[] {f[5].trim(), f[6].trim(), f[0].trim()});
      }
    } else {
      String norm = text.replace('\r', ';').replace('\n', ';');
      for (String item : norm.split(";")) {
        String it = item.trim();
        if (it.isEmpty()) continue;
        int eq = it.indexOf('=');
        if (eq > 0) {
          String k = it.substring(0, eq).trim();
          String v = it.substring(eq + 1).trim();
          if (v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"")) {
            v = v.substring(1, v.length() - 1);
          }
          if (!k.isEmpty() && !v.isEmpty()) pairs.add(new String[] {k, v, ""});
        } else if (pairs.isEmpty() && !it.contains(" ") && it.length() >= 12) {
          pairs.add(new String[] {"SESSION", it, ""});
        }
      }
    }
    pairs.removeIf(p -> p[0].isEmpty() || p[1].isEmpty() || p[1].length() > 2048);
    pairs.sort((a, b) -> {
      int pa = cookiePriority(a[0]);
      int pb = cookiePriority(b[0]);
      if (pa != pb) return Integer.compare(pa, pb);
      int da = a[2].toLowerCase(Locale.ROOT).contains("sso.fzu.edu.cn") ? 0 : 1;
      int db = b[2].toLowerCase(Locale.ROOT).contains("sso.fzu.edu.cn") ? 0 : 1;
      return Integer.compare(da, db);
    });
    Map<String, String> ordered = new LinkedHashMap<>();
    for (String[] p : pairs) ordered.putIfAbsent(p[0], p[1]);
    if (ordered.isEmpty()) throw new IOException("未能从文本中解析出有效 Cookie");
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<String, String> e : ordered.entrySet()) {
      String piece = e.getKey() + "=" + e.getValue();
      if (sb.length() + piece.length() + 2 > 4096 && sb.length() > 0) break;
      if (sb.length() > 0) sb.append("; ");
      sb.append(piece);
    }
    return sb.toString();
  }

  private static void parseCookieJson(String text, List<String[]> out) throws IOException {
    try {
      if (text.startsWith("[")) {
        JSONArray arr = new JSONArray(text);
        for (int i = 0; i < arr.length(); i++) {
          JSONObject o = arr.optJSONObject(i);
          if (o != null) {
            out.add(new String[] {
              o.optString("name", "").trim(),
              o.optString("value", "").trim(),
              o.optString("domain", "").trim()
            });
          }
        }
      } else {
        JSONObject obj = new JSONObject(text);
        JSONArray arr = obj.optJSONArray("cookies");
        if (arr != null) {
          for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) {
              out.add(new String[] {
                o.optString("name", "").trim(),
                o.optString("value", "").trim(),
                o.optString("domain", "").trim()
              });
            }
          }
        } else {
          java.util.Iterator<String> keys = obj.keys();
          while (keys.hasNext()) {
            String k = keys.next();
            out.add(new String[] {k.trim(), obj.optString(k, "").trim(), ""});
          }
        }
      }
    } catch (Exception e) {
      throw new IOException("cookies.json 格式非法: " + e.getMessage());
    }
  }

  private static boolean looksNetscape(String text) {
    for (String line : text.split("\n")) {
      int tabs = 0;
      for (int i = 0; i < line.length(); i++) if (line.charAt(i) == '\t') tabs++;
      if (tabs >= 6) return true;
    }
    return false;
  }

  private static int cookiePriority(String name) {
    for (int i = 0; i < SESSION_COOKIE_NAMES.length; i++) {
      if (SESSION_COOKIE_NAMES[i].equalsIgnoreCase(name)) return i;
    }
    return 99;
  }

  private static FollowResult followForToken(
      String firstMethod,
      String firstUrl,
      String firstForm,
      String origin,
      String referer,
      Map<String, String> cookies)
      throws IOException {
    String curUrl = firstUrl;
    String method = firstMethod;
    String bodyForm = firstForm;
    String orig = origin;
    String ref = referer;

    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      String tok = tokenFromUrl(curUrl);
      if (tok != null) return new FollowResult(tok, "");
      HttpURLConnection conn = null;
      try {
        conn = (HttpURLConnection) new URL(curUrl).openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(TIMEOUT_MS);
        conn.setReadTimeout(TIMEOUT_MS);
        conn.setInstanceFollowRedirects(false);
        conn.setRequestProperty("User-Agent", UA_SSO);
        String cHdr = cookieHeader(cookies);
        if (!cHdr.isEmpty()) conn.setRequestProperty("Cookie", cHdr);
        if (orig != null) {
          conn.setRequestProperty("Origin", orig);
          orig = null;
        }
        if (ref != null) {
          conn.setRequestProperty("Referer", ref);
          ref = null;
        }
        if (bodyForm != null) {
          conn.setDoOutput(true);
          conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
          try (OutputStream os = conn.getOutputStream()) {
            os.write(bodyForm.getBytes(StandardCharsets.UTF_8));
          }
          bodyForm = null;
        }
        int status = conn.getResponseCode();
        ingestCookies(conn, cookies);
        if (status >= 300 && status < 400) {
          String loc = conn.getHeaderField("Location");
          if (loc != null && !loc.trim().isEmpty()) {
            String nextUrl = URI.create(curUrl).resolve(loc.trim()).toString();
            String hopTok = tokenFromUrl(nextUrl);
            if (hopTok != null) return new FollowResult(hopTok, "");
            curUrl = nextUrl;
            method = "GET";
            continue;
          }
        }
        InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = is == null ? "" : RollCallClient.readLimitedUtf8(is);
        return new FollowResult(tokenFromUrl(curUrl), text);
      } finally {
        if (conn != null) conn.disconnect();
      }
    }
    throw new IOException("SSO 重定向超过上限且未获取到 token");
  }

  private static String postProtectedJson(
      String endpoint, String jsonBody, String referer, Map<String, String> cookies)
      throws IOException {
    HttpURLConnection conn = null;
    try {
      String[] csrf = RollCallCrypto.generateCsrfHeaders();
      conn = (HttpURLConnection) new URL(endpoint).openConnection();
      conn.setRequestMethod("POST");
      conn.setConnectTimeout(TIMEOUT_MS);
      conn.setReadTimeout(TIMEOUT_MS);
      conn.setInstanceFollowRedirects(false);
      conn.setDoOutput(true);
      conn.setRequestProperty("Content-Type", "application/json");
      conn.setRequestProperty("User-Agent", UA_SSO);
      conn.setRequestProperty("Referer", referer);
      conn.setRequestProperty("Csrf-Key", csrf[0]);
      conn.setRequestProperty("Csrf-Value", csrf[1]);
      String cHdr = cookieHeader(cookies);
      if (!cHdr.isEmpty()) conn.setRequestProperty("Cookie", cHdr);
      try (OutputStream os = conn.getOutputStream()) {
        os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
      }
      int status = conn.getResponseCode();
      ingestCookies(conn, cookies);
      InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
      String raw = is == null ? "" : RollCallClient.readLimitedUtf8(is);
      if (status == 401 || raw.contains("\"message\":\"Unauthorized\"")) {
        throw new IOException("接口鉴权被拒（HTTP " + status + "）");
      }
      return raw;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  private static void ingestCookies(HttpURLConnection conn, Map<String, String> cookies) {
    Map<String, List<String>> headers = conn.getHeaderFields();
    if (headers == null) return;
    for (Map.Entry<String, List<String>> e : headers.entrySet()) {
      if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
      for (String val : e.getValue()) {
        if (val == null) continue;
        String first = val.split(";", 2)[0];
        int eq = first.indexOf('=');
        if (eq > 0) {
          String k = first.substring(0, eq).trim();
          String v = first.substring(eq + 1).trim();
          if (!k.isEmpty()) {
            if (v.isEmpty()) cookies.remove(k);
            else cookies.put(k, v);
          }
        }
      }
    }
  }

  private static String cookieHeader(Map<String, String> cookies) {
    if (cookies == null || cookies.isEmpty()) return "";
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<String, String> e : cookies.entrySet()) {
      if (sb.length() > 0) sb.append("; ");
      sb.append(e.getKey()).append('=').append(e.getValue());
    }
    return sb.toString();
  }

  static String tokenFromUrl(String raw) {
    if (raw == null) return null;
    for (String marker : new String[] {"?token=", "&token="}) {
      int idx = raw.indexOf(marker);
      if (idx >= 0) {
        int start = idx + marker.length();
        int end = start;
        while (end < raw.length()) {
          char c = raw.charAt(end);
          if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) end++;
          else break;
        }
        if (end - start >= MIN_TOKEN_LEN) return raw.substring(start, end);
      }
    }
    return null;
  }

  static String extractElementText(String html, String id) {
    if (html == null) return null;
    int idx = html.indexOf("id=\"" + id + "\"");
    if (idx < 0) idx = html.indexOf("id='" + id + "'");
    if (idx < 0) return null;
    int gt = html.indexOf('>', idx);
    if (gt < 0) return null;
    int lt = html.indexOf('<', gt + 1);
    if (lt < 0) return null;
    String t = html.substring(gt + 1, lt).trim();
    return t.isEmpty() ? null : t;
  }

  private static SecondAuthInfo secondAuthFrom(String page) {
    String tip = extractElementText(page, "second-auth-tip");
    String flag = extractElementText(page, "sso-second");
    if (!"true".equalsIgnoreCase(flag) && (tip == null || tip.isEmpty())) return null;
    String phone = extractElementText(page, "phone-number");
    String uid = extractElementText(page, "second-auth-user-id");
    return new SecondAuthInfo(
        tip == null ? "" : tip, phone == null ? "" : phone, uid == null ? "" : uid);
  }

  private static String findRedirectRule(String page) {
    if (page == null) return null;
    int pos = 0;
    while ((pos = page.indexOf("class=\"code\"", pos)) >= 0) {
      int gt = page.indexOf('>', pos);
      int end = gt >= 0 ? page.indexOf("</div>", gt + 1) : -1;
      if (gt < 0 || end < 0) break;
      String code = page.substring(gt + 1, end).trim();
      int ir = page.indexOf("class=\"isRedirect\"", end);
      if (ir >= 0 && ir - end < 400) {
        int igt = page.indexOf('>', ir);
        int iend = igt >= 0 ? page.indexOf("</div>", igt + 1) : -1;
        if (igt >= 0 && iend > igt && "true".equalsIgnoreCase(page.substring(igt + 1, iend).trim())) {
          if (!code.isEmpty()) return code;
        }
      }
      pos = end + 6;
    }
    return null;
  }

  private static String loginErrorHint(String body) {
    String msg = extractElementText(body, "login-error-msg");
    if (msg != null) return msg;
    if (extractElementText(body, "captchaId") != null
        || extractElementText(body, "netEaseCaptchaId") != null) {
      return "学校要求图形验证码（连续失败风控），请稍后重试或粘贴 Cookie / 晚点名 token";
    }
    for (String phrase : KNOWN_ERRORS) {
      if (body.contains(phrase)) return phrase;
    }
    String code = extractElementText(body, "login-error-code");
    if (code != null) return "统一身份认证返回错误码 " + code;
    return "未获取到 token（" + RollCallClient.htmlSummary(body) + "）";
  }

  private static String siblingOrigin(String rawUrl) throws IOException {
    try {
      URI u = URI.create(rawUrl);
      String host = u.getHost();
      if (host == null) throw new IOException("SSO URL 缺少主机名");
      return u.getPort() > 0 ? u.getScheme() + "://" + host + ":" + u.getPort() : u.getScheme() + "://" + host;
    } catch (Exception e) {
      throw new IOException("解析 SSO Origin 失败: " + e.getMessage());
    }
  }

  private static String loginTarget(String loginUrl, String service) {
    return loginUrl + (loginUrl.contains("?") ? "&" : "?") + "service=" + enc(service);
  }

  private static String enc(String s) {
    try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
  }

  private static int codeInt(Object v) {
    if (v instanceof Number) return ((Number) v).intValue();
    if (v instanceof String) {
      try { return Integer.parseInt(((String) v).trim()); } catch (NumberFormatException ignored) {}
    }
    return -1;
  }

  private static int envelopeErrorCode(JSONObject env) {
    JSONObject data = env.optJSONObject("data");
    if (data != null && data.optInt("errorCode", 0) != 0) return data.optInt("errorCode", 0);
    String msg = env.optString("message", "").trim();
    try { return Integer.parseInt(msg); } catch (NumberFormatException ignored) { return 0; }
  }

  private static int remainingSeconds(JSONObject env) {
    JSONObject data = env.optJSONObject("data");
    if (data == null) return 0;
    try {
      return new JSONObject(data.optString("errorMessage", "")).optInt("remaining", 0);
    } catch (Exception ignored) {
      return 0;
    }
  }
}
