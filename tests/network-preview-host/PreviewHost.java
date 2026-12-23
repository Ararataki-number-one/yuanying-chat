package local.pocketchat;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Fake controller, real process, loopback sockets, temporary files and timeout/cancellation. */
public final class PreviewHost {
  private static final String YAML = "proxies:\n  - {name: synthetic, type: socks5, server: 127.0.0.1, port: 18080}\n";

  private static void check(boolean ok, String label) {
    if (!ok) throw new AssertionError(label);
  }

  private static void child(Path directory, String mode, Path receipt) throws Exception {
    JSONObject config = new JSONObject(Files.readString(directory.resolve("config.json")));
    JSONObject provider = config.getJSONObject("proxy-providers").getJSONObject("Subscription");
    check("file".equals(provider.getString("type")) && !provider.has("url")
        && "./subscription.yaml".equals(provider.getString("path"))
        && !provider.getJSONObject("health-check").getBoolean("enable")
        && !config.getJSONObject("dns").getBoolean("enable")
        && config.getJSONArray("proxies").isEmpty() && config.getJSONArray("proxy-groups").isEmpty()
        && Files.readString(directory.resolve("subscription.yaml")).equals(YAML), "local config");
    Files.writeString(receipt, Long.toString(ProcessHandle.current().pid()));
    if (mode.equals("exit")) return;
    int port = Integer.parseInt(config.getString("external-controller").split(":")[1]);
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
    AtomicInteger attempts = new AtomicInteger();
    server.createContext("/providers/proxies/Subscription", exchange -> {
      try (exchange) {
        check(("Bearer " + config.getString("secret")).equals(
            exchange.getRequestHeaders().getFirst("Authorization")), "authorization");
        int status = 200;
        String body = "{\"proxies\":[]}";
        int attempt = attempts.incrementAndGet();
        if (mode.equals("stall")) {
          Files.writeString(receipt.resolveSibling("reading"), "1");
          exchange.sendResponseHeaders(200, 0);
          while (true) {
            exchange.getResponseBody().write(' ');
            exchange.getResponseBody().flush();
            try { Thread.sleep(50); } catch (InterruptedException cancelled) { return; }
          }
        }
        if (attempt == 1) {
          status = 404; // Controller is bound before registration.
        } else if (mode.equals("malformed")) {
          body = "synthetic-private-value";
        } else if (exchange.getRequestMethod().equals("PUT")) {
          status = 503;
          body = "{\"message\":\"invalid reality synthetic-private-value\"}";
        } else if (mode.equals("ok") && attempt > 2) {
          String prefix = provider.getJSONObject("override").getString("additional-prefix");
          body = J.obj("proxies", J.arr(J.obj("name", prefix + "synthetic"))).toString();
        }
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, response.length);
        exchange.getResponseBody().write(response);
      }
    });
    server.start();
    new CountDownLatch(1).await(30, TimeUnit.SECONDS);
    server.stop(0);
  }

  private static void run(Path work, String mode) throws Exception {
    File root = work.resolve("preview-" + mode).toFile();
    Path receipt = work.resolve(mode + ".pid");
    int port;
    try (ServerSocket socket = new ServerSocket()) {
      socket.bind(new InetSocketAddress("127.0.0.1", 0));
      port = socket.getLocalPort();
    }
    ProcessBuilder command = new ProcessBuilder(
        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
        "-cp", System.getProperty("java.class.path"), PreviewHost.class.getName(),
        root.toString(), mode, receipt.toString()).inheritIO();
    if (mode.equals("missing")) command = new ProcessBuilder(work.resolve("missing-binary").toString());
    ProcessBuilder launcher = command;
    CompletableFuture<String> done = new CompletableFuture<>();
    AtomicInteger calls = new AtomicInteger();
    long start = System.nanoTime();
    SubscriptionTask.start("core", mode.equals("stall") ? 3000 : 9000, Runnable::run,
        task -> new SubscriptionPreviewCore(task, root, port)
            .read(launcher, YAML.getBytes(StandardCharsets.UTF_8), "Exit|"),
        (nodes, error) -> {
          calls.incrementAndGet();
          done.complete(error.isEmpty() ? nodes.getJSONObject(0).getString("name") : error);
        });
    String result = done.get(11, TimeUnit.SECONDS);
    long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    check(!result.contains("synthetic-private-value"), "unredacted provider error");
    switch (mode) {
      case "ok" -> check(result.equals("Exit|synthetic"), "provider registration and prefix");
      case "bad" -> check(result.startsWith("[parse]") && result.contains("Reality"), "provider PUT");
      case "stall" -> check(Files.exists(work.resolve("reading")) && result.startsWith("[core]")
          && result.contains("超时") && elapsed < 5500, "trickling body and deadline");
      case "exit" -> check(result.startsWith("[core]") && result.contains("退出"), "early exit");
      case "missing" -> check(result.startsWith("[core]") && result.contains("启动"), "start failure");
      case "malformed" -> check(result.startsWith("[core]") && result.contains("格式"), "invalid JSON");
      default -> throw new AssertionError();
    }
    if (!mode.equals("missing")) {
      long pid = Long.parseLong(Files.readString(receipt));
      ProcessHandle child = ProcessHandle.of(pid).orElse(null);
      if (child != null) child.onExit().get(3, TimeUnit.SECONDS);
    }
    for (int i = 0; root.exists() && i < 100; i++) Thread.sleep(25);
    check(!root.exists() && calls.get() == 1, "directory cleanup and single callback");
    System.out.println("PASS " + mode + " (" + elapsed + " ms)");
  }

  public static void main(String[] args) throws Exception {
    if (args.length == 3) child(Path.of(args[0]), args[1], Path.of(args[2]));
    else for (String mode : new String[]{"ok", "bad", "exit", "missing", "malformed", "stall"}) run(Path.of(args[0]), mode);
  }
}
