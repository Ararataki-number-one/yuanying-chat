package local.pocketchat;

import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Pure-JVM host unit tests for core PocketChat policies and codecs. */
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
    testPdfExportFilename();
    testDeviceProfileCatalog();
    testEntryCongestionPolicy();
    testFingerprintLiveReport();
    testFastOriginCacheAndTabHibernation();
    testCustomMultiLanguagePolicy();
    testTrimMemoryAndDeepFingerprintReport();
    testMultiOsDesktopIframeGuardAndTrackerBlocker();
    testWorkerConsistencyAndOrientationPolicy();
    testCookieCodecAndAppLockPolicy();
    testDnsProtectionAndLeakVerdict();
    testGeolocationAndWebRtcIceProbe();
    testTotpAndVaultCodec();
    testPcenvBundleCodec();
    testGoogleAuthCompatPolicy();
    testBrowserHomePresets();
    testBrowserStabilityPolicy();
    testQrScanPolicy();
    testExtendedFingerprintAndOsCatalog();
    testAuditSecurityHardening();
    testTabThumbnailPolicy();
    testNetworkRoutePolicy();
    testSubscriptionFetchAndDiagnostics();
    testSubscriptionDeadlineAndCancellation();
    testSubscriptionTask();
    System.out.println("{\"passed\":" + passed + ",\"suite\":\"PocketCoreFeaturesTest\",\"pureJvm\":true}");
  }

  private static void testSubscriptionTask() {
    java.util.concurrent.ExecutorService main = java.util.concurrent.Executors.newSingleThreadExecutor();
    CountDownLatch release = new CountDownLatch(1);
    try {
      Thread ui = main.submit(Thread::currentThread).get(2, TimeUnit.SECONDS);
      for (Throwable failure : new Throwable[] {
          new ExceptionInInitializerError("private.invalid"), new NoClassDefFoundError("private.invalid"),
          new OutOfMemoryError("private.invalid"), new IllegalStateException("private.invalid"),
          new java.io.IOException("private.invalid")}) {
        java.util.concurrent.CompletableFuture<String> done = new java.util.concurrent.CompletableFuture<>();
        SubscriptionTask.start("parse", 2000, main, task -> {
          if (failure instanceof Error) throw (Error) failure;
          throw (Exception) failure;
        }, (result, error) -> done.complete(Thread.currentThread() == ui && result == null ? error : ""));
        String message = done.get(3, TimeUnit.SECONDS);
        check("Setup failures reach UI safely: " + failure.getClass().getSimpleName(),
            message.startsWith("[parse]") && !message.contains("private"));
      }
      AtomicInteger callbacks = new AtomicInteger();
      CountDownLatch started = new CountDownLatch(1), interrupted = new CountDownLatch(1);
      CountDownLatch closed = new CountDownLatch(1), returned = new CountDownLatch(1);
      java.util.concurrent.CompletableFuture<String> timeout = new java.util.concurrent.CompletableFuture<>();
      SubscriptionTask stuck = SubscriptionTask.start("read", 450, main, task -> {
        task.stage("core");
        task.onCancel(() -> {
          closed.countDown();
          try { release.await(); } catch (InterruptedException ignored) {}
        });
        started.countDown();
        while (release.getCount() != 0) {
          try { release.await(); } catch (InterruptedException ignored) { interrupted.countDown(); }
        }
        returned.countDown();
        return "late";
      }, (result, error) -> {
        callbacks.incrementAndGet();
        timeout.complete(result == null && Thread.currentThread() == ui ? error : "");
      });
      check("worker started", started.await(2, TimeUnit.SECONDS));
      java.util.concurrent.CompletableFuture<String> second = new java.util.concurrent.CompletableFuture<>();
      SubscriptionTask.start("parse", 1500, main, task -> "next", (result, error) -> second.complete(result));
      check("a stuck predecessor cannot starve a paste", "next".equals(second.get(2, TimeUnit.SECONDS)));
      String label = timeout.get(2, TimeUnit.SECONDS);
      check("independent watchdog delivers current stage", label.startsWith("[core]") && label.contains("超时"));
      check("interrupt and abort are independent", closed.await(1, TimeUnit.SECONDS)
          && interrupted.await(1, TimeUnit.SECONDS));
      java.util.concurrent.CompletableFuture<String> cleanup = new java.util.concurrent.CompletableFuture<>();
      SubscriptionTask.start("save", 200, main, task -> {
        try { return "ignored"; } finally { throw new LinkageError("private.invalid"); }
      }, (result, error) -> cleanup.complete(error));
      check("cleanup errors cannot lose callback", cleanup.get(2, TimeUnit.SECONDS).startsWith("[save]"));
      stuck.cancel();
      release.countDown();
      check("late worker returned", returned.await(1, TimeUnit.SECONDS));
      String stored = NetworkSubscriptionCatalogPolicy.error("[fetch] HTTP 403 private.invalid");
      check("stage and HTTP status survive storage", stored.startsWith("[fetch]") && stored.contains("403")
          && !stored.contains("private") && !NetworkSubscriptionCatalogPolicy.displayError(stored, false).contains("已保留"));
      check("suffix cannot bypass redaction", !NetworkSubscriptionCatalogPolicy.displayError(
          "[core] private.invalid，已保留上次可用节点", false).contains("private"));
      Thread.sleep(60);
      check("timeout, user cancel and late success complete once", callbacks.get() == 1);
    } catch (Exception failure) {
      throw new AssertionError("Subscription task failed", failure);
    } finally {
      release.countDown();
      main.shutdownNow();
    }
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
    String folded = DiagnosticSanitizer.sanitize("访问https://private.example/ private:sample@private.example\nSet-Cookie: a=private1; b=private2\r\n\tprivate3\n"
        + "{\"access_token\":\"private4 private5\"}\nBasic private6\n/sub/private7\n"
        + "2001:db8::decaf [::ffff:192.0.2.1]:443 2001:db8:0:1:1:1:1:2\nOK");
    check("folded headers, scalar secrets, subscription paths and IPv6 are scrubbed",
        !folded.contains("private") && !folded.contains("db8") && !folded.contains("ffff")
            && !folded.contains("192.0") && folded.endsWith("OK"));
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

    // 4. Fastest healthy candidate selection & delay lookup
    List<String> healthy = EntryLatencyPolicy.healthyByLatency(input, map);
    check("healthyByLatency excludes unmeasured & failed and preserves ties",
        Arrays.asList("Entry|Fast45", "Entry|Fast90B", "Entry|Fast90A", "Entry|Slow300").equals(healthy));
    check("pickFastestHealthy returns lowest positive delay node",
        "Entry|Fast45".equals(EntryLatencyPolicy.pickFastestHealthy(input, map)));
    check("pickFastestHealthy tie-breaks by original list order",
        "Entry|Fast90B".equals(EntryLatencyPolicy.pickFastestHealthy(
            Arrays.asList("Entry|Timeout1", "Entry|Fast90B", "Entry|Fast90A"), map)));
    check("pickFastestHealthy returns empty when all unreachable or unmeasured",
        "".equals(EntryLatencyPolicy.pickFastestHealthy(
            Arrays.asList("Entry|Timeout1", "Entry|Unmeasured1", "Entry|Timeout2"), map)));
    check("delayOf returns positive ms or -1 for unmeasured/failed",
        EntryLatencyPolicy.delayOf(map, "Entry|Fast45") == 45
            && EntryLatencyPolicy.delayOf(map, "Entry|Timeout1") == -1
            && EntryLatencyPolicy.delayOf(map, "Entry|Unmeasured1") == -1);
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

  private static void testPdfExportFilename() {
    // 1. Clean title + timestamp
    check("clean title with timestamp",
        "ChatGPT 长对话笔记_20261201_1830.pdf".equals(DownloadFileFormat.pdfExportName("ChatGPT 长对话笔记", "https://chatgpt.com/c/123", "20261201_1830")));

    // 2. Strips illegal filesystem chars, control chars, and duplicate .pdf suffix
    String sanitized = DownloadFileFormat.pdfExportName("Report: Q4/2026*Draft\n.PDF", "https://example.com/", "20261201");
    check("sanitizes illegal chars and strips duplicate .pdf",
        sanitized.endsWith("_20261201.pdf") && !sanitized.contains(":") && !sanitized.contains("/") && !sanitized.contains("*") && !sanitized.contains(".PDF"));

    // 3. Falls back to URL host when title is empty
    check("empty title falls back to URL host",
        "chatgpt.com_20261201.pdf".equals(DownloadFileFormat.pdfExportName("   ", "https://chatgpt.com/c/abc", "20261201")));

    // 4. Falls back to default Chinese stem when both title and URL are blank
    check("blank title & URL falls back to 网页导出",
        "网页导出.pdf".equals(DownloadFileFormat.pdfExportName("", "", "")));

    // 5. Caps very long titles while preserving timestamp and .pdf extension
    String longTitle = "A".repeat(120);
    String capped = DownloadFileFormat.pdfExportName(longTitle, "https://example.com/", "20261201_1830");
    check("long title capped and keeps .pdf", capped.endsWith("_20261201_1830.pdf") && capped.length() <= 80);
  }

  private static void testDeviceProfileCatalog() {
    String seedA = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    String seedB = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";

    // 1. Catalog validation
    check("auto, generic, pixel-9, linux-nvidia-4060 valid",
        DeviceProfileCatalog.isValidProfileId("auto")
            && DeviceProfileCatalog.isValidProfileId("generic")
            && DeviceProfileCatalog.isValidProfileId("pixel-9")
            && DeviceProfileCatalog.isValidProfileId("linux-nvidia-4060"));
    check("unknown and null profile ids rejected",
        !DeviceProfileCatalog.isValidProfileId(null) && !DeviceProfileCatalog.isValidProfileId("iphone-99"));

    // 2. Deterministic auto resolution per seed and mode
    DeviceProfileCatalog.Profile m1 = DeviceProfileCatalog.resolve("auto", seedA, false);
    DeviceProfileCatalog.Profile m2 = DeviceProfileCatalog.resolve("auto", seedA, false);
    DeviceProfileCatalog.Profile d1 = DeviceProfileCatalog.resolve("auto", seedA, true);
    check("auto mobile deterministic and Android ES",
        m1 == m2 && !m1.desktop && "Android".equals(m1.platform) && m1.webglRenderer.contains("OpenGL ES") && m1.deviceMemory >= 4);
    check("auto desktop deterministic and coherent Windows/macOS/Linux profile",
        d1 == DeviceProfileCatalog.resolve("auto", seedA, true)
            && d1.desktop
            && ("Windows".equals(d1.platform) || "macOS".equals(d1.platform) || "Linux".equals(d1.platform))
            && (d1.webglRenderer.contains("Direct3D11") || d1.webglRenderer.contains("Metal") || d1.webglRenderer.contains("OpenGL 4.6"))
            && d1.model.isEmpty());

    // 3. Explicit profile resolution and cross-mode fallback safety
    DeviceProfileCatalog.Profile pixel9 = DeviceProfileCatalog.resolve("pixel-9", seedB, false);
    check("explicit pixel-9 resolves coherent Pixel 9 / Android 15 / Mali-G715",
        "pixel-9".equals(pixel9.id) && "Pixel 9".equals(pixel9.model) && "15.0.0".equals(pixel9.platformVersion)
            && pixel9.webglRenderer.contains("Mali-G715") && pixel9.buildUserAgent("158.0.8127.18").contains("Mobile Safari"));

    DeviceProfileCatalog.Profile mismatchMode = DeviceProfileCatalog.resolve("pixel-9", seedB, true);
    check("mobile profile id under desktop mode falls back to coherent desktop profile",
        mismatchMode.desktop
            && ("Windows".equals(mismatchMode.platform) || "macOS".equals(mismatchMode.platform) || "Linux".equals(mismatchMode.platform))
            && !mismatchMode.webglRenderer.contains("OpenGL ES"));

    DeviceProfileCatalog.Profile rtx = DeviceProfileCatalog.resolve("linux-nvidia-4060", seedA, true);
    check("explicit desktop RTX 4060 builds desktop Chrome UA without Mobile",
        "linux-nvidia-4060".equals(rtx.id) && rtx.hardwareConcurrency == 16 && !rtx.buildUserAgent("158.0.8127.18").contains("Mobile"));

    // 4. Generic reduced UA profile
    DeviceProfileCatalog.Profile genMob = DeviceProfileCatalog.resolve("generic", seedA, false);
    DeviceProfileCatalog.Profile genDesk = DeviceProfileCatalog.resolve("generic", seedA, true);
    check("generic mobile uses reduced K model and Android 10",
        "generic".equals(genMob.id) && "K".equals(genMob.model) && "10.0.0".equals(genMob.platformVersion));
    check("generic desktop uses Linux x86_64",
        "generic".equals(genDesk.id) && genDesk.desktop && "x86".equals(genDesk.architecture));
  }

  private static void testEntryCongestionPolicy() {
    List<String> pool = Arrays.asList("Entry|HK1", "Entry|JP1", "Entry|SG1", "Entry|US1");
    Map<String, int[]> samples = new HashMap<>();
    samples.put("Entry|HK1", new int[]{2, 1100});
    samples.put("Entry|JP1", new int[]{2, 180});
    samples.put("Entry|SG1", new int[]{1, 420});
    samples.put("Entry|US1", new int[]{1, -1});

    // 1. Healthy active entry (<800ms) never triggers suggestion
    check("healthy 320ms entry produces no suggestion",
        EntryCongestionPolicy.evaluate("Entry|HK1", 320, false, 0, pool, samples) == null);

    // 2. High latency (>=800ms) with >=250ms and <=65% peer suggests fastest healthy peer
    EntryCongestionPolicy.Suggestion highLat = EntryCongestionPolicy.evaluate("Entry|HK1", 1100, false, 0, pool, samples);
    check("1100ms suggests fastest 180ms peer JP1",
        highLat != null && !highLat.currentTimedOut && "Entry|JP1".equals(highLat.targetEntry) && highLat.targetDelayMs == 180);

    // 3. High latency without meaningful improvement (e.g. 900ms vs 700ms) does not nag
    Map<String, int[]> marginal = new HashMap<>();
    marginal.put("Entry|HK1", new int[]{2, 900});
    marginal.put("Entry|JP1", new int[]{2, 700});
    check("marginal improvement (900ms vs 700ms) suppressed",
        EntryCongestionPolicy.evaluate("Entry|HK1", 900, false, 0, Arrays.asList("Entry|HK1", "Entry|JP1"), marginal) == null);

    // 4. Single timeout (<2 consecutive) does not prematurely nag; >=2 consecutive timeouts triggers switch
    check("single timeout does not nag yet",
        EntryCongestionPolicy.evaluate("Entry|HK1", -1, true, 1, pool, samples) == null);
    EntryCongestionPolicy.Suggestion timedOut = EntryCongestionPolicy.evaluate("Entry|HK1", -1, true, 2, pool, samples);
    check("2 consecutive timeouts triggers switch to fastest healthy peer <=600ms",
        timedOut != null && timedOut.currentTimedOut && "Entry|JP1".equals(timedOut.targetEntry) && timedOut.targetDelayMs == 180);

    // 5. Timeout ignores unmeasured / failed / slow (>600ms) peers
    Map<String, int[]> allBad = new HashMap<>();
    allBad.put("Entry|JP1", new int[]{2, 750});
    allBad.put("Entry|SG1", new int[]{1, -1});
    check("timeout with only >600ms or failed peers returns null",
        EntryCongestionPolicy.evaluate("Entry|HK1", -1, true, 3, pool, allBad) == null);

    // 6. Snooze cooldown behavior
    check("snoozed within 180s for same pair",
        EntryCongestionPolicy.isSnoozed(10_000L, 120_000L, "Entry|HK1->Entry|JP1", "Entry|HK1->Entry|JP1"));
    check("snooze expires after 180s",
        !EntryCongestionPolicy.isSnoozed(10_000L, 195_000L, "Entry|HK1->Entry|JP1", "Entry|HK1->Entry|JP1"));
    check("different pair is not snoozed",
        !EntryCongestionPolicy.isSnoozed(10_000L, 20_000L, "Entry|HK1->Entry|JP1", "Entry|HK1->Entry|SG1"));
  }

  private static void testFingerprintLiveReport() {
    // 1. UTC offset formatting
    check("Tokyo -540 -> UTC+9", "UTC+9".equals(FingerprintLiveReport.formatUtcOffset(-540)));
    check("New York +300 -> UTC-5", "UTC-5".equals(FingerprintLiveReport.formatUtcOffset(300)));
    check("India -330 -> UTC+5:30", "UTC+5:30".equals(FingerprintLiveReport.formatUtcOffset(-330)));
    check("unset offset -> empty", "".equals(FingerprintLiveReport.formatUtcOffset(Integer.MIN_VALUE)));

    // 2. Fully aligned desktop JP snapshot -> 11/11 pass, score 100
    FingerprintLiveReport.Snapshot alignedSnap = new FingerprintLiveReport.Snapshot();
    alignedSnap.pageUrl = "https://example.com/";
    alignedSnap.userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.18 Safari/537.36";
    alignedSnap.uaChAvailable = true;
    alignedSnap.uaChPlatform = "Linux";
    alignedSnap.uaChPlatformVersion = "6.6.0";
    alignedSnap.uaChArchitecture = "x86";
    alignedSnap.uaChBitness = "64";
    alignedSnap.uaChMobile = false;
    alignedSnap.uaChBrands = "Chromium 158, Not;A=Brand 24";
    alignedSnap.timezone = "Asia/Tokyo";
    alignedSnap.tzOffsetMinutes = -540;
    alignedSnap.intlLocale = "ja-JP";
    alignedSnap.intlCalendar = "gregory";
    alignedSnap.language = "ja-JP";
    alignedSnap.languages = "ja-JP, ja, en-US";
    alignedSnap.webglContextAvailable = true;
    alignedSnap.webglVendor = "Google Inc. (Intel)";
    alignedSnap.webglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)";
    alignedSnap.hardwareConcurrency = 8;
    alignedSnap.deviceMemory = 8.0;
    alignedSnap.maxTouchPoints = 0;
    alignedSnap.devicePixelRatio = 1.0;
    alignedSnap.webrtcMode = "proxy";
    alignedSnap.toStringStealthOk = true;
    alignedSnap.toStringSample = "function toDataURL() { [native code] }";
    alignedSnap.canvasState = "page-observed";
    alignedSnap.offscreenCanvasState = "page-observed";
    alignedSnap.audioState = "page-observed";
    alignedSnap.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected jpDesk = new FingerprintLiveReport.Expected();
    jpDesk.exitCountryCode = "JP";
    jpDesk.exitGeoTimezone = "Asia/Tokyo";
    jpDesk.desktop = true;
    jpDesk.deviceProfileLabel = "Linux 桌面 · Intel Iris Xe";
    jpDesk.expectedPlatform = "Linux";
    jpDesk.expectedModel = "";
    jpDesk.expectedTimezone = "Asia/Tokyo";
    jpDesk.expectedLocale = "ja-JP";
    jpDesk.expectedCores = 8;
    jpDesk.expectedDeviceMemory = 8;
    jpDesk.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    jpDesk.expectedWebglVendor = "Google Inc. (Intel)";
    jpDesk.expectedWebglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)";
    jpDesk.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;

    FingerprintLiveReport.Report good = FingerprintLiveReport.evaluate(alignedSnap, jpDesk);
    check("aligned JP desktop scores 100 with 11/11 pass",
        good.score == 100 && good.passCount == 11 && good.warnCount == 0 && good.failCount == 0 && !good.exitMismatch);
    check("plain text report preserves version and contains UTC+9",
        good.toPlainText().contains("Asia/Tokyo (UTC+9)") && good.toPlainText().contains("158.0.8127.18"));

    // 3. Mismatched US exit + mobile GPU leak + touch leak + wrapper toString leak + webdriver=true
    FingerprintLiveReport.Snapshot badSnap = new FingerprintLiveReport.Snapshot();
    badSnap.pageUrl = "https://133.157.76.155/check";
    badSnap.userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 Chrome/158.0.8127.18 Mobile Safari/537.36";
    badSnap.uaChAvailable = true;
    badSnap.uaChPlatform = "Android";
    badSnap.uaChMobile = true;
    badSnap.timezone = "Asia/Shanghai";
    badSnap.tzOffsetMinutes = -480;
    badSnap.intlLocale = "zh-CN";
    badSnap.language = "zh-CN";
    badSnap.webglContextAvailable = true;
    badSnap.webglVendor = "Qualcomm";
    badSnap.webglRenderer = "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)";
    badSnap.hardwareConcurrency = 4;
    badSnap.deviceMemory = 4.0;
    badSnap.maxTouchPoints = 5;
    badSnap.devicePixelRatio = 2.75;
    badSnap.webrtcMode = "block";
    badSnap.webrtcBlocked = false;
    badSnap.toStringStealthOk = false;
    badSnap.toStringSample = "function guardedURL() { return apply(...); }";
    badSnap.webdriver = true;
    badSnap.canvasState = "failed";
    badSnap.audioState = "page-observed";
    badSnap.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected usDesk = new FingerprintLiveReport.Expected();
    usDesk.exitCountryCode = "US";
    usDesk.exitGeoTimezone = "America/New_York";
    usDesk.desktop = true;
    usDesk.expectedPlatform = "Linux";
    usDesk.expectedCores = 8;
    usDesk.expectedDeviceMemory = 8;
    usDesk.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    usDesk.expectedWebglVendor = "Google Inc. (Intel)";
    usDesk.expectedWebglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)";
    usDesk.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_BLOCK;

    FingerprintLiveReport.Report bad = FingerprintLiveReport.evaluate(badSnap, usDesk);
    check("mismatched snapshot flags exitMismatch and multiple failures",
        bad.exitMismatch && bad.failCount >= 9 && bad.score <= 15);
    check("plain text report scrubs raw URL/IPv4 via DiagnosticSanitizer",
        !bad.toPlainText().contains("133.157.76.155")
            && bad.toPlainText().contains("[URL已脱敏]"));

    // 4. Mobile Pixel 9 + blocked WebRTC passes cleanly
    FingerprintLiveReport.Snapshot mobSnap = new FingerprintLiveReport.Snapshot();
    mobSnap.userAgent = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 Chrome/158.0.8127.18 Mobile Safari/537.36";
    mobSnap.uaChAvailable = true;
    mobSnap.uaChPlatform = "Android";
    mobSnap.uaChPlatformVersion = "15.0.0";
    mobSnap.uaChModel = "Pixel 9";
    mobSnap.uaChMobile = true;
    mobSnap.timezone = "America/Los_Angeles";
    mobSnap.tzOffsetMinutes = 480;
    mobSnap.intlLocale = "en-US";
    mobSnap.language = "en-US";
    mobSnap.webglContextAvailable = true;
    mobSnap.webglVendor = "Google Inc. (ARM)";
    mobSnap.webglRenderer = "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)";
    mobSnap.hardwareConcurrency = 8;
    mobSnap.deviceMemory = 8;
    mobSnap.maxTouchPoints = 5;
    mobSnap.devicePixelRatio = 2.625;
    mobSnap.webrtcMode = "block";
    mobSnap.webrtcBlocked = true;
    mobSnap.toStringStealthOk = true;
    mobSnap.toStringSample = "function toDataURL() { [native code] }";
    mobSnap.canvasState = "page-observed";
    mobSnap.offscreenCanvasState = "page-observed";
    mobSnap.audioState = "page-observed";
    mobSnap.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected usMob = new FingerprintLiveReport.Expected();
    usMob.exitCountryCode = "US";
    usMob.exitGeoTimezone = "America/Los_Angeles";
    usMob.desktop = false;
    usMob.deviceProfileLabel = "Google Pixel 9 · Android 15";
    usMob.expectedPlatform = "Android";
    usMob.expectedModel = "Pixel 9";
    usMob.expectedCores = 8;
    usMob.expectedDeviceMemory = 8;
    usMob.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    usMob.expectedWebglVendor = "Google Inc. (ARM)";
    usMob.expectedWebglRenderer = "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)";
    usMob.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_BLOCK;

    FingerprintLiveReport.Report mobRep = FingerprintLiveReport.evaluate(mobSnap, usMob);
    check("aligned Pixel 9 mobile with blocked WebRTC passes all 11 items",
        mobRep.score == 100 && mobRep.failCount == 0 && mobRep.warnCount == 0 && !mobRep.exitMismatch);
  }

  private static void testFastOriginCacheAndTabHibernation() {
    // 1. Fast origin cache matches strict BrowserAddressPolicy semantics
    check("fast resource check allows public https and populates cache",
        BrowserAddressPolicy.allowedResourceFast("https://cdn.example.com/assets/app.js?v=1")
            && BrowserAddressPolicy.allowedResourceFast("https://cdn.example.com/assets/style.css?q=100%25"));
    check("fast resource check rejects malformed percent-escape even on cached origin",
        !BrowserAddressPolicy.allowedResourceFast("https://cdn.example.com/bad%ZZpath"));
    check("fast resource check rejects embedded credentials and loopback",
        !BrowserAddressPolicy.allowedResourceFast("https://user:pass@cdn.example.com/a.js")
            && !BrowserAddressPolicy.allowedResourceFast("http://127.0.0.1:8080/api")
            && !BrowserAddressPolicy.allowedResourceFast("https://cdn.example.com/a\\b"));

    // 2. Tab hibernation LRU selection
    List<TabHibernationPolicy.Entry> withinLimit = Arrays.asList(
        new TabHibernationPolicy.Entry(0, true, true, false, 300),
        new TabHibernationPolicy.Entry(1, false, true, false, 200),
        new TabHibernationPolicy.Entry(2, false, true, false, 100));
    check("3 live tabs within hot window -> zero evictions",
        TabHibernationPolicy.selectForHibernation(withinLimit, 3).isEmpty());

    List<TabHibernationPolicy.Entry> fiveTabs = Arrays.asList(
        new TabHibernationPolicy.Entry(0, false, true, false, 100), // oldest -> evict
        new TabHibernationPolicy.Entry(1, false, true, true, 50),   // busy download -> NEVER evict
        new TabHibernationPolicy.Entry(2, false, true, false, 200), // 2nd oldest evictable -> evict
        new TabHibernationPolicy.Entry(3, false, true, false, 400), // warm -> keep
        new TabHibernationPolicy.Entry(4, true, true, false, 500),  // active -> keep
        new TabHibernationPolicy.Entry(5, false, false, false, 10)); // already hibernated -> ignore
    List<Integer> victims = TabHibernationPolicy.selectForHibernation(fiveTabs, 3);
    check("5 live tabs with 1 busy evicts 2 oldest non-busy background tabs [0, 2]",
        Arrays.asList(0, 2).equals(victims));
  }

  private static void testCustomMultiLanguagePolicy() {
    // 1. BCP-47 tag and priority list normalization
    check("normalizes single BCP-47 case and underscore",
        "zh-CN".equals(FingerprintEnvironmentPolicy.normalizeLocaleTag("zh_cn"))
            && "zh-Hans-CN".equals(FingerprintEnvironmentPolicy.normalizeLocaleTag("zh-hans-cn"))
            && "es-ES".equals(FingerprintEnvironmentPolicy.normalizeLocaleTag("ES-es;q=0.8")));
    check("normalizes deduplicated multi-language priority list",
        "zh-CN,en-US,ja-JP".equals(FingerprintEnvironmentPolicy.normalizeLocaleList("zh_cn, en-us，JA-jp, zh-CN")));
    check("rejects malformed language list",
        "".equals(FingerprintEnvironmentPolicy.normalizeLocaleList("zh-CN,not_valid_12345")));
    check("primaryLocale extracts first tag",
        "zh-CN".equals(FingerprintEnvironmentPolicy.primaryLocale("zh-CN,en-US,ja-JP")));

    // 2. Weighted Accept-Language generation for multi-language custom list
    check("multi-language list produces weighted HTTP Accept-Language",
        "zh-CN,en-US;q=0.9,ja-JP;q=0.8".equals(FingerprintEnvironmentPolicy.acceptLanguagesForLocale("zh-CN,en-US,ja-JP")));
    check("isValidLocaleMode accepts auto, system, single, and custom multi-list",
        FingerprintEnvironmentPolicy.isValidLocaleMode("auto")
            && FingerprintEnvironmentPolicy.isValidLocaleMode("system")
            && FingerprintEnvironmentPolicy.isValidLocaleMode("vi-VN")
            && FingerprintEnvironmentPolicy.isValidLocaleMode("zh-CN,en-US,ja-JP")
            && FingerprintEnvironmentPolicy.LANGUAGE_PRESETS.size() >= 25);
    check("formatLocaleModeLabel formats custom list cleanly",
        "自定义 · zh-CN > en-US".equals(FingerprintEnvironmentPolicy.formatLocaleModeLabel("zh-CN,en-US", "JP")));

    // 3. Live report distinguishes deliberate custom locale from accidental exit mismatch
    FingerprintLiveReport.Snapshot customSnap = new FingerprintLiveReport.Snapshot();
    customSnap.userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/158.0.8127.18 Safari/537.36";
    customSnap.uaChAvailable = true;
    customSnap.uaChPlatform = "Linux";
    customSnap.uaChMobile = false;
    customSnap.timezone = "Asia/Tokyo";
    customSnap.tzOffsetMinutes = -540;
    customSnap.intlLocale = "zh-CN";
    customSnap.language = "zh-CN";
    customSnap.languages = "zh-CN, en-US, ja-JP";
    customSnap.webglContextAvailable = true;
    customSnap.webglVendor = "Google Inc. (Intel)";
    customSnap.webglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)";
    customSnap.hardwareConcurrency = 8;
    customSnap.deviceMemory = 8;
    customSnap.maxTouchPoints = 0;
    customSnap.devicePixelRatio = 1.0;
    customSnap.webrtcMode = "proxy";
    customSnap.toStringStealthOk = true;
    customSnap.toStringSample = "function toDataURL() { [native code] }";
    customSnap.canvasState = "page-observed";
    customSnap.offscreenCanvasState = "page-observed";
    customSnap.audioState = "page-observed";
    customSnap.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected customExp = new FingerprintLiveReport.Expected();
    customExp.exitCountryCode = "JP";
    customExp.exitGeoTimezone = "Asia/Tokyo";
    customExp.desktop = true;
    customExp.expectedPlatform = "Linux";
    customExp.expectedLocale = "zh-CN";
    customExp.expectedLocaleList = "zh-CN,en-US,ja-JP";
    customExp.customLocaleOverride = true;
    customExp.expectedCores = 8;
    customExp.expectedDeviceMemory = 8;
    customExp.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    customExp.expectedWebglVendor = "Google Inc. (Intel)";
    customExp.expectedWebglRenderer = "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)";
    customExp.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;

    FingerprintLiveReport.Report customRep = FingerprintLiveReport.evaluate(customSnap, customExp);
    check("deliberate custom zh-CN under JP exit yields WARN (not FAIL) and no exitMismatch",
        customRep.failCount == 0 && customRep.warnCount == 2 && !customRep.exitMismatch && customRep.score == 90);

    // 4. App-language default mode: Chinese app -> Chinese browser, non-Chinese app -> en-US
    check("resolveAppBrowserLocale maps Chinese variants and falls back to en-US for non-Chinese",
        "zh-CN".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("zh-CN"))
            && "zh-CN".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("zh"))
            && "zh-CN".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("zh-Hans-CN"))
            && "zh-TW".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("zh-TW"))
            && "zh-HK".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("zh-HK"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("en-US"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("ja-JP"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("de-DE"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveAppBrowserLocale("")));
    check("MODE_APP is valid and not treated as custom override",
        FingerprintEnvironmentPolicy.isValidLocaleMode(FingerprintEnvironmentPolicy.MODE_APP)
            && !FingerprintEnvironmentPolicy.isCustomLocaleMode(FingerprintEnvironmentPolicy.MODE_APP));
    check("MODE_APP resolves Chinese under JP exit when app is Chinese, and en-US when app is non-Chinese",
        "zh-CN".equals(FingerprintEnvironmentPolicy.resolveEffectiveLocale(FingerprintEnvironmentPolicy.MODE_APP, "JP", "zh-CN"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveEffectiveLocale(FingerprintEnvironmentPolicy.MODE_APP, "JP", "ja-JP"))
            && "en-US".equals(FingerprintEnvironmentPolicy.resolveEffectiveLocale(FingerprintEnvironmentPolicy.MODE_APP, "DE", "en-GB"))
            && "zh-CN".equals(FingerprintEnvironmentPolicy.resolveEffectiveLocale(null, "US", "zh-CN")));
    check("formatLocaleModeLabel describes MODE_APP cleanly for Chinese and English",
        "跟随应用 (简体中文)".equals(FingerprintEnvironmentPolicy.formatLocaleModeLabel(FingerprintEnvironmentPolicy.MODE_APP, "JP", "zh-CN"))
            && "跟随应用 (English)".equals(FingerprintEnvironmentPolicy.formatLocaleModeLabel(FingerprintEnvironmentPolicy.MODE_APP, "JP", "fr-FR")));

    FingerprintEnvironmentPolicy.AuditReport appLocaleAudit = FingerprintEnvironmentPolicy.auditConsistency(
        "JP", "Asia/Tokyo", "Asia/Tokyo", "Asia/Shanghai",
        "zh-CN", "zh-CN", true, true, "realistic", true, "proxy", true, 8, true);
    check("intentional app-locale zh-CN under JP exit does not trigger exit-alignment warning",
        appLocaleAudit.score == 100 && appLocaleAudit.aligned && !appLocaleAudit.needsExitAlignment);

    customExp.appLocaleMode = true;
    customExp.customLocaleOverride = false;
    customExp.expectedLocale = "zh-CN";
    customExp.expectedLocaleList = "zh-CN";
    FingerprintLiveReport.Report appLocaleRep = FingerprintLiveReport.evaluate(customSnap, customExp);
    check("MODE_APP zh-CN under JP exit passes Intl and Language without WARN or FAIL",
        appLocaleRep.failCount == 0 && appLocaleRep.warnCount == 0 && !appLocaleRep.exitMismatch && appLocaleRep.score == 100);

    customSnap.intlLocale = "en-US";
    customSnap.language = "en-US";
    customSnap.languages = "en-US, en";
    customExp.expectedLocale = "en-US";
    customExp.expectedLocaleList = "en-US";
    FingerprintLiveReport.Report appEnRep = FingerprintLiveReport.evaluate(customSnap, customExp);
    check("MODE_APP en-US under JP exit passes when app is non-Chinese",
        appEnRep.failCount == 0 && appEnRep.warnCount == 0 && !appEnRep.exitMismatch && appEnRep.score == 100);
  }

  private static void testTrimMemoryAndDeepFingerprintReport() {
    // 1. Adaptive memory trim budget & thumbnail shedding
    check("moderate trim preserves 3 hot tabs", TabHibernationPolicy.maxHotTabsForTrimLevel(5) == 3);
    check("running-low and ui-hidden trim to 2 hot tabs without dropping thumbnails",
        TabHibernationPolicy.maxHotTabsForTrimLevel(10) == 2
            && TabHibernationPolicy.maxHotTabsForTrimLevel(20) == 2
            && !TabHibernationPolicy.shouldRecycleBackgroundThumbnails(10)
            && !TabHibernationPolicy.shouldRecycleBackgroundThumbnails(20));
    check("running-critical and background trim to 1 active tab and recycle bg thumbnails",
        TabHibernationPolicy.maxHotTabsForTrimLevel(15) == 1
            && TabHibernationPolicy.maxHotTabsForTrimLevel(40) == 1
            && TabHibernationPolicy.shouldRecycleBackgroundThumbnails(15)
            && TabHibernationPolicy.shouldRecycleBackgroundThumbnails(40));

    // 2. DeviceProfileCatalog WebGPU derivation
    DeviceProfileCatalog.Profile rtx = DeviceProfileCatalog.resolve("linux-nvidia-4060", "a".repeat(64), true);
    DeviceProfileCatalog.Profile pix = DeviceProfileCatalog.resolve("pixel-9", "a".repeat(64), false);
    check("desktop RTX profile derives coherent nvidia ada-lovelace WebGPU metadata",
        "nvidia".equals(rtx.webgpuVendor()) && "ada-lovelace".equals(rtx.webgpuArchitecture())
            && rtx.webgpuDescription().contains("RTX 4060"));
    check("mobile Pixel 9 profile derives coherent arm valhall WebGPU metadata",
        "arm".equals(pix.webgpuVendor()) && "valhall".equals(pix.webgpuArchitecture()));

    // 3. Full 14-item live fingerprint report passes 100/100 when aligned
    FingerprintLiveReport.Snapshot full = new FingerprintLiveReport.Snapshot();
    full.pageUrl = "https://www.iana.org/help/example-domains";
    full.userAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.8127.18 Safari/537.36";
    full.uaChAvailable = true;
    full.uaChPlatform = "Linux";
    full.uaChPlatformVersion = "6.8.0";
    full.uaChArchitecture = "x86";
    full.uaChBitness = "64";
    full.uaChMobile = false;
    full.timezone = "Asia/Tokyo";
    full.tzOffsetMinutes = -540;
    full.intlLocale = "ja-JP";
    full.intlCalendar = "gregory";
    full.language = "ja-JP";
    full.languages = "ja-JP, ja, en-US, en";
    full.webglContextAvailable = true;
    full.webglVendor = rtx.webglVendor;
    full.webglRenderer = rtx.webglRenderer;
    full.webglMaxTextureSize = 16384;
    full.hardwareConcurrency = 16;
    full.deviceMemory = 8;
    full.maxTouchPoints = 0;
    full.devicePixelRatio = 1.0;
    full.pointerFine = true;
    full.hoverHover = true;
    full.pointerCoarse = false;
    full.screenWidth = 2560;
    full.screenHeight = 1440;
    full.availHeight = 1400;
    full.colorDepth = 24;
    full.screenOrientation = "landscape-primary";
    full.webgpuChecked = true;
    full.webgpuAvailable = true;
    full.webgpuVendor = "nvidia";
    full.webgpuDescription = rtx.webgpuDescription();
    full.batteryChecked = true;
    full.batteryDesktopClean = true;
    full.rangeClientRectsOk = true;
    full.measureTextOk = true;
    full.webrtcMode = "block";
    full.webrtcBlocked = true;
    full.toStringStealthOk = true;
    full.toStringSample = "function toDataURL() { [native code] }";
    full.canvasState = "page-observed";
    full.offscreenCanvasState = "page-observed";
    full.audioState = "page-observed";
    full.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected fullExp = new FingerprintLiveReport.Expected();
    fullExp.exitCountryCode = "JP";
    fullExp.exitGeoTimezone = "Asia/Tokyo";
    fullExp.desktop = true;
    fullExp.deviceProfileLabel = rtx.label;
    fullExp.expectedPlatform = "Linux";
    fullExp.expectedTimezone = "Asia/Tokyo";
    fullExp.expectedLocale = "ja-JP";
    fullExp.expectedCores = 16;
    fullExp.expectedDeviceMemory = 8;
    fullExp.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    fullExp.expectedWebglVendor = rtx.webglVendor;
    fullExp.expectedWebglRenderer = rtx.webglRenderer;
    fullExp.expectedScreenWidth = 2560;
    fullExp.expectedScreenHeight = 1440;
    fullExp.expectedWebgpuVendor = "nvidia";
    fullExp.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_BLOCK;

    FingerprintLiveReport.Report fullOk = FingerprintLiveReport.evaluate(full, fullExp);
    check("14-item live desktop report scores 100/100 with 14/14 pass",
        fullOk.score == 100 && fullOk.passCount == 14 && fullOk.warnCount == 0 && fullOk.failCount == 0);

    // 4. Screen/pointer leak, WebGPU mobile leak, low WebGL texture cap, and mobile battery leak are all caught
    full.pointerFine = false;
    full.pointerCoarse = true;
    full.screenOrientation = "portrait-primary";
    full.webgpuVendor = "qualcomm";
    full.webgpuDescription = "Adreno 750";
    full.webglMaxTextureSize = 4096;
    full.batteryDesktopClean = false;
    FingerprintLiveReport.Report leaky = FingerprintLiveReport.evaluate(full, fullExp);
    check("leaky screen/pointer and mobile WebGPU trigger FAIL verdicts",
        leaky.failCount == 2 && leaky.warnCount == 2 && leaky.score < 70);
    check("no-WebGPU environment passes with zero-leak verdict",
        fullOk.items.stream().anyMatch(i -> "webgpu".equals(i.id) && FingerprintLiveReport.PASS.equals(i.verdict)));
  }

  private static void testMultiOsDesktopIframeGuardAndTrackerBlocker() {
    // 1. Multi-OS desktop profiles: Windows 11 + macOS + Linux diversity
    DeviceProfileCatalog.Profile win11 = DeviceProfileCatalog.resolve("win11-rtx-4060", "b".repeat(64), true);
    check("Windows 11 RTX 4060 builds Win64 UA, Win32 jsPlatform, Direct3D11, nvidia ada-lovelace",
        "win11-rtx-4060".equals(win11.id)
            && "Windows".equals(win11.platform)
            && "Win32".equals(win11.jsPlatform())
            && win11.buildUserAgent("158.0.8127.18").contains("Windows NT 10.0; Win64; x64")
            && !win11.buildUserAgent("158.0.8127.18").contains("Mobile")
            && win11.webglRenderer.contains("Direct3D11")
            && "nvidia".equals(win11.webgpuVendor())
            && "ada-lovelace".equals(win11.webgpuArchitecture()));

    DeviceProfileCatalog.Profile macM3 = DeviceProfileCatalog.resolve("macos-m3", "c".repeat(64), true);
    check("macOS M3 builds Mac OS X UA, MacIntel jsPlatform, Apple Metal, metal-3 WebGPU",
        "macos-m3".equals(macM3.id)
            && "macOS".equals(macM3.platform)
            && "MacIntel".equals(macM3.jsPlatform())
            && macM3.buildUserAgent("158.0.8127.18").contains("Macintosh; Intel Mac OS X 10_15_7")
            && !macM3.buildUserAgent("158.0.8127.18").contains("Mobile")
            && macM3.webglRenderer.contains("Apple M3")
            && macM3.webglRenderer.contains("Metal")
            && "apple".equals(macM3.webgpuVendor())
            && "metal-3".equals(macM3.webgpuArchitecture()));

    Set<String> autoPlatforms = new HashSet<>();
    for (int i = 0; i < 32; i++) {
      String hex = String.format(Locale.ROOT, "%02x", i * 7);
      autoPlatforms.add(DeviceProfileCatalog.resolve("auto", hex.repeat(32), true).platform);
    }
    check("auto desktop pool spans Windows, macOS, and Linux instead of Linux-only cluster",
        autoPlatforms.contains("Windows") && autoPlatforms.contains("macOS") && autoPlatforms.contains("Linux"));

    // 2. 15-item live report with Windows 11 + macOS + blank iframe guard pass & escape detection
    FingerprintLiveReport.Snapshot winSnap = new FingerprintLiveReport.Snapshot();
    winSnap.pageUrl = "https://www.iana.org/help/example-domains";
    winSnap.userAgent = win11.buildUserAgent("158.0.8127.18");
    winSnap.uaChAvailable = true;
    winSnap.uaChPlatform = "Windows";
    winSnap.uaChPlatformVersion = win11.platformVersion;
    winSnap.uaChArchitecture = "x86";
    winSnap.uaChBitness = "64";
    winSnap.uaChMobile = false;
    winSnap.timezone = "America/New_York";
    winSnap.tzOffsetMinutes = 300;
    winSnap.intlLocale = "en-US";
    winSnap.intlCalendar = "gregory";
    winSnap.language = "en-US";
    winSnap.languages = "en-US, en";
    winSnap.webglContextAvailable = true;
    winSnap.webglVendor = win11.webglVendor;
    winSnap.webglRenderer = win11.webglRenderer;
    winSnap.webglMaxTextureSize = 16384;
    winSnap.hardwareConcurrency = win11.hardwareConcurrency;
    winSnap.deviceMemory = win11.deviceMemory;
    winSnap.maxTouchPoints = 0;
    winSnap.devicePixelRatio = 1.0;
    winSnap.pointerFine = true;
    winSnap.hoverHover = true;
    winSnap.pointerCoarse = false;
    winSnap.screenWidth = win11.screenWidth;
    winSnap.screenHeight = win11.screenHeight;
    winSnap.availHeight = win11.screenHeight - 40;
    winSnap.colorDepth = 24;
    winSnap.screenOrientation = "landscape-primary";
    winSnap.webgpuChecked = true;
    winSnap.webgpuAvailable = true;
    winSnap.webgpuVendor = "nvidia";
    winSnap.webgpuDescription = win11.webgpuDescription();
    winSnap.batteryChecked = true;
    winSnap.batteryDesktopClean = true;
    winSnap.rangeClientRectsOk = true;
    winSnap.measureTextOk = true;
    winSnap.webrtcMode = "proxy";
    winSnap.toStringStealthOk = true;
    winSnap.toStringSample = "function toDataURL() { [native code] }";
    winSnap.canvasState = "page-observed";
    winSnap.offscreenCanvasState = "page-observed";
    winSnap.audioState = "page-observed";
    winSnap.clientRectsState = "page-observed";
    winSnap.iframeGuardChecked = true;
    winSnap.iframeGuardOk = true;
    winSnap.iframeSample = "touch=0 · 2560×1440 · fine · WebGL ✓";

    FingerprintLiveReport.Expected winExp = new FingerprintLiveReport.Expected();
    winExp.exitCountryCode = "US";
    winExp.exitGeoTimezone = "America/New_York";
    winExp.desktop = true;
    winExp.deviceProfileLabel = win11.label;
    winExp.expectedPlatform = "Windows";
    winExp.expectedTimezone = "America/New_York";
    winExp.expectedLocale = "en-US";
    winExp.expectedCores = win11.hardwareConcurrency;
    winExp.expectedDeviceMemory = win11.deviceMemory;
    winExp.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    winExp.expectedWebglVendor = win11.webglVendor;
    winExp.expectedWebglRenderer = win11.webglRenderer;
    winExp.expectedScreenWidth = win11.screenWidth;
    winExp.expectedScreenHeight = win11.screenHeight;
    winExp.expectedWebgpuVendor = "nvidia";
    winExp.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;

    FingerprintLiveReport.Report winRep = FingerprintLiveReport.evaluate(winSnap, winExp);
    check("Windows 11 15-item live report passes 15/15 with score 100",
        winRep.score == 100 && winRep.passCount == 15 && winRep.warnCount == 0 && winRep.failCount == 0);

    winSnap.userAgent = macM3.buildUserAgent("158.0.8127.18");
    winSnap.uaChPlatform = "macOS";
    winSnap.uaChArchitecture = "arm";
    winSnap.webglVendor = macM3.webglVendor;
    winSnap.webglRenderer = macM3.webglRenderer;
    winSnap.hardwareConcurrency = macM3.hardwareConcurrency;
    winSnap.deviceMemory = macM3.deviceMemory;
    winSnap.screenWidth = macM3.screenWidth;
    winSnap.screenHeight = macM3.screenHeight;
    winSnap.availHeight = macM3.screenHeight - 40;
    winSnap.webgpuVendor = "apple";
    winSnap.webgpuDescription = macM3.webgpuDescription();
    winExp.expectedPlatform = "macOS";
    winExp.expectedCores = macM3.hardwareConcurrency;
    winExp.expectedDeviceMemory = macM3.deviceMemory;
    winExp.expectedWebglVendor = macM3.webglVendor;
    winExp.expectedWebglRenderer = macM3.webglRenderer;
    winExp.expectedScreenWidth = macM3.screenWidth;
    winExp.expectedScreenHeight = macM3.screenHeight;
    winExp.expectedWebgpuVendor = "apple";
    FingerprintLiveReport.Report macRep = FingerprintLiveReport.evaluate(winSnap, winExp);
    check("macOS M3 15-item live report passes 15/15 with score 100",
        macRep.score == 100 && macRep.passCount == 15 && macRep.warnCount == 0 && macRep.failCount == 0);

    winSnap.iframeGuardOk = false;
    winSnap.iframeSample = "touch=5 · 412×915 · coarse · WebGL ✗";
    FingerprintLiveReport.Report escapedRep = FingerprintLiveReport.evaluate(winSnap, winExp);
    check("blank iframe escape flags iframe item as FAIL",
        escapedRep.failCount == 1
            && escapedRep.items.stream().anyMatch(i -> "iframe".equals(i.id) && FingerprintLiveReport.FAIL.equals(i.verdict)));

    // 3. Lightweight per-environment ad & tracker blocker (BrowserTrackerBlocker)
    check("curated tracker rule list has >= 90 domains", BrowserTrackerBlocker.ruleCount() >= 90);
    check("disabled blocker never blocks third-party ads",
        !BrowserTrackerBlocker.shouldBlock(false, "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://news.example.com/article", false, Collections.emptySet()));
    check("enabled blocker blocks third-party ad and analytics subdomains",
        BrowserTrackerBlocker.shouldBlock(true, "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
            "https://news.example.com/article", false, Collections.emptySet())
            && BrowserTrackerBlocker.shouldBlock(true, "https://www.google-analytics.com/g/collect",
                "https://news.example.com/article", false, Collections.emptySet())
            && BrowserTrackerBlocker.shouldBlock(true, "https://cdn.taboola.com/libtrc/loader.js",
                "https://news.example.com/article", false, Collections.emptySet())
            && BrowserTrackerBlocker.shouldBlock(true, "https://static.hotjar.com/c/hotjar.js",
                "https://news.example.com/article", false, Collections.emptySet()));
    check("blocker never blocks main-frame navigations",
        !BrowserTrackerBlocker.shouldBlock(true, "https://doubleclick.net/",
            "https://doubleclick.net/", true, Collections.emptySet()));
    check("blocker never blocks first-party requests including .co.uk multi-label suffix",
        BrowserTrackerBlocker.sameSite("ads.bbc.co.uk", "www.bbc.co.uk")
            && !BrowserTrackerBlocker.sameSite("ads.other.co.uk", "www.bbc.co.uk")
            && !BrowserTrackerBlocker.shouldBlock(true, "https://cdn.taboola.com/app.js",
                "https://www.taboola.com/dashboard", false, Collections.emptySet()));
    check("blocker allows normal CDNs, auth, captcha, and payment scripts",
        !BrowserTrackerBlocker.shouldBlock(true, "https://cdn.jsdelivr.net/npm/vue.js",
            "https://app.example.com/", false, Collections.emptySet())
            && !BrowserTrackerBlocker.shouldBlock(true, "https://challenges.cloudflare.com/turnstile/v0/api.js",
                "https://app.example.com/", false, Collections.emptySet())
            && !BrowserTrackerBlocker.shouldBlock(true, "https://accounts.google.com/gsi/client",
                "https://app.example.com/", false, Collections.emptySet())
            && !BrowserTrackerBlocker.shouldBlock(true, "https://js.stripe.com/v3/",
                "https://app.example.com/", false, Collections.emptySet()));

    Set<String> wl = BrowserTrackerBlocker.parseWhitelist("https://www.Example.com/login\nshop.demo.org\nEXAMPLE.com");
    check("whitelist normalizes www/scheme/case and deduplicates cleanly",
        wl.size() == 2 && wl.contains("example.com") && wl.contains("shop.demo.org"));
    check("whitelisted site and its subdomains bypass blocking while non-whitelisted sites remain blocked",
        !BrowserTrackerBlocker.shouldBlock(true, "https://pagead2.googlesyndication.com/ad.js",
            "https://news.example.com/post", false, wl)
            && !BrowserTrackerBlocker.shouldBlock(true, "https://www.google-analytics.com/analytics.js",
                "https://www.example.com/", false, wl)
            && BrowserTrackerBlocker.shouldBlock(true, "https://pagead2.googlesyndication.com/ad.js",
                "https://other.org/post", false, wl));
    check("whitelist serialize and re-parse round-trips stably",
        wl.equals(BrowserTrackerBlocker.parseWhitelist(BrowserTrackerBlocker.serializeWhitelist(wl))));
    check("extractHost and normalizeSiteHost safely reject IPv6 and malformed hosts",
        "".equals(BrowserTrackerBlocker.extractHost("https://[2001:db8::1]/a"))
            && "".equals(BrowserTrackerBlocker.normalizeSiteHost("not a host"))
            && "example.com".equals(BrowserTrackerBlocker.normalizeSiteHost("https://WWW.Example.com:8443/path?x=1")));
  }

  private static void testWorkerConsistencyAndOrientationPolicy() {
    // 1. 16-item live report with DedicatedWorker consistency (aligned, restricted, csp-blocked, mismatch)
    DeviceProfileCatalog.Profile win11 = DeviceProfileCatalog.resolve("win11-rtx-4060", "d".repeat(64), true);
    FingerprintLiveReport.Snapshot snap = new FingerprintLiveReport.Snapshot();
    snap.pageUrl = "https://www.iana.org/help/example-domains";
    snap.userAgent = win11.buildUserAgent("158.0.8127.18");
    snap.uaChAvailable = true;
    snap.uaChPlatform = "Windows";
    snap.uaChPlatformVersion = win11.platformVersion;
    snap.uaChArchitecture = "x86";
    snap.uaChBitness = "64";
    snap.uaChMobile = false;
    snap.timezone = "Asia/Tokyo";
    snap.tzOffsetMinutes = -540;
    snap.intlLocale = "ja-JP";
    snap.intlCalendar = "gregory";
    snap.language = "ja-JP";
    snap.languages = "ja-JP, ja, en-US";
    snap.webglContextAvailable = true;
    snap.webglVendor = win11.webglVendor;
    snap.webglRenderer = win11.webglRenderer;
    snap.webglMaxTextureSize = 16384;
    snap.hardwareConcurrency = win11.hardwareConcurrency;
    snap.deviceMemory = win11.deviceMemory;
    snap.maxTouchPoints = 0;
    snap.devicePixelRatio = 1.0;
    snap.pointerFine = true;
    snap.hoverHover = true;
    snap.pointerCoarse = false;
    snap.screenWidth = win11.screenWidth;
    snap.screenHeight = win11.screenHeight;
    snap.availHeight = win11.screenHeight - 40;
    snap.colorDepth = 24;
    snap.screenOrientation = "landscape-primary";
    snap.webgpuChecked = true;
    snap.webgpuAvailable = true;
    snap.webgpuVendor = "nvidia";
    snap.webgpuDescription = win11.webgpuDescription();
    snap.batteryChecked = true;
    snap.batteryDesktopClean = true;
    snap.rangeClientRectsOk = true;
    snap.measureTextOk = true;
    snap.iframeGuardChecked = true;
    snap.iframeGuardOk = true;
    snap.iframeSample = "Win32 · touch=0 · 2560×1440 · fine · WebGL ✓";
    snap.workerGuardChecked = true;
    snap.workerGuardOk = true;
    snap.workerGuardStatus = "aligned";
    snap.workerSample = "Win32 · 16核 · ja-JP · WebGL ✓ · native ✓";
    snap.webrtcMode = "proxy";
    snap.toStringStealthOk = true;
    snap.toStringSample = "function toDataURL() { [native code] }";
    snap.canvasState = "page-observed";
    snap.offscreenCanvasState = "page-observed";
    snap.audioState = "page-observed";
    snap.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected exp = new FingerprintLiveReport.Expected();
    exp.exitCountryCode = "JP";
    exp.exitGeoTimezone = "Asia/Tokyo";
    exp.desktop = true;
    exp.deviceProfileLabel = win11.label;
    exp.expectedPlatform = "Windows";
    exp.expectedTimezone = "Asia/Tokyo";
    exp.expectedLocale = "ja-JP";
    exp.expectedCores = win11.hardwareConcurrency;
    exp.expectedDeviceMemory = win11.deviceMemory;
    exp.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    exp.expectedWebglVendor = win11.webglVendor;
    exp.expectedWebglRenderer = win11.webglRenderer;
    exp.expectedScreenWidth = win11.screenWidth;
    exp.expectedScreenHeight = win11.screenHeight;
    exp.expectedWebgpuVendor = "nvidia";
    exp.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;

    FingerprintLiveReport.Report ok16 = FingerprintLiveReport.evaluate(snap, exp);
    check("16-item live report passes 16/16 with score 100 when Worker is aligned",
        ok16.score == 100 && ok16.passCount == 16 && ok16.warnCount == 0 && ok16.failCount == 0
            && ok16.items.stream().anyMatch(i -> "worker".equals(i.id) && FingerprintLiveReport.PASS.equals(i.verdict)));

    snap.workerGuardStatus = "restricted";
    snap.workerGuardOk = true;
    FingerprintLiveReport.Report restrictedRep = FingerprintLiveReport.evaluate(snap, exp);
    check("restricted Worker policy passes 16th check with zero-leak verdict",
        restrictedRep.score == 100 && restrictedRep.passCount == 16
            && restrictedRep.items.stream().anyMatch(i -> "worker".equals(i.id) && "已禁用新建".equals(i.badgeText)));

    snap.workerGuardStatus = "csp-blocked";
    snap.workerGuardOk = false;
    FingerprintLiveReport.Report cspRep = FingerprintLiveReport.evaluate(snap, exp);
    check("CSP-blocked Blob Worker reports honest WARN (unverified) instead of false 100/100 PASS",
        cspRep.score < 100 && cspRep.warnCount == 1 && cspRep.failCount == 0
            && cspRep.items.stream().anyMatch(i -> "worker".equals(i.id)
                && FingerprintLiveReport.WARN.equals(i.verdict) && "受 CSP 限制".equals(i.badgeText)));

    snap.workerGuardStatus = "mismatch";
    snap.workerGuardOk = false;
    snap.workerSample = "Linux armv8l · 4核 · en-US · WebGL(!)";
    FingerprintLiveReport.Report badWorker = FingerprintLiveReport.evaluate(snap, exp);
    check("mismatched Worker thread triggers FAIL verdict on worker item",
        badWorker.failCount == 1
            && badWorker.items.stream().anyMatch(i -> "worker".equals(i.id) && FingerprintLiveReport.FAIL.equals(i.verdict)));

    // 2. Adaptive orientation & responsive wide-screen layout policy
    check("orientation normalize handles unknown, null, and case-insensitive values",
        BrowserOrientationPolicy.MODE_AUTO.equals(BrowserOrientationPolicy.normalize(null))
            && BrowserOrientationPolicy.MODE_AUTO.equals(BrowserOrientationPolicy.normalize("bogus"))
            && BrowserOrientationPolicy.MODE_PORTRAIT.equals(BrowserOrientationPolicy.normalize("PORTRAIT"))
            && BrowserOrientationPolicy.MODE_LANDSCAPE.equals(BrowserOrientationPolicy.normalize("Landscape")));
    check("orientation cycle and labels remain coherent",
        BrowserOrientationPolicy.MODE_LANDSCAPE.equals(BrowserOrientationPolicy.nextMode(BrowserOrientationPolicy.MODE_AUTO))
            && BrowserOrientationPolicy.MODE_PORTRAIT.equals(BrowserOrientationPolicy.nextMode(BrowserOrientationPolicy.MODE_LANDSCAPE))
            && BrowserOrientationPolicy.MODE_AUTO.equals(BrowserOrientationPolicy.nextMode(BrowserOrientationPolicy.MODE_PORTRAIT))
            && "自动旋转".equals(BrowserOrientationPolicy.label(BrowserOrientationPolicy.MODE_AUTO))
            && "锁定横屏".equals(BrowserOrientationPolicy.label(BrowserOrientationPolicy.MODE_LANDSCAPE))
            && "锁定竖屏".equals(BrowserOrientationPolicy.label(BrowserOrientationPolicy.MODE_PORTRAIT)));
    check("android orientation constants map user/portrait/landscape and force landscape in fullscreen video",
        BrowserOrientationPolicy.androidOrientationValue(BrowserOrientationPolicy.MODE_AUTO, false) == BrowserOrientationPolicy.ANDROID_USER
            && BrowserOrientationPolicy.androidOrientationValue(BrowserOrientationPolicy.MODE_PORTRAIT, false) == BrowserOrientationPolicy.ANDROID_PORTRAIT
            && BrowserOrientationPolicy.androidOrientationValue(BrowserOrientationPolicy.MODE_LANDSCAPE, false) == BrowserOrientationPolicy.ANDROID_SENSOR_LANDSCAPE
            && BrowserOrientationPolicy.androidOrientationValue(BrowserOrientationPolicy.MODE_PORTRAIT, true) == BrowserOrientationPolicy.ANDROID_SENSOR_LANDSCAPE);
    check("responsive layout compacts phone landscape top bar and widens tablet/foldable environment pill",
        !BrowserOrientationPolicy.isCompactLandscape(412, 915)
            && BrowserOrientationPolicy.topBarHeightDp(412, 915) == 46
            && BrowserOrientationPolicy.envPillMaxWidthDp(412) == 164
            && BrowserOrientationPolicy.isCompactLandscape(915, 412)
            && BrowserOrientationPolicy.topBarHeightDp(915, 412) == 38
            && BrowserOrientationPolicy.envPillMaxWidthDp(915) == 240
            && !BrowserOrientationPolicy.isCompactLandscape(840, 680)
            && BrowserOrientationPolicy.isWideScreen(840)
            && BrowserOrientationPolicy.topBarHeightDp(840, 680) == 46
            && BrowserOrientationPolicy.envPillMaxWidthDp(840) == 240);
  }

  private static void testCookieCodecAndAppLockPolicy() {
    // 1. BrowserCookieCodec JSON array (Chrome Cookie-Editor / AdsPower format)
    String editorJson = "[\n"
        + "  {\"name\":\"session_id\",\"value\":\"abc=123;xyz\",\"domain\":\".example.com\",\"path\":\"/app\","
        + "\"secure\":false,\"httpOnly\":true,\"sameSite\":\"no_restriction\",\"expirationDate\":1893456000000},\n"
        + "  {\"name\":\"theme\",\"value\":\"dark\",\"domain\":\"sub.example.com\",\"path\":\"/\","
        + "\"secure\":true,\"httpOnly\":false,\"hostOnly\":true,\"session\":true,\"sameSite\":\"lax\"},\n"
        + "  {\"name\":\"partition\",\"value\":\"x\",\"domain\":\"example.com\",\"partitionKey\":{\"topLevelSite\":\"https://example.org\"}},\n"
        + "  {\"name\":\"bad;name\",\"value\":\"x\",\"domain\":\"example.com\"},\n"
        + "  {\"name\":\"ok\",\"value\":\"line\\nbreak\",\"domain\":\"example.com\"},\n"
        + "  {\"name\":\"nodot\",\"value\":\"1\",\"domain\":\"localhost\"}\n"
        + "]";
    List<BrowserCookieCodec.Entry> parsed = BrowserCookieCodec.parseImport(editorJson);
    check("JSON import keeps 2 valid cookies and rejects partitioned or malformed cookies", parsed.size() == 2);
    BrowserCookieCodec.Entry c0 = parsed.get(0);
    BrowserCookieCodec.Entry c1 = parsed.get(1);
    check("SameSite=no_restriction normalizes to None and forces secure=true; ms expiry converts to seconds",
        "session_id".equals(c0.name) && "abc=123;xyz".equals(c0.value) && ".example.com".equals(c0.domain)
            && "/app".equals(c0.path) && "None".equals(c0.sameSite) && c0.secure && c0.httpOnly && !c0.hostOnly
            && !c0.isSession() && Math.round(c0.expiresSec) == 1893456000L);
    check("session hostOnly cookie preserves hostOnly, Lax, and session flag",
        "theme".equals(c1.name) && c1.hostOnly && c1.isSession() && "Lax".equals(c1.sameSite) && c1.secure && !c1.httpOnly);

    // 2. CDP wrapper {"result":{"cookies":[...]}} & {"cookies":[...]} parsing
    String cdpWrapped = "{\"result\":{\"cookies\":[{\"name\":\"cf_clearance\",\"value\":\"tok_99\","
        + "\"domain\":\".chatgpt.com\",\"path\":\"/\",\"secure\":true,\"httpOnly\":true,\"sameSite\":\"None\",\"expires\":1900000000}]}}";
    List<BrowserCookieCodec.Entry> fromCdp = BrowserCookieCodec.parseCdpCookies(cdpWrapped);
    check("CDP wrapped response parses cf_clearance cleanly",
        fromCdp.size() == 1 && "cf_clearance".equals(fromCdp.get(0).name) && "chatgpt.com".equals(fromCdp.get(0).cleanDomain()));

    // 3. Netscape .txt import (including comments, #HttpOnly_ prefix, hostOnly & subdomain)
    String netscape = "# Netscape HTTP Cookie File\n"
        + "# comment line\n\n"
        + "#HttpOnly_.example.com\tTRUE\t/\tTRUE\t1893456000\tauth_tok\tval_secret\n"
        + "api.example.com\tFALSE\t/v1\tFALSE\t0\tprefs\tcompact\n"
        + "invalid_line_without_tabs\n";
    List<BrowserCookieCodec.Entry> nsParsed = BrowserCookieCodec.parseImport(netscape);
    check("Netscape parser handles #HttpOnly_, hostOnly, session=0, and skips comments/malformed lines",
        nsParsed.size() == 2
            && nsParsed.get(0).httpOnly && !nsParsed.get(0).hostOnly && "auth_tok".equals(nsParsed.get(0).name)
            && Math.round(nsParsed.get(0).expiresSec) == 1893456000L
            && !nsParsed.get(1).httpOnly && nsParsed.get(1).hostOnly && nsParsed.get(1).isSession()
            && "/v1".equals(nsParsed.get(1).path));

    // 4. Site filtering, distinctDomains, JSON/Netscape round-trip, and CDP setCookies payload
    List<BrowserCookieCodec.Entry> combined = new ArrayList<>();
    combined.addAll(parsed);
    combined.addAll(fromCdp);
    List<BrowserCookieCodec.Entry> exOnly = BrowserCookieCodec.filterBySite(combined, "https://sub.example.com/app/page");
    check("filterBySite matches parent .example.com and exact sub.example.com, excluding chatgpt.com",
        exOnly.size() == 2 && exOnly.get(0) == c0 && BrowserCookieCodec.distinctDomains(combined).size() == 3);
    check("site export respects Secure, hostOnly, label and path segment boundaries",
        BrowserCookieCodec.filterBySite(combined, "https://sub.example.com/application").equals(Collections.singletonList(c1))
            && BrowserCookieCodec.filterBySite(combined, "https://deep.sub.example.com/app").equals(Collections.singletonList(c0))
            && BrowserCookieCodec.filterBySite(combined, "https://example.com/").isEmpty()
            && BrowserCookieCodec.filterBySite(combined, "https://badexample.com/app").isEmpty()
            && BrowserCookieCodec.filterBySite(combined, "http://sub.example.com/app").isEmpty());
    BrowserCookieCodec.Entry replacement = new BrowserCookieCodec.Entry("theme", "light", "sub.example.com", "/",
        true, false, true, "Lax", -1);
    BrowserCookieCodec.Entry expired = new BrowserCookieCodec.Entry("theme", "gone", "sub.example.com", "/",
        true, false, true, "Lax", 1);
    check("batch merge replaces duplicates and removes expired replacements without replaying invalid headers",
        BrowserCookieCodec.mergeImport(Arrays.asList(c0, c1, replacement)).equals(Collections.singletonList(replacement))
            && BrowserCookieCodec.mergeImport(Arrays.asList(c1, expired)).isEmpty());

    String exportedJson = BrowserCookieCodec.toJson(combined);
    List<BrowserCookieCodec.Entry> roundTripJson = BrowserCookieCodec.parseImport(exportedJson);
    check("JSON export -> import round-trips count, values, sameSite, and expiry",
        roundTripJson.size() == 3
            && "abc=123;xyz".equals(roundTripJson.get(0).value)
            && "None".equals(roundTripJson.get(0).sameSite)
            && roundTripJson.get(1).isSession()
            && "cf_clearance".equals(roundTripJson.get(2).name));

    String exportedNs = BrowserCookieCodec.toNetscape(combined);
    List<BrowserCookieCodec.Entry> roundTripNs = BrowserCookieCodec.parseNetscape(exportedNs);
    check("Netscape export -> import round-trips count, #HttpOnly_, and domain/path",
        roundTripNs.size() == 3 && roundTripNs.get(0).httpOnly && roundTripNs.get(2).httpOnly);

    String cdpParams = BrowserCookieCodec.toCdpSetCookiesParams(combined);
    List<BrowserCookieCodec.Entry> cdpCheck = BrowserCookieCodec.parseImport(cdpParams);
    check("toCdpSetCookiesParams emits valid JSON with https URL and omits domain on hostOnly cookie",
        cdpParams.contains("\"url\":\"https://sub.example.com/\"")
            && cdpCheck.size() == 3
            && cdpParams.contains("\"sameSite\":\"None\""));

    String setHdr = BrowserCookieCodec.toSetCookieHeader(c0);
    String setHdrHostOnly = BrowserCookieCodec.toSetCookieHeader(c1);
    check("toSetCookieHeader formats RFC-1123 Expires, Domain, Path, Secure, HttpOnly, SameSite for CefriumCookieManager",
        "https://example.com/app".equals(BrowserCookieCodec.targetUrl(c0))
            && setHdr.startsWith("session_id=abc=123;xyz")
            && setHdr.contains("Domain=.example.com")
            && setHdr.contains("Secure")
            && setHdr.contains("HttpOnly")
            && setHdr.contains("SameSite=None")
            && setHdr.contains("Expires=")
            && !setHdrHostOnly.contains("Domain=")
            && !setHdrHostOnly.contains("Expires="));

    // 5. AppLockPolicy timeout normalization, lock decisions, clock jump safety, and summary labels
    check("AppLockPolicy normalizes timeout buckets to 0 / 30 / 300s",
        AppLockPolicy.normalizeTimeoutSec(-10) == 0
            && AppLockPolicy.normalizeTimeoutSec(0) == 0
            && AppLockPolicy.normalizeTimeoutSec(15) == 30
            && AppLockPolicy.normalizeTimeoutSec(30) == 30
            && AppLockPolicy.normalizeTimeoutSec(180) == 300
            && AppLockPolicy.normalizeTimeoutSec(999) == 300);

    check("AppLockPolicy disabled never locks; cold launch always locks when enabled",
        !AppLockPolicy.shouldLock(false, false, 0L, 100_000L, 0)
            && AppLockPolicy.shouldLock(true, false, 0L, 100_000L, 300));

    check("AppLockPolicy in-app activity transition (bg=0) does not re-lock once unlocked",
        !AppLockPolicy.shouldLock(true, true, 0L, 100_000L, 0));

    check("AppLockPolicy immediate locks on any background return; 30s grace allows 29s and locks at 30s",
        AppLockPolicy.shouldLock(true, true, 100_000L, 100_001L, 0)
            && !AppLockPolicy.shouldLock(true, true, 100_000L, 129_999L, 30)
            && AppLockPolicy.shouldLock(true, true, 100_000L, 130_000L, 30));

    check("AppLockPolicy fails closed on backward clock jump",
        AppLockPolicy.shouldLock(true, true, 200_000L, 150_000L, 300));

    check("AppLockPolicy settingsSummary formats all four states cleanly",
        AppLockPolicy.settingsSummary(false, 30, false).contains("未开启")
            && AppLockPolicy.settingsSummary(false, 30, true).contains("防截屏")
            && AppLockPolicy.settingsSummary(true, 300, false).contains("5 分钟")
            && AppLockPolicy.settingsSummary(true, 0, true).contains("立即")
            && AppLockPolicy.settingsSummary(true, 0, true).contains("防截屏已开"));
  }

  private static void testDnsProtectionAndLeakVerdict() {
    // 1. Mode normalization and strict DoH URL validation (SSRF / plaintext / credential guards)
    check("DNS mode normalization handles presets and defaults unknown to auto",
        DnsProtectionPolicy.MODE_AUTO.equals(DnsProtectionPolicy.normalizeMode(null))
            && DnsProtectionPolicy.MODE_AUTO.equals(DnsProtectionPolicy.normalizeMode("bogus"))
            && DnsProtectionPolicy.MODE_CLOUDFLARE.equals(DnsProtectionPolicy.normalizeMode("CloudFlare"))
            && DnsProtectionPolicy.MODE_QUAD9.equals(DnsProtectionPolicy.normalizeMode("QUAD9"))
            && DnsProtectionPolicy.MODE_CUSTOM.equals(DnsProtectionPolicy.normalizeMode("custom")));

    check("sanitizeDohUrl accepts public HTTPS DoH and auto-appends /dns-query when path is empty",
        "https://dns.quad9.net/dns-query".equals(DnsProtectionPolicy.sanitizeDohUrl("https://dns.quad9.net"))
            && "https://dns.nextdns.io/abc123".equals(DnsProtectionPolicy.sanitizeDohUrl("https://dns.nextdns.io/abc123")));

    check("sanitizeDohUrl rejects plaintext HTTP, credentials, loopback, private IPv4, and fragments",
        !DnsProtectionPolicy.isValidCustomDohUrl("http://cloudflare-dns.com/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://user:pass@dns.example.com/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://127.0.0.1/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://10.0.0.1/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://192.168.1.1/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://172.16.0.5/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://localhost/dns-query")
            && !DnsProtectionPolicy.isValidCustomDohUrl("https://dns.example.com/dns-query#FixedExit"));

    // 2. Mihomo nameserver resolution with forceRemote (#FixedExit) vs non-forced
    List<String> forcedQuad9 = DnsProtectionPolicy.resolveMihomoNameservers(
        DnsProtectionPolicy.MODE_QUAD9, "", true, DnsProtectionPolicy.DOH_CLOUDFLARE, DnsProtectionPolicy.DOH_GOOGLE);
    check("forced Quad9 attaches #FixedExit to primary and Cloudflare backup",
        forcedQuad9.size() == 2
            && "https://dns.quad9.net/dns-query#FixedExit".equals(forcedQuad9.get(0))
            && "https://cloudflare-dns.com/dns-query#FixedExit".equals(forcedQuad9.get(1)));

    List<String> customUnforced = DnsProtectionPolicy.resolveMihomoNameservers(
        DnsProtectionPolicy.MODE_CUSTOM, "https://dns.adguard-dns.com/dns-query", false, "", "");
    check("custom DoH without forceRemote omits #FixedExit and preserves custom URL",
        customUnforced.size() == 2
            && "https://dns.adguard-dns.com/dns-query".equals(customUnforced.get(0))
            && !customUnforced.get(0).contains("#FixedExit"));

    // 3. Live bash.ws & edns.ip-api.com JSON parsing
    String bashSample = "["
        + "{\"ip\":\"203.0.113.9\",\"country_code\":\"JP\",\"country_name\":\"Japan\",\"asn\":\"Example Exit\",\"type\":\"ip\"},"
        + "{\"ip\":\"172.68.10.2\",\"country_code\":\"JP\",\"country_name\":\"Japan\",\"asn\":\"Cloudflare, Inc.\",\"type\":\"dns\"},"
        + "{\"ip\":\"172.68.10.2\",\"country_code\":\"JP\",\"country_name\":\"Japan\",\"asn\":\"Cloudflare, Inc.\",\"type\":\"dns\"},"
        + "{\"ip\":\"172.253.6.157\",\"country_code\":\"US\",\"country_name\":\"United States\",\"asn\":\"Google LLC\",\"type\":\"dns\"},"
        + "{\"ip\":\"DNS may be leaking\",\"type\":\"conclusion\"}"
        + "]";
    List<DnsProtectionPolicy.Resolver> bashResolvers = DnsProtectionPolicy.parseBashWsJson(bashSample);
    check("parseBashWsJson extracts 2 deduplicated DNS resolvers and ignores ip/conclusion rows",
        bashResolvers.size() == 2
            && "172.68.10.2".equals(bashResolvers.get(0).ip)
            && "JP".equals(bashResolvers.get(0).countryCode)
            && "Google LLC".equals(bashResolvers.get(1).asn));

    List<DnsProtectionPolicy.Resolver> ednsResolvers = DnsProtectionPolicy.parseEdnsIpApiJson(
        "{\"dns\":{\"ip\":\"172.253.8.4\",\"geo\":\"Japan - Google LLC\"}}");
    check("parseEdnsIpApiJson parses IP, country JP, and Google LLC ASN",
        ednsResolvers.size() == 1
            && "172.253.8.4".equals(ednsResolvers.get(0).ip)
            && "JP".equals(ednsResolvers.get(0).countryCode)
            && "Google LLC".equals(ednsResolvers.get(0).asn));

    // 4. Leak verdict engine & sanitized diagnostic text
    DnsProtectionPolicy.LeakReport safeRep = DnsProtectionPolicy.evaluateLeak(
        bashResolvers, "203.0.113.9", "JP", 42, DnsProtectionPolicy.DOH_CLOUDFLARE, true, true, true);
    check("JP exit with JP Cloudflare + global Google Anycast scores VERDICT_SAFE",
        DnsProtectionPolicy.VERDICT_SAFE.equals(safeRep.verdict) && safeRep.headline.contains("未检测到 DNS 泄露"));

    List<DnsProtectionPolicy.Resolver> leaked = Arrays.asList(
        new DnsProtectionPolicy.Resolver("223.5.5.5", "CN", "China", "Alibaba (US) Technology Co., Ltd."),
        new DnsProtectionPolicy.Resolver("172.68.10.2", "JP", "Japan", "Cloudflare, Inc."));
    DnsProtectionPolicy.LeakReport leakRep = DnsProtectionPolicy.evaluateLeak(
        leaked, "203.0.113.9", "JP", 55, DnsProtectionPolicy.DOH_CLOUDFLARE, false, true, true);
    check("JP exit with CN Alibaba DNS triggers VERDICT_LEAK",
        DnsProtectionPolicy.VERDICT_LEAK.equals(leakRep.verdict) && leakRep.headline.contains("泄露"));

    List<DnsProtectionPolicy.Resolver> crossNonDoh = Collections.singletonList(
        new DnsProtectionPolicy.Resolver("198.51.100.7", "DE", "Germany", "Hetzner Online GmbH"));
    DnsProtectionPolicy.LeakReport warnRep = DnsProtectionPolicy.evaluateLeak(
        crossNonDoh, "203.0.113.9", "JP", -1, DnsProtectionPolicy.DOH_CLOUDFLARE, true, true, true);
    check("JP exit with DE non-DoH resolver triggers VERDICT_WARN",
        DnsProtectionPolicy.VERDICT_WARN.equals(warnRep.verdict));

    check("a test query alone cannot prove an external proxy's resolver uses encrypted transport",
        DnsProtectionPolicy.VERDICT_LEAK.equals(DnsProtectionPolicy.evaluateLeak(
            crossNonDoh, "203.0.113.9", "JP", 38, DnsProtectionPolicy.DOH_CLOUDFLARE, true, true, false).verdict));
    DnsProtectionPolicy.LeakReport emptyRep = DnsProtectionPolicy.evaluateLeak(
        Collections.emptyList(), "", "JP", 38, DnsProtectionPolicy.DOH_CLOUDFLARE, true, true, true);
    check("empty resolver list returns VERDICT_EMPTY and sanitized report scrubs raw IPv4",
        DnsProtectionPolicy.VERDICT_EMPTY.equals(emptyRep.verdict)
            && !leakRep.toSanitizedText().contains("223.5.5.5")
            && !leakRep.toSanitizedText().contains("203.0.113.9"));
  }

  private static void testGeolocationAndWebRtcIceProbe() {
    // 1. Geolocation validation, custom coordinates, and deterministic per-seed micro-jitter
    check("geolocation mode validation accepts auto/system/block/custom and rejects out-of-range coords",
        FingerprintEnvironmentPolicy.isValidGeolocationMode("auto")
            && FingerprintEnvironmentPolicy.isValidGeolocationMode("block")
            && FingerprintEnvironmentPolicy.isValidGeolocationMode("system")
            && FingerprintEnvironmentPolicy.isValidGeolocationMode("custom:35.6762,139.6503")
            && !FingerprintEnvironmentPolicy.isValidGeolocationMode("custom:95.0,139.6")
            && !FingerprintEnvironmentPolicy.isValidGeolocationMode("custom:35.0,185.0")
            && !FingerprintEnvironmentPolicy.isValidGeolocationMode("custom:NaN,0"));

    FingerprintEnvironmentPolicy.GeoPoint jpA = FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(
        "auto", "JP", Double.NaN, Double.NaN, "seed-env-alpha");
    FingerprintEnvironmentPolicy.GeoPoint jpB = FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(
        "auto", "JP", Double.NaN, Double.NaN, "seed-env-beta");
    check("auto geolocation resolves JP fallback coords near Tokyo with distinct per-env micro-jitter",
        jpA.hasCoords() && jpB.hasCoords()
            && Math.abs(jpA.latitude - 35.6762) < 0.01 && Math.abs(jpA.longitude - 139.6503) < 0.01
            && (jpA.latitude != jpB.latitude || jpA.longitude != jpB.longitude));

    FingerprintEnvironmentPolicy.GeoPoint customPt = FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(
        FingerprintEnvironmentPolicy.formatCustomGeolocation(37.7749, -122.4194), "JP", 35.68, 139.65, "seed-1");
    check("custom fixed geolocation overrides exit coordinates accurately",
        customPt.hasCoords() && Math.abs(customPt.latitude - 37.7749) < 0.0002
            && Math.abs(customPt.longitude - (-122.4194)) < 0.0002);

    // 2. WebRTC ICE address classification & leak parser
    check("WebRTC ICE classifier distinguishes mDNS, LAN, and public IP candidates",
        "mdns".equals(FingerprintEnvironmentPolicy.classifyWebRtcIceIp("a1b2c3d4.local"))
            && "lan".equals(FingerprintEnvironmentPolicy.classifyWebRtcIceIp("192.168.1.42"))
            && "lan".equals(FingerprintEnvironmentPolicy.classifyWebRtcIceIp("10.0.2.15"))
            && "lan".equals(FingerprintEnvironmentPolicy.classifyWebRtcIceIp("172.16.0.9"))
            && "public".equals(FingerprintEnvironmentPolicy.classifyWebRtcIceIp("203.0.113.55")));
    List<String> parsedLeaks = FingerprintEnvironmentPolicy.parseLeakedWebRtcIps("a1b2.local, 192.168.1.5, 203.0.113.8");
    check("parseLeakedWebRtcIps ignores mDNS and surfaces raw LAN/public IP leaks",
        parsedLeaks.size() == 2 && parsedLeaks.contains("192.168.1.5") && parsedLeaks.contains("203.0.113.8"));

    // 3. 17-item live report with WebRTC ICE probe & Geolocation alignment
    DeviceProfileCatalog.Profile win11 = DeviceProfileCatalog.resolve("win11_rtx4060", "seed", true);
    FingerprintLiveReport.Snapshot s = new FingerprintLiveReport.Snapshot();
    s.pageUrl = "https://example.com";
    s.userAgent = win11.buildUserAgent("158.0.8127.18");
    s.platform = win11.jsPlatform();
    s.uaChAvailable = true;
    s.uaChPlatform = "Windows";
    s.uaChPlatformVersion = win11.platformVersion;
    s.uaChBrands = "Chromium 158, Not;A=Brand 24, Google Chrome 158";
    s.timezone = "Asia/Tokyo";
    s.tzOffsetMinutes = -540;
    s.intlLocale = "ja-JP";
    s.language = "ja-JP";
    s.languages = "ja-JP, ja, en-US, en";
    s.webglContextAvailable = true;
    s.webglVendor = win11.webglVendor;
    s.webglRenderer = win11.webglRenderer;
    s.hardwareConcurrency = win11.hardwareConcurrency;
    s.deviceMemory = win11.deviceMemory;
    s.maxTouchPoints = 0;
    s.devicePixelRatio = 1.0;
    s.pointerFine = true;
    s.hoverHover = true;
    s.screenWidth = win11.screenWidth;
    s.screenHeight = win11.screenHeight;
    s.colorDepth = 24;
    s.screenOrientation = "landscape-primary";
    s.webgpuChecked = true;
    s.webgpuAvailable = true;
    s.webgpuVendor = "nvidia";
    s.batteryChecked = true;
    s.batteryDesktopClean = true;
    s.rangeClientRectsOk = true;
    s.measureTextOk = true;
    s.iframeGuardChecked = true;
    s.iframeGuardOk = true;
    s.workerGuardChecked = true;
    s.workerGuardOk = true;
    s.workerGuardStatus = "aligned";
    s.webrtcMode = "proxy";
    s.webrtcIceProbed = true;
    s.webrtcIceStatus = "mdns-only";
    s.webrtcIceMdnsCount = 1;
    s.geolocationChecked = true;
    s.geolocationMode = "auto";
    s.geolocationState = "coords";
    s.geolocationLat = jpA.latitude;
    s.geolocationLon = jpA.longitude;
    s.toStringStealthOk = true;
    s.toStringSample = "function toDataURL() { [native code] }";
    s.canvasState = "page-observed";
    s.offscreenCanvasState = "page-observed";
    s.audioState = "page-observed";
    s.clientRectsState = "page-observed";

    FingerprintLiveReport.Expected e = new FingerprintLiveReport.Expected();
    e.exitCountryCode = "JP";
    e.exitGeoTimezone = "Asia/Tokyo";
    e.desktop = true;
    e.expectedPlatform = "Windows";
    e.expectedTimezone = "Asia/Tokyo";
    e.expectedLocale = "ja-JP";
    e.expectedCores = win11.hardwareConcurrency;
    e.expectedDeviceMemory = win11.deviceMemory;
    e.expectedWebglVendor = win11.webglVendor;
    e.expectedWebglRenderer = win11.webglRenderer;
    e.expectedScreenWidth = win11.screenWidth;
    e.expectedScreenHeight = win11.screenHeight;
    e.expectedWebgpuVendor = "nvidia";
    e.webrtcMode = "proxy";
    e.geolocationMode = "auto";
    e.expectedGeoLat = jpA.latitude;
    e.expectedGeoLon = jpA.longitude;

    FingerprintLiveReport.Report ok17 = FingerprintLiveReport.evaluate(s, e);
    check("17-item live report passes 17/17 with score 100 including live WebRTC ICE & Geolocation",
        ok17.score == 100 && ok17.passCount == 17 && ok17.failCount == 0
            && ok17.items.stream().anyMatch(i -> "webrtc".equals(i.id) && "实测无泄露".equals(i.badgeText))
            && ok17.items.stream().anyMatch(i -> "geolocation".equals(i.id) && "已对齐".equals(i.badgeText)));

    s.webrtcIceIps = "192.168.1.50";
    FingerprintLiveReport.Report leakedRtc = FingerprintLiveReport.evaluate(s, e);
    check("raw LAN IP in WebRTC ICE candidate triggers FAIL verdict on webrtc item",
        leakedRtc.failCount == 1
            && leakedRtc.items.stream().anyMatch(i -> "webrtc".equals(i.id) && FingerprintLiveReport.FAIL.equals(i.verdict)));

    s.webrtcIceIps = "";
    s.viewportDiag = "iw=1080×2007 · cw=1080 · sw=1080 · vv=1080×2007@1.00";
    s.hitTestDiag = "中心=<BUTTON>(pe=auto,inert=false) · pd=2/ts=2/ck=2 · 最近=click@365,1033->BUTTON";
    FingerprintLiveReport.Report diagRep = FingerprintLiveReport.evaluate(s, e);
    String diagText = diagRep.toPlainText();
    check("viewport and hit-test diagnostics append cleanly without altering 17-item score",
        diagRep.score == 100 && diagRep.items.size() == 17
            && diagText.contains("[页内视口与点击诊断]")
            && diagText.contains("iw=1080×2007")
            && diagText.contains("inert=false"));
  }

  private static void testTotpAndVaultCodec() {
    // 1. Official RFC 6238 Appendix B SHA1 test vectors (secret = ASCII "12345678901234567890")
    String rfcSecretB32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";
    TotpGenerator.Result r59 = TotpGenerator.generate(
        "otpauth://totp/Test:alice@example.com?secret=" + rfcSecretB32 + "&digits=8&period=30&algorithm=SHA1", 59_000L);
    check("RFC 6238 SHA1 test vector at T=59s produces 94287082",
        "94287082".equals(r59.code) && "9428 7082".equals(r59.formattedCode) && r59.remainingSec == 1);

    TotpGenerator.Result r111 = TotpGenerator.generate(
        "otpauth://totp/GitHub:dev%40pocket.io?secret=" + rfcSecretB32 + "&issuer=GitHub&digits=8&period=30", 1_111_111_109_000L);
    check("RFC 6238 SHA1 test vector at T=1111111109s produces 07081804 and parses issuer/account",
        "07081804".equals(r111.code) && "GitHub".equals(r111.issuer) && "dev@pocket.io".equals(r111.account));

    TotpGenerator.Result r6 = TotpGenerator.generate(rfcSecretB32, 59_000L);
    check("raw Base32 6-digit TOTP matches lower 6 digits of RFC vector (287082)",
        "287082".equals(r6.code) && "287 082".equals(r6.formattedCode));

    check("TotpGenerator rejects invalid Base32 characters and non-TOTP otpauth URIs",
        !TotpGenerator.isValidSecretOrUri("NOT-VALID-0189!")
            && !TotpGenerator.isValidSecretOrUri("otpauth://hotp/Test?secret=JBSWY3DPEHPK3PXP"));

    // 2. EnvironmentVaultCodec serialization, host matching, sorting & safe autofill JS
    EnvironmentVaultCodec.Entry gh = new EnvironmentVaultCodec.Entry(
        "e1", "GitHub 主号", "https://www.GitHub.com/login", "alice@example.com", "P@ss\"word\\1", rfcSecretB32, "工作", 1000L);
    EnvironmentVaultCodec.Entry cf = new EnvironmentVaultCodec.Entry(
        "e2", "Cloudflare", "dash.cloudflare.com", "ops@example.com", "cf-secret", "", "", 2000L);
    String serialized = EnvironmentVaultCodec.serialize(Arrays.asList(gh, cf));
    List<EnvironmentVaultCodec.Entry> decoded = EnvironmentVaultCodec.parse(serialized);
    check("Vault JSON round-trip preserves quotes, backslashes, normalized domain, and TOTP secret",
        decoded.size() == 2
            && "www.github.com".equals(decoded.get(0).domain)
            && "P@ss\"word\\1".equals(decoded.get(0).password)
            && decoded.get(0).hasTotp()
            && !decoded.get(1).hasTotp());

    check("Vault host matching isolates subdomains without false suffix spoofing",
        EnvironmentVaultCodec.matchesHost("github.com", "gist.github.com")
            && EnvironmentVaultCodec.matchesHost("dash.cloudflare.com", "cloudflare.com")
            && !EnvironmentVaultCodec.matchesHost("github.com", "evilgithub.com"));

    List<EnvironmentVaultCodec.Entry> sorted = EnvironmentVaultCodec.sortForHost(Arrays.asList(cf, gh), "github.com");
    check("sortForHost pins matching site entry ahead of newer non-matching entries",
        "e1".equals(sorted.get(0).id) && "e2".equals(sorted.get(1).id));

    String js = EnvironmentVaultCodec.buildAutofillJs("https://www.github.com", "alice\"test\u2028x", "pw\\line\n2\u2029y", "287 082");
    check("origin guard runs before accessing any credential in the top-level document",
        js.contains("window!==window.top||window.location.origin!==\"https://www.github.com\"")
            && js.indexOf("window.location.origin") < js.indexOf("const U=")
            && "false".equals(EnvironmentVaultCodec.buildAutofillJs("", "name", "pw", "")));
    check("buildAutofillJs escapes quotes/backslashes/newlines/JS line separators and strips spaces in OTP",
        js.contains("alice\\\"test\\u2028x") && js.contains("pw\\\\line\\n2\\u2029y") && js.contains("287082"));
    check("buildAutofillJs isolates hostile setters with try/catch and emits composed input/change events",
        js.contains("composed:true") && js.contains("try{if(setter)setter.call(el,val);"));
  }

  private static void testPcenvBundleCodec() {
    try {
      EnvironmentBundleCodec.Bundle src = new EnvironmentBundleCodec.Bundle();
      src.envName = "海外主力工作号";
      src.group = "Work";
      src.notes = "Win11 + JP";
      src.desktop = true;
      src.pageZoom = 1.25f;
      src.restoreTabs = true;
      src.homeUrl = "https://github.com/";
      src.exportedAtMs = 1764680000000L;
      src.appVersion = "2.3.1";
      src.includeFingerprint = true;
      src.fingerprintSpecJson = "{\"schema\":1,\"display\":\"desktop\",\"geolocationMode\":\"custom:35.6762,139.6503\"}";
      src.includeNetwork = true;
      src.dnsMode = DnsProtectionPolicy.MODE_QUAD9;
      src.dnsForceRemote = true;
      src.networkMode = "external";
      src.externalProxy = "socks5://127.0.0.1:7890";
      src.includeAdBlock = true;
      src.adBlockEnabled = true;
      src.adBlockWhitelistCsv = "github.com,cloudflare.com";
      src.includeCookies = true;
      src.cookiesJson = "[{\"name\":\"sid\",\"value\":\"tok123\",\"domain\":\".github.com\",\"path\":\"/\",\"secure\":true,\"httpOnly\":true}]";
      src.includeBookmarks = true;
      src.bookmarksJson = "[{\"url\":\"https://github.com/\",\"title\":\"GitHub\"}]";
      src.includeVault = true;
      src.vaultJson = EnvironmentVaultCodec.serialize(Collections.singletonList(
          new EnvironmentVaultCodec.Entry("v1", "GH", "github.com", "u", "p", "JBSWY3DPEHPK3PXP", "", 1L)));

      char[] pw = "StrongPass2026!".toCharArray();
      byte[] sealed = EnvironmentBundleCodec.encrypt(src, pw);
      check(".pcenv ciphertext carries valid magic header and stays compact under GZIP",
          EnvironmentBundleCodec.isPcenvFile(sealed) && sealed.length > 80 && sealed.length < 4096);

      EnvironmentBundleCodec.Bundle restored = EnvironmentBundleCodec.decrypt(sealed, pw);
      check(".pcenv round-trip restores metadata, DoH, cookies, bookmarks, and vault intact",
          "海外主力工作号".equals(restored.envName)
              && DnsProtectionPolicy.MODE_QUAD9.equals(restored.dnsMode)
              && restored.dnsForceRemote
              && restored.cookieCount() == 1
              && restored.vaultCount() == 1
              && restored.bookmarkCount() == 1
              && restored.adBlockEnabled
              && restored.fingerprintSpecJson.contains("35.6762")
              && restored.previewSummary().contains("1 条 Cookie")
              && restored.previewSummary().contains("1 条密码/2FA"));

      // Wrong password must fail AES-GCM authentication
      boolean wrongPwRejected = false;
      try {
        EnvironmentBundleCodec.decrypt(sealed, "WrongPass2026!".toCharArray());
      } catch (java.io.IOException expected) {
        wrongPwRejected = true;
      }
      check(".pcenv rejects wrong password cleanly", wrongPwRejected);

      // Single-bit tamper in ciphertext or AAD header must fail AES-GCM authentication
      byte[] tampered = sealed.clone();
      tampered[tampered.length - 5] ^= 0x01;
      boolean tamperRejected = false;
      try {
        EnvironmentBundleCodec.decrypt(tampered, pw);
      } catch (java.io.IOException expected) {
        tamperRejected = true;
      }
      check(".pcenv rejects tampered ciphertext via AES-GCM tag", tamperRejected);

      // Selective exclusion guarantees vault/cookies are omitted when unchecked
      src.includeVault = false;
      src.includeCookies = false;
      byte[] lightSealed = EnvironmentBundleCodec.encrypt(src, pw);
      EnvironmentBundleCodec.Bundle lightRestored = EnvironmentBundleCodec.decrypt(lightSealed, pw);
      check(".pcenv selective exclusion omits unchecked cookies and vault completely",
          lightRestored.cookieCount() == 0 && lightRestored.vaultCount() == 0
              && lightRestored.cookiesJson.isEmpty() && lightRestored.vaultJson.isEmpty());
    } catch (Exception err) {
      throw new AssertionError("Unexpected .pcenv codec error: " + err.getMessage(), err);
    }
  }

  private static void testGoogleAuthCompatPolicy() {
    check("identifies accounts.google.com and country Google Accounts hosts",
        GoogleAuthCompatPolicy.isGoogleAuthHost("accounts.google.com")
            && GoogleAuthCompatPolicy.isGoogleAuthHost("ACCOUNTS.GOOGLE.COM.")
            && GoogleAuthCompatPolicy.isGoogleAuthHost("accounts.google.co.jp")
            && GoogleAuthCompatPolicy.isGoogleAuthHost("accounts.youtube.com")
            && GoogleAuthCompatPolicy.isGoogleAuthHost("gds.google.com")
            && GoogleAuthCompatPolicy.isGoogleAuthHost("myaccount.google.com"));
    check("identifies Google OAuth URLs cleanly",
        GoogleAuthCompatPolicy.isGoogleAuthUrl("https://accounts.google.com/o/oauth2/v2/auth?client_id=abc")
            && GoogleAuthCompatPolicy.isGoogleAuthUrl("https://accounts.google.com/v3/signin/identifier?flowName=GlifWebSignIn"));
    check("never falsely matches lookalike or unrelated sites",
        !GoogleAuthCompatPolicy.isGoogleAuthHost("accounts.google.com.evil.test")
            && !GoogleAuthCompatPolicy.isGoogleAuthHost("notaccounts.google.com")
            && !GoogleAuthCompatPolicy.isGoogleAuthHost("chatgpt.com")
            && !GoogleAuthCompatPolicy.isGoogleAuthUrl("https://chatgpt.com/auth/login")
            && !GoogleAuthCompatPolicy.isGoogleAuthUrl("https://www.google.com/search?q=test")
            && !GoogleAuthCompatPolicy.isGoogleAuthUrl(""));
    String ua = GoogleAuthCompatPolicy.nativeAndroidChromeUserAgent("158.0.8127.18");
    check("nativeAndroidChromeUserAgent emits authentic reduced Android Chrome UA",
        ua.contains("Linux; Android 10; K")
            && ua.contains("Chrome/158.0.8127.18 Mobile Safari/537.36")
            && !ua.contains("; wv"));
    check("entering Google Auth via main-frame GET defers and reloads outside NavigationThrottle",
        GoogleAuthCompatPolicy.planBeforeNavigateTransition(
            false, "https://accounts.google.com/ServiceLogin?continue=https://antigravity.google.com/", "GET", true)
            == GoogleAuthCompatPolicy.NavigationTransition.DEFER_RELOAD_GET);
    check("leaving Google Auth via main-frame GET defers and reloads outside NavigationThrottle",
        GoogleAuthCompatPolicy.planBeforeNavigateTransition(
            true, "https://antigravity.google.com/remote", "GET", true)
            == GoogleAuthCompatPolicy.NavigationTransition.DEFER_RELOAD_GET);
    check("non-GET boundary transition defers in-place without dropping POST body",
        GoogleAuthCompatPolicy.planBeforeNavigateTransition(
            true, "https://antigravity.google.com/callback", "POST", true)
            == GoogleAuthCompatPolicy.NavigationTransition.DEFER_IN_PLACE
            && GoogleAuthCompatPolicy.planBeforeNavigateTransition(
                false, "https://accounts.google.com/signin", "POST", true)
                == GoogleAuthCompatPolicy.NavigationTransition.DEFER_IN_PLACE);
    check("same-side navigation or subframes require no throttle transition",
        GoogleAuthCompatPolicy.planBeforeNavigateTransition(
            true, "https://accounts.google.com/v3/signin/challenge", "GET", true)
            == GoogleAuthCompatPolicy.NavigationTransition.NONE
            && GoogleAuthCompatPolicy.planBeforeNavigateTransition(
                false, "https://antigravity.google.com/", "GET", true)
                == GoogleAuthCompatPolicy.NavigationTransition.NONE
            && GoogleAuthCompatPolicy.planBeforeNavigateTransition(
                false, "https://ogs.google.com/widget/app", "GET", false)
                == GoogleAuthCompatPolicy.NavigationTransition.NONE);
  }

  private static void testBrowserHomePresets() {
    check("exposes all 4 flagship presets (Antigravity, ChatGPT, Claude, Gemini)",
        BrowserHomePresets.BUILT_IN.length == 4
            && "antigravity".equals(BrowserHomePresets.BUILT_IN[0].id)
            && "chatgpt".equals(BrowserHomePresets.BUILT_IN[1].id)
            && "claude".equals(BrowserHomePresets.BUILT_IN[2].id)
            && "gemini".equals(BrowserHomePresets.BUILT_IN[3].id));
    check("assigns distinct bespoke ai-* glyphs to each built-in preset",
        "ai-antigravity".equals(BrowserHomePresets.ANTIGRAVITY.glyph)
            && "ai-chatgpt".equals(BrowserHomePresets.CHATGPT.glyph)
            && "ai-claude".equals(BrowserHomePresets.CLAUDE.glyph)
            && "ai-gemini".equals(BrowserHomePresets.GEMINI.glyph));
    check("matches preset hosts cleanly across paths, www, and aliases",
        BrowserHomePresets.match("https://antigravity.google/docs") == BrowserHomePresets.ANTIGRAVITY
            && BrowserHomePresets.match("https://chatgpt.com/c/123") == BrowserHomePresets.CHATGPT
            && BrowserHomePresets.match("https://chat.openai.com/") == BrowserHomePresets.CHATGPT
            && BrowserHomePresets.match("https://claude.ai/new") == BrowserHomePresets.CLAUDE
            && BrowserHomePresets.match("https://gemini.google.com/app") == BrowserHomePresets.GEMINI
            && BrowserHomePresets.match("https://deepseek.com/") == null);
    check("rejects lookalike preset domains",
        BrowserHomePresets.match("https://claude.ai.evil.example/") == null
            && BrowserHomePresets.match("https://antigravity.google.evil.com/") == null);
    check("labels built-in and custom URLs cleanly",
        "反重力".equals(BrowserHomePresets.label("https://antigravity.google/"))
            && "Claude".equals(BrowserHomePresets.label("https://claude.ai/"))
            && "Gemini".equals(BrowserHomePresets.label("https://gemini.google.com/"))
            && "deepseek.com".equals(BrowserHomePresets.label("https://www.deepseek.com/chat")));
    List<BrowserHomePresets.CustomSite> custom = BrowserHomePresets.upsertCustomSite(
        Collections.emptyList(), "DeepSeek\tAI", "deepseek.com");
    custom = BrowserHomePresets.upsertCustomSite(custom, "Perplexity", "https://www.perplexity.ai/");
    String serialized = BrowserHomePresets.serializeCustomSites(custom);
    List<BrowserHomePresets.CustomSite> restored = BrowserHomePresets.parseCustomSites(serialized);
    check("custom site round-trip preserves order, sanitizes control tabs, and resolves custom labels",
        restored.size() == 2
            && "Perplexity".equals(restored.get(0).name)
            && "https://www.perplexity.ai/".equals(restored.get(0).url)
            && "DeepSeek AI".equals(restored.get(1).name)
            && "DeepSeek AI".equals(BrowserHomePresets.label("https://deepseek.com/", restored)));
    List<BrowserHomePresets.CustomSite> afterRemove = BrowserHomePresets.removeCustomSite(restored, "https://www.perplexity.ai/");
    check("removing custom site leaves remaining entries intact",
        afterRemove.size() == 1 && "DeepSeek AI".equals(afterRemove.get(0).name));
    boolean rejectedBuiltIn = false;
    try {
      BrowserHomePresets.upsertCustomSite(afterRemove, "My Claude", "https://claude.ai/");
    } catch (IllegalArgumentException expected) {
      rejectedBuiltIn = true;
    }
    check("built-in presets cannot be duplicated as custom sites", rejectedBuiltIn);
    check("rejects local/private addresses in normalizeUrlOrEmpty",
        BrowserHomePresets.normalizeUrlOrEmpty("http://127.0.0.1:8080/").isEmpty()
            && BrowserHomePresets.normalizeUrlOrEmpty("not a url").isEmpty());
  }

  private static void testBrowserStabilityPolicy() {
    String sigA = BrowserStabilityPolicy.viewportSignature(true, 1080, 2100, "win-1440", "https://antigravity.google");
    String sigB = BrowserStabilityPolicy.viewportSignature(true, 1080, 2100, "win-1440", "https://antigravity.google");
    String sigC = BrowserStabilityPolicy.viewportSignature(true, 1080, 1400, "win-1440", "https://antigravity.google");
    check("viewportSignature deduplicates identical desktop metrics and detects resizes",
        sigA.equals(sigB) && !sigA.equals(sigC)
            && "mobile".equals(BrowserStabilityPolicy.viewportSignature(false, 1080, 2100, "win-1440", "https://antigravity.google")));

    check("auto-recovers first two foreground crashes within window and stops crash loop on 3rd",
        BrowserStabilityPolicy.shouldAutoRecoverCrash(0, -1L)
            && BrowserStabilityPolicy.shouldAutoRecoverCrash(1, 2000L)
            && !BrowserStabilityPolicy.shouldAutoRecoverCrash(2, 2000L)
            && BrowserStabilityPolicy.shouldAutoRecoverCrash(2, BrowserStabilityPolicy.CRASH_RECOVERY_WINDOW_MS + 1000L));
    check("rolling crash counter increments inside window and resets after window expires",
        BrowserStabilityPolicy.nextCrashRecoveryCount(0, -1L) == 1
            && BrowserStabilityPolicy.nextCrashRecoveryCount(1, 3000L) == 2
            && BrowserStabilityPolicy.nextCrashRecoveryCount(2, BrowserStabilityPolicy.CRASH_RECOVERY_WINDOW_MS + 500L) == 1);

    check("ignores benign aborted/blocked subresource errors",
        BrowserStabilityPolicy.isIgnorableLoadError(-3)
            && BrowserStabilityPolicy.isIgnorableLoadError(-20)
            && !BrowserStabilityPolicy.isIgnorableLoadError(-105)
            && !BrowserStabilityPolicy.isIgnorableLoadError(-118));
    check("describes network, proxy, DNS, and SSL errors clearly",
        BrowserStabilityPolicy.describeLoadError(-105, "").contains("域名")
            && BrowserStabilityPolicy.describeLoadError(-118, "").contains("超时")
            && BrowserStabilityPolicy.describeLoadError(-130, "").contains("代理")
            && BrowserStabilityPolicy.describeLoadError(-106, "").contains("未连接网络")
            && BrowserStabilityPolicy.describeLoadError(-202, "").contains("安全连接"));

    check("sameOrigin matches SPA routes and explicit default ports while rejecting cross-origin or malformed URLs",
        BrowserStabilityPolicy.sameOrigin("https://chatgpt.com/c/123", "https://CHATGPT.COM:443/c/456?model=o3#top")
            && BrowserStabilityPolicy.sameOrigin("http://example.com:80/a", "http://example.com/b")
            && !BrowserStabilityPolicy.sameOrigin("https://chatgpt.com/a", "http://chatgpt.com/a")
            && !BrowserStabilityPolicy.sameOrigin("https://chatgpt.com/a", "https://chatgpt.com:8443/a")
            && !BrowserStabilityPolicy.sameOrigin("https://chatgpt.com/a", "https://claude.ai/a")
            && !BrowserStabilityPolicy.sameOrigin("about:blank", "about:blank")
            && !BrowserStabilityPolicy.sameOrigin("", "https://chatgpt.com/"));

    check("routeReconnectDelayMs enforces bounded exponential backoff and stops after 3 attempts",
        BrowserStabilityPolicy.routeReconnectDelayMs(0) == 800L
            && BrowserStabilityPolicy.routeReconnectDelayMs(1) == 2000L
            && BrowserStabilityPolicy.routeReconnectDelayMs(2) == 4000L
            && BrowserStabilityPolicy.routeReconnectDelayMs(3) == -1L
            && BrowserStabilityPolicy.routeReconnectDelayMs(-1) == -1L);

    check("shouldPreserveTabsOnRouteLoss keeps tabs only across transient blips with active surfaces",
        BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(true, false, true, false)
            && !BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(false, false, true, false)
            && !BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(true, true, true, false)
            && !BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(true, false, false, false)
            && !BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(true, false, true, true));

    check("IO-thread evidence cache TTL remains strictly sub-second",
        BrowserStabilityPolicy.EVIDENCE_CACHE_TTL_MS >= 100L
            && BrowserStabilityPolicy.EVIDENCE_CACHE_TTL_MS <= 1000L);

    check("OOM recovery trims background tabs to 1 and uses a slightly longer reclaim delay",
        BrowserStabilityPolicy.maxHotTabsAfterCrash(true) == 1
            && BrowserStabilityPolicy.maxHotTabsAfterCrash(false) == TabHibernationPolicy.MAX_HOT_TABS
            && BrowserStabilityPolicy.crashRecoveryDelayMs(true) > BrowserStabilityPolicy.crashRecoveryDelayMs(false)
            && BrowserStabilityPolicy.crashRecoveryDelayMs(false) >= 100L);

    check("shouldFlagUnresponsive only surfaces notice once for active foreground tab",
        BrowserStabilityPolicy.shouldFlagUnresponsive(true, true, false)
            && !BrowserStabilityPolicy.shouldFlagUnresponsive(true, true, true)
            && !BrowserStabilityPolicy.shouldFlagUnresponsive(false, true, false)
            && !BrowserStabilityPolicy.shouldFlagUnresponsive(true, false, false));

    check("viewport resize debounce and background hibernation budgets stay within safe bounds",
        BrowserStabilityPolicy.VIEWPORT_RESIZE_DEBOUNCE_MS >= 30L
            && BrowserStabilityPolicy.VIEWPORT_RESIZE_DEBOUNCE_MS <= 100L
            && BrowserStabilityPolicy.BACKGROUND_HIBERNATION_DELAY_MS >= 5_000L
            && TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS >= 1
            && TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS < TabHibernationPolicy.MAX_HOT_TABS);

    check("TabHibernationPolicy background idle budget hibernates oldest cold tab when 3 tabs live",
        TabHibernationPolicy.selectForHibernation(Arrays.asList(
            new TabHibernationPolicy.Entry(0, false, true, false, 100L),
            new TabHibernationPolicy.Entry(1, false, true, false, 300L),
            new TabHibernationPolicy.Entry(2, true, true, false, 500L)
        ), TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS).equals(Collections.singletonList(0)));

    check("isProxyRouteError recognizes Chromium proxy and tunnel failure codes only",
        BrowserStabilityPolicy.isProxyRouteError(-130)
            && BrowserStabilityPolicy.isProxyRouteError(-111)
            && !BrowserStabilityPolicy.isProxyRouteError(-105)
            && !BrowserStabilityPolicy.isProxyRouteError(-106)
            && !BrowserStabilityPolicy.isProxyRouteError(-3));

    check("shouldTriggerProxyRecovery enforces cooldown and skips direct connections",
        BrowserStabilityPolicy.shouldTriggerProxyRecovery(0L, 1000L, false)
            && !BrowserStabilityPolicy.shouldTriggerProxyRecovery(1000L, 5000L, false)
            && BrowserStabilityPolicy.shouldTriggerProxyRecovery(1000L, 9000L, false)
            && !BrowserStabilityPolicy.shouldTriggerProxyRecovery(0L, 10000L, true));

    check("nextRequestCode wraps cleanly within [first, last] across overflow boundaries",
        BrowserStabilityPolicy.nextRequestCode(0x5000, 0x5000, 0x7fff) == 0x5000
            && BrowserStabilityPolicy.nextRequestCode(0x7fff, 0x5000, 0x7fff) == 0x7fff
            && BrowserStabilityPolicy.nextRequestCode(0x8000, 0x5000, 0x7fff) == 0x5000
            && BrowserStabilityPolicy.nextRequestCode(0x8001, 0x5000, 0x7fff) == 0x5001
            && BrowserStabilityPolicy.nextRequestCode(0x5000, 0x3000, 0x4fff) == 0x3000);

    check("surface lifecycle deduplicators prevent double onResume and double onPause",
        BrowserStabilityPolicy.shouldResumeSurface(false, true)
            && !BrowserStabilityPolicy.shouldResumeSurface(true, true)
            && !BrowserStabilityPolicy.shouldResumeSurface(false, false)
            && BrowserStabilityPolicy.shouldPauseSurface(true, false)
            && !BrowserStabilityPolicy.shouldPauseSurface(false, false)
            && !BrowserStabilityPolicy.shouldPauseSurface(true, true));

    check("PDF export timeout detects wedged printToPdf callbacks after 30s budget",
        !BrowserStabilityPolicy.isPdfExportTimedOut(false, 1000L, 40_000L)
            && !BrowserStabilityPolicy.isPdfExportTimedOut(true, 1000L, 30_999L)
            && BrowserStabilityPolicy.isPdfExportTimedOut(true, 1000L, 31_000L)
            && !BrowserStabilityPolicy.isPdfExportTimedOut(true, 0L, 40_000L));

    check("proxy error cooldown and PDF timeout constants stay within safe bounds",
        BrowserStabilityPolicy.PROXY_ERROR_COOLDOWN_MS >= 3_000L
            && BrowserStabilityPolicy.PROXY_ERROR_COOLDOWN_MS <= 15_000L
            && BrowserStabilityPolicy.PDF_EXPORT_TIMEOUT_MS >= 15_000L
            && BrowserStabilityPolicy.PDF_EXPORT_TIMEOUT_MS <= 60_000L);

    check("galleryDecodeSampleSize caps large photos at <=1280px power-of-2 without overflow",
        BrowserStabilityPolicy.galleryDecodeSampleSize(800, 600, 1280) == 1
            && BrowserStabilityPolicy.galleryDecodeSampleSize(1080, 1920, 1280) == 2
            && BrowserStabilityPolicy.galleryDecodeSampleSize(2399, 2399, 1280) == 2
            && BrowserStabilityPolicy.galleryDecodeSampleSize(4000, 3000, 1280) == 4
            && BrowserStabilityPolicy.galleryDecodeSampleSize(0, 1000, 1280) == 1
            && BrowserStabilityPolicy.galleryDecodeSampleSize(2000000, 2000000, 1280) == 1024);

    check("shouldReapRenderersOnAppTrim skips mild foreground trim and reaps low/critical/background trims",
        !BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(5)
            && BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(10)
            && BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(15)
            && BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(20)
            && BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(40)
            && BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(80));

    check("shouldApplyPageZoom re-applies 100% zoom on cross-host navigation to clear stale Chromium per-host zoom",
        BrowserStabilityPolicy.shouldApplyPageZoom(Float.NaN, 1.0f, "", "antigravity.google.com")
            && BrowserStabilityPolicy.shouldApplyPageZoom(1.0f, 1.0f, "chatgpt.com", "antigravity.google.com")
            && !BrowserStabilityPolicy.shouldApplyPageZoom(1.0f, 1.0f, "antigravity.google.com", "ANTIGRAVITY.GOOGLE.COM")
            && BrowserStabilityPolicy.shouldApplyPageZoom(1.0f, 1.25f, "antigravity.google.com", "antigravity.google.com"));

    check("shouldSyncDesktopMetrics forces post-commit desktop viewport sync across COOP origin boundaries",
        BrowserStabilityPolicy.shouldSyncDesktopMetrics(true, false, false, false, true, "https://antigravity.google.com", "https://accounts.google.com")
            && BrowserStabilityPolicy.shouldSyncDesktopMetrics(true, false, false, false, true, "https://antigravity.google.com", "")
            && !BrowserStabilityPolicy.shouldSyncDesktopMetrics(true, false, false, false, true, "https://antigravity.google.com", "https://antigravity.google.com")
            && !BrowserStabilityPolicy.shouldSyncDesktopMetrics(true, false, false, false, false, "https://antigravity.google.com", ""));

    check("mobile IME scale sanitization and locking activate only for non-auth mobile typing with valid scale",
        Double.isNaN(BrowserStabilityPolicy.sanitizeMobileImeScale(Double.NaN))
            && Double.isNaN(BrowserStabilityPolicy.sanitizeMobileImeScale(0.1))
            && Double.isNaN(BrowserStabilityPolicy.sanitizeMobileImeScale(5.0))
            && Math.abs(BrowserStabilityPolicy.sanitizeMobileImeScale(0.45112) - 0.4511) < 1e-6
            && BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, true, 1.0)
            && BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, true, 0.4511)
            && !BrowserStabilityPolicy.shouldLockMobileImeScale(true, false, true, 1.0)
            && !BrowserStabilityPolicy.shouldLockMobileImeScale(false, true, true, 1.0)
            && !BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, false, 1.0));

    check("desktopZoomFactor and zoomFactorToCefriumLevel compute bounded native Chromium desktop zoom without DeviceMetrics scale<1",
        Math.abs(BrowserStabilityPolicy.desktopZoomFactor(411.43f, 1080, 1.0f) - (411.43 / 1080.0)) < 0.002
            && Math.abs(BrowserStabilityPolicy.desktopZoomFactor(411.43f, 1080, 1.5f) - (411.43 / 1080.0 * 1.5)) < 0.002
            && Math.abs(BrowserStabilityPolicy.desktopZoomFactor(1200f, 1080, 1.0f) - 1.0) < 1e-6
            && Math.abs(BrowserStabilityPolicy.desktopZoomFactor(1200f, 1080, 1.25f) - 1.25) < 1e-6
            && BrowserStabilityPolicy.desktopZoomFactor(300f, 1080, 0.50f) >= 0.25
            && BrowserStabilityPolicy.desktopZoomFactor(Float.NaN, 1080, Float.NaN) > 0.35
            && Math.abs(BrowserStabilityPolicy.zoomFactorToCefriumLevel(1.0)) < 1e-9
            && Math.abs(BrowserStabilityPolicy.zoomFactorToCefriumLevel(1.2) - 1.0) < 1e-6
            && BrowserStabilityPolicy.zoomFactorToCefriumLevel(0.25) < -7.5
            && Math.abs(BrowserStabilityPolicy.zoomFactorToCefriumLevel(Double.NaN)) < 1e-9);

    check("shouldAcceptProgressUpdate ignores trailing sub-100 progress after page finishes loading",
        BrowserStabilityPolicy.shouldAcceptProgressUpdate(true, 15)
            && BrowserStabilityPolicy.shouldAcceptProgressUpdate(true, 98)
            && BrowserStabilityPolicy.shouldAcceptProgressUpdate(false, 100)
            && !BrowserStabilityPolicy.shouldAcceptProgressUpdate(false, 98)
            && !BrowserStabilityPolicy.shouldAcceptProgressUpdate(false, 0));

    check("shouldRestyleAddressBar rebuilds URL path span on live dark/light theme switches even for unchanged URLs",
        BrowserStabilityPolicy.shouldRestyleAddressBar(true, false)
            && BrowserStabilityPolicy.shouldRestyleAddressBar(false, true)
            && BrowserStabilityPolicy.shouldRestyleAddressBar(true, true)
            && !BrowserStabilityPolicy.shouldRestyleAddressBar(false, false));
  }

  private static void testQrScanPolicy() {
    QrScanPolicy.Result empty = QrScanPolicy.classify("   ");
    check("empty QR payload classifies as EMPTY", empty.kind == QrScanPolicy.Kind.EMPTY);

    QrScanPolicy.Result https = QrScanPolicy.classify("https://antigravity.google/start?ref=qr");
    check("https URL QR classifies as URL with normalized address",
        https.kind == QrScanPolicy.Kind.URL
            && "https://antigravity.google/start?ref=qr".equals(https.normalizedUrl));

    QrScanPolicy.Result bare = QrScanPolicy.classify("chatgpt.com/g/g-demo");
    check("bare public web domain QR upgrades cleanly to https URL",
        bare.kind == QrScanPolicy.Kind.URL
            && "https://chatgpt.com/g/g-demo".equals(bare.normalizedUrl));

    QrScanPolicy.Result totp = QrScanPolicy.classify(
        "otpauth://totp/OpenAI:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=OpenAI");
    check("valid otpauth://totp QR routes to TOTP with parsed issuer and account",
        totp.kind == QrScanPolicy.Kind.TOTP
            && "OpenAI".equals(totp.totpIssuer)
            && "alice@example.com".equals(totp.totpAccount));

    QrScanPolicy.Result badScheme = QrScanPolicy.classify("javascript:alert(1)");
    check("dangerous javascript: QR downgrades safely to TEXT with hint",
        badScheme.kind == QrScanPolicy.Kind.TEXT && !badScheme.safetyHint.isEmpty());

    QrScanPolicy.Result lanUrl = QrScanPolicy.classify("http://192.168.1.1/admin");
    check("private LAN IP QR downgrades safely to TEXT with hint",
        lanUrl.kind == QrScanPolicy.Kind.TEXT && !lanUrl.safetyHint.isEmpty());

    QrScanPolicy.Result wifi = QrScanPolicy.classify("WIFI:T:WPA;S:StudioNet;P:secret123;;");
    check("Wi-Fi config QR stays safe TEXT", wifi.kind == QrScanPolicy.Kind.TEXT);

    QrScanPolicy.Result plain = QrScanPolicy.classify("Hello PocketChat 2026");
    check("plain text QR classifies as TEXT and builds valid Google search URL",
        plain.kind == QrScanPolicy.Kind.TEXT
            && QrScanPolicy.searchUrl(plain.rawText).startsWith("https://www.google.com/search?q=Hello"));
  }

  private static void testExtendedFingerprintAndOsCatalog() {
    // 1. OS-family grouping & desktop classification
    check("isDesktopOs maps Windows/macOS/Linux to desktop and Android to mobile",
        DeviceProfileCatalog.isDesktopOs(DeviceProfileCatalog.OS_WINDOWS)
            && DeviceProfileCatalog.isDesktopOs(DeviceProfileCatalog.OS_MACOS)
            && DeviceProfileCatalog.isDesktopOs(DeviceProfileCatalog.OS_LINUX)
            && !DeviceProfileCatalog.isDesktopOs(DeviceProfileCatalog.OS_ANDROID));

    List<DeviceProfileCatalog.Profile> winProfiles = DeviceProfileCatalog.profilesForOs(DeviceProfileCatalog.OS_WINDOWS);
    List<DeviceProfileCatalog.Profile> macProfiles = DeviceProfileCatalog.profilesForOs(DeviceProfileCatalog.OS_MACOS);
    List<DeviceProfileCatalog.Profile> linProfiles = DeviceProfileCatalog.profilesForOs(DeviceProfileCatalog.OS_LINUX);
    List<DeviceProfileCatalog.Profile> andProfiles = DeviceProfileCatalog.profilesForOs(DeviceProfileCatalog.OS_ANDROID);
    check("each OS family has coherent profiles matching its platform",
        winProfiles.size() >= 4 && macProfiles.size() >= 2 && linProfiles.size() >= 4 && andProfiles.size() >= 6
            && winProfiles.stream().allMatch(p -> p.desktop && DeviceProfileCatalog.OS_WINDOWS.equals(DeviceProfileCatalog.osFamilyOf(p)))
            && macProfiles.stream().allMatch(p -> p.desktop && DeviceProfileCatalog.OS_MACOS.equals(DeviceProfileCatalog.osFamilyOf(p)))
            && linProfiles.stream().allMatch(p -> p.desktop && DeviceProfileCatalog.OS_LINUX.equals(DeviceProfileCatalog.osFamilyOf(p)))
            && andProfiles.stream().allMatch(p -> !p.desktop && DeviceProfileCatalog.OS_ANDROID.equals(DeviceProfileCatalog.osFamilyOf(p))));

    // 2. Randomization avoids repeating the excluded profile when alternatives exist
    Random rng = new Random(42L);
    DeviceProfileCatalog.Profile firstWin = winProfiles.get(0);
    boolean rotatedAway = true;
    for (int i = 0; i < 16; i++) {
      DeviceProfileCatalog.Profile next = DeviceProfileCatalog.randomProfileForOs(DeviceProfileCatalog.OS_WINDOWS, firstWin.id, rng);
      if (firstWin.id.equals(next.id) || !DeviceProfileCatalog.OS_WINDOWS.equals(DeviceProfileCatalog.osFamilyOf(next))) {
        rotatedAway = false;
        break;
      }
    }
    check("randomProfileForOs rotates to another coherent profile within the same OS family", rotatedAway);

    // 3. Device memory policy
    check("deviceMemoryMode validates auto/system/2/4/8/16 and rejects bogus values",
        FingerprintEnvironmentPolicy.isValidDeviceMemoryMode(FingerprintEnvironmentPolicy.MODE_AUTO)
            && FingerprintEnvironmentPolicy.isValidDeviceMemoryMode(FingerprintEnvironmentPolicy.MODE_SYSTEM)
            && FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("2")
            && FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("4")
            && FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("8")
            && FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("16")
            && !FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("3")
            && !FingerprintEnvironmentPolicy.isValidDeviceMemoryMode("64"));
    check("resolveDeviceMemory honors auto, system (0), and explicit values",
        FingerprintEnvironmentPolicy.resolveDeviceMemory(FingerprintEnvironmentPolicy.MODE_AUTO, 8) == 8
            && FingerprintEnvironmentPolicy.resolveDeviceMemory(FingerprintEnvironmentPolicy.MODE_SYSTEM, 8) == 0
            && FingerprintEnvironmentPolicy.resolveDeviceMemory("4", 8) == 4);

    // 4. Resolution policy
    check("resolutionMode validates auto and realistic desktop dimensions while rejecting absurd sizes",
        FingerprintEnvironmentPolicy.isValidResolutionMode(FingerprintEnvironmentPolicy.MODE_AUTO)
            && FingerprintEnvironmentPolicy.isValidResolutionMode("1920x1080")
            && FingerprintEnvironmentPolicy.isValidResolutionMode("2560x1440")
            && FingerprintEnvironmentPolicy.isValidResolutionMode("1512x982")
            && !FingerprintEnvironmentPolicy.isValidResolutionMode("320x240")
            && !FingerprintEnvironmentPolicy.isValidResolutionMode("9999x9999")
            && !FingerprintEnvironmentPolicy.isValidResolutionMode("not-a-res"));
    int[] autoRes = FingerprintEnvironmentPolicy.resolveScreenSize(FingerprintEnvironmentPolicy.MODE_AUTO, 1512, 982);
    int[] customRes = FingerprintEnvironmentPolicy.resolveScreenSize("2560x1440", 1920, 1080);
    check("resolveScreenSize falls back to profile size on auto and parses custom WxH",
        autoRes[0] == 1512 && autoRes[1] == 982 && customRes[0] == 2560 && customRes[1] == 1440);

    // 5. Do Not Track policy
    check("doNotTrackMode validates off/on/system and rejects arbitrary strings",
        FingerprintEnvironmentPolicy.isValidDoNotTrackMode(FingerprintEnvironmentPolicy.DNT_OFF)
            && FingerprintEnvironmentPolicy.isValidDoNotTrackMode(FingerprintEnvironmentPolicy.DNT_ON)
            && FingerprintEnvironmentPolicy.isValidDoNotTrackMode(FingerprintEnvironmentPolicy.DNT_SYSTEM)
            && !FingerprintEnvironmentPolicy.isValidDoNotTrackMode("1")
            && !FingerprintEnvironmentPolicy.isValidDoNotTrackMode("true"));
  }

  private static void testAuditSecurityHardening() {
    // 1. Vault strict parser refuses corrupted/truncated JSON instead of returning empty list
    boolean threwTruncated = false;
    try {
      EnvironmentVaultCodec.parseStrict("{\"schema\":1,\"entries\":[{\"id\":\"a\",\"title\":\"X\"");
    } catch (IllegalArgumentException expected) {
      threwTruncated = true;
    }
    boolean threwGarbage = false;
    try {
      EnvironmentVaultCodec.parseStrict("not-json-at-all");
    } catch (IllegalArgumentException expected) {
      threwGarbage = true;
    }
    List<EnvironmentVaultCodec.Entry> validEmpty = EnvironmentVaultCodec.parseStrict("{\"schema\":1,\"entries\":[]}");
    check("parseStrict rejects truncated or malformed vault JSON and accepts valid empty vault",
        threwTruncated && threwGarbage && validEmpty.isEmpty());

    // 2. Vault validateForSave rejects oversized passwords instead of silent truncation
    StringBuilder longPw = new StringBuilder();
    for (int i = 0; i < 600; i++) longPw.append('a');
    check("validateForSave rejects >512 char password, accepts normal password, rejects blank entry",
        !EnvironmentVaultCodec.validateForSave("GH", "github.com", "u", longPw.toString(), "", "").isEmpty()
            && EnvironmentVaultCodec.validateForSave("GH", "github.com", "u", "ok-pass", "", "").isEmpty()
            && !EnvironmentVaultCodec.validateForSave("", "", "", "pw", "", "").isEmpty());

    // 3. Vault strict HTTPS origin extraction and autofill authorization
    check("extractHttpsOrigin normalizes default port, keeps custom port, and rejects HTTP/javascript/userinfo",
        "https://github.com".equals(EnvironmentVaultCodec.extractHttpsOrigin("https://GitHub.com:443/login?next=/"))
            && "https://vault.example.com:8443".equals(EnvironmentVaultCodec.extractHttpsOrigin("https://vault.example.com:8443/app"))
            && EnvironmentVaultCodec.extractHttpsOrigin("http://github.com/login").isEmpty()
            && EnvironmentVaultCodec.extractHttpsOrigin("javascript:alert(1)").isEmpty()
            && EnvironmentVaultCodec.extractHttpsOrigin("https://user:pass@github.com/").isEmpty());
    check("isStrictAutofillMatch enforces HTTPS origin and matching non-empty domain",
        EnvironmentVaultCodec.isStrictAutofillMatch("github.com", "https://GitHub.com:443/login")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("github.com", "https://gist.github.com/login")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("www.github.com", "https://github.com/")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("github.com", "https://github.com:8443/")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("github.com", "http://github.com/login")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("", "https://github.com/login")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("github.com", "https://evilgithub.com/login"));
    check("vault entry preserves custom HTTPS port through storage and rejects mismatched authorities",
        "www.example.com:8443".equals(EnvironmentVaultCodec.savedAuthority("https://WWW.example.com:8443/page"))
            && EnvironmentVaultCodec.isStrictAutofillMatch("www.example.com:8443", "https://www.example.com:8443/page")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("www.example.com:8443", "https://www.example.com/")
            && !EnvironmentVaultCodec.isStrictAutofillMatch("example.com", "https://user@example.com/"));

    // 4. Honest live fingerprint report: Worker/WebRTC timeouts & errors produce WARN (never PASS),
    // and desktop custom resolution + deviceMemory mismatches produce FAIL.
    DeviceProfileCatalog.Profile win11 = DeviceProfileCatalog.resolve("win11-rtx-4060", "d".repeat(64), true);
    FingerprintLiveReport.Snapshot s = new FingerprintLiveReport.Snapshot();
    s.pageUrl = "https://example.com/";
    s.userAgent = win11.buildUserAgent("158.0.8127.18");
    s.platform = "Win32";
    s.uaChAvailable = true;
    s.uaChPlatform = "Windows";
    s.uaChPlatformVersion = win11.platformVersion;
    s.uaChArchitecture = "x86";
    s.uaChBitness = "64";
    s.uaChBrands = "Chromium 158, Google Chrome 158";
    s.timezone = "Asia/Tokyo";
    s.tzOffsetMinutes = -540;
    s.intlLocale = "ja-JP";
    s.language = "ja-JP";
    s.languages = "ja-JP, ja";
    s.webglContextAvailable = true;
    s.webglVendor = win11.webglVendor;
    s.webglRenderer = win11.webglRenderer;
    s.hardwareConcurrency = win11.hardwareConcurrency;
    s.deviceMemory = 4.0;
    s.maxTouchPoints = 0;
    s.devicePixelRatio = 1.0;
    s.pointerFine = true;
    s.hoverHover = true;
    s.screenWidth = 2560;
    s.screenHeight = 1440;
    s.colorDepth = 24;
    s.screenOrientation = "landscape-primary";
    s.toStringStealthOk = true;
    s.toStringSample = "function getParameter() { [native code] }";
    s.canvasState = "page-observed";
    s.offscreenCanvasState = "page-observed";
    s.audioState = "page-observed";
    s.clientRectsState = "page-observed";
    s.workerGuardChecked = true;
    s.workerGuardOk = false;
    s.workerGuardStatus = "timeout";
    s.webrtcMode = "proxy";
    s.webrtcIceProbed = true;
    s.webrtcIceStatus = "timeout";

    FingerprintLiveReport.Expected e = new FingerprintLiveReport.Expected();
    e.exitCountryCode = "JP";
    e.desktop = true;
    e.expectedPlatform = "Windows";
    e.expectedTimezone = "Asia/Tokyo";
    e.expectedLocale = "ja-JP";
    e.expectedCores = win11.hardwareConcurrency;
    e.expectedDeviceMemory = 4; // Custom 4 GB override
    e.webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    e.expectedWebglVendor = win11.webglVendor;
    e.expectedWebglRenderer = win11.webglRenderer;
    e.expectedScreenWidth = 2560; // Custom 2560x1440 override
    e.expectedScreenHeight = 1440;
    e.webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;

    FingerprintLiveReport.Report timeoutRep = FingerprintLiveReport.evaluate(s, e);
    check("Worker timeout and WebRTC timeout report honest WARN (not PASS), while custom 4GB & 2560x1440 PASS",
        timeoutRep.failCount == 0 && timeoutRep.warnCount == 2 && timeoutRep.score < 100
            && timeoutRep.items.stream().anyMatch(i -> "worker".equals(i.id) && FingerprintLiveReport.WARN.equals(i.verdict))
            && timeoutRep.items.stream().anyMatch(i -> "webrtc".equals(i.id) && FingerprintLiveReport.WARN.equals(i.verdict))
            && timeoutRep.items.stream().anyMatch(i -> "memory".equals(i.id) && FingerprintLiveReport.PASS.equals(i.verdict))
            && timeoutRep.items.stream().anyMatch(i -> "screen".equals(i.id) && FingerprintLiveReport.PASS.equals(i.verdict)));

    // Verify probe-error on both also produces WARN
    s.workerGuardStatus = "probe-error";
    s.webrtcIceStatus = "probe-error";
    FingerprintLiveReport.Report errRep = FingerprintLiveReport.evaluate(s, e);
    check("Worker and WebRTC probe-error report WARN instead of false-clean PASS",
        errRep.warnCount == 2
            && errRep.items.stream().anyMatch(i -> "worker".equals(i.id) && FingerprintLiveReport.WARN.equals(i.verdict))
            && errRep.items.stream().anyMatch(i -> "webrtc".equals(i.id) && FingerprintLiveReport.WARN.equals(i.verdict)));

    // Verify custom desktop resolution mismatch and custom deviceMemory mismatch FAIL
    s.screenWidth = 1920;
    s.screenHeight = 1080;
    s.deviceMemory = 8.0;
    FingerprintLiveReport.Report mismatchRep = FingerprintLiveReport.evaluate(s, e);
    check("desktop custom resolution and custom deviceMemory mismatches fail verification",
        mismatchRep.items.stream().anyMatch(i -> "screen".equals(i.id) && FingerprintLiveReport.FAIL.equals(i.verdict))
            && mismatchRep.items.stream().anyMatch(i -> "memory".equals(i.id) && FingerprintLiveReport.FAIL.equals(i.verdict)));
  }

  private static void testTabThumbnailPolicy() {
    // 1. CDP Page.captureScreenshot base64 extraction (direct, wrapped result, escaped slashes, error/empty)
    check("extractCdpScreenshotBase64 parses direct and wrapped CDP JSON responses cleanly",
        "/9j/4AAQ+abc==".equals(TabThumbnailPolicy.extractCdpScreenshotBase64("{\"data\":\"\\/9j\\/4AAQ+abc==\"}"))
            && "iVBORw0KGgo=".equals(TabThumbnailPolicy.extractCdpScreenshotBase64("{\"id\":1,\"result\":{\"data\":\"iVBORw0KGgo=\\n\"}}"))
            && TabThumbnailPolicy.extractCdpScreenshotBase64("{\"error\":{\"code\":-32000,\"message\":\"fail\"}}").isEmpty()
            && TabThumbnailPolicy.extractCdpScreenshotBase64("").isEmpty()
            && TabThumbnailPolicy.extractCdpScreenshotBase64(null).isEmpty());

    // 2. Sample size, full-width portrait geometry & zero-horizontal-crop projection scale
    check("computeDecodeSampleSize scales down large portrait & landscape viewports by power of 2 without oversampling",
        TabThumbnailPolicy.computeDecodeSampleSize(1440, 2880, 480, 768) == 2
            && TabThumbnailPolicy.computeDecodeSampleSize(2560, 1440, 480, 768) == 4
            && TabThumbnailPolicy.computeDecodeSampleSize(480, 768, 480, 768) == 1);
    check("computeTopCropHeight preserves tall portrait viewport up to 5:8 and keeps full landscape height",
        TabThumbnailPolicy.computeTopCropHeight(1080, 2200, 480, 768) == 1728
            && TabThumbnailPolicy.computeTopCropHeight(1080, 1400, 480, 768) == 1400
            && TabThumbnailPolicy.computeTopCropHeight(1920, 1080, 480, 768) == 1080);
    int[] gPortrait = TabThumbnailPolicy.computeThumbnailGeometry(1080, 1920);
    int[] gShortPortrait = TabThumbnailPolicy.computeThumbnailGeometry(1080, 1400);
    int[] gLandscape = TabThumbnailPolicy.computeThumbnailGeometry(2100, 900);
    check("computeThumbnailGeometry preserves 100% width and natural aspect ratio without stretching",
        gPortrait[0] == 1728 && gPortrait[1] == 480 && gPortrait[2] == 768
            && gShortPortrait[0] == 1400 && gShortPortrait[1] == 480 && gShortPortrait[2] == 622
            && gLandscape[0] == 900 && gLandscape[1] == 480 && gLandscape[2] == 206);
    check("computeTopWidthFitScale projects 100% of thumbnail width into card preview with zero left/right crop",
        Math.abs(TabThumbnailPolicy.computeTopWidthFitScale(540, 480) - 1.125f) < 0.0001f
            && Math.abs(TabThumbnailPolicy.computeTopWidthFitScale(0, 480) - 1.0f) < 0.0001f);

    // 3. Blank-frame rejection vs real webpage contrast
    int[] allBlack = new int[30];
    int[] allWhite = new int[30];
    Arrays.fill(allWhite, 0xffffffff);
    int[] realLightPage = new int[30];
    Arrays.fill(realLightPage, 0xfff8f9fa);
    realLightPage[4] = 0xff111827;
    realLightPage[12] = 0xff0067d8;
    int[] realDarkPage = new int[30];
    Arrays.fill(realDarkPage, 0xff12151c);
    realDarkPage[7] = 0xffe5e7eb;
    realDarkPage[19] = 0xff60a5fa;
    check("hasMeaningfulVisualContent rejects blank solid frames and accepts light/dark pages",
        !TabThumbnailPolicy.hasMeaningfulVisualContent(allBlack)
            && !TabThumbnailPolicy.hasMeaningfulVisualContent(allWhite)
            && TabThumbnailPolicy.hasMeaningfulVisualContent(realLightPage)
            && TabThumbnailPolicy.hasMeaningfulVisualContent(realDarkPage));

    // 4. Environment-isolated cache filename & origin binding
    String f1 = TabThumbnailPolicy.cacheFileName("env-a", 1, "https://chatgpt.com/c/123#msg-1");
    String f2 = TabThumbnailPolicy.cacheFileName("env-a", 1, "https://chatgpt.com/c/123#msg-2");
    String f3 = TabThumbnailPolicy.cacheFileName("env-a", 2, "https://chatgpt.com/c/123");
    String f4 = TabThumbnailPolicy.cacheFileName("env-b", 1, "https://chatgpt.com/c/123");
    check("cacheFileName strips hash fragment, isolates by environmentId & generation, and rejects non-HTTP",
        !f1.isEmpty() && f1.equals(f2) && !f1.equals(f3) && !f1.equals(f4)
            && f1.startsWith("thumb_") && f1.endsWith(".jpg")
            && TabThumbnailPolicy.cacheFileName("env-a", 1, "about:blank").isEmpty()
            && TabThumbnailPolicy.cacheFileName("", 1, "https://chatgpt.com/").isEmpty());
    check("acceptsCapturedUrl allows same-origin SPA navigation and rejects cross-origin stale captures",
        TabThumbnailPolicy.acceptsCapturedUrl("https://chatgpt.com/c/new", "https://chatgpt.com/c/old")
            && !TabThumbnailPolicy.acceptsCapturedUrl("https://antigravity.google.com/", "https://chatgpt.com/"));

    // 5. Per-tab & real-UUID URL hash isolation, legacy v1/v2 purge, and cross-origin/PixelCopy capture safety gates
    String realUuid = "c856863d-0c8c-48b3-a7b3-75de3c48262b";
    String uuidSiteA = TabThumbnailPolicy.cacheFileName(realUuid, 1, "https://antigravity.google.com/");
    String uuidSiteB = TabThumbnailPolicy.cacheFileName(realUuid, 1, "https://fzu503.com/");
    String uuidGen2 = TabThumbnailPolicy.cacheFileName(realUuid, 2, "https://antigravity.google.com/");
    check("cacheFileName uses true SHA-256 digest so long UUID environments never collide across URLs or generations",
        uuidSiteA.startsWith(TabThumbnailPolicy.CACHE_FILE_PREFIX)
            && !uuidSiteA.equals(uuidSiteB)
            && !uuidSiteA.equals(uuidGen2)
            && !uuidSiteB.equals(uuidGen2));
    String tab1File = TabThumbnailPolicy.cacheFileName(realUuid, 1, "tab-1", "https://antigravity.google.com/");
    String tab2File = TabThumbnailPolicy.cacheFileName(realUuid, 1, "tab-2", "https://antigravity.google.com/");
    check("per-tab cacheFileName isolates distinct tabs sharing the same URL under v3 prefix",
        tab1File.startsWith(TabThumbnailPolicy.CACHE_FILE_PREFIX)
            && tab2File.startsWith(TabThumbnailPolicy.CACHE_FILE_PREFIX)
            && !tab1File.equals(tab2File)
            && !tab1File.equals(uuidSiteA)
            && !tab1File.equals(f1));
    check("isLegacyCacheFile flags pre-v3 thumbnail files for upgrade purge while keeping v3 files",
        TabThumbnailPolicy.isLegacyCacheFile("thumb_0123456789abcdef01234567.jpg")
            && !TabThumbnailPolicy.isLegacyCacheFile(tab1File)
            && !TabThumbnailPolicy.isLegacyCacheFile("notes.txt"));
    check("canCaptureLiveSurface blocks uncommitted, failed, blank, and cross-origin live-URL mismatches",
        !TabThumbnailPolicy.canCaptureLiveSurface("https://antigravity.google.com/", "https://fzu503.com/", true, false)
            && !TabThumbnailPolicy.canCaptureLiveSurface("https://antigravity.google.com/", "about:blank", true, false)
            && !TabThumbnailPolicy.canCaptureLiveSurface("https://antigravity.google.com/", "https://antigravity.google.com/", false, false)
            && !TabThumbnailPolicy.canCaptureLiveSurface("https://antigravity.google.com/", "https://antigravity.google.com/", true, true)
            && TabThumbnailPolicy.canCaptureLiveSurface("https://antigravity.google.com/app", "https://antigravity.google.com/", true, false));
    check("matchesTabThumbnailUrl blocks rendering a previous site's thumbnail on a cross-origin tab",
        !TabThumbnailPolicy.matchesTabThumbnailUrl("https://antigravity.google.com/", "https://fzu503.com/")
            && !TabThumbnailPolicy.matchesTabThumbnailUrl("https://antigravity.google.com/", "")
            && TabThumbnailPolicy.matchesTabThumbnailUrl("https://fzu503.com/control", "https://fzu503.com/"));
    check("canUseWindowPixelCopy requires settled, visible, committed, non-loading active tab without overlay",
        !TabThumbnailPolicy.canUseWindowPixelCopy(false, true, false, false, true, false, false, true, 1000L)
            && !TabThumbnailPolicy.canUseWindowPixelCopy(true, true, false, true, true, false, false, true, 1000L)
            && !TabThumbnailPolicy.canUseWindowPixelCopy(true, true, false, false, false, false, false, true, 1000L)
            && !TabThumbnailPolicy.canUseWindowPixelCopy(true, true, false, false, true, true, false, true, 1000L)
            && !TabThumbnailPolicy.canUseWindowPixelCopy(true, true, false, false, true, false, false, true, 200L)
            && !TabThumbnailPolicy.canUseWindowPixelCopy(true, true, true, false, true, false, false, true, 1000L)
            && TabThumbnailPolicy.canUseWindowPixelCopy(true, true, false, false, true, false, false, true, 500L));
    check("canUseSurfaceViewCapture strictly rejects hidden/background, loading, paused, or failed tabs",
        !TabThumbnailPolicy.canUseSurfaceViewCapture(false, true, false, false, true)
            && !TabThumbnailPolicy.canUseSurfaceViewCapture(true, false, false, false, true)
            && !TabThumbnailPolicy.canUseSurfaceViewCapture(true, true, true, false, true)
            && !TabThumbnailPolicy.canUseSurfaceViewCapture(true, true, false, true, true)
            && !TabThumbnailPolicy.canUseSurfaceViewCapture(true, true, false, false, false)
            && TabThumbnailPolicy.canUseSurfaceViewCapture(true, true, false, false, true));
  }

  private static void testNetworkRoutePolicy() {
    // 1. Accepts both plaintext HTTP (including IPv4/IPv6 + custom port) and HTTPS subscription URLs
    String httpIpSub = "http://203.0.113.48:18080/sub/demo-token-abcdef/tokyo-nodes.yaml";
    String httpsSub = "https://sub.example.com/api/v1/client/subscribe?token=abc%2F123&flag=clash";
    String httpIpv6Sub = "http://[2001:db8::10]:8443/sub/nodes.yaml";
    String upperHttp = "  HTTP://203.0.113.48:18080/sub/CaseSensitiveToken/tokyo-nodes.yaml  ";
    check("accepts HTTP IP:port YAML subscription URL",
        NetworkRoutePolicy.isValidSubscriptionUrl(httpIpSub)
            && httpIpSub.equals(NetworkRoutePolicy.normalizeSubscriptionUrl(httpIpSub))
            && NetworkRoutePolicy.isSubscriptionUrlCandidate(httpIpSub));
    check("accepts HTTPS query subscription URL and IPv6 HTTP URL",
        NetworkRoutePolicy.isValidSubscriptionUrl(httpsSub)
            && NetworkRoutePolicy.isValidSubscriptionUrl(httpIpv6Sub)
            && NetworkRoutePolicy.isValidSubscriptionUrl("https://localhost/"));
    check("normalizes uppercase scheme without altering case-sensitive path token",
        "http://203.0.113.48:18080/sub/CaseSensitiveToken/tokyo-nodes.yaml"
            .equals(NetworkRoutePolicy.normalizeSubscriptionUrl(upperHttp)));
    check("derives friendly subscription name from YAML filename or host",
        "tokyo-nodes".equals(NetworkRoutePolicy.defaultSubscriptionName(httpIpSub))
            && "sub.example.com".equals(NetworkRoutePolicy.defaultSubscriptionName(httpsSub))
            && "203.0.113.48".equals(NetworkRoutePolicy.defaultSubscriptionName(
                "http://203.0.113.48:18080/sub/0123456789abcdef0123456789abcdef.yaml")));

    // 2. Strictly rejects non-HTTP(S) schemes, userinfo, invalid ports, whitespace/control chars, empty host
    String[] badUrls = {
        null, "", "   ",
        "ftp://203.0.113.48/sub.yaml",
        "file:///etc/hosts",
        "pocketnet:12345678-1234-1234-1234-1234567890ab",
        "http://user:pass@203.0.113.48:18080/sub.yaml",
        "https://user@sub.example.com/sub.yaml",
        "http://203.0.113.48:0/sub.yaml",
        "http://203.0.113.48:65536/sub.yaml",
        "http://203.0.113.48:/sub.yaml",
        "http://203.0.113.48:abc/sub.yaml",
        "http:///sub/tokyo-nodes.yaml",
        "http://203.0.113.48:18080/sub/tokyo-nodes.yaml\nextra",
        "http://203.0.113.48:18080/sub/with space.yaml"
    };
    boolean allBadRejected = true;
    for (String bad : badUrls) {
      if (NetworkRoutePolicy.isValidSubscriptionUrl(bad)) {
        allBadRejected = false;
        break;
      }
    }
    check("rejects non-HTTP(S), embedded credentials, bad ports, empty host, and control/whitespace chars",
        allBadRejected && !NetworkRoutePolicy.isSubscriptionUrlCandidate("{\"format\":\"pocketchat-network\"}"));

    // 3. Entry-only mode vs fixed-exit IP pinning policy
    check("identifies entry-only mode and preserves fixed-exit pinning for manual/subscription/legacy",
        NetworkRoutePolicy.isEntryOnlyExit(NetworkRoutePolicy.EXIT_SOURCE_NONE)
            && !NetworkRoutePolicy.requiresFixedExitPinning(NetworkRoutePolicy.EXIT_SOURCE_NONE)
            && NetworkRoutePolicy.requiresFixedExitPinning(NetworkRoutePolicy.EXIT_SOURCE_MANUAL)
            && NetworkRoutePolicy.requiresFixedExitPinning(NetworkRoutePolicy.EXIT_SOURCE_SUBSCRIPTION)
            && NetworkRoutePolicy.requiresFixedExitPinning(""));
    check("entry-only mode allows exit IP changes across entry switches without false ExitMismatch",
        !NetworkRoutePolicy.shouldRejectExitIpChange(
            NetworkRoutePolicy.EXIT_SOURCE_NONE, "fp-1", "fp-1", "203.0.113.1", "198.51.100.2"));
    check("manual, subscription, and legacy fixed-exit modes still strictly block unexpected IP changes",
        NetworkRoutePolicy.shouldRejectExitIpChange(
            NetworkRoutePolicy.EXIT_SOURCE_MANUAL, "fp-1", "fp-1", "203.0.113.1", "198.51.100.2")
            && NetworkRoutePolicy.shouldRejectExitIpChange(
                NetworkRoutePolicy.EXIT_SOURCE_SUBSCRIPTION, "fp-1", "fp-1", "203.0.113.1", "198.51.100.2")
            && NetworkRoutePolicy.shouldRejectExitIpChange(
                "", "fp-1", "fp-1", "203.0.113.1", "198.51.100.2")
            && !NetworkRoutePolicy.shouldRejectExitIpChange(
                NetworkRoutePolicy.EXIT_SOURCE_MANUAL, "fp-1", "fp-1", "203.0.113.1", "203.0.113.1")
            && !NetworkRoutePolicy.shouldRejectExitIpChange(
                NetworkRoutePolicy.EXIT_SOURCE_MANUAL, "fp-old", "fp-new", "203.0.113.1", "198.51.100.2"));

    // 4. Deterministic non-empty entry-only fingerprint scoped by subscription identity
    String fpA1 = NetworkRoutePolicy.entryOnlyExitIdentity(httpIpSub, "sub-id-a");
    String fpA2 = NetworkRoutePolicy.entryOnlyExitIdentity("https://other.example/sub", "sub-id-a");
    String fpB = NetworkRoutePolicy.entryOnlyExitIdentity(httpIpSub, "sub-id-b");
    String fpUrlOnly = NetworkRoutePolicy.entryOnlyExitIdentity(httpIpSub, "");
    check("entryOnlyExitIdentity produces stable 64-hex SHA-256 isolated per subscription",
        fpA1.matches("[0-9a-f]{64}")
            && fpA1.equals(fpA2)
            && !fpA1.equals(fpB)
            && !fpA1.equals(fpUrlOnly));

    // 5. Edge noise (BOM/ZWSP/NBSP/full-width space), angle wrappers, and clipboard extraction
    String noisyUrl = "\uFEFF\u200B\u00A0<" + httpIpSub + ">\u3000\u200B";
    check("strips BOM/ZWSP/NBSP/full-width spaces and angle brackets from subscription URLs",
        httpIpSub.equals(NetworkRoutePolicy.normalizeSubscriptionUrl(noisyUrl))
            && NetworkRoutePolicy.isSubscriptionUrlCandidate(noisyUrl));
    String chatCopy = "日本节点订阅：\n" + httpIpSub + "（有效期至明年）";
    check("extracts single unambiguous subscription URL from pasted chat/panel text",
        httpIpSub.equals(NetworkRoutePolicy.extractSingleSubscriptionUrl(chatCopy)));
    String multiUrls = "备用1：" + httpIpSub + "\n备用2：" + httpsSub;
    check("rejects ambiguous multi-URL text and JSON bundles in clipboard extractor",
        NetworkRoutePolicy.extractSingleSubscriptionUrl(multiUrls).isEmpty()
            && NetworkRoutePolicy.extractSingleSubscriptionUrl("{\"format\":\"pocketchat-network\",\"url\":\"" + httpIpSub + "\"}").isEmpty());
    check("still rejects zero-width invisible characters embedded inside URL body",
        !NetworkRoutePolicy.isValidSubscriptionUrl("http://203.0.113.48:18080/sub/\u200Bnodes.yaml"));
  }

  private static void testSubscriptionDeadlineAndCancellation() {
    java.net.ProxySelector previous = java.net.ProxySelector.getDefault();
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger selections = new AtomicInteger();
    try {
      testStalledSubscription(false);
      testStalledSubscription(true);
      java.net.ProxySelector.setDefault(new java.net.ProxySelector() {
        @Override public List<java.net.Proxy> select(java.net.URI uri) {
          int attempt = selections.incrementAndGet();
          if (attempt == 1) {
            // Simulate a platform resolver/PAC call that ignores interruption.
            while (true) {
              try {
                release.await(5, TimeUnit.SECONDS);
                break;
              } catch (InterruptedException ignored) {}
            }
          }
          if (attempt == 3) throw new OutOfMemoryError(uri.toString());
          throw new NoClassDefFoundError(uri.toString());
        }
        @Override public void connectFailed(java.net.URI uri, java.net.SocketAddress sa,
            java.io.IOException failed) {}
      });
      String synthetic = "http://127.0.0.1:18080/sub/synthetic.yaml";
      for (String label : Arrays.asList("总超时", "组件不可用", "内存不足")) {
        long start = System.nanoTime();
        try {
          SubscriptionFetchPolicy.fetch(synthetic, 2000, 2000, 65536, 500);
          throw new AssertionError("unexpected proxy success");
        } catch (SubscriptionFetchPolicy.FetchException safe) {
          check("blocked proxy does not stall this or later downloads: " + label,
              safe.getMessage().contains(label)
                  && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 2500);
          check("download failure is safe even in a stack trace: " + label,
              !safe.getMessage().contains("127.0.0.1") && !safe.getMessage().contains("synthetic")
                  && safe.getCause() == null && safe.getSuppressed().length == 0);
        }
      }
      check("no proxy fallback on deadline or Error", selections.get() == 3);
    } catch (Exception fatal) {
      throw new AssertionError("subscription deadline test failed", fatal);
    } finally {
      release.countDown();
      java.net.ProxySelector.setDefault(previous);
    }
  }

  private static void testStalledSubscription(boolean interrupt) throws Exception {
    CountDownLatch closed = new CountDownLatch(1);
    CountDownLatch started = new CountDownLatch(1);
    AtomicReference<String> outcome = new AtomicReference<>("");
    try (java.net.ServerSocket server = new java.net.ServerSocket(0, 1,
        java.net.InetAddress.getByName("127.0.0.1"))) {
      Thread writer = new Thread(() -> {
        try (java.net.Socket peer = server.accept()) {
          java.io.BufferedReader input = new java.io.BufferedReader(
              new java.io.InputStreamReader(peer.getInputStream(), java.nio.charset.StandardCharsets.US_ASCII));
          while (!input.readLine().isEmpty()) {}
          java.io.OutputStream out = peer.getOutputStream();
          String headers = "HTTP/1.0 200 OK\r\nConnection: close\r\n"
              + (interrupt ? "Content-Encoding: gzip\r\n" : "") + "\r\n";
          out.write(headers.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
          out.write(interrupt ? 0x1f : 'a');
          out.flush();
          started.countDown();
          peer.setSoTimeout(40);
          for (int i = 0; i < 100; i++) {
            try {
              if (input.read() == -1) {
                closed.countDown();
                return;
              }
            } catch (java.net.SocketTimeoutException tick) {
              // A trickle defeats readTimeout. The other case stalls in the gzip header.
              if (!interrupt) {
                out.write('a');
                out.flush();
              }
            }
          }
        } catch (java.net.SocketException peerClosed) {
          closed.countDown();
        } catch (java.io.IOException failed) {
          outcome.set("server failed");
        }
      }, "subscription-stall-server");
      writer.setDaemon(true);
      writer.start();
      Thread caller = new Thread(() -> {
        try {
          SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + server.getLocalPort() + "/slow",
              3000, 5000, 65536, interrupt ? 10000 : 600);
        } catch (java.io.IOException error) {
          if (Thread.currentThread().isInterrupted() == interrupt) outcome.set(error.getMessage());
        }
      }, "subscription-stall-caller");
      caller.setDaemon(true);
      caller.start();
      check("stalled response began", started.await(2, TimeUnit.SECONDS));
      if (interrupt) caller.interrupt();
      caller.join(2000);
      check("caller is released and interrupt state preserved",
          !caller.isAlive() && outcome.get().contains(interrupt ? "取消" : "总超时"));
      check("active socket closed before read timeout", closed.await(2, TimeUnit.SECONDS));
    }
  }

  private static void testSubscriptionFetchAndDiagnostics() {
    // 1. Local loopback HTTP/1.0 server (matching Python BaseHTTP style) + User-Agent: mihomo check
    final String path = "/sub/0123456789abcdef0123456789abcdef/demo.yaml";
    StringBuilder fixture = new StringBuilder("proxies:\n");
    for (int i = 1; i <= 2; i++) {
      fixture.append("  - {name: 合成甲").append(i)
          .append(", type: hysteria2, server: 203.0.113.48, port: 18080, password: demo}\n")
          .append("  - {name: 合成乙").append(i)
          .append(", type: vless, server: 203.0.113.48, port: 18080, tls: true,")
          .append(" uuid: 00000000-0000-4000-8000-00000000000").append(i)
          .append(", reality-opts: {public-key: synthetic, short-id: '0000'}}\n");
    }
    fixture.append("# ");
    final String yamlPayload = fixture + "x".repeat(5120 - fixture.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    final String[] seenUa = {""};
    try (java.net.ServerSocket server = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))) {
      int port = server.getLocalPort();
      Thread t = new Thread(() -> {
        for (int reqIdx = 0; reqIdx < 7; reqIdx++) {
          try (java.net.Socket s = server.accept()) {
            java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(s.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String reqLine = br.readLine();
            String line;
            String ua = "";
            while ((line = br.readLine()) != null && !line.isEmpty()) {
              if (line.toLowerCase(Locale.ROOT).startsWith("user-agent:")) {
                ua = line.substring("user-agent:".length()).trim();
              }
            }
            java.io.OutputStream out = s.getOutputStream();
            if (reqLine != null && reqLine.startsWith("GET " + path + " ")) {
              seenUa[0] = ua;
              byte[] body = yamlPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
              String hdr = "HTTP/1.0 200 OK\r\nServer: BaseHTTP/0.6\r\nContent-Type: text/yaml; charset=utf-8\r\nContent-Length: "
                  + body.length + "\r\n\r\n";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
              out.write(body);
            } else if (reqLine != null && reqLine.startsWith("GET /gzip.yaml ")) {
              java.io.ByteArrayOutputStream gz = new java.io.ByteArrayOutputStream();
              try (java.util.zip.GZIPOutputStream gzos = new java.util.zip.GZIPOutputStream(gz)) {
                gzos.write(yamlPayload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
              }
              byte[] body = gz.toByteArray();
              String hdr = "HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: "
                  + body.length + "\r\nConnection: close\r\n\r\n";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
              out.write(body);
            } else if (reqLine != null && reqLine.startsWith("GET /redirect ")) {
              String hdr = "HTTP/1.1 302 Found\r\nLocation: " + path + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            } else if (reqLine != null && reqLine.startsWith("GET /forbidden ")) {
              String hdr = "HTTP/1.1 403 Forbidden\r\nContent-Length: 9\r\nConnection: close\r\n\r\nForbidden";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            } else if (reqLine != null && reqLine.startsWith("GET /html ")) {
              byte[] body = "<!DOCTYPE html><html><body>Access Denied</body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
              String hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: "
                  + body.length + "\r\nConnection: close\r\n\r\n";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
              out.write(body);
            } else {
              String hdr = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";
              out.write(hdr.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            }
            out.flush();
          } catch (Exception ignored) {
            break;
          }
        }
      }, "sub-fetch-test-server");
      t.setDaemon(true);
      t.start();

      String subscription = NetworkRoutePolicy.extractSingleSubscriptionUrl("订阅地址：http://127.0.0.1:" + port + path);
      byte[] fetched10 = SubscriptionFetchPolicy.fetch(subscription, 3000, 3000, 65536);
      check("5 KiB UTF-8 subscription keeps the original path", fetched10.length == 5120 && subscription.endsWith(path));
      check("fetches HTTP/1.0 YAML with mihomo User-Agent intact",
          yamlPayload.equals(new String(fetched10, java.nio.charset.StandardCharsets.UTF_8))
              && "mihomo".equals(seenUa[0]));

      byte[] fetchedGz = SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + port + "/gzip.yaml", 3000, 3000, 65536);
      check("transparently inflates gzip-encoded subscription responses",
          yamlPayload.equals(new String(fetchedGz, java.nio.charset.StandardCharsets.UTF_8)));

      byte[] fetchedRedir = SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + port + "/redirect", 3000, 3000, 65536);
      check("follows relative HTTP redirect to final YAML payload",
          yamlPayload.equals(new String(fetchedRedir, java.nio.charset.StandardCharsets.UTF_8)));

      String err403 = "";
      try { SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + port + "/forbidden", 3000, 3000, 65536); }
      catch (java.io.IOException e) { err403 = e.getMessage(); }
      check("surfaces clean HTTP 403 status without leaking URL or IP",
          err403.contains("HTTP 403") && !err403.contains("127.0.0.1") && !err403.contains("forbidden"));

      String errHtml = "";
      try { SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + port + "/html", 3000, 3000, 65536); }
      catch (java.io.IOException e) { errHtml = e.getMessage(); }
      check("detects HTML error pages masquerading as 200 OK",
          errHtml.contains("HTML") && !errHtml.contains("127.0.0.1"));

      String errEmpty = "";
      try { SubscriptionFetchPolicy.fetch("http://127.0.0.1:" + port + "/empty", 3000, 3000, 65536); }
      catch (java.io.IOException e) { errEmpty = e.getMessage(); }
      check("rejects empty subscription response with actionable message",
          errEmpty.contains("为空"));
    } catch (Exception fatal) {
      throw new AssertionError("Local subscription fetch test failed", fatal);
    }

    // 2. Redirect security policy: allows HTTP->HTTPS upgrade, blocks HTTPS->HTTP downgrade & non-HTTP schemes
    check("redirect resolver allows HTTP->HTTPS upgrade and blocks HTTPS->HTTP downgrade",
        "https://sub.example.com/v2.yaml".equals(
            SubscriptionFetchPolicy.resolveRedirectTarget("http://sub.example.com/v1.yaml", "https://sub.example.com/v2.yaml", false))
            && SubscriptionFetchPolicy.resolveRedirectTarget("https://sub.example.com/v1.yaml", "http://sub.example.com/v2.yaml", true).isEmpty()
            && SubscriptionFetchPolicy.resolveRedirectTarget("http://sub.example.com/v1.yaml", "file:///etc/passwd", false).isEmpty());

    // 3. Mihomo provider error classifier & catalog error sanitizer never leak URLs or secrets
    String secretRaw = "proxy 0 error: https://secret-token@203.0.113.48:18080/sub file must have a `proxies` field";
    String classified = SubscriptionFetchPolicy.classifyProviderError(secretRaw);
    check("Mihomo provider error classifier gives actionable proxies guidance without leaking secrets",
        classified.contains("proxies") && !classified.contains("secret-token") && !classified.contains("203.0.113.48"));

    String catHttp = NetworkSubscriptionCatalogPolicy.error("订阅服务器返回 HTTP 404，secret=xyz");
    String catNew = NetworkSubscriptionCatalogPolicy.displayError(catHttp, false);
    String catKept = NetworkSubscriptionCatalogPolicy.displayError(catHttp, true);
    check("catalog policy classifies HTTP/HTML/connect errors cleanly and hides kept-nodes suffix for brand-new sources",
        catHttp.contains("HTTP 404") && !catHttp.contains("secret")
            && !catNew.contains("已保留上次可用节点") && catKept.contains("已保留上次可用节点")
            && NetworkSubscriptionCatalogPolicy.error("https://private.invalid/sub 无法连接订阅服务器").contains("无法连接订阅服务器")
            && !NetworkSubscriptionCatalogPolicy.error("https://private.invalid/sub 无法连接订阅服务器").contains("private"));
  }
}
