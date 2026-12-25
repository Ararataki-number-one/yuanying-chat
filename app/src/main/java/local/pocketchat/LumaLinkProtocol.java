package local.pocketchat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-JVM implementation of LumaPocket Sync v2.0 wire protocol, normalization policies,
 * and offline {@code .lpenv} (gzip + age v1) bundle codec.
 *
 * <p>Matches {@code LumaBrowse-v2/src-tauri/src/sync/node.rs} and {@code docs/SYNC_PROTOCOL_V2.md}
 * byte-for-byte. All protocol string literals containing dots are centralized here so Kotlin
 * UI code stays clean for {@code tools/verify-glasmio-icons.py}.
 */
final class LumaLinkProtocol {
  private LumaLinkProtocol() {}

  static final String PROTOCOL_VERSION = "2.0";
  static final String APP_NAME = "PocketChat";
  static final String PLATFORM_ANDROID = "android";

  static final String ALPN_PAIR = "/lumapocket/pair/1";
  static final String ALPN_RPC = "/lumapocket/rpc/1";
  static final String ALPN_PROXY = "/lumapocket/proxy/1";

  static final byte[] ALPN_PAIR_BYTES = ALPN_PAIR.getBytes(StandardCharsets.US_ASCII);
  static final byte[] ALPN_RPC_BYTES = ALPN_RPC.getBytes(StandardCharsets.US_ASCII);
  static final byte[] ALPN_PROXY_BYTES = ALPN_PROXY.getBytes(StandardCharsets.US_ASCII);

  static final long CLOSE_CODE_UNTRUSTED = 403L;
  static final long CLOSE_CODE_UNSUPPORTED_ALPN = 404L;

  static final int MAX_RPC_FRAME_BYTES = 8 * 1024 * 1024;
  static final int MAX_LPENV_DECOMPRESSED_BYTES = 32 * 1024 * 1024;
  static final int MAX_COOKIES_PER_ENV = 2000;
  static final int PAIRING_CODE_LEN = 32;

  static final String SCHEMA_ENV_V2 = "lumapocket.env.v2";
  static final String SCHEMA_BUNDLE_V2 = "lumapocket.bundle.v2";
  static final String LPENV_EXTENSION = ".lpenv";

  // Phase 1 RPC methods
  static final String METHOD_DEVICE_INFO = "device.info";
  static final String METHOD_ENV_LIST = "env.list";
  static final String METHOD_ENV_PULL = "env.pull";
  static final String METHOD_ENV_PUSH = "env.push";
  static final String METHOD_ENV_HANDOFF_ACQUIRE = "env.handoff_acquire";
  static final String METHOD_VAULT_SYNC = "vault.sync";

  // Phase 1 capabilities
  static final String CAP_SYNCED_BROWSER = "synced_browser";
  static final String CAP_PROXY_TUNNEL = "proxy_tunnel";
  static final String CAP_VAULT_SYNC = "vault_sync";

  static final String CONFLICT_SUFFIX = "（冲突副本）";

  // ---- Framing: [u32 BE length][UTF-8 JSON], 1 <= len <= 8 MiB ----

  static byte[] encodeFrame(byte[] payload) throws IOException {
    if (payload == null || payload.length == 0) throw new IOException("Refusing to encode empty RPC frame");
    if (payload.length > MAX_RPC_FRAME_BYTES) {
      throw new IOException("RPC frame exceeds 8 MiB limit: " + payload.length);
    }
    byte[] out = new byte[4 + payload.length];
    int len = payload.length;
    out[0] = (byte) (len >>> 24);
    out[1] = (byte) (len >>> 16);
    out[2] = (byte) (len >>> 8);
    out[3] = (byte) len;
    System.arraycopy(payload, 0, out, 4, len);
    return out;
  }

  static byte[] encodeJsonFrame(JSONObject obj) throws IOException {
    if (obj == null) throw new IOException("JSON frame object is null");
    return encodeFrame(obj.toString().getBytes(StandardCharsets.UTF_8));
  }

