package local.pocketchat;

import java.util.*;

/** Pure-JVM host unit tests for DiagnosticSanitizer, EntryLatencyPolicy, SavedTabsCodec, and FingerprintEnvironmentPolicy. */
public final class PocketCoreFeaturesTest {
  private static int passed = 0;

  private static void check(String name, boolean ok) {
    if (!ok) throw new AssertionError("FAILED: " + name);
    passed++;
  }

  public static void main(String[] args) {
    testDiagnosticSanitizer();
    testEntryLatencyPolicy();
    testSavedTabsCodec();
    testFingerprintEnvironmentPolicy();
    System.out.println("{\"passed\":" + passed + ",\"suite\":\"PocketCoreFeaturesTest\",\"pureJvm\":true}");
  }

  private static void testDiagnosticSanitizer() {
    // 1. Null and empty safety
    check("sanitize null -> empty", "".equals(DiagnosticSanitizer.sanitize(null)));
    check("sanitize empty -> empty", "".equals(DiagnosticSanitizer.sanitize("")));

    // 2. Scrubs proxy/subscription URLs with embedded credentials
    String urls = "sub=https://user:pass@sub.example.com/clash?token=abc123 "
        + "socks=socks5://alice:s3cr3t@1.2.3.4:1080 "
        + "vless=vless://uuid@node.example.net:443#HK "
        + "trojan=trojan://pw@t.example.org:443";
    String scrubbedUrls = DiagnosticSanitizer.sanitize(urls);
    check("no https url survives", !scrubbedUrls.contains("sub.example.com") && !scrubbedUrls.contains("abc123"));
    check("no socks5 url survives", !scrubbedUrls.contains("alice") && !scrubbedUrls.contains("s3cr3t") && !scrubbedUrls.contains("1.2.3.4"));
    check("no vless/trojan url survives", !scrubbedUrls.contains("node.example.net") && !scrubbedUrls.contains("t.example.org"));

    // 3. Scrubs valid IPv4 while preserving Chromium 4-part version and semver
    String report = "版本：2.2.4 (129)\n内核：Chromium 158.0.8127.18 / Cefrium 0.22.0\n"
        + "意外泄露出口：133.157.76.155 与内网 10.0.0.1\n";
    String cleanReport = DiagnosticSanitizer.sanitize(report);
    check("preserves Chromium 158.0.8127.18", cleanReport.contains("158.0.8127.18"));
    check("preserves app semver 2.2.4 and 0.22.0", cleanReport.contains("2.2.4") && cleanReport.contains("0.22.0"));
    check("scrubs exit and private IPv4", !cleanReport.contains("133.157.76.155") && !cleanReport.contains("10.0.0.1") && cleanReport.contains("[IP已脱敏]"));

    // 4. Scrubs secret key-value pairs and Bearer tokens
    String secrets = "password=MyTopSecret123 secret:xyz987 token=tok_live_999 Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.abc Cookie: session=deadbeef";
    String cleanSecrets = DiagnosticSanitizer.sanitize(secrets);
    check("scrubs password/secret/token/cookie", !cleanSecrets.contains("MyTopSecret123")
        && !cleanSecrets.contains("xyz987")
        && !cleanSecrets.contains("tok_live_999")
        && !cleanSecrets.contains("deadbeef"));
    check("scrubs Bearer JWT token", !cleanSecrets.contains("eyJhbGciOiJIUzI1NiJ9"));
  }

