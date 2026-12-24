package local.pocketchat;

import java.net.URI;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Cookie import/export codec with shared scope and merge policy, supporting:
 * 1) Chrome Cookie-Editor / EditThisCookie / AdsPower JSON arrays (and {"cookies":[...]} wrappers)
 * 2) Netscape HTTP Cookie File (.txt)
 * 3) Chromium CDP Storage.getCookies / Storage.setCookies payloads
 */
final class BrowserCookieCodec {
  private BrowserCookieCodec() {}

  static final int MAX_COOKIES = 2000;

  static final class Entry {
    final String name;
    final String value;
    final String domain;
    final String path;
    final boolean secure;
    final boolean httpOnly;
    final boolean hostOnly;
    final String sameSite; // "Strict", "Lax", "None", or ""
    final double expiresSec; // <= 0 means session cookie

    Entry(String name, String value, String domain, String path, boolean secure,
          boolean httpOnly, boolean hostOnly, String sameSite, double expiresSec) {
      this.name = name;
      this.value = value;
      this.domain = domain;
      this.path = (path == null || path.isEmpty()) ? "/" : path;
      this.sameSite = normalizeSameSite(sameSite);
      // Chromium rejects SameSite=None without Secure=true.
      this.secure = secure || "None".equals(this.sameSite);
      this.httpOnly = httpOnly;
      this.hostOnly = hostOnly;
      this.expiresSec = (Double.isFinite(expiresSec) && expiresSec > 0d) ? expiresSec : -1d;
    }

    boolean isSession() {
      return expiresSec <= 0d;
    }

    String cleanDomain() {
      return domain.startsWith(".") ? domain.substring(1) : domain;
    }
  }

