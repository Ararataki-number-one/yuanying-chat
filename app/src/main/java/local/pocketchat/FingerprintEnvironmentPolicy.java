package local.pocketchat;

import java.util.*;

/** Pure-Java policy for exit-geo timezone/locale alignment, deterministic hardware/WebGL profiles, and consistency auditing. */
final class FingerprintEnvironmentPolicy {
  private FingerprintEnvironmentPolicy() {}

  static final String MODE_APP = "app";
  static final String MODE_AUTO = "auto";
  static final String MODE_SYSTEM = "system";
  static final String DEFAULT_APP_LANGUAGE = "zh-CN";

  static final String WEBGL_REALISTIC = "realistic";
  static final String WEBGL_HIDE = "hide";
  static final String WEBGL_OFF = "off";

  static final String WEBRTC_PROXY = "proxy";
  static final String WEBRTC_BLOCK = "block";

  static final String GEO_AUTO = "auto";
  static final String GEO_SYSTEM = "system";
  static final String GEO_BLOCK = "block";
  static final String GEO_CUSTOM_PREFIX = "custom:";

  static final String DNT_OFF = "off";
  static final String DNT_ON = "on";
  static final String DNT_SYSTEM = "system";

  static final String[] DESKTOP_RESOLUTIONS = {
      "1920x1080", "2560x1440", "1680x1050", "1512x982", "1440x900", "1366x768", "1280x720"
  };

  static final class GeoPoint {
    final double latitude;
    final double longitude;
    final double accuracyMeters;
    final String label;
    final String sourceMode; // "auto", "custom", "block", "system"

    GeoPoint(double latitude, double longitude, double accuracyMeters, String label, String sourceMode) {
      this.latitude = latitude;
      this.longitude = longitude;
      this.accuracyMeters = accuracyMeters;
      this.label = label == null ? "" : label;
      this.sourceMode = sourceMode == null ? GEO_SYSTEM : sourceMode;
    }

    boolean hasCoords() {
      return !Double.isNaN(latitude) && !Double.isNaN(longitude)
          && Math.abs(latitude) <= 90.0 && Math.abs(longitude) <= 180.0;
    }

    String shortCoords() {
      if (!hasCoords()) return "";
      return String.format(Locale.US, "%.4f, %.4f", latitude, longitude);
    }
  }

  static final class LanguagePreset {
    final String code;
    final String label;

    LanguagePreset(String code, String label) {
      this.code = code;
      this.label = label;
    }
  }

  static final List<LanguagePreset> LANGUAGE_PRESETS = Collections.unmodifiableList(Arrays.asList(
      new LanguagePreset("zh-CN", "简体中文 · zh-CN"),
      new LanguagePreset("zh-TW", "繁體中文 (台湾) · zh-TW"),
      new LanguagePreset("zh-HK", "繁體中文 (香港) · zh-HK"),
      new LanguagePreset("en-US", "英语 (美国) · en-US"),
      new LanguagePreset("en-GB", "英语 (英国) · en-GB"),
      new LanguagePreset("en-CA", "英语 (加拿大) · en-CA"),
      new LanguagePreset("en-AU", "英语 (澳大利亚) · en-AU"),
      new LanguagePreset("en-SG", "英语 (新加坡) · en-SG"),
      new LanguagePreset("ja-JP", "日语 · ja-JP"),
      new LanguagePreset("ko-KR", "韩语 · ko-KR"),
      new LanguagePreset("de-DE", "德语 · de-DE"),
      new LanguagePreset("fr-FR", "法语 · fr-FR"),
      new LanguagePreset("es-ES", "西班牙语 (西班牙) · es-ES"),
      new LanguagePreset("es-MX", "西班牙语 (墨西哥) · es-MX"),
      new LanguagePreset("pt-BR", "葡萄牙语 (巴西) · pt-BR"),
      new LanguagePreset("pt-PT", "葡萄牙语 (葡萄牙) · pt-PT"),
      new LanguagePreset("ru-RU", "俄语 · ru-RU"),
      new LanguagePreset("it-IT", "意大利语 · it-IT"),
      new LanguagePreset("nl-NL", "荷兰语 · nl-NL"),
      new LanguagePreset("pl-PL", "波兰语 · pl-PL"),
      new LanguagePreset("tr-TR", "土耳其语 · tr-TR"),
      new LanguagePreset("vi-VN", "越南语 · vi-VN"),
      new LanguagePreset("th-TH", "泰语 · th-TH"),
      new LanguagePreset("id-ID", "印度尼西亚语 · id-ID"),
      new LanguagePreset("ar-SA", "阿拉伯语 · ar-SA"),
      new LanguagePreset("hi-IN", "印地语 · hi-IN"),
      new LanguagePreset("uk-UA", "乌克兰语 · uk-UA"),
      new LanguagePreset("sv-SE", "瑞典语 · sv-SE")
  ));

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