  private static void testEntryLatencyPolicy() {
    // 1. Subscription scope isolation
    check("exact subscription hash matches", EntryLatencyPolicy.scopeMatches("unified-delay-trace-v2:exitFP:subHashA", "subHashA"));
    check("different subscription hash rejected", !EntryLatencyPolicy.scopeMatches("unified-delay-trace-v2:exitFP:subHashA", "subHashB"));
    check("empty hash acts as wildcard", EntryLatencyPolicy.scopeMatches("unified-delay-trace-v2:exitFP:subHashA", ""));
    check("null scope rejected for non-empty hash", !EntryLatencyPolicy.scopeMatches(null, "subHashA"));

    // 2. Badge text & tone grading
    check("85ms -> green", "85ms".equals(EntryLatencyPolicy.badgeText(2, 85))
        && EntryLatencyPolicy.badgeTone(2, 85) == EntryLatencyPolicy.TONE_GREEN);
    check("149ms -> green boundary", EntryLatencyPolicy.badgeTone(1, 149) == EntryLatencyPolicy.TONE_GREEN);
    check("150ms -> amber boundary", EntryLatencyPolicy.badgeTone(1, 150) == EntryLatencyPolicy.TONE_AMBER);
    check("400ms -> amber upper boundary", EntryLatencyPolicy.badgeTone(1, 400) == EntryLatencyPolicy.TONE_AMBER);
    check("401ms -> red boundary", "401ms".equals(EntryLatencyPolicy.badgeText(1, 401))
        && EntryLatencyPolicy.badgeTone(1, 401) == EntryLatencyPolicy.TONE_RED);
    check("failed probe -> 超时 red", "超时".equals(EntryLatencyPolicy.badgeText(2, -1))
        && EntryLatencyPolicy.badgeTone(2, -1) == EntryLatencyPolicy.TONE_RED);
    check("unmeasured -> 未测 muted", "未测".equals(EntryLatencyPolicy.badgeText(0, -1))
        && EntryLatencyPolicy.badgeTone(0, -1) == EntryLatencyPolicy.TONE_MUTED);

    // 3. Deterministic sorting: healthy ascending -> unmeasured (original order) -> failed (original order)
    List<String> input = Arrays.asList("Entry|Timeout1", "Entry|Unmeasured1", "Entry|Slow300", "Entry|Fast90B", "Entry|Fast90A", "Entry|Timeout2", "Entry|Unmeasured2", "Entry|Fast45");
    Map<String, int[]> map = new HashMap<>();
    map.put("Entry|Timeout1", new int[]{2, -1});
    map.put("Entry|Slow300", new int[]{3, 300});
    map.put("Entry|Fast90B", new int[]{1, 90});
    map.put("Entry|Fast90A", new int[]{1, 90});
    map.put("Entry|Timeout2", new int[]{1, 0});
    map.put("Entry|Fast45", new int[]{2, 45});
    List<String> sorted = EntryLatencyPolicy.sortByLatency(input, map);
    List<String> expected = Arrays.asList(
        "Entry|Fast45", "Entry|Fast90B", "Entry|Fast90A", "Entry|Slow300",
        "Entry|Unmeasured1", "Entry|Unmeasured2",
        "Entry|Timeout1", "Entry|Timeout2"
    );
    check("sort order healthy asc -> unmeasured -> failed with stable ties", expected.equals(sorted));
    check("sort does not mutate caller list", "Entry|Timeout1".equals(input.get(0)));
  }

  private static void testSavedTabsCodec() {
    // 1. Valid prepare + restore round-trip
    List<String> tabs = Arrays.asList("https://chatgpt.com/", "https://example.com/", "https://www.iana.org/");
    SavedTabsCodec.Result prepared = SavedTabsCodec.prepare("env-uuid-1", 3, tabs, 1, 8);
    check("prepare accepts valid public https tabs", prepared != null && prepared.urls.size() == 3 && prepared.selected == 1);

    SavedTabsCodec.Result restored = SavedTabsCodec.restore("env-uuid-1", 3, "env-uuid-1", 3, prepared.urls, prepared.selected, 8);
    check("restore succeeds on exact (envId, gen)", restored != null && restored.urls.equals(tabs) && restored.selected == 1);

    // 2. Identity isolation (prevent reset/recreated environment leaks!)
    check("restore rejects different environmentId", SavedTabsCodec.restore("env-uuid-2", 3, "env-uuid-1", 3, tabs, 0, 8) == null);
    check("restore rejects stale generation after reset", SavedTabsCodec.restore("env-uuid-1", 4, "env-uuid-1", 3, tabs, 0, 8) == null);

    // 3. Unsafe URL filtering
    List<String> mixed = Arrays.asList("javascript:alert(1)", "file:///etc/passwd", "http://127.0.0.1:8080/", "data:text/html,hi", "https://chatgpt.com/");
    SavedTabsCodec.Result filtered = SavedTabsCodec.prepare("env-uuid-1", 0, mixed, 4, 8);
    check("filters disallowed schemes & loopback hosts", filtered != null && filtered.urls.size() == 1 && "https://chatgpt.com/".equals(filtered.urls.get(0)) && filtered.selected == 0);

    // 4. Cap at MAX_TABS and clamp out-of-range selected index
    List<String> twelve = new ArrayList<>();
    for (int i = 0; i < 12; i++) twelve.add("https://site" + i + ".example.com/");
    SavedTabsCodec.Result capped = SavedTabsCodec.prepare("env-uuid-1", 1, twelve, 99, 8);
    check("enforces MAX_TABS=8 and clamps high selected index", capped != null && capped.urls.size() == 8 && capped.selected == 7);

    SavedTabsCodec.Result lowClamp = SavedTabsCodec.prepare("env-uuid-1", 1, tabs, -5, 8);
    check("clamps negative selected index to 0", lowClamp != null && lowClamp.selected == 0);

    // 5. All-invalid URLs return null
    check("all-invalid URLs yield null", SavedTabsCodec.prepare("env-uuid-1", 1, Arrays.asList("javascript:void(0)", "about:blank"), 0, 8) == null);
  }

