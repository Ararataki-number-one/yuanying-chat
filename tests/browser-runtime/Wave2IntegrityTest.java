package local.pocketchat;

import static java.nio.charset.StandardCharsets.UTF_8;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;

public final class Wave2IntegrityTest {
  static void check(boolean ok) { if (!ok) throw new AssertionError(); }
  interface Operation { void run() throws Exception; }
  static void reject(Operation operation) throws Exception {
    try { operation.run(); throw new AssertionError("expected failure"); }
    catch (IOException expected) {}
  }

  static void payloads() throws Exception {
    var present = SyncedPayloadSlots.read("a", false, J.obj("syncUuid","a").toString().getBytes(UTF_8));
    var summary = SyncedPayloadSlots.read("b", true, null);
    var missing = SyncedPayloadSlots.read("c", false, null);
    byte[] bad = "truncated".getBytes(UTF_8);
    var failed = SyncedPayloadSlots.read("d", false, bad);
    check(Arrays.equals(bad, new byte[bad.length]));
    check(SyncedPayloadSlots.complete(List.of(present, summary)).size() == 1);
    try {
      SyncedPayloadSlots.complete(List.of(present, summary, missing, failed));
      throw new AssertionError();
    } catch (SyncedPayloadSlots.Incomplete expected) { check(expected.getMessage().contains("2")); }
    check(SyncedPayloadSlots.complete(List.of(present, summary, present)).size() == 2);
  }

  static void restore() throws Exception {
    JSONObject incoming = J.obj("id","entry","updatedAtMs",9,"password","testB");
    JSONObject bundle = J.obj("schema","lumapocket.bundle.v2","vault",J.arr(incoming),
        "environments", J.arr(J.obj("syncUuid","a"), J.obj("syncUuid","b")), "workbench", J.obj());
    for (int stop = 0; stop < 4; stop++) {
      int fault = stop;
      AtomicReference<JSONObject> cursor = new AtomicReference<>();
      List<LumaLinkProtocol.SyncVaultEntry> vault = new ArrayList<>();
      vault.add(LumaLinkProtocol.SyncVaultEntry.fromJson(J.obj("id","entry","updatedAtMs",8,"password","testA")));
      Set<String> rows = new LinkedHashSet<>();
      AtomicBoolean once = new AtomicBoolean();
      RestorePlan.Target target = new RestorePlan.Target() {
        void after(int i) throws IOException {
          if (fault == i && !once.getAndSet(true)) throw new IOException("lost acknowledgement");
        }
        public void vault(List<LumaLinkProtocol.SyncVaultEntry> entries) throws Exception {
          var merged = LumaLinkProtocol.mergeVaultEntries(vault, entries);
          vault.clear(); vault.addAll(merged.merged); after(0);
        }
        public void environment(JSONObject env) throws Exception {
          rows.add(env.getString("syncUuid")); after("a".equals(env.getString("syncUuid")) ? 1 : 2);
        }
        public void workbench(JSONObject board) throws Exception { after(3); }
      };
      RestorePlan plan = new RestorePlan("restore", bundle);
      reject(() -> plan.commit(0, cursor::set, target));
      check(cursor.get().getInt("next") == fault && "RetryRequired".equals(cursor.get().getString("status")));
      new RestorePlan(cursor.get().getString("restoreId"), new JSONObject(bundle.toString()))
          .commit(cursor.get().getInt("next"), cursor::set, target);
      check("Committed".equals(cursor.get().getString("status")) && rows.size() == 2 && vault.size() == 2);
    }
    bundle.getJSONArray("environments").put(J.obj("syncUuid","a"));
    reject(() -> new RestorePlan("duplicate",bundle));
  }

  static void browser() throws Exception {
    var empty = CookieCapture.parse(true,"{\"cookies\":[]}");
    check(empty instanceof CookieCapture.Success);
    for (String bad : new String[]{"", "{}", "null", "{\"cookies\":[{}]}", "{\"error\":{},\"cookies\":[]}"})
      check(CookieCapture.parse(true,bad) instanceof CookieCapture.Failure);
    check(CookieCapture.parse(false,"{\"cookies\":[]}") instanceof CookieCapture.Failure);
    List<String> tabs = new ArrayList<>(List.of("https://a.example","https://b.example"));
    SessionSnapshot old = new SessionSnapshot("a", 1, tabs, 1);
    tabs.clear();
    JSONObject payload = J.obj("syncUuid","a","revision",2,"cookies",J.arr("old"));
    var cache = old.apply(payload,null,"peer");
    check(!old.owns("b",2) && !old.owns("a",3));
    check(payload.getJSONObject("tabs").getInt("activeIndex") == 1);
    check(payload.getJSONObject("tabs").getJSONArray("urls").length() == 2);
    var live = new SessionSnapshot("a",3,List.of("https://new.example"),0)
        .apply(payload,(CookieCapture.Success) empty,"peer");
    check(live.revision == 4 && new JSONObject(cache.json).getJSONArray("cookies").length() == 1);
    payload.put("cookies", J.arr("later"));
    check(new JSONObject(live.json).getJSONArray("cookies").length() == 0);
    reject(() -> old.apply(J.obj("syncUuid","b"),null,"peer"));
  }

