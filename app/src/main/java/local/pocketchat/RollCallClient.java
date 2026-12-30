package local.pocketchat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure-JVM HTTP client for FZU evening roll-call APIs ({@code init.action},
 * {@code currentTimestamp.action}, {@code check.action}, {@code clockIn.action}) plus
 * location pool/jitter, vacation matching, and optional external push notifications.
 */
final class RollCallClient {
  private static final String API_PREFIX = "/livecloud/project/fzu/attn";
  private static final String UA_ATTN =
      "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36";
  private static final String EMPTY_RANGE_JSON = "{\"range\":[],\"mapType\":\"amap\"}";
  private static final int TIMEOUT_MS = 15_000;
  private static final int MAX_BODY = 1024 * 1024;
  private static final int JITTER_ATTEMPTS = 3;
  private static final ZoneOffset CST = ZoneOffset.ofHours(8);

  static final class ProtocolException extends Exception {
    final String kind; // token_rejected | out_of_range | no_plan | other

    ProtocolException(String kind, String msg) {
      super(msg);
      this.kind = kind;
    }
  }

  interface RandSource {
    double nextDouble();
  }

  static final class ParsedPlan {
    final String start, end, lateLine, fstate, campusDefault, collUnit, rangeJson;
    final boolean checked, hasPlan;
    final int way, polygonCount;

    ParsedPlan(
        String start,
        String end,
        String lateLine,
        String fstate,
        boolean checked,
        boolean hasPlan,
        String campusDefault,
        String collUnit,
        int way,
        int polygonCount,
        String rangeJson) {
      this.start = start;
      this.end = end;
      this.lateLine = lateLine;
      this.fstate = fstate;
      this.checked = checked;
      this.hasPlan = hasPlan;
      this.campusDefault = campusDefault;
      this.collUnit = collUnit;
      this.way = way;
      this.polygonCount = polygonCount;
      this.rangeJson = rangeJson;
    }
  }

  static final class CampusHit {
    final String id;
    final String name;

    CampusHit(String id, String name) {
      this.id = id;
      this.name = name;
    }
  }

  static final class ResolvedPlace {
    final double lon, lat;
    final String actualLocation, label;

    ResolvedPlace(double lon, double lat, String actualLocation, String label) {
      this.lon = lon;
      this.lat = lat;
      this.actualLocation = actualLocation;
      this.label = label;
    }
  }

  static final class CheckinOutcome {
    final ResolvedPlace place;
    final boolean jittered, isLate;
    final String campus;

    CheckinOutcome(ResolvedPlace place, boolean jittered, String campus, boolean isLate) {
      this.place = place;
      this.jittered = jittered;
      this.campus = campus;
      this.isLate = isLate;
    }
  }

  private final String baseUrl;
  private final String token;

  RollCallClient(String baseUrl, String token) {
    String b = baseUrl == null ? "" : baseUrl.trim();
    this.baseUrl = b.isEmpty() ? RollCallModel.DEFAULT_BASE_URL : b;
    this.token = token == null ? "" : token.trim();
  }

  private String apiUrl(String action) {
    String b = baseUrl;
    while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
    if (!b.endsWith(API_PREFIX)) b += API_PREFIX;
    return b + "/" + action;
  }

  JSONObject initPlan() throws ProtocolException {
    Object data = doRequest("POST", apiUrl("init.action"), "{}", "init");
    return data instanceof JSONObject ? (JSONObject) data : new JSONObject();
  }

  long serverTimeMs() throws ProtocolException {
    Object data = encGet("currentTimestamp.action", "{}");
    if (data instanceof JSONObject) {
      long ts = toMillis(((JSONObject) data).opt("timestamp"));
      if (ts > 0) return ts;
    }
    long ts = toMillis(data);
    if (ts > 0) return ts;
    throw new ProtocolException("other", "currentTimestamp 响应无有效时间戳");
  }