  static String normalizeLocaleTag(String raw) {
    if (raw == null) return "";
    String s = raw.trim().replace('_', '-');
    int semi = s.indexOf(';');
    if (semi >= 0) s = s.substring(0, semi).trim();
    if (s.isEmpty() || s.length() > 15) return "";
    String[] parts = s.split("-");
    if (parts.length == 1) {
      String lang = parts[0].toLowerCase(Locale.ROOT);
      return lang.matches("[a-z]{2,3}") ? lang : "";
    }
    if (parts.length == 2) {
      String lang = parts[0].toLowerCase(Locale.ROOT);
      if (!lang.matches("[a-z]{2,3}")) return "";
      if (parts[1].matches("[A-Za-z]{2}")) {
        return lang + "-" + parts[1].toUpperCase(Locale.ROOT);
      }
      if (parts[1].matches("[A-Za-z]{4}")) {
        String script = Character.toUpperCase(parts[1].charAt(0)) + parts[1].substring(1).toLowerCase(Locale.ROOT);
        return lang + "-" + script;
      }
      return "";
    }
    if (parts.length == 3) {
      String lang = parts[0].toLowerCase(Locale.ROOT);
      if (!lang.matches("[a-z]{2,3}") || !parts[1].matches("[A-Za-z]{4}") || !parts[2].matches("[A-Za-z]{2}")) return "";
      String script = Character.toUpperCase(parts[1].charAt(0)) + parts[1].substring(1).toLowerCase(Locale.ROOT);
      return lang + "-" + script + "-" + parts[2].toUpperCase(Locale.ROOT);
    }
    return "";
  }

  /** Validates and normalizes a comma-separated BCP-47 language priority list (1–6 entries, deduplicated). */
  static String normalizeLocaleList(String raw) {
    if (raw == null) return "";
    String cleaned = raw.trim();
    if (cleaned.isEmpty() || cleaned.length() > 160) return "";
    String[] tokens = cleaned.split("[,，\\s]+");
    LinkedHashSet<String> seen = new LinkedHashSet<>();
    for (String token : tokens) {
      if (token == null || token.isEmpty()) continue;
      String norm = normalizeLocaleTag(token);
      if (norm.isEmpty()) return "";
      if (seen.size() < 6) seen.add(norm);
    }
    return seen.isEmpty() ? "" : String.join(",", seen);
  }

  static boolean isValidLocaleTag(String locale) {
    return !normalizeLocaleTag(locale).isEmpty();
  }

