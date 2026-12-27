package local.pocketchat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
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
  static final int MAX_LPENV_RAW_JSON_BYTES = BundleLimits.Layer.RAW.bytes;
  static final int MAX_LPENV_GZIP_BYTES = BundleLimits.Layer.GZIP.bytes;
  static final int MAX_LPENV_CIPHERTEXT_BYTES = BundleLimits.Layer.CIPHERTEXT.bytes;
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
    return LinkControlCodec.buildPcControlParams(action, profileId, syncUuid, proxy, layout);
  }

  static JSONObject buildApolloInfoParams() {
    return LinkControlCodec.buildApolloInfoParams();
  }

  // Iroh path snapshots expose a socket address. Classify literal addresses only, never resolve a name.
  static String directPath(String remote) {
    return LinkControlCodec.directPath(remote);
  }

  static boolean isChannelProbe(JSONObject frame) {
    return LinkControlCodec.isChannelProbe(frame);
  }

  static JSONObject channelProbe(String alpn) {
    return LinkControlCodec.channelProbe(alpn);
  }

  static boolean matchesPcEnvironment(String name, String group, String query) {
    return LinkControlCodec.matchesPcEnvironment(name, group, query);
  }

  static JSONObject healthCheck(String uuid, int limit) {
    return LinkControlCodec.healthCheck(uuid, limit);
  }

  // A dropped reply does not mean the command failed. Replaying a capped group
  // open could start the next six windows even though the user only tapped once.
  static boolean mayRetryCachedRpc(String method, JSONObject params) {
    return LinkControlCodec.mayRetryCachedRpc(method, params);
  }

  static JSONObject batchGroup(String group, String operation) {
    return LinkControlCodec.batchGroup(group, operation);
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
    return LinkControlCodec.appNames(rows);
  }

  private static List<String> stringList(JSONArray rows) {
    return LinkControlCodec.stringList(rows);
  }

  static final String CAP_BENTO_SYNC = "bento_sync";

  static final String SCOPE_CLIPBOARD = "clipboard";
  static final String SCOPE_WORKBENCH = "workbench";

  static final String CONFLICT_SUFFIX = "（冲突副本）";

  // ---- Framing: [u32 BE length][UTF-8 JSON], 1 <= len <= 8 MiB ----

  static byte[] encodeFrame(byte[] payload) throws IOException {
    return LinkFrameCodec.encodeFrame(payload);
  }

  static byte[] encodeJsonFrame(JSONObject obj) throws IOException {
    return LinkFrameCodec.encodeJsonFrame(obj);
  }

  static int decodeFrameLengthHeader(byte[] header4) throws IOException {
    return LinkFrameCodec.decodeFrameLengthHeader(header4);
  }

  static void writeFrame(OutputStream out, byte[] payload) throws IOException {
    LinkFrameCodec.writeFrame(out, payload);
  }

  static byte[] readFrame(InputStream in) throws IOException {
    return LinkFrameCodec.readFrame(in);
  }

  static JSONObject readJsonFrame(InputStream in) throws IOException {
    return LinkFrameCodec.readJsonFrame(in);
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
    return LinkPairingCodec.looksLikePairingUri(raw);
  }

  static String buildPairingUri(String nodeId, String code, String relayUrl, List<String> addrs,
      String deviceName, long expiresAtSec) {
    return LinkPairingCodec.buildPairingUri(nodeId, code, relayUrl, addrs, deviceName, expiresAtSec);
  }

  static PairingUri parsePairingUri(String raw) throws IOException {
    return LinkPairingCodec.parsePairingUri(raw);
  }

  static boolean isValidEndpointId(String nodeId) {
    return LinkPairingCodec.isValidEndpointId(nodeId);
  }

  static boolean isValidPairingCode(String code) {
    return LinkPairingCodec.isValidPairingCode(code);
  }

  static boolean isValidSocketAddr(String addr) {
    return LinkPairingCodec.isValidSocketAddr(addr);
  }

  // ---- Wire JSON builders & parsers ----

  static boolean isRoutableSocketAddr(String addr) {
    return LinkPairingCodec.isRoutableSocketAddr(addr);
  }

  static JSONObject buildPairRequest(String code, String deviceName) {
    return LinkPairingCodec.buildPairRequest(code, deviceName);
  }

  static JSONObject buildPairRequest(String code, String deviceName, String relayUrl, List<String> addrs) {
    return LinkPairingCodec.buildPairRequest(code, deviceName, relayUrl, addrs);
  }

  /** Extracts {@code env.pull} / {@code env.handoff_acquire} payload from either wrapped {@code {payload: {...}}} or top-level {@code {syncUuid: ...}}. */
  static JSONObject extractEnvPayload(JSONObject resultObj) {
    return LinkRpcCodec.extractEnvPayload(resultObj);
  }

  /** Extracts {@code vault.sync} array preferring canonical {@code items} key with {@code entries} fallback. */
  static JSONArray extractVaultItems(JSONObject obj) {
    return LinkRpcCodec.extractVaultItems(obj);
  }

  static JSONObject buildRpcRequest(String id, String method, JSONObject params) {
    return LinkRpcCodec.buildRpcRequest(id, method, params);
  }

  static JSONObject buildRpcOk(String id, Object result) {
    return LinkRpcCodec.buildRpcOk(id, result);
  }

  static JSONObject buildRpcErr(String id, String code, String message) {
    return LinkRpcCodec.buildRpcErr(id, code, message);
  }

  static JSONObject buildDeviceInfoResult(String nodeId, String deviceName, String appVersion) {
    return LinkRpcCodec.buildDeviceInfoResult(nodeId, deviceName, appVersion);
  }

  static JSONObject buildProxyOpenRequest(String syncUuid, String host, int port) {
    return LinkRpcCodec.buildProxyOpenRequest(syncUuid, host, port);
  }

  // ---- Cookie Normalization (SYNC_PROTOCOL_V2 §4.2) ----

  static JSONArray normalizeSyncCookies(JSONArray rawCookies) {
    return LinkCookieCodec.normalizeSyncCookies(rawCookies);
  }

  static String normalizeSyncSameSite(String raw) {
    return LinkCookieCodec.normalizeSyncSameSite(raw);
  }

  /** Converts Sync v2 normalized cookies to PocketChat's {@link BrowserCookieCodec.Entry} list. */
  static List<BrowserCookieCodec.Entry> syncCookiesToEntries(JSONArray syncCookies) {
    return LinkCookieCodec.syncCookiesToEntries(syncCookies);
  }

  /** Converts PocketChat's {@link BrowserCookieCodec.Entry} list to Sync v2 normalized cookies. */
  static JSONArray entriesToSyncCookies(List<BrowserCookieCodec.Entry> entries) {
    return LinkCookieCodec.entriesToSyncCookies(entries);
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
      return LinkVaultCodec.parseSyncVaultEntry(obj);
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
    return LinkVaultCodec.normalizeTotpSecret(raw);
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
    return LinkVaultCodec.mergeVaultEntries(local, incoming);
  }

  // ---- SyncedEnvPayload & .lpenv (gzip + age v1) Codec ----

  /**
   * Normalizes a {@code SyncedEnvPayload} JSON object while preserving {@code fingerprints.desktop}
   * and {@code fingerprints.mobile} 100% verbatim (zero field stripping or mutation).
   */
  static JSONObject normalizeSyncedEnvPayload(JSONObject raw) throws IOException {
    return LinkEnvironmentCodec.normalizeSyncedEnvPayload(raw);
  }

  /**
   * Merges an updated local mobile view back into a stored payload while guaranteeing that
   * {@code fingerprints.desktop} is preserved byte-for-byte (never mutated or stripped by Android).
   */
  static JSONObject preserveDesktopFingerprint(JSONObject existingPayload, JSONObject updatedPayload)
      throws IOException {
    return LinkEnvironmentCodec.preserveDesktopFingerprint(existingPayload, updatedPayload);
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
    return LinkBundleCodec.encryptLpenvWithPassphrase(environments, passphrase);
  }

  static byte[] encryptLpenvWithPassphrase(List<JSONObject> environments, char[] passphrase, int workFactor)
      throws IOException {
    return LinkBundleCodec.encryptLpenvWithPassphrase(environments, passphrase, workFactor);
  }

  /** Encodes an {@code LpenvBundle} encrypted for one or more {@code age1...} X25519 recipients. */
  static byte[] encryptLpenvWithX25519(List<JSONObject> environments, List<String> recipients) throws IOException {
    return LinkBundleCodec.encryptLpenvWithX25519(environments, recipients);
  }

  /** Decrypts a passphrase-encrypted {@code .lpenv} file and validates {@code lumapocket.bundle.v2}. */
  static LpenvBundle decryptLpenvWithPassphrase(byte[] ciphertext, char[] passphrase) throws IOException {
    return LinkBundleCodec.decryptLpenvWithPassphrase(ciphertext, passphrase);
  }

  /** Decrypts an X25519-encrypted {@code .lpenv} file using an {@code AGE-SECRET-KEY-1...} identity. */
  static LpenvBundle decryptLpenvWithX25519(byte[] ciphertext, String identity) throws IOException {
    return LinkBundleCodec.decryptLpenvWithX25519(ciphertext, identity);
  }

  /** Builds a {@code SyncedEnvPayload} snapshot from a local PocketChat environment slot (for offline .lpenv export). */
  static JSONObject buildLocalSlotPayload(String syncUuid, String name, String group, String note,
      boolean favorite, String homeUrl, List<BrowserCookieCodec.Entry> cookies,
      List<SyncVaultEntry> vaultEntries, JSONArray bookmarks, JSONObject mobileFingerprint,
      String proxyUrl, List<String> openUrls) throws IOException {
    return LinkEnvironmentCodec.buildLocalSlotPayload(syncUuid, name, group, note, favorite, homeUrl, cookies, vaultEntries, bookmarks, mobileFingerprint, proxyUrl, openUrls);
  }

  // ---- Phase 2: /lumapocket/blob/1 & 6 Workbench RPC Contracts ----

  static boolean isValidSha256Hex(String hash) {
    return LinkBlobCodec.isValidSha256Hex(hash);
  }

  static JSONObject buildBlobRequest(String ticketId, long offset) {
    return LinkBlobCodec.buildBlobRequest(ticketId, offset);
  }

  static JSONObject buildBlobOkHeader(String fileName, long sizeBytes, String sha256, long offset, String mime) {
    return LinkBlobCodec.buildBlobOkHeader(fileName, sizeBytes, sha256, offset, mime);
  }

  static JSONObject buildBlobErrHeader(String code, String message) {
    return LinkBlobCodec.buildBlobErrHeader(code, message);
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
      return LinkBlobCodec.parseBlobHeader(obj);
    }
  }

  static JSONObject buildDownloadSubmitParams(String kind, String rawText, String syncUuid,
      String quality, boolean autoPullBack) {
    return LinkTransferCodec.buildDownloadSubmitParams(kind, rawText, syncUuid, quality, autoPullBack);
  }

  static JSONObject buildDownloadStatusParams(String taskId, int limit) {
    return LinkTransferCodec.buildDownloadStatusParams(taskId, limit);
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
      return LinkTransferCodec.parseRemoteDownloadTask(o);
    }
  }

  static List<RemoteDownloadTask> parseRemoteDownloadTasks(JSONObject resultObj) {
    return LinkTransferCodec.parseRemoteDownloadTasks(resultObj);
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
      return LinkTransferCodec.parseFileOffer(o);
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
      return LinkWorkbenchCodec.parseSyncMemoItem(o);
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
      return LinkWorkbenchCodec.parseSyncMemo(o);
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
      return LinkWorkbenchCodec.parseSyncCloudBookmark(o);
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
      return LinkWorkbenchCodec.parseSyncWebTool(o);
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
    return LinkWorkbenchCodec.buildWorkbenchSyncParams(memos, cloudBookmarks, webTools);
  }

  static List<SyncMemo> parseSyncMemos(JSONArray arr) {
    return LinkWorkbenchCodec.parseSyncMemos(arr);
  }

  static List<SyncCloudBookmark> parseSyncCloudBookmarks(JSONArray arr) {
    return LinkWorkbenchCodec.parseSyncCloudBookmarks(arr);
  }

  static List<SyncWebTool> parseSyncWebTools(JSONArray arr) {
    return LinkWorkbenchCodec.parseSyncWebTools(arr);
  }

  /**
   * Conflict-preserving, tombstone-safe bidirectional merge for Bento memos, cloud bookmarks, and custom web tools.
   * Never silently drops concurrent memo text/checklist items or differing cloud bookmark links/extract codes.
   */
  static WorkbenchMergeResult mergeWorkbench(
      List<SyncMemo> localMemos, List<SyncMemo> incomingMemos,
      List<SyncCloudBookmark> localBookmarks, List<SyncCloudBookmark> incomingBookmarks,
      List<SyncWebTool> localTools, List<SyncWebTool> incomingTools) {
    return LinkWorkbenchMerge.mergeWorkbench(localMemos, incomingMemos, localBookmarks, incomingBookmarks, localTools, incomingTools);
  }

  // ---- inbox.send (Strict Scoped Anti-Collision Isolation) & tabs.list ----

  static boolean isScopedEnvInbox(String scope) {
    return LinkInboxCodec.isScopedEnvInbox(scope);
  }

  /** Hard security invariant: scoped environment inbox deliveries NEVER write to system global clipboard. */
  static boolean allowsSystemClipboardWrite(String scope) {
    return LinkInboxCodec.allowsSystemClipboardWrite(scope);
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
      return LinkInboxCodec.parseInboxItem(o);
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
      return LinkTabCodec.parseSyncedTabItem(o);
    }
  }

}
