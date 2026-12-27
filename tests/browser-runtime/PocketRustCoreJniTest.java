package local.pocketchat;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Collections;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Run in fresh VMs so the fallback case cannot reuse a previously loaded DLL. */
public final class PocketRustCoreJniTest {
  private static int checks;
  private static final String RFC_VECTOR = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
  private static final String LINK = "https://sub.example.com/example";
  private static final String AD = "https://ads.example.org/pixel.gif";
  private static final String PAGE = "https://example.com/";
  private static final String SAMPLE = " 迁移测试🔐 2026 ";

  private static void check(boolean condition, String purpose) {
    if (!condition) throw new AssertionError(purpose);
    checks++;
  }

  private interface Operation { void run() throws IOException; }

  private static void rejects(Operation op, String purpose) throws Exception {
    try { op.run(); } catch (IOException expected) {
      check(!expected.getMessage().contains(SAMPLE), purpose);
      return;
    }
    throw new AssertionError(purpose);
  }

  private static void fallback() throws Exception {
    check(!PocketRustCore.isNativeActive(), "missing DLL");
    check(PocketRustCore.statusSummary().contains("Java"), "fallback status");
    check(PocketRustCore.cleanSubscriptionUrl(LINK) == null && LINK.equals(
        NetworkRoutePolicy.normalizeSubscriptionUrl("<" + LINK + ">")), "Java URL policy");
    check(PocketRustCore.extractSubscriptionUrls(LINK) == null, "extract unavailable");
    check(PocketRustCore.parseSubscriptionPayload("") == null, "parse unavailable");
    check(PocketRustCore.compileFingerprint("{}") == null, "compile unavailable");
    check(PocketRustCore.evaluateFingerprintSelfCheck("{}", "{}") == null, "audit unavailable");
    check(PocketRustCore.checkAdblockUrl(AD) == null && BrowserTrackerBlocker.shouldBlock(true,
        "https://doubleclick.net/test", PAGE, false, Collections.emptySet()), "Java tracker protection");
    check(PocketRustCore.generateTotp(RFC_VECTOR, 59) == null &&
        "287082".equals(TotpGenerator.generate(RFC_VECTOR, 59000).code), "Java TOTP");
    rejects(() -> PocketRustCore.sealBundleV2("{}", SAMPLE), "no silent encryption downgrade");
    rejects(() -> PocketRustCore.openBundleV2("PCENV.v2.", SAMPLE), "no silent decryption downgrade");
    check(PocketRustCore.classifyRegion("Tokyo", "") == null
        && PocketRustCore.rankProxyCandidates("[]", "JP") == null
        && PocketRustCore.evaluateDnsLeak("[]", false, false, null, null) == null,
        "routing hands back to Java");
    check(PocketRustCore.sanitizeDiagnostic("token=fixture") == null
        && !DiagnosticSanitizer.sanitize("token=fixture").contains("fixture"), "Java redaction");
    check(PocketRustCore.planDownloadRanges(10, 4, "[]") == null
        && PocketRustCore.planZipReuse("", "[]") == null, "transfer hands back to Java");
    check(PocketRustCore.filterCookiesForUrl("[]", PAGE, 1) == null
        && PocketRustCore.mergeCookies("[]", "[]", 1) == null, "cookie policy hands back to Java");
    memory(false);
    origins();
  }