  static void plugins() throws Exception {
    Path source = Path.of(System.getProperty("pocketchat.repo.root"),"plugins/widget-timer.pcplugin");
    byte[] before = Files.readAllBytes(source);
    byte[] after = (new String(before,UTF_8) + "\n").getBytes(UTF_8);
    for (String point : List.of("package","serialized","synced","committed")) {
      Path dir = Files.createTempDirectory("plugin-fault");
      try {
        PluginStore initial = new PluginStore(dir.toFile());
        check(initial.registryState() == PluginStore.RegistryState.EMPTY);
        initial.install(before,Sha256.hash(before),"fixture");
        PluginStore failing = new PluginStore(dir.toFile(), step -> {
          if (step.equals(point)) throw new IOException("power loss");
        });
        reject(() -> failing.install(after,Sha256.hash(after),"fixture"));
        PluginStore restarted = new PluginStore(dir.toFile());
        String id = PluginManifest.parsePackage(before).id;
        check(restarted.getInstalled(id).record.sha256.equals(Sha256.hash(point.equals("committed") ? after : before)));
        if (point.equals("committed")) {
          Files.writeString(dir.resolve("registry.json"),"{");
          check(restarted.registryState() == PluginStore.RegistryState.RECOVERED);
          check(restarted.getInstalled(id).record.sha256.equals(Sha256.hash(before)));
          Files.writeString(dir.resolve("registry.previous.json"),"{");
          check(restarted.registryState() == PluginStore.RegistryState.CORRUPT);
          reject(() -> restarted.install(before,Sha256.hash(before),"fixture"));
        }
      } finally {
        try (var files = Files.list(dir)) { for (Path f : files.toList()) Files.delete(f); }
        Files.delete(dir);
      }
    }
  }

  static void quotaAndGeneration() throws Exception {
    var map = new ConcurrentHashMap<String,Long>();
    LinkOperations.acknowledge(map,"n",1);
    CountDownLatch ready = new CountDownLatch(1);
    var old = CompletableFuture.runAsync(() -> {
      try { ready.await(); } catch (Exception e) { throw new AssertionError(e); }
      check(!LinkOperations.release(map,"n",1));
    });
    LinkOperations.acknowledge(map,"n",2);
    ready.countDown(); old.get(2,TimeUnit.SECONDS);
    check(map.get("n") == 2 && LinkOperations.release(map,"n",2));
    var refresh = new LinkOperations.PendingQuotaRefresh();
    AtomicInteger callbacks = new AtomicInteger();
    check(refresh.offer(false, ok -> { check(ok); callbacks.incrementAndGet(); }));
    java.util.stream.IntStream.range(0,24).parallel().forEach(i ->
        check(!refresh.offer(true, ok -> { check(ok); callbacks.incrementAndGet(); })));
    check(callbacks.get() == 0 && refresh.finish() == null);
    check(!refresh.offer(true, ok -> callbacks.incrementAndGet()));
    refresh.finish().forEach(waiter -> waiter.accept(true));
    check(callbacks.get() == 26);
  }

  static void limits() throws Exception {
    for (var layer : BundleLimits.Layer.values()) {
      layer.check(layer.bytes - 1); layer.check(layer.bytes);
      reject(() -> layer.check(layer.bytes + 1L));
      reject(() -> layer.check(64L << 20));
    }
    int max = 32 << 20;
    String text = "中".repeat(max / 3) + "ab";
    byte[] gz = BundleLimits.compress(text);
    check(BundleLimits.expand(gz).length == max);
    reject(() -> BundleLimits.compress(text + "x"));
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    try (var gzip = new java.util.zip.GZIPOutputStream(bytes)) {
      byte[] block = new byte[8192];
      for (int n = 0; n < max; n += block.length) gzip.write(block);
      gzip.write(1);
    }
    reject(() -> BundleLimits.expand(bytes.toByteArray()));
    reject(() -> AgeV1Codec.armor(new byte[36 << 20]));
    byte[] age = new byte[5 << 20];
    byte[] header = "age-encryption.org/v1\n".getBytes(UTF_8);
    System.arraycopy(header,0,age,0,header.length);
    check(Arrays.equals(age,EnvironmentBundleCodec.readBounded(new ByteArrayInputStream(age))));
  }

  static void secrets() throws Exception {
    for (int i = 0; i < 3; i++) {
      byte[] previous = "synthetic".getBytes(UTF_8);
      try (SensitiveBytes owned = new SensitiveBytes(previous)) {
        if (i == 1) throw new IOException();
        if (i == 2) throw new CancellationException();
      } catch (IOException | CancellationException expected) {}
      check(Arrays.equals(previous,new byte[previous.length]));
    }
    var config = new CloudSyncClient.Config("webdav","https://example.org","","phrase","u","pw","","","","key");
    config.close();
    for (char[] chars : List.of(config.password,config.passphrase,config.secretAccessKey))
      check(Arrays.equals(chars,new char[chars.length]));
    check(PocketRustCore.decodeMemory("{\"ok\":false,\"error\":\"storage_unavailable\",\"retryable\":true}",
        JSONArray.class).retryable());
  }

  public static void main(String[] args) throws Exception {
    payloads(); restore(); browser(); plugins(); quotaAndGeneration(); limits(); secrets();
    System.out.println("Wave2IntegrityTest PASS RT-02/03/06/09/11/12/13/14/15/18/20");
  }
}
