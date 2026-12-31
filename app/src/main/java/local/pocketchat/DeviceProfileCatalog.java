package local.pocketchat;

import java.util.*;

/** Coherent real-world device profile catalog (UA-CH model/OS, GPU ANGLE, CPU cores, W3C deviceMemory, DPR). */
final class DeviceProfileCatalog {
  private DeviceProfileCatalog() {}

  static final String PROFILE_AUTO = "auto";
  static final String PROFILE_GENERIC = "generic";
  static final String OS_WINDOWS = "Windows";
  static final String OS_MACOS = "macOS";
  static final String OS_LINUX = "Linux";
  static final String OS_ANDROID = "Android";
  static final String[] OS_FAMILIES = {OS_WINDOWS, OS_MACOS, OS_LINUX, OS_ANDROID};

  static final class Profile {
    final String id;
    final String label;
    final boolean desktop;
    final String platform;
    final String platformVersion;
    final String architecture;
    final String bitness;
    final String model;
    final String uaPlatformToken;
    final int hardwareConcurrency;
    final int deviceMemory;
    final int screenWidth;
    final int screenHeight;
    final double dpr;
    final String webglVendor;
    final String webglRenderer;

    Profile(String id, String label, boolean desktop, String platform, String platformVersion,
        String architecture, String bitness, String model, String uaPlatformToken,
        int hardwareConcurrency, int deviceMemory, int screenWidth, int screenHeight, double dpr,
        String webglVendor, String webglRenderer) {
      this.id = id;
      this.label = label;
      this.desktop = desktop;
      this.platform = platform;
      this.platformVersion = platformVersion;
      this.architecture = architecture;
      this.bitness = bitness;
      this.model = model;
      this.uaPlatformToken = uaPlatformToken;
      this.hardwareConcurrency = hardwareConcurrency;
      this.deviceMemory = deviceMemory;
      this.screenWidth = screenWidth;
      this.screenHeight = screenHeight;
      this.dpr = dpr;
      this.webglVendor = webglVendor;
      this.webglRenderer = webglRenderer;
    }

    String buildUserAgent(String chromiumVersion) {
      String ver = chromiumVersion == null || chromiumVersion.isEmpty() ? "158.0.8127.18" : chromiumVersion;
      if (desktop) {
        return "Mozilla/5.0 (" + uaPlatformToken + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + ver + " Safari/537.36";
      }
      return "Mozilla/5.0 (" + uaPlatformToken + ") AppleWebKit/537.36 (KHTML, like Gecko) Chrome/" + ver + " Mobile Safari/537.36";
    }

    String jsPlatform() {
      if (!desktop) return "Linux armv8l";
      if ("Windows".equalsIgnoreCase(platform)) return "Win32";
      if ("macOS".equalsIgnoreCase(platform)) return "MacIntel";
      return "Linux x86_64";
    }

    String webgpuVendor() {
      String v = webglVendor == null ? "" : webglVendor.toLowerCase(Locale.ROOT);
      if (v.contains("apple")) return "apple";
      if (v.contains("nvidia")) return "nvidia";
      if (v.contains("amd")) return "amd";
      if (v.contains("intel")) return "intel";
      if (v.contains("qualcomm")) return "qualcomm";
      if (v.contains("arm")) return "arm";
      return desktop ? "intel" : "qualcomm";
    }

    String webgpuArchitecture() {
      String r = webglRenderer == null ? "" : webglRenderer.toLowerCase(Locale.ROOT);
      if (r.contains("apple m3")) return "metal-3";
      if (r.contains("apple m2") || r.contains("apple m1")) return "metal-3";
      if (r.contains("rtx 40")) return "ada-lovelace";
      if (r.contains("0x0000164e") || r.contains("navi2")) return "rdna-2";
      if (r.contains("navi3")) return "rdna-3";
      if (r.contains("iris") || r.contains("uhd graphics 770")) return "gen-12lp";
      if (r.contains("adreno")) return "adreno-7xx";
      if (r.contains("mali")) return "valhall";
      return "";
    }

    String webgpuDescription() {
      if (webglRenderer == null || webglRenderer.isEmpty()) return "";
      int open = webglRenderer.indexOf(',');
      int close = webglRenderer.lastIndexOf(',');
      if (open < 0 || close <= open) return webglRenderer;
      String gpu = webglRenderer.substring(open + 1, close).trim();
      // ANGLE's driver, bus and shader details are not part of the adapter name.
      if (gpu.startsWith("ANGLE Metal Renderer: ")) gpu = gpu.substring("ANGLE Metal Renderer: ".length());
      for (String suffix : new String[]{" (0x", "/PCIe/", " (radeonsi,"}) {
        int index = gpu.indexOf(suffix);
        if (index > 0) return gpu.substring(0, index);
      }
      return gpu;
    }
  }

  private static final Profile GENERIC_MOBILE = new Profile(
      PROFILE_GENERIC, "通用 Android · 标准缩减 UA", false,
      "Android", "10.0.0", "arm", "64", "K", "Linux; Android 10; K",
      8, 8, 412, 915, 2.625,
      "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)");

