package local.pocketchat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Pure-JVM verification suite for LumaPocket Sync v2.0 wire protocol, normalization, and .lpenv bundles. */
public final class LumaLinkProtocolTest {
  private static void check(boolean cond, String msg) {
    if (!cond) throw new AssertionError("LumaLinkProtocolTest failed: " + msg);
  }

  private static void testFramingAnd8MiBGuard() throws Exception {
    JSONObject req = LumaLinkProtocol.buildRpcRequest("req-1", LumaLinkProtocol.METHOD_DEVICE_INFO, J.obj("ping", true));
    byte[] framed = LumaLinkProtocol.encodeJsonFrame(req);
    JSONObject decoded = LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(framed));
    check("req-1".equals(decoded.getString("id")), "RPC id mismatch");
    check(LumaLinkProtocol.METHOD_DEVICE_INFO.equals(decoded.getString("method")), "RPC method mismatch");

    // Zero-length frame must fail
    boolean zeroRejected = false;
    try {
      LumaLinkProtocol.decodeFrameLengthHeader(new byte[]{0, 0, 0, 0});
    } catch (IOException expected) {
      zeroRejected = true;
    }
    check(zeroRejected, "Zero-length frame must be rejected");

    // > 8 MiB frame must fail before allocation
    int over = LumaLinkProtocol.MAX_RPC_FRAME_BYTES + 1;
    byte[] overHdr = new byte[]{
        (byte) (over >>> 24), (byte) (over >>> 16), (byte) (over >>> 8), (byte) over
    };
    boolean overRejected = false;
    try {
      LumaLinkProtocol.decodeFrameLengthHeader(overHdr);
    } catch (IOException expected) {
      overRejected = true;
    }
    check(overRejected, "Oversized >8MiB frame header must be rejected");
  }

  private static void testPairingUriAndQrRouting() throws Exception {
    String nodeId = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    String code = "AbCdEf0123456789GhIjKlMnOpQrStUv";
    String relay = "https://apse1-1.relay.n0.iroh-canary.iroh.link/";
    List<String> addrs = List.of("192.168.1.42:54321", "127.0.0.1:12345");
    String uri = LumaLinkProtocol.buildPairingUri(nodeId, code, relay, addrs, "LumaBrowse 工作站", 1800000000L);
    check(LumaLinkProtocol.looksLikePairingUri(uri), "looksLikePairingUri must match");

    LumaLinkProtocol.PairingUri parsed = LumaLinkProtocol.parsePairingUri(uri);
    check(nodeId.equals(parsed.nodeId), "nodeId mismatch");
    check(code.equals(parsed.code), "code mismatch");
    check(relay.equals(parsed.relayUrl), "relay mismatch");
    check(parsed.addrs.size() == 2 && "192.168.1.42:54321".equals(parsed.addrs.get(0)), "addrs mismatch");
    check("LumaBrowse 工作站".equals(parsed.name), "device name mismatch");
    check(parsed.expiresAtSec == 1800000000L, "exp mismatch");
    check(!parsed.isExpired(1799999999L) && parsed.isExpired(1800000001L), "expiry check mismatch");
  }

  private static void testCookieNormalization() throws Exception {
    JSONArray raw = new JSONArray();
    // SameSite=None must force secure=true, hostOnly=true must strip leading dot
    raw.put(J.obj("name", "sid", "value", "v1", "domain", ".Example.COM", "hostOnly", true, "path", "", "secure", false, "sameSite", "no_restriction"));
    // Duplicate key (same name/cleanDomain/hostOnly/path) keeps latest value
    raw.put(J.obj("name", "sid", "value", "v2", "domain", "example.com", "hostOnly", true, "path", "/", "secure", false, "sameSite", "None"));
    // Non-hostOnly cookie keeps leading dot
    raw.put(J.obj("name", "pref", "value", "dark", "domain", "example.com", "hostOnly", false, "path", "/app", "secure", true, "sameSite", "Lax"));
    JSONArray norm = LumaLinkProtocol.normalizeSyncCookies(raw);
    check(norm.length() == 2, "Expected 2 normalized cookies, got " + norm.length());
    JSONObject c0 = norm.getJSONObject(0);
    check("v2".equals(c0.getString("value")), "Latest duplicate must win");
    check("example.com".equals(c0.getString("domain")), "hostOnly=true must have no leading dot");
    check(c0.getBoolean("secure"), "sameSite=none must force secure=true");
    check("none".equals(c0.getString("sameSite")), "sameSite must be lowercase none");

    JSONObject c1 = norm.getJSONObject(1);
    check(".example.com".equals(c1.getString("domain")), "hostOnly=false must preserve leading dot");
    check("lax".equals(c1.getString("sameSite")), "sameSite must be lowercase lax");

    // 2000 cookie cap
    JSONArray big = new JSONArray();
    for (int i = 0; i < 2100; i++) {
      big.put(J.obj("name", "k" + i, "value", "v", "domain", "cap.example", "hostOnly", true, "path", "/"));
    }
    check(LumaLinkProtocol.normalizeSyncCookies(big).length() == 2000, "Cookie cap 2000 failed");
  }

  private static void testVaultConflictAndTombstoneMerge() {
    String otpUri = "otpauth://totp/Example:ops@example.com?secret=jbsw-y3dp ehpk 3pxp&issuer=Example";
    LumaLinkProtocol.SyncVaultEntry local = new LumaLinkProtocol.SyncVaultEntry(
        "id-1", "Example", "https://example.com/login", "example.com", "ops@example.com",
        "old-pass", otpUri, "note1", 1000L, false);
    check("JBSWY3DPEHPK3PXP".equals(local.totpSecret), "TOTP Base32 normalization failed: " + local.totpSecret);

    // Concurrent edit on same id with newer timestamp -> keep newer + preserve older as （冲突副本）
    LumaLinkProtocol.SyncVaultEntry remote = new LumaLinkProtocol.SyncVaultEntry(
        "id-1", "Example", "https://example.com/login", "example.com", "ops@example.com",
        "new-pass", "JBSWY3DPEHPK3PXP", "note2", 2000L, false);
    LumaLinkProtocol.VaultMergeResult merged = LumaLinkProtocol.mergeVaultEntries(List.of(local), List.of(remote));
    check(merged.merged.size() == 2 && merged.conflictCopyCount == 1, "Conflict copy must be created");
    check("new-pass".equals(merged.merged.get(0).password), "Newer password must be primary");
    check("old-pass".equals(merged.merged.get(1).password)
        && merged.merged.get(1).title.endsWith(LumaLinkProtocol.CONFLICT_SUFFIX), "Older password must be conflict copy");

    // Tombstone prevents stale resurrection
    LumaLinkProtocol.SyncVaultEntry tombstone = new LumaLinkProtocol.SyncVaultEntry(
        "id-2", "Old", "", "old.com", "u", "", "", "", 5000L, true);
    LumaLinkProtocol.SyncVaultEntry stale = new LumaLinkProtocol.SyncVaultEntry(
        "id-2", "Old", "", "old.com", "u", "pw", "", "", 4000L, false);
    LumaLinkProtocol.VaultMergeResult tombRes = LumaLinkProtocol.mergeVaultEntries(List.of(tombstone), List.of(stale));
    check(tombRes.merged.size() == 1 && tombRes.merged.get(0).deleted, "Tombstone must block older resurrection");
  }

  private static void testLpenvRoundtripPreservesDesktop46Fields() throws Exception {
    // Construct a realistic 46-field LumaBrowse desktop fingerprint object
    JSONObject desktop46 = new JSONObject();
    for (int i = 1; i <= 46; i++) {
      desktop46.put("fpField_" + i, i % 3 == 0 ? ("val-" + i) : (i * 13));
    }
    String originalDesktopJson = desktop46.toString();

    JSONObject env = new JSONObject();
    env.put("schema", LumaLinkProtocol.SCHEMA_ENV_V2);
    env.put("syncUuid", "550e8400-e29b-41d4-a716-446655440000");
    env.put("revision", 14);
    env.put("updatedAtMs", 1798200000000L);
    env.put("identity", J.obj("name", "美区运营主力-01", "group", "跨境主力", "favorite", true));
    env.put("fingerprints", J.obj("desktop", desktop46, "sharedPolicy", J.obj("timezone", "America/New_York")));
    env.put("cookies", new JSONArray().put(J.obj("name", "session_id", "value", "abc", "domain", "example.com", "hostOnly", false, "path", "/", "sameSite", "lax", "secure", true)));
    env.put("vault", new JSONArray().put(new LumaLinkProtocol.SyncVaultEntry(
        "v-1", "Example", "https://example.com", "example.com", "ops", "secret!", "JBSWY3DPEHPK3PXP", "", 1000L, false).toJson()));
    env.put("bookmarks", new JSONArray().put(J.obj("title", "后台", "url", "https://example.com/dash")));
    env.put("network", J.obj("preferPcTunnel", true, "fallbackMode", "standard",
        "standard", J.obj("scheme", "socks5", "host", "203.0.113.10", "port", 1080)));
    env.put("tabs", J.obj("activeIndex", 0, "urls", new JSONArray().put("https://example.com/dash")));

    char[] pass = "LumaPocket-v2-Pass!".toCharArray();
    byte[] lpenv = LumaLinkProtocol.encryptLpenvWithPassphrase(List.of(env), pass, 10);
    check(AgeV1Codec.isAgeV1File(lpenv), ".lpenv must be valid age v1 file");
    LumaLinkProtocol.LpenvBundle restored = LumaLinkProtocol.decryptLpenvWithPassphrase(lpenv, pass);
    check(restored.environments.size() == 1, "Expected 1 restored environment");
    JSONObject got = restored.environments.get(0);

    // Simulate mobile update & preserveDesktopFingerprint roundtrip
    JSONObject mobileUpdated = new JSONObject(got.toString());
    mobileUpdated.getJSONObject("fingerprints").put("mobile", J.obj("model", "OPPO Find X8"));
    mobileUpdated.getJSONObject("fingerprints").remove("desktop");
    JSONObject merged = LumaLinkProtocol.preserveDesktopFingerprint(got, mobileUpdated);
    String restoredDesktopJson = merged.getJSONObject("fingerprints").getJSONObject("desktop").toString();
    check(originalDesktopJson.equals(restoredDesktopJson), "Desktop 46-field fingerprint must be preserved byte-for-byte!");
    check(merged.getJSONObject("fingerprints").getJSONObject("mobile").getString("model").equals("OPPO Find X8"), "Mobile fingerprint must also exist");

    // X25519 .lpenv roundtrip
    AgeV1Codec.X25519KeyPair kp = AgeV1Codec.generateX25519KeyPair();
    byte[] lpenvX = LumaLinkProtocol.encryptLpenvWithX25519(List.of(merged), List.of(kp.recipient));
    LumaLinkProtocol.LpenvBundle restoredX = LumaLinkProtocol.decryptLpenvWithX25519(lpenvX, kp.identity);
    check(originalDesktopJson.equals(restoredX.environments.get(0).getJSONObject("fingerprints").getJSONObject("desktop").toString()),
        "X25519 .lpenv roundtrip lost desktop fingerprint");
  }

  private static void testCrossRepoProtocolAlignment() throws Exception {
    // P0-1: vault.sync canonical "items" key + legacy "entries" fallback
    JSONArray itemsArr = new JSONArray().put(J.obj("id", "v-item"));
    JSONArray entriesArr = new JSONArray().put(J.obj("id", "v-legacy"));
    JSONArray fromItems = LumaLinkProtocol.extractVaultItems(J.obj("items", itemsArr, "entries", entriesArr));
    check(fromItems != null && fromItems.length() == 1 && "v-item".equals(fromItems.getJSONObject(0).getString("id")),
        "extractVaultItems must prioritize canonical items key");
    JSONArray fromLegacy = LumaLinkProtocol.extractVaultItems(J.obj("entries", entriesArr));
    check(fromLegacy != null && fromLegacy.length() == 1 && "v-legacy".equals(fromLegacy.getJSONObject(0).getString("id")),
        "extractVaultItems must fall back to entries key");
    check(LumaLinkProtocol.extractVaultItems(new JSONObject()) == null,
        "extractVaultItems must return null when neither items nor entries exist");

    // P0-2: env.pull dual-shape unpacking (wrapped {payload:{...}} AND top-level {syncUuid:...})
    JSONObject rawPayload = J.obj("schema", LumaLinkProtocol.SCHEMA_ENV_V2, "syncUuid", "uuid-123");
    JSONObject wrapped = J.obj("desktopClosed", true, "payload", rawPayload);
    JSONObject unwrappedWrapped = LumaLinkProtocol.extractEnvPayload(wrapped);
    check(unwrappedWrapped != null && "uuid-123".equals(unwrappedWrapped.getString("syncUuid")),
        "extractEnvPayload must unwrap nested payload object");
    JSONObject unwrappedTop = LumaLinkProtocol.extractEnvPayload(rawPayload);
    check(unwrappedTop != null && "uuid-123".equals(unwrappedTop.getString("syncUuid")),
        "extractEnvPayload must accept top-level payload object");
    check(LumaLinkProtocol.extractEnvPayload(J.obj("ok", true)) == null,
        "extractEnvPayload must reject object without payload or syncUuid");

    // P0-3: buildPairRequest includes relayUrl (when present) and filtered/deduped addrs array
    JSONObject pairWithAddrs = LumaLinkProtocol.buildPairRequest(
        "AbCdEf0123456789GhIjKlMnOpQrStUv",
        "OPPO Find X8",
        "https://apse1-1.relay.n0.iroh-canary.iroh.link/",
        List.of("192.168.1.88:54321", "0.0.0.0:54321", "[::]:54321", "192.168.1.88:54321", "[fe80::1]:54321"));
    check("https://apse1-1.relay.n0.iroh-canary.iroh.link/".equals(pairWithAddrs.getString("relayUrl")),
        "buildPairRequest must carry relayUrl");
    JSONArray pairAddrs = pairWithAddrs.getJSONArray("addrs");
    check(pairAddrs.length() == 2
        && "192.168.1.88:54321".equals(pairAddrs.getString(0))
        && "[fe80::1]:54321".equals(pairAddrs.getString(1)),
        "buildPairRequest must deduplicate and filter unspecified addrs: " + pairAddrs);

    // Default 2-arg overload omits empty relayUrl and sends empty addrs array
    JSONObject pairMinimal = LumaLinkProtocol.buildPairRequest("AbCdEf0123456789GhIjKlMnOpQrStUv", "Android");
    check(!pairMinimal.has("relayUrl"), "Empty relayUrl should be omitted");
    check(pairMinimal.has("addrs") && pairMinimal.getJSONArray("addrs").length() == 0,
        "Minimal buildPairRequest must include empty addrs array");
  }

  public static void main(String[] args) throws Exception {
    testFramingAnd8MiBGuard();
    testPairingUriAndQrRouting();
    testCookieNormalization();
    testVaultConflictAndTombstoneMerge();
    testLpenvRoundtripPreservesDesktop46Fields();
    testCrossRepoProtocolAlignment();
    System.out.println("  [OK] LumaLinkProtocolTest (framing + pairing URI + cookies + vault merge + .lpenv 46-field preservation + P0 cross-repo alignment)");
  }
}