  static int decodeFrameLengthHeader(byte[] header4) throws IOException {
    if (header4 == null || header4.length != 4) throw new IOException("Invalid frame length header");
    long len = ((long) (header4[0] & 0xFF) << 24)
        | ((long) (header4[1] & 0xFF) << 16)
        | ((long) (header4[2] & 0xFF) << 8)
        | ((long) (header4[3] & 0xFF));
    if (len <= 0 || len > MAX_RPC_FRAME_BYTES) {
      throw new IOException("Incoming RPC frame length out of bounds: " + len);
    }
    return (int) len;
  }

  static void writeFrame(OutputStream out, byte[] payload) throws IOException {
    out.write(encodeFrame(payload));
    out.flush();
  }

  static byte[] readFrame(InputStream in) throws IOException {
    byte[] hdr = readExact(in, 4);
    int len = decodeFrameLengthHeader(hdr);
    return readExact(in, len);
  }

  static JSONObject readJsonFrame(InputStream in) throws IOException {
    byte[] raw = readFrame(in);
    try {
      return new JSONObject(new String(raw, StandardCharsets.UTF_8));
    } catch (JSONException e) {
      throw new IOException("Invalid JSON in RPC frame", e);
    }
  }

  private static byte[] readExact(InputStream in, int length) throws IOException {
    byte[] buf = new byte[length];
    int off = 0;
    while (off < length) {
      int n = in.read(buf, off, length - off);
      if (n < 0) throw new IOException("Unexpected EOF while reading frame");
      off += n;
    }
    return buf;
  }

  // ---- Pairing QR URI: lumapocket://pair/v2?... ----

  static final class PairingUri {
    final String nodeId;
    final String code;
    final String relayUrl;
    final List<String> addrs;
    final String name;
    final long expiresAtSec;

    PairingUri(String nodeId, String code, String relayUrl, List<String> addrs, String name, long expiresAtSec) {
      this.nodeId = nodeId;
      this.code = code;
      this.relayUrl = relayUrl == null ? "" : relayUrl;
      this.addrs = addrs == null ? List.of() : List.copyOf(addrs);
      this.name = (name == null || name.isBlank()) ? "LumaBrowse" : name.trim();
      this.expiresAtSec = expiresAtSec;
    }

    boolean isExpired(long nowSec) {
      return expiresAtSec > 0 && nowSec > expiresAtSec;
    }
  }

  static boolean looksLikePairingUri(String raw) {
    if (raw == null) return false;
    String lower = raw.trim().toLowerCase(Locale.ROOT);
    return lower.startsWith("lumapocket://pair/v2?") || lower.startsWith("lumapocket://pair/v2");
  }

  static String buildPairingUri(String nodeId, String code, String relayUrl, List<String> addrs,
      String deviceName, long expiresAtSec) {
    StringBuilder sb = new StringBuilder("lumapocket://pair/v2?");
    appendQuery(sb, "node", nodeId == null ? "" : nodeId.trim(), true);
    appendQuery(sb, "code", code == null ? "" : code.trim(), false);
    appendQuery(sb, "relay", relayUrl == null ? "" : relayUrl.trim(), false);
    String addrsCsv = addrs == null ? "" : String.join(",", addrs);
    appendQuery(sb, "addrs", addrsCsv, false);
    appendQuery(sb, "name", deviceName == null ? "PocketChat" : deviceName.trim(), false);
    appendQuery(sb, "exp", Long.toString(expiresAtSec), false);
    return sb.toString();
  }

