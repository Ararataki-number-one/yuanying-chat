package local.pocketchat;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

/** The only Java/JNI boundary. Never log inputs, native errors, exception text or library paths. */
final class PocketRustCore {
  private PocketRustCore() {}

  private static native String nativeVersion();
  private static native String nativeCleanSubscriptionUrl(String raw);
  private static native String nativeExtractSubscriptionUrls(String text);
  private static native String nativeParseSubscriptionPayload(String text);
  private static native String nativeCompileFingerprint(String profile);
  private static native String nativeEvaluateFingerprintSelfCheck(String profile, String observed);
  private static native String nativeSealBundleV2(String json, String passphrase);
  private static native String nativeOpenBundleV2(String sealed, String passphrase);
  private static native String nativeGenerateTotp(String secret, long seconds);
  private static native String nativeCheckAdblockUrl(String url);

  private static final class Library {
    static final JSONObject VERSION = load();
    static volatile boolean active = VERSION != null;

    // Desktop JVM tests use an absolute path to the freshly compiled DLL. ART only loads the APK library.
    @SuppressWarnings("UnsafeDynamicallyLoadedCode")
    private static void loadHostTestLibrary(String path) {
      System.load(path);
    }

    private static JSONObject load() {
      try {
        String path = "Dalvik".equals(System.getProperty("java.vm.name")) ? ""
            : System.getProperty("pocketchat.rust.lib", "");
        if (path.isEmpty()) System.loadLibrary("pocket_core");
        else loadHostTestLibrary(path);
        JSONObject version = (JSONObject) data(nativeVersion());
        if (version == null || !"direct-jni".equals(version.optString("abi"))
            || !"pocket-core-rust".equals(version.optString("engine"))
            || !version.optString("version").matches("[0-9]+\\.[0-9]+\\.[0-9]+")
            || version.optJSONArray("modules") == null) return null;
        return version;
      } catch (Exception | LinkageError unavailable) {
        return null;
      }
    }
  }

  static boolean isNativeActive() { return Library.active; }

  static String statusSummary() {
    return isNativeActive() ? "Rust 内核 " + Library.VERSION.optString("version") + " · 已激活 (JNI)"
        : "Rust 内核未加载 · Java 兼容模式";
  }

  static String modulesSummary() {
    if (!isNativeActive()) return "跨端 PCENV.v2 不可用";
    JSONArray modules = Library.VERSION.optJSONArray("modules");
    StringBuilder summary = new StringBuilder();
    for (int i = 0; i < modules.length(); i++) {
      if (i > 0) summary.append(" · ");
      summary.append(modules.optString(i));
    }
    return summary.toString();
  }

  private static Object data(String json) throws Exception {
    if (json == null) return null;
    JSONObject envelope = new JSONObject(json);
    return Boolean.TRUE.equals(envelope.opt("ok")) ? envelope.opt("data") : null;
  }

  private interface Call { String run(); }

  private static <T> T invoke(Call call, Class<T> type) {
    if (!isNativeActive()) return null;
    try {
      return type.cast(data(call.run()));
    } catch (LinkageError incompatible) {
      Library.active = false;
    } catch (Exception invalid) {
      // A rejected request doesn't disable unrelated features.
    }
    return null;
  }

  static String cleanSubscriptionUrl(String raw) {
    return invoke(() -> nativeCleanSubscriptionUrl(raw), String.class);
  }

  static JSONArray extractSubscriptionUrls(String raw) {
    return invoke(() -> nativeExtractSubscriptionUrls(raw), JSONArray.class);
  }

  static JSONObject parseSubscriptionPayload(String raw) {
    return invoke(() -> nativeParseSubscriptionPayload(raw), JSONObject.class);
  }

  static JSONObject compileFingerprint(String profile) {
    return invoke(() -> nativeCompileFingerprint(profile), JSONObject.class);
  }

  static JSONObject evaluateFingerprintSelfCheck(String profile, String observed) {
    return invoke(() -> nativeEvaluateFingerprintSelfCheck(profile, observed), JSONObject.class);
  }

  static String sealBundleV2(String json, String passphrase) throws IOException {
    String sealed = invoke(() -> nativeSealBundleV2(json, passphrase), String.class);
    if (sealed == null || !sealed.startsWith("PCENV.v2.")) throw new IOException("无法加密 PCENV.v2 迁移包");
    return sealed;
  }

  static String openBundleV2(String sealed, String passphrase) throws IOException {
    String json = invoke(() -> nativeOpenBundleV2(sealed, passphrase), String.class);
    if (json == null) throw new IOException("无法打开 PCENV.v2，请检查内核、口令或文件完整性");
    return json;
  }

  static JSONObject generateTotp(String secret, long seconds) {
    return invoke(() -> nativeGenerateTotp(secret, seconds), JSONObject.class);
  }

  static JSONObject checkAdblockUrl(String url) {
    return invoke(() -> nativeCheckAdblockUrl(url), JSONObject.class);
  }
}