  List<CampusHit> checkLocation(double lon, double lat, String rangeJson) throws ProtocolException {
    String r = (rangeJson == null || rangeJson.trim().isEmpty()) ? EMPTY_RANGE_JSON : rangeJson.trim();
    // Preserve exact field order matching H5/Go struct: mapType, longitude, latitude, range
    String payload =
        "{\"mapType\":\"amap\",\"longitude\":"
            + formatDouble(lon)
            + ",\"latitude\":"
            + formatDouble(lat)
            + ",\"range\":"
            + JSONObject.quote(r)
            + "}";
    Object data = encGet("check.action", payload);
    List<CampusHit> hits = new ArrayList<>();
    if (data instanceof JSONArray) {
      JSONArray arr = (JSONArray) data;
      for (int i = 0; i < arr.length(); i++) {
        JSONObject item = arr.optJSONObject(i);
        if (item != null) {
          hits.add(new CampusHit(scalarStr(item.opt("id")), scalarStr(item.opt("name"))));
        }
      }
    }
    return hits;
  }

  JSONObject clockIn(
      String campus,
      double lon,
      double lat,
      String startTime,
      String endTime,
      String actualLocation,
      String collUnit,
      int way,
      boolean isLate)
      throws ProtocolException {
    String payload =
        "{\"campus\":"
            + JSONObject.quote(campus)
            + ",\"lon\":"
            + formatDouble(lon)
            + ",\"lat\":"
            + formatDouble(lat)
            + ",\"startTime\":"
            + JSONObject.quote(startTime)
            + ",\"endTime\":"
            + JSONObject.quote(endTime)
            + ",\"actualLocation\":"
            + JSONObject.quote(actualLocation)
            + ",\"caIsNo\":\"0\""
            + ",\"collUnit\":"
            + JSONObject.quote(collUnit)
            + ",\"way\":"
            + way
            + ",\"isLate\":"
            + (isLate ? 1 : 0)
            + "}";
    Object data = encGet("clockIn.action", payload);
    return data instanceof JSONObject ? (JSONObject) data : new JSONObject();
  }

  private Object encGet(String action, String compactJson) throws ProtocolException {
    try {
      String cipher = RollCallCrypto.encryptParamsJson(compactJson);
      String url = apiUrl(action) + "?param=" + RollCallCrypto.encodeParam(cipher);
      return doRequest("GET", url, null, action);
    } catch (ProtocolException pe) {
      throw pe;
    } catch (Exception e) {
      throw new ProtocolException("other", action + " 加密失败: " + e.getMessage());
    }
  }

