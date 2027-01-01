package local.pocketchat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkCookieCodec {
  private LinkCookieCodec() {}

  static JSONArray normalizeSyncCookies(JSONArray rawCookies) {
    if (rawCookies == null || rawCookies.length() == 0) return new JSONArray();
    Map<String, JSONObject> dedup = new LinkedHashMap<>();
    for (int i = 0; i < rawCookies.length(); i++) {
      JSONObject src = rawCookies.optJSONObject(i);
      if (src == null) continue;
      String name = src.optString("name", "").trim();
      String value = src.optString("value", "");
      String domainRaw = src.optString("domain", "").trim();
      if (name.isEmpty() || domainRaw.isEmpty()) continue;

      boolean hostOnly = src.optBoolean("hostOnly", !domainRaw.startsWith("."));
      String cleanDomain = domainRaw.startsWith(".") ? domainRaw.substring(1) : domainRaw;
      cleanDomain = cleanDomain.toLowerCase(Locale.ROOT);
      if (cleanDomain.isEmpty()) continue;
      String normalizedDomain = hostOnly ? cleanDomain : ("." + cleanDomain);

      String path = src.optString("path", "/").trim();
      if (path.isEmpty() || !path.startsWith("/")) path = "/";

      String sameSite = normalizeSyncSameSite(src.optString("sameSite", "unspecified"));
      boolean secure = src.optBoolean("secure", false) || "none".equals(sameSite);
      boolean httpOnly = src.optBoolean("httpOnly", false);

      double expires = src.has("expires") && !src.isNull("expires")
          ? src.optDouble("expires", -1d)
          : src.optDouble("expirationDate", -1d);
      boolean hasExpires = Double.isFinite(expires) && expires > 0d;

      JSONObject out = new JSONObject();
      try {
        out.put("name", name);
        out.put("value", value);
        out.put("domain", normalizedDomain);
        out.put("hostOnly", hostOnly);
        out.put("path", path);
        if (hasExpires) out.put("expires", expires);
        out.put("httpOnly", httpOnly);
        out.put("secure", secure);
        out.put("sameSite", sameSite);
      } catch (JSONException ignored) {
        continue;
      }

      String key = name + "\0" + cleanDomain + "\0" + (hostOnly ? "1" : "0") + "\0" + path;
      dedup.remove(key);
      dedup.put(key, out);
    }

    List<JSONObject> list = new ArrayList<>(dedup.values());
    int start = Math.max(0, list.size() - MAX_COOKIES_PER_ENV);
    JSONArray result = new JSONArray();
    for (int i = start; i < list.size(); i++) {
      result.put(list.get(i));
    }
    return result;
  }

  static String normalizeSyncSameSite(String raw) {
    if (raw == null) return "unspecified";
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if ("none".equals(s) || "no_restriction".equals(s)) return "none";
    if ("strict".equals(s)) return "strict";
    if ("lax".equals(s)) return "lax";
    return "unspecified";
  }

  /** Converts Sync v2 normalized cookies to PocketChat's {@link BrowserCookieCodec.Entry} list. */
  static List<BrowserCookieCodec.Entry> syncCookiesToEntries(JSONArray syncCookies) {
    JSONArray normalized = normalizeSyncCookies(syncCookies);
    List<BrowserCookieCodec.Entry> out = new ArrayList<>(normalized.length());
    for (int i = 0; i < normalized.length(); i++) {
      JSONObject o = normalized.optJSONObject(i);
      if (o == null) continue;
      out.add(new BrowserCookieCodec.Entry(
          o.optString("name", ""),
          o.optString("value", ""),
          o.optString("domain", ""),
          o.optString("path", "/"),
          o.optBoolean("secure", false),
          o.optBoolean("httpOnly", false),
          o.optBoolean("hostOnly", false),
          o.optString("sameSite", "unspecified"),
          o.optDouble("expires", -1d)));
    }
    return out;
  }

  static JSONArray entriesToSyncCookies(List<BrowserCookieCodec.Entry> entries) {
    if (entries == null || entries.isEmpty()) return new JSONArray();
    JSONArray raw = new JSONArray();
    for (BrowserCookieCodec.Entry e : entries) {
      if (e == null) continue;
      JSONObject o = J.obj(
          "name", e.name,
          "value", e.value,
          "domain", e.hostOnly ? e.cleanDomain() : ("." + e.cleanDomain()),
          "hostOnly", e.hostOnly,
          "path", e.path,
          "httpOnly", e.httpOnly,
          "secure", e.secure,
          "sameSite", normalizeSyncSameSite(e.sameSite));
      if (!e.isSession()) {
        try { o.put("expires", e.expiresSec); } catch (JSONException ignored) {}
      }
      raw.put(o);
    }
    return normalizeSyncCookies(raw);
  }
}
