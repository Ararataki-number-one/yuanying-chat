package local.pocketchat;

import java.util.*;

/** Pure-Java policy for exit-geo timezone/locale alignment, deterministic hardware/WebGL profiles, and consistency auditing. */
final class FingerprintEnvironmentPolicy {
  private FingerprintEnvironmentPolicy() {}

  static final String MODE_AUTO = "auto";
  static final String MODE_SYSTEM = "system";

  static final String WEBGL_REALISTIC = "realistic";
  static final String WEBGL_HIDE = "hide";
  static final String WEBGL_OFF = "off";

  static final String WEBRTC_PROXY = "proxy";
  static final String WEBRTC_BLOCK = "block";

  static final class LocaleProfile {
    final String countryCode;
    final String timezone;
    final String locale;
    final String acceptLanguages;
    final String displayLabel;

    LocaleProfile(String countryCode, String timezone, String locale, String acceptLanguages, String displayLabel) {
      this.countryCode = countryCode;
      this.timezone = timezone;
      this.locale = locale;
      this.acceptLanguages = acceptLanguages;
      this.displayLabel = displayLabel;
    }
  }

  static final class WebGlProfile {
    final String vendor;
    final String renderer;

    WebGlProfile(String vendor, String renderer) {
      this.vendor = vendor;
      this.renderer = renderer;
    }
  }

  static final class AuditIssue {
    final String severity; // "warn" or "info"
    final String title;
    final String detail;

    AuditIssue(String severity, String title, String detail) {
      this.severity = severity;
      this.title = title;
      this.detail = detail;
    }
  }

  static final class AuditReport {
    final int score;
    final String grade;
    final boolean aligned;
    final boolean needsExitAlignment;
    final String summary;
    final List<AuditIssue> issues;

    AuditReport(int score, String grade, boolean aligned, boolean needsExitAlignment, String summary, List<AuditIssue> issues) {
      this.score = score;
      this.grade = grade;
      this.aligned = aligned;
      this.needsExitAlignment = needsExitAlignment;
      this.summary = summary;
      this.issues = Collections.unmodifiableList(issues);
    }
  }

