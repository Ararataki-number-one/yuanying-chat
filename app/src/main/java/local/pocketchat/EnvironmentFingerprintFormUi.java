package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/**
 * Shared mobile-ergonomic fingerprint & pre-staged Cookies configuration form embedded in both
 * EnvironmentCreationWizard and EnvironmentEditorUi. Exposes only genuinely effective Chromium 158 /
 * CDP / document-start controls with live summary preview and one-tap coherent randomization.
 */
final class EnvironmentFingerprintFormUi {
  private static final SecureRandom RNG = new SecureRandom();

  private static final String[] TZ_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "America/Los_Angeles", "America/New_York", "Asia/Tokyo", "Asia/Singapore",
      "Europe/London", "Europe/Berlin", "Asia/Hong_Kong", "Asia/Taipei", "Asia/Shanghai"
  };
  private static final String[] TZ_LABELS = {
      "基于出口 IP 匹配（推荐）", "跟随手机系统",
      "美国西部 · America/Los_Angeles", "美国东部 · America/New_York",
      "日本 · Asia/Tokyo", "新加坡 · Asia/Singapore",
      "英国 · Europe/London", "德国 · Europe/Berlin",
      "香港 · Asia/Hong_Kong", "台湾 · Asia/Taipei", "中国 · Asia/Shanghai"
  };

  private static final String[] GEO_VALUES = {
      FingerprintEnvironmentPolicy.GEO_AUTO,
      FingerprintEnvironmentPolicy.GEO_BLOCK,
      FingerprintEnvironmentPolicy.GEO_SYSTEM,
      "custom:35.6762,139.6503",
      "custom:37.7749,-122.4194",
      "custom:40.7128,-74.0060",
      "custom:51.5074,-0.1278",
      "custom:1.3521,103.8198",
      "custom:22.3193,114.1694"
  };
  private static final String[] GEO_LABELS = {
      "基于出口 IP 自动匹配（推荐）",
      "禁止网页读取位置（零 GPS 泄露）",
      "跟随系统按次弹窗授权",
      "固定 · 东京 (35.6762, 139.6503)",
      "固定 · 旧金山 (37.7749, -122.4194)",
      "固定 · 纽约 (40.7128, -74.0060)",
      "固定 · 伦敦 (51.5074, -0.1278)",
      "固定 · 新加坡 (1.3521, 103.8198)",
      "固定 · 香港 (22.3193, 114.1694)"
  };

  private static final String[] RES_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      "1920x1080", "2560x1440", "1680x1050", "1600x900", "1440x900", "1366x768", "1280x720"
  };
  private static final String[] RES_LABELS = {
      "跟随设备画像（推荐）",
      "1920 × 1080 (FHD)", "2560 × 1440 (2K)", "1680 × 1050",
      "1600 × 900", "1440 × 900", "1366 × 768", "1280 × 720"
  };

  private static final String[] HW_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "4", "6", "8", "12", "16"
  };
  private static final String[] HW_LABELS = {
      "按设备画像自动（推荐）", "跟随真机", "4 核", "6 核", "8 核", "12 核", "16 核"
  };

  private static final String[] MEM_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "2", "4", "8"
  };
  private static final String[] MEM_LABELS = {
      "按设备画像自动（推荐 · 8 GB）", "跟随真机", "2 GB", "4 GB", "8 GB"
  };

  private static final String[] DNT_VALUES = {
      FingerprintEnvironmentPolicy.DNT_OFF,
      FingerprintEnvironmentPolicy.DNT_ON,
      FingerprintEnvironmentPolicy.DNT_SYSTEM
  };
  private static final String[] DNT_LABELS = {
      "关闭（标准默认）", "开启（发送 DNT=1）", "跟随系统默认"
  };

  private static final String[] WEBGL_VALUES = {
      FingerprintEnvironmentPolicy.WEBGL_REALISTIC,
      FingerprintEnvironmentPolicy.WEBGL_HIDE,
      FingerprintEnvironmentPolicy.WEBGL_OFF
  };
  private static final String[] WEBGL_LABELS = {
      "拟真显卡画像 + 微扰（推荐）", "隐藏 GPU 标识（返回 null）", "关闭 WebGL 保护"
  };

  private static final String[] WEBRTC_VALUES = {
      FingerprintEnvironmentPolicy.WEBRTC_PROXY,
      FingerprintEnvironmentPolicy.WEBRTC_BLOCK
  };
  private static final String[] WEBRTC_LABELS = {
      "仅走代理 · 支持语音（推荐）", "禁止 WebRTC"
  };

  private static final String[] WORKER_VALUES = {"allow", "restrict"};
  private static final String[] WORKER_LABELS = {"允许 · 保持网站兼容", "限制新建 Worker 与后台联网"};

  private static final String[] PROT_VALUES = {"protected", "compatibility"};
  private static final String[] PROT_LABELS = {"保护模式 · 完整隐身防护", "兼容模式 · 允许降级加载"};

  private EnvironmentFingerprintFormUi() {}

  static final class State {
    String osFamily = DeviceProfileCatalog.OS_WINDOWS;
    boolean desktop = true;
    String deviceProfile = "win11-intel-xe";
    String resolutionMode = FingerprintEnvironmentPolicy.MODE_AUTO;
    String localeMode = FingerprintEnvironmentPolicy.MODE_APP;
    String timezoneMode = FingerprintEnvironmentPolicy.MODE_AUTO;
    String geolocationMode = FingerprintEnvironmentPolicy.GEO_AUTO;
    String webrtcMode = FingerprintEnvironmentPolicy.WEBRTC_PROXY;
    String webglMode = FingerprintEnvironmentPolicy.WEBGL_REALISTIC;
    boolean canvas = true;
    boolean audio = true;
    boolean clientRects = true;
    String hardwareMode = FingerprintEnvironmentPolicy.MODE_AUTO;
    String deviceMemoryMode = FingerprintEnvironmentPolicy.MODE_AUTO;
    String doNotTrackMode = FingerprintEnvironmentPolicy.DNT_OFF;
    boolean blockThirdPartyCookies = false;
    String workers = "allow";
    String protection = "protected";
    String seed = ChromiumFingerprintStore.newPreviewSeed();
    boolean seedRotated = false;
    String cookiesText = "";
    boolean summaryExpanded = false;
    boolean advancedExpanded = false;

    static State createDefault(boolean desktop) {
      State s = new State();
      s.desktop = desktop;
      s.osFamily = desktop ? DeviceProfileCatalog.OS_WINDOWS : DeviceProfileCatalog.OS_ANDROID;
      List<DeviceProfileCatalog.Profile> pool = DeviceProfileCatalog.profilesForOs(s.osFamily);
      int idx = Math.floorMod(FingerprintEnvironmentPolicy.stableHash(s.seed, "init:" + s.osFamily), pool.size());
      s.deviceProfile = pool.get(idx).id;
      return s;
    }

    static State fromSpec(ChromiumFingerprintSpec spec, String seed) {
      State s = new State();
      s.applyLoaded(spec, seed);
      return s;
    }

    void applyLoaded(ChromiumFingerprintSpec spec, String loadedSeed) {
      ChromiumFingerprintSpec src = spec == null ? ChromiumFingerprintSpec.defaults() : spec;
      seed = (loadedSeed != null && loadedSeed.matches("[0-9a-f]{64}")) ? loadedSeed : ChromiumFingerprintStore.newPreviewSeed();
      desktop = src.desktop();
      deviceProfile = src.deviceProfile;
      osFamily = desktop ? DeviceProfileCatalog.OS_WINDOWS : DeviceProfileCatalog.OS_ANDROID;
      resolutionMode = src.resolutionMode;
      localeMode = src.localeMode;
      timezoneMode = src.timezoneMode;
      geolocationMode = src.geolocationMode;
      webrtcMode = src.webrtcMode;
      webglMode = src.webglMode;
      canvas = src.canvas;
      audio = src.audio;
      clientRects = src.clientRects;
      hardwareMode = src.hardwareMode;
      deviceMemoryMode = src.deviceMemoryMode;
      doNotTrackMode = src.doNotTrackMode;
      blockThirdPartyCookies = src.blockThirdPartyCookies;
      workers = src.workers;
      protection = src.protection;
      seedRotated = false;
    }

    void selectOs(String nextOs) {
      String clean = DeviceProfileCatalog.OS_ANDROID.equalsIgnoreCase(nextOs)
          ? DeviceProfileCatalog.OS_ANDROID
          : DeviceProfileCatalog.OS_WINDOWS;
      osFamily = clean;
      desktop = DeviceProfileCatalog.isDesktopOs(clean);
      DeviceProfileCatalog.Profile current = DeviceProfileCatalog.findById(deviceProfile);
      if (current == null || !clean.equalsIgnoreCase(DeviceProfileCatalog.osFamilyOf(current))) {
        List<DeviceProfileCatalog.Profile> pool = DeviceProfileCatalog.profilesForOs(clean);
        int idx = Math.floorMod(FingerprintEnvironmentPolicy.stableHash(seed, "os:" + clean), pool.size());
        deviceProfile = pool.get(idx).id;
      }
      if (!desktop) {
        resolutionMode = FingerprintEnvironmentPolicy.MODE_AUTO;
      }
    }

    void randomize() {
      String targetOs = desktop ? DeviceProfileCatalog.OS_WINDOWS : DeviceProfileCatalog.OS_ANDROID;
      osFamily = targetOs;
      String prevProfileId = resolvedProfile().id;
      seed = ChromiumFingerprintStore.newPreviewSeed();
      seedRotated = true;
      DeviceProfileCatalog.Profile picked = DeviceProfileCatalog.randomProfileForOs(targetOs, prevProfileId, RNG);
      deviceProfile = picked.id;
      hardwareMode = FingerprintEnvironmentPolicy.MODE_AUTO;
      deviceMemoryMode = FingerprintEnvironmentPolicy.MODE_AUTO;
      if (desktop) {
        String[] deskRes = {FingerprintEnvironmentPolicy.MODE_AUTO, "1920x1080", "2560x1440", "1680x1050", "1440x900"};
        resolutionMode = deskRes[RNG.nextInt(deskRes.length)];
      } else {
        resolutionMode = FingerprintEnvironmentPolicy.MODE_AUTO;
      }
    }

    DeviceProfileCatalog.Profile resolvedProfile() {
      return DeviceProfileCatalog.resolve(deviceProfile, seed, desktop);
    }

    int effectiveCores() {
      DeviceProfileCatalog.Profile dp = resolvedProfile();
      return FingerprintEnvironmentPolicy.MODE_AUTO.equals(hardwareMode)
          ? dp.hardwareConcurrency
          : FingerprintEnvironmentPolicy.resolveHardwareConcurrency(hardwareMode, seed, desktop);
    }

    int effectiveMemory() {
      DeviceProfileCatalog.Profile dp = resolvedProfile();
      return FingerprintEnvironmentPolicy.resolveDeviceMemory(deviceMemoryMode, dp.deviceMemory);
    }

    int[] effectiveScreen() {
      DeviceProfileCatalog.Profile dp = resolvedProfile();
      return FingerprintEnvironmentPolicy.resolveScreenSize(resolutionMode, dp.screenWidth, dp.screenHeight);
    }

    JSONObject toSpecJson() {
      JSONObject raw = J.obj(
          "schema", 1,
          "engine", "chromium",
          "display", desktop ? "desktop" : "mobile",
          "protection", protection,
          "canvas", canvas,
          "webgl", !FingerprintEnvironmentPolicy.WEBGL_OFF.equals(webglMode),
          "webglMode", webglMode,
          "audio", audio,
          "webrtc", FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(webrtcMode),
          "webrtcMode", webrtcMode,
          "clientRects", clientRects,
          "blockThirdPartyCookies", blockThirdPartyCookies,
          "deviceProfile", deviceProfile,
          "timezoneMode", timezoneMode,
          "localeMode", localeMode,
          "hardwareMode", hardwareMode,
          "deviceMemoryMode", deviceMemoryMode,
          "resolutionMode", resolutionMode,
          "doNotTrackMode", doNotTrackMode,
          "geolocationMode", geolocationMode,
          "workers", workers);
      return ChromiumFingerprintSpec.from(raw).json();
    }

    String digest() {
      return toSpecJson().toString()
          + "|" + (seedRotated ? seed : "")
          + "|" + (cookiesText == null ? "" : cookiesText.trim());
    }
  }

  /** Renders live fingerprint summary + randomize button + OS/profile/region/advanced controls into host. */
  static void renderFingerprintControls(Activity a, LinearLayout host, State state, Runnable onMutate) {
    if (a == null || host == null || state == null) return;
    final Runnable notify = () -> { if (onMutate != null) onMutate.run(); };
    final LinearLayout summarySlot = DesignUi.column(a);
    host.addView(summarySlot, new LinearLayout.LayoutParams(-1, -2));

    final LinearLayout sectionsSlot = DesignUi.column(a);
    host.addView(sectionsSlot, new LinearLayout.LayoutParams(-1, -2));

    final Runnable[] refreshRef = {null};
    Runnable refreshAll = () -> {
      renderSummaryCard(a, summarySlot, state, () -> {
        refreshRef[0].run();
        notify.run();
      });
      renderFormSections(a, sectionsSlot, state, () -> {
        renderSummaryCard(a, summarySlot, state, () -> {
          refreshRef[0].run();
          notify.run();
        });
        notify.run();
      }, () -> {
        refreshRef[0].run();
        notify.run();
      });
    };
    refreshRef[0] = refreshAll;
    refreshAll.run();
  }

  private static void renderSummaryCard(Activity a, LinearLayout slot, State state, Runnable onChanged) {
    slot.removeAllViews();
    int dp = DesignUi.dp(a, 1);
    DeviceProfileCatalog.Profile dpObj = state.resolvedProfile();
    String ver = CefriumEngine.chromiumVersion();
    String ua = dpObj.buildUserAgent(ver);
    int cores = state.effectiveCores();
    int mem = state.effectiveMemory();
    int[] scr = state.effectiveScreen();
    String appLang = AppLanguage.currentUiLanguage(a);

    LinearLayout card = ReferenceUi.modalGroup(a);
    String osShort = osDisplayName(DeviceProfileCatalog.osFamilyOf(dpObj));
    String hwSummary = (cores > 0 ? cores + "核" : "真机") + " · " + (mem > 0 ? mem + "G" : "真机");
    String chromeMajor = ver.contains(".") ? ver.substring(0, ver.indexOf('.')) : ver;
    LinearLayout strip = ReferenceUi.specStrip(a, new String[][]{
        {"操作系统", osShort},
        {"内核版本", "Chrome " + chromeMajor},
        {"硬件配置", hwSummary}
    });
    LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
    stp.setMargins(dp * 12, dp * 12, dp * 12, dp * 4);
    card.addView(strip, stp);

    // Compact key summary rows always visible
    String langShort = shortLocaleLabel(state.localeMode, appLang);
    String tzShort = shortTimezoneLabel(state.timezoneMode);
    String resText = state.desktop
        ? (scr[0] + " × " + scr[1] + (FingerprintEnvironmentPolicy.MODE_AUTO.equals(state.resolutionMode) ? "（画像）" : ""))
        : "移动端自适应";
    String protSep = resText.endsWith("）") ? "· " : " · ";
    ReferenceUi.modalFieldRow(card, "设备画像", dpObj.label, false);
    ReferenceUi.modalFieldRow(card, "语言与时区", langShort + " · " + tzShort, false);
    ReferenceUi.modalFieldRow(card, "分辨率 / 保护",
        resText + protSep + ("protected".equals(state.protection) ? "隐身已开启" : "兼容模式"), false);

    if (state.summaryExpanded) {
      ReferenceUi.modalFieldRow(card, "User-Agent", ua, true);
      ReferenceUi.modalFieldRow(card, "地理位置", shortGeoLabel(state.geolocationMode), false);
      ReferenceUi.modalFieldRow(card, "WebRTC",
          FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(state.webrtcMode) ? "禁止" : "仅走代理（支持语音）", false);
      ReferenceUi.modalFieldRow(card, "WebGL 显卡",
          FingerprintEnvironmentPolicy.WEBGL_OFF.equals(state.webglMode)
              ? "关闭"
              : (FingerprintEnvironmentPolicy.WEBGL_HIDE.equals(state.webglMode)
                  ? "隐藏标识"
                  : dpObj.webgpuDescription() + "（拟真微扰）"), false);
      ReferenceUi.modalFieldRow(card, "画布 / 音频 / Rects",
          (state.canvas ? "Canvas 随机" : "Canvas 关闭")
              + " · " + (state.audio ? "Audio 随机" : "Audio 关闭")
              + " · " + (state.clientRects ? "Rects 随机" : "Rects 关闭"), false);
      ReferenceUi.modalFieldRow(card, "语音与媒体",
          "protected".equals(state.protection) ? "随环境自动协同伪装" : "跟随系统", false);
      ReferenceUi.modalFieldRow(card, "Do Not Track",
          FingerprintEnvironmentPolicy.DNT_ON.equals(state.doNotTrackMode)
              ? "开启 (1)"
              : (FingerprintEnvironmentPolicy.DNT_OFF.equals(state.doNotTrackMode) ? "关闭" : "跟随系统"), false);
      ReferenceUi.modalFieldRow(card, "第三方 Cookie",
          state.blockThirdPartyCookies ? "已屏蔽" : "允许（默认兼容）", false);
      ReferenceUi.modalFieldRow(card, "指纹种子标识",
          "#" + state.seed.substring(0, 8).toUpperCase(Locale.ROOT) + (state.seedRotated ? " · 已刷新" : ""), true);
    }

    // Action footer inside summary card: [展开/收起概要] + [一键随机指纹]
    card.addView(ReferenceUi.modalDivider(a, 12));
    LinearLayout btnRow = DesignUi.row(a);
    btnRow.setGravity(Gravity.CENTER_VERTICAL);
    btnRow.setPadding(dp * 12, dp * 10, dp * 12, dp * 12);

    Button toggleBtn = DesignUi.button(a, state.summaryExpanded ? "收起概要" : "展开完整概要", false, () -> {
      ReferenceUi.hapticTick(btnRow);
      state.summaryExpanded = !state.summaryExpanded;
      renderSummaryCard(a, slot, state, onChanged);
    });
    toggleBtn.setTextSize(13f);
    toggleBtn.setTypeface(ReferenceUi.TYPE_MEDIUM);
    toggleBtn.setTextColor(ReferenceUi.inkPrimary());
    toggleBtn.setMinHeight(dp * 40);
    toggleBtn.setMinimumHeight(dp * 40);
    toggleBtn.setPadding(dp * 14, 0, dp * 14, 0);
    Drawable toggleFace = ReferenceUi.surface(a,
        ReferenceUi.tone(0xfff4f5f8, 0xff222631), 12,
        ReferenceUi.tone(0x14111827, 0x1effffff));
    toggleBtn.setBackground(new AppAppearance.GlassRipple(
        toggleFace, DesignUi.surface(a, Color.WHITE, 12, Color.TRANSPARENT)));
    ReferenceUi.attachPressScale(toggleBtn, 0.95f);
    btnRow.addView(toggleBtn, new LinearLayout.LayoutParams(-2, dp * 40));

    btnRow.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

    Button randBtn = DesignUi.button(a, "一键随机指纹", false, () -> {
      ReferenceUi.hapticConfirm(btnRow);
      state.randomize();
      if (onChanged != null) onChanged.run();
    });
    randBtn.setTextSize(13.5f);
    randBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    randBtn.setTextColor(ReferenceUi.brandBlue());
    randBtn.setMinHeight(dp * 40);
    randBtn.setMinimumHeight(dp * 40);
    randBtn.setPadding(dp * 14, 0, dp * 16, 0);
    Ui.Icon refreshIcon = new Ui.Icon("refresh", ReferenceUi.brandBlue());
    refreshIcon.setBounds(0, 0, dp * 15, dp * 15);
    randBtn.setCompoundDrawables(refreshIcon, null, null, null);
    randBtn.setCompoundDrawablePadding(dp * 6);
    Drawable randFace = ReferenceUi.surface(a,
        ReferenceUi.tone(0xffeef4ff, 0xff1b2638), 12,
        ReferenceUi.tone(0x280067d8, 0x406da4ff));
    randBtn.setBackground(new AppAppearance.GlassRipple(
        randFace, DesignUi.surface(a, Color.WHITE, 12, Color.TRANSPARENT)));
    ReferenceUi.attachPressScale(randBtn, 0.95f);
    btnRow.addView(randBtn, new LinearLayout.LayoutParams(-2, dp * 40));

    card.addView(btnRow, new LinearLayout.LayoutParams(-1, -2));
    slot.addView(card, new LinearLayout.LayoutParams(-1, -2));
  }

  private static void renderFormSections(Activity a, LinearLayout host, State state, Runnable onLightUpdate, Runnable onRebuildAll) {
    host.removeAllViews();
    int dp = DesignUi.dp(a, 1);

    // 1. OS & Device Profile (Windows Desktop vs Android Mobile)
    ReferenceUi.modalSection(host, "系统与设备画像");
    LinearLayout osCard = ReferenceUi.modalGroup(a);

    LinearLayout osBar = DesignUi.row(a);
    osBar.setPadding(dp * 10, dp * 10, dp * 10, dp * 10);
    String[] osCodes = {DeviceProfileCatalog.OS_WINDOWS, DeviceProfileCatalog.OS_ANDROID};
    String[] osLabels = {"Windows · 电脑版", "Android · 手机版"};
    String[] osIcons = {"desktop", "phone"};
    for (int i = 0; i < osCodes.length; i++) {
      final String code = osCodes[i];
      boolean selected = (i == 0 && state.desktop) || (i == 1 && !state.desktop);
      Button pill = new Button(a);
      pill.setAllCaps(false);
      pill.setText(osLabels[i]);
      pill.setSingleLine(true);
      pill.setTextSize(13.5f);
      pill.setTypeface(selected ? ReferenceUi.TYPE_SEMIBOLD : ReferenceUi.TYPE_MEDIUM);
      pill.setTextColor(selected ? ReferenceUi.brandBlue() : ReferenceUi.inkPrimary());
      pill.setMinWidth(0);
      pill.setMinimumWidth(0);
      pill.setMinHeight(dp * 44);
      pill.setMinimumHeight(dp * 44);
      pill.setPadding(dp * 10, 0, dp * 10, 0);
      pill.setGravity(Gravity.CENTER);
      Ui.Icon ico = new Ui.Icon(osIcons[i], selected ? ReferenceUi.brandBlue() : ReferenceUi.secondaryInk());
      ico.setBounds(0, 0, dp * 16, dp * 16);
      pill.setCompoundDrawables(ico, null, null, null);
      pill.setCompoundDrawablePadding(dp * 6);
      Drawable bg = selected
          ? ReferenceUi.surface(a, ReferenceUi.tone(0xffeef4ff, 0xff1b2638), 12, ReferenceUi.tone(0x360067d8, 0x486da4ff))
          : ReferenceUi.surface(a, ReferenceUi.tone(0xfff4f5f8, 0xff222631), 12, ReferenceUi.tone(0x10111827, 0x16ffffff));
      pill.setBackground(new AppAppearance.GlassRipple(bg, DesignUi.surface(a, Color.WHITE, 12, Color.TRANSPARENT)));
      ReferenceUi.attachPressScale(pill, 0.96f);
      pill.setOnClickListener(v -> {
        boolean alreadyTarget = (code.equals(DeviceProfileCatalog.OS_WINDOWS) && state.desktop
            && DeviceProfileCatalog.OS_WINDOWS.equalsIgnoreCase(DeviceProfileCatalog.osFamilyOf(state.resolvedProfile())))
            || (code.equals(DeviceProfileCatalog.OS_ANDROID) && !state.desktop);
        if (alreadyTarget) return;
        ReferenceUi.hapticTick(v);
        state.selectOs(code);
        onRebuildAll.run();
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp * 44, 1f);
      if (i > 0) lp.setMarginStart(dp * 8);
      osBar.addView(pill, lp);
    }
    osCard.addView(osBar, new LinearLayout.LayoutParams(-1, -2));

    // Device profile list filtered to Windows (desktop) or Android (mobile)
    String activeOsPool = state.desktop ? DeviceProfileCatalog.OS_WINDOWS : DeviceProfileCatalog.OS_ANDROID;
    List<String> dpVals = new ArrayList<>();
    List<String> dpLabs = new ArrayList<>();
    for (DeviceProfileCatalog.Profile p : DeviceProfileCatalog.profilesForOs(activeOsPool)) {
      dpVals.add(p.id);
      dpLabs.add(p.label);
    }
    if (!state.desktop) {
      dpVals.add(DeviceProfileCatalog.PROFILE_GENERIC);
      dpLabs.add("通用标准 Android 画像");
    }
    if (DeviceProfileCatalog.PROFILE_AUTO.equals(state.deviceProfile)) {
      dpVals.add(0, DeviceProfileCatalog.PROFILE_AUTO);
      dpLabs.add(0, "按环境自动 · " + state.resolvedProfile().label);
    }
    int curDpIdx = indexOrAppend(dpVals, dpLabs, state.deviceProfile, state.resolvedProfile().label);
    final ReferenceControls.SelectorRow[] dpRow = {null};
    dpRow[0] = ReferenceUi.modalSelectorRow(osCard, state.desktop ? "desktop" : "phone",
        "设备与显卡画像", dpLabs.get(curDpIdx), true, () ->
            ChromiumFingerprintUi.showChoiceSheet(a, (state.desktop ? "Windows 电脑" : "Android 手机") + "设备画像", dpLabs,
                indexOrAppend(dpVals, dpLabs, state.deviceProfile, state.resolvedProfile().label), picked -> {
                  state.deviceProfile = dpVals.get(picked);
                  dpRow[0].setValue(dpLabs.get(picked), true);
                  onLightUpdate.run();
                }));

    if (state.desktop) {
      List<String> resVals = new ArrayList<>(Arrays.asList(RES_VALUES));
      List<String> resLabs = new ArrayList<>(Arrays.asList(RES_LABELS));
      int curResIdx = indexOrAppend(resVals, resLabs, state.resolutionMode, state.resolutionMode);
      final ReferenceControls.SelectorRow[] resRow = {null};
      resRow[0] = ReferenceUi.modalSelectorRow(osCard, "window", "屏幕分辨率", resLabs.get(curResIdx), curResIdx != 0, () ->
          ChromiumFingerprintUi.showChoiceSheet(a, "桌面屏幕分辨率", resLabs,
              indexOrAppend(resVals, resLabs, state.resolutionMode, state.resolutionMode), picked -> {
                state.resolutionMode = resVals.get(picked);
                resRow[0].setValue(resLabs.get(picked), picked != 0);
                onLightUpdate.run();
              }));
    }
    host.addView(osCard, new LinearLayout.LayoutParams(-1, -2));

    // 2. Language, Timezone & Geolocation
    ReferenceUi.modalSection(host, "语言、时区与位置");
    LinearLayout regionCard = ReferenceUi.modalGroup(a);

    List<String> locVals = new ArrayList<>();
    List<String> locLabs = new ArrayList<>();
    locVals.add(FingerprintEnvironmentPolicy.MODE_APP);
    locLabs.add("跟随应用语言（中文随应用，其余英文）");
    locVals.add(FingerprintEnvironmentPolicy.MODE_AUTO);
    locLabs.add("基于出口 IP 自动匹配");
    locVals.add(FingerprintEnvironmentPolicy.MODE_SYSTEM);
    locLabs.add("跟随手机系统");
    for (FingerprintEnvironmentPolicy.LanguagePreset p : FingerprintEnvironmentPolicy.LANGUAGE_PRESETS) {
      locVals.add(p.code);
      locLabs.add(p.label);
    }
    int curLocIdx = indexOrAppend(locVals, locLabs, state.localeMode, "自定义 · " + state.localeMode.replace(",", " > "));
    final ReferenceControls.SelectorRow[] locRow = {null};
    locRow[0] = ReferenceUi.modalSelectorRow(regionCard, "language", "浏览器语言",
        locLabs.get(curLocIdx), curLocIdx != 0, () ->
            ChromiumFingerprintUi.showChoiceSheet(a, "浏览器语言（Accept-Language）", locLabs,
                indexOrAppend(locVals, locLabs, state.localeMode, "自定义 · " + state.localeMode.replace(",", " > ")),
                picked -> {
                  state.localeMode = locVals.get(picked);
                  locRow[0].setValue(locLabs.get(picked), picked != 0);
                  onLightUpdate.run();
                }, "自定义多语言优先级列表…", () -> showCustomLocaleDialog(a, state.localeMode, custom -> {
                  state.localeMode = custom;
                  int idx = indexOrAppend(locVals, locLabs, custom, "自定义 · " + custom.replace(",", " > "));
                  locRow[0].setValue(locLabs.get(idx), true);
                  onLightUpdate.run();
                })));

    List<String> tzVals = new ArrayList<>(Arrays.asList(TZ_VALUES));
    List<String> tzLabs = new ArrayList<>(Arrays.asList(TZ_LABELS));
    int curTzIdx = indexOrAppend(tzVals, tzLabs, state.timezoneMode, "自定义 · " + state.timezoneMode);
    final ReferenceControls.SelectorRow[] tzRow = {null};
    tzRow[0] = ReferenceUi.modalSelectorRow(regionCard, "globe", "时区", tzLabs.get(curTzIdx), curTzIdx != 0, () ->
        ChromiumFingerprintUi.showChoiceSheet(a, "时区（原生 CDP）", tzLabs,
            indexOrAppend(tzVals, tzLabs, state.timezoneMode, "自定义 · " + state.timezoneMode),
            picked -> {
              state.timezoneMode = tzVals.get(picked);
              tzRow[0].setValue(tzLabs.get(picked), picked != 0);
              onLightUpdate.run();
            }, "输入自定义 IANA 时区…", () -> showCustomTimezoneDialog(a, state.timezoneMode, custom -> {
              state.timezoneMode = custom;
              int idx = indexOrAppend(tzVals, tzLabs, custom, "自定义 · " + custom);
              tzRow[0].setValue(tzLabs.get(idx), true);
              onLightUpdate.run();
            })));

    List<String> geoVals = new ArrayList<>(Arrays.asList(GEO_VALUES));
    List<String> geoLabs = new ArrayList<>(Arrays.asList(GEO_LABELS));
    int curGeoIdx = indexOrAppend(geoVals, geoLabs, state.geolocationMode,
        "自定义 · " + state.geolocationMode.replace("custom:", ""));
    final ReferenceControls.SelectorRow[] geoRow = {null};
    geoRow[0] = ReferenceUi.modalSelectorRow(regionCard, "pin", "地理位置", geoLabs.get(curGeoIdx), curGeoIdx != 0, () ->
        ChromiumFingerprintUi.showChoiceSheet(a, "地理位置（CDP + JS）", geoLabs,
            indexOrAppend(geoVals, geoLabs, state.geolocationMode, "自定义 · " + state.geolocationMode.replace("custom:", "")),
            picked -> {
              state.geolocationMode = geoVals.get(picked);
              geoRow[0].setValue(geoLabs.get(picked), picked != 0);
              onLightUpdate.run();
            }, "输入自定义经纬度坐标…", () -> ChromiumFingerprintUi.showCustomGeoDialog(a, state.geolocationMode, custom -> {
              state.geolocationMode = custom;
              int idx = indexOrAppend(geoVals, geoLabs, custom, "自定义 · " + custom.replace("custom:", ""));
              geoRow[0].setValue(geoLabs.get(idx), true);
              onLightUpdate.run();
            })));
    host.addView(regionCard, new LinearLayout.LayoutParams(-1, -2));

    // 3. Advanced Fingerprint Controls (collapsible to keep creation lightweight & editing super fast)
    ReferenceUi.modalSection(host, "高级指纹设置");
    LinearLayout advCard = ReferenceUi.modalGroup(a);

    LinearLayout advHeader = DesignUi.row(a);
    advHeader.setGravity(Gravity.CENTER_VERTICAL);
    advHeader.setPadding(dp * 14, dp * 12, dp * 14, dp * 12);
    advHeader.setMinimumHeight(dp * 52);
    advHeader.setBackground(new AppAppearance.GlassRipple(null, DesignUi.surface(a, Color.WHITE, 0, Color.TRANSPARENT)));
    ImageView advIcon = new ImageView(a);
    advIcon.setImageDrawable(new Ui.Icon("shield", ReferenceUi.greenInk()));
    advIcon.setPadding(dp * 6, dp * 6, dp * 6, dp * 6);
    advIcon.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0xfff1fbf5, 0xff13221c), 9, ReferenceUi.tone(0x200f7344, 0x3334d38b)));
    advHeader.addView(advIcon, new LinearLayout.LayoutParams(dp * 32, dp * 32));

    LinearLayout advTitles = DesignUi.column(a);
    TextView advTitle = ReferenceUi.crisp(ReferenceUi.workspaceText(a, "WebRTC / WebGL / 硬件与画布防护", 14, ReferenceUi.inkPrimary(), true));
    advTitle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    TextView advSub = ReferenceUi.crisp(ReferenceUi.workspaceText(a, buildAdvancedSummary(state), 12, ReferenceUi.secondaryInk(), false));
    advSub.setMaxLines(2);
    advTitles.addView(advTitle, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-1, -2);
    subLp.topMargin = dp * 2;
    advTitles.addView(advSub, subLp);
    LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, -2, 1f);
    titleLp.setMarginStart(dp * 12);
    titleLp.setMarginEnd(dp * 8);
    advHeader.addView(advTitles, titleLp);

    TextView expandBadge = ReferenceUi.crisp(ReferenceUi.workspaceText(a,
        state.advancedExpanded ? "收起" : "展开", 12, ReferenceUi.brandBlue(), true));
    expandBadge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    expandBadge.setPadding(dp * 9, dp * 4, dp * 9, dp * 4);
    expandBadge.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0xffeef4ff, 0xff1b2638), 999, Color.TRANSPARENT));
    advHeader.addView(expandBadge, new LinearLayout.LayoutParams(-2, -2));
    advHeader.setOnClickListener(v -> {
      ReferenceUi.hapticTick(v);
      state.advancedExpanded = !state.advancedExpanded;
      onRebuildAll.run();
    });
    advCard.addView(advHeader, new LinearLayout.LayoutParams(-1, -2));

    if (state.advancedExpanded) {
      int curWebrtc = indexOf(WEBRTC_VALUES, state.webrtcMode, 0);
      final ReferenceControls.SelectorRow[] webrtcRow = {null};
      webrtcRow[0] = ReferenceUi.modalSelectorRow(advCard, "globe", "WebRTC 策略",
          WEBRTC_LABELS[curWebrtc], curWebrtc != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "WebRTC 网络策略", Arrays.asList(WEBRTC_LABELS),
                  indexOf(WEBRTC_VALUES, state.webrtcMode, 0), picked -> {
                    state.webrtcMode = WEBRTC_VALUES[picked];
                    webrtcRow[0].setValue(WEBRTC_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      int curWebgl = indexOf(WEBGL_VALUES, state.webglMode, 0);
      final ReferenceControls.SelectorRow[] webglRow = {null};
      webglRow[0] = ReferenceUi.modalSelectorRow(advCard, "image", "WebGL 图像与 Info",
          WEBGL_LABELS[curWebgl], curWebgl != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "WebGL 显卡指纹策略", Arrays.asList(WEBGL_LABELS),
                  indexOf(WEBGL_VALUES, state.webglMode, 0), picked -> {
                    state.webglMode = WEBGL_VALUES[picked];
                    webglRow[0].setValue(WEBGL_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      int curHw = indexOf(HW_VALUES, state.hardwareMode, 0);
      final ReferenceControls.SelectorRow[] hwRow = {null};
      hwRow[0] = ReferenceUi.modalSelectorRow(advCard, "cpu", "硬件并发数（CPU）",
          HW_LABELS[curHw], curHw != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "硬件并发数（CPU 核数）", Arrays.asList(HW_LABELS),
                  indexOf(HW_VALUES, state.hardwareMode, 0), picked -> {
                    state.hardwareMode = HW_VALUES[picked];
                    hwRow[0].setValue(HW_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      List<String> memVals = new ArrayList<>(Arrays.asList(MEM_VALUES));
      List<String> memLabs = new ArrayList<>(Arrays.asList(MEM_LABELS));
      int curMem = indexOrAppend(memVals, memLabs, state.deviceMemoryMode, state.deviceMemoryMode + " GB");
      final ReferenceControls.SelectorRow[] memRow = {null};
      memRow[0] = ReferenceUi.modalSelectorRow(advCard, "cpu", "设备内存（RAM）",
          memLabs.get(curMem), curMem != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "设备内存（navigator.deviceMemory）", memLabs,
                  indexOrAppend(memVals, memLabs, state.deviceMemoryMode, state.deviceMemoryMode + " GB"), picked -> {
                    state.deviceMemoryMode = memVals.get(picked);
                    memRow[0].setValue(memLabs.get(picked), picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      int curDnt = indexOf(DNT_VALUES, state.doNotTrackMode, 0);
      final ReferenceControls.SelectorRow[] dntRow = {null};
      dntRow[0] = ReferenceUi.modalSelectorRow(advCard, "shield", "Do Not Track (DNT)",
          DNT_LABELS[curDnt], curDnt != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "Do Not Track", Arrays.asList(DNT_LABELS),
                  indexOf(DNT_VALUES, state.doNotTrackMode, 0), picked -> {
                    state.doNotTrackMode = DNT_VALUES[picked];
                    dntRow[0].setValue(DNT_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      CompoundButton canvasSw = ReferenceUi.modalSwitchRow(advCard, "shield", "Canvas 画布随机微扰", state.canvas);
      canvasSw.setOnCheckedChangeListener((b, c) -> {
        state.canvas = c;
        advSub.setText(buildAdvancedSummary(state));
        onLightUpdate.run();
      });

      CompoundButton audioSw = ReferenceUi.modalSwitchRow(advCard, "audio", "AudioContext 音频微扰", state.audio);
      audioSw.setOnCheckedChangeListener((b, c) -> {
        state.audio = c;
        advSub.setText(buildAdvancedSummary(state));
        onLightUpdate.run();
      });

      CompoundButton rectSw = ReferenceUi.modalSwitchRow(advCard, "grid", "Client Rects 亚像素微扰", state.clientRects);
      rectSw.setOnCheckedChangeListener((b, c) -> {
        state.clientRects = c;
        advSub.setText(buildAdvancedSummary(state));
        onLightUpdate.run();
      });

      CompoundButton cookieSw = ReferenceUi.modalSwitchRow(advCard, "filter", "屏蔽第三方 Cookie", state.blockThirdPartyCookies);
      cookieSw.setOnCheckedChangeListener((b, c) -> {
        state.blockThirdPartyCookies = c;
        advSub.setText(buildAdvancedSummary(state));
        onLightUpdate.run();
      });

      int curWorker = indexOf(WORKER_VALUES, state.workers, 0);
      final ReferenceControls.SelectorRow[] workerRow = {null};
      workerRow[0] = ReferenceUi.modalSelectorRow(advCard, "cpu", "Worker 与后台联网",
          WORKER_LABELS[curWorker], curWorker != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "Worker 与后台联网", Arrays.asList(WORKER_LABELS),
                  indexOf(WORKER_VALUES, state.workers, 0), picked -> {
                    state.workers = WORKER_VALUES[picked];
                    workerRow[0].setValue(WORKER_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));

      int curProt = indexOf(PROT_VALUES, state.protection, 0);
      final ReferenceControls.SelectorRow[] protRow = {null};
      protRow[0] = ReferenceUi.modalSelectorRow(advCard, "settings", "内核保护模式",
          PROT_LABELS[curProt], curProt != 0, () ->
              ChromiumFingerprintUi.showChoiceSheet(a, "内核保护模式", Arrays.asList(PROT_LABELS),
                  indexOf(PROT_VALUES, state.protection, 0), picked -> {
                    state.protection = PROT_VALUES[picked];
                    protRow[0].setValue(PROT_LABELS[picked], picked != 0);
                    advSub.setText(buildAdvancedSummary(state));
                    onLightUpdate.run();
                  }));
    }
    host.addView(advCard, new LinearLayout.LayoutParams(-1, -2));

    ReferenceUi.modalFooterNote(host,
        "Speech Voices、媒体设备枚举与电池状态在保护模式下自动协同伪装；TLS/HTTP2 复用内置原生 Chromium 158，私网扫描由地址策略自动阻断。");
  }

  /** Renders optional pre-staged Cookies editor card (JSON or Netscape format) with live count badge. */
  static EditText renderCookiesSection(Activity a, LinearLayout host, State state, Runnable onMutate) {
    if (a == null || host == null || state == null) return null;
    int dp = DesignUi.dp(a, 1);
    ReferenceUi.modalSection(host, "预置 Cookies（可选）");
    LinearLayout card = ReferenceUi.modalGroup(a);
    card.setPadding(dp * 14, dp * 12, dp * 14, dp * 12);

    LinearLayout headRow = DesignUi.row(a);
    headRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView lbl = ReferenceUi.crisp(ReferenceUi.workspaceText(a, "导入会话 Cookies", 14, ReferenceUi.inkPrimary(), true));
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    headRow.addView(lbl, new LinearLayout.LayoutParams(0, -2, 1f));

    TextView statusBadge = ReferenceUi.crisp(ReferenceUi.workspaceText(a, "", 12, ReferenceUi.secondaryInk(), true));
    statusBadge.setPadding(dp * 8, dp * 3, dp * 8, dp * 3);
    headRow.addView(statusBadge, new LinearLayout.LayoutParams(-2, -2));
    card.addView(headRow, new LinearLayout.LayoutParams(-1, -2));

    EditText input = new EditText(a);
    input.setBackground(new ReferenceUi.FieldWell(a));
    input.setTextColor(ReferenceUi.inkPrimary());
    input.setHintTextColor(ReferenceUi.secondaryInk());
    input.setHint("可选粘贴 Cookie-Editor / AdsPower JSON 或 Netscape 格式，打开此环境时自动导入");
    input.setTextSize(12.5f);
    ReferenceUi.mono(input);
    input.setSingleLine(false);
    input.setMinLines(3);
    input.setMaxLines(5);
    input.setGravity(Gravity.TOP | Gravity.START);
    input.setPadding(dp * 12, dp * 10, dp * 12, dp * 10);
    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(262144)});
    if (state.cookiesText != null && !state.cookiesText.isEmpty()) {
      input.setText(state.cookiesText);
    }
    LinearLayout.LayoutParams inpLp = new LinearLayout.LayoutParams(-1, -2);
    inpLp.topMargin = dp * 8;
    card.addView(input, inpLp);

    LinearLayout btnRow = DesignUi.row(a);
    btnRow.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(-1, -2);
    brLp.topMargin = dp * 8;

    Button pasteBtn = ReferenceUi.link(a, "从剪贴板粘贴", () -> {
      ReferenceUi.hapticTick(btnRow);
      String clip = readClipboard(a);
      if (clip.isEmpty()) {
        ReferenceUi.message(a, "预置 Cookies", "剪贴板为空，请先复制 JSON 或 Netscape 格式的 Cookie 文本。");
        return;
      }
      input.setText(clip);
      input.setSelection(input.length());
    });
    pasteBtn.setTextSize(12.5f);
    pasteBtn.setTextColor(ReferenceUi.brandBlue());
    pasteBtn.setMinHeight(dp * 38);
    pasteBtn.setMinimumHeight(dp * 38);
    pasteBtn.setPadding(dp * 10, 0, dp * 10, 0);
    pasteBtn.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0xffeef4ff, 0xff1b2638), 9, Color.TRANSPARENT));
    btnRow.addView(pasteBtn, new LinearLayout.LayoutParams(-2, dp * 38));

    btnRow.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

    Button clearBtn = ReferenceUi.link(a, "清空", () -> {
      ReferenceUi.hapticTick(btnRow);
      input.setText("");
    });
    clearBtn.setTextSize(12.5f);
    clearBtn.setMinHeight(dp * 38);
    clearBtn.setMinimumHeight(dp * 38);
    clearBtn.setPadding(dp * 10, 0, dp * 6, 0);
    btnRow.addView(clearBtn, new LinearLayout.LayoutParams(-2, dp * 38));
    card.addView(btnRow, brLp);

    Runnable updateBadge = () -> {
      String raw = input.getText().toString().trim();
      state.cookiesText = raw;
      clearBtn.setEnabled(!raw.isEmpty());
      clearBtn.setTextColor(raw.isEmpty() ? ReferenceUi.secondaryInk() : ReferenceUi.redInk());
      clearBtn.setAlpha(raw.isEmpty() ? 0.55f : 1f);
      if (raw.isEmpty()) {
        statusBadge.setText("留空跳过");
        statusBadge.setTextColor(ReferenceUi.secondaryInk());
        statusBadge.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0xfff1f3f6, 0xff252935), 999, Color.TRANSPARENT));
      } else {
        List<BrowserCookieCodec.Entry> parsed = BrowserCookieCodec.parseImport(raw);
        if (parsed.isEmpty()) {
          statusBadge.setText("格式未识别");
          statusBadge.setTextColor(ReferenceUi.amberInk());
          statusBadge.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0x1af59e0b, 0x2af59e0b), 999, Color.TRANSPARENT));
        } else {
          statusBadge.setText(a.getString(R.string.cookie_count_recognized, parsed.size()));
          statusBadge.setTextColor(ReferenceUi.greenInk());
          statusBadge.setBackground(ReferenceUi.surface(a, ReferenceUi.tone(0x1810b981, 0x2810b981), 999, Color.TRANSPARENT));
        }
      }
    };
    updateBadge.run();
    input.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
      @Override public void afterTextChanged(Editable s) {
        updateBadge.run();
        if (onMutate != null) onMutate.run();
      }
    });

    host.addView(card, new LinearLayout.LayoutParams(-1, -2));
    return input;
  }

  /** Stages parsed Cookies into SecretStore so BrowserActivity injects them cleanly into CefriumProfile. */
  static int stageCookiesIfPresent(Context envContext, String rawCookiesText) throws Exception {
    return stageCookiesIfPresent(envContext, null, rawCookiesText);
  }

  /** Stages parsed Cookies bound to the environment identity into SecretStore. */
  static int stageCookiesIfPresent(Context envContext, EnvironmentSpec.Identity identity,
                                   String rawCookiesText) throws Exception {
    if (envContext == null || rawCookiesText == null || rawCookiesText.trim().isEmpty()) return 0;
    List<BrowserCookieCodec.Entry> parsed = BrowserCookieCodec.parseImport(rawCookiesText);
    if (parsed.isEmpty()) return 0;
    EnvironmentBundleManager.stageCookies(envContext, identity, parsed);
    return parsed.size();
  }

  static void showCustomLocaleDialog(Activity a, String currentMode, java.util.function.Consumer<String> onSelected) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    String initial = FingerprintEnvironmentPolicy.isCustomLocaleMode(currentMode) ? currentMode : "en-US,en";
    ReferenceUi.Modal modal = new ReferenceUi.Modal(a, "自定义浏览器语言列表").asSheet();
    modal.note("输入逗号分隔的 BCP-47 语言优先级（如 en-US,ja-JP,zh-CN），将同步到 Accept-Language 与 navigator.languages。");
    LinearLayout card = ReferenceUi.modalGroup(a);
    EditText input = ReferenceUi.mono(ReferenceUi.modalInput(card, "语言标签", initial, "例如：en-US,en", true));
    modal.body.addView(card, new LinearLayout.LayoutParams(-1, -2));
    TextView err = ReferenceUi.modalErrorBanner(modal.body);
    modal.buttons("取消", modal::dismiss, "确定", () -> {
      String norm = FingerprintEnvironmentPolicy.normalizeLocaleList(input.getText().toString());
      if (norm.isEmpty()) {
        ReferenceUi.fieldError(input, err, "请输入有效的 BCP-47 语言标签，例如 en-US 或 ja-JP,en-US。");
        modal.resize();
        return;
      }
      modal.dismiss();
      if (onSelected != null) onSelected.accept(norm);
    });
    modal.show();
  }

  static void showCustomTimezoneDialog(Activity a, String currentMode, java.util.function.Consumer<String> onSelected) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    String initial = FingerprintEnvironmentPolicy.isValidIanaTimezone(currentMode) ? currentMode : "America/Los_Angeles";
    ReferenceUi.Modal modal = new ReferenceUi.Modal(a, "自定义 IANA 时区").asSheet();
    modal.note("输入标准 IANA 时区名称（如 America/New_York、Europe/Paris、Asia/Seoul），将通过 Chromium CDP 原生生效。");
    LinearLayout card = ReferenceUi.modalGroup(a);
    EditText input = ReferenceUi.mono(ReferenceUi.modalInput(card, "IANA 时区", initial, "例如：Asia/Tokyo", true));
    modal.body.addView(card, new LinearLayout.LayoutParams(-1, -2));
    TextView err = ReferenceUi.modalErrorBanner(modal.body);
    modal.buttons("取消", modal::dismiss, "确定", () -> {
      String tz = input.getText().toString().trim();
      if (!FingerprintEnvironmentPolicy.isValidIanaTimezone(tz)) {
        ReferenceUi.fieldError(input, err, "请输入有效的 IANA 时区，例如 America/Los_Angeles 或 Asia/Tokyo。");
        modal.resize();
        return;
      }
      modal.dismiss();
      if (onSelected != null) onSelected.accept(tz);
    });
    modal.show();
  }

  static String osDisplayName(String osFamily) {
    if (DeviceProfileCatalog.OS_MACOS.equalsIgnoreCase(osFamily)) return "macOS";
    if (DeviceProfileCatalog.OS_LINUX.equalsIgnoreCase(osFamily)) return "Linux";
    if (DeviceProfileCatalog.OS_ANDROID.equalsIgnoreCase(osFamily)) return "Android";
    return "Windows";
  }

  private static String buildAdvancedSummary(State s) {
    String rtc = FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(s.webrtcMode) ? "WebRTC 禁止" : "WebRTC 代理";
    String gl = FingerprintEnvironmentPolicy.WEBGL_OFF.equals(s.webglMode)
        ? "WebGL 关闭"
        : (FingerprintEnvironmentPolicy.WEBGL_HIDE.equals(s.webglMode) ? "WebGL 隐藏" : "WebGL 拟真");
    int count = (s.canvas ? 1 : 0) + (s.audio ? 1 : 0) + (s.clientRects ? 1 : 0);
    String dnt = FingerprintEnvironmentPolicy.DNT_ON.equals(s.doNotTrackMode) ? " · DNT 开" : "";
    return rtc + " · " + gl + " · 画布/音频/Rects " + count + "/3" + dnt;
  }

  private static String shortLocaleLabel(String mode, String appLang) {
    if (FingerprintEnvironmentPolicy.MODE_APP.equals(mode)) {
      String eff = FingerprintEnvironmentPolicy.resolveAppBrowserLocale(appLang);
      return "跟随应用(" + eff + ")";
    }
    if (FingerprintEnvironmentPolicy.MODE_AUTO.equals(mode)) return "跟随出口 IP";
    if (FingerprintEnvironmentPolicy.MODE_SYSTEM.equals(mode)) return "跟随系统";
    return mode;
  }

  private static String shortTimezoneLabel(String mode) {
    if (FingerprintEnvironmentPolicy.MODE_AUTO.equals(mode)) return "跟随出口 IP";
    if (FingerprintEnvironmentPolicy.MODE_SYSTEM.equals(mode)) return "跟随系统";
    return mode;
  }

  private static String shortGeoLabel(String mode) {
    if (FingerprintEnvironmentPolicy.GEO_AUTO.equals(mode)) return "基于出口 IP 匹配";
    if (FingerprintEnvironmentPolicy.GEO_BLOCK.equals(mode)) return "禁止网页读取";
    if (FingerprintEnvironmentPolicy.GEO_SYSTEM.equals(mode)) return "跟随系统授权";
    return "固定坐标 · " + mode.replace("custom:", "");
  }

  private static int indexOf(String[] values, String target, int fallback) {
    for (int i = 0; i < values.length; i++) if (values[i].equals(target)) return i;
    return fallback;
  }

  private static int indexOrAppend(List<String> values, List<String> labels, String target, String customLabel) {
    for (int i = 0; i < values.size(); i++) if (values.get(i).equals(target)) return i;
    if (target != null && !target.isEmpty()) {
      values.add(target);
      labels.add(customLabel);
      return values.size() - 1;
    }
    return 0;
  }

  private static String readClipboard(Context c) {
    try {
      ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm == null || !cm.hasPrimaryClip()) return "";
      ClipData clip = cm.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0) return "";
      CharSequence seq = clip.getItemAt(0).coerceToText(c);
      return seq == null ? "" : seq.toString().trim();
    } catch (RuntimeException ignored) {
      return "";
    }
  }
}
