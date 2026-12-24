package local.pocketchat;

import android.content.Context;
import java.security.SecureRandom;
import java.util.List;
import org.json.JSONObject;

/**
 * Shared mobile-ergonomic fingerprint & pre-staged Cookies configuration form embedded in both
 * EnvironmentCreationWizard and EnvironmentEditorUi. Exposes only genuinely effective Chromium 158 /
 * CDP / document-start controls with live summary preview and one-tap coherent randomization.
 */
final class EnvironmentFingerprintFormUi {
  private static final SecureRandom RNG = new SecureRandom();

  static final String[] TZ_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "America/Los_Angeles", "America/New_York", "Asia/Tokyo", "Asia/Singapore",
      "Europe/London", "Europe/Berlin", "Asia/Hong_Kong", "Asia/Taipei", "Asia/Shanghai"
  };
  static final String[] TZ_LABELS = {
      "基于出口 IP 匹配（推荐）", "跟随手机系统",
      "美国西部 · America/Los_Angeles", "美国东部 · America/New_York",
      "日本 · Asia/Tokyo", "新加坡 · Asia/Singapore",
      "英国 · Europe/London", "德国 · Europe/Berlin",
      "香港 · Asia/Hong_Kong", "台湾 · Asia/Taipei", "中国 · Asia/Shanghai"
  };

  static final String[] GEO_VALUES = {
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
  static final String[] GEO_LABELS = {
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

  static final String[] RES_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      "1920x1080", "2560x1440", "1680x1050", "1600x900", "1440x900", "1366x768", "1280x720"
  };
  static final String[] RES_LABELS = {
      "跟随设备画像（推荐）",
      "1920 × 1080 (FHD)", "2560 × 1440 (2K)", "1680 × 1050",
      "1600 × 900", "1440 × 900", "1366 × 768", "1280 × 720"
  };

  static final String[] HW_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "4", "6", "8", "12", "16"
  };
  static final String[] HW_LABELS = {
      "按设备画像自动（推荐）", "跟随真机", "4 核", "6 核", "8 核", "12 核", "16 核"
  };

  static final String[] MEM_VALUES = {
      FingerprintEnvironmentPolicy.MODE_AUTO,
      FingerprintEnvironmentPolicy.MODE_SYSTEM,
      "2", "4", "8"
  };
  static final String[] MEM_LABELS = {
      "按设备画像自动（推荐 · 8 GB）", "跟随真机", "2 GB", "4 GB", "8 GB"
  };

  static final String[] DNT_VALUES = {
      FingerprintEnvironmentPolicy.DNT_OFF,
      FingerprintEnvironmentPolicy.DNT_ON,
      FingerprintEnvironmentPolicy.DNT_SYSTEM
  };
  static final String[] DNT_LABELS = {
      "关闭（标准默认）", "开启（发送 DNT=1）", "跟随系统默认"
  };

  static final String[] WEBGL_VALUES = {
      FingerprintEnvironmentPolicy.WEBGL_REALISTIC,
      FingerprintEnvironmentPolicy.WEBGL_HIDE,
      FingerprintEnvironmentPolicy.WEBGL_OFF
  };
  static final String[] WEBGL_LABELS = {
      "拟真显卡画像 + 微扰（推荐）", "隐藏 GPU 标识（返回 null）", "关闭 WebGL 保护"
  };

  static final String[] WEBRTC_VALUES = {
      FingerprintEnvironmentPolicy.WEBRTC_PROXY,
      FingerprintEnvironmentPolicy.WEBRTC_BLOCK
  };
  static final String[] WEBRTC_LABELS = {
      "仅走代理 · 支持语音（推荐）", "禁止 WebRTC"
  };

  static final String[] WORKER_VALUES = {"allow", "restrict"};
  static final String[] WORKER_LABELS = {"允许 · 保持网站兼容", "限制新建 Worker 与后台联网"};

  static final String[] PROT_VALUES = {"protected", "compatibility"};
  static final String[] PROT_LABELS = {"保护模式 · 完整隐身防护", "兼容模式 · 允许降级加载"};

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

}
