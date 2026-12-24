package local.pocketchat;

import java.util.*;

/** Pure-Java evaluator turning live webpage fingerprint observations into a structured green/amber/red report vs current exit & profile. */
final class FingerprintLiveReport {
  private FingerprintLiveReport() {}

  static final String PASS = "pass";
  static final String WARN = "warn";
  static final String FAIL = "fail";

  static final class Snapshot {
    String pageUrl = "";
    String userAgent = "";
    String platform = "";
    String uaChPlatform = "";
    String uaChPlatformVersion = "";
    String uaChModel = "";
    String uaChArchitecture = "";
    String uaChBitness = "";
    String uaChBrands = "";
    boolean uaChMobile;
    boolean uaChAvailable;
    String timezone = "";
    int tzOffsetMinutes = Integer.MIN_VALUE;
    String intlLocale = "";
    String intlCalendar = "";
    String language = "";
    String languages = "";
    String webglVendor = "";
    String webglRenderer = "";
    int webglMaxTextureSize;
    boolean webglContextAvailable;
    int hardwareConcurrency;
    double deviceMemory;
    int maxTouchPoints;
    double devicePixelRatio;
    boolean pointerFine;
    boolean hoverHover;
    boolean pointerCoarse;
    int screenWidth;
    int screenHeight;
    int availHeight;
    int colorDepth;
    String screenOrientation = "";
    boolean webgpuAvailable;
    boolean webgpuChecked;
    String webgpuVendor = "";
    String webgpuDescription = "";
    boolean batteryDesktopClean;
    boolean batteryChecked;
    boolean rangeClientRectsOk;
    boolean measureTextOk;
    boolean iframeGuardChecked;
    boolean iframeGuardOk;
    String iframeSample = "";
    boolean workerGuardChecked;
    boolean workerGuardOk;
    String workerGuardStatus = "";
    String workerSample = "";
    String webrtcMode = "";
    boolean webrtcBlocked;
    boolean webrtcIceProbed;
    String webrtcIceStatus = ""; // "blocked", "clean", "mdns-only", "leaked", "timeout", "probe-error", "unsupported"
    String webrtcIceIps = "";
    int webrtcIceMdnsCount;
    boolean geolocationChecked;
    String geolocationMode = "";
    String geolocationState = ""; // "coords", "denied", "system", "pending"
    double geolocationLat = Double.NaN;
    double geolocationLon = Double.NaN;
    String toStringStealthOkSample = "";
    boolean toStringStealthOk;
    String toStringSample = "";
    boolean webdriver;
    String canvasState = "";
    String offscreenCanvasState = "";
    String audioState = "";
    String clientRectsState = "";
    String viewportDiag = "";
    String hitTestDiag = "";
  }

  static final class Expected {
    Item rustAudit;
    String exitCountryCode = "";
    String exitGeoTimezone = "";
    double exitLat = Double.NaN;
    double exitLon = Double.NaN;
    boolean desktop;
    String deviceProfileLabel = "";
    String expectedPlatform = "";
    String expectedModel = "";
    String expectedTimezone = "";
    String expectedLocale = "";
    String expectedLocaleList = "";
    boolean appLocaleMode;
    boolean customLocaleOverride;
    int expectedCores;
    int expectedDeviceMemory;
    String webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    String expectedWebglVendor = "";
    String expectedWebglRenderer = "";
    int expectedScreenWidth;
    int expectedScreenHeight;
    String expectedWebgpuVendor = "";
    String webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;
    String geolocationMode = FingerprintEnvironmentPolicy.GEO_AUTO;
    double expectedGeoLat = Double.NaN;
    double expectedGeoLon = Double.NaN;
    boolean blockThirdPartyCookies;
    boolean canvasEnabled = true;
    boolean audioEnabled = true;
    boolean clientRectsEnabled = true;
  }

  static final class Item {
    final String id;
    final String label;
    final String observed;
    final String verdict;
    final String badgeText;
    final String note;

    Item(String id, String label, String observed, String verdict, String badgeText, String note) {
      this.id = id;
      this.label = label;
      this.observed = observed;
      this.verdict = verdict;
      this.badgeText = badgeText;
      this.note = note;
    }
  }

  static final class Report {
    final java.util.Map<String,String> expectedValues;
    final int score;
    final int passCount;
    final int warnCount;
    final int failCount;
    final boolean exitMismatch;
    final String headline;
    final String exitSummary;
    final String pageUrl;
    final List<Item> items;
    final String viewportDiag;
    final String hitTestDiag;

    Report(int score, int passCount, int warnCount, int failCount, boolean exitMismatch,
        String headline, String exitSummary, String pageUrl, List<Item> items) {
      this(score, passCount, warnCount, failCount, exitMismatch, headline, exitSummary, pageUrl, items, "", "");
    }

    Report(int score, int passCount, int warnCount, int failCount, boolean exitMismatch,
        String headline, String exitSummary, String pageUrl, List<Item> items,
        String viewportDiag, String hitTestDiag) {
      this(score,passCount,warnCount,failCount,exitMismatch,headline,exitSummary,pageUrl,items,
          viewportDiag,hitTestDiag,Collections.emptyMap());
    }

    private Report(int score, int passCount, int warnCount, int failCount, boolean exitMismatch,
        String headline, String exitSummary, String pageUrl, List<Item> items,
        String viewportDiag, String hitTestDiag, java.util.Map<String,String> expectedValues) {
      this.expectedValues = Collections.unmodifiableMap(expectedValues);
      this.score = score;
      this.passCount = passCount;
      this.warnCount = warnCount;
      this.failCount = failCount;
      this.exitMismatch = exitMismatch;
      this.headline = headline;
      this.exitSummary = exitSummary;
      this.pageUrl = pageUrl;
      this.items = Collections.unmodifiableList(items);
      this.viewportDiag = viewportDiag == null ? "" : viewportDiag;
      this.hitTestDiag = hitTestDiag == null ? "" : hitTestDiag;
    }