  static String normalizeSameSite(String raw) {
    if (raw == null) return "";
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.equals("none") || s.equals("no_restriction")) return "None";
    if (s.equals("strict")) return "Strict";
    if (s.equals("lax")) return "Lax";
    return "";
  }

  static String toEditorSameSite(String sameSite) {
    if ("None".equals(sameSite)) return "no_restriction";
    if ("Strict".equals(sameSite)) return "strict";
    if ("Lax".equals(sameSite)) return "lax";
    return "unspecified";
  }

  /** Auto-detects JSON array, {"cookies":[...]} wrapper, or Netscape cookie text. */
  static List<Entry> parseImport(String raw) {
    if (raw == null) return Collections.emptyList();
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) return Collections.emptyList();
    if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
      return parseJsonCookies(trimmed);
    }
    return parseNetscape(trimmed);
  }

  /** Parses Chromium CDP Storage.getCookies / Network.getAllCookies responses. */
  static List<Entry> parseCdpCookies(String cdpJson) {
    if (cdpJson == null || cdpJson.trim().isEmpty()) return Collections.emptyList();
    return parseJsonCookies(cdpJson.trim());
  }

  static List<Entry> parseNetscape(String text) {
    if (text == null || text.isEmpty()) return Collections.emptyList();
    List<Entry> out = new ArrayList<>();
    String[] lines = text.split("\\r?\\n");
    for (String rawLine : lines) {
      if (out.size() >= MAX_COOKIES) break;
      String line = rawLine.trim();
      if (line.isEmpty()) continue;
      boolean httpOnly = false;
      if (line.startsWith("#HttpOnly_")) {
        httpOnly = true;
        line = line.substring("#HttpOnly_".length());
      } else if (line.startsWith("#")) {
        continue;
      }
      String[] parts = line.split("\t", 7);
      if (parts.length < 7) continue;
      String domain = sanitizeDomain(parts[0]);
      String path = sanitizePath(parts[2]);
      boolean secure = "TRUE".equalsIgnoreCase(parts[3].trim());
      double exp = parseDouble(parts[4].trim(), -1d);
      String name = sanitizeName(parts[5]);
      String value = sanitizeValue(parts[6]);
      if (domain.isEmpty() || name.isEmpty() || value == null) continue;
      boolean hostOnly = !"TRUE".equalsIgnoreCase(parts[1].trim()) && !domain.startsWith(".");
      out.add(new Entry(name, value, domain, path, secure, httpOnly, hostOnly, "", exp));
    }
    return out;
  }

  // Use opaque input indexes as values. Native policy needs scope, not session secrets.
  // Mapping back to the source also preserves Chromium's fractional expiration times.
  private static String scopeJson(List<Entry> cookies) {
    JSONArray jar = new JSONArray();
    for (int i = 0; i < cookies.size(); i++) {
      Entry e = cookies.get(i);
      jar.put(J.obj("name", e.name, "value", Integer.toString(i), "domain", e.cleanDomain(),
          "hostOnly", e.hostOnly, "path", e.path, "secure", e.secure, "httpOnly", e.httpOnly,
          "sameSite", e.sameSite.isEmpty() ? null : e.sameSite,
          "expires", e.isSession() ? 0L : Math.max(1L, (long) e.expiresSec)));
    }
    return jar.toString();
  }

  private static List<Entry> selected(List<Entry> cookies, JSONArray indexes) {
    List<Entry> result = new ArrayList<>();
    boolean[] seen = new boolean[cookies.size()];
    for (int i = 0; i < indexes.length(); i++) {
      JSONObject row = indexes.optJSONObject(i);
      int at = row == null ? -1 : row.optInt("value", -1);
      if (at < 0 || at >= cookies.size() || seen[at]) return Collections.emptyList();
      Entry e = cookies.get(at);
      if (!e.name.equals(row.optString("name")) || !e.path.equals(row.optString("path"))
          || !e.cleanDomain().equalsIgnoreCase(row.optString("domain"))
          || e.hostOnly == row.optBoolean("include_subdomains", e.hostOnly)) return Collections.emptyList();
      seen[at] = true;
      result.add(e);
    }
    return result;
  }

  /** Merge this import batch only. Chromium still owns all pre-existing profile cookies. */
  static List<Entry> mergeImport(List<Entry> incoming) {
    if (incoming == null || incoming.isEmpty()) return Collections.emptyList();
    List<Entry> valid = new ArrayList<>();
    for (Entry e : incoming) {
      if (e.value.indexOf(';') >= 0 || e.expiresSec > 253402300799L
          || (e.name.startsWith("__Secure-") && !e.secure)
          || (e.name.startsWith("__Host-") && (!e.secure || !e.hostOnly || !"/".equals(e.path)))) continue;
      valid.add(e);
    }
    if (PocketRustCore.isNativeActive()) {
      JSONArray merged = PocketRustCore.mergeCookies("[]", scopeJson(valid), MAX_COOKIES);
      if (merged != null) return selected(valid, merged);
      // Never bypass a native scope rejection through the less complete Java policy.
      if (PocketRustCore.isNativeActive()) return Collections.emptyList();
    }
    long now = System.currentTimeMillis() / 1000;
    Map<String, Entry> merged = new LinkedHashMap<>();
    for (Entry e : valid) {
      String key = e.name + '\0' + e.cleanDomain().toLowerCase(Locale.ROOT) + '\0' + e.path;
      merged.remove(key);
      if (e.isSession() || (long) e.expiresSec > now) merged.put(key, e);
    }
    List<Entry> result = new ArrayList<>(merged.values());
    return result.subList(Math.max(0, result.size() - MAX_COOKIES), result.size());
  }

  static List<Entry> filterBySite(List<Entry> cookies, String url) {
    if (cookies == null || cookies.isEmpty() || url == null) return Collections.emptyList();
    URI uri;
    try { uri = URI.create(url); } catch (IllegalArgumentException invalid) { return Collections.emptyList(); }
    boolean https = "https".equalsIgnoreCase(uri.getScheme());
    if ((!https && !"http".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
        || uri.getRawUserInfo() != null || uri.getPort() > 65535) return Collections.emptyList();
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    String path = uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
    long now = System.currentTimeMillis() / 1000;
    List<Entry> matched = new ArrayList<>();
    for (Entry e : cookies) {
      String cd = e.cleanDomain().toLowerCase(Locale.ROOT);
      if (!cd.equals(host) && (e.hostOnly || !host.endsWith("." + cd))) continue;
      if ((e.secure && !https) || (!e.isSession() && (long) e.expiresSec <= now)) continue;
      if (path.equals(e.path) || path.startsWith(e.path.endsWith("/") ? e.path : e.path + "/")) matched.add(e);
    }
    if (!matched.isEmpty() && PocketRustCore.isNativeActive()) {
      JSONArray filtered = PocketRustCore.filterCookiesForUrl(scopeJson(matched), url, now);
      if (filtered != null) return selected(matched, filtered);
      if (PocketRustCore.isNativeActive()) return Collections.emptyList();
    }
    matched.sort(Comparator.comparingInt((Entry e) -> e.path.length()).reversed());
    return matched;
  }

  static Set<String> distinctDomains(List<Entry> cookies) {
    if (cookies == null || cookies.isEmpty()) return Collections.emptySet();
    LinkedHashSet<String> set = new LinkedHashSet<>();
    for (Entry e : cookies) {
      String cd = e.cleanDomain().toLowerCase(Locale.ROOT);
      if (!cd.isEmpty()) set.add(cd);
    }
    return set;
  }

  /** Exports standard Chrome Cookie-Editor / AdsPower compatible JSON array. */
  static String toJson(List<Entry> cookies) {
    StringBuilder sb = new StringBuilder();
    sb.append("[\n");
    if (cookies != null) {
      int limit = Math.min(cookies.size(), MAX_COOKIES);
      for (int i = 0; i < limit; i++) {
        Entry e = cookies.get(i);
        if (i > 0) sb.append(",\n");
        sb.append("  {");
        sb.append("\"name\":").append(jsonStr(e.name)).append(',');
        sb.append("\"value\":").append(jsonStr(e.value)).append(',');
        sb.append("\"domain\":").append(jsonStr(e.domain)).append(',');
        sb.append("\"path\":").append(jsonStr(e.path)).append(',');
        sb.append("\"secure\":").append(e.secure).append(',');
        sb.append("\"httpOnly\":").append(e.httpOnly).append(',');
        sb.append("\"hostOnly\":").append(e.hostOnly).append(',');
        sb.append("\"session\":").append(e.isSession()).append(',');
        sb.append("\"sameSite\":").append(jsonStr(toEditorSameSite(e.sameSite)));
        if (!e.isSession()) {
          sb.append(",\"expirationDate\":").append(formatExpiry(e.expiresSec));
        }
        sb.append('}');
      }
    }
    sb.append("\n]");
    return sb.toString();
  }

  /** Exports standard Netscape HTTP Cookie File text. */
  static String toNetscape(List<Entry> cookies) {
    StringBuilder sb = new StringBuilder();
    sb.append("# Netscape HTTP Cookie File\n");
    sb.append("# Exported by PocketChat\n\n");
    if (cookies != null) {
      int limit = Math.min(cookies.size(), MAX_COOKIES);
      for (int i = 0; i < limit; i++) {
        Entry e = cookies.get(i);
        if (e.httpOnly) sb.append("#HttpOnly_");
        boolean includeSub = !e.hostOnly || e.domain.startsWith(".");
        String dom = (includeSub && !e.domain.startsWith(".")) ? ("." + e.domain) : e.domain;
        long exp = e.isSession() ? 0L : Math.round(e.expiresSec);
        sb.append(dom).append('\t')
          .append(includeSub ? "TRUE" : "FALSE").append('\t')
          .append(e.path).append('\t')
          .append(e.secure ? "TRUE" : "FALSE").append('\t')
          .append(exp).append('\t')
          .append(e.name).append('\t')
          .append(e.value).append('\n');
      }
    }
    return sb.toString();
  }

  /** Builds the target origin+path URL for CefriumCookieManager.setCookie(). */
  static String targetUrl(Entry e) {
    if (e == null) return "";
    String cleanDom = e.cleanDomain();
    if (cleanDom.isEmpty()) return "";
    return (e.secure ? "https://" : "http://") + cleanDom + e.path;
  }

  /** Builds a standards-compliant Set-Cookie header accepted by CefriumCookieManager.setCookie(). */
  static String toSetCookieHeader(Entry e) {
    if (e == null || e.name.isEmpty()) return "";
    StringBuilder sb = new StringBuilder();
    sb.append(e.name).append('=').append(e.value);
    if (!e.hostOnly && !e.domain.isEmpty()) {
      sb.append("; Domain=").append(e.domain);
    }
    sb.append("; Path=").append(e.path);
    if (e.secure) sb.append("; Secure");
    if (e.httpOnly) sb.append("; HttpOnly");
    if (!e.sameSite.isEmpty()) sb.append("; SameSite=").append(e.sameSite);
    if (!e.isSession()) {
      long sec = Math.round(e.expiresSec);
      String rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME.format(Instant.ofEpochSecond(sec).atOffset(ZoneOffset.UTC));
      sb.append("; Expires=").append(rfc1123);
    }
    return sb.toString();
  }

  /** Builds Chromium CDP Storage.setCookies / Network.setCookies JSON parameter object. */
  static String toCdpSetCookiesParams(List<Entry> cookies) {
    StringBuilder sb = new StringBuilder();
    sb.append("{\"cookies\":[");
    if (cookies != null) {
      int written = 0;
      for (int i = 0; i < cookies.size() && written < MAX_COOKIES; i++) {
        Entry e = cookies.get(i);
        String cleanDom = e.cleanDomain();
        if (cleanDom.isEmpty() || e.name.isEmpty()) continue;
        if (written > 0) sb.append(',');
        String url = (e.secure ? "https://" : "http://") + cleanDom + e.path;
        sb.append('{');
        sb.append("\"name\":").append(jsonStr(e.name)).append(',');
        sb.append("\"value\":").append(jsonStr(e.value)).append(',');
        sb.append("\"url\":").append(jsonStr(url)).append(',');
        if (!e.hostOnly) {
          sb.append("\"domain\":").append(jsonStr(e.domain)).append(',');
        }
        sb.append("\"path\":").append(jsonStr(e.path)).append(',');
        sb.append("\"secure\":").append(e.secure).append(',');
        sb.append("\"httpOnly\":").append(e.httpOnly);
        if (!e.sameSite.isEmpty()) {
          sb.append(",\"sameSite\":").append(jsonStr(e.sameSite));
        }
        if (!e.isSession()) {
          sb.append(",\"expires\":").append(formatExpiry(e.expiresSec));
        }
        sb.append('}');
        written++;
      }
    }
    sb.append("]}");
    return sb.toString();
  }

  private static String formatExpiry(double sec) {
    long rounded = Math.round(sec);
    if (Math.abs(sec - rounded) < 0.001d) return Long.toString(rounded);
    return String.format(Locale.ROOT, "%.3f", sec);
  }

  private static String sanitizeName(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.isEmpty() || s.length() > 512) return "";
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c <= 0x20 || c == 0x7f || c == ';' || c == '=') return "";
    }
    return s;
  }

  private static String sanitizeValue(String raw) {
    if (raw == null) return "";
    if (raw.length() > 16384) return null;
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c == '\r' || c == '\n' || c == 0) return null;
    }
    return raw;
  }

  private static String sanitizeDomain(String raw) {
    if (raw == null) return "";
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.contains("://")) s = BrowserTrackerBlocker.extractHost(s);
    while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
    if (s.isEmpty() || s.length() > 253) return "";
    String check = s.startsWith(".") ? s.substring(1) : s;
    if (check.isEmpty() || check.indexOf('.') < 0) return "";
    for (int i = 0; i < check.length(); i++) {
      char c = check.charAt(i);
      boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-';
      if (!ok) return "";
    }
    return s;
  }

  private static String sanitizePath(String raw) {
    if (raw == null || raw.trim().isEmpty()) return "/";
    String s = raw.trim();
    if (!s.startsWith("/")) s = "/" + s;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\r' || c == '\n' || c == ';' || c == 0) return "/";
    }
    return s.length() > 1024 ? s.substring(0, 1024) : s;
  }

  private static double parseDouble(String raw, double fallback) {
    if (raw == null || raw.isEmpty()) return fallback;
    try {
      double v = Double.parseDouble(raw);
      return Double.isFinite(v) ? v : fallback;
    } catch (NumberFormatException ignored) {
      return fallback;
    }
  }

  private static String jsonStr(String s) {
    StringBuilder sb = new StringBuilder(s.length() + 2);
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"': sb.append("\\\""); break;
        case '\\': sb.append("\\\\"); break;
        case '\b': sb.append("\\b"); break;
        case '\f': sb.append("\\f"); break;
        case '\n': sb.append("\\n"); break;
        case '\r': sb.append("\\r"); break;
        case '\t': sb.append("\\t"); break;
        default:
          if (c < 0x20) sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
          else sb.append(c);
      }
    }
    sb.append('"');
    return sb.toString();
  }

  // --- Minimal RFC-8259 JSON parser (pure JDK, zero external deps) ---
  @SuppressWarnings("unchecked")
  private static List<Entry> parseJsonCookies(String json) {
    try {
      Object parsed = new MiniJson(json).parseValue();
      List<Object> arr = extractCookieArray(parsed);
      if (arr == null || arr.isEmpty()) return Collections.emptyList();
      List<Entry> out = new ArrayList<>();
      for (Object item : arr) {
        if (out.size() >= MAX_COOKIES) break;
        if (!(item instanceof Map)) continue;
        Map<String, Object> m = (Map<String, Object>) item;
        // Cefrium's import API has no partition-key argument. Never broaden
        // a partitioned cookie into an ordinary cross-site session.
        if (m.get("partitionKey") != null || asBool(m.get("partitionKeyOpaque"), false)
            || asBool(m.get("partitioned"), false)) continue;
        String name = sanitizeName(asString(m.get("name")));
        String value = sanitizeValue(asString(m.get("value")));
        String dom = sanitizeDomain(asString(m.get("domain")));
        if (dom.isEmpty()) dom = sanitizeDomain(asString(m.get("url")));
        if (name.isEmpty() || dom.isEmpty() || value == null) continue;
        String path = sanitizePath(asString(m.get("path")));
        boolean secure = asBool(m.get("secure"), false);
        boolean httpOnly = asBool(m.get("httpOnly"), false);
        boolean hostOnly = m.containsKey("hostOnly") ? asBool(m.get("hostOnly"), !dom.startsWith(".")) : !dom.startsWith(".");
        String sameSite = normalizeSameSite(asString(m.get("sameSite")));
        double exp = -1d;
        boolean session = asBool(m.get("session"), false);
        if (!session) {
          if (m.containsKey("expirationDate")) exp = asDouble(m.get("expirationDate"), -1d);
          else if (m.containsKey("expires")) exp = asDouble(m.get("expires"), -1d);
          else if (m.containsKey("expiry")) exp = asDouble(m.get("expiry"), -1d);
          // Convert millisecond epoch timestamps if someone pasted ms instead of seconds
          if (exp > 10_000_000_000d) exp = exp / 1000.0d;
        }
        out.add(new Entry(name, value, dom, path, secure, httpOnly, hostOnly, sameSite, exp));
      }
      return out;
    } catch (RuntimeException invalid) {
      return Collections.emptyList();
    }
  }

  @SuppressWarnings("unchecked")
  private static List<Object> extractCookieArray(Object node) {
    if (node instanceof List) return (List<Object>) node;
    if (node instanceof Map) {
      Map<String, Object> m = (Map<String, Object>) node;
      if (m.get("cookies") instanceof List) return (List<Object>) m.get("cookies");
      if (m.get("result") instanceof Map) {
        Map<String, Object> r = (Map<String, Object>) m.get("result");
        if (r.get("cookies") instanceof List) return (List<Object>) r.get("cookies");
      }
    }
    return null;
  }

  private static String asString(Object o) {
    return o == null ? "" : String.valueOf(o);
  }

  private static boolean asBool(Object o, boolean fallback) {
    if (o instanceof Boolean) return (Boolean) o;
    if (o instanceof String) {
      String s = ((String) o).trim();
      if ("true".equalsIgnoreCase(s)) return true;
      if ("false".equalsIgnoreCase(s)) return false;
    }
    return fallback;
  }

  private static double asDouble(Object o, double fallback) {
    if (o instanceof Number) {
      double v = ((Number) o).doubleValue();
      return Double.isFinite(v) ? v : fallback;
    }
    if (o instanceof String) return parseDouble(((String) o).trim(), fallback);
    return fallback;
  }

  private static final class MiniJson {
    private final String s;
    private final int len;
    private int pos;

    MiniJson(String s) { this.s = s; this.len = s.length(); }

    Object parseValue() {
      skipWs();
      if (pos >= len) throw new IllegalArgumentException("EOF");
      char c = s.charAt(pos);
      if (c == '{') return parseObject();
      if (c == '[') return parseArray();
      if (c == '"') return parseString();
      if (c == 't' && s.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
      if (c == 'f' && s.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
      if (c == 'n' && s.startsWith("null", pos)) { pos += 4; return null; }
      return parseNumber();
    }

    private Map<String, Object> parseObject() {
      pos++; // '{'
      Map<String, Object> m = new LinkedHashMap<>();
      skipWs();
      if (pos < len && s.charAt(pos) == '}') { pos++; return m; }
      while (pos < len) {
        skipWs();
        String k = parseString();
        skipWs();
        if (pos >= len || s.charAt(pos) != ':') throw new IllegalArgumentException("Expected :");
        pos++;
        Object v = parseValue();
        m.put(k, v);
        skipWs();
        if (pos < len && s.charAt(pos) == ',') { pos++; continue; }
        if (pos < len && s.charAt(pos) == '}') { pos++; return m; }
        throw new IllegalArgumentException("Expected , or }");
      }
      throw new IllegalArgumentException("Unterminated object");
    }

    private List<Object> parseArray() {
      pos++; // '['
      List<Object> list = new ArrayList<>();
      skipWs();
      if (pos < len && s.charAt(pos) == ']') { pos++; return list; }
      while (pos < len) {
        list.add(parseValue());
        skipWs();
        if (pos < len && s.charAt(pos) == ',') { pos++; continue; }
        if (pos < len && s.charAt(pos) == ']') { pos++; return list; }
        throw new IllegalArgumentException("Expected , or ]");
      }
      throw new IllegalArgumentException("Unterminated array");
    }

    private String parseString() {
      if (pos >= len || s.charAt(pos) != '"') throw new IllegalArgumentException("Expected \"");
      pos++;
      StringBuilder sb = new StringBuilder();
      while (pos < len) {
        char c = s.charAt(pos++);
        if (c == '"') return sb.toString();
        if (c == '\\') {
          if (pos >= len) throw new IllegalArgumentException("Unterminated escape");
          char e = s.charAt(pos++);
          switch (e) {
            case '"': sb.append('"'); break;
            case '\\': sb.append('\\'); break;
            case '/': sb.append('/'); break;
            case 'b': sb.append('\b'); break;
            case 'f': sb.append('\f'); break;
            case 'n': sb.append('\n'); break;
            case 'r': sb.append('\r'); break;
            case 't': sb.append('\t'); break;
            case 'u':
              if (pos + 4 > len) throw new IllegalArgumentException("Bad unicode");
              sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
              pos += 4;
              break;
            default: sb.append(e);
          }
        } else {
          sb.append(c);
        }
      }
      throw new IllegalArgumentException("Unterminated string");
    }

    private Number parseNumber() {
      int start = pos;
      if (pos < len && s.charAt(pos) == '-') pos++;
      while (pos < len) {
        char c = s.charAt(pos);
        if ((c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') pos++;
        else break;
      }
      return Double.parseDouble(s.substring(start, pos));
    }

    private void skipWs() {
      while (pos < len) {
        char c = s.charAt(pos);
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') pos++;
        else break;
      }
    }
  }
}