  static PairingUri parsePairingUri(String raw) throws IOException {
    if (raw == null) throw new IOException("配对链接为空");
    String s = raw.trim();
    if (s.length() > 4096) throw new IOException("配对链接过长");
    int q = s.indexOf('?');
    if (q < 0) throw new IOException("配对链接缺少参数");
    String prefix = s.substring(0, q).toLowerCase(Locale.ROOT);
    if (!"lumapocket://pair/v2".equals(prefix)) {
      throw new IOException("不是有效的 lumapocket://pair/v2 配对链接");
    }
    String query = s.substring(q + 1);
    String node = "";
    String code = "";
    String relay = "";
    String addrsRaw = "";
    String name = "LumaBrowse";
    long exp = -1L;

    for (String pair : query.split("&")) {
      if (pair.isEmpty()) continue;
      int eq = pair.indexOf('=');
      String k = urlDecode(eq >= 0 ? pair.substring(0, eq) : pair);
      String v = eq >= 0 ? urlDecode(pair.substring(eq + 1)) : "";
      switch (k) {
        case "node": node = v.trim(); break;
        case "code": code = v.trim(); break;
        case "relay": relay = v.trim(); break;
        case "addrs": addrsRaw = v.trim(); break;
        case "name": if (!v.trim().isEmpty()) name = v.trim(); break;
        case "exp":
          try { exp = Long.parseLong(v.trim()); } catch (NumberFormatException bad) {
            throw new IOException("配对链接过期时间无效");
          }
          break;
        default: break;
      }
    }
    if (!isValidEndpointId(node)) throw new IOException("配对链接中的节点公钥格式无效");
    if (!isValidPairingCode(code)) throw new IOException("配对码格式无效（需 32 位字母数字）");
    if (exp <= 0) throw new IOException("配对链接缺少有效期");
    if (!relay.isEmpty() && !relay.startsWith("https://") && !relay.startsWith("http://")) {
      throw new IOException("中继地址格式无效");
    }

    List<String> addrs = new ArrayList<>();
    if (!addrsRaw.isEmpty()) {
      for (String part : addrsRaw.split(",")) {
        String trimmed = part.trim();
        if (isValidSocketAddr(trimmed)) addrs.add(trimmed);
      }
    }
    return new PairingUri(node.toLowerCase(Locale.ROOT), code, relay, addrs, name, exp);
  }

