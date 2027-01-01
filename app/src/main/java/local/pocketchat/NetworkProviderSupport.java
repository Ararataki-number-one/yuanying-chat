package local.pocketchat;

import static local.pocketchat.NativeNetwork.entryOnlyExit;
import static local.pocketchat.NativeNetwork.freePort;
import static local.pocketchat.NativeNetwork.subscribedExit;
import static local.pocketchat.NativeNetwork.validateSourceUrl;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import local.pocketchat.NativeNetwork.Preview;
import local.pocketchat.NativeNetwork.SourcePreviewCallback;
import org.json.JSONArray;
import org.json.JSONObject;

/** Source validation, local provider readiness and bounded subscription previews. */
final class NetworkProviderSupport {
  private NetworkProviderSupport() {}

  private static final Pattern NODE_DIGEST = Pattern.compile("[0-9a-f]{64}");
  private static final Pattern SOURCE_ID = Pattern.compile("[0-9a-f-]{36}");
  private static final Pattern INVALID_HOST = Pattern.compile(".*[\\s/\\\\@].*");

  static void validateBoundSource(JSONObject config, String prefix, String field, String label)
      throws Exception {
    String url = config.optString(field), id = config.optString(prefix + "SubscriptionId");
    if (SOURCE_ID.matcher(id).matches() && url.equals("pocketnet:" + id)) return;
    validateSourceUrl(url, label);
  }

  static void validate(JSONObject s) throws Exception {
    validateBoundSource(s, "entry", "subscriptionUrl", "入口");
    if (entryOnlyExit(s)) return;
    if (subscribedExit(s)) {
      validateBoundSource(s, "exit", "exitSubscriptionUrl", "出口");
      if (s.optString("exitSubscriptionId").isEmpty()
          || !NODE_DIGEST.matcher(s.optString("exitNodeKey")).matches()
          || !s.optString("exitNodeName").startsWith("Exit|") || s.optString("exitNodeName").length() <= 5)
        throw new IOException("请选择出口订阅中的固定 SOCKS5 节点");
      return;
    }
    String host = s.optString("exitHost");
    if (host.isEmpty() || INVALID_HOST.matcher(host).matches())
      throw new IOException("请填写有效的固定出口地址");
    int port = s.optInt("exitPort");
    if (port < 1 || port > 65535) throw new IOException("固定出口端口应为 1–65535");
  }

  static JSONArray readProvider(NativeNetwork n, boolean localFile) throws Exception {
    long deadline = System.currentTimeMillis() + (localFile ? 12000 : 35000);
    boolean probed = false;
    for (int i = 0; i < 60 && System.currentTimeMillis() < deadline; i++) {
      if (!n.coreAlive()) throw new IOException("订阅解析进程已退出");
      try {
        JSONArray nodes = n.api("GET", "/providers/proxies/Subscription", null, 3000).optJSONArray("proxies");
        if (nodes != null && nodes.length() > 0) return nodes;
        if (localFile && !probed && i >= 4) {
          probed = true;
          String reason = n.probeProviderFailure();
          if (!reason.isEmpty()) throw new IOException(reason);
          nodes = n.api("GET", "/providers/proxies/Subscription", null, 3000).optJSONArray("proxies");
          if (nodes != null && nodes.length() > 0) return nodes;
        }
      } catch (IOException known) {
        if (probed) throw known;
      } catch (Exception ignored) {
      }
      Thread.sleep(localFile ? 250 : 500);
    }
    throw new IOException("订阅未读到可用节点，请检查订阅格式或网络");
  }

  static String probeProviderFailure(NativeNetwork n) {
    HttpURLConnection c = null;
    try {
      n.maintenanceCheck();
      c = (HttpURLConnection) URI
              .create("http://127.0.0.1:" + n.controllerPort + "/providers/proxies/Subscription")
              .toURL()
              .openConnection(Proxy.NO_PROXY);
      n.track(c);
      c.setRequestMethod("PUT");
      c.setConnectTimeout(3000);
      c.setReadTimeout(8000);
      c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Authorization", "Bearer " + n.token);
      int code = c.getResponseCode();
      if (code >= 200 && code < 300) return "";
      String raw = "";
      try (InputStream err = c.getErrorStream()) {
        if (err != null) raw = J.text(err, 16 * 1024);
      } catch (Exception ignored) {
      }
      String msg = "";
      if (!raw.isEmpty()) {
        try {
          msg = J.parse(raw).optString("message", "");
        } catch (Exception ignored) {
          msg = raw;
        }
      }
      return SubscriptionFetchPolicy.classifyProviderError(msg);
    } catch (Exception ignored) {
      return "";
    } finally {
      if (c != null) {
        n.untrack(c);
        c.disconnect();
      }
    }
  }

