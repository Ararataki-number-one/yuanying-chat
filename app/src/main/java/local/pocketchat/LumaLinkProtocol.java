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
  static final String ALPN_EVENTS = "/lumapocket/events/1";
  static final byte[] ALPN_EVENTS_BYTES = ALPN_EVENTS.getBytes(StandardCharsets.US_ASCII);
  static final String METHOD_QUOTA = "ai.quota_status";
  static final String METHOD_SWITCH = "ai.switch_account";
  static final String ALPN_BLOB = "/lumapocket/blob/1";

  static final byte[] ALPN_PAIR_BYTES = ALPN_PAIR.getBytes(StandardCharsets.US_ASCII);
  static final byte[] ALPN_RPC_BYTES = ALPN_RPC.getBytes(StandardCharsets.US_ASCII);
  static final byte[] ALPN_PROXY_BYTES = ALPN_PROXY.getBytes(StandardCharsets.US_ASCII);
  static final byte[] ALPN_BLOB_BYTES = ALPN_BLOB.getBytes(StandardCharsets.US_ASCII);

  static final long CLOSE_CODE_UNTRUSTED = 403L;
  static final long CLOSE_CODE_UNSUPPORTED_ALPN = 404L;

  static final int MAX_RPC_FRAME_BYTES = 8 * 1024 * 1024;
  static final int MAX_LPENV_DECOMPRESSED_BYTES = 32 * 1024 * 1024;
  static final int MAX_COOKIES_PER_ENV = 2000;
  static final int PAIRING_CODE_LEN = 32;
  static final int BLOB_STREAM_CHUNK_BYTES = 64 * 1024;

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

  // Phase 2 RPC methods
  static final String METHOD_DOWNLOAD_SUBMIT = "download.submit";
  static final String METHOD_DOWNLOAD_STATUS = "download.status";
  static final String METHOD_FILE_OFFER = "file.offer";
  static final String METHOD_WORKBENCH_SYNC = "workbench.sync";
  static final String METHOD_INBOX_SEND = "inbox.send";
  static final String METHOD_TABS_LIST = "tabs.list";

  // Phase 1 + Phase 2 capabilities
  static final String CAP_SYNCED_BROWSER = "synced_browser";
  static final String CAP_PROXY_TUNNEL = "proxy_tunnel";
  static final String CAP_VAULT_SYNC = "vault_sync";
  static final String CAP_REMOTE_DOWNLOAD = "remote_download";
  static final String CAP_FILE_TRANSFER = "file_transfer";
  static final String METHOD_PC_CONTROL = "pc.control";
  static final String METHOD_APOLLO_INFO = "companion.apollo_info";

  static JSONObject buildPcControlParams(String action, long profileId, String syncUuid, String proxy, String layout) {
    return J.obj("action", action, "profileId", profileId, "syncUuid", syncUuid == null ? "" : syncUuid,
        "proxy", proxy == null ? "" : proxy, "layout", layout == null || layout.isEmpty() ? "grid" : layout);
  }

  static JSONObject buildApolloInfoParams() { return new JSONObject(); }

  // Iroh path snapshots expose a socket address. Classify literal addresses only, never resolve a name.
  static String directPath(String remote) {
    if (remote == null || remote.isEmpty()) return "直连";
    String address = remote.trim().toLowerCase(Locale.ROOT);
    if (address.startsWith("[")) {
      if (address.startsWith("[fc") || address.startsWith("[fd") || address.startsWith("[fe80:")
          || address.startsWith("[::1]")) return "LAN 局域网直连";
      return "WAN 打洞直连";
    }
    String[] parts = address.split(":",2)[0].split("\\.");
    if (parts.length != 4) return "直连";
    try {
      int a = Integer.parseInt(parts[0]), b = Integer.parseInt(parts[1]);
      if (a == 10 || a == 127 || a == 192 && b == 168 || a == 172 && b >= 16 && b <= 31 || a == 169 && b == 254)
        return "LAN 局域网直连";
      return "WAN 打洞直连";
    } catch (NumberFormatException invalid) { return "直连"; }
  }

  static boolean isChannelProbe(JSONObject frame) {
    return frame.length() == 1 && "probe".equals(frame.optString("type"));
  }

  static JSONObject channelProbe(String alpn) {
    if (!ALPN_PROXY.equals(alpn) && !ALPN_BLOB.equals(alpn) && !ALPN_EVENTS.equals(alpn))
      throw new IllegalArgumentException("Invalid probe");
    return J.obj("ok",true,"type","probe","alpn",alpn);
  }

  static boolean matchesPcEnvironment(String name, String group, String query) {
    String value = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    return value.isEmpty() || name != null && name.toLowerCase(Locale.ROOT).contains(value)
        || group != null && group.toLowerCase(Locale.ROOT).contains(value);
  }

  static JSONObject healthCheck(String uuid, int limit) {
    return J.obj("action", "health_check", "syncUuid", uuid == null ? "" : uuid,
        "limit", Math.min(10, Math.max(1, limit)));
  }

  // A dropped reply does not mean the command failed. Replaying a capped group
  // open could start the next six windows even though the user only tapped once.
  static boolean mayRetryCachedRpc(String method, JSONObject params) {
    if (METHOD_SWITCH.equals(method)) return false;
    if (!METHOD_PC_CONTROL.equals(method)) return true;
    String action = params.optString("action");
    return !"open_url".equals(action) && !"batch_group".equals(action);
  }

  static JSONObject batchGroup(String group, String operation) {
    if (group == null || group.trim().isEmpty() || (!"open".equals(operation) && !"close".equals(operation)))
      throw new IllegalArgumentException("Invalid group action");
    return J.obj("action", "batch_group", "group", group, "operation", operation);
  }

  static final class Health {
    final boolean healthy;
    final long latencyMs;
    final String countryCode;

    Health(JSONObject item) {
      healthy = item.optBoolean("healthy", false);
      latencyMs = Math.max(-1L, item.optLong("latencyMs", -1));
      String region = item.optString("countryCode", "").toUpperCase(Locale.ROOT);
      countryCode = region.matches("[A-Z]{2}") ? region : "";
    }
  }

  // Never propagate an arbitrary proxy, IP, error or message into the UI or log.
  static final class ControlSummary {
    final Map<String, Health> byUuid;
    final int healthyCount, checkedCount, affectedCount;
    final boolean capped;

    ControlSummary(JSONObject request, JSONObject result) {
      String action = request.optString("action");
      if (!result.optBoolean("ok", false) || !action.equals(result.optString("action")))
        throw new IllegalArgumentException("Invalid control response");
      Map<String, Health> checks = new LinkedHashMap<>();
      int healthy = 0;
      if ("health_check".equals(action)) {
        JSONArray rows = result.optJSONArray("results");
        if (rows == null || rows.length() > request.optInt("limit"))
          throw new IllegalArgumentException("Invalid health response");
        for (int i=0; i<rows.length(); i++) {
          JSONObject row = rows.optJSONObject(i);
          if (row == null) continue;
          String id = row.optString("syncUuid","").trim();
          if (!id.isEmpty() && !checks.containsKey(id)) {
            Health info = new Health(row);
            checks.put(id, info);
            if (info.healthy) healthy++;
          }
        }
      } else if (!"batch_group".equals(action) || !request.optString("group").equals(result.optString("group"))
          || !request.optString("operation").equals(result.optString("operation"))
          || result.optInt("affectedCount", -1) < 0
          || ("open".equals(request.optString("operation")) && result.optInt("affectedCount") > 6)) {
        throw new IllegalArgumentException("Invalid group response");
      }
      byUuid = java.util.Collections.unmodifiableMap(checks);
      checkedCount = checks.size();
      healthyCount = healthy;
      affectedCount = result.optInt("affectedCount",0);
      capped = result.optBoolean("capped",false);
    }
  }

  static final class PcControlProfile {
    final long profileId;
    final String syncUuid, name, group, proxySummary, activeUrl;
    final boolean running, syncToPhone;
    final int tabCount;

    PcControlProfile(JSONObject o) {
      profileId = o.optLong("profileId", 0L);
      syncUuid = o.optString("syncUuid", "");
      name = o.optString("name", "");
      group = o.optString("group", "");
      proxySummary = o.optString("proxySummary", "");
      activeUrl = o.optString("activeUrl", "");
      running = o.optBoolean("running", false);
      syncToPhone = o.optBoolean("syncToPhone", false);
      tabCount = o.optInt("tabCount", 0);
    }
  }

  static final class PcControlResult {
    final String message;
    final List<PcControlProfile> profiles;
    final int runningCount, totalCount;
    private final boolean hasProfiles;

    PcControlResult(JSONObject o) {
      message = o.optString("message", "");
      hasProfiles = o.has("profiles");
      JSONArray rows = o.optJSONArray("profiles");
      if (rows == null) rows = o.optJSONArray("windows");
      List<PcControlProfile> items = new ArrayList<>();
      int count = 0;
      for (int i = 0; rows != null && i < rows.length(); i++) {
        JSONObject row = rows.optJSONObject(i);
        if (row == null) continue;
        PcControlProfile item = new PcControlProfile(row);
        items.add(item);
        if (item.running) count++;
      }
      profiles = java.util.Collections.unmodifiableList(items);
      runningCount = o.optInt("runningCount", count);
      totalCount = o.has("totalProfiles") ? o.optInt("totalProfiles") : o.optInt("totalCount", items.size());
    }

    boolean updatesWindows(String action) {
      return "status".equals(action) || hasProfiles;
    }
  }

  static final class ApolloCompanionInfo {
    final boolean installed, running, virtualDisplayRecommended;
    final String serviceName, version, webUiUrl, downloadUrl, artemisDownloadUrl, moonlightDownloadUrl, guidance;
    final int httpsPort, httpPort;
    final List<String> hostAddresses, apps;
    final List<LinkEvents.NetworkTarget> networkEndpoints;

    ApolloCompanionInfo(JSONObject o) {
      installed = o.optBoolean("installed", false);
      running = o.optBoolean("running", false);
      virtualDisplayRecommended = o.optBoolean("virtualDisplayRecommended", false);
      serviceName = o.optString("serviceName", "");
      version = o.optString("version", "");
      webUiUrl = o.optString("webUiUrl", "");
      downloadUrl = o.optString("downloadUrl", "");
      artemisDownloadUrl = o.optString("artemisDownloadUrl", "");
      moonlightDownloadUrl = o.optString("moonlightDownloadUrl", "");
      guidance = o.optString("guidance", "");
      httpsPort = o.optInt("httpsPort", 47984);
      httpPort = o.optInt("httpPort", 47989);
      hostAddresses = stringList(o.optJSONArray("hostAddresses"));
      networkEndpoints = LinkEvents.targets(o.optJSONArray("networkEndpoints"), hostAddresses);
      apps = appNames(o.optJSONArray("apps"));
    }
  }

  private static List<String> appNames(JSONArray rows) {
    List<String> names = new ArrayList<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      if (rows.isNull(i)) continue;
      JSONObject app = rows.optJSONObject(i);
      String name = app == null ? rows.optString(i, "").trim() : app.optString("name", "").trim();
      if (!name.isEmpty()) names.add(name);
    }
    return java.util.Collections.unmodifiableList(names);
  }

  private static List<String> stringList(JSONArray rows) {
    List<String> values = new ArrayList<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      String value = rows.optString(i, "").trim();
      if (!value.isEmpty()) values.add(value);
    }
    return java.util.Collections.unmodifiableList(values);
  }

  static final String CAP_BENTO_SYNC = "bento_sync";

  static final String SCOPE_CLIPBOARD = "clipboard";
  static final String SCOPE_WORKBENCH = "workbench";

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
    caps.put(CAP_REMOTE_DOWNLOAD);
    caps.put(CAP_FILE_TRANSFER);
    caps.put(CAP_BENTO_SYNC);
    caps.put("pc_control");
    caps.put("apollo_companion");
    caps.put("cloud_sync_age");
    caps.put("events_stream");
    caps.put("ai_quota_radar");
    caps.put("ai_quota_v2");
    caps.put("pc_health");
    caps.put("batch_group");
    caps.put("link_diagnostics");
    Map<String, Boolean> flags = new LinkedHashMap<>();
    for (int i = 0; i < caps.length(); i++) flags.put(caps.optString(i), true);
    return J.obj(
        "nodeId", nodeId == null ? "" : nodeId,
        "deviceName", deviceName == null ? "PocketChat Android" : deviceName,
        "platform", PLATFORM_ANDROID,
        "appName", APP_NAME,
        "appVersion", appVersion == null ? "4.9.0" : appVersion,
        "protocolVersion", PROTOCOL_VERSION,
        "capabilities", caps,
        "capabilityMap", new JSONObject(flags));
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

  // ---- Phase 2: /lumapocket/blob/1 & 6 Workbench RPC Contracts ----

  static boolean isValidSha256Hex(String hash) {
    if (hash == null) return false;
    String s = hash.trim();
    if (s.length() != 64) return false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
    }
    return true;
  }

  static JSONObject buildBlobRequest(String ticketId, long offset) {
    return J.obj("ticketId", ticketId == null ? "" : ticketId.trim(), "offset", Math.max(0L, offset));
  }

  static JSONObject buildBlobOkHeader(String fileName, long sizeBytes, String sha256, long offset, String mime) {
    return J.obj(
        "ok", true,
        "fileName", fileName == null ? "file.bin" : fileName,
        "sizeBytes", Math.max(0L, sizeBytes),
        "sha256", sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT),
        "offset", Math.max(0L, offset),
        "mime", (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime.trim());
  }

  static JSONObject buildBlobErrHeader(String code, String message) {
    return J.obj(
        "ok", false,
        "code", code == null ? "blob_error" : code,
        "message", message == null ? "" : message);
  }

  static final class BlobHeader {
    final boolean ok;
    final String fileName;
    final long sizeBytes;
    final String sha256;
    final long offset;
    final String mime;
    final String errorCode;
    final String errorMessage;

    BlobHeader(boolean ok, String fileName, long sizeBytes, String sha256, long offset, String mime,
        String errorCode, String errorMessage) {
      this.ok = ok;
      this.fileName = fileName == null ? "" : fileName;
      this.sizeBytes = sizeBytes;
      this.sha256 = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT);
      this.offset = offset;
      this.mime = (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime.trim();
      this.errorCode = errorCode == null ? "" : errorCode;
      this.errorMessage = errorMessage == null ? "" : errorMessage;
    }

    static BlobHeader fromJson(JSONObject obj) throws IOException {
      if (obj == null) throw new IOException("Empty blob response header");
      boolean ok = obj.optBoolean("ok", false);
      if (!ok) {
        return new BlobHeader(false, "", 0L, "", 0L, "",
            obj.optString("code", "blob_error"),
            obj.optString("message", "文件传输失败"));
      }
      long size = obj.optLong("sizeBytes", -1L);
      long off = obj.optLong("offset", -1L);
      String sha = obj.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
      String name = obj.optString("fileName", "").trim();
      if (size < 0 || off < 0 || off > size) {
        throw new IOException("Invalid blob size/offset in header: offset=" + off + ", size=" + size);
      }
      if (!sha.isEmpty() && !isValidSha256Hex(sha)) {
        throw new IOException("Invalid sha256 in blob header");
      }
      return new BlobHeader(true, name.isEmpty() ? "file.bin" : name, size, sha, off,
          obj.optString("mime", "application/octet-stream"), "", "");
    }
  }

  static JSONObject buildDownloadSubmitParams(String kind, String rawText, String syncUuid,
      String quality, boolean autoPullBack) {
    String normKind = "cloud".equalsIgnoreCase(kind == null ? "" : kind.trim()) ? "cloud" : "video";
    return J.obj(
        "kind", normKind,
        "rawText", rawText == null ? "" : rawText.trim(),
        "syncUuid", syncUuid == null ? "" : syncUuid.trim(),
        "quality", quality == null ? "" : quality.trim(),
        "autoPullBack", autoPullBack);
  }

  static JSONObject buildDownloadStatusParams(String taskId, int limit) {
    return J.obj(
        "taskId", taskId == null ? "" : taskId.trim(),
        "limit", Math.max(1, Math.min(100, limit)));
  }

  static final class RemoteDownloadTask {
    final String taskId;
    final String source;
    final String title;
    final String status;
    final double percent;
    final long downloadedBytes;
    final long totalBytes;
    final String speedText;
    final String etaText;
    final String fileName;
    final String error;
    final String blobTicketId;
    final String sha256;
    final String syncUuid;

    RemoteDownloadTask(String taskId, String source, String title, String status, double percent,
        long downloadedBytes, long totalBytes, String speedText, String etaText, String fileName,
        String error, String blobTicketId, String sha256, String syncUuid) {
      this.taskId = taskId == null ? "" : taskId.trim();
      this.source = source == null ? "video" : source.trim();
      this.title = title == null ? "" : title.trim();
      this.status = status == null ? "queued" : status.trim().toLowerCase(Locale.ROOT);
      this.percent = Double.isFinite(percent) ? Math.max(0.0, Math.min(100.0, percent)) : 0.0;
      this.downloadedBytes = Math.max(0L, downloadedBytes);
      this.totalBytes = Math.max(0L, totalBytes);
      this.speedText = speedText == null ? "" : speedText.trim();
      this.etaText = etaText == null ? "" : etaText.trim();
      this.fileName = fileName == null ? "" : fileName.trim();
      this.error = error == null ? "" : error.trim();
      this.blobTicketId = blobTicketId == null ? "" : blobTicketId.trim();
      this.sha256 = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT);
      this.syncUuid = syncUuid == null ? "" : syncUuid.trim();
    }

    boolean isCompleted() {
      return "completed".equals(status) || "done".equals(status) || "finished".equals(status);
    }

    boolean isFailed() {
      return "failed".equals(status) || "error".equals(status) || "cancelled".equals(status);
    }

    boolean canPullBack() {
      return isCompleted() && !blobTicketId.isEmpty();
    }

    JSONObject toJson() {
      return J.obj(
          "taskId", taskId,
          "source", source,
          "title", title,
          "status", status,
          "percent", percent,
          "downloadedBytes", downloadedBytes,
          "totalBytes", totalBytes,
          "speedText", speedText,
          "etaText", etaText,
          "fileName", fileName,
          "error", error,
          "blobTicketId", blobTicketId,
          "sha256", sha256,
          "syncUuid", syncUuid);
    }

    static RemoteDownloadTask fromJson(JSONObject o) {
      if (o == null) return null;
      return new RemoteDownloadTask(
          o.optString("taskId", ""),
          o.optString("source", "video"),
          o.optString("title", ""),
          o.optString("status", "queued"),
          o.optDouble("percent", 0.0),
          o.optLong("downloadedBytes", 0L),
          o.optLong("totalBytes", 0L),
          o.optString("speedText", ""),
          o.optString("etaText", ""),
          o.optString("fileName", ""),
          o.optString("error", ""),
          o.optString("blobTicketId", ""),
          o.optString("sha256", ""),
          o.optString("syncUuid", ""));
    }
  }

  static List<RemoteDownloadTask> parseRemoteDownloadTasks(JSONObject resultObj) {
    List<RemoteDownloadTask> out = new ArrayList<>();
    if (resultObj == null) return out;
    JSONArray arr = resultObj.optJSONArray("tasks");
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      RemoteDownloadTask t = RemoteDownloadTask.fromJson(arr.optJSONObject(i));
      if (t != null && !t.taskId.isEmpty()) out.add(t);
    }
    return out;
  }

  static final class FileOffer {
    final String ticketId;
    final String fileName;
    final long sizeBytes;
    final String sha256;
    final String mime;
    final String targetScope;

    FileOffer(String ticketId, String fileName, long sizeBytes, String sha256, String mime, String targetScope) {
      this.ticketId = ticketId == null ? "" : ticketId.trim();
      this.fileName = DownloadFileFormat.safeName(fileName == null || fileName.trim().isEmpty() ? "file.bin" : fileName);
      this.sizeBytes = Math.max(0L, sizeBytes);
      this.sha256 = sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT);
      this.mime = (mime == null || mime.trim().isEmpty()) ? "application/octet-stream" : mime.trim();
      String sc = targetScope == null ? "" : targetScope.trim();
      this.targetScope = sc.isEmpty() ? SCOPE_WORKBENCH : sc;
    }

    JSONObject toJson() {
      return J.obj(
          "ticketId", ticketId,
          "fileName", fileName,
          "sizeBytes", sizeBytes,
          "sha256", sha256,
          "mime", mime,
          "targetScope", targetScope);
    }

    static FileOffer fromJson(JSONObject o) throws IOException {
      if (o == null) throw new IOException("file.offer payload is empty");
      String tid = o.optString("ticketId", "").trim();
      String name = o.optString("fileName", "").trim();
      long size = o.optLong("sizeBytes", -1L);
      String sha = o.optString("sha256", "").trim().toLowerCase(Locale.ROOT);
      if (tid.isEmpty() || name.isEmpty() || size < 0) {
        throw new IOException("file.offer missing required fields");
      }
      if (!sha.isEmpty() && !isValidSha256Hex(sha)) {
        throw new IOException("file.offer invalid sha256");
      }
      return new FileOffer(tid, name, size, sha,
          o.optString("mime", "application/octet-stream"),
          o.optString("targetScope", SCOPE_WORKBENCH));
    }
  }

  // ---- workbench.sync DTOs & Conflict-Preserving Tombstone Merge ----

  static final class SyncMemoItem {
    final String id;
    final String text;
    final boolean done;

    SyncMemoItem(String id, String text, boolean done) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      this.text = text == null ? "" : text.trim();
      this.done = done;
    }

    JSONObject toJson() {
      return J.obj("id", id, "text", text, "done", done);
    }

    static SyncMemoItem fromJson(JSONObject o) {
      if (o == null) return null;
      String txt = o.optString("text", "").trim();
      if (txt.isEmpty()) return null;
      return new SyncMemoItem(o.optString("id", ""), txt, o.optBoolean("done", false));
    }
  }

  static final class SyncMemo {
    final String id;
    final String title;
    final String content;
    final List<SyncMemoItem> items;
    final long updatedAtMs;
    final boolean deleted;

    SyncMemo(String id, String title, String content, List<SyncMemoItem> items, long updatedAtMs, boolean deleted) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      this.title = title == null ? "" : title.trim();
      this.content = content == null ? "" : content;
      this.items = items == null ? List.of() : List.copyOf(items);
      this.updatedAtMs = Math.max(0L, updatedAtMs);
      this.deleted = deleted;
    }

    JSONObject toJson() {
      JSONArray arr = new JSONArray();
      for (SyncMemoItem it : items) if (it != null) arr.put(it.toJson());
      return J.obj(
          "id", id,
          "title", title,
          "content", content,
          "items", arr,
          "updatedAtMs", updatedAtMs,
          "deleted", deleted);
    }

    static SyncMemo fromJson(JSONObject o) {
      if (o == null) return null;
      String id = o.optString("id", "").trim();
      if (id.isEmpty()) return null;
      JSONArray arr = o.optJSONArray("items");
      List<SyncMemoItem> list = new ArrayList<>();
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          SyncMemoItem it = SyncMemoItem.fromJson(arr.optJSONObject(i));
          if (it != null) list.add(it);
        }
      }
      return new SyncMemo(id, o.optString("title", ""), o.optString("content", ""), list,
          o.optLong("updatedAtMs", 0L), o.optBoolean("deleted", false));
    }
  }

  static final class SyncCloudBookmark {
    final String id;
    final String title;
    final String providerId;
    final String providerName;
    final String cleanUrl;
    final String extractCode;
    final String note;
    final long updatedAtMs;
    final boolean deleted;

    SyncCloudBookmark(String id, String title, String providerId, String providerName,
        String cleanUrl, String extractCode, String note, long updatedAtMs, boolean deleted) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      this.title = title == null ? "" : title.trim();
      this.providerId = providerId == null ? "" : providerId.trim();
      this.providerName = providerName == null ? "" : providerName.trim();
      this.cleanUrl = cleanUrl == null ? "" : cleanUrl.trim();
      this.extractCode = extractCode == null ? "" : extractCode.trim();
      this.note = note == null ? "" : note.trim();
      this.updatedAtMs = Math.max(0L, updatedAtMs);
      this.deleted = deleted;
    }

    boolean sameContent(SyncCloudBookmark o) {
      return o != null
          && title.equals(o.title)
          && providerId.equals(o.providerId)
          && cleanUrl.equals(o.cleanUrl)
          && extractCode.equals(o.extractCode)
          && note.equals(o.note);
    }

    JSONObject toJson() {
      return J.obj(
          "id", id,
          "title", title,
          "providerId", providerId,
          "providerName", providerName,
          "cleanUrl", cleanUrl,
          "extractCode", extractCode,
          "note", note,
          "updatedAtMs", updatedAtMs,
          "deleted", deleted);
    }

    static SyncCloudBookmark fromJson(JSONObject o) {
      if (o == null) return null;
      String id = o.optString("id", "").trim();
      if (id.isEmpty()) return null;
      return new SyncCloudBookmark(
          id,
          o.optString("title", ""),
          o.optString("providerId", ""),
          o.optString("providerName", ""),
          o.optString("cleanUrl", ""),
          o.optString("extractCode", ""),
          o.optString("note", ""),
          o.optLong("updatedAtMs", 0L),
          o.optBoolean("deleted", false));
    }
  }

  static final class SyncWebTool {
    final String id;
    final String title;
    final String url;
    final String description;
    final String accentHex;
    final String icon;
    final long updatedAtMs;
    final boolean deleted;

    SyncWebTool(String id, String title, String url, String description, String accentHex,
        String icon, long updatedAtMs, boolean deleted) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      this.title = title == null ? "" : title.trim();
      this.url = url == null ? "" : url.trim();
      this.description = description == null ? "" : description.trim();
      this.accentHex = PluginManifest.normalizeAccentHex(accentHex);
      String ic = icon == null ? "" : icon.trim();
      this.icon = PluginManifest.validIcon(ic) ? ic : "globe";
      this.updatedAtMs = Math.max(0L, updatedAtMs);
      this.deleted = deleted;
    }

    boolean sameContent(SyncWebTool o) {
      return o != null
          && title.equals(o.title)
          && url.equals(o.url)
          && description.equals(o.description)
          && accentHex.equals(o.accentHex)
          && icon.equals(o.icon);
    }

    JSONObject toJson() {
      return J.obj(
          "id", id,
          "title", title,
          "url", url,
          "description", description,
          "accentHex", accentHex,
          "icon", icon,
          "updatedAtMs", updatedAtMs,
          "deleted", deleted);
    }

    static SyncWebTool fromJson(JSONObject o) {
      if (o == null) return null;
      String id = o.optString("id", "").trim();
      if (id.isEmpty()) return null;
      return new SyncWebTool(
          id,
          o.optString("title", ""),
          o.optString("url", ""),
          o.optString("description", ""),
          o.optString("accentHex", "#0062CC"),
          o.optString("icon", "globe"),
          o.optLong("updatedAtMs", 0L),
          o.optBoolean("deleted", false));
    }
  }

  static final class WorkbenchMergeResult {
    final List<SyncMemo> memos;
    final List<SyncCloudBookmark> cloudBookmarks;
    final List<SyncWebTool> webTools;
    final int memosMerged;
    final int bookmarksMerged;
    final int toolsMerged;

    WorkbenchMergeResult(List<SyncMemo> memos, List<SyncCloudBookmark> cloudBookmarks,
        List<SyncWebTool> webTools, int memosMerged, int bookmarksMerged, int toolsMerged) {
      this.memos = memos;
      this.cloudBookmarks = cloudBookmarks;
      this.webTools = webTools;
      this.memosMerged = memosMerged;
      this.bookmarksMerged = bookmarksMerged;
      this.toolsMerged = toolsMerged;
    }

    JSONObject toResponseJson(long serverNowMs) {
      JSONArray mArr = new JSONArray();
      for (SyncMemo m : memos) mArr.put(m.toJson());
      JSONArray bArr = new JSONArray();
      for (SyncCloudBookmark b : cloudBookmarks) bArr.put(b.toJson());
      JSONArray tArr = new JSONArray();
      for (SyncWebTool t : webTools) tArr.put(t.toJson());
      return J.obj(
          "serverNowMs", serverNowMs,
          "memos", mArr,
          "cloudBookmarks", bArr,
          "webTools", tArr,
          "stats", J.obj(
              "memosMerged", memosMerged,
              "bookmarksMerged", bookmarksMerged,
              "toolsMerged", toolsMerged));
    }
  }

  static JSONObject buildWorkbenchSyncParams(List<SyncMemo> memos,
      List<SyncCloudBookmark> cloudBookmarks, List<SyncWebTool> webTools) {
    JSONArray mArr = new JSONArray();
    if (memos != null) for (SyncMemo m : memos) if (m != null) mArr.put(m.toJson());
    JSONArray bArr = new JSONArray();
    if (cloudBookmarks != null) for (SyncCloudBookmark b : cloudBookmarks) if (b != null) bArr.put(b.toJson());
    JSONArray tArr = new JSONArray();
    if (webTools != null) for (SyncWebTool t : webTools) if (t != null) tArr.put(t.toJson());
    return J.obj("memos", mArr, "cloudBookmarks", bArr, "webTools", tArr);
  }

  static List<SyncMemo> parseSyncMemos(JSONArray arr) {
    List<SyncMemo> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncMemo m = SyncMemo.fromJson(arr.optJSONObject(i));
      if (m != null) out.add(m);
    }
    return out;
  }

  static List<SyncCloudBookmark> parseSyncCloudBookmarks(JSONArray arr) {
    List<SyncCloudBookmark> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncCloudBookmark b = SyncCloudBookmark.fromJson(arr.optJSONObject(i));
      if (b != null) out.add(b);
    }
    return out;
  }

  static List<SyncWebTool> parseSyncWebTools(JSONArray arr) {
    List<SyncWebTool> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncWebTool t = SyncWebTool.fromJson(arr.optJSONObject(i));
      if (t != null) out.add(t);
    }
    return out;
  }

  /**
   * Conflict-preserving, tombstone-safe bidirectional merge for Bento memos, cloud bookmarks, and custom web tools.
   * Never silently drops concurrent memo text/checklist items or differing cloud bookmark links/extract codes.
   */
  static WorkbenchMergeResult mergeWorkbench(
      List<SyncMemo> localMemos, List<SyncMemo> incomingMemos,
      List<SyncCloudBookmark> localBookmarks, List<SyncCloudBookmark> incomingBookmarks,
      List<SyncWebTool> localTools, List<SyncWebTool> incomingTools) {

    // 1. Merge Memos (union checklist items by id, preserve conflicting body text)
    Map<String, SyncMemo> memoMap = new LinkedHashMap<>();
    if (localMemos != null) for (SyncMemo m : localMemos) if (m != null) memoMap.put(m.id, m);
    int memosMerged = 0;
    if (incomingMemos != null) {
      for (SyncMemo inc : incomingMemos) {
        if (inc == null) continue;
        SyncMemo cur = memoMap.get(inc.id);
        if (cur == null) {
          memoMap.put(inc.id, inc);
          memosMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) memoMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            memoMap.put(inc.id, inc);
            memosMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            memoMap.put(inc.id, inc);
            memosMerged++;
          }
          continue;
        }
        // Both active: merge checklist items (union by id, newer timestamp wins per-id) and preserve differing text.
        SyncMemo winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncMemo loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        Map<String, SyncMemoItem> itemUnion = new LinkedHashMap<>();
        for (SyncMemoItem it : winner.items) itemUnion.put(it.id, it);
        boolean unionAdded = false;
        for (SyncMemoItem it : loser.items) {
          if (!itemUnion.containsKey(it.id)) {
            itemUnion.put(it.id, it);
            unionAdded = true;
          }
        }
        String mergedContent = winner.content;
        String loserTrim = loser.content.trim();
        String winnerTrim = winner.content.trim();
        if (!loserTrim.isEmpty() && !winnerTrim.equals(loserTrim) && !winnerTrim.contains(loserTrim)) {
          mergedContent = winnerTrim.isEmpty() ? loserTrim : (winnerTrim + "\n---\n" + loserTrim);
          unionAdded = true;
        }
        long ts = Math.max(winner.updatedAtMs, loser.updatedAtMs);
        SyncMemo combined = new SyncMemo(winner.id,
            winner.title.isEmpty() ? loser.title : winner.title,
            mergedContent, new ArrayList<>(itemUnion.values()), ts, false);
        memoMap.put(combined.id, combined);
        if (winner == inc || unionAdded) memosMerged++;
      }
    }

    // 2. Merge Cloud Bookmarks (tombstone-safe + conflict copy on differing active URL/extractCode)
    Map<String, SyncCloudBookmark> bmMap = new LinkedHashMap<>();
    if (localBookmarks != null) for (SyncCloudBookmark b : localBookmarks) if (b != null) bmMap.put(b.id, b);
    int bookmarksMerged = 0;
    if (incomingBookmarks != null) {
      for (SyncCloudBookmark inc : incomingBookmarks) {
        if (inc == null) continue;
        SyncCloudBookmark cur = bmMap.get(inc.id);
        if (cur == null) {
          bmMap.put(inc.id, inc);
          bookmarksMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) bmMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            bmMap.put(inc.id, inc);
            bookmarksMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            bmMap.put(inc.id, inc);
            bookmarksMerged++;
          }
          continue;
        }
        if (cur.sameContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) bmMap.put(inc.id, inc);
          continue;
        }
        SyncCloudBookmark winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncCloudBookmark loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        bmMap.put(winner.id, winner);
        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!bmMap.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.providerName : loser.title) + CONFLICT_SUFFIX);
          bmMap.put(conflictId, new SyncCloudBookmark(
              conflictId, baseTitle, loser.providerId, loser.providerName,
              loser.cleanUrl, loser.extractCode, loser.note, loser.updatedAtMs, false));
        }
        bookmarksMerged++;
      }
    }

    // 3. Merge Web Tools (tombstone-safe + conflict copy on differing URL)
    Map<String, SyncWebTool> toolMap = new LinkedHashMap<>();
    if (localTools != null) for (SyncWebTool t : localTools) if (t != null) toolMap.put(t.id, t);
    int toolsMerged = 0;
    if (incomingTools != null) {
      for (SyncWebTool inc : incomingTools) {
        if (inc == null) continue;
        SyncWebTool cur = toolMap.get(inc.id);
        if (cur == null) {
          toolMap.put(inc.id, inc);
          toolsMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) toolMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            toolMap.put(inc.id, inc);
            toolsMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            toolMap.put(inc.id, inc);
            toolsMerged++;
          }
          continue;
        }
        if (cur.sameContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) toolMap.put(inc.id, inc);
          continue;
        }
        SyncWebTool winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncWebTool loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        toolMap.put(winner.id, winner);
        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!toolMap.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.url : loser.title) + CONFLICT_SUFFIX);
          toolMap.put(conflictId, new SyncWebTool(
              conflictId, baseTitle, loser.url, loser.description,
              loser.accentHex, loser.icon, loser.updatedAtMs, false));
        }
        toolsMerged++;
      }
    }

    return new WorkbenchMergeResult(
        new ArrayList<>(memoMap.values()),
        new ArrayList<>(bmMap.values()),
        new ArrayList<>(toolMap.values()),
        memosMerged, bookmarksMerged, toolsMerged);
  }

  // ---- inbox.send (Strict Scoped Anti-Collision Isolation) & tabs.list ----

  static boolean isScopedEnvInbox(String scope) {
    if (scope == null) return false;
    String s = scope.trim();
    return !s.isEmpty() && !SCOPE_CLIPBOARD.equalsIgnoreCase(s);
  }

  /** Hard security invariant: scoped environment inbox deliveries NEVER write to system global clipboard. */
  static boolean allowsSystemClipboardWrite(String scope) {
    return !isScopedEnvInbox(scope) && SCOPE_CLIPBOARD.equalsIgnoreCase(scope == null ? "" : scope.trim());
  }

  static final class InboxItem {
    final String id;
    final String scope;
    final String kind;
    final String content;
    final String title;
    final long createdAtMs;

    InboxItem(String id, String scope, String kind, String content, String title, long createdAtMs) {
      this.id = (id == null || id.trim().isEmpty()) ? java.util.UUID.randomUUID().toString() : id.trim();
      String sc = scope == null ? "" : scope.trim();
      this.scope = sc.isEmpty() ? SCOPE_CLIPBOARD : sc;
      String k = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
      this.kind = ("url".equals(k) || "totp".equals(k)) ? k : "text";
      this.content = content == null ? "" : content.trim();
      this.title = title == null ? "" : title.trim();
      this.createdAtMs = createdAtMs > 0L ? createdAtMs : System.currentTimeMillis();
    }

    boolean isScopedEnv() {
      return isScopedEnvInbox(scope);
    }

    JSONObject toJson() {
      return J.obj(
          "id", id,
          "scope", scope,
          "kind", kind,
          "content", content,
          "title", title,
          "createdAtMs", createdAtMs);
    }

    static InboxItem fromJson(JSONObject o) throws IOException {
      if (o == null) throw new IOException("inbox.send payload is empty");
      String content = o.optString("content", "").trim();
      if (content.isEmpty()) throw new IOException("inbox.send content is empty");
      if (content.length() > 64 * 1024) throw new IOException("inbox.send content exceeds 64 KiB limit");
      return new InboxItem(
          o.optString("id", ""),
          o.optString("scope", SCOPE_CLIPBOARD),
          o.optString("kind", "text"),
          content,
          o.optString("title", ""),
          o.optLong("createdAtMs", System.currentTimeMillis()));
    }
  }

  static final class SyncedTabItem {
    final String syncUuid;
    final String envName;
    final String title;
    final String url;
    final boolean active;

    SyncedTabItem(String syncUuid, String envName, String title, String url, boolean active) {
      this.syncUuid = syncUuid == null ? "" : syncUuid.trim();
      this.envName = envName == null ? "" : envName.trim();
      this.title = title == null ? "" : title.trim();
      this.url = url == null ? "" : url.trim();
      this.active = active;
    }

    JSONObject toJson() {
      return J.obj(
          "syncUuid", syncUuid,
          "envName", envName,
          "title", title,
          "url", url,
          "active", active);
    }

    static SyncedTabItem fromJson(JSONObject o) {
      if (o == null) return null;
      String uuid = o.optString("syncUuid", "").trim();
      String url = o.optString("url", "").trim();
      if (uuid.isEmpty() || url.isEmpty()) return null;
      return new SyncedTabItem(
          uuid,
          o.optString("envName", ""),
          o.optString("title", ""),
          url,
          o.optBoolean("active", false));
    }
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
