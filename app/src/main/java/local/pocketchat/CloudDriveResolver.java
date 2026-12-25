package local.pocketchat;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Clean-room GPL-3.0 native cloud-drive share link parser & resolver.
 * Pure JVM (zero Android SDK dependency) so host tests verify extraction & parsing directly.
 */
final class CloudDriveResolver {
  enum Provider {
    LANZOU("蓝奏云", "Lanzou", "https://pc.woozooo.com/"),
    PAN123("123云盘", "123Pan", "https://www.123pan.com/"),
    QUARK("夸克网盘", "Quark Drive", "https://pan.quark.cn/"),
    UC("UC网盘", "UC Drive", "https://drive.uc.cn/"),
    BAIDU("百度网盘", "Baidu Netdisk", "https://pan.baidu.com/"),
    ALIYUN("阿里云盘", "Aliyun Drive", "https://www.alipan.com/"),
    CLOUD189("天翼云盘", "Cloud 189", "https://cloud.189.cn/"),
    XUNLEI("迅雷云盘", "Xunlei Drive", "https://pan.xunlei.com/"),
    DIRECT("通用直链", "Direct HTTP", ""),
    UNKNOWN("未知链接", "Unknown", "");

    final String labelZh;
    final String labelEn;
    final String loginUrl;

    Provider(String labelZh, String labelEn, String loginUrl) {
      this.labelZh = labelZh;
      this.labelEn = labelEn;
      this.loginUrl = loginUrl;
    }

    String label(boolean english) {
      return english ? labelEn : labelZh;
    }
  }

  interface HttpClient {
    HttpResponse get(String url, Map<String, String> headers) throws IOException;
    HttpResponse postForm(String url, Map<String, String> headers, String formBody) throws IOException;
    HttpResponse headOrProbe(String url, Map<String, String> headers) throws IOException;
  }

  static final class HttpResponse {
    final int status;
    final String finalUrl;
    final String contentType;
    final String contentDisposition;
    final long contentLength;
    final String body;

    HttpResponse(int status, String finalUrl, String contentType, String contentDisposition, long contentLength, String body) {
      this.status = status;
      this.finalUrl = finalUrl == null ? "" : finalUrl;
      this.contentType = contentType == null ? "" : contentType;
      this.contentDisposition = contentDisposition == null ? "" : contentDisposition;
      this.contentLength = contentLength;
      this.body = body == null ? "" : body;
    }
  }

  static final class ShareInput {
    final Provider provider;
    final String url;
    final String password;
    final String shareKey;
    final String rawText;

    ShareInput(Provider provider, String url, String password, String shareKey, String rawText) {
      this.provider = provider;
      this.url = url;
      this.password = password == null ? "" : password;
      this.shareKey = shareKey == null ? "" : shareKey;
      this.rawText = rawText == null ? "" : rawText;
    }
  }

  static final class FileItem {
    final String id;
    final String name;
    final long sizeBytes;
    final String sizeLabel;
    final String mime;
    final String downloadUrl;
    final String referer;
    final String userAgent;
    final boolean requiresWebFallback;
    final String extraNote;

    FileItem(
        String id,
        String name,
        long sizeBytes,
        String sizeLabel,
        String mime,
        String downloadUrl,
        String referer,
        String userAgent,
        boolean requiresWebFallback,
        String extraNote) {
      this.id = id;
      this.name = name;
      this.sizeBytes = sizeBytes;
      this.sizeLabel = sizeLabel == null ? "" : sizeLabel;
      this.mime = mime == null ? DownloadFileFormat.GENERIC : mime;
      this.downloadUrl = downloadUrl == null ? "" : downloadUrl;
      this.referer = referer == null ? "" : referer;
      this.userAgent = userAgent == null ? "" : userAgent;
      this.requiresWebFallback = requiresWebFallback;
      this.extraNote = extraNote == null ? "" : extraNote;
    }
  }

  static final class ResolveResult {
    final Provider provider;
    final String shareTitle;
    final String shareUrl;
    final String loginUrl;
    final String notice;
    final boolean requiresAuth;
    final List<FileItem> files;

    ResolveResult(
        Provider provider,
        String shareTitle,
        String shareUrl,
        String loginUrl,
        String notice,
        boolean requiresAuth,
        List<FileItem> files) {
      this.provider = provider;
      this.shareTitle = shareTitle == null ? "" : shareTitle;
      this.shareUrl = shareUrl == null ? "" : shareUrl;
      this.loginUrl = loginUrl == null ? "" : loginUrl;
      this.notice = notice == null ? "" : notice;
      this.requiresAuth = requiresAuth;
      this.files = Collections.unmodifiableList(files);
    }
  }