  static JSONArray safeNodeDetails(JSONArray nodes) {
    JSONArray out = new JSONArray();
    for (int i = 0; i < nodes.length(); i++) {
      JSONObject node = nodes.optJSONObject(i);
      if (node == null || node.optInt("configFingerprintVersion") != 1) continue;
      String digest = node.optString("configFingerprint");
      if (NODE_DIGEST.matcher(digest).matches()) {
        out.put(J.obj("name", node.optString("name"), "type", node.optString("type"), "configFingerprint",
            digest, "configFingerprintVersion", 1));
      }
    }
    return out;
  }

  static void previewSubscription(
      Context c, String role, String url, byte[] cache, SourcePreviewCallback callback) {
    Handler main = new Handler(Looper.getMainLooper());
    SubscriptionTask.start("core", SubscriptionTask.REFRESH_MS, main::post,
        task -> preview(task, c, role, url, cache, null), (result, error) -> {
          if (result == null)
            callback.done(false, error, new JSONArray(), new JSONArray(), null);
          else
            callback.done(true, "", result.names, result.details, result.bytes);
        });
  }

  static Preview preview(SubscriptionTask task, Context c, String role, String url, byte[] cache,
      java.util.function.IntConsumer previewCount) throws Exception {
    if (!NetworkCatalog.ENTRY.equals(role) && !NetworkCatalog.EXIT.equals(role))
      throw new SubscriptionTask.Failure("[parse] 订阅类型无效");
    byte[] payload = cache;
    if (payload == null) {
      task.stage("fetch");
      if (url != null && url.startsWith("pocketnet:"))
        throw new SubscriptionTask.Failure("[fetch] 本地分享缓存不可用，请重新导入");
      try {
        payload = SubscriptionFetchPolicy.fetch(url);
      } catch (SubscriptionFetchPolicy.FetchException failure) {
        throw new SubscriptionTask.Failure("[fetch] " + failure.getMessage());
      }
    }
    if (payload.length == 0 || payload.length > SubscriptionFetchPolicy.MAX_BYTES)
      throw new SubscriptionTask.Failure("[parse] 订阅为空或超过 16 MB 大小限制");

    // Advisory, bounded preflight. Never derive saved nodes or route grants from this count.
    if (previewCount != null && payload.length <= 1024 * 1024 && PocketRustCore.isNativeActive()) {
      task.stage("parse");
      JSONObject preview = PocketRustCore.parseSubscriptionPayload(new String(payload, StandardCharsets.UTF_8));
      task.check();
      if (preview != null && preview.optInt("count") > 0) previewCount.accept(preview.optInt("count"));
    }
    task.stage("core");
    File base = c.getNoBackupFilesDir();
    if (base == null) throw new SubscriptionTask.Failure("[core] 无法访问应用私有目录");
    File binary = new File(c.getApplicationInfo().nativeLibraryDir, "libmihomo.so");
    if (!binary.isFile()) throw new SubscriptionTask.Failure("[core] 当前设备缺少可用的内置网络内核");
    File directory = new File(base, "subscription-preview-" + UUID.randomUUID());
    String prefix = NetworkCatalog.EXIT.equals(role) ? "Exit|" : "Entry|";
    // Execute the parser directly. No shell, PID file, shared route state or output pipe.
    ProcessBuilder command = new ProcessBuilder(binary.getAbsolutePath(), "-d", directory.getAbsolutePath(),
        "-f", new File(directory, "config.json").getAbsolutePath())
                                 .redirectErrorStream(true)
                                 .redirectOutput(new File("/dev/null"));
    int port;
    try {
      port = freePort();
    } catch (IOException unavailable) {
      throw new SubscriptionTask.Failure("[core] 无法分配本地控制端口，请稍后重试");
    }
    JSONArray parsed = new SubscriptionPreviewCore(task, directory, port).read(command, payload, prefix);

    task.stage("parse");
    JSONArray nodes = new JSONArray(), details = new JSONArray();
    Set<String> seen = new HashSet<>();
    for (int i = 0; i < parsed.length(); i++) {
      task.check();
      JSONObject node = parsed.optJSONObject(i);
      if (node == null || !node.optString("name").startsWith(prefix)) continue;
      String name = node.optString("name"), key = node.optString("configFingerprint");
      if (!NODE_DIGEST.matcher(key).matches() || node.optInt("configFingerprintVersion") != 1)
        throw new SubscriptionTask.Failure("[parse] 内核未能识别节点，请更新后重试");
      if (!seen.add(name)) throw new SubscriptionTask.Failure("[parse] 订阅内有同名节点，请先整理订阅");
      nodes.put(name);
      details.put(J.obj("name", name, "type", node.optString("type"), "configFingerprint", key,
          "configFingerprintVersion", 1));
    }
    if (nodes.length() == 0)
      throw new SubscriptionTask.Failure(
          NetworkCatalog.EXIT.equals(role) ? "[parse] 订阅没有可读取的出口节点" : "[parse] 订阅没有可选入口");
    return new Preview(nodes, NetworkShareCodec.candidates(payload, role, details), payload);
  }
}
