package local.pocketchat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Shared data models, JSON serialization (wire-compatible with Desktop Rust {@code RollCallConfig}),
 * 4-rule address normalization, and secret scrubbing for evening roll-call check-in.
 */
final class RollCallModel {
  private RollCallModel() {}

  static final String DEFAULT_BASE_URL = "https://yzsxg.fzu.edu.cn";
  static final String DEFAULT_SSO_URL = "https://sso.fzu.edu.cn/login";
  static final String DEFAULT_SERVICE_URL =
      "https://yzsxg.fzu.edu.cn/livecloud/project/fzu/attn/oauth2/callback.action";
  static final String RPC_METHOD_STATUS = "rollcall.get_status";
  static final String RPC_METHOD_SYNC = "rollcall.sync_config";
  static final String RPC_METHOD_TRIGGER = "rollcall.trigger";
  static final double DEFAULT_JITTER_RADIUS_M = 200.0;
  static final String CAMPUS_PREFIX = "旗山校区";
  private static final String NEAR_SEP = "靠近";
  private static final int DUP_MIN = 3;
  private static final int MERGE_MIN = 4;

  static final class LocationItem {
    final String longitude;
    final String latitude;
    final String actualLocation;
    final double weight;

    LocationItem(String longitude, String latitude, String actualLocation, double weight) {
      this.longitude = safe(longitude);
      this.latitude = safe(latitude);
      this.actualLocation = normalizeActualLocation(actualLocation);
      this.weight = (Double.isFinite(weight) && weight > 0) ? weight : 1.0;
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("longitude", longitude);
        o.put("latitude", latitude);
        o.put("actualLocation", actualLocation);
        o.put("weight", weight);
      } catch (Exception ignored) {}
      return o;
    }