  static boolean isValidTimezoneMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode) || isValidIanaTimezone(mode);
  }

  static boolean isValidLocaleMode(String mode) {
    if (mode == null) return false;
    return MODE_APP.equals(mode) || MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode) || !normalizeLocaleList(mode).isEmpty();
  }

  static boolean isCustomLocaleMode(String mode) {
    return mode != null && !mode.isEmpty() && !MODE_APP.equals(mode) && !MODE_AUTO.equals(mode) && !MODE_SYSTEM.equals(mode);
  }

  /** Maps the software's active UI language to default browser locale: Chinese app -> Chinese, otherwise en-US. */
  static String resolveAppBrowserLocale(String appLanguageTag) {
    if (appLanguageTag == null || appLanguageTag.trim().isEmpty()) return "en-US";
    String norm = normalizeLocaleTag(appLanguageTag);
    String low = (norm.isEmpty() ? appLanguageTag.trim().replace('_', '-') : norm).toLowerCase(Locale.ROOT);
    if ("zh".equals(low) || low.startsWith("zh-")) {
      if (low.contains("-tw") || low.contains("-hant")) return "zh-TW";
      if (low.contains("-hk") || low.contains("-mo")) return "zh-HK";
      return "zh-CN";
    }
    return "en-US";
  }

  /** Extracts the primary (first) BCP-47 tag from a single locale or comma-separated priority list. */
  static String primaryLocale(String localeOrList) {
    if (localeOrList == null) return "";
    String s = localeOrList.trim();
    if (s.isEmpty()) return "";
    int comma = s.indexOf(',');
    return comma >= 0 ? s.substring(0, comma).trim() : s;
  }

  static String formatLocaleModeLabel(String localeMode, String exitCountryCode) {
    return formatLocaleModeLabel(localeMode, exitCountryCode, DEFAULT_APP_LANGUAGE);
  }

  static String formatLocaleModeLabel(String localeMode, String exitCountryCode, String appLanguageTag) {
    if (localeMode == null || MODE_APP.equals(localeMode)) {
      String eff = resolveAppBrowserLocale(appLanguageTag);
      if ("zh-CN".equals(eff)) return "跟随应用 (简体中文)";
      if ("zh-TW".equals(eff) || "zh-HK".equals(eff)) return "跟随应用 (繁體中文)";
      return "跟随应用 (English)";
    }
    if (MODE_AUTO.equals(localeMode)) {
      String eff = resolveEffectiveLocale(MODE_AUTO, exitCountryCode, appLanguageTag);
      return eff.isEmpty() ? "跟随出口 IP" : ("跟随出口 (" + eff + ")");
    }
    if (MODE_SYSTEM.equals(localeMode)) return "跟随手机系统";
    String norm = normalizeLocaleList(localeMode);
    if (norm.isEmpty()) return localeMode;
    if (!norm.contains(",")) {
      for (LanguagePreset p : LANGUAGE_PRESETS) {
        if (p.code.equalsIgnoreCase(norm)) return p.label;
      }
      return "自定义 · " + norm;
    }
    return "自定义 · " + norm.replace(",", " > ");
  }

  static boolean isValidHardwareMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode)
        || "4".equals(mode) || "6".equals(mode) || "8".equals(mode) || "12".equals(mode) || "16".equals(mode);
  }

  static boolean isValidDeviceMemoryMode(String mode) {
    if (mode == null) return false;
    return MODE_AUTO.equals(mode) || MODE_SYSTEM.equals(mode)
        || "2".equals(mode) || "4".equals(mode) || "8".equals(mode) || "16".equals(mode);
  }

  /** Resolves effective navigator.deviceMemory override (<= 0 means keep host default). */
  static int resolveDeviceMemory(String deviceMemoryMode, int profileMemory) {
    if (deviceMemoryMode == null || MODE_AUTO.equals(deviceMemoryMode)) {
      return profileMemory > 0 ? profileMemory : 8;
    }
    if (MODE_SYSTEM.equals(deviceMemoryMode)) return 0;
    try {
      int explicit = Integer.parseInt(deviceMemoryMode);
      if (explicit == 2 || explicit == 4 || explicit == 8 || explicit == 16) return explicit;
    } catch (NumberFormatException ignored) {}
    return profileMemory > 0 ? profileMemory : 8;
  }

  static boolean isValidResolutionMode(String mode) {
    if (mode == null) return false;
    String s = mode.trim();
    if (MODE_AUTO.equals(s)) return true;
    int[] parsed = parseResolution(s);
    return parsed != null;
  }

  static int[] parseResolution(String mode) {
    if (mode == null) return null;
    String s = mode.trim().toLowerCase(Locale.ROOT);
    int x = s.indexOf('x');
    if (x <= 0 || x != s.lastIndexOf('x') || x >= s.length() - 1) return null;
    try {
      int w = Integer.parseInt(s.substring(0, x));
      int h = Integer.parseInt(s.substring(x + 1));
      if (w < 1024 || w > 3840 || h < 600 || h > 2160) return null;
      return new int[]{w, h};
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  static int[] resolveScreenSize(String resolutionMode, int profileWidth, int profileHeight) {
    int[] parsed = parseResolution(resolutionMode);
    if (parsed != null) return parsed;
    int w = profileWidth > 0 ? profileWidth : 1920;
    int h = profileHeight > 0 ? profileHeight : 1080;
    return new int[]{w, h};
  }

  static boolean isValidDoNotTrackMode(String mode) {
    if (mode == null) return false;
    return DNT_OFF.equals(mode) || DNT_ON.equals(mode) || DNT_SYSTEM.equals(mode);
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

  /** Resolves effective BCP-47 locale or comma-separated priority list ("" means keep system default). */
  static String resolveEffectiveLocale(String localeMode, String exitCountryCode) {
    return resolveEffectiveLocale(localeMode, exitCountryCode, DEFAULT_APP_LANGUAGE);
  }

  static String resolveEffectiveLocale(String localeMode, String exitCountryCode, String appLanguageTag) {
    if (localeMode == null || MODE_APP.equals(localeMode)) {
      return resolveAppBrowserLocale(appLanguageTag);
    }
    if (MODE_SYSTEM.equals(localeMode)) return "";
    if (MODE_AUTO.equals(localeMode)) {
      LocaleProfile p = resolveForExit(exitCountryCode, null);
      return p == null ? "" : p.locale;
    }
    return normalizeLocaleList(localeMode);
  }

  /** Converts a BCP-47 locale tag or explicit comma-separated priority list into a natural HTTP Accept-Language value. */
  static String acceptLanguagesForLocale(String locale) {
    if (locale == null || locale.trim().isEmpty()) return "";
    String clean = locale.trim();
    if (clean.contains(",")) {
      String norm = normalizeLocaleList(clean);
      if (norm.isEmpty()) return "";
      String[] parts = norm.split(",");
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < parts.length; i++) {
        if (i > 0) sb.append(',');
        sb.append(parts[i]);
        if (i > 0) {
          int qTenths = Math.max(1, 10 - i);
          sb.append(";q=0.").append(qTenths);
        }
      }
      return sb.toString();
    }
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
    return auditConsistency(
        exitCountryCode, exitGeoTimezone, effectiveTimezone, deviceTimezone,
        effectiveLocale, deviceLocale, desktop, canvas, webglMode, audio,
        webrtcMode, clientRects, hardwareConcurrency, false);
  }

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
      int hardwareConcurrency,
      boolean intentionalLocale) {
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
      if (!intentionalLocale && !localeMatchesCountry(activeLoc, expected.countryCode, expected.locale)) {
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

  private static final Map<String, double[]> COUNTRY_COORDS = buildCountryCoords();

  private static Map<String, double[]> buildCountryCoords() {
    Map<String, double[]> m = new HashMap<>();
    m.put("US", new double[]{34.0522, -118.2437}); // Los Angeles (matches default America/Los_Angeles)
    m.put("CA", new double[]{43.6532, -79.3832});  // Toronto
    m.put("GB", new double[]{51.5074, -0.1278});   // London
    m.put("IE", new double[]{53.3498, -6.2603});   // Dublin
    m.put("AU", new double[]{-33.8688, 151.2093}); // Sydney
    m.put("NZ", new double[]{-36.8485, 174.7633}); // Auckland
    m.put("SG", new double[]{1.3521, 103.8198});   // Singapore
    m.put("JP", new double[]{35.6762, 139.6503});  // Tokyo
    m.put("KR", new double[]{37.5665, 126.9780});  // Seoul
    m.put("TW", new double[]{25.0330, 121.5654});  // Taipei
    m.put("HK", new double[]{22.3193, 114.1694});  // Hong Kong
    m.put("MO", new double[]{22.1987, 113.5439});  // Macau
    m.put("CN", new double[]{31.2304, 121.4737});  // Shanghai
    m.put("DE", new double[]{52.5200, 13.4050});   // Berlin
    m.put("AT", new double[]{48.2082, 16.3738});   // Vienna
    m.put("CH", new double[]{47.3769, 8.5417});    // Zurich
    m.put("FR", new double[]{48.8566, 2.3522});    // Paris
    m.put("NL", new double[]{52.3676, 4.9041});    // Amsterdam
    m.put("BE", new double[]{50.8503, 4.3517});    // Brussels
    m.put("SE", new double[]{59.3293, 18.0686});   // Stockholm
    m.put("NO", new double[]{59.9139, 10.7522});   // Oslo
    m.put("FI", new double[]{60.1699, 24.9384});   // Helsinki
    m.put("DK", new double[]{55.6761, 12.5683});   // Copenhagen
    m.put("IT", new double[]{41.9028, 12.4964});   // Rome
    m.put("ES", new double[]{40.4168, -3.7038});   // Madrid
    m.put("PT", new double[]{38.7223, -9.1393});   // Lisbon
    m.put("PL", new double[]{52.2297, 21.0122});   // Warsaw
    m.put("TR", new double[]{41.0082, 28.9784});   // Istanbul
    m.put("AE", new double[]{25.2048, 55.2708});   // Dubai
    m.put("IN", new double[]{19.0760, 72.8777});   // Mumbai
    m.put("MY", new double[]{3.1390, 101.6869});   // Kuala Lumpur
    m.put("TH", new double[]{13.7563, 100.5018});  // Bangkok
    m.put("VN", new double[]{10.8231, 106.6297});  // Ho Chi Minh City
    m.put("ID", new double[]{-6.2088, 106.8456});  // Jakarta
    m.put("PH", new double[]{14.5995, 120.9842});  // Manila
    m.put("BR", new double[]{-23.5505, -46.6333}); // Sao Paulo
    m.put("MX", new double[]{19.4326, -99.1332});  // Mexico City
    m.put("AR", new double[]{-34.6037, -58.3816}); // Buenos Aires
    m.put("ZA", new double[]{-26.2041, 28.0473});  // Johannesburg
    return Collections.unmodifiableMap(m);
  }

  static boolean isCustomGeolocationMode(String mode) {
    return parseCustomGeolocation(mode) != null;
  }

  static double[] parseCustomGeolocation(String mode) {
    if (mode == null) return null;
    String s = mode.trim();
    if (!s.startsWith(GEO_CUSTOM_PREFIX)) return null;
    String rest = s.substring(GEO_CUSTOM_PREFIX.length()).trim();
    String[] parts = rest.split(",");
    if (parts.length != 2) return null;
    try {
      double lat = Double.parseDouble(parts[0].trim());
      double lon = Double.parseDouble(parts[1].trim());
      if (Double.isNaN(lat) || Double.isInfinite(lat) || Double.isNaN(lon) || Double.isInfinite(lon)) return null;
      if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return null;
      return new double[]{lat, lon};
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  static String formatCustomGeolocation(double lat, double lon) {
    if (Double.isNaN(lat) || Double.isInfinite(lat) || Double.isNaN(lon) || Double.isInfinite(lon)
        || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
      throw new IllegalArgumentException("经纬度超出有效范围（纬度 -90~90，经度 -180~180）");
    }
    return String.format(Locale.US, "%s%.4f,%.4f", GEO_CUSTOM_PREFIX, lat, lon);
  }

  static boolean isValidGeolocationMode(String mode) {
    if (mode == null) return false;
    String s = mode.trim();
    return GEO_AUTO.equals(s) || GEO_SYSTEM.equals(s) || GEO_BLOCK.equals(s) || isCustomGeolocationMode(s);
  }

  static String normalizeGeolocationMode(String mode) {
    if (mode == null) return GEO_AUTO;
    String s = mode.trim();
    if (GEO_AUTO.equals(s) || GEO_SYSTEM.equals(s) || GEO_BLOCK.equals(s)) return s;
    double[] custom = parseCustomGeolocation(s);
    if (custom != null) return formatCustomGeolocation(custom[0], custom[1]);
    return GEO_AUTO;
  }

  static GeoPoint resolveEffectiveGeolocation(String geoMode, String exitCountryCode, double exitLat, double exitLon, String seed) {
    String mode = normalizeGeolocationMode(geoMode);
    if (GEO_BLOCK.equals(mode)) {
      return new GeoPoint(Double.NaN, Double.NaN, 0, "已禁止网页读取位置", GEO_BLOCK);
    }
    if (GEO_SYSTEM.equals(mode)) {
      return new GeoPoint(Double.NaN, Double.NaN, 0, "跟随系统授权", GEO_SYSTEM);
    }
    double[] custom = parseCustomGeolocation(mode);
    if (custom != null) {
      double acc = 28.0 + (Math.abs(stableHash(seed, "geo-acc")) % 35);
      return new GeoPoint(round4(custom[0]), round4(custom[1]), acc, "自定义固定坐标", "custom");
    }
    // GEO_AUTO: prefer live exit IP coordinates, fall back to exit country's major city.
    double baseLat = Double.NaN, baseLon = Double.NaN;
    String label = "出口城市自动联动";
    if (!Double.isNaN(exitLat) && !Double.isNaN(exitLon) && Math.abs(exitLat) <= 90.0 && Math.abs(exitLon) <= 180.0) {
      baseLat = exitLat;
      baseLon = exitLon;
      String cc = exitCountryCode == null ? "" : exitCountryCode.trim().toUpperCase(Locale.ROOT);
      label = cc.isEmpty() ? "出口 IP 实时城市" : ("出口 " + cc + " 实时坐标");
    } else {
      String cc = exitCountryCode == null ? "" : exitCountryCode.trim().toUpperCase(Locale.ROOT);
      double[] fallback = COUNTRY_COORDS.get(cc);
      if (fallback != null) {
        baseLat = fallback[0];
        baseLon = fallback[1];
        label = "出口 " + cc + " 城市默认坐标";
      }
    }
    if (Double.isNaN(baseLat) || Double.isNaN(baseLon)) {
      return new GeoPoint(Double.NaN, Double.NaN, 0, "待核验出口地区后自动同步", GEO_AUTO);
    }
    // Deterministic per-environment micro-jitter (~±0.004 deg ≈ 400m) so distinct environments don't collide.
    double jLat = ((stableHash(seed, "geo-lat") & 0xFFFF) / 65535.0 - 0.5) * 0.008;
    double jLon = ((stableHash(seed, "geo-lon") & 0xFFFF) / 65535.0 - 0.5) * 0.008;
    double lat = Math.max(-89.9, Math.min(89.9, baseLat + jLat));
    double lon = Math.max(-179.9, Math.min(179.9, baseLon + jLon));
    double acc = 35.0 + (Math.abs(stableHash(seed, "geo-acc")) % 45);
    return new GeoPoint(round4(lat), round4(lon), acc, label, GEO_AUTO);
  }

  private static double round4(double v) {
    return Math.round(v * 10000.0) / 10000.0;
  }

  /** Classifies a WebRTC ICE candidate IP address into "mdns", "lan", "public", or "empty". */
  static String classifyWebRtcIceIp(String raw) {
    if (raw == null) return "empty";
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty()) return "empty";
    if (s.endsWith(".local")) return "mdns";
    if (s.equals("0.0.0.0") || s.equals("::") || s.equals("::1") || s.startsWith("127.")) return "lan";
    if (s.startsWith("10.") || s.startsWith("192.168.") || s.startsWith("169.254.") || s.startsWith("100.64.")) return "lan";
    if (s.startsWith("172.")) {
      String[] parts = s.split("\\.");
      if (parts.length == 4) {
        try {
          int second = Integer.parseInt(parts[1]);
          if (second >= 16 && second <= 31) return "lan";
        } catch (NumberFormatException ignored) {}
      }
    }
    if (s.startsWith("fe80:") || s.startsWith("fc") || s.startsWith("fd")) return "lan";
    if (s.matches("^[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+$") || s.contains(":")) return "public";
    return "empty";
  }

  static List<String> parseLeakedWebRtcIps(String rawList) {
    List<String> out = new ArrayList<>();
    if (rawList == null || rawList.trim().isEmpty()) return out;
    LinkedHashSet<String> seen = new LinkedHashSet<>();
    for (String token : rawList.split("[,;\\s]+")) {
      String clean = token.trim();
      if (clean.isEmpty()) continue;
      String kind = classifyWebRtcIceIp(clean);
      if ("lan".equals(kind) || "public".equals(kind)) {
        if (seen.add(clean)) out.add(clean);
      }
    }
    return out;
  }
}