  private Object doRequest(String method, String targetUrl, String body, String op)
      throws ProtocolException {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(targetUrl).openConnection();
      conn.setRequestMethod(method);
      conn.setConnectTimeout(TIMEOUT_MS);
      conn.setReadTimeout(TIMEOUT_MS);
      conn.setInstanceFollowRedirects(true);
      conn.setRequestProperty("User-Agent", UA_ATTN);
      conn.setRequestProperty("token", token);
      if (body != null) {
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        byte[] out = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
          os.write(out);
        }
      }
      int status = conn.getResponseCode();
      InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
      String text = is == null ? "" : readLimitedUtf8(is);
      if (status != 200) {
        if (looksLikeHtml(text)) {
          throw new ProtocolException(
              "token_rejected", "上游拒绝了当前 token：" + op + " HTTP " + status + "，" + htmlSummary(text));
        }
        throw new ProtocolException("other", op + " HTTP " + status + ": " + truncate(text, 220));
      }
      JSONObject env;
      try {
        env = new JSONObject(text);
      } catch (Exception je) {
        if (looksLikeHtml(text)) {
          throw new ProtocolException(
              "token_rejected", "上游拒绝了当前 token：" + op + " 返回 HTML 页面，" + htmlSummary(text));
        }
        throw new ProtocolException("other", op + " 响应不是 JSON: " + truncate(text, 220));
      }
      boolean ok = env.optBoolean("success", false) && isOne(env.opt("code"));
      if (!ok) {
        String msg = env.optString("msg", "").trim();
        if (msg.isEmpty()) msg = truncate(text, 220);
        throw new ProtocolException("other", op + " 失败: " + msg);
      }
      return env.opt("data");
    } catch (ProtocolException pe) {
      throw pe;
    } catch (IOException ioe) {
      throw new ProtocolException("other", op + " 请求失败: " + ioe.getMessage());
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  static ParsedPlan parseInit(JSONObject init) throws ProtocolException {
    if (init == null) throw new ProtocolException("other", "init 响应为空");
    JSONObject user = init.optJSONObject("userData");
    JSONObject params = init.optJSONObject("paramsData");
    String fstate = user == null ? "" : scalarStr(user.opt("FState"));
    boolean checked = "SUCCESS".equals(fstate) || "已签到".equals(fstate);
    String start = params == null ? "" : scalarStr(params.opt("FStartTime"));
    String end = params == null ? "" : scalarStr(params.opt("FEndTime"));
    String lateLine = params == null ? "" : scalarStr(params.opt("FLateTime"));
    String campusDef = user == null ? "" : scalarStr(user.opt("FDefaultCampus"));
    String collUnit = user == null ? "" : scalarStr(user.opt("FCollUnit"));
    int way = user == null ? 1 : intField(user.opt("FWay"), 1);

    JSONArray school = init.optJSONArray("schoolData");
    JSONArray polygons = new JSONArray();
    String mapType = "";
    if (school != null) {
      for (int i = 0; i < school.length(); i++) {
        JSONObject item = school.optJSONObject(i);
        if (item == null) continue;
        Object posObj = item.opt("FPosition");
        JSONObject parsed = null;
        if (posObj instanceof String) {
          try { parsed = new JSONObject((String) posObj); } catch (Exception ignored) {}
        } else if (posObj instanceof JSONObject) {
          parsed = (JSONObject) posObj;
        }
        if (parsed != null) {
          if (mapType.isEmpty()) {
            String mt = parsed.optString("mapType", "").trim();
            if (!mt.isEmpty()) mapType = mt;
          }
          JSONArray arr = parsed.optJSONArray("range");
          if (arr != null) {
            for (int j = 0; j < arr.length(); j++) polygons.put(arr.opt(j));
          }
        }
      }
    }
    if (mapType.isEmpty()) mapType = "amap";
    String rangeJson = "{\"range\":" + polygons.toString() + ",\"mapType\":" + JSONObject.quote(mapType) + "}";
    return new ParsedPlan(
        start, end, lateLine, fstate, checked, school != null && school.length() > 0,
        campusDef, collUnit, way, polygons.length(), rangeJson);
  }

  static ResolvedPlace resolveLocation(RollCallModel.Config cfg, RandSource draw) throws ProtocolException {
    RandSource rng = draw == null ? RollCallCrypto::randomUnit : draw;
    if (!cfg.locations.isEmpty()) {
      double total = 0;
      double[] lons = new double[cfg.locations.size()];
      double[] lats = new double[cfg.locations.size()];
      double[] weights = new double[cfg.locations.size()];
      for (int i = 0; i < cfg.locations.size(); i++) {
        RollCallModel.LocationItem it = cfg.locations.get(i);
        lons[i] = parseCoord(it.longitude, "locations[" + i + "].longitude");
        lats[i] = parseCoord(it.latitude, "locations[" + i + "].latitude");
        weights[i] = (Double.isFinite(it.weight) && it.weight > 0) ? it.weight : 1.0;
        total += weights[i];
      }
      double target = clamp01(rng.nextDouble()) * total;
      int chosen = cfg.locations.size() - 1;
      double cursor = 0;
      for (int i = 0; i < cfg.locations.size(); i++) {
        cursor += weights[i];
        if (target < cursor) {
          chosen = i;
          break;
        }
      }
      String text = RollCallModel.normalizeActualLocation(cfg.locations.get(chosen).actualLocation);
      if (text.isEmpty()) text = RollCallModel.normalizeActualLocation(cfg.actualLocation);
      return new ResolvedPlace(lons[chosen], lats[chosen], text, "locations[" + chosen + "]");
    }
    double lon = parseCoord(cfg.longitude, "longitude");
    double lat = parseCoord(cfg.latitude, "latitude");
    return new ResolvedPlace(lon, lat, RollCallModel.normalizeActualLocation(cfg.actualLocation), "single");
  }

  static double[] jitterLocation(double lon, double lat, double radiusM, RandSource draw) {
    if (!Double.isFinite(radiusM) || radiusM <= 0) return new double[] {lon, lat};
    RandSource rng = draw == null ? RollCallCrypto::randomUnit : draw;
    double u1 = clamp01(rng.nextDouble());
    double u2 = clamp01(rng.nextDouble());
    double r = radiusM * Math.sqrt(u1);
    double theta = 2.0 * Math.PI * u2;
    double northM = r * Math.cos(theta);
    double eastM = r * Math.sin(theta);
    double phi = Math.toRadians(lat);
    double mPerLat = 111132.92 - 559.82 * Math.cos(2 * phi) + 1.175 * Math.cos(4 * phi);
    double mPerLon = Math.max(1e-9, 111412.84 * Math.cos(phi) - 93.5 * Math.cos(3 * phi));
    return new double[] {lon + eastM / mPerLon, lat + northM / mPerLat};
  }

  static ZonedDateTime cstNow() {
    return ZonedDateTime.now(CST);
  }

  static String matchedVacation(RollCallModel.Config cfg, LocalDate today) {
    for (RollCallModel.VacationRange r : cfg.skipRanges) {
      try {
        LocalDate s = LocalDate.parse(r.start.trim());
        LocalDate e = LocalDate.parse(r.end.trim());
        if (s.isAfter(e)) continue;
        if (!today.isBefore(s) && !today.isAfter(e)) {
          return r.name.isEmpty() ? (r.start + " ~ " + r.end) : r.name;
        }
      } catch (Exception ignored) {}
    }
    return null;
  }

  static CheckinOutcome doCheckin(
      RollCallClient client,
      RollCallModel.Config cfg,
      ParsedPlan plan,
      RandSource draw,
      List<String> logs)
      throws ProtocolException {
    if (plan.polygonCount == 0) {
      throw new ProtocolException("no_plan", "当天没有晚点名计划（schoolData 为空）");
    }
    ResolvedPlace place = resolveLocation(cfg, draw);
    double radius = cfg.locationJitterM;
    double lon = place.lon;
    double lat = place.lat;
    List<CampusHit> matched = new ArrayList<>();
    boolean jittered = false;

    if (Double.isFinite(radius) && radius > 0) {
      for (int attempt = 1; attempt <= JITTER_ATTEMPTS; attempt++) {
        double[] pt = jitterLocation(place.lon, place.lat, radius, draw);
        List<CampusHit> hits = client.checkLocation(pt[0], pt[1], plan.rangeJson);
        if (!hits.isEmpty()) {
          lon = pt[0];
          lat = pt[1];
          matched = hits;
          jittered = true;
          break;
        }
        logs.add("第 " + attempt + " 次抖动点落在围栏外，重新取点…");
      }
    }
    if (matched.isEmpty()) {
      if (Double.isFinite(radius) && radius > 0) {
        logs.add("抖动点均未命中围栏，回退至配置基准坐标。");
      }
      List<CampusHit> hits = client.checkLocation(place.lon, place.lat, plan.rangeJson);
      if (hits.isEmpty()) {
        throw new ProtocolException(
            "out_of_range",
            String.format(Locale.ROOT, "定位校验未命中任何校区（%.5f, %.5f）", place.lon, place.lat));
      }
      lon = place.lon;
      lat = place.lat;
      matched = hits;
      jittered = false;
    }

    ZonedDateTime nowForLate = cstNow();
    try {
      long serverMs = client.serverTimeMs();
      nowForLate = Instant.ofEpochMilli(serverMs).atOffset(CST).toZonedDateTime();
    } catch (ProtocolException e) {
      logs.add("服务器时间不可用，回退北京时间判定迟到: " + e.getMessage());
    }
    String lateLine = !plan.lateLine.isEmpty() ? plan.lateLine : (!plan.end.isEmpty() ? plan.end : "23:59");
    boolean isLate = isLateAt(nowForLate.getHour(), nowForLate.getMinute(), lateLine);

    String campus = matched.get(0).id.isEmpty() ? plan.campusDefault : matched.get(0).id;
    client.clockIn(
        campus, lon, lat, plan.start, plan.end, place.actualLocation, plan.collUnit, plan.way, isLate);

    return new CheckinOutcome(
        new ResolvedPlace(lon, lat, place.actualLocation, place.label), jittered, campus, isLate);
  }

  static void sendExternalNotify(RollCallModel.NotifyConfig notify, String title, String content)
      throws Exception {
    if (notify == null) return;
    String ch = notify.notifyType.trim().toLowerCase(Locale.ROOT);
    if (ch.isEmpty() || "none".equals(ch)) return;
    if ("serverchan".equals(ch)) {
      if (notify.serverchanKey.isEmpty()) throw new IllegalArgumentException("Server酱 SendKey 未配置");
      String form =
          "title="
              + URLEncoder.encode(title, "UTF-8")
              + "&desp="
              + URLEncoder.encode(content, "UTF-8");
      String resp =
          postRaw(
              "https://sctapi.ftqq.com/" + notify.serverchanKey + ".send",
              "application/x-www-form-urlencoded",
              form);
      JSONObject o = new JSONObject(resp);
      if (o.optInt("code", -1) != 0) throw new IOException("Server酱推送失败: " + truncate(resp, 160));
    } else if ("pushplus".equals(ch)) {
      if (notify.pushplusToken.isEmpty()) throw new IllegalArgumentException("PushPlus Token 未配置");
      JSONObject body = new JSONObject();
      body.put("token", notify.pushplusToken);
      body.put("title", title);
      body.put("content", content);
      String resp = postRaw("https://www.pushplus.plus/send", "application/json", body.toString());
      JSONObject o = new JSONObject(resp);
      if (o.optInt("code", -1) != 200) throw new IOException("PushPlus 推送失败: " + truncate(resp, 160));
    } else if ("bark".equals(ch)) {
      if (notify.barkUrl.isEmpty()) throw new IllegalArgumentException("Bark 推送地址未配置");
      JSONObject body = new JSONObject();
      body.put("title", title);
      body.put("body", content);
      postRaw(notify.barkUrl, "application/json", body.toString());
    } else if ("wecom".equals(ch)) {
      if (notify.wecomWebhook.isEmpty()) throw new IllegalArgumentException("企业微信 Webhook 未配置");
      JSONObject text = new JSONObject();
      text.put("content", title + "\n" + content);
      JSONObject body = new JSONObject();
      body.put("msgtype", "text");
      body.put("text", text);
      String resp = postRaw(notify.wecomWebhook, "application/json", body.toString());
      JSONObject o = new JSONObject(resp);
      if (o.optInt("errcode", -1) != 0) throw new IOException("企业微信推送失败: " + truncate(resp, 160));
    }
  }

  private static String postRaw(String endpoint, String contentType, String body) throws IOException {
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(endpoint).openConnection();
      conn.setRequestMethod("POST");
      conn.setConnectTimeout(TIMEOUT_MS);
      conn.setReadTimeout(TIMEOUT_MS);
      conn.setDoOutput(true);
      conn.setRequestProperty("Content-Type", contentType);
      try (OutputStream os = conn.getOutputStream()) {
        os.write(body.getBytes(StandardCharsets.UTF_8));
      }
      int status = conn.getResponseCode();
      InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
      String text = is == null ? "" : readLimitedUtf8(is);
      if (status != 200) throw new IOException("HTTP " + status + ": " + truncate(text, 160));
      return text;
    } finally {
      if (conn != null) conn.disconnect();
    }
  }

  static int[] parseClockHm(String text) {
    if (text == null) return null;
    String cleaned = text.trim().replace('：', ':').replace(" ", "");
    String[] parts = cleaned.split(":");
    if (parts.length < 2) return null;
    try {
      int h = Integer.parseInt(parts[0]);
      int m = Integer.parseInt(parts[1]);
      if (h >= 0 && h <= 24 && m >= 0 && m <= 59) return new int[] {h, m};
    } catch (NumberFormatException ignored) {}
    return null;
  }

  static boolean isLateAt(int hour, int minute, String lateLine) {
    int[] hm = parseClockHm(lateLine);
    return hm != null && (hour * 60 + minute > hm[0] * 60 + hm[1]);
  }

  private static double parseCoord(String raw, String name) throws ProtocolException {
    String s = raw == null ? "" : raw.trim();
    try {
      double v = Double.parseDouble(s);
      if (Double.isFinite(v)) return v;
    } catch (NumberFormatException ignored) {}
    throw new ProtocolException("other", "坐标 " + name + " 未配置或格式非法，请先在地图选点");
  }

  private static double clamp01(double u) {
    if (!Double.isFinite(u) || u < 0) return 0.0;
    return u >= 1.0 ? Math.nextDown(1.0) : u;
  }

  private static String formatDouble(double d) {
    if (d == (long) d) return String.format(Locale.ROOT, "%.1f", d);
    return Double.toString(d);
  }

  private static long toMillis(Object v) {
    if (v instanceof Number) {
      long l = ((Number) v).longValue();
      return l > 0 ? l : 0;
    }
    if (v instanceof String) {
      try {
        double d = Double.parseDouble(((String) v).trim());
        return d > 0 ? (long) d : 0;
      } catch (NumberFormatException ignored) {}
    }
    return 0;
  }

  private static boolean isOne(Object v) {
    if (v instanceof Number) return Math.abs(((Number) v).doubleValue() - 1.0) < 1e-9;
    if (v instanceof String) {
      try { return Math.abs(Double.parseDouble(((String) v).trim()) - 1.0) < 1e-9; }
      catch (NumberFormatException ignored) {}
    }
    return false;
  }

  private static int intField(Object v, int def) {
    if (v instanceof Number) return ((Number) v).intValue();
    if (v instanceof String) {
      try { return (int) Double.parseDouble(((String) v).trim()); }
      catch (NumberFormatException ignored) {}
    }
    return def;
  }

  private static String scalarStr(Object v) {
    return (v == null || v == JSONObject.NULL) ? "" : String.valueOf(v).trim();
  }

  static String readLimitedUtf8(InputStream is) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buf = new byte[8192];
    int total = 0;
    int n;
    while ((n = is.read(buf)) != -1) {
      int take = Math.min(n, MAX_BODY - total);
      if (take > 0) {
        out.write(buf, 0, take);
        total += take;
      }
      if (total >= MAX_BODY) break;
    }
    return new String(out.toByteArray(), StandardCharsets.UTF_8);
  }

  static boolean looksLikeHtml(String text) {
    if (text == null) return false;
    String s = text.replace("\ufeff", "").trim();
    if (!s.startsWith("<")) return false;
    String lower = s.substring(0, Math.min(64, s.length())).toLowerCase(Locale.ROOT);
    return lower.startsWith("<!doctype")
        || lower.startsWith("<html")
        || lower.startsWith("<?xml")
        || lower.startsWith("<head")
        || lower.startsWith("<meta");
  }

  static String htmlSummary(String body) {
    String lower = body.toLowerCase(Locale.ROOT);
    int i = lower.indexOf("<title");
    if (i >= 0) {
      int gt = lower.indexOf('>', i);
      int end = gt >= 0 ? lower.indexOf("</title>", gt + 1) : -1;
      if (gt >= 0 && end > gt) {
        String title = body.substring(gt + 1, end).replaceAll("\\s+", " ").trim();
        if (!title.isEmpty()) return "页面标题「" + title + "」";
      }
    }
    return "HTML 错误页";
  }

  static String truncate(String s, int maxLen) {
    String t = s == null ? "" : s.trim();
    if (t.isEmpty()) return "（空响应体）";
    return t.length() <= maxLen ? t : t.substring(0, maxLen) + "…";
  }
}
