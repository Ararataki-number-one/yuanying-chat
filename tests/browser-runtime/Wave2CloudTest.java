package local.pocketchat;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Real loopback requests including conditional races and lost acknowledgements. */
public final class Wave2CloudTest {
  final Map<String,byte[]> files = new ConcurrentHashMap<>();
  final AtomicInteger version = new AtomicInteger();
  final AtomicInteger partialWrites = new AtomicInteger(), conflicts = new AtomicInteger();
  volatile String fault = "";
  volatile CyclicBarrier race;
  static final String INDEX = "manifest.json", OLD = "vault-snapshot.lpenv";
  static void check(boolean ok) { if (!ok) throw new AssertionError(); }
  String tag() { return "\"v" + version.get() + "\""; }

  void serve(HttpExchange http) throws IOException {
    try (http) {
      String name = http.getRequestURI().getPath().substring("/sync/".length());
      String verb = http.getRequestMethod();
      if (verb.equals("MKCOL")) { http.sendResponseHeaders(201,-1); return; }
      if (verb.equals("PUT")) {
        if (fault.equals("partial") && name.startsWith("snapshots/")) {
          int length = Integer.parseInt(http.getRequestHeaders().getFirst("Content-Length"));
          files.put(name,http.getRequestBody().readNBytes(length / 2));
          partialWrites.incrementAndGet();
          return;
        }
        byte[] value = http.getRequestBody().readAllBytes();
        if (fault.equals("archive") && name.startsWith("manifests/")) { http.sendResponseHeaders(500,-1); return; }
        if (name.equals(INDEX)) {
          if (fault.equals("conflict")) {
            conflicts.incrementAndGet();
            http.sendResponseHeaders(412,-1);
            return;
          }
          if (fault.equals("publish")) { http.sendResponseHeaders(500,-1); return; }
          CyclicBarrier barrier = race;
          if (barrier != null) {
            try { barrier.await(15,TimeUnit.SECONDS); }
            catch (Exception e) { throw new IOException(e); }
          }
          synchronized (files) {
            boolean allowed = files.containsKey(name) ? tag().equals(http.getRequestHeaders().getFirst("If-Match"))
                : "*".equals(http.getRequestHeaders().getFirst("If-None-Match"));
            if (!allowed) { http.sendResponseHeaders(412,-1); return; }
            CloudSyncClient.Manifest m = CloudSyncClient.Manifest.decode(value);
            check(Arrays.equals(value,files.get(m.manifestPath)));
            check(m.snapshotSha256.equals(CloudSyncClient.sha256(files.get(m.snapshotPath))));
            files.put(name,value);
            version.incrementAndGet();
          }
          if (fault.equals("ack")) return;
        } else {
          check(!name.equals(OLD) && "*".equals(http.getRequestHeaders().getFirst("If-None-Match")));
          check(files.putIfAbsent(name,value) == null);
          if (fault.equals("disconnect") && name.startsWith("snapshots/")) return;
          if (fault.equals("tamper") && name.startsWith("snapshots/")) value[0] ^= 1;
        }
        http.sendResponseHeaders(201,-1);
      } else if (verb.equals("GET")) {
        byte[] value;
        synchronized (files) {
          value = files.get(name);
          if (value == null) { http.sendResponseHeaders(404,-1); return; }
          if (name.equals(INDEX)&&!fault.equals("noTag")) http.getResponseHeaders().set("ETag",fault.equals("weak")?"W/"+tag():tag());
        }
        http.sendResponseHeaders(200,value.length);
        http.getResponseBody().write(value);
      } else { http.sendResponseHeaders(405,-1); }
    }
  }

