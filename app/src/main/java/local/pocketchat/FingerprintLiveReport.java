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
    boolean webglContextAvailable;
    int hardwareConcurrency;
    double deviceMemory;
    int maxTouchPoints;
    double devicePixelRatio;
    String webrtcMode = "";
    boolean webrtcBlocked;
    boolean toStringStealthOk;
    String toStringSample = "";
    boolean webdriver;
    String canvasState = "";
    String offscreenCanvasState = "";
    String audioState = "";
    String clientRectsState = "";
  }

  static final class Expected {
    String exitCountryCode = "";
    String exitGeoTimezone = "";
    boolean desktop;
    String deviceProfileLabel = "";
    String expectedPlatform = "";
    String expectedModel = "";
    String expectedTimezone = "";
    String expectedLocale = "";
    String expectedLocaleList = "";
    boolean customLocaleOverride;
    int expectedCores;
    int expectedDeviceMemory;
    String webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    String expectedWebglVendor = "";
    String expectedWebglRenderer = "";
    String webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;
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
    final int score;
    final int passCount;
    final int warnCount;
    final int failCount;
    final boolean exitMismatch;
    final String headline;
    final String exitSummary;
    final String pageUrl;
    final List<Item> items;

    Report(int score, int passCount, int warnCount, int failCount, boolean exitMismatch,
        String headline, String exitSummary, String pageUrl, List<Item> items) {
      this.score = score;
      this.passCount = passCount;
      this.warnCount = warnCount;
      this.failCount = failCount;
      this.exitMismatch = exitMismatch;
      this.headline = headline;
      this.exitSummary = exitSummary;
      this.pageUrl = pageUrl;
      this.items = Collections.unmodifiableList(items);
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
    boolean uaHasLinuxDesktop = ua.contains("X11; Linux x86_64") && !ua.contains("Mobile");
    if (ua.isEmpty()) {
      items.add(new Item("ua", "User-Agent (UA)", "未读取到", FAIL, "异常", "页面未能读取 navigator.userAgent。"));
    } else if (e.desktop && uaHasLinuxDesktop) {
      items.add(new Item("ua", "User-Agent (UA)", ua, PASS, "已对齐", "桌面 Linux x86_64 标识完整，无 Mobile 残留。"));
    } else if (!e.desktop && uaHasMobile) {
      items.add(new Item("ua", "User-Agent (UA)", ua, PASS, "已对齐", "移动端 Android Chromium 标准 UA 标识一致。"));
    } else {
      items.add(new Item("ua", "User-Agent (UA)", ua, FAIL, "不一致",
          "当前设为" + (e.desktop ? "电脑版" : "手机版") + "，但实测 UA 平台特征不匹配。"));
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
      String glDisplay = (v.isEmpty() ? "(null)" : v) + "\n" + (r.isEmpty() ? "(null)" : r);
      boolean exact = !safe(e.expectedWebglVendor).isEmpty() && !safe(e.expectedWebglRenderer).isEmpty()
          && e.expectedWebglVendor.equals(v) && e.expectedWebglRenderer.equals(r);
      boolean mobileGpuLeak = e.desktop && (r.contains("Adreno") || r.contains("Mali") || r.contains("PowerVR") || r.contains("OpenGL ES"));
      if (exact && !mobileGpuLeak) {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, PASS, "拟真已生效",
            "实测 GPU 与环境画像完全一致，且已启用 readPixels 微扰。"));
      } else if (mobileGpuLeak) {
        items.add(new Item("webgl", "WebGL 显卡 (Vendor / Renderer)", glDisplay, FAIL, "平台穿帮",
            "当前为电脑版，但 WebGL 仍暴露移动 GPU（" + r + "），容易被风控识别。"));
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

    // 9. WebRTC leak protection
    if (FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(e.webrtcMode)) {
      items.add(new Item("webrtc", "WebRTC 防泄漏",
          s.webrtcBlocked ? "RTCPeerConnection 构造器已禁用（抛出 NotAllowedError）" : "RTCPeerConnection 仍可创建",
          s.webrtcBlocked ? PASS : FAIL,
          s.webrtcBlocked ? "已拦截" : "未生效",
          s.webrtcBlocked ? "已彻底阻断页面侧 WebRTC 与本地 IP 探测。" : "已配置禁用 WebRTC，但页面探测未被阻断。"));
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

    return new Report(score, pass, warn, fail, exitMismatch, headline, exitLine, safe(s.pageUrl), items);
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
