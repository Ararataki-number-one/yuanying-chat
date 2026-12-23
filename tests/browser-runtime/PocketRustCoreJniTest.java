package local.pocketchat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Collections;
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
  }

  private static void live() throws Exception {
    check(PocketRustCore.isNativeActive(), "DLL must load and identify itself");
    check(PocketRustCore.statusSummary().contains("0.1.0") && PocketRustCore.statusSummary().contains("JNI"), "version");
    check("subscription · fingerprint · vault · adblock".equals(PocketRustCore.modulesSummary()), "modules");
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
    check(PocketRustCore.isNativeActive(), "invalid inputs do not disable core");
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