  private static final Map<String, LocaleProfile> COUNTRY_DEFAULTS = buildCountryDefaults();
  private static final Map<String, String> LOCALE_ACCEPT_HEADERS = buildLocaleHeaders();
  private static final Set<String> VALID_TIMEZONES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(TimeZone.getAvailableIDs())));

  private static final WebGlProfile[] MOBILE_WEBGL_PROFILES = {
      new WebGlProfile("Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
      new WebGlProfile("Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)"),
      new WebGlProfile("Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 730, OpenGL ES 3.2)"),
      new WebGlProfile("Google Inc. (ARM)", "ANGLE (ARM, Immortalis-G720, OpenGL ES 3.2)"),
      new WebGlProfile("Google Inc. (ARM)", "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)"),
      new WebGlProfile("Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 660, OpenGL ES 3.2)")
  };

  private static final WebGlProfile[] DESKTOP_WEBGL_PROFILES = {
      new WebGlProfile("Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) UHD Graphics 770 (ADL-S GT1), OpenGL 4.6)"),
      new WebGlProfile("Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)"),
      new WebGlProfile("Google Inc. (AMD)", "ANGLE (AMD, AMD Radeon Graphics (radeonsi, navi31, LLVM 17.0.6), OpenGL 4.6)"),
      new WebGlProfile("Google Inc. (NVIDIA Corporation)", "ANGLE (NVIDIA Corporation, NVIDIA GeForce RTX 3060/PCIe/SSE2, OpenGL 4.6)"),
      new WebGlProfile("Google Inc. (NVIDIA Corporation)", "ANGLE (NVIDIA Corporation, NVIDIA GeForce RTX 4060/PCIe/SSE2, OpenGL 4.6)")
  };

  private static final int[] MOBILE_CORES = {4, 6, 8, 8};
  private static final int[] DESKTOP_CORES = {4, 8, 8, 12, 16};

  private static Map<String, LocaleProfile> buildCountryDefaults() {
    Map<String, LocaleProfile> m = new HashMap<>();
    add(m, "US", "America/Los_Angeles", "en-US", "en-US,en;q=0.9", "美国 · English (US)");
    add(m, "CA", "America/Toronto", "en-CA", "en-CA,en;q=0.9,fr-CA;q=0.8", "加拿大 · English (CA)");
    add(m, "GB", "Europe/London", "en-GB", "en-GB,en;q=0.9", "英国 · English (UK)");
    add(m, "IE", "Europe/Dublin", "en-IE", "en-IE,en;q=0.9", "爱尔兰 · English (IE)");
    add(m, "AU", "Australia/Sydney", "en-AU", "en-AU,en;q=0.9", "澳大利亚 · English (AU)");
    add(m, "NZ", "Pacific/Auckland", "en-NZ", "en-NZ,en;q=0.9", "新西兰 · English (NZ)");
    add(m, "SG", "Asia/Singapore", "en-SG", "en-SG,en;q=0.9,zh-SG;q=0.8", "新加坡 · English (SG)");
    add(m, "JP", "Asia/Tokyo", "ja-JP", "ja-JP,ja;q=0.9,en-US;q=0.8,en;q=0.7", "日本 · 日本語");
    add(m, "KR", "Asia/Seoul", "ko-KR", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7", "韩国 · 한국어");
    add(m, "TW", "Asia/Taipei", "zh-TW", "zh-TW,zh;q=0.9,en-US;q=0.8,en;q=0.7", "台湾 · 繁體中文");
    add(m, "HK", "Asia/Hong_Kong", "zh-HK", "zh-HK,zh-TW;q=0.9,en-HK;q=0.8,en;q=0.7", "香港 · 繁體中文");
    add(m, "MO", "Asia/Macau", "zh-MO", "zh-MO,zh-HK;q=0.9,en;q=0.7", "澳门 · 繁體中文");
    add(m, "CN", "Asia/Shanghai", "zh-CN", "zh-CN,zh;q=0.9,en;q=0.8", "中国 · 简体中文");
    add(m, "DE", "Europe/Berlin", "de-DE", "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7", "德国 · Deutsch");
    add(m, "AT", "Europe/Vienna", "de-AT", "de-AT,de;q=0.9,en;q=0.7", "奥地利 · Deutsch");
    add(m, "CH", "Europe/Zurich", "de-CH", "de-CH,de;q=0.9,fr-CH;q=0.8,en;q=0.7", "瑞士 · Deutsch/Français");
    add(m, "FR", "Europe/Paris", "fr-FR", "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7", "法国 · Français");
    add(m, "NL", "Europe/Amsterdam", "nl-NL", "nl-NL,nl;q=0.9,en-US;q=0.8,en;q=0.7", "荷兰 · Nederlands");
    add(m, "BE", "Europe/Brussels", "nl-BE", "nl-BE,fr-BE;q=0.9,en;q=0.8", "比利时 · Nederlands/Français");
    add(m, "SE", "Europe/Stockholm", "sv-SE", "sv-SE,sv;q=0.9,en-US;q=0.8,en;q=0.7", "瑞典 · Svenska");
    add(m, "NO", "Europe/Oslo", "nb-NO", "nb-NO,nb;q=0.9,en;q=0.8", "挪威 · Norsk");
    add(m, "FI", "Europe/Helsinki", "fi-FI", "fi-FI,fi;q=0.9,en;q=0.8", "芬兰 · Suomi");
    add(m, "DK", "Europe/Copenhagen", "da-DK", "da-DK,da;q=0.9,en;q=0.8", "丹麦 · Dansk");
    add(m, "IT", "Europe/Rome", "it-IT", "it-IT,it;q=0.9,en;q=0.8", "意大利 · Italiano");
    add(m, "ES", "Europe/Madrid", "es-ES", "es-ES,es;q=0.9,en;q=0.8", "西班牙 · Español");
    add(m, "PT", "Europe/Lisbon", "pt-PT", "pt-PT,pt;q=0.9,en;q=0.8", "葡萄牙 · Português");
    add(m, "PL", "Europe/Warsaw", "pl-PL", "pl-PL,pl;q=0.9,en;q=0.8", "波兰 · Polski");
    add(m, "TR", "Europe/Istanbul", "tr-TR", "tr-TR,tr;q=0.9,en;q=0.8", "土耳其 · Türkçe");
    add(m, "AE", "Asia/Dubai", "en-AE", "en-AE,en;q=0.9,ar-AE;q=0.8", "阿联酋 · English/العربية");
    add(m, "IN", "Asia/Kolkata", "en-IN", "en-IN,en;q=0.9,hi-IN;q=0.7", "印度 · English (IN)");
    add(m, "MY", "Asia/Kuala_Lumpur", "ms-MY", "ms-MY,en-MY;q=0.9,zh-MY;q=0.8,en;q=0.7", "马来西亚 · Bahasa/English");
    add(m, "TH", "Asia/Bangkok", "th-TH", "th-TH,th;q=0.9,en;q=0.8", "泰国 · ไทย");
    add(m, "VN", "Asia/Ho_Chi_Minh", "vi-VN", "vi-VN,vi;q=0.9,en;q=0.8", "越南 · Tiếng Việt");
    add(m, "ID", "Asia/Jakarta", "id-ID", "id-ID,id;q=0.9,en;q=0.8", "印度尼西亚 · Bahasa Indonesia");
    add(m, "PH", "Asia/Manila", "en-PH", "en-PH,en;q=0.9", "菲律宾 · English (PH)");
    add(m, "BR", "America/Sao_Paulo", "pt-BR", "pt-BR,pt;q=0.9,en;q=0.8", "巴西 · Português (BR)");
    add(m, "MX", "America/Mexico_City", "es-MX", "es-MX,es;q=0.9,en;q=0.8", "墨西哥 · Español (MX)");
    add(m, "AR", "America/Argentina/Buenos_Aires", "es-AR", "es-AR,es;q=0.9,en;q=0.8", "阿根廷 · Español (AR)");
    add(m, "ZA", "Africa/Johannesburg", "en-ZA", "en-ZA,en;q=0.9", "南非 · English (ZA)");
    return Collections.unmodifiableMap(m);
  }

  private static void add(Map<String, LocaleProfile> m, String cc, String tz, String loc, String accept, String label) {
    m.put(cc, new LocaleProfile(cc, tz, loc, accept, label));
  }

  private static Map<String, String> buildLocaleHeaders() {
    Map<String, String> m = new HashMap<>();
    for (LocaleProfile p : COUNTRY_DEFAULTS.values()) {
      m.put(p.locale, p.acceptLanguages);
    }
    return Collections.unmodifiableMap(m);
  }

  static boolean isValidIanaTimezone(String tz) {
    if (tz == null) return false;
    String s = tz.trim();
    if (s.isEmpty() || s.length() > 64) return false;
    if (!s.matches("[A-Za-z_]+(?:/[A-Za-z0-9_+\\-]+){1,2}")) return false;
    return VALID_TIMEZONES.contains(s);
  }

  static boolean isValidLocaleTag(String locale) {
    if (locale == null) return false;
    String s = locale.trim();
    return s.matches("[a-z]{2,3}(?:-[A-Z]{2})?");
  }

  static boolean isValidTimezoneMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode) || isValidIanaTimezone(mode);
  }

  static boolean isValidLocaleMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode) || isValidLocaleTag(mode);
  }

  static boolean isValidHardwareMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode)
        || "4".equals(mode) || "6".equals(mode) || "8".equals(mode) || "12".equals(mode) || "16".equals(mode);
  }

  /** Resolves coherent timezone + locale + Accept-Language for an exit country code and optional GeoIP timezone. */
  static LocaleProfile resolveForExit(String countryCode, String geoTimezone) {
    String cc = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
    String cleanTz = isValidIanaTimezone(geoTimezone) ? geoTimezone.trim() : "";
    LocaleProfile base = COUNTRY_DEFAULTS.get(cc);
    if (base != null) {
      String tz = !cleanTz.isEmpty() ? cleanTz : base.timezone;
      return new LocaleProfile(cc, tz, base.locale, base.acceptLanguages, base.displayLabel);
    }
    if (!cleanTz.isEmpty() || cc.length() == 2) {
      String tz = !cleanTz.isEmpty() ? cleanTz : "America/Los_Angeles";
      return new LocaleProfile(cc, tz, "en-US", "en-US,en;q=0.9", cc.isEmpty() ? tz : cc + " · English");
    }
    return null;
  }

  /** Resolves effective timezone override ("" means keep system default). */
  static String resolveEffectiveTimezone(String timezoneMode, String exitCountryCode, String exitGeoTimezone) {
    if (timezoneMode == null || MODE_SYSTEM.equals(timezoneMode)) return "";
    if (MODE_AUTO.equals(timezoneMode)) {
      LocaleProfile p = resolveForExit(exitCountryCode, exitGeoTimezone);
      return p == null ? "" : p.timezone;
    }
    return isValidIanaTimezone(timezoneMode) ? timezoneMode.trim() : "";
  }

  /** Resolves effective BCP-47 locale override ("" means keep system default). */
  static String resolveEffectiveLocale(String localeMode, String exitCountryCode) {
    if (localeMode == null || MODE_SYSTEM.equals(localeMode)) return "";
    if (MODE_AUTO.equals(localeMode)) {
      LocaleProfile p = resolveForExit(exitCountryCode, null);
      return p == null ? "" : p.locale;
    }
    return isValidLocaleTag(localeMode) ? localeMode.trim() : "";
  }

  /** Converts a BCP-47 locale tag into a natural Chromium Accept-Language header value. */
  static String acceptLanguagesForLocale(String locale) {
    if (locale == null || locale.trim().isEmpty()) return "";
    String clean = locale.trim();
    String preset = LOCALE_ACCEPT_HEADERS.get(clean);
    if (preset != null) return preset;
    int dash = clean.indexOf('-');
    String base = dash > 0 ? clean.substring(0, dash) : clean;
    if ("en".equals(base)) return clean + ",en;q=0.9";
    return clean + "," + base + ";q=0.9,en-US;q=0.8,en;q=0.7";
  }

  /** Resolves effective hardwareConcurrency override (<= 0 means keep system default). */
  static int resolveHardwareConcurrency(String hardwareMode, String seed, boolean desktop) {
    if (hardwareMode == null || MODE_SYSTEM.equals(hardwareMode)) return 0;
    if (!MODE_AUTO.equals(hardwareMode)) {
      try {
        int explicit = Integer.parseInt(hardwareMode);
        if (explicit >= 2 && explicit <= 32) return explicit;
      } catch (NumberFormatException ignored) {}
      return 0;
    }
    int h = stableHash(seed, desktop ? "cores:desktop" : "cores:mobile");
    int[] pool = desktop ? DESKTOP_CORES : MOBILE_CORES;
    return pool[Math.floorMod(h, pool.length)];
  }

  /** Deterministically derives a realistic ANGLE WebGL vendor & renderer matching Mobile vs Desktop platform. */
  static WebGlProfile deriveWebGlProfile(String seed, boolean desktop) {
    int h = stableHash(seed, desktop ? "webgl:desktop" : "webgl:mobile");
    WebGlProfile[] pool = desktop ? DESKTOP_WEBGL_PROFILES : MOBILE_WEBGL_PROFILES;
    return pool[Math.floorMod(h, pool.length)];
  }

  /** Computes clean desktop DPR (1.0 or 2.0) instead of leaking mobile fractional density like 2.625 / 2.75. */
  static double desktopDeviceScaleFactor(String seed, float realDisplayDensity) {
    if (realDisplayDensity <= 1.25f) return 1.0;
    int h = stableHash(seed, "desktop:dpr");
    return (h & 1) == 0 ? 1.0 : 2.0;
  }

  /** Cross-checks exit IP geo against effective timezone, locale, platform consistency, and stealth coverage. */
  static AuditReport auditConsistency(
      String exitCountryCode,
      String exitGeoTimezone,
      String effectiveTimezone,
      String deviceTimezone,
      String effectiveLocale,
      String deviceLocale,
      boolean desktop,
      boolean canvas,
      String webglMode,
      boolean audio,
      String webrtcMode,
      boolean clientRects,
      int hardwareConcurrency) {
    int score = 100;
    List<AuditIssue> issues = new ArrayList<>();
    boolean needsExitAlignment = false;

    String cc = exitCountryCode == null ? "" : exitCountryCode.trim().toUpperCase(Locale.ROOT);
    LocaleProfile expected = cc.length() == 2 ? resolveForExit(cc, exitGeoTimezone) : null;
    String activeTz = effectiveTimezone != null && !effectiveTimezone.isEmpty()
        ? effectiveTimezone
        : (deviceTimezone == null ? "" : deviceTimezone.trim());
    String activeLoc = effectiveLocale != null && !effectiveLocale.isEmpty()
        ? effectiveLocale
        : (deviceLocale == null ? "" : deviceLocale.trim());

    if (expected != null) {
      if (!timezoneMatchesCountry(activeTz, expected.countryCode, expected.timezone)) {
        score -= 25;
        needsExitAlignment = true;
        issues.add(new AuditIssue("warn", "出口地区与网页时区不一致",
            "出口在 " + expected.countryCode + "（建议 " + expected.timezone + "），当前网页时区为 "
                + (activeTz.isEmpty() ? "未指定" : activeTz) + "。"));
      }
      if (!localeMatchesCountry(activeLoc, expected.countryCode, expected.locale)) {
        score -= 18;
        needsExitAlignment = true;
        issues.add(new AuditIssue("warn", "出口地区与语言/Accept-Language 不一致",
            "出口在 " + expected.countryCode + "（建议 " + expected.locale + "），当前语言为 "
                + (activeLoc.isEmpty() ? "系统默认" : activeLoc) + "。"));
      }
    } else {
      issues.add(new AuditIssue("info", "尚未取得出口国家信息",
          "连接并核验出口 IP 后，自动对齐模式将立即同步对应时区与语言。"));
    }

    if (WEBGL_HIDE.equals(webglMode)) {
      score -= 8;
      issues.add(new AuditIssue("info", "WebGL 处于隐藏模式",
          "直接隐藏 GPU 标识（返回 null）在部分严格风控站点可能显得反常，建议切换为「拟真画像」。"));
    } else if (WEBGL_OFF.equals(webglMode)) {
      score -= 12;
      issues.add(new AuditIssue("warn", "WebGL 指纹保护已关闭",
          "网页可直接读取本机真实 GPU 型号" + (desktop ? "（电脑版模式下容易与 Linux UA 冲突）" : "") + "。"));
    }

    if (!canvas) {
      score -= 10;
      issues.add(new AuditIssue("warn", "Canvas 保护已关闭", "跨站 Canvas 图像读出未做按环境微扰。"));
    }
    if (!audio) {
      score -= 8;
      issues.add(new AuditIssue("info", "音频指纹保护已关闭", "AudioBuffer / AnalyserNode 读出未启用按环境微扰。"));
    }
    if (!clientRects) {
      score -= 5;
      issues.add(new AuditIssue("info", "ClientRects 亚像素微扰已关闭", "元素几何测量保持系统原值。"));
    }
    if (hardwareConcurrency <= 0) {
      score -= 6;
      issues.add(new AuditIssue("info", "硬件并发数跟随真机", "建议开启「按环境自动」以稳定 CPU 核数特征。"));
    }
    if (WEBRTC_PROXY.equals(webrtcMode)) {
      // Proxy-safe native DISABLE_NON_PROXIED_UDP is ideal (no penalty).
    }

    score = Math.max(0, Math.min(100, score));
    String grade = score >= 90 ? "优秀" : (score >= 75 ? "良好" : (score >= 55 ? "一般" : "存在风险"));
    boolean aligned = !needsExitAlignment;
    String summary;
    if (expected == null) {
      summary = "综合评分 " + score + "/100（" + grade + "）· 待核验出口后完成地区对齐";
    } else if (aligned) {
      summary = "综合评分 " + score + "/100（" + grade + "）· 出口 " + expected.countryCode + " 与时区/语言已对齐";
    } else {
      summary = "综合评分 " + score + "/100（" + grade + "）· 检测到出口与时区/语言冲突，可一键对齐";
    }
    return new AuditReport(score, grade, aligned, needsExitAlignment, summary, issues);
  }

  static boolean timezoneMatchesCountry(String actualTz, String countryCode, String expectedTz) {
    if (actualTz == null || actualTz.trim().isEmpty()) return false;
    String tz = actualTz.trim();
    if (tz.equals(expectedTz)) return true;
    String cc = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
    if ("US".equals(cc)) return tz.startsWith("America/") || tz.startsWith("Pacific/Honolulu") || tz.startsWith("US/");
    if ("CA".equals(cc)) return tz.startsWith("America/") || tz.startsWith("Canada/");
    if ("AU".equals(cc)) return tz.startsWith("Australia/");
    if ("BR".equals(cc)) return tz.startsWith("America/");
    if ("CN".equals(cc)) return "Asia/Shanghai".equals(tz) || "Asia/Chongqing".equals(tz) || "Asia/Urumqi".equals(tz);
    if ("HK".equals(cc)) return "Asia/Hong_Kong".equals(tz);
    if ("TW".equals(cc)) return "Asia/Taipei".equals(tz);
    if ("JP".equals(cc)) return "Asia/Tokyo".equals(tz);
    if ("KR".equals(cc)) return "Asia/Seoul".equals(tz);
    if ("SG".equals(cc)) return "Asia/Singapore".equals(tz);
    if ("GB".equals(cc)) return "Europe/London".equals(tz);
    return false;
  }

  static boolean localeMatchesCountry(String actualLocale, String countryCode, String expectedLocale) {
    if (actualLocale == null || actualLocale.trim().isEmpty()) return false;
    String norm = actualLocale.trim().replace('_', '-');
    if (norm.equalsIgnoreCase(expectedLocale)) return true;
    String cc = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
    int dash = norm.indexOf('-');
    String lang = (dash > 0 ? norm.substring(0, dash) : norm).toLowerCase(Locale.ROOT);
    int expDash = expectedLocale.indexOf('-');
    String expLang = (expDash > 0 ? expectedLocale.substring(0, expDash) : expectedLocale).toLowerCase(Locale.ROOT);
    if (lang.equals(expLang)) {
      if ("zh".equals(lang)) {
        // Distinguish Simplified CN vs Traditional HK/TW.
        boolean actualTraditional = norm.toUpperCase(Locale.ROOT).contains("TW") || norm.toUpperCase(Locale.ROOT).contains("HK") || norm.toUpperCase(Locale.ROOT).contains("HANT");
        boolean expectedTraditional = "TW".equals(cc) || "HK".equals(cc) || "MO".equals(cc);
        return actualTraditional == expectedTraditional;
      }
      return true;
    }
    // English is also natural in multilingual hubs like SG, HK, NL, SE, CH, AE, IN, MY, PH.
    if ("en".equals(lang) && ("SG".equals(cc) || "HK".equals(cc) || "NL".equals(cc) || "SE".equals(cc)
        || "CH".equals(cc) || "AE".equals(cc) || "IN".equals(cc) || "MY".equals(cc) || "PH".equals(cc))) {
      return true;
    }
    return false;
  }

  static int stableHash(String seed, String domain) {
    String input = (seed == null ? "" : seed) + "|" + (domain == null ? "" : domain);
    int h = 0x811c9dc5;
    for (int i = 0; i < input.length(); i++) {
      h ^= input.charAt(i);
      h *= 0x01000193;
    }
    return h;
  }
}