    String toPlainText() {
      StringBuilder sb = new StringBuilder();
      sb.append("Chromium 指纹实时检测报告（评分 ").append(score).append("/100）\n");
      sb.append(headline).append("\n");
      if (!exitSummary.isEmpty()) sb.append(exitSummary).append("\n");
      if (!pageUrl.isEmpty()) sb.append("检测页面：").append(pageUrl).append("\n");
      sb.append("统计：通过 ").append(passCount).append(" · 注意 ").append(warnCount).append(" · 不一致 ").append(failCount).append("\n\n");
      for (Item item : items) {
        sb.append("[").append(item.badgeText).append("] ").append(item.label).append("\n");
        sb.append("  实测：").append(item.observed).append("\n");
        sb.append("  对比：").append(item.note).append("\n");
      }
      if (!viewportDiag.isEmpty() || !hitTestDiag.isEmpty()) {
        sb.append("\n[页内视口与点击诊断]\n");
        if (!viewportDiag.isEmpty()) sb.append("  视口：").append(viewportDiag).append("\n");
        if (!hitTestDiag.isEmpty()) sb.append("  点击：").append(hitTestDiag).append("\n");
      }
      return DiagnosticSanitizer.sanitize(sb.toString());
    }
  }

  static String formatUtcOffset(int tzOffsetMinutes) {
    if (tzOffsetMinutes == Integer.MIN_VALUE) return "";
    // JS getTimezoneOffset() is minutes behind UTC (e.g. Tokyo = -540 -> UTC+9, New York = 300 -> UTC-5).
    int eastMinutes = -tzOffsetMinutes;
    String sign = eastMinutes >= 0 ? "+" : "-";
    int abs = Math.abs(eastMinutes);
    int hours = abs / 60;
    int mins = abs % 60;
    return mins == 0 ? ("UTC" + sign + hours) : String.format(Locale.US, "UTC%s%d:%02d", sign, hours, mins);
  }

