package local.pocketchat;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.TimeZone;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Translate only fields shared by Chromium, the Rust evaluator and iPad's FingerprintProfile. */
final class PortableFingerprint {
  private PortableFingerprint() {}

  static JSONObject export(ChromiumFingerprintSpec spec, String seed, String version) {
    DeviceProfileCatalog.Profile dp = DeviceProfileCatalog.resolve(spec.deviceProfile, seed, spec.desktop());
    // iPad does not offer Linux. Translate the entire preset, including its UA and GPU.
    if (DeviceProfileCatalog.OS_LINUX.equals(dp.platform)) {
      DeviceProfileCatalog.Profile mapped = DeviceProfileCatalog.defaultProfileForOs(DeviceProfileCatalog.OS_WINDOWS);
      for (DeviceProfileCatalog.Profile candidate : DeviceProfileCatalog.profilesForOs(DeviceProfileCatalog.OS_WINDOWS)) {
        if (candidate.webgpuVendor().equals(dp.webgpuVendor())) {
          mapped = candidate;
          break;
        }
      }
      dp = mapped;
    }
    int cores = FingerprintEnvironmentPolicy.resolveHardwareConcurrency(spec.hardwareMode, seed, spec.desktop());
    int memory = FingerprintEnvironmentPolicy.resolveDeviceMemory(spec.deviceMemoryMode, dp.deviceMemory);
    int[] size = FingerprintEnvironmentPolicy.resolveScreenSize(spec.desktop() ? spec.resolutionMode : "",
        dp.screenWidth, dp.screenHeight);
    String locale = FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode, "", Locale.getDefault().toLanguageTag());
    String zone = FingerprintEnvironmentPolicy.resolveEffectiveTimezone(spec.timezoneMode, "", "");
    String os = !dp.desktop ? "Android" : "macOS".equals(dp.platform) ? "macOS" : "Windows 11";
    // A fresh portable seed keeps local Chromium storage identities out of the file.
    return J.obj("os", os, "customAgent", "", "presetAgent", dp.buildUserAgent(version),
        "platform", dp.jsPlatform(), "cpu", cores > 0 && !"auto".equals(spec.hardwareMode) ? cores : dp.hardwareConcurrency,
        "memory", memory > 0 ? memory : dp.deviceMemory, "width", size[0], "height", size[1], "dpr", dp.dpr,
        "languages", new JSONArray(Arrays.asList((locale.isEmpty() ? "en-US" : locale).split(","))),
        "timeZone", zone.isEmpty() || "Etc/UTC".equals(zone) ? "UTC" : zone,
        "vendor", dp.webglVendor, "renderer", dp.webglRenderer,
        "seed", new java.security.SecureRandom().nextLong() & Long.MAX_VALUE,
        "canvas", spec.canvas, "webGL", spec.webgl, "audio", spec.audio, "rects", spec.clientRects,
        "media", true, "fonts", true, "dnt", "on".equals(spec.doNotTrackMode),
        "rtc", spec.webrtcBlocked() ? "disabled" : "relay");
  }

  static boolean hasControl(String text) {
    return text.codePoints().anyMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
  }

  private static int integer(JSONObject fp, String key) throws JSONException {
    Object value = fp.get(key);
    if (!(value instanceof Number) || ((Number) value).doubleValue() != ((Number) value).intValue())
      throw new JSONException("Invalid integer field");
    return ((Number) value).intValue();
  }

  static ChromiumFingerprintSpec restore(JSONObject fp) throws JSONException {
    // Android's org.json getters coerce strings and numbers. Swift Codable requires exact types.
    for (String key : new String[]{"canvas", "webGL", "audio", "rects", "media", "fonts", "dnt"}) {
      if (!(fp.opt(key) instanceof Boolean)) throw new JSONException("Invalid protection field");
    }
    for (String key : new String[]{"platform", "vendor", "renderer", "customAgent", "presetAgent"}) {
      if ("presetAgent".equals(key) && fp.isNull(key)) continue;
      if (!(fp.opt(key) instanceof String)) throw new JSONException("Invalid profile field");
      String value = fp.getString(key);
      if ("customAgent".equals(key) && value.isEmpty()) continue;
      if (value.trim().isEmpty() || value.codePointCount(0, value.length()) > 1024 || hasControl(value)
          || (key.endsWith("Agent") && !value.matches("[ -~]+")))
        throw new JSONException("Invalid profile field");
    }
    String os = fp.getString("os");
    String rtc = fp.getString("rtc");
    String zone = fp.getString("timeZone");
    int width = integer(fp, "width"), height = integer(fp, "height");
    int cores = integer(fp, "cpu"), memory = integer(fp, "memory");
    double dpr = fp.getDouble("dpr");
    // UInt64 above Long.MAX_VALUE is exposed as a Double by Android. Never reuse the imported seed.
    double seed = fp.getDouble("seed");
    JSONArray languages = fp.getJSONArray("languages");
    if (!Arrays.asList("iPadOS", "Android", "macOS", "Windows 11").contains(os)
        || !("disabled".equals(rtc) || "relay".equals(rtc))
        || cores < 1 || cores > 128 || memory < 1 || memory > 128
        || width < 240 || width > 16384 || height < 240 || height > 16384
        || !(fp.opt("dpr") instanceof Number) || !(dpr >= .5 && dpr <= 8)
        || languages.length() < 1 || languages.length() > 16
        || !Arrays.asList(TimeZone.getAvailableIDs()).contains(zone)
        || !(fp.opt("seed") instanceof Number) || seed < 0 || seed > 0x1.0p64 || seed != Math.floor(seed)) {
      throw new JSONException("Invalid portable fingerprint");
    }
    LinkedHashSet<String> locale = new LinkedHashSet<>();
    for (int i = 0; i < languages.length(); i++) {
      String tag = languages.getString(i);
      if (!(languages.opt(i) instanceof String) || tag.length() > 64 || !tag.matches("[A-Za-z]{2,8}(-[A-Za-z0-9]{1,8})*"))
        throw new JSONException("Invalid locale");
      // Chromium accepts fewer BCP 47 variations than iPad. Keep the longest supported prefix.
      while (!FingerprintEnvironmentPolicy.isValidLocaleTag(tag) && tag.contains("-"))
        tag = tag.substring(0, tag.lastIndexOf('-'));
      if (locale.size() < 6 && FingerprintEnvironmentPolicy.isValidLocaleTag(tag)) locale.add(tag);
    }
    String family = "Android".equals(os) ? "Android" : "Windows 11".equals(os) ? "Windows" : "macOS";
    DeviceProfileCatalog.Profile selected = DeviceProfileCatalog.defaultProfileForOs(family);
    for (DeviceProfileCatalog.Profile candidate : DeviceProfileCatalog.profilesForOs(family)) {
      if (candidate.webglRenderer.equals(fp.getString("renderer"))) {
        selected = candidate;
        if (candidate.screenWidth == width && candidate.screenHeight == height && candidate.dpr == dpr) break;
      }
    }
    String resolution = width + "x" + height;
    return ChromiumFingerprintSpec.from(J.obj("display", selected.desktop ? "desktop" : "mobile",
        "deviceProfile", selected.id, "canvas", fp.getBoolean("canvas"), "audio", fp.getBoolean("audio"),
        "webgl", fp.getBoolean("webGL"), "clientRects", fp.getBoolean("rects"),
        "webrtcMode", "disabled".equals(rtc) ? "block" : "proxy", "doNotTrackMode", fp.getBoolean("dnt") ? "on" : "off",
        "hardwareMode", FingerprintEnvironmentPolicy.isValidHardwareMode(""+cores) ? ""+cores : "auto",
        "deviceMemoryMode", FingerprintEnvironmentPolicy.isValidDeviceMemoryMode(""+memory) ? ""+memory : "auto",
        "resolutionMode", selected.desktop && FingerprintEnvironmentPolicy.isValidResolutionMode(resolution) ? resolution : "auto",
        "timezoneMode", "UTC".equals(zone) ? "Etc/UTC" : zone,
        "localeMode", locale.isEmpty() ? FingerprintEnvironmentPolicy.MODE_APP : String.join(",", locale)));
  }

  static FingerprintLiveReport.Item audit(ChromiumFingerprintSpec spec, DeviceProfileCatalog.Profile dp,
      FingerprintLiveReport.Expected expected, FingerprintLiveReport.Snapshot live) {
    if (!PocketRustCore.isNativeActive()) return null;
    // Omit host-controlled and missing observations. Never pass URLs, ICE addresses or location.
    JSONObject profile = J.obj("os", spec.desktop() ? "windows11" : "android", "seed", 0,
        "platform", dp.jsPlatform(), "screen_width", expected.expectedScreenWidth,
        "screen_height", expected.expectedScreenHeight, "webgl_vendor", dp.webglVendor,
        "webgl_renderer", dp.webglRenderer, "hardware_concurrency", Math.max(1, expected.expectedCores),
        "device_memory_gb", Math.max(1, expected.expectedDeviceMemory),
        "timezone", expected.expectedTimezone.isEmpty() ? "UTC" : expected.expectedTimezone);
    JSONObject measured = new JSONObject();
    try {
      if (!live.platform.isEmpty()) measured.put("platform", live.platform);
      if (expected.expectedCores > 0 && live.hardwareConcurrency > 0)
        measured.put("hardwareConcurrency", live.hardwareConcurrency);
      if (expected.expectedDeviceMemory > 0 && live.deviceMemory > 0)
        measured.put("deviceMemory", live.deviceMemory);
      if (!expected.expectedTimezone.isEmpty() && !live.timezone.isEmpty()) measured.put("timezone", live.timezone);
      if (spec.desktop() && live.screenWidth > 0 && live.screenHeight > 0)
        measured.put("screenWidth", live.screenWidth).put("screenHeight", live.screenHeight);
      if (FingerprintEnvironmentPolicy.WEBGL_REALISTIC.equals(spec.webglMode) && !live.webglRenderer.isEmpty())
        measured.put("webglVendor", live.webglVendor).put("webglRenderer", live.webglRenderer);
    } catch (JSONException invalid) {
      return null;
    }
    JSONObject audit = PocketRustCore.evaluateFingerprintSelfCheck(profile.toString(), measured.toString());
    if (audit == null || measured.length() == 0) return null;
    int pass = audit.optInt("pass"), fail = audit.optInt("fail");
    if (pass + fail == 0) return null;
    return new FingerprintLiveReport.Item("rust", "Rust 指纹交叉核验",
        pass + " / " + (pass + fail) + " 项一致", fail == 0 ? FingerprintLiveReport.PASS : FingerprintLiveReport.WARN,
        fail == 0 ? "一致" : "有差异", "仅比较当前配置与网页实测均可用的字段。");
  }
}
