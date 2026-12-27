package local.pocketchat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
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
  private static native String nativeMemoryUpsert(String db, String item);
  private static native String nativeMemorySearch(String db, String env, String kind, String query, int limit);
  private static native String nativeMemoryDelete(String db, String id);
  private static native String nativeMemoryStats(String db, String env);
  private static native String nativeVaultOriginMatches(String saved, String current);
  private static native String nativeClassifyRegion(String name, String host);
  private static native String nativeRankProxyCandidates(String candidates, String preferred);
  private static native String nativeEvaluateDnsLeak(String servers, boolean proxy, boolean doh,
      String exitCountry, String resolverCountry);
  private static native String nativeSanitizeDiagnostic(String raw);
  private static native String nativePlanDownloadRanges(long total, long chunk, String done);
  private static native String nativePlanZipReuse(String path, String manifest);
  private static native String nativeFilterCookiesForUrl(String input, String url, long now);
  private static native String nativeMergeCookies(String existing, String incoming, int max);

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
            || !"0.2.0".equals(version.optString("version"))
            || version.getJSONArray("modules").length() != 8) return null;
        return version;
      } catch (Exception | LinkageError unavailable) {
        return null;
      }
    }
  }

  static boolean isNativeActive() { return Library.active; }

  static String statusSummary() {
    return isNativeActive() ? "Rust Core " + Library.VERSION.optString("version")
        + " · " + Library.VERSION.optJSONArray("modules").length() + " 模块已激活 (SQLite FTS5 / 加密库 / 路由 / Cookie / 拦截)"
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

  // JNI String ABI is fixed. Convert only at the call boundary and never cache.
  static String sealBundleV2(String json, char[] password) throws IOException {
    return sealBundleV2(json, new String(password));
  }

  static String sealBundleV2(String json, String passphrase) throws IOException {
    String sealed = invoke(() -> nativeSealBundleV2(json, passphrase), String.class);
    if (sealed == null || !sealed.startsWith("PCENV.v2.")) throw new IOException("无法加密 PCENV.v2 迁移包");
    return sealed;
  }

  // JNI String ABI is fixed. Convert only at the call boundary and never cache.
  static String openBundleV2(String sealed, char[] password) throws IOException {
    return openBundleV2(sealed, new String(password));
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

  enum MemoryError { NONE, INVALID_INPUT, STORAGE_UNAVAILABLE, STORAGE_FAILURE, CORE_ERROR }
  static final class MemoryResult<T> {
    final T value;
    final MemoryError error;
    MemoryResult(T value, MemoryError error) { this.value = value; this.error = error; }
    boolean retryable() { return error == MemoryError.STORAGE_UNAVAILABLE; }
  }

  static <T> MemoryResult<T> decodeMemory(String raw, Class<T> type) {
    try {
      JSONObject result = new JSONObject(raw);
      if (Boolean.TRUE.equals(result.opt("ok")) && type.isInstance(result.opt("data")))
        return new MemoryResult<>(type.cast(result.opt("data")), MemoryError.NONE);
      switch (result.optString("error")) {
        case "invalid_input": return new MemoryResult<>(null, MemoryError.INVALID_INPUT);
        case "storage_unavailable":
          if (result.optBoolean("retryable")) return new MemoryResult<>(null, MemoryError.STORAGE_UNAVAILABLE);
          break;
        case "storage_failure": return new MemoryResult<>(null, MemoryError.STORAGE_FAILURE);
      }
    } catch (Exception ignored) {}
    return new MemoryResult<>(null, MemoryError.CORE_ERROR);
  }

  private static <T> MemoryResult<T> memory(Call call, Class<T> type, java.util.function.Supplier<T> fallback) {
    try {
      if (isNativeActive()) return decodeMemory(call.run(), type);
      T value = fallback.get();
      return new MemoryResult<>(value, value == null ? MemoryError.CORE_ERROR : MemoryError.NONE);
    } catch (LinkageError incompatible) { Library.active = false; }
    catch (RuntimeException ignored) {}
    return new MemoryResult<>(null, MemoryError.CORE_ERROR);
  }

  static boolean memoryUpsert(String db, String item) {
    return Boolean.TRUE.equals(memory(() -> nativeMemoryUpsert(db,item), Boolean.class,
        () -> MemoryFallback.upsert(db,item)).value);
  }

  static MemoryResult<JSONArray> searchResult(String db, String env, String kind, String query, int limit) {
    return memory(() -> nativeMemorySearch(db,env,kind,query,limit), JSONArray.class,
        () -> MemoryFallback.search(db,env,kind,query,limit));
  }

  static JSONArray memorySearch(String db, String env, String kind, String query, int limit) {
    return searchResult(db,env,kind,query,limit).value;
  }

  static boolean memoryDelete(String db, String id) {
    return Boolean.TRUE.equals(memory(() -> nativeMemoryDelete(db,id), Boolean.class,
        () -> MemoryFallback.delete(db,id)).value);
  }

  static JSONObject memoryStats(String db, String env) {
    return memory(() -> nativeMemoryStats(db,env), JSONObject.class, () -> MemoryFallback.stats(db,env)).value;
  }

  static void clearFallbackMemory(String db) {
    MemoryFallback.clear(db);
  }

  static boolean vaultOriginMatches(String saved, String current) {
    if (isNativeActive()) {
      return Boolean.TRUE.equals(invoke(() -> nativeVaultOriginMatches(saved, current), Boolean.class));
    }
    String origin = httpOrigin(saved);
    return origin != null && origin.equals(httpOrigin(current));
  }

  // Never resolve host names. Reject ambiguous URLs, including user info, rather than guessing.
  private static String httpOrigin(String input) {
    if (input == null) return null;
    try {
      URI uri = URI.create(input);
      String host = uri.getHost();
      if (host == null || host.isEmpty() || host.contains("%") || uri.getRawUserInfo() != null
          || uri.getPort() > 65535 || input.indexOf('\\') >= 0) return null;
      boolean https = "https".equalsIgnoreCase(uri.getScheme());
      if (!https && !"http".equalsIgnoreCase(uri.getScheme())) return null;
      int port = uri.getPort() == -1 ? (https ? 443 : 80) : uri.getPort();
      return (https ? "https://" : "http://") + host.toLowerCase(Locale.ROOT) + ":" + port;
    } catch (IllegalArgumentException invalid) {
      return null;
    }
  }

  // Null explicitly hands control back to the matching Android policy or codec. Never
  // substitute an empty array, which could mean "download complete" or "delete all cookies".
  static JSONObject classifyRegion(String name, String host) {
    return invoke(() -> nativeClassifyRegion(name, host), JSONObject.class);
  }

  static JSONArray rankProxyCandidates(String candidates, String preferred) {
    return invoke(() -> nativeRankProxyCandidates(candidates, preferred), JSONArray.class);
  }

  static JSONObject evaluateDnsLeak(String servers, boolean proxy, boolean doh,
      String exitCountry, String resolverCountry) {
    return invoke(() -> nativeEvaluateDnsLeak(servers, proxy, doh, exitCountry, resolverCountry), JSONObject.class);
  }

  static String sanitizeDiagnostic(String raw) {
    return invoke(() -> nativeSanitizeDiagnostic(raw), String.class);
  }

  static JSONArray planDownloadRanges(long total, long chunk, String done) {
    return invoke(() -> nativePlanDownloadRanges(total, chunk, done), JSONArray.class);
  }

  static JSONObject planZipReuse(String path, String manifest) {
    if (manifest == null) return null;
    return invoke(() -> nativePlanZipReuse(path, manifest), JSONObject.class);
  }

  static String sha256File(String path) {
    return invoke(() -> nativePlanZipReuse(path, null), String.class);
  }

  static JSONArray filterCookiesForUrl(String input, String url, long now) {
    return invoke(() -> nativeFilterCookiesForUrl(input, url, now), JSONArray.class);
  }

  static JSONObject parseSetCookie(String input, String url, long now) {
    return invoke(() -> nativeFilterCookiesForUrl(input, url, now), JSONObject.class);
  }

  static JSONArray mergeCookies(String existing, String incoming, int max) {
    return invoke(() -> nativeMergeCookies(existing, incoming, max), JSONArray.class);
  }

  /** A process-local index rebuilt from the original stores. Never open SQLite files as JSON. */
  private static final class MemoryFallback {
    private static final Map<String, Map<String, JSONObject>> stores = new HashMap<>();
    private static final List<String> kinds = Arrays.asList("env", "bookmark", "history", "note", "tab");
    private static final Pattern word = Pattern.compile("[\\p{L}\\p{N}]+");

    static synchronized void clear(String db) { stores.remove(db); }

    private static boolean valid(String db) {
      return db != null && !db.trim().isEmpty() && !db.startsWith("file:") && db.indexOf('\0') < 0;
    }

    static synchronized boolean upsert(String db, String json) {
      if (!valid(db) || json == null) return false;
      try {
        JSONObject item = new JSONObject(json);
        String id = item.getString("id");
        if (id.trim().isEmpty() || item.getString("env_id").trim().isEmpty()
            || !kinds.contains(item.getString("kind")) || !(item.opt("updated_at") instanceof Number)) return false;
        stores.computeIfAbsent(db, key -> new HashMap<>()).put(id, item);
        return true;
      } catch (JSONException invalid) {
        return false;
      }
    }

    static synchronized boolean delete(String db, String id) {
      Map<String, JSONObject> items = stores.get(db);
      return items != null && items.remove(id) != null;
    }

    static synchronized JSONObject stats(String db, String env) {
      if (!valid(db)) return null;
      Map<String, Integer> counts = new HashMap<>();
      for (String kind : kinds) counts.put(kind, 0);
      int total = 0;
      Map<String, JSONObject> items = stores.get(db);
      if (items != null) {
        for (JSONObject item : items.values()) {
          if (env != null && !env.equals(item.optString("env_id"))) continue;
          String kind = item.optString("kind");
          counts.put(kind, counts.get(kind) + 1);
          total++;
        }
      }
      return J.obj("total", total, "by_kind", new JSONObject(counts), "db_bytes", 0);
    }

    static synchronized JSONArray search(String db, String env, String kind, String query, int limit) {
      if (!valid(db) || limit < 0 || query == null || query.getBytes(StandardCharsets.UTF_8).length > 4096) return null;
      JSONArray result = new JSONArray();
      Map<String, JSONObject> items = stores.get(db);
      if (items == null || limit == 0) return result;
      Matcher words = word.matcher(query.toLowerCase(Locale.ROOT));
      List<String> terms = new ArrayList<>();
      while (words.find()) {
        if (terms.size() == 64) return null;
        terms.add(words.group());
      }
      if (terms.isEmpty() && !query.trim().isEmpty()) return result;
      List<JSONObject> matches = new ArrayList<>();
      for (JSONObject item : items.values()) {
        if (env != null && !env.equals(item.optString("env_id"))) continue;
        if (kind != null && !kind.equals(item.optString("kind"))) continue;
        String text = (item.optString("title") + "\n" + item.optString("url") + "\n"
            + item.optString("body") + "\n" + item.optString("tags")).toLowerCase(Locale.ROOT);
        if (terms.stream().allMatch(text::contains)) matches.add(item);
      }
      matches.sort((a, b) -> {
        int order = Boolean.compare(b.optBoolean("pinned"), a.optBoolean("pinned"));
        if (order == 0) order = Long.compare(b.optLong("updated_at"), a.optLong("updated_at"));
        return order != 0 ? order : a.optString("id").compareTo(b.optString("id"));
      });
      for (int i = 0; i < Math.min(limit, matches.size()); i++) {
        result.put(J.parse(matches.get(i).toString()));
      }
      return result;
    }
  }
}