    static LocationItem fromJson(JSONObject o) {
      if (o == null) return new LocationItem("", "", "", 1.0);
      return new LocationItem(
          o.optString("longitude", ""),
          o.optString("latitude", ""),
          o.optString("actualLocation", ""),
          o.optDouble("weight", 1.0));
    }
  }

  static final class ScheduleConfig {
    final String windowStart;
    final String windowEnd;
    final List<String> times;
    final double timeJitterMinutes;

    ScheduleConfig(String windowStart, String windowEnd, List<String> times, double timeJitterMinutes) {
      this.windowStart = safe(windowStart).isEmpty() ? "21:30" : safe(windowStart);
      this.windowEnd = safe(windowEnd).isEmpty() ? "23:59" : safe(windowEnd);
      List<String> clean = new ArrayList<>();
      if (times != null) {
        for (String t : times) {
          String s = safe(t);
          if (!s.isEmpty()) clean.add(s);
        }
      }
      if (clean.isEmpty()) {
        clean.add("21:35");
        clean.add("22:15");
        clean.add("23:00");
      }
      this.times = Collections.unmodifiableList(clean);
      this.timeJitterMinutes =
          (Double.isFinite(timeJitterMinutes) && timeJitterMinutes >= 0) ? timeJitterMinutes : 5.0;
    }

    static ScheduleConfig defaults() {
      return new ScheduleConfig("21:30", "23:59", null, 5.0);
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("windowStart", windowStart);
        o.put("windowEnd", windowEnd);
        JSONArray arr = new JSONArray();
        for (String t : times) arr.put(t);
        o.put("times", arr);
        o.put("timeJitterMinutes", timeJitterMinutes);
      } catch (Exception ignored) {}
      return o;
    }

    static ScheduleConfig fromJson(JSONObject o) {
      if (o == null) return defaults();
      List<String> list = new ArrayList<>();
      JSONArray arr = o.optJSONArray("times");
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          String s = arr.optString(i, "").trim();
          if (!s.isEmpty()) list.add(s);
        }
      }
      return new ScheduleConfig(
          o.optString("windowStart", "21:30"),
          o.optString("windowEnd", "23:59"),
          list,
          o.optDouble("timeJitterMinutes", 5.0));
    }
  }

  static final class VacationRange {
    final String name;
    final String start;
    final String end;

    VacationRange(String name, String start, String end) {
      this.name = safe(name);
      this.start = safe(start);
      this.end = safe(end);
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("name", name);
        o.put("start", start);
        o.put("end", end);
      } catch (Exception ignored) {}
      return o;
    }

    static VacationRange fromJson(JSONObject o) {
      if (o == null) return new VacationRange("", "", "");
      return new VacationRange(
          o.optString("name", ""), o.optString("start", ""), o.optString("end", ""));
    }
  }

  static final class NotifyConfig {
    final String notifyType;
    final String serverchanKey;
    final String pushplusToken;
    final String barkUrl;
    final String wecomWebhook;

    NotifyConfig(
        String notifyType,
        String serverchanKey,
        String pushplusToken,
        String barkUrl,
        String wecomWebhook) {
      String nt = safe(notifyType).toLowerCase(java.util.Locale.ROOT);
      this.notifyType = nt.isEmpty() ? "none" : nt;
      this.serverchanKey = safe(serverchanKey);
      this.pushplusToken = safe(pushplusToken);
      this.barkUrl = safe(barkUrl);
      this.wecomWebhook = safe(wecomWebhook);
    }

    static NotifyConfig defaults() {
      return new NotifyConfig("none", "", "", "", "");
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("notifyType", notifyType);
        o.put("serverchanKey", serverchanKey);
        o.put("pushplusToken", pushplusToken);
        o.put("barkUrl", barkUrl);
        o.put("wecomWebhook", wecomWebhook);
      } catch (Exception ignored) {}
      return o;
    }

    static NotifyConfig fromJson(JSONObject o) {
      if (o == null) return defaults();
      return new NotifyConfig(
          o.optString("notifyType", "none"),
          o.optString("serverchanKey", ""),
          o.optString("pushplusToken", ""),
          o.optString("barkUrl", ""),
          o.optString("wecomWebhook", ""));
    }
  }

  static final class Config {
    final boolean autoEnabled;
    final String username;
    final String password;
    final String token;
    final String cookie;
    final String longitude;
    final String latitude;
    final String actualLocation;
    final List<LocationItem> locations;
    final double locationJitterM;
    final ScheduleConfig schedule;
    final List<VacationRange> skipRanges;
    final NotifyConfig notify;
    final long updatedAtMs;

    Config(
        boolean autoEnabled,
        String username,
        String password,
        String token,
        String cookie,
        String longitude,
        String latitude,
        String actualLocation,
        List<LocationItem> locations,
        double locationJitterM,
        ScheduleConfig schedule,
        List<VacationRange> skipRanges,
        NotifyConfig notify,
        long updatedAtMs) {
      this.autoEnabled = autoEnabled;
      this.username = safe(username);
      this.password = password == null ? "" : password;
      this.token = safe(token);
      this.cookie = safe(cookie);
      this.longitude = safe(longitude);
      this.latitude = safe(latitude);
      this.actualLocation = normalizeActualLocation(actualLocation);
      this.locations = locations == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(locations));
      this.locationJitterM =
          (Double.isFinite(locationJitterM) && locationJitterM >= 0) ? locationJitterM : DEFAULT_JITTER_RADIUS_M;
      this.schedule = schedule == null ? ScheduleConfig.defaults() : schedule;
      this.skipRanges = skipRanges == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(skipRanges));
      this.notify = notify == null ? NotifyConfig.defaults() : notify;
      this.updatedAtMs = updatedAtMs;
    }

    static Config defaults() {
      return new Config(
          false, "", "", "", "", "", "", "", Collections.emptyList(),
          DEFAULT_JITTER_RADIUS_M, ScheduleConfig.defaults(), Collections.emptyList(),
          NotifyConfig.defaults(), 0L);
    }

    boolean hasAnyCredential() {
      return !token.isEmpty() || !cookie.isEmpty() || (!username.isEmpty() && !password.isEmpty());
    }

    boolean hasLoginCredential() {
      return !cookie.isEmpty() || (!username.isEmpty() && !password.isEmpty());
    }

    boolean hasLocation() {
      if (!locations.isEmpty()) {
        for (LocationItem it : locations) {
          if (!isFiniteCoord(it.longitude) || !isFiniteCoord(it.latitude)) return false;
        }
        return true;
      }
      return isFiniteCoord(longitude) && isFiniteCoord(latitude);
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("autoEnabled", autoEnabled);
        o.put("username", username);
        o.put("password", password);
        o.put("token", token);
        o.put("cookie", cookie);
        o.put("longitude", longitude);
        o.put("latitude", latitude);
        o.put("actualLocation", actualLocation);
        JSONArray locArr = new JSONArray();
        for (LocationItem it : locations) locArr.put(it.toJson());
        o.put("locations", locArr);
        o.put("locationJitterM", locationJitterM);
        o.put("schedule", schedule.toJson());
        JSONArray skipArr = new JSONArray();
        for (VacationRange r : skipRanges) skipArr.put(r.toJson());
        o.put("skipRanges", skipArr);
        o.put("notify", notify.toJson());
        o.put("updatedAtMs", updatedAtMs);
      } catch (Exception ignored) {}
      return o;
    }

    static Config fromJson(JSONObject o) {
      if (o == null) return defaults();
      List<LocationItem> locs = new ArrayList<>();
      JSONArray la = o.optJSONArray("locations");
      if (la != null) {
        for (int i = 0; i < la.length(); i++) {
          JSONObject it = la.optJSONObject(i);
          if (it != null) locs.add(LocationItem.fromJson(it));
        }
      }
      List<VacationRange> skips = new ArrayList<>();
      JSONArray sa = o.optJSONArray("skipRanges");
      if (sa != null) {
        for (int i = 0; i < sa.length(); i++) {
          JSONObject it = sa.optJSONObject(i);
          if (it != null) skips.add(VacationRange.fromJson(it));
        }
      }
      return new Config(
          o.optBoolean("autoEnabled", false),
          o.optString("username", ""),
          o.optString("password", ""),
          o.optString("token", ""),
          o.optString("cookie", ""),
          o.optString("longitude", ""),
          o.optString("latitude", ""),
          o.optString("actualLocation", ""),
          locs,
          o.optDouble("locationJitterM", DEFAULT_JITTER_RADIUS_M),
          ScheduleConfig.fromJson(o.optJSONObject("schedule")),
          skips,
          NotifyConfig.fromJson(o.optJSONObject("notify")),
          o.optLong("updatedAtMs", 0L));
    }
  }

  static final class RunRecord {
    final String id;
    final String mode;
    final String status;
    final long startedAtMs;
    final long finishedAtMs;
    final String campus;
    final boolean isLate;
    final double lon;
    final double lat;
    final String actualLocation;
    final String error;
    final List<String> logs;

    RunRecord(
        String id,
        String mode,
        String status,
        long startedAtMs,
        long finishedAtMs,
        String campus,
        boolean isLate,
        double lon,
        double lat,
        String actualLocation,
        String error,
        List<String> logs) {
      this.id = safe(id);
      this.mode = safe(mode);
      this.status = safe(status);
      this.startedAtMs = startedAtMs;
      this.finishedAtMs = finishedAtMs;
      this.campus = safe(campus);
      this.isLate = isLate;
      this.lon = lon;
      this.lat = lat;
      this.actualLocation = safe(actualLocation);
      this.error = safe(error);
      this.logs = logs == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(logs));
    }

    boolean isOk() {
      return "success".equals(status)
          || "already_checked".equals(status)
          || "probe_ok".equals(status)
          || "vacation".equals(status)
          || "no_plan".equals(status);
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("id", id);
        o.put("mode", mode);
        o.put("status", status);
        o.put("startedAtMs", startedAtMs);
        o.put("finishedAtMs", finishedAtMs);
        o.put("campus", campus);
        o.put("isLate", isLate);
        o.put("lon", lon);
        o.put("lat", lat);
        o.put("actualLocation", actualLocation);
        o.put("error", error);
        JSONArray arr = new JSONArray();
        for (String l : logs) arr.put(l);
        o.put("logs", arr);
      } catch (Exception ignored) {}
      return o;
    }

    static RunRecord fromJson(JSONObject o) {
      if (o == null) {
        return new RunRecord("", "manual", "error", 0, 0, "", false, 0, 0, "", "", null);
      }
      List<String> ls = new ArrayList<>();
      JSONArray arr = o.optJSONArray("logs");
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          String line = arr.optString(i, "");
          if (!line.isEmpty()) ls.add(line);
        }
      }
      return new RunRecord(
          o.optString("id", ""),
          o.optString("mode", "manual"),
          o.optString("status", "error"),
          o.optLong("startedAtMs", 0L),
          o.optLong("finishedAtMs", 0L),
          o.optString("campus", ""),
          o.optBoolean("isLate", false),
          o.optDouble("lon", 0.0),
          o.optDouble("lat", 0.0),
          o.optString("actualLocation", ""),
          o.optString("error", ""),
          ls);
    }
  }

  static final class RuntimeState {
    final String lastSuccessDate;
    final long lastAttemptMs;
    final String lastSlotKey;
    final String dayDate;
    final String dayStart;
    final String dayEnd;
    final int dayPolygons;
    final boolean dayChecked;

    RuntimeState(
        String lastSuccessDate,
        long lastAttemptMs,
        String lastSlotKey,
        String dayDate,
        String dayStart,
        String dayEnd,
        int dayPolygons,
        boolean dayChecked) {
      this.lastSuccessDate = safe(lastSuccessDate);
      this.lastAttemptMs = lastAttemptMs;
      this.lastSlotKey = safe(lastSlotKey);
      this.dayDate = safe(dayDate);
      this.dayStart = safe(dayStart);
      this.dayEnd = safe(dayEnd);
      this.dayPolygons = dayPolygons;
      this.dayChecked = dayChecked;
    }

    static RuntimeState empty() {
      return new RuntimeState("", 0L, "", "", "", "", 0, false);
    }

    JSONObject toJson() {
      JSONObject o = new JSONObject();
      try {
        o.put("lastSuccessDate", lastSuccessDate);
        o.put("lastAttemptMs", lastAttemptMs);
        o.put("lastSlotKey", lastSlotKey);
        o.put("dayDate", dayDate);
        o.put("dayStart", dayStart);
        o.put("dayEnd", dayEnd);
        o.put("dayPolygons", dayPolygons);
        o.put("dayChecked", dayChecked);
      } catch (Exception ignored) {}
      return o;
    }

    static RuntimeState fromJson(JSONObject o) {
      if (o == null) return empty();
      return new RuntimeState(
          o.optString("lastSuccessDate", ""),
          o.optLong("lastAttemptMs", 0L),
          o.optString("lastSlotKey", ""),
          o.optString("dayDate", ""),
          o.optString("dayStart", ""),
          o.optString("dayEnd", ""),
          o.optInt("dayPolygons", 0),
          o.optBoolean("dayChecked", false));
    }
  }

  static String maskSecret(String raw) {
    String s = safe(raw);
    if (s.isEmpty()) return "";
    if (s.length() <= 8) return "****";
    return s.substring(0, 4) + "****" + s.substring(s.length() - 4);
  }

  static String maskPhone(String raw) {
    String s = safe(raw);
    if (s.length() < 7) return s;
    return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
  }

  static String scrubSecrets(String text, Config cfg) {
    String out = text == null ? "" : text;
    if (cfg != null) {
      String[] secrets = {
        cfg.password, cfg.token, cfg.cookie,
        cfg.notify.serverchanKey, cfg.notify.pushplusToken,
        cfg.notify.barkUrl, cfg.notify.wecomWebhook
      };
      for (String sec : secrets) {
        if (sec != null && sec.length() >= 4) {
          out = out.replace(sec, "***");
        }
      }
    }
    if (out.length() > 600) out = out.substring(0, 600) + "…";
    return out;
  }

  /** Exact 4-rule idempotent normalizer matching Desktop Rust and {@code address.go}. */
  static String normalizeActualLocation(String raw) {
    if (raw == null) return "";
    String cleaned =
        raw.replace('\u200b', ' ')
            .replace('\ufeff', ' ')
            .replace('\u00a0', ' ')
            .replace('\u3000', ' ')
            .trim();
    if (cleaned.isEmpty()) return "";
    String text = cleaned.replaceAll("\\s+", " ");
    boolean tagged = text.startsWith(CAMPUS_PREFIX);
    String body = tagged ? text.substring(CAMPUS_PREFIX.length()).trim() : text;
    if (body.startsWith(CAMPUS_PREFIX)) {
      body = body.substring(CAMPUS_PREFIX.length()).trim();
    }
    body = mergeNearClauses(body);
    body = collapseAdjacentRepeat(body).trim();
    if (body.isEmpty()) return tagged ? CAMPUS_PREFIX : "";
    if (tagged || body.startsWith("福建省") || body.startsWith("福州市") || body.startsWith("闽侯县")) {
      return CAMPUS_PREFIX + " " + body;
    }
    return body;
  }

  private static String mergeNearClauses(String text) {
    if (!text.contains(NEAR_SEP)) return text;
    String[] parts = text.split(NEAR_SEP, -1);
    String acc = parts[0].trim();
    for (int i = 1; i < parts.length; i++) {
      acc = mergeHeadTail(acc, parts[i].trim());
    }
    return acc;
  }

  private static String mergeHeadTail(String head, String tail) {
    if (tail.isEmpty()) return head;
    if (head.isEmpty()) return tail;
    if (head.contains(tail)) return head;
    if (tail.contains(head)) return tail;
    int limit = Math.min(head.length(), tail.length());
    for (int k = limit; k >= MERGE_MIN; k--) {
      if (head.substring(head.length() - k).equals(tail.substring(0, k))) {
        return head + tail.substring(k);
      }
    }
    return head + NEAR_SEP + tail;
  }

  private static String collapseAdjacentRepeat(String text) {
    String cur = text;
    while (true) {
      boolean changed = false;
      for (int i = 0; i + 2 * DUP_MIN <= cur.length(); i++) {
        int maxK = (cur.length() - i) / 2;
        for (int k = maxK; k >= DUP_MIN; k--) {
          if (cur.regionMatches(i, cur, i + k, k)) {
            cur = cur.substring(0, i + k) + cur.substring(i + 2 * k);
            changed = true;
            break;
          }
        }
        if (changed) break;
      }
      if (!changed) return cur;
    }
  }

  static boolean isFiniteCoord(String raw) {
    if (raw == null || raw.trim().isEmpty()) return false;
    try {
      return Double.isFinite(Double.parseDouble(raw.trim()));
    } catch (NumberFormatException e) {
      return false;
    }
  }

  static String safe(String s) {
    return s == null ? "" : s.trim();
  }
}
