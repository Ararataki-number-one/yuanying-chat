package local.pocketchat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** One private, file-only parser. Owns no running route, account settings or shared worker. */
final class SubscriptionPreviewCore {
  private final SubscriptionTask task;
  private final File directory;
  private final String controller;
  private final String secret = UUID.randomUUID().toString();
  private volatile Process process;
  private volatile HttpURLConnection active;

  SubscriptionPreviewCore(SubscriptionTask task, File directory, int port) {
    this.task = task;
    this.directory = directory;
    controller = "127.0.0.1:" + port;
  }

  private JSONObject config(String prefix) {
    JSONObject provider = J.obj("type", "file", "path", "./subscription.yaml",
        "health-check", J.obj("enable", false),
        "override", J.obj("additional-prefix", prefix, "dialer-proxy", ""));
    return J.obj("external-controller", controller, "secret", secret,
        "external-controller-cors", J.obj("allow-origins", new JSONArray(), "allow-private-network", false),
        "allow-lan", false, "bind-address", "127.0.0.1", "ipv6", false, "log-level", "silent",
        "profile", J.obj("store-selected", false, "store-fake-ip", false),
        "geo-auto-update", false, "dns", J.obj("enable", false),
        "proxy-providers", J.obj("Subscription", provider), "proxies", new JSONArray(),
        "proxy-groups", new JSONArray(), "rules", J.arr("MATCH,REJECT"));
  }

  JSONArray read(ProcessBuilder command, byte[] payload, String prefix) throws Exception {
    task.check();
    if (!directory.mkdir()) throw new SubscriptionTask.Failure("[core] 无法创建订阅临时目录");
    JSONArray nodes;
    boolean cleaned;
    try {
      try {
        try (FileOutputStream out = new FileOutputStream(new File(directory, "subscription.yaml"))) {
          out.write(payload);
        }
        J.write(new File(directory, "config.json"), config(prefix).toString().replace("\\/", "/"));
      } catch (IOException unavailable) {
        throw new SubscriptionTask.Failure("[core] 无法写入订阅临时文件，请检查存储空间");
      }
      task.onCancel(this::cancel);
      task.check();
      try {
        process = command.start();
      } catch (IOException | SecurityException unavailable) {
        throw new SubscriptionTask.Failure("[core] 无法启动订阅解析内核，请检查安装包或系统权限");
      }
      // A cancellation racing start() can see a null handle. Check again after publishing it.
      task.check();
      nodes = awaitNodes();
    } finally {
      try {
        cleaned = stop();
      } finally {
        try {
          delete(directory);
        } finally {
          task.onCancel(null);
        }
      }
    }
    if (!cleaned || directory.exists()) {
      throw new SubscriptionTask.Failure("[core] 订阅解析进程或临时文件清理失败");
    }
    return nodes;
  }

  private JSONArray awaitNodes() throws Exception {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
    int empty = 0;
    while (deadline - System.nanoTime() > 0) {
      task.check();
      if (!process.isAlive()) throw new SubscriptionTask.Failure("[core] 订阅解析内核提前退出");
      try {
        // Mihomo starts its controller before registering and initializing the providers.
        JSONArray nodes = request(false);
        if (nodes != null) {
          if (nodes.length() > 0) return nodes;
          // An empty provider can mean an initial parse failure. PUT exposes the safe category.
          if (++empty == 6) request(true);
        }
      } catch (ConnectException starting) {
        // The process has not bound its controller yet.
      } catch (SocketTimeoutException stalled) {
        throw new SubscriptionTask.Failure("[core] 订阅解析内核响应超时");
      }
      Thread.sleep(200);
    }
    throw new SubscriptionTask.Failure(empty > 0 ? "[parse] 未读到可用节点，请检查订阅格式"
        : "[core] 订阅解析内核未就绪，请重试");
  }

  private JSONArray request(boolean reload) throws Exception {
    URL url = new URL("http://" + controller + "/providers/proxies/Subscription");
    HttpURLConnection connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
    active = connection;
    try {
      task.check();
      connection.setUseCaches(false);
      connection.setInstanceFollowRedirects(false);
      connection.setConnectTimeout(1500);
      connection.setReadTimeout(reload ? 5000 : 3000);
      connection.setRequestMethod(reload ? "PUT" : "GET");
      connection.setRequestProperty("Authorization", "Bearer " + secret);
      connection.setRequestProperty("Connection", "close");
      int status = connection.getResponseCode();
      if (status == 404) return null;
      if (reload && status == 503) {
        String reason = "";
        try (InputStream in = connection.getErrorStream()) {
          if (in != null) reason = J.parse(J.text(in, 16 * 1024)).optString("message");
        }
        throw new SubscriptionTask.Failure("[parse] " + SubscriptionFetchPolicy.classifyProviderError(reason));
      }
      if (status < 200 || status >= 300) throw new SubscriptionTask.Failure("[core] 本地订阅控制请求失败");
      if (reload) return null;
      try (InputStream in = connection.getInputStream()) {
        JSONArray nodes = J.parse(J.text(in, 8 * 1024 * 1024)).optJSONArray("proxies");
        if (nodes == null) throw new SubscriptionTask.Failure("[core] 本地控制器响应格式无效");
        return nodes;
      }
    } finally {
      try {
        connection.disconnect();
      } finally {
        active = null;
      }
    }
  }

  private void cancel() {
    // disconnect() can contend with a read. Kill the exact child first, outside the UI thread.
    try {
      kill(process);
    } finally {
      HttpURLConnection connection = active;
      if (connection != null) connection.disconnect();
    }
  }

  private static void kill(Process child) {
    if (child == null) return;
    try {
      child.destroyForcibly();
    } catch (Throwable unavailable) {
      child.destroy();
    }
  }

  private boolean stop() {
    Process child = process;
    if (child == null) return true;
    kill(child);
    try {
      if (child.waitFor(1, TimeUnit.SECONDS)) return true;
    } catch (InterruptedException cancelled) {
      Thread.currentThread().interrupt();
    }
    kill(child);
    return !child.isAlive();
  }

  static void delete(File file) {
    if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory()) {
      File[] children = file.listFiles();
      if (children != null) for (File child : children) delete(child);
    }
    file.delete();
  }
}