  private static final Pattern URL_PATTERN =
      Pattern.compile("https?://[^\\s\\u3000\"'<>\\]\\)）】，。；;！!]+", Pattern.CASE_INSENSITIVE);
  private static final Pattern PWD_QUERY_PATTERN =
      Pattern.compile("[?&](?:pwd|pass|password|code|surl_pwd)=([A-Za-z0-9]{4,8})", Pattern.CASE_INSENSITIVE);
  private static final Pattern PWD_TEXT_PATTERN =
      Pattern.compile("(?:提取码|密码|访问码|口令|pwd|pass|code)\\s*[:：=]?\\s*([A-Za-z0-9]{4,8})", Pattern.CASE_INSENSITIVE);
  private static final Pattern HTML_TITLE_PATTERN =
      Pattern.compile("<title[^>]*>([^<]{1,180})</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

  private CloudDriveResolver() {}

  /** Detects whether clipboard text looks like a cloud-drive share link. */
  static boolean looksLikeCloudShare(String rawText) {
    ShareInput input = extractShare(rawText, "");
    return input != null && input.provider != Provider.UNKNOWN && input.provider != Provider.DIRECT;
  }

  /** Extracts clean URL, 4-8 char password, shareKey, and provider from arbitrary share copy text. */
  static ShareInput extractShare(String rawText, String explicitPassword) {
    if (rawText == null || rawText.trim().isEmpty()) return null;
    Matcher m = URL_PATTERN.matcher(rawText);
    String foundUrl = null;
    while (m.find()) {
      String candidate = trimTrailingPunctuation(m.group());
      if (BrowserAddressPolicy.allowed(candidate)) {
        foundUrl = BrowserAddressPolicy.normalizeInput(candidate);
        break;
      }
    }
    if (foundUrl == null) {
      String trimmed = rawText.trim();
      if (!trimmed.contains(" ") && trimmed.contains(".") && !trimmed.contains("://")) {
        String withScheme = "https://" + trimmed;
        if (BrowserAddressPolicy.allowed(withScheme)) {
          foundUrl = BrowserAddressPolicy.normalizeInput(withScheme);
        }
      }
    }
    if (foundUrl == null) return null;

    String pwd = explicitPassword == null ? "" : explicitPassword.trim();
    if (pwd.isEmpty()) {
      Matcher qm = PWD_QUERY_PATTERN.matcher(foundUrl);
      if (qm.find()) {
        pwd = qm.group(1);
      } else {
        Matcher tm = PWD_TEXT_PATTERN.matcher(rawText);
        if (tm.find()) pwd = tm.group(1);
      }
    }
    Provider provider = classifyHost(foundUrl);
    String shareKey = extractShareKey(provider, foundUrl);
    return new ShareInput(provider, foundUrl, pwd, shareKey, rawText);
  }

  static Provider classifyHost(String url) {
    try {
      String host = new URI(url).getHost();
      if (host == null) return Provider.UNKNOWN;
      String h = host.toLowerCase(Locale.ROOT);
      if (h.contains("lanzou") || h.endsWith("lanzn.com") || h.endsWith("woozooo.com")) return Provider.LANZOU;
      if (h.endsWith("123pan.com") || h.endsWith("123pan.cn") || h.endsWith("123684.com")
          || h.endsWith("123685.com") || h.endsWith("123865.com") || h.endsWith("123912.com")
          || h.endsWith("123592.com")) {
        return Provider.PAN123;
      }
      if (h.endsWith("pan.quark.cn")) return Provider.QUARK;
      if (h.endsWith("drive.uc.cn")) return Provider.UC;
      if (h.endsWith("pan.baidu.com") || h.endsWith("yun.baidu.com")) return Provider.BAIDU;
      if (h.endsWith("alipan.com") || h.endsWith("aliyundrive.com")) return Provider.ALIYUN;
      if (h.endsWith("cloud.189.cn")) return Provider.CLOUD189;
      if (h.endsWith("pan.xunlei.com")) return Provider.XUNLEI;
      return Provider.DIRECT;
    } catch (Exception ignored) {
      return Provider.UNKNOWN;
    }
  }

  static String extractShareKey(Provider provider, String url) {
    try {
      String path = new URI(url).getPath();
      if (path == null) return "";
      String clean = path.replaceAll("/+$", "");
      if (provider == Provider.PAN123 || provider == Provider.QUARK || provider == Provider.UC
          || provider == Provider.BAIDU || provider == Provider.ALIYUN || provider == Provider.XUNLEI) {
        Matcher m = Pattern.compile("/s/([A-Za-z0-9_-]+)").matcher(clean);
        if (m.find()) return m.group(1);
      }
      if (provider == Provider.CLOUD189) {
        Matcher m = Pattern.compile("/t/([A-Za-z0-9_-]+)").matcher(clean);
        if (m.find()) return m.group(1);
      }
      int slash = clean.lastIndexOf('/');
      return slash >= 0 ? clean.substring(slash + 1) : clean;
    } catch (Exception ignored) {
      return "";
    }
  }

  /** Resolves a share link into concrete downloadable files or an honest auth/web guidance result. */
  static ResolveResult resolve(
      ShareInput input,
      String userAgent,
      String cookie,
      HttpClient http) throws IOException {
    if (input == null || input.url == null || input.url.isEmpty()) {
      throw new IOException("请先粘贴有效的网盘分享链接或 HTTP 下载地址");
    }
    String ua = (userAgent == null || userAgent.trim().isEmpty())
        ? "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
        : userAgent.trim();
    switch (input.provider) {
      case LANZOU:
        return resolveLanzou(input, ua, cookie, http);
      case PAN123:
        return resolve123Pan(input, ua, cookie, http);
      case QUARK:
      case UC:
      case BAIDU:
      case ALIYUN:
      case CLOUD189:
      case XUNLEI:
        return resolveAuthDrive(input, ua, cookie, http);
      case DIRECT:
        return resolveDirect(input, ua, cookie, http);
      default:
        throw new IOException("无法识别该链接，请检查是否包含完整的 http:// 或 https:// 地址");
    }
  }

  // ============================================================================
  // Lanzou clean-room public single-file & folder parser
  // ============================================================================

  static ResolveResult resolveLanzou(ShareInput input, String ua, String cookie, HttpClient http) throws IOException {
    Map<String, String> headers = baseHeaders(ua, input.url, cookie);
    HttpResponse page = http.get(input.url, headers);
    if (page.status < 200 || page.status >= 400) {
      throw new IOException("蓝奏云页面访问失败（HTTP " + page.status + "）");
    }
    String baseUrl = page.finalUrl.isEmpty() ? input.url : page.finalUrl;
    String html = page.body;
    String origin = originOf(baseUrl);
    String title = extractHtmlTitle(html).replace(" - 蓝奏云", "").trim();

    // 1. Folder page check (contains filemoreajax.php)
    if (html.contains("filemoreajax.php")) {
      Map<String, String> params = extractLanzouFolderParams(html, input.password);
      if (!params.isEmpty()) {
        String apiUrl = origin + "/filemoreajax.php";
        HttpResponse ajax = http.postForm(apiUrl, ajaxHeaders(ua, baseUrl, cookie), encodeForm(params));
        List<FileItem> folderItems = parseLanzouFolderAjax(ajax.body, origin, ua);
        if (!folderItems.isEmpty()) {
          // Resolve first 6 direct download links if concise, or leave per-file share URLs resolvable on download
          return new ResolveResult(
              Provider.LANZOU,
              title.isEmpty() ? "蓝奏云分享文件夹" : title,
              baseUrl,
              Provider.LANZOU.loginUrl,
              "已解析出 " + folderItems.size() + " 个蓝奏云文件，勾选后可加入下载中心。",
              false,
              folderItems);
        }
      }
    }

    // 2. Single file page: may embed an iframe (/fn?...) or direct ajaxm.php sign
    String workHtml = html;
    String referer = baseUrl;
    String iframeSrc = extractLanzouIframeSrc(html);
    if (!iframeSrc.isEmpty()) {
      String iframeUrl = resolveRelativeUrl(baseUrl, iframeSrc);
      HttpResponse iframeResp = http.get(iframeUrl, baseHeaders(ua, baseUrl, cookie));
      if (iframeResp.status >= 200 && iframeResp.status < 300) {
        workHtml = iframeResp.body;
        referer = iframeUrl;
      }
    }

    String sign = extractLanzouSign(workHtml);
    if (sign.isEmpty()) {
      String errHint = html.contains("passwddiv") && input.password.isEmpty()
          ? "该蓝奏云分享需要提取码，请在上方填写提取码后重试。"
          : "未能提取到蓝奏云下载签名，页面可能触发了人机验证或链接已失效，可尝试在环境中打开网页下载。";
      return new ResolveResult(
          Provider.LANZOU,
          title.isEmpty() ? "蓝奏云分享" : title,
          baseUrl,
          Provider.LANZOU.loginUrl,
          errHint,
          true,
          Collections.emptyList());
    }

    String ajaxPath = extractLanzouAjaxPath(workHtml);
    String ajaxUrl = resolveRelativeUrl(referer, ajaxPath.isEmpty() ? "/ajaxm.php" : ajaxPath);
    Map<String, String> form = new LinkedHashMap<>();
    form.put("action", "downprocess");
    form.put("sign", sign);
    if (!input.password.isEmpty()) form.put("p", input.password);
    form.put("kd", "1");
    HttpResponse ajax = http.postForm(ajaxUrl, ajaxHeaders(ua, referer, cookie), encodeForm(form));
    FileItem single = parseLanzouFileAjax(ajax.body, title, extractLanzouSizeLabel(html), referer, ua);
    if (single != null) {
      return new ResolveResult(
          Provider.LANZOU,
          single.name,
          baseUrl,
          Provider.LANZOU.loginUrl,
          "已获取蓝奏云直链，可直接下载至下载中心。",
          false,
          Collections.singletonList(single));
    }

    return new ResolveResult(
        Provider.LANZOU,
        title.isEmpty() ? "蓝奏云分享" : title,
        baseUrl,
        Provider.LANZOU.loginUrl,
        input.password.isEmpty() ? "蓝奏云未返回直链（可能需要提取码或验证码），建议在环境中打开原网页。" : "蓝奏云提取码可能不正确或链接已失效。",
        true,
        Collections.emptyList());
  }

  static String extractLanzouIframeSrc(String html) {
    if (html == null) return "";
    Matcher m = Pattern.compile("<iframe[^>]+src=[\"']([^\"']*/fn\\?[^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
    if (m.find()) return m.group(1);
    Matcher m2 = Pattern.compile("class=[\"']ifr2[\"'][^>]+src=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(html);
    return m2.find() ? m2.group(1) : "";
  }

  static String extractLanzouSign(String html) {
    if (html == null) return "";
    // Remove single-line JS comments first so commented-out decoy signs are skipped
    String stripped = html.replaceAll("(?m)^\\s*//.*$", "");
    for (String pat : new String[] {
        "['\"]sign['\"]\\s*:\\s*['\"]([A-Za-z0-9_+/=-]{20,})['\"]",
        "var\\s+skdkvip\\s*=\\s*['\"]([A-Za-z0-9_+/=-]{20,})['\"]",
        "var\\s+wp_sign\\s*=\\s*['\"]([A-Za-z0-9_+/=-]{20,})['\"]",
        "var\\s+ajaxdata\\s*=\\s*['\"]([A-Za-z0-9_+/=-]{20,})['\"]"
    }) {
      Matcher m = Pattern.compile(pat).matcher(stripped);
      if (m.find()) return m.group(1);
    }
    return "";
  }

  static String extractLanzouAjaxPath(String html) {
    if (html == null) return "";
    Matcher m = Pattern.compile("url\\s*:\\s*['\"](/ajaxm\\.php[^'\"]*)['\"]").matcher(html);
    return m.find() ? m.group(1) : "";
  }

  static String extractLanzouSizeLabel(String html) {
    if (html == null) return "";
    Matcher m = Pattern.compile("文件大小[：:]\\s*</span>\\s*([^<]{1,24})<", Pattern.CASE_INSENSITIVE).matcher(html);
    if (m.find()) return m.group(1).trim();
    Matcher m2 = Pattern.compile("([0-9]+(?:\\.[0-9]+)?\\s*[KMG]B)", Pattern.CASE_INSENSITIVE).matcher(html);
    return m2.find() ? m2.group(1).trim() : "";
  }

  static Map<String, String> extractLanzouFolderParams(String html, String pwd) {
    Map<String, String> out = new LinkedHashMap<>();
    if (html == null) return out;
    String lx = firstGroup(html, "'lx'\\s*:\\s*(\\d+)");
    String fid = firstGroup(html, "'fid'\\s*:\\s*(\\d+)");
    String uid = firstGroup(html, "'uid'\\s*:\\s*'([^']+)'");
    String tVar = firstGroup(html, "'t'\\s*:\\s*([A-Za-z0-9_]+)");
    String kVar = firstGroup(html, "'k'\\s*:\\s*([A-Za-z0-9_]+)");
    String tVal = tVar.isEmpty() ? "" : firstGroup(html, "var\\s+" + Pattern.quote(tVar) + "\\s*=\\s*'([^']+)'");
    String kVal = kVar.isEmpty() ? "" : firstGroup(html, "var\\s+" + Pattern.quote(kVar) + "\\s*=\\s*'([^']+)'");
    if (fid.isEmpty() || uid.isEmpty()) return out;
    out.put("lx", lx.isEmpty() ? "2" : lx);
    out.put("fid", fid);
    out.put("uid", uid);
    out.put("pg", "1");
    out.put("rep", "0");
    if (!tVal.isEmpty()) out.put("t", tVal);
    if (!kVal.isEmpty()) out.put("k", kVal);
    out.put("up", "1");
    out.put("ls", "1");
    out.put("pwd", pwd == null ? "" : pwd);
    return out;
  }

  static FileItem parseLanzouFileAjax(String jsonText, String fallbackName, String sizeLabel, String referer, String ua) {
    JSONObject obj = J.parse(jsonText);
    if (obj.optInt("zt", 0) != 1) return null;
    String dom = obj.optString("dom", "").trim();
    String urlPart = obj.optString("url", "").trim();
    if (dom.isEmpty() || urlPart.isEmpty()) return null;
    String direct = dom.replaceAll("/+$", "") + "/file/" + urlPart.replaceAll("^/+", "");
    if (!BrowserAddressPolicy.allowed(direct)) return null;
    String name = obj.optString("inf", "").trim();
    if (name.isEmpty() || "0".equals(name) || "1".equals(name)) {
      name = fallbackName == null || fallbackName.isEmpty() ? "lanzou-file" : fallbackName;
    }
    name = DownloadFileFormat.safeName(name);
    String mime = DownloadFileFormat.mimeForName(name, DownloadFileFormat.GENERIC, ext -> "");
    return new FileItem(Sha256.hash(direct).substring(0, 12), name, -1L, sizeLabel, mime, direct, referer, ua, false, "");
  }

  static List<FileItem> parseLanzouFolderAjax(String jsonText, String origin, String ua) {
    JSONObject obj = J.parse(jsonText);
    if (obj.optInt("zt", 0) != 1) return Collections.emptyList();
    JSONArray arr = obj.optJSONArray("text");
    if (arr == null) return Collections.emptyList();
    List<FileItem> items = new ArrayList<>();
    for (int i = 0; i < arr.length(); i++) {
      JSONObject row = arr.optJSONObject(i);
      if (row == null) continue;
      String id = row.optString("id", "").trim();
      String name = DownloadFileFormat.safeName(row.optString("name_all", ""));
      String sizeLabel = row.optString("size", "").trim();
      if (id.isEmpty() || name.isEmpty()) continue;
      String itemPage = origin + "/" + id;
      String mime = DownloadFileFormat.mimeForName(name, DownloadFileFormat.GENERIC, ext -> "");
      items.add(new FileItem(id, name, -1L, sizeLabel, mime, itemPage, origin + "/", ua, false, "lanzou_item"));
    }
    return items;
  }

  // ============================================================================
  // 123Pan clean-room public share API parser
  // ============================================================================

  static ResolveResult resolve123Pan(ShareInput input, String ua, String cookie, HttpClient http) throws IOException {
    if (input.shareKey.isEmpty()) {
      throw new IOException("未能识别 123云盘分享码，请检查链接格式");
    }
    String api = "https://www.123pan.com/b/api/share/get?limit=100&next=1&orderBy=file_name&orderDirection=asc"
        + "&shareKey=" + urlEncode(input.shareKey)
        + "&SharePwd=" + urlEncode(input.password)
        + "&ParentFileId=0&Page=1";
    Map<String, String> headers = baseHeaders(ua, input.url, cookie);
    headers.put("Accept", "application/json, text/plain, */*");
    headers.put("platform", "web");
    headers.put("app-version", "3");
    HttpResponse resp = http.get(api, headers);
    if (resp.status < 200 || resp.status >= 400) {
      throw new IOException("123云盘公开分享接口返回异常（HTTP " + resp.status + "）");
    }
    List<FileItem> items = parse123PanShareList(resp.body, input.url, ua);
    if (items.isEmpty()) {
      JSONObject obj = J.parse(resp.body);
      String msg = obj.optString("message", "").trim();
      if (msg.isEmpty()) msg = input.password.isEmpty() ? "该 123云盘链接可能需要提取码或已失效。" : "未解析到可下载文件，请核对提取码或改用网页打开。";
      return new ResolveResult(Provider.PAN123, "123云盘分享", input.url, Provider.PAN123.loginUrl, msg, true, Collections.emptyList());
    }
    return new ResolveResult(
        Provider.PAN123,
        items.size() == 1 ? items.get(0).name : "123云盘分享（" + items.size() + " 项）",
        input.url,
        Provider.PAN123.loginUrl,
        "已通过 123云盘公开接口解析出 " + items.size() + " 个文件。",
        false,
        items);
  }

  static List<FileItem> parse123PanShareList(String jsonText, String referer, String ua) {
    JSONObject root = J.parse(jsonText);
    if (root.optInt("code", -1) != 0) return Collections.emptyList();
    JSONObject data = root.optJSONObject("data");
    if (data == null) return Collections.emptyList();
    JSONArray list = data.optJSONArray("InfoList");
    if (list == null) return Collections.emptyList();
    List<FileItem> out = new ArrayList<>();
    for (int i = 0; i < list.length(); i++) {
      JSONObject row = list.optJSONObject(i);
      if (row == null) continue;
      // Type == 1 is folder, Type == 0 is file
      if (row.optInt("Type", 0) != 0) continue;
      String fileId = String.valueOf(row.optLong("FileId", i));
      String name = DownloadFileFormat.safeName(row.optString("FileName", "file"));
      long size = row.optLong("Size", -1L);
      String dlUrl = row.optString("DownloadUrl", "").trim();
      if (!dlUrl.isEmpty() && !BrowserAddressPolicy.allowed(dlUrl)) dlUrl = "";
      String mime = DownloadFileFormat.mimeForName(name, DownloadFileFormat.GENERIC, ext -> "");
      String meta = row.optString("S3KeyFlag", "") + "|" + row.optString("Etag", "") + "|" + size;
      out.add(new FileItem(
          fileId,
          name,
          size,
          size >= 0 ? PluginManifest.formatBytes(size) : "",
          mime,
          dlUrl,
          referer,
          ua,
          dlUrl.isEmpty(),
          dlUrl.isEmpty() ? "pan123_info:" + meta : ""));
    }
    return out;
  }

  static String parse123PanDownloadUrl(String jsonText) {
    JSONObject root = J.parse(jsonText);
    if (root.optInt("code", -1) != 0) return "";
    JSONObject data = root.optJSONObject("data");
    if (data == null) return "";
    String url = data.optString("DownloadURL", data.optString("DownloadUrl", "")).trim();
    return BrowserAddressPolicy.allowed(url) ? url : "";
  }

  // ============================================================================
  // Auth-gated Drives (Quark / UC / Baidu / Aliyun / 189 / Xunlei) — Honest UX
  // ============================================================================

  static ResolveResult resolveAuthDrive(ShareInput input, String ua, String cookie, HttpClient http) {
    String title = input.provider.labelZh + "分享";
    try {
      HttpResponse resp = http.get(input.url, baseHeaders(ua, input.url, cookie));
      String extracted = extractHtmlTitle(resp.body);
      if (!extracted.isEmpty()) title = extracted;
    } catch (IOException ignored) {}

    String pwdTip = input.password.isEmpty() ? "" : "（已自动提取提取码：" + input.password + "）";
    String notice = input.provider.labelZh + "要求登录个人账号并校验网页会话后才发放高速直链" + pwdTip
        + "。PocketChat 不会伪造破解或绕过官方鉴权，请点击下方「在环境中打开网页下载」，使用所选环境的已登录状态直接下载并自动归入下载中心。";
    return new ResolveResult(
        input.provider,
        title,
        input.url,
        input.provider.loginUrl,
        notice,
        true,
        Collections.emptyList());
  }

  // ============================================================================
  // Direct HTTP/HTTPS Probe
  // ============================================================================

  private static final Pattern GITHUB_RELEASE_PATTERN =
      Pattern.compile("^https?://github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)/releases/tag/([^/?#]+)", Pattern.CASE_INSENSITIVE);

  static List<String> extractAllUrls(String rawText) {
    List<String> out = new ArrayList<>();
    if (rawText == null || rawText.trim().isEmpty()) return out;
    Matcher m = URL_PATTERN.matcher(rawText);
    while (m.find() && out.size() < 10) {
      String candidate = trimTrailingPunctuation(m.group());
      if (BrowserAddressPolicy.allowed(candidate)) {
        String normalized = BrowserAddressPolicy.normalizeInput(candidate);
        if (!out.contains(normalized)) out.add(normalized);
      }
    }
    return out;
  }

  static List<FileItem> parseGitHubReleaseAssets(String jsonText, String referer, String ua) {
    JSONObject root = J.parse(jsonText);
    JSONArray assets = root.optJSONArray("assets");
    if (assets == null) return Collections.emptyList();
    List<FileItem> out = new ArrayList<>();
    for (int i = 0; i < assets.length(); i++) {
      JSONObject a = assets.optJSONObject(i);
      if (a == null) continue;
      String name = DownloadFileFormat.safeName(a.optString("name", "asset"));
      String dlUrl = a.optString("browser_download_url", "").trim();
      long size = a.optLong("size", -1L);
      String mime = DownloadFileFormat.mimeForName(name, a.optString("content_type", ""), ext -> "");
      if (dlUrl.isEmpty() || !BrowserAddressPolicy.allowed(dlUrl)) continue;
      out.add(new FileItem(
          String.valueOf(a.optLong("id", i + 1)),
          name,
          size,
          size >= 0 ? PluginManifest.formatBytes(size) : "",
          mime,
          dlUrl,
          referer,
          ua,
          false,
          ""));
    }
    return out;
  }

  static ResolveResult resolveDirect(ShareInput input, String ua, String cookie, HttpClient http) throws IOException {
    // 1. GitHub Releases page -> resolve full multi-file asset list cleanly via public GitHub API
    Matcher gh = GITHUB_RELEASE_PATTERN.matcher(input.url);
    if (gh.find()) {
      String apiUrl = "https://api.github.com/repos/" + gh.group(1) + "/" + gh.group(2)
          + "/releases/tags/" + urlEncode(gh.group(3));
      Map<String, String> h = baseHeaders(ua, input.url, cookie);
      h.put("Accept", "application/vnd.github+json");
      HttpResponse resp = http.get(apiUrl, h);
      if (resp.status >= 200 && resp.status < 300) {
        List<FileItem> assets = parseGitHubReleaseAssets(resp.body, input.url, ua);
        if (!assets.isEmpty()) {
          String relTitle = J.parse(resp.body).optString("name", gh.group(2) + " " + gh.group(3)).trim();
          return new ResolveResult(
              Provider.DIRECT,
              relTitle.isEmpty() ? "GitHub Release" : relTitle,
              input.url,
              "",
              "已解析出 " + assets.size() + " 个发布附件，勾选后可批量加入下载中心。",
              false,
              assets);
        }
      }
    }

    // 2. Multi-URL batch paste -> probe every public HTTP/HTTPS link into a selectable list
    List<String> allUrls = extractAllUrls(input.rawText);
    if (allUrls.size() > 1) {
      List<FileItem> batch = new ArrayList<>();
      for (int i = 0; i < allUrls.size(); i++) {
        String u = allUrls.get(i);
        try {
          HttpResponse head = http.headOrProbe(u, baseHeaders(ua, u, cookie));
          if (head.status >= 200 && head.status < 400) {
            String finalUrl = head.finalUrl.isEmpty() ? u : head.finalUrl;
            String dispName = DownloadFileFormat.dispositionName(head.contentDisposition);
            String name = !dispName.isEmpty() ? dispName : guessFileNameFromUrl(finalUrl, head.contentType);
            String mime = DownloadFileFormat.mimeForName(name, head.contentType, ext -> "");
            batch.add(new FileItem(
                Sha256.hash(finalUrl + "#" + i).substring(0, 12),
                name,
                head.contentLength,
                head.contentLength > 0 ? PluginManifest.formatBytes(head.contentLength) : "",
                mime,
                finalUrl,
                finalUrl,
                ua,
                false,
                ""));
          }
        } catch (IOException ignored) {}
      }
      if (!batch.isEmpty()) {
        return new ResolveResult(
            Provider.DIRECT,
            "批量直链（" + batch.size() + " 项）",
            input.url,
            "",
            "已批量探测到 " + batch.size() + " 个可下载文件，勾选后可一键加入下载中心。",
            false,
            batch);
      }
    }

    // 3. Single direct HTTP/HTTPS link probe
    HttpResponse head = http.headOrProbe(input.url, baseHeaders(ua, input.url, cookie));
    if (head.status < 200 || head.status >= 400) {
      throw new IOException("直链探测失败（HTTP " + head.status + "）");
    }
    String finalUrl = head.finalUrl.isEmpty() ? input.url : head.finalUrl;
    String dispName = DownloadFileFormat.dispositionName(head.contentDisposition);
    String name = !dispName.isEmpty() ? dispName : guessFileNameFromUrl(finalUrl, head.contentType);
    String mime = DownloadFileFormat.mimeForName(name, head.contentType, ext -> "");
    FileItem item = new FileItem(
        Sha256.hash(finalUrl).substring(0, 12),
        name,
        head.contentLength,
        head.contentLength > 0 ? PluginManifest.formatBytes(head.contentLength) : "",
        mime,
        finalUrl,
        finalUrl,
        ua,
        false,
        "");
    return new ResolveResult(
        Provider.DIRECT,
        name,
        finalUrl,
        "",
        "已探测到可下载直链，点击下方按钮立即加入下载中心。",
        false,
        Collections.singletonList(item));
  }

  static String guessFileNameFromUrl(String url, String contentType) {
    try {
      String path = new URL(url).getPath();
      if (path != null && !path.isEmpty()) {
        int slash = path.lastIndexOf('/');
        String seg = slash >= 0 ? path.substring(slash + 1) : path;
        if (!seg.trim().isEmpty()) {
          return DownloadFileFormat.safeName(java.net.URLDecoder.decode(seg.trim(), "UTF-8"));
        }
      }
    } catch (Exception ignored) {}
    return DownloadFileFormat.safeName("download.bin");
  }

  private static String trimTrailingPunctuation(String raw) {
    String s = raw;
    while (!s.isEmpty()) {
      char c = s.charAt(s.length() - 1);
      if (c == '.' || c == ',' || c == ';' || c == ':' || c == ')' || c == ']' || c == '!' || c == '?') {
        s = s.substring(0, s.length() - 1);
      } else {
        break;
      }
    }
    return s;
  }

  private static String extractHtmlTitle(String html) {
    if (html == null || html.isEmpty()) return "";
    Matcher m = HTML_TITLE_PATTERN.matcher(html);
    if (!m.find()) return "";
    return m.group(1).replaceAll("\\s+", " ").trim();
  }

  private static String firstGroup(String text, String regex) {
    Matcher m = Pattern.compile(regex).matcher(text);
    return m.find() ? m.group(1).trim() : "";
  }

  private static String originOf(String url) {
    try {
      URL u = new URL(url);
      return u.getProtocol() + "://" + u.getAuthority();
    } catch (Exception ignored) {
      return "";
    }
  }

  private static String resolveRelativeUrl(String base, String rel) throws IOException {
    try {
      String resolved = new URL(new URL(base), rel).toExternalForm();
      if (!BrowserAddressPolicy.allowed(resolved)) throw new IOException("解析目标地址不安全");
      return resolved;
    } catch (IOException e) {
      throw e;
    } catch (Exception bad) {
      throw new IOException("无法拼接解析地址", bad);
    }
  }

  private static Map<String, String> baseHeaders(String ua, String referer, String cookie) {
    Map<String, String> map = new LinkedHashMap<>();
    map.put("User-Agent", ua);
    if (referer != null && !referer.isEmpty()) map.put("Referer", referer);
    if (cookie != null && !cookie.trim().isEmpty()) map.put("Cookie", cookie.trim());
    return map;
  }

  private static Map<String, String> ajaxHeaders(String ua, String referer, String cookie) {
    Map<String, String> map = baseHeaders(ua, referer, cookie);
    map.put("X-Requested-With", "XMLHttpRequest");
    map.put("Accept", "application/json, text/javascript, */*; q=0.01");
    return map;
  }

  private static String encodeForm(Map<String, String> params) {
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<String, String> e : params.entrySet()) {
      if (sb.length() > 0) sb.append('&');
      sb.append(urlEncode(e.getKey())).append('=').append(urlEncode(e.getValue()));
    }
    return sb.toString();
  }

  private static String urlEncode(String s) {
    try {
      return URLEncoder.encode(s == null ? "" : s, "UTF-8");
    } catch (Exception impossible) {
      return "";
    }
  }
}