  private static void live() throws Exception {
    check(PocketRustCore.isNativeActive(), "DLL must load and identify itself");
    check(PocketRustCore.statusSummary().contains("0.2.0") && PocketRustCore.statusSummary().contains("FTS5"), "version");
    check(("subscription · fingerprint · vault · adblock · memory_store · routing · transfer · cookie_engine")
        .equals(PocketRustCore.modulesSummary()), "modules");
    check(LINK.equals(PocketRustCore.cleanSubscriptionUrl("\ufeff<" + LINK + "> ")), "clean");
    check(PocketRustCore.cleanSubscriptionUrl(null) == null, "null handle");
    check(PocketRustCore.cleanSubscriptionUrl("\ud800") == null, "isolated surrogate");
    JSONArray urls = PocketRustCore.extractSubscriptionUrls(LINK + "，" + LINK + "/two " + LINK);
    check(urls != null && urls.length() == 2 && LINK.equals(urls.getString(0)), "extract and deduplicate");

    String yaml = "proxies: [{name: '测试🌏', type: socks5, server: 203.0.113.48, port: 18080}]";
    JSONObject parsed = PocketRustCore.parseSubscriptionPayload(yaml);
    check(parsed != null && "clash".equals(parsed.getString("format")) && parsed.getInt("count") == 1, "Clash");
    check("测试🌏".equals(parsed.getJSONArray("nodes").getJSONObject(0).getString("name")), "modified UTF-8");
    String uri = "socks5://203.0.113.48:18080#example";
    check("uri".equals(PocketRustCore.parseSubscriptionPayload(uri).getString("format")), "URI");
    String encoded = Base64.getEncoder().encodeToString(uri.getBytes(UTF_8));
    check("base64".equals(PocketRustCore.parseSubscriptionPayload(encoded).getString("format")), "Base64");
    check(PocketRustCore.parseSubscriptionPayload(encoded+"===")==null, "reject excess Base64 padding");
    check(PocketRustCore.cleanSubscriptionUrl("\udfff")==null, "isolated low surrogate");
    check(PocketRustCore.cleanSubscriptionUrl("")==null, "empty JNI URL");
    check(PocketRustCore.parseSubscriptionPayload("proxies: [") == null, "invalid YAML");

    String profile = J.obj("os", "android", "seed", 42, "timezone", "Asia/Tokyo").toString();
    JSONObject compiled = PocketRustCore.compileFingerprint(profile);
    check(compiled != null && compiled.getString("script").contains("Asia/Tokyo"), "compiled injection script");
    JSONObject fp = compiled.getJSONObject("profile");
    check("Linux armv8l".equals(fp.getString("platform")), "compiled profile");
    JSONObject report = PocketRustCore.evaluateFingerprintSelfCheck(profile, fp.toString());
    check(report.getInt("pass") == 17 && report.getInt("score") == 100, "complete self check");
    report = PocketRustCore.evaluateFingerprintSelfCheck(profile, "{\"timezone\":\"UTC\"}");
    check(report.getInt("fail") == 1 && report.getInt("warn") == 16, "mismatch and missing measurements");

    ChromiumFingerprintSpec defaults = ChromiumFingerprintSpec.defaults();
    DeviceProfileCatalog.Profile dp = DeviceProfileCatalog.resolve(defaults.deviceProfile, "fixture", false);
    FingerprintLiveReport.Snapshot live = new FingerprintLiveReport.Snapshot();
    FingerprintLiveReport.Expected expected = new FingerprintLiveReport.Expected();
    live.platform = dp.jsPlatform();
    expected.expectedScreenWidth = dp.screenWidth;
    expected.expectedScreenHeight = dp.screenHeight;
    expected.expectedCores = live.hardwareConcurrency = dp.hardwareConcurrency;
    expected.rustAudit = PortableFingerprint.audit(defaults, dp, expected, live);
    check(expected.rustAudit != null && "pass".equals(expected.rustAudit.verdict), "matching Chromium observation");
    live.hardwareConcurrency++;
    expected.rustAudit = PortableFingerprint.audit(defaults, dp, expected, live);
    check("warn".equals(expected.rustAudit.verdict)
        && FingerprintLiveReport.evaluate(live, expected).items.contains(expected.rustAudit), "cross-audit in report");

    String text = J.obj("name", "测试🔒").toString();
    String pass = SAMPLE + '\0';
    String sealed = PocketRustCore.sealBundleV2(text, pass);
    check(sealed.startsWith("PCENV.v2.") && !sealed.contains("测试"), "v2 envelope");
    check(text.equals(PocketRustCore.openBundleV2(sealed, pass)), "Unicode/NUL round trip");
    rejects(() -> PocketRustCore.openBundleV2(sealed, SAMPLE), "wrong password");
    rejects(() -> PocketRustCore.openBundleV2(sealed + "X", pass), "tampering");
    rejects(() -> PocketRustCore.sealBundleV2("[]", pass), "reject non-object");

    EnvironmentBundleCodec.Bundle bundle = new EnvironmentBundleCodec.Bundle();
    bundle.envName = "跨端示例";
    bundle.portableProfile = PortableFingerprint.export(ChromiumFingerprintSpec.defaults(), "fixture", "158.0.0.0");
    bundle.adBlockWhitelistCsv = "example.org";
    byte[] bytes = EnvironmentBundleCodec.encrypt(bundle, SAMPLE.toCharArray());
    check(EnvironmentBundleCodec.isV2(bytes), "Android v2 export");
    JSONObject archive = new JSONObject(PocketRustCore.openBundleV2(new String(bytes, UTF_8), SAMPLE));
    check(archive.length() == 5 && "pocketchat.environment.v2".equals(archive.getString("schema"))
        && archive.has("region") && archive.has("fingerprint") && archive.has("exceptions")
        && archive.has("name"), "only portable fields");
    EnvironmentBundleCodec.Bundle imported = EnvironmentBundleCodec.decrypt(bytes, SAMPLE.toCharArray());
    check(bundle.envName.equals(imported.envName) && "example.org".equals(imported.adBlockWhitelistCsv)
        && !imported.includeVault && !imported.includeCookies && !imported.includeNetwork, "Android v2 import");

    archive.put("exceptions", J.arr("example.org", "example.org"));
    byte[] invalid = PocketRustCore.sealBundleV2(archive.toString(), SAMPLE).getBytes(UTF_8);
    rejects(() -> EnvironmentBundleCodec.decrypt(invalid, SAMPLE.toCharArray()), "duplicate portable hosts");
    archive.put("exceptions", J.arr()).put("schema", "unsupported");
    byte[] unknown = PocketRustCore.sealBundleV2(archive.toString(), SAMPLE).getBytes(UTF_8);
    rejects(() -> EnvironmentBundleCodec.decrypt(unknown, SAMPLE.toCharArray()), "unknown portable schema");

    JSONObject totp = PocketRustCore.generateTotp(RFC_VECTOR, 59);
    check("287082".equals(totp.getString("code")) && totp.getInt("remaining_seconds") == 1, "RFC 6238");
    check("287082".equals(TotpGenerator.generate(RFC_VECTOR, 59000).code), "TOTP integration");
    JSONObject match = PocketRustCore.checkAdblockUrl(AD);
    check(match.getBoolean("blocked") && match.getInt("rule_count") > 0, "native tracker rules");
    check(!PocketRustCore.checkAdblockUrl(PAGE).getBoolean("blocked"), "clean page");
    check(BrowserTrackerBlocker.shouldBlock(true, AD, PAGE, false, Collections.emptySet())
        && BrowserTrackerBlocker.rustHitCount() == 1, "Rust counter");
    check(!BrowserTrackerBlocker.shouldBlock(true, AD, PAGE, true, Collections.emptySet())
        && !BrowserTrackerBlocker.shouldBlock(true, AD, PAGE, false, Collections.singleton("example.com"))
        && !BrowserTrackerBlocker.shouldBlock(true, AD, "https://example.org/", false, Collections.emptySet())
        && BrowserTrackerBlocker.rustHitCount() == 1, "navigation, whitelist and first party");
    memory(true);
    origins();
    routing();
    transfer();
    cookies();
    check(PocketRustCore.isNativeActive(), "invalid inputs do not disable core");
    long methods = java.util.Arrays.stream(PocketRustCore.class.getDeclaredMethods())
        .filter(method -> Modifier.isNative(method.getModifiers())).count();
    check(methods == 23, "expected exactly 23 JNI declarations");
    System.out.println("PocketRustCore 0.2.0: " + methods + "/23 live JNI calls verified");
  }