  void test(CloudSyncClient.Config config) throws Exception {
    var client = new CloudSyncClient(config);
    JSONObject bundle = J.obj("schema","lumapocket.bundle.v2","exportedAtMs",1798365000000L,
        "environments",J.arr(),"vault",J.arr());
    String cross = System.getProperty("wave2.cross");
    if (cross != null) {
      Path dir = Path.of(cross);
      byte[] desktop = Files.readAllBytes(dir.resolve("desktop.json"));
      var ref = CloudSyncClient.Manifest.decode(desktop);
      files.put(INDEX,desktop);
      files.put(ref.snapshotPath,Files.readAllBytes(dir.resolve("desktop.lpenv")));
      check(client.downloadAndVerifySnapshot().getLong("exportedAtMs") == 1798365000000L);
      var info = client.uploadSnapshot(bundle,"PocketChat");
      Files.write(dir.resolve("mobile.json"),files.get(INDEX));
      Files.write(dir.resolve("mobile.lpenv"),files.get(info.snapshotPath));
      System.out.println("PASS JVM consumed desktop v2 archive and age payload");
      files.clear();
    }
    var first = client.uploadSnapshot(bundle,"PocketChat");
    byte[] data = files.get(first.snapshotPath);
    JSONObject legacy = J.obj("snapshotSha256",first.snapshotSha256,"sizeBytes",data.length);
    files.put(OLD,data.clone());
    files.put(INDEX,legacy.toString().getBytes(UTF_8));
    check(client.downloadAndVerifySnapshot().getJSONArray("environments").length() == 0);
    files.put(INDEX,legacy.put("schema","lumapocket.cloud.v1").toString().getBytes(UTF_8));
    var migrated = client.uploadSnapshot(bundle,"PocketChat");
    check(OLD.equals(migrated.previous.snapshotPath) && Arrays.equals(data, files.get(OLD)));
    byte[] pointer = files.get(INDEX);
    for (String mode : List.of("disconnect","tamper","archive","publish")) {
      fault = mode;
      Wave2IntegrityTest.reject(() -> client.uploadSnapshot(bundle, "Interrupted"));
      check(Arrays.equals(pointer,files.get(INDEX)));
      check(client.downloadAndVerifySnapshot().has("vault"));
    }
    fault = "ack";
    var next = client.uploadSnapshot(bundle, "Published");
    check(migrated.generation.equals(next.previous.generation));
    fault = "";
    byte[] live = files.remove(next.snapshotPath);
    check(client.downloadAndVerifySnapshot().has("vault") && client.recoveredPrevious);
    files.put(next.snapshotPath,live);
    for (String field : List.of("snapshotPath","manifestPath","generation","previousSnapshotPath","previousGeneration","sha256")) {
      JSONObject bad = new JSONObject(new String(files.get(INDEX),UTF_8)).put(field,"../bad");
      Wave2IntegrityTest.reject(() -> CloudSyncClient.Manifest.decode(bad.toString().getBytes(UTF_8)));
    }
    race = new CyclicBarrier(2);
    Callable<Boolean> writer = () -> {
      try { new CloudSyncClient(config).uploadSnapshot(bundle,"Racer"); return true; }
      catch (CloudSyncClient.Conflict expected) { return false; }
    };
    ExecutorService writers = Executors.newFixedThreadPool(2);
    try {
      Future<Boolean> one = writers.submit(writer), two = writers.submit(writer);
      check(one.get(40,TimeUnit.SECONDS) != two.get(40,TimeUnit.SECONDS));
    } finally { race = null; writers.shutdownNow(); }
    // Simulate interrupted orphan GC: remove an unreferenced object and restart.
    files.remove(first.manifestPath);
    check(files.containsKey(migrated.snapshotPath) && files.containsKey(next.snapshotPath));
    check(new CloudSyncClient(config).downloadAndVerifySnapshot().has("vault"));
  }

  public static void main(String[] args) throws Exception {
    var test = new Wave2CloudTest();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
    var workers = Executors.newFixedThreadPool(4);
    server.setExecutor(workers);
    server.createContext("/sync/", test::serve);
    server.start();
    try (var config = new CloudSyncClient.Config("webdav","http://127.0.0.1:" + server.getAddress().getPort(),
        "/sync/","wave2-fixture","u","fixture","","","","")) {
      test.test(config);
    } finally { server.stop(0); workers.shutdownNow(); }
    System.out.println("Wave2CloudTest PASS RT-01 v1 migration, failed uploads, verification, lost ACK, fallback, 412, interrupted GC");
  }
}