  static boolean isValidEndpointId(String nodeId) {
    if (nodeId == null) return false;
    String s = nodeId.trim();
    // Iroh 1.7 EndpointId displays as 64 lowercase hex characters (32-byte Ed25519 public key).
    if (s.length() != 64) return false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
    }
    return true;
  }

  static boolean isValidPairingCode(String code) {
    if (code == null || code.length() != PAIRING_CODE_LEN) return false;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
      if (!ok) return false;
    }
    return true;
  }

  static boolean isValidSocketAddr(String addr) {
    if (addr == null || addr.isEmpty() || addr.length() > 128) return false;
    int colon = addr.lastIndexOf(':');
    if (colon <= 0 || colon >= addr.length() - 1) return false;
    String host = addr.substring(0, colon);
    String portStr = addr.substring(colon + 1);
    try {
      int port = Integer.parseInt(portStr);
      if (port < 1 || port > 65535) return false;
    } catch (NumberFormatException bad) {
      return false;
    }
    if (host.startsWith("[") && host.endsWith("]")) {
      return host.length() > 3 && host.indexOf(':') > 0;
    }
    return host.indexOf(' ') < 0 && host.indexOf('/') < 0;
  }

  // ---- Wire JSON builders & parsers ----

  static boolean isRoutableSocketAddr(String addr) {
    if (!isValidSocketAddr(addr)) return false;
    return !addr.startsWith("0.0.0.0:") && !addr.startsWith("[::]:");
  }

  static JSONObject buildPairRequest(String code, String deviceName) {
    return buildPairRequest(code, deviceName, "", List.of());
  }

  static JSONObject buildPairRequest(String code, String deviceName, String relayUrl, List<String> addrs) {
    JSONArray addrArr = new JSONArray();
    if (addrs != null) {
      java.util.LinkedHashSet<String> dedup = new java.util.LinkedHashSet<>();
      for (String raw : addrs) {
        if (raw == null) continue;
        String trimmed = raw.trim();
        if (isRoutableSocketAddr(trimmed) && dedup.add(trimmed)) {
          addrArr.put(trimmed);
        }
      }
    }
    JSONObject obj = J.obj(
        "code", code,
        "name", deviceName == null ? "PocketChat Android" : deviceName,
        "platform", PLATFORM_ANDROID,
        "addrs", addrArr);
    String cleanRelay = relayUrl == null ? "" : relayUrl.trim();
    if (!cleanRelay.isEmpty()) {
      try { obj.put("relayUrl", cleanRelay); } catch (JSONException ignored) {}
    }
    return obj;
  }

  /** Extracts {@code env.pull} / {@code env.handoff_acquire} payload from either wrapped {@code {payload: {...}}} or top-level {@code {syncUuid: ...}}. */
  static JSONObject extractEnvPayload(JSONObject resultObj) {
    if (resultObj == null) return null;
    JSONObject payload = resultObj.optJSONObject("payload");
    if (payload == null && resultObj.has("syncUuid")) payload = resultObj;
    return payload;
  }

  /** Extracts {@code vault.sync} array preferring canonical {@code items} key with {@code entries} fallback. */
  static JSONArray extractVaultItems(JSONObject obj) {
    if (obj == null) return null;
    JSONArray items = obj.optJSONArray("items");
    return items != null ? items : obj.optJSONArray("entries");
  }

  static JSONObject buildRpcRequest(String id, String method, JSONObject params) {
    return J.obj("id", id == null ? "req-1" : id, "method", method,
        "params", params == null ? new JSONObject() : params);
  }

  static JSONObject buildRpcOk(String id, Object result) {
    return J.obj("id", id == null ? "" : id, "ok", true, "result", result == null ? new JSONObject() : result);
  }

  static JSONObject buildRpcErr(String id, String code, String message) {
    return J.obj("id", id == null ? "" : id, "ok", false,
        "error", J.obj("code", code == null ? "error" : code, "message", message == null ? "" : message));
  }

  static JSONObject buildDeviceInfoResult(String nodeId, String deviceName, String appVersion) {
    JSONArray caps = new JSONArray();
    caps.put(CAP_SYNCED_BROWSER);
    caps.put(CAP_PROXY_TUNNEL);
    caps.put(CAP_VAULT_SYNC);
    return J.obj(
        "nodeId", nodeId == null ? "" : nodeId,
        "deviceName", deviceName == null ? "PocketChat Android" : deviceName,
        "platform", PLATFORM_ANDROID,
        "appName", APP_NAME,
        "appVersion", appVersion == null ? "4.5.0" : appVersion,
        "protocolVersion", PROTOCOL_VERSION,
        "capabilities", caps);
  }

  static JSONObject buildProxyOpenRequest(String syncUuid, String host, int port) {
    return J.obj("syncUuid", syncUuid == null ? "" : syncUuid,
        "host", host == null ? "" : host,
        "port", port);
  }

  // ---- Cookie Normalization (SYNC_PROTOCOL_V2 §4.2) ----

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

  /** Converts PocketChat's {@link BrowserCookieCodec.Entry} list to Sync v2 normalized cookies. */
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

  // ---- Vault & 2FA Normalization + Conflict-Copy & Tombstone Merge ----

  static final class SyncVaultEntry {
    final String id;
    final String title;
    final String url;
    final String domain;
    final String username;
    final String password;
    final String totpSecret;
    final String note;
    final long updatedAtMs;
    final boolean deleted;

    SyncVaultEntry(String id, String title, String url, String domain, String username,
        String password, String totpSecret, String note, long updatedAtMs, boolean deleted) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      this.title = title == null ? "" : title.trim();
      this.url = url == null ? "" : url.trim();
      this.domain = domain == null ? "" : domain.trim().toLowerCase(Locale.ROOT);
      this.username = username == null ? "" : username.trim();
      this.password = password == null ? "" : password;
      this.totpSecret = normalizeTotpSecret(totpSecret);
      this.note = note == null ? "" : note.trim();
      this.updatedAtMs = Math.max(0L, updatedAtMs);
      this.deleted = deleted;
    }

    JSONObject toJson() {
      return J.obj(
          "id", id,
          "title", title,
          "url", url,
          "domain", domain,
          "username", username,
          "password", password,
          "totpSecret", totpSecret,
          "note", note,
          "updatedAtMs", updatedAtMs,
          "deleted", deleted);
    }

    static SyncVaultEntry fromJson(JSONObject obj) {
      if (obj == null) return null;
      return new SyncVaultEntry(
          obj.optString("id", ""),
          obj.optString("title", ""),
          obj.optString("url", ""),
          obj.optString("domain", ""),
          obj.optString("username", ""),
          obj.optString("password", ""),
          obj.optString("totpSecret", ""),
          obj.optString("note", ""),
          obj.optLong("updatedAtMs", 0L),
          obj.optBoolean("deleted", false));
    }

    boolean sameSecretContent(SyncVaultEntry other) {
      if (other == null) return false;
      return username.equals(other.username)
          && password.equals(other.password)
          && totpSecret.equals(other.totpSecret)
          && title.equals(other.title)
          && url.equals(other.url)
          && domain.equals(other.domain)
          && note.equals(other.note);
    }
  }

  /** Extracts raw Base32 secret from either an {@code otpauth://totp/...} URI or a raw Base32 string. */
  static String normalizeTotpSecret(String raw) {
    if (raw == null) return "";
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) return "";
    try {
      TotpGenerator.Spec spec = TotpGenerator.parse(trimmed);
      return spec.rawSecret;
    } catch (IllegalArgumentException fallback) {
      return TotpGenerator.normalizeBase32(trimmed);
    }
  }

  static final class VaultMergeResult {
    final List<SyncVaultEntry> merged;
    final int addedCount;
    final int updatedCount;
    final int conflictCopyCount;
    final int deletedCount;

    VaultMergeResult(List<SyncVaultEntry> merged, int addedCount, int updatedCount,
        int conflictCopyCount, int deletedCount) {
      this.merged = merged;
      this.addedCount = addedCount;
      this.updatedCount = updatedCount;
      this.conflictCopyCount = conflictCopyCount;
      this.deletedCount = deletedCount;
    }
  }

  /**
   * Conflict-preserving, tombstone-safe merge for cross-device Vault & 2FA synchronization.
   * Never silently drops passwords or 2FA secrets when both sides modified the same entry ID:
   * keeps the newer timestamp under the primary ID and saves the older differing version as a
   * {@code （冲突副本）} entry with a deterministic conflict ID.
   */
  static VaultMergeResult mergeVaultEntries(List<SyncVaultEntry> local, List<SyncVaultEntry> incoming) {
    Map<String, SyncVaultEntry> out = new LinkedHashMap<>();
    if (local != null) {
      for (SyncVaultEntry e : local) {
        if (e != null) out.put(e.id, e);
      }
    }
    int added = 0, updated = 0, conflicts = 0, deleted = 0;
    if (incoming != null) {
      for (SyncVaultEntry inc : incoming) {
        if (inc == null) continue;
        SyncVaultEntry cur = out.get(inc.id);
        if (cur == null) {
          out.put(inc.id, inc);
          if (inc.deleted) deleted++; else added++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) out.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            out.put(inc.id, inc);
            deleted++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          // Tombstone prevents resurrection unless incoming is strictly newer.
          if (inc.updatedAtMs > cur.updatedAtMs) {
            out.put(inc.id, inc);
            updated++;
          }
          continue;
        }
        // Both active
        if (cur.sameSecretContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) out.put(inc.id, inc);
          continue;
        }
        SyncVaultEntry winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncVaultEntry loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        out.put(inc.id, winner);
        if (winner == inc) updated++;

        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!out.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.domain : loser.title) + CONFLICT_SUFFIX);
          out.put(conflictId, new SyncVaultEntry(
              conflictId, baseTitle, loser.url, loser.domain, loser.username,
              loser.password, loser.totpSecret, loser.note, loser.updatedAtMs, false));
          conflicts++;
        }
      }
    }
    return new VaultMergeResult(new ArrayList<>(out.values()), added, updated, conflicts, deleted);
  }

  // ---- SyncedEnvPayload & .lpenv (gzip + age v1) Codec ----

  /**
   * Normalizes a {@code SyncedEnvPayload} JSON object while preserving {@code fingerprints.desktop}
   * and {@code fingerprints.mobile} 100% verbatim (zero field stripping or mutation).
   */
  static JSONObject normalizeSyncedEnvPayload(JSONObject raw) throws IOException {
    if (raw == null) throw new IOException("SyncedEnvPayload is null");
    String syncUuid = raw.optString("syncUuid", "").trim();
    if (syncUuid.isEmpty()) throw new IOException("SyncedEnvPayload missing syncUuid");
    JSONObject copy;
    try {
      copy = new JSONObject(raw.toString());
      copy.put("schema", SCHEMA_ENV_V2);
      copy.put("syncUuid", syncUuid);
      copy.put("revision", Math.max(0L, raw.optLong("revision", 0L)));
      copy.put("updatedAtMs", Math.max(0L, raw.optLong("updatedAtMs", System.currentTimeMillis())));
      if (!copy.has("identity") || copy.optJSONObject("identity") == null) {
        copy.put("identity", J.obj("name", "未命名环境"));
      }
      if (!copy.has("fingerprints") || copy.optJSONObject("fingerprints") == null) {
        copy.put("fingerprints", new JSONObject());
      }
      if (copy.has("cookies")) {
        copy.put("cookies", normalizeSyncCookies(copy.optJSONArray("cookies")));
      } else {
        copy.put("cookies", new JSONArray());
      }
      if (copy.has("vault") && copy.optJSONArray("vault") != null) {
        JSONArray inVault = copy.optJSONArray("vault");
        JSONArray normVault = new JSONArray();
        for (int i = 0; i < inVault.length(); i++) {
          SyncVaultEntry e = SyncVaultEntry.fromJson(inVault.optJSONObject(i));
          if (e != null) normVault.put(e.toJson());
        }
        copy.put("vault", normVault);
      } else {
        copy.put("vault", new JSONArray());
      }
      if (!copy.has("bookmarks") || copy.optJSONArray("bookmarks") == null) {
        copy.put("bookmarks", new JSONArray());
      }
      if (!copy.has("tabs") || copy.optJSONObject("tabs") == null) {
        copy.put("tabs", J.obj("activeIndex", 0, "urls", new JSONArray()));
      }
    } catch (JSONException e) {
      throw new IOException("Malformed SyncedEnvPayload JSON", e);
    }
    return copy;
  }

  /**
   * Merges an updated local mobile view back into a stored payload while guaranteeing that
   * {@code fingerprints.desktop} is preserved byte-for-byte (never mutated or stripped by Android).
   */
  static JSONObject preserveDesktopFingerprint(JSONObject existingPayload, JSONObject updatedPayload)
      throws IOException {
    JSONObject normalized = normalizeSyncedEnvPayload(updatedPayload);
    if (existingPayload == null) return normalized;
    JSONObject existingFp = existingPayload.optJSONObject("fingerprints");
    if (existingFp != null && existingFp.has("desktop") && !existingFp.isNull("desktop")) {
      try {
        JSONObject fp = normalized.optJSONObject("fingerprints");
        if (fp == null) {
          fp = new JSONObject();
          normalized.put("fingerprints", fp);
        }
        Object desktopRaw = existingFp.get("desktop");
        fp.put("desktop", desktopRaw instanceof JSONObject
            ? new JSONObject(desktopRaw.toString())
            : desktopRaw);
      } catch (JSONException e) {
        throw new IOException("Failed to preserve desktop fingerprint", e);
      }
    }
    return normalized;
  }

  static final class LpenvBundle {
    final long exportedAtMs;
    final List<JSONObject> environments;

    LpenvBundle(long exportedAtMs, List<JSONObject> environments) {
      this.exportedAtMs = exportedAtMs;
      this.environments = environments == null ? List.of() : List.copyOf(environments);
    }

    String summaryText() {
      int cookies = 0, vault = 0, bookmarks = 0;
      for (JSONObject env : environments) {
        JSONArray c = env.optJSONArray("cookies");
        JSONArray v = env.optJSONArray("vault");
        JSONArray b = env.optJSONArray("bookmarks");
        if (c != null) cookies += c.length();
        if (v != null) vault += v.length();
        if (b != null) bookmarks += b.length();
      }
      return environments.size() + " 个环境 · " + cookies + " 条 Cookie · " + vault + " 条账号/2FA · " + bookmarks + " 个书签";
    }
  }

  /** Encodes an {@code LpenvBundle} as gzipped {@code lumapocket.bundle.v2} JSON encrypted with age v1 scrypt. */
  static byte[] encryptLpenvWithPassphrase(List<JSONObject> environments, char[] passphrase) throws IOException {
    return encryptLpenvWithPassphrase(environments, passphrase, AgeV1Codec.DEFAULT_SCRYPT_WORK_FACTOR);
  }

  static byte[] encryptLpenvWithPassphrase(List<JSONObject> environments, char[] passphrase, int workFactor)
      throws IOException {
    byte[] gz = serializeAndGzipLpenv(environments);
    try {
      return AgeV1Codec.encryptWithPassphrase(gz, passphrase, workFactor);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  /** Encodes an {@code LpenvBundle} encrypted for one or more {@code age1...} X25519 recipients. */
  static byte[] encryptLpenvWithX25519(List<JSONObject> environments, List<String> recipients) throws IOException {
    byte[] gz = serializeAndGzipLpenv(environments);
    try {
      return AgeV1Codec.encryptWithX25519Recipients(gz, recipients);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  /** Decrypts a passphrase-encrypted {@code .lpenv} file and validates {@code lumapocket.bundle.v2}. */
  static LpenvBundle decryptLpenvWithPassphrase(byte[] ciphertext, char[] passphrase) throws IOException {
    byte[] gz = AgeV1Codec.decryptWithPassphrase(ciphertext, passphrase);
    try {
      return gunzipAndParseLpenv(gz);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  /** Decrypts an X25519-encrypted {@code .lpenv} file using an {@code AGE-SECRET-KEY-1...} identity. */
  static LpenvBundle decryptLpenvWithX25519(byte[] ciphertext, String identity) throws IOException {
    byte[] gz = AgeV1Codec.decryptWithX25519Identity(ciphertext, identity);
    try {
      return gunzipAndParseLpenv(gz);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  private static byte[] serializeAndGzipLpenv(List<JSONObject> environments) throws IOException {
    if (environments == null || environments.isEmpty()) {
      throw new IOException("Cannot export empty .lpenv bundle");
    }
    JSONArray arr = new JSONArray();
    for (JSONObject env : environments) {
      arr.put(normalizeSyncedEnvPayload(env));
    }
    JSONObject root = J.obj(
        "schema", SCHEMA_BUNDLE_V2,
        "exportedAtMs", System.currentTimeMillis(),
        "environments", arr);
    byte[] jsonBytes = root.toString().getBytes(StandardCharsets.UTF_8);
    ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(256, jsonBytes.length / 2));
    try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
      gzip.write(jsonBytes);
    }
    return baos.toByteArray();
  }

  private static LpenvBundle gunzipAndParseLpenv(byte[] maybeGzip) throws IOException {
    byte[] jsonBytes;
    if (maybeGzip.length >= 2 && (maybeGzip[0] == (byte) 0x1f) && (maybeGzip[1] == (byte) 0x8b)) {
      ByteArrayOutputStream baos = new ByteArrayOutputStream();
      try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(maybeGzip))) {
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = gis.read(buf)) > 0) {
          total += n;
          if (total > MAX_LPENV_DECOMPRESSED_BYTES) {
            throw new IOException("Decompressed .lpenv exceeds 32 MiB safety limit");
          }
          baos.write(buf, 0, n);
        }
      }
      jsonBytes = baos.toByteArray();
    } else {
      jsonBytes = maybeGzip;
    }

    try {
      JSONObject root = new JSONObject(new String(jsonBytes, StandardCharsets.UTF_8));
      String schema = root.optString("schema", "");
      if (!SCHEMA_BUNDLE_V2.equals(schema)) {
        throw new IOException("Unsupported .lpenv schema: " + schema);
      }
      long exportedAtMs = root.optLong("exportedAtMs", 0L);
      JSONArray arr = root.optJSONArray("environments");
      if (arr == null || arr.length() == 0) {
        throw new IOException(".lpenv bundle contains no environments");
      }
      List<JSONObject> envs = new ArrayList<>(arr.length());
      for (int i = 0; i < arr.length(); i++) {
        envs.add(normalizeSyncedEnvPayload(arr.optJSONObject(i)));
      }
      return new LpenvBundle(exportedAtMs, envs);
    } catch (JSONException e) {
      throw new IOException("Malformed JSON inside .lpenv bundle", e);
    } finally {
      Arrays.fill(jsonBytes, (byte) 0);
    }
  }

  /** Builds a {@code SyncedEnvPayload} snapshot from a local PocketChat environment slot (for offline .lpenv export). */
  static JSONObject buildLocalSlotPayload(String syncUuid, String name, String group, String note,
      boolean favorite, String homeUrl, List<BrowserCookieCodec.Entry> cookies,
      List<SyncVaultEntry> vaultEntries, JSONArray bookmarks, JSONObject mobileFingerprint,
      String proxyUrl, List<String> openUrls) throws IOException {
    JSONObject identity = J.obj(
        "name", (name == null || name.isBlank()) ? "PocketChat 环境" : name.trim(),
        "group", group == null ? "" : group.trim(),
        "note", note == null ? "" : note.trim(),
        "tags", new JSONArray(),
        "color", 1,
        "favorite", favorite,
        "homeUrl", (homeUrl == null || homeUrl.isBlank()) ? BrowserAddressPolicy.home() : homeUrl.trim(),
        "startupPages", new JSONArray(),
        "restoreTabs", true,
        "pageZoomPercent", 100);

    JSONObject fingerprints = new JSONObject();
    try {
      fingerprints.put("sharedPolicy", J.obj(
          "timezoneMode", "auto",
          "languageMode", "auto",
          "geolocationMode", "prompt",
          "webrtcPolicy", "disabled",
          "doNotTrack", "default",
          "protections", J.obj("canvas", true, "webgl", true, "audio", true, "clientRects", true)));
      if (mobileFingerprint != null) fingerprints.put("mobile", mobileFingerprint);
    } catch (JSONException ignored) {}

    JSONArray vaultArr = new JSONArray();
    if (vaultEntries != null) {
      for (SyncVaultEntry e : vaultEntries) if (e != null) vaultArr.put(e.toJson());
    }

    JSONObject network = J.obj("preferPcTunnel", true, "fallbackMode", "standard");
    if (proxyUrl != null && !proxyUrl.trim().isEmpty()) {
      try {
        java.net.URI u = new java.net.URI(proxyUrl.trim());
        String scheme = u.getScheme() == null ? "http" : u.getScheme().toLowerCase(Locale.ROOT);
        if ("socks".equals(scheme)) scheme = "socks5";
        if (u.getHost() != null && u.getPort() > 0) {
          network.put("standard", J.obj("scheme", scheme, "host", u.getHost(), "port", u.getPort()));
        }
      } catch (Exception ignored) {}
    }

    JSONArray urlArr = new JSONArray();
    if (openUrls != null) {
      for (String u : openUrls) if (u != null && !u.trim().isEmpty()) urlArr.put(u.trim());
    }

    JSONObject payload = J.obj(
        "schema", SCHEMA_ENV_V2,
        "syncUuid", syncUuid,
        "revision", 1L,
        "updatedAtMs", System.currentTimeMillis(),
        "identity", identity,
        "fingerprints", fingerprints,
        "cookies", entriesToSyncCookies(cookies),
        "vault", vaultArr,
        "bookmarks", bookmarks == null ? new JSONArray() : bookmarks,
        "network", network,
        "tabs", J.obj("activeIndex", 0, "urls", urlArr));
    return normalizeSyncedEnvPayload(payload);
  }

  private static void appendQuery(StringBuilder sb, String key, String value, boolean first) {
    if (!first) sb.append('&');
    try {
      sb.append(URLEncoder.encode(key, "UTF-8")).append('=').append(URLEncoder.encode(value, "UTF-8"));
    } catch (Exception impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static String urlDecode(String s) {
    try {
      return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
    } catch (Exception ignored) {
      return s;
    }
  }
}