  static Report evaluate(Snapshot live, Expected exp) {
    Snapshot s = live == null ? new Snapshot() : live;
    Expected e = exp == null ? new Expected() : exp;
    List<Item> items = new ArrayList<>();
    boolean exitMismatch = false;

    String cc = e.exitCountryCode == null ? "" : e.exitCountryCode.trim().toUpperCase(Locale.ROOT);
    FingerprintEnvironmentPolicy.LocaleProfile exitProfile = cc.length() == 2
        ? FingerprintEnvironmentPolicy.resolveForExit(cc, e.exitGeoTimezone)
        : null;

    // 1. User-Agent (UA)
    String ua = safe(s.userAgent);
    boolean uaHasMobile = ua.contains("Mobile") || ua.contains("Android");
    boolean uaHasWindowsDesktop = ua.contains("Windows NT") && !uaHasMobile;
    boolean uaHasMacDesktop = ua.contains("Macintosh; Intel Mac OS X") && !uaHasMobile;
    boolean uaHasLinuxDesktop = ua.contains("X11; Linux x86_64") && !uaHasMobile;
    String expPlat = safe(e.expectedPlatform);
    boolean uaMatchesDesktop = e.desktop && !uaHasMobile && (
        "Windows".equalsIgnoreCase(expPlat) ? uaHasWindowsDesktop
            : "macOS".equalsIgnoreCase(expPlat) ? uaHasMacDesktop
            : "Linux".equalsIgnoreCase(expPlat) ? uaHasLinuxDesktop
            : (uaHasWindowsDesktop || uaHasMacDesktop || uaHasLinuxDesktop));
    if (ua.isEmpty()) {
      items.add(new Item("ua", "User-Agent (UA)", "未读取到", FAIL, "异常", "页面未能读取 navigator.userAgent。"));
    } else if (uaMatchesDesktop) {
      String deskLabel = uaHasWindowsDesktop ? "Windows 桌面" : (uaHasMacDesktop ? "macOS 桌面" : "Linux x86_64 桌面");
      items.add(new Item("ua", "User-Agent (UA)", ua, PASS, "已对齐", deskLabel + " UA 标识完整，无 Mobile/Android 残留。"));
    } else if (!e.desktop && uaHasMobile) {
      items.add(new Item("ua", "User-Agent (UA)", ua, PASS, "已对齐", "移动端 Android Chromium 标准 UA 标识一致。"));
    } else {
      items.add(new Item("ua", "User-Agent (UA)", ua, FAIL, "不一致",
          "当前设为" + (e.desktop ? ("电脑版" + (expPlat.isEmpty() ? "" : " (" + expPlat + ")")) : "手机版") + "，但实测 UA 平台特征不匹配。"));
    }

    // 2. UA-CH (navigator.userAgentData)
    if (!s.uaChAvailable) {
      items.add(new Item("uach", "UA-CH 客户端提示", "不可用（非 HTTPS 或浏览器未暴露）", WARN, "注意",
          "仅安全上下文（HTTPS）下完整暴露 navigator.userAgentData。"));
    } else {
      StringBuilder chDesc = new StringBuilder();
      chDesc.append(safe(s.uaChPlatform).isEmpty() ? "未知平台" : s.uaChPlatform);
      if (!safe(s.uaChPlatformVersion).isEmpty()) chDesc.append(" ").append(s.uaChPlatformVersion);
      if (!safe(s.uaChModel).isEmpty()) chDesc.append(" · ").append(s.uaChModel);
      if (!safe(s.uaChArchitecture).isEmpty()) {
        chDesc.append(" · ").append(s.uaChArchitecture);
        if (!safe(s.uaChBitness).isEmpty()) chDesc.append(" ").append(s.uaChBitness).append("-bit");
      }
      chDesc.append(" · ").append(s.uaChMobile ? "Mobile" : "Desktop");
      if (!safe(s.uaChBrands).isEmpty()) chDesc.append("\nBrands: ").append(s.uaChBrands);

      boolean platformOk = safe(e.expectedPlatform).isEmpty()
          || e.expectedPlatform.equalsIgnoreCase(safe(s.uaChPlatform));
      boolean mobileFlagOk = s.uaChMobile == !e.desktop;
      boolean modelOk = e.desktop
          ? safe(s.uaChModel).isEmpty()
          : (safe(e.expectedModel).isEmpty() || safe(s.uaChModel).isEmpty() || e.expectedModel.equalsIgnoreCase(safe(s.uaChModel)));
      if (platformOk && mobileFlagOk && modelOk) {
        String profNote = safe(e.deviceProfileLabel).isEmpty() ? "与当前显示模式一致" : ("与画像「" + e.deviceProfileLabel + "」一致");
        items.add(new Item("uach", "UA-CH 客户端提示", chDesc.toString(), PASS, "已对齐", profNote + "。"));
      } else {
        items.add(new Item("uach", "UA-CH 客户端提示", chDesc.toString(), FAIL, "不一致",
            "预期平台 " + (safe(e.expectedPlatform).isEmpty() ? (e.desktop ? "Linux" : "Android") : e.expectedPlatform)
                + (e.desktop ? " (Desktop)" : (" (Mobile" + (safe(e.expectedModel).isEmpty() ? "" : ", " + e.expectedModel) + ")"))
                + "，实测存在偏差。"));
      }
    }

    // 3. Timezone (Intl timezone + Date offset vs exit IP)
    String tz = safe(s.timezone);
    String utc = formatUtcOffset(s.tzOffsetMinutes);
    String tzDisplay = tz.isEmpty() ? "未读取到" : (utc.isEmpty() ? tz : (tz + " (" + utc + ")"));
    if (tz.isEmpty()) {
      items.add(new Item("timezone", "时区 (Timezone)", tzDisplay, FAIL, "异常", "未能读取 Intl 时区。"));
    } else if (exitProfile != null) {
      boolean matchesExit = FingerprintEnvironmentPolicy.timezoneMatchesCountry(tz, exitProfile.countryCode, exitProfile.timezone);
      if (matchesExit) {
        items.add(new Item("timezone", "时区 (Timezone)", tzDisplay, PASS, "与出口一致",
            "出口地区 " + exitProfile.countryCode + "（建议 " + exitProfile.timezone + "），页面实测已对齐。"));
      } else {
        exitMismatch = true;
        items.add(new Item("timezone", "时区 (Timezone)", tzDisplay, FAIL, "与出口冲突",
            "出口地区 " + exitProfile.countryCode + "（建议 " + exitProfile.timezone + "），当前网页时区为 " + tz + "。"));
      }
    } else {
      items.add(new Item("timezone", "时区 (Timezone)", tzDisplay, WARN, "待核验出口",
          "尚未取得出口国家信息；连接并测速核验出口后将自动比对。"));
    }

    // 4. Intl locale & calendar coherence
    String intlLoc = safe(s.intlLocale);
    String intlCal = safe(s.intlCalendar);
    String intlDisplay = (intlLoc.isEmpty() ? "未读取到" : intlLoc) + (intlCal.isEmpty() ? "" : " · 历法 " + intlCal);
    String navLang = safe(s.language);
    String customPrimary = safe(e.expectedLocale);
    String customDisplayList = safe(e.expectedLocaleList).isEmpty() ? customPrimary : safe(e.expectedLocaleList).replace(",", " > ");
    if (intlLoc.isEmpty()) {
      items.add(new Item("intl", "Intl 区域与历法", intlDisplay, WARN, "注意", "未能读取 Intl.DateTimeFormat 区域标识。"));
    } else if (e.appLocaleMode && !customPrimary.isEmpty()) {
      boolean agreesWithApp = baseLang(intlLoc).equalsIgnoreCase(baseLang(customPrimary));
      boolean agreesWithNav = navLang.isEmpty() || baseLang(intlLoc).equalsIgnoreCase(baseLang(navLang));
      boolean agreesWithExit = exitProfile == null
          || FingerprintEnvironmentPolicy.localeMatchesCountry(intlLoc, exitProfile.countryCode, exitProfile.locale);
      if (agreesWithApp && agreesWithNav) {
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, PASS, agreesWithExit ? "已对齐" : "跟随应用语言",
            "已按应用语言设为 " + customPrimary + "（软件为中文时用中文，否则用英文）。"));
      } else {
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, FAIL, "未生效",
            "应用语言策略预期 " + customPrimary + "，但实测 Intl 区域为 " + intlLoc + "。"));
      }
    } else if (e.customLocaleOverride && !customPrimary.isEmpty()) {
      boolean agreesWithCustom = baseLang(intlLoc).equalsIgnoreCase(baseLang(customPrimary));
      boolean agreesWithNav = navLang.isEmpty() || baseLang(intlLoc).equalsIgnoreCase(baseLang(navLang));
      boolean agreesWithExit = exitProfile == null
          || FingerprintEnvironmentPolicy.localeMatchesCountry(intlLoc, exitProfile.countryCode, exitProfile.locale);
      if (agreesWithCustom && agreesWithNav) {
        if (agreesWithExit) {
          items.add(new Item("intl", "Intl 区域与历法", intlDisplay, PASS, "已对齐",
              "Intl 区域与自定义语言（" + customPrimary + "）及当前出口均保持一致。"));
        } else {
          items.add(new Item("intl", "Intl 区域与历法", intlDisplay, WARN, "自定义语言",
              "已按你手动设定的自定义语言生效（" + customPrimary + "）；当前出口为 " + exitProfile.countryCode + "。"));
        }
      } else {
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, FAIL, "未生效",
            "自定义主语言设为 " + customPrimary + "，但实测 Intl 区域为 " + intlLoc + "。"));
      }
    } else {
      boolean agreesWithNav = navLang.isEmpty() || baseLang(intlLoc).equalsIgnoreCase(baseLang(navLang));
      boolean agreesWithExit = exitProfile == null
          || FingerprintEnvironmentPolicy.localeMatchesCountry(intlLoc, exitProfile.countryCode, exitProfile.locale);
      if (agreesWithNav && agreesWithExit) {
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, PASS, exitProfile != null ? "与出口一致" : "一致",
            exitProfile != null
                ? ("Intl 区域与 navigator.language 及出口 " + exitProfile.countryCode + " 保持一致。")
                : "Intl 区域与 navigator.language 主语种一致。"));
      } else if (!agreesWithExit) {
        exitMismatch = true;
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, FAIL, "与出口冲突",
            "出口地区 " + exitProfile.countryCode + "（建议 " + exitProfile.locale + "），实测 Intl 区域为 " + intlLoc + "。"));
      } else {
        items.add(new Item("intl", "Intl 区域与历法", intlDisplay, FAIL, "不一致",
            "Intl 区域（" + intlLoc + "）与 navigator.language（" + navLang + "）主语种不一致。"));
      }
    }

    // 5. Browser language (navigator.language + navigator.languages)
    String langs = safe(s.languages);
    String langDisplay = navLang.isEmpty() ? "未读取到"
        : (langs.isEmpty() || langs.equals(navLang) ? navLang : (navLang + "  [" + langs + "]"));
    if (navLang.isEmpty()) {
      items.add(new Item("language", "浏览器语言 (Language)", langDisplay, FAIL, "异常", "未能读取 navigator.language。"));
    } else if (e.appLocaleMode && !customPrimary.isEmpty()) {
      boolean matchesApp = navLang.equalsIgnoreCase(customPrimary) || baseLang(navLang).equalsIgnoreCase(baseLang(customPrimary));
      boolean matchesExit = exitProfile == null
          || FingerprintEnvironmentPolicy.localeMatchesCountry(navLang, exitProfile.countryCode, exitProfile.locale);
      if (!matchesApp) {
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, FAIL, "未生效",
            "应用语言策略预期 " + customPrimary + "，但当前页面实测为 " + navLang + "。"));
      } else {
        String note = "已跟随应用语言设为 " + customPrimary + "（软件为中文时浏览器用中文，否则自动用英文）"
            + (exitProfile != null && !matchesExit ? "；如需严格对齐出口地区（" + exitProfile.countryCode + "）可切到「跟随出口 IP」。" : "。");
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, PASS, matchesExit ? "已对齐" : "跟随应用语言", note));
      }
    } else if (e.customLocaleOverride && !customPrimary.isEmpty()) {
      boolean matchesCustom = navLang.equalsIgnoreCase(customPrimary) || baseLang(navLang).equalsIgnoreCase(baseLang(customPrimary));
      boolean matchesExit = exitProfile == null
          || FingerprintEnvironmentPolicy.localeMatchesCountry(navLang, exitProfile.countryCode, exitProfile.locale);
      if (!matchesCustom) {
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, FAIL, "未生效",
            "你已自定义主语言为 " + customPrimary + "，但当前页面实测为 " + navLang + "。"));
      } else if (matchesExit) {
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, PASS, "已对齐",
            "自定义语言（" + customDisplayList + "）已生效，且与当前出口保持一致。"));
      } else {
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, WARN, "自定义语言",
            "已按你手动设定的自定义语言生效（" + customDisplayList + "）；当前出口为 " + exitProfile.countryCode + "，如遇严格地域风控站点可切回「跟随出口 IP」。"));
      }
    } else if (exitProfile != null) {
      boolean matchesExit = FingerprintEnvironmentPolicy.localeMatchesCountry(navLang, exitProfile.countryCode, exitProfile.locale);
      if (matchesExit) {
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, PASS, "与出口一致",
            "与出口 " + exitProfile.countryCode + "（建议 " + exitProfile.locale + "）及 Accept-Language 对齐。"));
      } else {
        exitMismatch = true;
        items.add(new Item("language", "浏览器语言 (Language)", langDisplay, FAIL, "与出口冲突",
            "出口在 " + exitProfile.countryCode + "（建议 " + exitProfile.locale + "），当前网页语言为 " + navLang + "。"));
      }
    } else {
      items.add(new Item("language", "浏览器语言 (Language)", langDisplay, WARN, "待核验出口",
          "尚未取得出口国家信息；连接核验出口后将自动比对语言。"));
    }

    // 6. WebGL Vendor / Renderer
    String v = safe(s.webglVendor), r = safe(s.webglRenderer);
    if (!s.webglContextAvailable) {
      items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", "当前页面未创建 WebGL 上下文", WARN, "不支持",
          "此页面或图形驱动未开放 WebGL，未检测到真实 GPU 泄露。"));
    } else if (FingerprintEnvironmentPolicy.WEBGL_REALISTIC.equals(e.webglMode)) {
      String glDisplay = (v.isEmpty() ? "(null)" : v) + "\n" + (r.isEmpty() ? "(null)" : r)
          + (s.webglMaxTextureSize > 0 ? ("\nMAX_TEXTURE_SIZE: " + s.webglMaxTextureSize) : "");
      boolean exact = !safe(e.expectedWebglVendor).isEmpty() && !safe(e.expectedWebglRenderer).isEmpty()
          && e.expectedWebglVendor.equals(v) && e.expectedWebglRenderer.equals(r);
      boolean mobileGpuLeak = e.desktop && (r.contains("Adreno") || r.contains("Mali") || r.contains("PowerVR") || r.contains("OpenGL ES"));
      boolean desktopCapOk = !e.desktop || s.webglMaxTextureSize <= 0 || s.webglMaxTextureSize >= 16384;
      if (exact && !mobileGpuLeak && desktopCapOk) {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, PASS, "拟真已生效",
            "实测 GPU 与环境画像完全一致，桌面纹理上限与 readPixels 微扰已对齐。"));
      } else if (mobileGpuLeak) {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, FAIL, "平台穿帮",
            "当前为电脑版，但 WebGL 仍暴露移动 GPU（" + r + "），容易被风控识别。"));
      } else if (exact && !desktopCapOk) {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, WARN, "上限偏低",
            "桌面 GPU 字符串已对齐，但 MAX_TEXTURE_SIZE=" + s.webglMaxTextureSize + " 低于常见桌面标准（16384）。"));
      } else {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, FAIL, "不一致",
            "实测 GPU 与目标画像不匹配（预期：" + safe(e.expectedWebglRenderer) + "）。"));
      }
    } else if (FingerprintEnvironmentPolicy.WEBGL_HIDE.equals(e.webglMode)) {
      boolean hidden = v.isEmpty() && r.isEmpty();
      items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)",
          hidden ? "已隐藏（Vendor / Renderer 均返回 null）" : (v + " / " + r),
          hidden ? WARN : FAIL, hidden ? "隐藏模式" : "泄露",
          hidden ? "已按设定隐藏 GPU 标识；部分严格风控站更推荐切回「拟真画像」。" : "已要求隐藏 GPU，但页面仍读出真实值。"));
    } else {
      String glDisplay = (v.isEmpty() ? "(empty)" : v) + "\n" + (r.isEmpty() ? "(empty)" : r);
      items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, FAIL, "未保护",
          "WebGL 保护已关闭，网站可直接读取真机 GPU。"));
    }

    // 7. CPU cores (hardwareConcurrency)
    String coreDisplay = s.hardwareConcurrency > 0 ? (s.hardwareConcurrency + " 核") : "未读取到";
    if (s.hardwareConcurrency <= 0) {
      items.add(new Item("cores", "CPU 核数 (hardwareConcurrency)", coreDisplay, WARN, "注意", "页面未返回有效 CPU 核数。"));
    } else if (e.expectedCores > 0) {
      if (s.hardwareConcurrency == e.expectedCores) {
        items.add(new Item("cores", "CPU 核数 (hardwareConcurrency)", coreDisplay, PASS, "已生效",
            "与环境配置（" + e.expectedCores + " 核，原生 CDP 接管）完全一致。"));
      } else {
        items.add(new Item("cores", "CPU 核数 (hardwareConcurrency)", coreDisplay, FAIL, "不一致",
            "预期 " + e.expectedCores + " 核，页面实测 " + s.hardwareConcurrency + " 核。"));
      }
    } else {
      items.add(new Item("cores", "CPU 核数 (hardwareConcurrency)", coreDisplay, WARN, "跟随真机",
          "当前设为跟随真机核数，建议改用「按环境自动」保持稳定画像。"));
    }

    // 8. Device Memory + Desktop touch/DPR coherence
    String memDisplay = s.deviceMemory > 0
        ? (formatNumber(s.deviceMemory) + " GB · 触控点 " + s.maxTouchPoints + " · DPR " + formatNumber(s.devicePixelRatio))
        : ("未暴露 · 触控点 " + s.maxTouchPoints + " · DPR " + formatNumber(s.devicePixelRatio));
    boolean memOk = e.expectedDeviceMemory <= 0 || s.deviceMemory <= 0
        || Math.abs(s.deviceMemory - e.expectedDeviceMemory) < 0.01;
    boolean touchOk = !e.desktop || s.maxTouchPoints == 0;
    boolean dprOk = !e.desktop || Math.abs(s.devicePixelRatio - 1.0) < 0.05 || Math.abs(s.devicePixelRatio - 2.0) < 0.05;
    if (memOk && touchOk && dprOk) {
      items.add(new Item("memory", "设备内存与硬件形态 (deviceMemory)", memDisplay, PASS, "已对齐",
          (e.expectedDeviceMemory > 0 ? ("deviceMemory 与画像（" + e.expectedDeviceMemory + " GB）一致") : "内存读数正常")
              + (e.desktop ? "，电脑版已关闭触控点并使用整数 DPR。" : "。")));
    } else {
      List<String> errs = new ArrayList<>();
      if (!memOk) errs.add("预期内存 " + e.expectedDeviceMemory + " GB，实测 " + formatNumber(s.deviceMemory) + " GB");
      if (!touchOk) errs.add("电脑版仍暴露 maxTouchPoints=" + s.maxTouchPoints);
      if (!dprOk) errs.add("电脑版 DPR=" + formatNumber(s.devicePixelRatio) + "（非标准桌面 1x/2x）");
      items.add(new Item("memory", "设备内存与硬件形态 (deviceMemory)", memDisplay,
          (!memOk || !touchOk) ? FAIL : WARN, (!memOk || !touchOk) ? "不一致" : "注意",
          String.join("；", errs) + "。"));
    }

    // 9. WebRTC leak protection & live STUN/ICE candidate probe
    if (FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(e.webrtcMode)) {
      items.add(new Item("webrtc", "WebRTC 防泄漏与 ICE 实测",
          s.webrtcBlocked ? "RTCPeerConnection 构造器已禁用（抛出 NotAllowedError）" : "RTCPeerConnection 仍可创建",
          s.webrtcBlocked ? PASS : FAIL,
          s.webrtcBlocked ? "已拦截" : "未生效",
          s.webrtcBlocked ? "已彻底阻断页面侧 WebRTC 与本地/公网 ICE 候选探测。" : "已配置禁用 WebRTC，但页面探测未被阻断。"));
    } else if (s.webrtcIceProbed) {
      List<String> leaked = FingerprintEnvironmentPolicy.parseLeakedWebRtcIps(s.webrtcIceIps);
      String iceStatus = safe(s.webrtcIceStatus);
      if (!leaked.isEmpty()) {
        items.add(new Item("webrtc", "WebRTC 防泄漏与 ICE 实测",
            "STUN/ICE 暴露真实 IP：" + String.join(", ", leaked),
            FAIL, "检测到泄露",
            "实测发现非代理直连 IP 候选地址，建议将当前环境 WebRTC 切换为「完全禁用构造器」或核验代理通道。"));
      } else if ("timeout".equals(iceStatus)) {
        items.add(new Item("webrtc", "WebRTC 防泄漏与 ICE 实测",
            "代理兼容 · STUN/ICE 候选收集超时（未完成核验）",
            WARN, "探测超时",
            "WebRTC STUN/ICE 实测在限时内未完成，未能据此确认 0 泄露；请稍后重试或将 WebRTC 设为「完全禁用」。"));
      } else if ("probe-error".equals(iceStatus) || "unsupported".equals(iceStatus)) {
        items.add(new Item("webrtc", "WebRTC 防泄漏与 ICE 实测",
            "代理兼容 · RTCPeerConnection 实测异常（" + iceStatus + "）",
            WARN, "未完成核验",
            "当前页面未能完成 STUN/ICE 实测，无法确认是否存在真实 IP 泄露；如需绝对隔离可切换为「禁止 WebRTC」。"));
      } else {
        String obsText = s.webrtcIceMdnsCount > 0
            ? ("代理兼容 · STUN 实测 0 真实 IP 泄露（仅 " + s.webrtcIceMdnsCount + " 条 .local mDNS）")
            : "代理兼容 · STUN/ICE 实测 0 真实公网与局域网 IP 泄露";
        items.add(new Item("webrtc", "WebRTC 防泄漏与 ICE 实测",
            obsText, PASS, "实测无泄露",
            "已实际发起 RTCPeerConnection + STUN ICE 候选收集，Chromium 原生 DISABLE_NON_PROXIED_UDP 有效阻止了真实 IP 暴露。"));
      }
    } else {
      items.add(new Item("webrtc", "WebRTC 防泄漏",
          "代理兼容模式（Chromium 原生 DISABLE_NON_PROXIED_UDP）",
          PASS, "仅走代理",
          "仅允许经当前环境代理链路通信，阻止直连公网/局域网 UDP 泄露，同时兼容语音/视频通话。"));
    }

    // 10. Function.prototype.toString stealth masking
    String sample = safe(s.toStringSample);
    boolean stealthOk = s.toStringStealthOk && sample.contains("[native code]");
    items.add(new Item("stealth", "toString 隐身伪装",
        sample.isEmpty() ? (stealthOk ? "[native code]" : "未通过") : sample,
        stealthOk ? PASS : FAIL,
        stealthOk ? "无痕迹" : "检测到痕迹",
        stealthOk
            ? "被保护 API 的 Function.prototype.toString 均返回原生 [native code]，未暴露脚本源码。"
            : "包装函数未通过 native code 伪装校验，存在被反爬脚本识别风险。"));

    // 11. Page-level protection summary (Canvas / Audio / ClientRects / 3P Cookie / webdriver)
    List<String> activeGuards = new ArrayList<>();
    List<String> failedGuards = new ArrayList<>();
    checkGuard("Canvas", e.canvasEnabled, s.canvasState, activeGuards, failedGuards);
    checkGuard("OffscreenCanvas", e.canvasEnabled, s.offscreenCanvasState, activeGuards, failedGuards);
    checkGuard("Audio", e.audioEnabled, s.audioState, activeGuards, failedGuards);
    checkGuard("ClientRects", e.clientRectsEnabled, s.clientRectsState, activeGuards, failedGuards);
    if (e.blockThirdPartyCookies) activeGuards.add("屏蔽第三方 Cookie");
    activeGuards.add(s.webdriver ? "webdriver=true(!)" : "webdriver=false");

    String guardSummary = activeGuards.isEmpty() ? "未开启页内微扰防护" : String.join(" · ", activeGuards);
    if (!failedGuards.isEmpty() || s.webdriver) {
      items.add(new Item("guards", "页内防护与自动化标记", guardSummary, FAIL, "异常",
          (s.webdriver ? "navigator.webdriver 暴露为 true；" : "")
              + (failedGuards.isEmpty() ? "" : ("以下防护未在页面观测生效：" + String.join("、", failedGuards) + "。"))));
    } else if (!e.canvasEnabled || !e.audioEnabled || !e.clientRectsEnabled) {
      items.add(new Item("guards", "页内防护与自动化标记", guardSummary, WARN, "部分开启",
          "建议保持 Canvas、Audio 与 ClientRects 全部开启以获得完整防关联微扰。"));
    } else {
      items.add(new Item("guards", "页内防护与自动化标记", guardSummary, PASS, "全部生效",
          "Canvas / OffscreenCanvas / Audio / ClientRects 均已在当前页面实测生效，无 webdriver 痕迹。"));
    }

    // 12. Screen geometry, orientation & CSS pointer/hover form-factor coherence (when observed)
    if (s.screenWidth > 0 && s.screenHeight > 0) {
      String ori = safe(s.screenOrientation);
      String screenDisp = s.screenWidth + "×" + s.screenHeight
          + (s.colorDepth > 0 ? (" · " + s.colorDepth + "-bit") : "")
          + (ori.isEmpty() ? "" : (" · " + ori))
          + "\npointer: " + (s.pointerFine ? "fine" : (s.pointerCoarse ? "coarse" : "none"))
          + " · hover: " + (s.hoverHover ? "hover" : "none");
      if (e.desktop) {
        boolean dimsOk = s.screenWidth >= 1024 && s.screenWidth > s.screenHeight;
        boolean exactSizeOk = e.expectedScreenWidth <= 0 || e.expectedScreenHeight <= 0
            || (s.screenWidth == e.expectedScreenWidth && s.screenHeight == e.expectedScreenHeight);
        boolean oriOk = ori.isEmpty() || ori.startsWith("landscape");
        boolean mediaOk = s.pointerFine && s.hoverHover && !s.pointerCoarse;
        boolean depthOk = s.colorDepth <= 0 || s.colorDepth >= 24;
        if (dimsOk && exactSizeOk && oriOk && mediaOk && depthOk) {
          items.add(new Item("screen", "屏幕形态与指针特性 (screen / matchMedia)", screenDisp, PASS, "已对齐",
              "桌面分辨率、横屏方向与精准鼠标指针（pointer: fine / hover: hover）完全一致，无手机竖屏触控穿帮。"));
        } else {
          List<String> issues = new ArrayList<>();
          if (!dimsOk) issues.add("桌面屏幕尺寸异常（" + s.screenWidth + "×" + s.screenHeight + "）");
          else if (!exactSizeOk) issues.add("预期分辨率 " + e.expectedScreenWidth + "×" + e.expectedScreenHeight + "，实测 " + s.screenWidth + "×" + s.screenHeight);
          if (!oriOk) issues.add("方向暴露为 " + ori);
          if (!mediaOk) issues.add("CSS 媒体查询仍暴露触控形态（pointerFine=" + s.pointerFine + ", pointerCoarse=" + s.pointerCoarse + "）");
          items.add(new Item("screen", "屏幕形态与指针特性 (screen / matchMedia)", screenDisp, FAIL, "形态穿帮",
              String.join("；", issues) + "。"));
        }
      } else {
        items.add(new Item("screen", "屏幕形态与指针特性 (screen / matchMedia)", screenDisp, PASS, "一致",
            "移动端屏幕尺寸与触控指针特征一致。"));
      }
    }

    // 13. WebGPU adapter leak protection (when checked)
    if (s.webgpuChecked) {
      if (!s.webgpuAvailable) {
        items.add(new Item("webgpu", "WebGPU 适配器 (navigator.gpu)", "未暴露可用 WebGPU 适配器", PASS, "无泄露",
            "当前运行环境未开放 WebGPU 适配器，不存在通过 navigator.gpu 泄露真机显卡的风险。"));
      } else {
        String wv = safe(s.webgpuVendor).toLowerCase(Locale.ROOT);
        String wd = safe(s.webgpuDescription);
        String wDisp = (wv.isEmpty() ? "(empty)" : wv) + (wd.isEmpty() ? "" : (" · " + wd));
        boolean mobileLeak = e.desktop && (wv.contains("qualcomm") || wv.contains("arm") || wd.toLowerCase(Locale.ROOT).contains("adreno")
            || wd.toLowerCase(Locale.ROOT).contains("mali") || wd.toLowerCase(Locale.ROOT).contains("swiftshader"));
        boolean vendorMatch = safe(e.expectedWebgpuVendor).isEmpty() || wv.equalsIgnoreCase(safe(e.expectedWebgpuVendor));
        if (!mobileLeak && vendorMatch) {
          items.add(new Item("webgpu", "WebGPU 适配器 (navigator.gpu)", wDisp, PASS, "已对齐",
              "WebGPU 适配器信息与环境 GPU 画像一致，未泄露手机真实显卡。"));
        } else {
          items.add(new Item("webgpu", "WebGPU 适配器 (navigator.gpu)", wDisp, FAIL, "显卡穿帮",
              "WebGPU 适配器与环境画像（" + safe(e.expectedWebgpuVendor) + "）不一致或暴露移动显卡。"));
        }
      }
    }

    // 14. Peripheral stealth & deep micro-perturbation (Battery / Range.getClientRects / measureText)
    if (s.batteryChecked || s.rangeClientRectsOk || s.measureTextOk) {
      List<String> okParts = new ArrayList<>();
      List<String> badParts = new ArrayList<>();
      if (e.desktop && s.batteryChecked) {
        if (s.batteryDesktopClean) okParts.add("桌面电源态 ✓");
        else badParts.add("Battery 暴露移动电量");
      }
      if (e.clientRectsEnabled) {
        if (s.rangeClientRectsOk) okParts.add("Range.getClientRects ✓");
        else badParts.add("Range.getClientRects 未生效");
      }
      if (e.canvasEnabled) {
        if (s.measureTextOk) okParts.add("Canvas.measureText ✓");
        else badParts.add("measureText 未生效");
      }
      String pDisp = okParts.isEmpty() ? (badParts.isEmpty() ? "已检测" : String.join(" · ", badParts)) : String.join(" · ", okParts);
      if (badParts.isEmpty()) {
        items.add(new Item("peripherals", "外设隐身与深度微扰", pDisp, PASS, "已隐身",
            (e.desktop ? "桌面电源/宽带网络/TTS 语音与外设枚举已隐身对齐，" : "")
                + "Range 文本矩形与 Canvas.measureText 深度微扰均已实测生效。"));
      } else {
        items.add(new Item("peripherals", "外设隐身与深度微扰", pDisp, WARN, "部分注意",
            String.join("；", badParts) + "。"));
      }
    }

    // 15. Blank iframe Realm escape protection (when probed)
    if (s.iframeGuardChecked) {
      String sampleText = safe(s.iframeSample);
      if (s.iframeGuardOk) {
        items.add(new Item("iframe", "空白 iframe 防逃逸 (contentWindow)",
            sampleText.isEmpty() ? "子窗口 Realm 已同步对齐" : sampleText, PASS, "防逃逸生效",
            "动态创建的空白/同源 iframe 子窗口已自动同步平台、触控点、屏幕尺寸、指针与 WebGL 画像，无法绕过主页面检测真机。"));
      } else {
        items.add(new Item("iframe", "空白 iframe 防逃逸 (contentWindow)",
            sampleText.isEmpty() ? "子窗口存在属性穿帮" : sampleText, FAIL, "存在逃逸",
            "动态空白 iframe 子窗口未能完全对齐主环境指纹，可能被风控脚本通过 contentWindow 识别真机。"));
      }
    }

    // 16. DedicatedWorker / SharedWorker thread fingerprint consistency (when probed)
    if (s.workerGuardChecked) {
      String wStatus = safe(s.workerGuardStatus);
      String wSample = safe(s.workerSample);
      if ("restricted".equals(wStatus)) {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "已限制新建 Worker · 无泄露" : wSample, PASS, "已禁用新建",
            "当前环境已禁止新建 Worker 与 Service Worker，不存在通过后台线程交叉比对泄露真机的风险。"));
      } else if ("csp-blocked".equals(wStatus)) {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "页面 CSP 限制 Blob Worker · 未核验" : wSample, WARN, "受 CSP 限制",
            "当前页面安全策略阻止了 Blob Worker 探针，未能实测外部同源 Worker 线程是否与主线程一致；可改用「限制新建 Worker」或换页复测。"));
      } else if ("timeout".equals(wStatus)) {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "Worker 探测超时 · 未核验" : wSample, WARN, "探测超时",
            "Worker 探针在限时内未回传结果，未能确认后台线程与主线程指纹是否一致，请稍后重试。"));
      } else if ("probe-error".equals(wStatus)) {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "Worker 探针执行异常 · 未核验" : wSample, WARN, "未完成核验",
            "Worker 探针执行异常，未能完成后台线程与主线程一致性核验。"));
      } else if (s.workerGuardOk) {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "Worker 与主线程画像一致" : wSample, PASS, "与主线程一致",
            "新建同源与 Blob Worker 已自动注入轻量指纹补丁，线程内平台、CPU 核数、语言、OffscreenCanvas/WebGL 与 toString 隐身均与主线程保持一致。"));
      } else {
        items.add(new Item("worker", "Worker 线程一致性 (DedicatedWorker)",
            wSample.isEmpty() ? "Worker 线程存在属性穿帮" : wSample, FAIL, "Worker 穿帮",
            "新建 Worker 线程读取到的平台、CPU 核数、语言或 WebGL 与主线程不一致，可能被高级风控脚本交叉比对识别。"));
      }
    }

    // 17. Geolocation alignment (exit-city CDP sync / custom coordinates / blocked)
    if (s.geolocationChecked) {
      String gMode = FingerprintEnvironmentPolicy.normalizeGeolocationMode(e.geolocationMode);
      String gState = safe(s.geolocationState);
      if (FingerprintEnvironmentPolicy.GEO_BLOCK.equals(gMode)) {
        boolean blocked = "denied".equals(gState);
        items.add(new Item("geolocation", "地理位置保护 (Geolocation)",
            blocked ? "已静默拒绝网页定位请求（PERMISSION_DENIED）" : "定位拒绝未生效（" + gState + "）",
            blocked ? PASS : FAIL,
            blocked ? "已屏蔽" : "未生效",
            blocked ? "网页无法通过 navigator.geolocation 读取设备真实 GPS 坐标。" : "已配置禁止位置访问，但页面读取未返回拒绝。"));
      } else if (FingerprintEnvironmentPolicy.GEO_SYSTEM.equals(gMode)) {
        items.add(new Item("geolocation", "地理位置保护 (Geolocation)",
            "按网站逐次弹窗授权（系统策略）", PASS, "按次授权",
            "未启用模拟坐标；网站请求位置时须经用户逐次确认，建议切换为「跟随出口城市」或固定坐标以防关联。"));
      } else if (!Double.isNaN(s.geolocationLat) && !Double.isNaN(s.geolocationLon)) {
        String obsCoords = String.format(Locale.US, "%.4f, %.4f", s.geolocationLat, s.geolocationLon);
        boolean matchesExp = Double.isNaN(e.expectedGeoLat) || Double.isNaN(e.expectedGeoLon)
            || (Math.abs(s.geolocationLat - e.expectedGeoLat) < 0.05 && Math.abs(s.geolocationLon - e.expectedGeoLon) < 0.05);
        boolean isCustom = FingerprintEnvironmentPolicy.isCustomGeolocationMode(gMode);
        items.add(new Item("geolocation", "地理位置对齐 (Geolocation)",
            obsCoords + (isCustom ? " · 自定义固定坐标" : (exitProfile != null ? (" · 出口 " + exitProfile.countryCode) : " · 自动联动")),
            matchesExp ? PASS : WARN,
            matchesExp ? "已对齐" : "坐标偏差",
            matchesExp
                ? "CDP 与页内 navigator.geolocation 均已同步至目标坐标，零真实 GPS 泄露。"
                : "实测经纬度与目标出口/设定坐标存在偏差，建议重新加载当前页。"));
      } else {
        items.add(new Item("geolocation", "地理位置对齐 (Geolocation)",
            "待核验出口地区后自动同步坐标", WARN, "待同步",
            "出口 IP 地区确认后将自动通过 CDP 同步城市经纬度；也可在指纹设置中指定固定经纬度。"));
      }
    }

    if (e.rustAudit != null) items.add(e.rustAudit);
    int pass = 0, warn = 0, fail = 0;
    for (Item item : items) {
      if (PASS.equals(item.verdict)) pass++;
      else if (WARN.equals(item.verdict)) warn++;
      else fail++;
    }
    int score = Math.max(0, Math.min(100, 100 - fail * 15 - warn * 5));

    String headline;
    if (fail == 0 && warn == 0) {
      headline = "全部 " + items.size() + " 项实测通过"
          + (exitProfile != null ? (" · 与出口 " + exitProfile.countryCode + " 高度一致") : "");
    } else if (fail == 0) {
      headline = "核心检测通过（" + pass + " 项通过，" + warn + " 项注意）";
    } else {
      headline = "发现 " + fail + " 项不一致"
          + (exitMismatch ? "（含出口时区/语言偏差）" : "")
          + " · 建议立即处理";
    }

    String exitLine;
    if (exitProfile != null) {
      exitLine = "当前出口：" + exitProfile.countryCode + "（建议 " + exitProfile.timezone + " · " + exitProfile.locale + "）";
    } else {
      exitLine = "当前出口：地区尚未核验";
    }
    if (!safe(e.deviceProfileLabel).isEmpty()) {
      exitLine += " · 目标画像：" + e.deviceProfileLabel;
    }

    return new Report(score, pass, warn, fail, exitMismatch, headline, exitLine, safe(s.pageUrl), items,
        safe(s.viewportDiag), safe(s.hitTestDiag), presentationValues(e));
  }

  // Preserve the resolved inputs used for this sample, even if the profile changes later.
  private static java.util.Map<String,String> presentationValues(Expected e) {
    java.util.Map<String,String> values = new java.util.LinkedHashMap<>();
    values.put("ua", (e.desktop ? "桌面 " : "移动 ") + safe(e.expectedPlatform));
    values.put("uach", safe(e.expectedPlatform) + " " + safe(e.expectedModel));
    values.put("screen", e.expectedScreenWidth + " × " + e.expectedScreenHeight);
    values.put("cores", e.expectedCores > 0 ? Integer.toString(e.expectedCores) : "跟随系统");
    values.put("memory", e.expectedDeviceMemory > 0 ? e.expectedDeviceMemory + " GB" : "跟随系统");
    values.put("webgl", e.webglMode + " " + safe(e.expectedWebglRenderer));
    values.put("guards", "Canvas " + e.canvasEnabled + " · Audio " + e.audioEnabled + " · ClientRects " + e.clientRectsEnabled);
    values.put("webrtc", e.webrtcMode);
    values.put("worker", "Worker 与页面画像一致");
    values.put("timezone", e.expectedTimezone);
    values.put("language", e.expectedLocaleList);
    values.put("intl", e.expectedLocale);
    values.put("geolocation", e.geolocationMode);
    return values;
  }

  private static void checkGuard(String name, boolean enabled, String state, List<String> ok, List<String> bad) {
    if (!enabled) return;
    if ("page-observed".equals(state)) ok.add(name + " ✓");
    else if ("unsupported".equals(state)) ok.add(name + " (引擎不支持)");
    else bad.add(name);
  }

  private static String baseLang(String tag) {
    int dash = tag.indexOf('-');
    return dash > 0 ? tag.substring(0, dash) : tag;
  }

  private static String formatNumber(double value) {
    if (Math.abs(value - Math.rint(value)) < 0.001) return String.valueOf((long) Math.rint(value));
    return String.format(Locale.US, "%.2f", value);
  }

  private static String safe(String value) {
    return value == null ? "" : value.trim();
  }
}