  private static void awaitIdle(Path file) throws Exception {
    if (!System.getProperty("os.name").startsWith("Windows")) return;
    Path wal = file.resolveSibling(file.getFileName() + "-wal");
    for (int i=0; i<120 && Files.exists(wal); i++) Thread.sleep(50);
    check(!Files.exists(wal), "idle disk connection releases WAL");
  }

  private static void memory(boolean nativeExpected) throws Exception {
    Path dir = Files.createTempDirectory("pocket-memory-test-");
    Path file = dir.resolve("pocket_memory.sqlite3");
    String db = file.toString();
    try {
      JSONObject note = J.obj("id", "1", "kind", "note", "env_id", "a", "title", "指纹浏览器🌏",
          "tags", "Pocket", "body", "workbench", "updated_at", 42, "pinned", true);
      check(PocketRustCore.memoryUpsert(db, note.toString()), "memory upsert");
      check(PocketRustCore.memoryUpsert(db, J.obj("id", "2", "kind", "history", "env_id", "b",
          "title", "浏览记录", "url", PAGE, "updated_at", 43).toString()), "history upsert");
      JSONArray results = PocketRustCore.memorySearch(db, null, "note", "纹浏览 pocket Workbench", 4);
      check(results.length() == 1 && "指纹浏览器🌏".equals(results.getJSONObject(0).getString("title")),
          "CJK phrase and Latin terms across columns");
      check(PocketRustCore.memorySearch(db, "b", "note", "浏览", 4).length() == 0, "scope isolation");
      check(PocketRustCore.memorySearch(db, null, null, "浏览", 4).length() == 2, "global CJK search");
      check(PocketRustCore.memorySearch(db, null, null, "():*", 4).length() == 0, "literal query");
      check("1".equals(PocketRustCore.memorySearch(db, null, null, "", 1)
          .getJSONObject(0).getString("id")), "pinned first");
      check(PocketRustCore.memoryStats(db, "b").getJSONObject("by_kind").getInt("history") == 1,
          "per-environment statistics");
      check(PocketRustCore.memoryStats(db, null).getInt("total") == 2, "global count");
      check(PocketRustCore.searchResult(db,null,null,"nohit",4).error == PocketRustCore.MemoryError.NONE,
          "RT-15 empty search is successful");
      if (nativeExpected) {
        check(PocketRustCore.searchResult(dir.toString(),null,null,"term",4).error ==
            PocketRustCore.MemoryError.STORAGE_FAILURE, "RT-15 invalid database location");
        check(PocketRustCore.searchResult("",null,null,"term",4).error ==
            PocketRustCore.MemoryError.INVALID_INPUT, "RT-15 invalid input");
        if (System.getProperty("os.name").startsWith("Windows")) {
          // Wait for the idle cache to close its WAL handles before taking a competing lock.
          awaitIdle(file);
          try (var channel = java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.WRITE);
               var lock = channel.lock(0x40000000L,512,false)) {
            var result = PocketRustCore.searchResult(db,null,null,"term",4);
            check(result.value == null && result.retryable(), "RT-15 SQLite busy is retryable");
          }
        }
        check(PocketRustCore.memoryStats(db, null).getLong("db_bytes") > 0, "SQLite file allocation");
        byte[] bytes = Files.readAllBytes(file);
        check(new String(bytes, 0, 16, UTF_8).equals("SQLite format 3\0") && bytes[18] == 2 && bytes[19] == 2,
            "persistent SQLite WAL header");
        check(new String(bytes, UTF_8).contains("USING fts5"), "FTS5 virtual table schema");
      } else {
        check(!Files.exists(file), "fallback never overwrites SQLite");
      }
      check(PocketRustCore.memoryUpsert(db, note.put("title", "new").toString())
          && PocketRustCore.memorySearch(db, null, null, "指纹", 3).length() == 0, "reindex on update");
      check(PocketRustCore.memoryDelete(db, "1") && !PocketRustCore.memoryDelete(db, "1"), "delete once");
      check(PocketRustCore.memoryStats(db, null).getInt("total") == 1, "delete reflected in stats");
      check(!PocketRustCore.memoryUpsert(db, note.put("kind", "invalid").toString()), "reject unknown kind");
    } finally {
      PocketRustCore.clearFallbackMemory(db);
      if (nativeExpected) awaitIdle(file);
      Files.deleteIfExists(file);
      Files.deleteIfExists(dir.resolve("pocket_memory.sqlite3-wal"));
      Files.deleteIfExists(dir.resolve("pocket_memory.sqlite3-shm"));
      Files.deleteIfExists(dir);
    }
  }

  private static void origins() {
    check(PocketRustCore.vaultOriginMatches("HTTPS://EXAMPLE.com:443", PAGE + "login"), "origin normalization");
    check(PocketRustCore.vaultOriginMatches("http://[::1]", "http://[::1]:80/a"), "IPv6 origin");
    for (String other : new String[] { null, "", "http://example.com", "https://example.com:8443",
        "https://example.com.example.org", "https://sub.example.com", "https://example.org@example.com",
        "https://example.com\\@example.org", "https://example.com:65536", "file:///example.com" }) {
      check(!PocketRustCore.vaultOriginMatches(PAGE, other), "deny foreign or ambiguous origin");
    }
  }

  private static void routing() throws Exception {
    check("JP".equals(PocketRustCore.classifyRegion("Tokyo", "").getString("code")), "region");
    String candidates = J.arr(J.obj("name", "US"), J.obj("name", "JP")).toString();
    JSONArray ranked = PocketRustCore.rankProxyCandidates(candidates, "JP");
    check(ranked.length() == 2 && ranked.getJSONObject(0).getInt("index") == 1, "stable region ranking");
    JSONObject leak = PocketRustCore.evaluateDnsLeak("[\"203.0.113.48\"]", true, false, "JP", "US");
    check("leak".equals(leak.getString("verdict")) && !leak.toString().contains("203.0.113.48"),
        "DNS country mismatch without exposing server");
    check("safe".equals(PocketRustCore.evaluateDnsLeak("[\"::1\"]", true, false, null, null)
        .getString("verdict")), "loopback DNS");
    String clean = PocketRustCore.sanitizeDiagnostic("127.0.0.1 203.0.113.48 token=fixture\n"
        + "Cookie: a=fixture; b=fixture\nAuthorization: Bearer fixture\n"
        + "https://fixture:fixture@sub.example.com/sub/fixture?token=fixture");
    check(clean.contains("127.0.0.1") && !clean.contains("203.0.113.48") && !clean.contains("fixture"),
        "redact addresses, URL credentials, subscriptions and folded secrets");
  }

  private static void transfer() throws Exception {
    check("[[0,1],[6,9]]".equals(PocketRustCore.planDownloadRanges(10, 4, "[[3,5],[2,4]]").toString()),
        "inclusive download gaps");
    check(PocketRustCore.planDownloadRanges(-1, 4, "[]") == null, "negative byte count");
    Path file = Files.createTempFile("pocket-reuse-", ".zip");
    try {
      byte[] payload = new byte[256 * 1024];
      CRC32 crc = new CRC32();
      crc.update(payload);
      try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
        ZipEntry entry = new ZipEntry("data.bin");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(payload.length);
        entry.setCrc(crc.getValue());
        zip.putNextEntry(entry);
        zip.write(payload);
      }
      JSONObject entry = J.obj("name", "data.bin", "compression_method", 0, "crc32", crc.getValue(),
          "compressed_size", payload.length, "uncompressed_size", payload.length);
      String path = file.toString();
      JSONObject plan = PocketRustCore.planZipReuse(path, J.arr(entry).toString());
      check(plan.getInt("matched_count") == 1 && plan.getInt("reused_bytes") == payload.length,
          "matching ZIP member");
      check(PocketRustCore.planZipReuse(path, J.arr(entry.put("crc32", 0)).toString())
          .getInt("matched_count") == 0, "CRC mismatch");
      check(Sha256.hash(Files.readAllBytes(file)).equals(PocketRustCore.sha256File(path)), "file digest");
    } finally {
      Files.deleteIfExists(file);
    }
  }

  private static void cookies() throws Exception {
    JSONObject cookie = PocketRustCore.parseSetCookie(
        "Set-Cookie: theme=demo; Secure; HttpOnly; Path=/login", PAGE, 1);
    check(cookie.getBoolean("http_only") && !cookie.getBoolean("include_subdomains"), "Set-Cookie flags");
    String existing = J.arr(cookie).toString();
    JSONArray jar = PocketRustCore.mergeCookies(existing, J.arr(cookie.put("value", "new")).toString(), 1);
    check(jar.length() == 1 && "new".equals(jar.getJSONObject(0).getString("value")), "cookie replacement");
    check(PocketRustCore.filterCookiesForUrl(jar.toString(), PAGE + "login/dashboard", 1).length() == 1,
        "cookie path");
    for (String denied : new String[] { PAGE + "login2", "http://example.com/login", "https://sub.example.com/login" }) {
      check(PocketRustCore.filterCookiesForUrl(jar.toString(), denied, 1).length() == 0,
          "cookie path boundary, transport and host isolation");
    }
    check(PocketRustCore.filterCookiesForUrl(J.arr(cookie.put("expires", 2)).toString(), PAGE + "login", 2)
        .length() == 0, "expired cookie");
  }

  private static void ipad(Path path) throws Exception {
    String fixture = Files.readString(path, UTF_8);
    byte[] bytes = PocketRustCore.sealBundleV2(fixture, SAMPLE).getBytes(UTF_8);
    EnvironmentBundleCodec.Bundle imported = EnvironmentBundleCodec.decrypt(bytes, SAMPLE.toCharArray());
    check("跨端示例".equals(imported.envName) && "example.org".equals(imported.adBlockWhitelistCsv), "iPad archive");
    check("JP".equals(imported.portableRegion) && imported.notes.isEmpty(), "iPad region isolated from notes");
    check("Asia/Tokyo".equals(new JSONObject(imported.fingerprintSpecJson).getString("timezoneMode")), "iPad timezone");
    System.out.println("iPad environment-v2 fixture verified");
  }

  public static void main(String[] args) throws Exception {
    if ("fallback".equals(args[0])) fallback();
    else if ("live".equals(args[0])) {
      live();
      if (args.length > 1) ipad(Path.of(args[1]));
    } else throw new IllegalArgumentException();
    System.out.println("PocketRustCore JNI " + args[0] + ": " + checks + " checks passed");
  }
}