  private static final Profile GENERIC_DESKTOP = new Profile(
      PROFILE_GENERIC, "通用 Linux 桌面 · 标准 x86_64", true,
      "Linux", "6.6.0", "x86", "64", "", "X11; Linux x86_64",
      8, 8, 1920, 1080, 1.0,
      "Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) UHD Graphics 770 (ADL-S GT1), OpenGL 4.6)");

  static final List<Profile> MOBILE_PROFILES = Collections.unmodifiableList(Arrays.asList(
      new Profile("pixel-9", "Google Pixel 9 · Android 15", false,
          "Android", "15.0.0", "arm", "64", "Pixel 9", "Linux; Android 10; K",
          8, 8, 412, 915, 2.625,
          "Google Inc. (ARM)", "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)"),
      new Profile("galaxy-s24", "Samsung Galaxy S24 · Android 14", false,
          "Android", "14.0.0", "arm", "64", "SM-S921B", "Linux; Android 10; K",
          8, 8, 360, 780, 3.0,
          "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
      new Profile("oneplus-13", "OnePlus 13 · Android 15", false,
          "Android", "15.0.0", "arm", "64", "CPH2653", "Linux; Android 10; K",
          8, 8, 412, 919, 3.5,
          "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
      new Profile("xiaomi-14", "Xiaomi 14 · Android 14", false,
          "Android", "14.0.0", "arm", "64", "23127PN0CG", "Linux; Android 10; K",
          8, 8, 400, 890, 3.0,
          "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 750, OpenGL ES 3.2)"),
      new Profile("pixel-8a", "Google Pixel 8a · Android 14", false,
          "Android", "14.0.0", "arm", "64", "Pixel 8a", "Linux; Android 10; K",
          8, 8, 412, 915, 2.625,
          "Google Inc. (ARM)", "ANGLE (ARM, Mali-G715, OpenGL ES 3.2)"),
      new Profile("xperia-1-vi", "Sony Xperia 1 VI · Android 14", false,
          "Android", "14.0.0", "arm", "64", "XQ-EC72", "Linux; Android 10; K",
          8, 8, 360, 780, 3.0,
          "Google Inc. (Qualcomm)", "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)")
  ));

  static final List<Profile> DESKTOP_PROFILES = Collections.unmodifiableList(Arrays.asList(
      new Profile("win11-rtx-4060", "Windows 11 · NVIDIA RTX 4060", true,
          "Windows", "15.0.0", "x86", "64", "", "Windows NT 10.0; Win64; x64",
          16, 8, 2560, 1440, 1.0,
          "Google Inc. (NVIDIA)", "ANGLE (NVIDIA, NVIDIA GeForce RTX 4060 (0x00002882) Direct3D11 vs_5_0 ps_5_0, D3D11)"),
      new Profile("win11-intel-xe", "Windows 11 · Intel Iris Xe", true,
          "Windows", "15.0.0", "x86", "64", "", "Windows NT 10.0; Win64; x64",
          8, 8, 1920, 1080, 1.0,
          "Google Inc. (Intel)", "ANGLE (Intel, Intel(R) Iris(R) Xe Graphics (0x000046A6) Direct3D11 vs_5_0 ps_5_0, D3D11)"),
      new Profile("win11-amd-rx", "Windows 11 · AMD Radeon RX", true,
          "Windows", "15.0.0", "x86", "64", "", "Windows NT 10.0; Win64; x64",
          12, 8, 1920, 1080, 1.0,
          "Google Inc. (AMD)", "ANGLE (AMD, AMD Radeon(TM) Graphics (0x0000164E) Direct3D11 vs_5_0 ps_5_0, D3D11)"),
      new Profile("win11-intel-uhd", "Windows 11 · Intel UHD 770", true,
          "Windows", "15.0.0", "x86", "64", "", "Windows NT 10.0; Win64; x64",
          8, 8, 1920, 1080, 1.0,
          "Google Inc. (Intel)", "ANGLE (Intel, Intel(R) UHD Graphics 770 (0x00004680) Direct3D11 vs_5_0 ps_5_0, D3D11)"),
      new Profile("macos-m3", "macOS 14 · Apple M3", true,
          "macOS", "14.5.0", "arm", "64", "", "Macintosh; Intel Mac OS X 10_15_7",
          8, 8, 1512, 982, 2.0,
          "Google Inc. (Apple)", "ANGLE (Apple, ANGLE Metal Renderer: Apple M3, Unspecified Version)"),
      new Profile("macos-m2", "macOS 14 · Apple M2", true,
          "macOS", "14.4.1", "arm", "64", "", "Macintosh; Intel Mac OS X 10_15_7",
          8, 8, 1440, 900, 2.0,
          "Google Inc. (Apple)", "ANGLE (Apple, ANGLE Metal Renderer: Apple M2, Unspecified Version)"),
      new Profile("linux-intel-xe", "Linux 桌面 · Intel Iris Xe", true,
          "Linux", "6.6.0", "x86", "64", "", "X11; Linux x86_64",
          8, 8, 1920, 1080, 1.0,
          "Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) Iris(R) Xe Graphics (TGL GT2), OpenGL 4.6)"),
      new Profile("linux-nvidia-4060", "Linux 桌面 · NVIDIA RTX 4060", true,
          "Linux", "6.8.0", "x86", "64", "", "X11; Linux x86_64",
          16, 8, 2560, 1440, 1.0,
          "Google Inc. (NVIDIA Corporation)", "ANGLE (NVIDIA Corporation, NVIDIA GeForce RTX 4060/PCIe/SSE2, OpenGL 4.6)"),
      new Profile("linux-amd-navi", "Linux 桌面 · AMD Radeon", true,
          "Linux", "6.6.0", "x86", "64", "", "X11; Linux x86_64",
          12, 8, 1920, 1080, 2.0,
          "Google Inc. (AMD)", "ANGLE (AMD, AMD Radeon Graphics (radeonsi, navi31, LLVM 17.0.6), OpenGL 4.6)"),
      new Profile("linux-intel-uhd", "Linux 桌面 · Intel UHD 770", true,
          "Linux", "6.5.0", "x86", "64", "", "X11; Linux x86_64",
          8, 8, 1920, 1080, 1.0,
          "Google Inc. (Intel)", "ANGLE (Intel, Mesa Intel(R) UHD Graphics 770 (ADL-S GT1), OpenGL 4.6)")
  ));

  private static final Map<String, Profile> BY_ID = buildIndex();

  private static Map<String, Profile> buildIndex() {
    Map<String, Profile> m = new LinkedHashMap<>();
    for (Profile p : MOBILE_PROFILES) m.put(p.id, p);
    for (Profile p : DESKTOP_PROFILES) m.put(p.id, p);
    return Collections.unmodifiableMap(m);
  }

  static boolean isValidProfileId(String id) {
    if (id == null) return false;
    return PROFILE_AUTO.equals(id) || PROFILE_GENERIC.equals(id) || BY_ID.containsKey(id);
  }

  static Profile resolve(String requestedId, String seed, boolean desktop) {
    if (PROFILE_GENERIC.equals(requestedId)) {
      return desktop ? GENERIC_DESKTOP : GENERIC_MOBILE;
    }
    if (requestedId != null && !PROFILE_AUTO.equals(requestedId)) {
      Profile exact = BY_ID.get(requestedId);
      if (exact != null && exact.desktop == desktop) return exact;
    }
    List<Profile> pool = desktop ? DESKTOP_PROFILES : MOBILE_PROFILES;
    int h = FingerprintEnvironmentPolicy.stableHash(seed, desktop ? "device:desktop" : "device:mobile");
    return pool.get(Math.floorMod(h, pool.size()));
  }

  static List<Profile> profilesForMode(boolean desktop) {
    return desktop ? DESKTOP_PROFILES : MOBILE_PROFILES;
  }

  static boolean isDesktopOs(String osFamily) {
    return !OS_ANDROID.equalsIgnoreCase(osFamily == null ? "" : osFamily.trim());
  }

  static String osFamilyOf(Profile profile) {
    if (profile == null || !profile.desktop) return OS_ANDROID;
    if (OS_WINDOWS.equalsIgnoreCase(profile.platform)) return OS_WINDOWS;
    if (OS_MACOS.equalsIgnoreCase(profile.platform)) return OS_MACOS;
    return OS_LINUX;
  }

  static Profile findById(String id) {
    return id == null ? null : BY_ID.get(id);
  }

  static List<Profile> profilesForOs(String osFamily) {
    String target = osFamily == null ? "" : osFamily.trim();
    if (OS_ANDROID.equalsIgnoreCase(target)) return MOBILE_PROFILES;
    List<Profile> out = new ArrayList<>();
    for (Profile p : DESKTOP_PROFILES) {
      if (p.platform.equalsIgnoreCase(target)) out.add(p);
    }
    return out.isEmpty() ? DESKTOP_PROFILES : Collections.unmodifiableList(out);
  }

  static Profile defaultProfileForOs(String osFamily) {
    List<Profile> list = profilesForOs(osFamily);
    return list.isEmpty() ? GENERIC_DESKTOP : list.get(0);
  }

  static Profile randomProfileForOs(String osFamily, String excludeId, Random rng) {
    List<Profile> list = profilesForOs(osFamily);
    if (list.isEmpty()) return isDesktopOs(osFamily) ? GENERIC_DESKTOP : GENERIC_MOBILE;
    if (list.size() == 1) return list.get(0);
    Random r = rng == null ? new Random() : rng;
    List<Profile> candidates = new ArrayList<>(list.size());
    for (Profile p : list) {
      if (excludeId == null || !excludeId.equals(p.id)) candidates.add(p);
    }
    if (candidates.isEmpty()) candidates.addAll(list);
    return candidates.get(r.nextInt(candidates.size()));
  }
}