  private static void testFingerprintEnvironmentPolicy() {
    String seedA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    String seedB = "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210";

    // 1. Exit-geo resolution & exact city-level GeoIP timezone priority
    FingerprintEnvironmentPolicy.LocaleProfile usEast = FingerprintEnvironmentPolicy.resolveForExit("US", "America/New_York");
    check("US + GeoIP New_York keeps exact timezone", usEast != null
        && "America/New_York".equals(usEast.timezone)
        && "en-US".equals(usEast.locale)
        && usEast.acceptLanguages.startsWith("en-US"));

    FingerprintEnvironmentPolicy.LocaleProfile jpDefault = FingerprintEnvironmentPolicy.resolveForExit("jp", "Invalid/Zone");
    check("JP ignores invalid GeoIP timezone and uses Asia/Tokyo", jpDefault != null
        && "Asia/Tokyo".equals(jpDefault.timezone)
        && "ja-JP".equals(jpDefault.locale)
        && jpDefault.acceptLanguages.contains("ja-JP"));

    check("unknown empty exit returns null", FingerprintEnvironmentPolicy.resolveForExit("", "") == null);

    // 2. Effective timezone/locale modes
    check("auto timezone follows exit", "Asia/Singapore".equals(FingerprintEnvironmentPolicy.resolveEffectiveTimezone("auto", "SG", "")));
    check("system timezone returns empty", "".equals(FingerprintEnvironmentPolicy.resolveEffectiveTimezone("system", "US", "America/New_York")));
    check("explicit IANA timezone respected", "Europe/Berlin".equals(FingerprintEnvironmentPolicy.resolveEffectiveTimezone("Europe/Berlin", "US", "")));
    check("rejects malformed timezone id", !FingerprintEnvironmentPolicy.isValidIanaTimezone("../etc/passwd")
        && !FingerprintEnvironmentPolicy.isValidIanaTimezone("Fake/Mars_City"));
    check("auto locale resolves Accept-Language", FingerprintEnvironmentPolicy.acceptLanguagesForLocale("zh-TW").startsWith("zh-TW,zh"));

    // 3. Deterministic hardware concurrency & WebGL profiles (mobile vs desktop coherent!)
    int mobCores1 = FingerprintEnvironmentPolicy.resolveHardwareConcurrency("auto", seedA, false);
    int mobCores2 = FingerprintEnvironmentPolicy.resolveHardwareConcurrency("auto", seedA, false);
    int deskCores = FingerprintEnvironmentPolicy.resolveHardwareConcurrency("auto", seedA, true);
    check("hardwareConcurrency deterministic and valid", mobCores1 == mobCores2 && mobCores1 >= 4 && deskCores >= 4);
    check("system hardwareConcurrency returns 0", FingerprintEnvironmentPolicy.resolveHardwareConcurrency("system", seedA, false) == 0);
    check("explicit hardwareConcurrency parses 8", FingerprintEnvironmentPolicy.resolveHardwareConcurrency("8", seedA, false) == 8);

    FingerprintEnvironmentPolicy.WebGlProfile mobGlA = FingerprintEnvironmentPolicy.deriveWebGlProfile(seedA, false);
    FingerprintEnvironmentPolicy.WebGlProfile mobGlA2 = FingerprintEnvironmentPolicy.deriveWebGlProfile(seedA, false);
    FingerprintEnvironmentPolicy.WebGlProfile deskGlA = FingerprintEnvironmentPolicy.deriveWebGlProfile(seedA, true);
    check("mobile WebGL deterministic ANGLE ES", mobGlA.renderer.equals(mobGlA2.renderer) && mobGlA.renderer.contains("OpenGL ES"));
    check("desktop WebGL coherent OpenGL 4.6 Linux", deskGlA.renderer.contains("OpenGL 4.6") && !deskGlA.renderer.contains("Adreno") && !deskGlA.renderer.contains("Mali"));
    check("desktop DPR avoids mobile fractional 2.75", FingerprintEnvironmentPolicy.desktopDeviceScaleFactor(seedA, 2.75f) == 1.0
        || FingerprintEnvironmentPolicy.desktopDeviceScaleFactor(seedA, 2.75f) == 2.0);
    check("different seeds remain valid profiles", !FingerprintEnvironmentPolicy.deriveWebGlProfile(seedB, true).vendor.isEmpty());

    // 4. Cross-signal consistency audit
    FingerprintEnvironmentPolicy.AuditReport aligned = FingerprintEnvironmentPolicy.auditConsistency(
        "US", "America/New_York", "America/New_York", "Asia/Shanghai",
        "en-US", "zh-CN", false, true, "realistic", true, "proxy", true, 8);
    check("fully aligned US profile scores 100 and aligned=true", aligned.score == 100 && aligned.aligned && !aligned.needsExitAlignment && aligned.issues.isEmpty());

    FingerprintEnvironmentPolicy.AuditReport mismatch = FingerprintEnvironmentPolicy.auditConsistency(
        "US", "America/Los_Angeles", "", "Asia/Shanghai",
        "", "zh-CN", true, true, "hide", true, "proxy", true, 0);
    check("US exit + Shanghai TZ + zh-CN triggers exit alignment warning", !mismatch.aligned && mismatch.needsExitAlignment && mismatch.score <= 60 && mismatch.issues.size() >= 3);

    // 5. Traditional vs Simplified Chinese locale distinction
    check("TW exit rejects zh-CN as mismatch", !FingerprintEnvironmentPolicy.localeMatchesCountry("zh-CN", "TW", "zh-TW"));
    check("TW exit accepts zh-TW and HK accepts en-HK", FingerprintEnvironmentPolicy.localeMatchesCountry("zh-TW", "TW", "zh-TW")
        && FingerprintEnvironmentPolicy.localeMatchesCountry("en-US", "HK", "zh-HK"));
  }
}
