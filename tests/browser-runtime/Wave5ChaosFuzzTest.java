package local.pocketchat;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Fixed schedule and synthetic data. The only network endpoints are loopback listeners. */
public final class Wave5ChaosFuzzTest {
  private static final long SEED = 0x504f434b4554191L;
  private static void check(boolean ok, String message) {
    if (!ok) throw new AssertionError(message);
  }
  interface Io { void run() throws IOException; }
  private static void reject(Io task, String where) {
    try { task.run(); }
    catch (IOException expected) { return; }
    throw new AssertionError("accepted " + where);
  }

  private static void wire() throws Exception {
    var rng = new Random(SEED);
    String[] bad = {"{\"a\":", "{\"n\":01}", "{\"x\":NaN}", "{\"x\":\"\\ud800\"}",
        "{\"a\":true,}", "{}{}", "{\"a\":[1,]}", "{\"a\":/*x*/1}", "{}\0",
        "{\"a\":" + "[".repeat(128) + "0" + "]".repeat(128) + "}"};
    String[] paths = {"../x", "snapshots/../x", "snapshots/%2e%2e/x", "..\\x", "/tmp/x"};
    var meta = CloudSyncClient.Manifest.prepare(J.obj("environments",J.arr()),"device","n",new byte[]{1},null);
    var manifest = new JSONObject(new String(meta.encode(), UTF_8));
    var plugin = Files.readAllBytes(Path.of(System.getProperty("pocketchat.repo.root","."),
        "plugins","widget-memo.pcplugin"));
    for (int i=0; i<256; i++) {
      String row = "row " + i;
      int n = 1 + rng.nextInt(4096);
      byte[] header = ByteBuffer.allocate(4).putInt(i==0 ? 0 : (8<<20)+n).array();
      reject(() -> LumaLinkProtocol.readFrame(new ByteArrayInputStream(header)),row);
      byte[] shortFrame = Arrays.copyOf(LumaLinkProtocol.encodeFrame(new byte[n]),rng.nextInt(n+4));
      reject(() -> LumaLinkProtocol.readFrame(new ByteArrayInputStream(shortFrame)),row);
      byte[] broken = bad[i%bad.length].getBytes(UTF_8);
      reject(() -> LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(LumaLinkProtocol.encodeFrame(broken))),row);
      byte[] invalid = "{\"value\":\"x\"}".getBytes(UTF_8);
      invalid[10]=(byte)(128+rng.nextInt(128));
      reject(() -> LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(LumaLinkProtocol.encodeFrame(invalid))),row);
      reject(() -> LinkBundleCodec.gunzipAndParseLpenv(BundleLimits.compress(new String(broken, UTF_8))),row);
      reject(() -> BundleLimits.expand(new byte[]{31,-117,8,0,(byte)n}),row);
      reject(() -> LumaLinkProtocol.decryptLpenvWithPassphrase(broken,"fixture".toCharArray()),row);
      byte[] unsafe = manifest.put("snapshotPath", paths[i%paths.length]+n).toString().getBytes(UTF_8);
      reject(() -> CloudSyncClient.Manifest.decode(unsafe),row);
      reject(() -> PluginManifest.parsePackage(broken),row);
      byte[] damaged = plugin.clone();
      damaged[rng.nextInt(damaged.length)] = (byte)255;
      reject(() -> PluginManifest.parsePackage(damaged),row);
    }
    byte[] good = "{\"pair\":\"\\ud83d\\ude80\",\"v\":[true,null,-0.25e+2],\"text\":\"中文\"}".getBytes(UTF_8);
    check(LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(LumaLinkProtocol.encodeFrame(good)))
        .getString("pair").equals("🚀"),"unicode");
    for (var layer:BundleLimits.Layer.values()) {
      layer.check(layer.bytes);
      reject(() -> layer.check((long)layer.bytes+1),"capacity");
      reject(() -> layer.check(-1),"negative");
    }
    reject(() -> LumaLinkProtocol.readFrame(new ByteArrayInputStream(new byte[]{0,-128,0,0})), "8 MiB missing body");
    System.out.println("Wave5 wire PASS 2560 rejected inputs + Unicode and size controls");
  }

  private static void restore(JSONObject bundle, int stop, String id) throws Exception {
    AtomicReference<JSONObject> saved = new AtomicReference<>();
    Map<String,JSONObject> rows = new HashMap<>();
    var vault = new ArrayList<LumaLinkProtocol.SyncVaultEntry>();
    var boards = new HashSet<String>();
    AtomicBoolean crash = new AtomicBoolean(true);
    var target = new RestorePlan.Target() {
      void after(int stage) throws IOException {
        if (stage == stop && crash.getAndSet(false)) throw new IOException("interrupted after apply");
      }
      public void vault(List<LumaLinkProtocol.SyncVaultEntry> next) throws Exception {
        var merged = LumaLinkProtocol.mergeVaultEntries(vault,next);
        vault.clear();
        vault.addAll(merged.merged);
        after(0);
      }
      public void environment(JSONObject env) throws Exception {
        String key = env.getString("syncUuid");
        if (RestorePlan.shouldApply(rows.get(key),env)) rows.put(key,env);
        after(1);
      }
      public void workbench(JSONObject board) throws Exception {
        boards.add(board.toString());
        after(2);
      }
    };
    try {
      new RestorePlan(id,bundle).commit(0,saved::set,target);
      throw new AssertionError("missed fault");
    } catch (RestorePlan.RetryRequired expected) {
      check(saved.get().getInt("next")==stop,"retry position");
    }
    JSONObject cursor = new JSONObject(saved.get().toString());
    new RestorePlan(cursor.getString("restoreId"),new JSONObject(bundle.toString()))
        .commit(cursor.getInt("next"),saved::set,target);
    check("Committed".equals(saved.get().getString("status")) && saved.get().getInt("next")==3,"cursor");
    check(rows.size()==1 && rows.containsKey("a") && vault.size()==1 && boards.size()==1,"restore replay");
  }

  private static void cloud() throws Exception {
    var rng = new Random(SEED+1);
    var fixture = new Wave2CloudTest();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
    var workers = Executors.newFixedThreadPool(3);
    server.setExecutor(workers);
    server.createContext("/sync/",fixture::serve);
    server.start();
    try (var config = new CloudSyncClient.Config("webdav","http://127.0.0.1:"+server.getAddress().getPort(),
        "/sync/","wave5-fixture","u","fixture","","","","")) {
      var client = new CloudSyncClient(config);
      JSONObject bundle = J.obj("schema","lumapocket.bundle.v2","exportedAtMs",1L,
          "environments",J.arr(J.obj("syncUuid","a","revision",2)),
          "vault",J.arr(J.obj("id","entry","updatedAtMs",9,"password","fixture")),"workbench",J.obj());
      var first = client.uploadSnapshot(bundle,"initial");
      var files = fixture.files;
      byte[] legacy = files.get(first.snapshotPath).clone();
      files.put(Wave2CloudTest.OLD,legacy);
      byte[] old = J.obj("schema","lumapocket.cloud.v1","snapshotSha256",first.snapshotSha256,
          "sizeBytes",legacy.length).toString().getBytes(UTF_8);
      List<String> modes = new ArrayList<>();
      for (int i=0;i<5;i++) modes.addAll(List.of("partial","disconnect","archive","publish","conflict",
          "ack","fallback","migrate","tamper","success"));
      Collections.shuffle(modes,rng);
      for (int i=0;i<modes.size();i++) {
        String mode=modes.get(i);
        String index=Wave2CloudTest.INDEX;
        if ("migrate".equals(mode)) files.put(index,old);
        byte[] before=files.get(index);
        long prior=client.downloadAndVerifySnapshot().getLong("exportedAtMs");
        bundle.put("exportedAtMs",i+2L);
        fixture.fault=mode;
        long expected=prior;
        switch (mode) {
          case "conflict" -> {
            try { client.uploadSnapshot(bundle,"writer"); throw new AssertionError("lost 412"); }
            catch (CloudSyncClient.Conflict ok) { check(Arrays.equals(before,files.get(index)),mode); }
          }
          case "partial","disconnect","archive","publish","tamper" -> {
            reject(() -> client.uploadSnapshot(bundle,"writer"),mode);
            check(Arrays.equals(before,files.get(index)),mode);
          }
          default -> {
            var published=client.uploadSnapshot(bundle,"writer");
            check(published.previous!=null,mode);
            if ("migrate".equals(mode)) check(Wave2CloudTest.OLD.equals(published.previous.snapshotPath),mode);
            if ("fallback".equals(mode)) {
              byte[] data=files.get(published.snapshotPath);
              byte[] damaged=data.clone();
              damaged[rng.nextInt(data.length)]^=1;
              files.put(published.snapshotPath,damaged);
              check(client.downloadAndVerifySnapshot().getLong("exportedAtMs")==prior && client.recoveredPrevious,mode);
              files.put(published.snapshotPath,data);
            }
            expected=i+2L;
          }
        }
        fixture.fault="";
        JSONObject recovered=new CloudSyncClient(config).downloadAndVerifySnapshot();
        check(recovered.getLong("exportedAtMs")==expected,mode+" "+i);
        restore(recovered,rng.nextInt(3),"retry-"+i);
      }
      check(fixture.partialWrites.get()>=5 && fixture.conflicts.get()==5,"fault delivery");
    } finally {
      server.stop(0);
      workers.shutdownNow();
      check(workers.awaitTermination(10,TimeUnit.SECONDS),"cloud threads");
    }
    System.out.println("Wave5 cloud PASS 50 verified rounds, 10 modes x 5, 50 journal retries");
  }

  private static void await(BooleanSupplier condition, String label) throws InterruptedException {
    long start = System.nanoTime();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime()-start > TimeUnit.SECONDS.toNanos(20)) throw new AssertionError(label);
      Thread.sleep(5);
    }
  }

  private static final class Stream implements ProxySessions.Remote {
    final ProxySessions.Session session;
    final AtomicInteger closed = new AtomicInteger();
    final CountDownLatch fin = new CountDownLatch(1);
    final BlockingQueue<byte[]> responses = new LinkedBlockingQueue<>();
    Stream(ProxySessions.Session session) { this.session = session; }
    public byte[] readBlocking(int limit) throws IOException {
      try { return responses.take(); }
      catch (InterruptedException e) { throw new IOException(e); }
    }
    public void writeAllBlocking(byte[] bytes) {}
    public void finishSendBlocking() { fin.countDown(); }
    public void close() { closed.incrementAndGet(); responses.offer(new byte[0]); }
  }

  private static Socket connect(int port) throws IOException {
    Socket socket = new Socket();
    try {
      socket.connect(new InetSocketAddress("127.0.0.1",port),5000);
      socket.setSoTimeout(10000);
      socket.getOutputStream().write("CONNECT fixture.invalid:443 HTTP/1.1\r\n\r\n".getBytes(UTF_8));
      return socket;
    } catch (IOException failure) {
      socket.close();
      throw failure;
    }
  }

  private static long descriptors() {
    var bean = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
    return bean instanceof com.sun.management.UnixOperatingSystemMXBean unix
        ? unix.getOpenFileDescriptorCount() : -1;
  }

  private static void tunnels() throws Exception {
    var rng = new Random(SEED + 2);
    // Initialise the platform socket provider before taking the FD baseline.
    try (ServerSocket warm = new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
      check(warm.isBound(),"socket setup");
    }
    long before = descriptors();
    int cases = 0;
    int[] modes = new int[5];
    for (int round=0;round<16;round++) {
      boolean idle = round==15;
      int size = idle ? 20 : 32;
      List<Socket> clients = new ArrayList<>();
      List<Stream> streams = new ArrayList<>();
      var opened = new LinkedBlockingQueue<Stream>();
      LumaProxyTunnel.Opener opener = (host,port,session) -> {
        check(host.equals("fixture.invalid") && port==443,"CONNECT");
        var stream = new Stream(session);
        session.attach(stream);
        opened.add(stream);
        return stream;
      };
      long timeout = idle ? 2000 : 120000;
      try (var a=LumaProxyTunnel.startPcTunnel(opener,timeout);
           var b=LumaProxyTunnel.startPcTunnel(opener,timeout)) {
        for (int i=0;i<size;i++) {
          Socket socket=connect((i%2==0?a:b).localPort());
          clients.add(socket);
          byte[] response="HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(UTF_8);
          check(Arrays.equals(socket.getInputStream().readNBytes(response.length),response),"handshake");
          streams.add(Objects.requireNonNull(opened.poll(10,TimeUnit.SECONDS)));
        }
        if (!idle) {
          check(a.activeCount()==16 && b.activeCount()==16 && ProxySessions.availablePermits()==0,"capacity");
          try (var overflow=LumaProxyTunnel.startPcTunnel(opener); var extra=connect(overflow.localPort())) {
            try { check(extra.getInputStream().read()==-1,"33rd connection"); }
            catch (SocketException reset) { /* Refusal can reset a connection with unread input. */ }
            check(opened.isEmpty() && overflow.activeCount()==0,"process cap");
          }
        }
        List<Integer> order=new ArrayList<>();
        for (int i=0;i<size;i++) order.add(i);
        Collections.shuffle(order,rng);
        for (int i:order) {
          var socket=clients.get(i);
          var remote=streams.get(i);
          int action=idle ? 4 : rng.nextInt(4);
          modes[action]++;
          switch (action) {
            case 0 -> {
              socket.shutdownOutput();
              check(remote.fin.await(10,TimeUnit.SECONDS),"FIN");
              remote.responses.add(new byte[]{42});
              remote.responses.add(new byte[0]);
              check(socket.getInputStream().read()==42 && socket.getInputStream().read()==-1,"late response");
            }
            case 1 -> {
              remote.responses.add(new byte[0]);
              check(socket.getInputStream().read()==-1,"reverse FIN");
              socket.shutdownOutput();
              check(remote.fin.await(10,TimeUnit.SECONDS),"client FIN");
            }
            case 2 -> { socket.setSoLinger(true,0); socket.close(); }
            case 3 -> remote.session.close();
            case 4 -> { /* Only the idle timer can release this session. */ }
          }
          cases++;
        }
        await(() -> a.activeCount()+b.activeCount()==0 && ProxySessions.availablePermits()==32,"permits");
        for (var stream:streams)
          check(stream.closed.get()==1 && stream.session.client.isClosed(),"close ownership");
      } finally {
        for (var socket:clients) socket.close();
      }
      check(clients.stream().allMatch(Socket::isClosed),"fixture sockets");
    }
    await(() -> Thread.getAllStackTraces().keySet().stream()
        .noneMatch(thread -> thread.isAlive() && thread.getName().startsWith("luma-proxy-")),"proxy threads");
    System.out.println("FIN / reverse FIN / RST / cancel / idle " + Arrays.toString(modes));
    for (int count:modes) check(count>0,"missing mode");
    long after=descriptors();
    if (System.getProperty("os.name").startsWith("Windows")) {
      // Windows has no UnixOperatingSystemMXBean. Check this JVM's own TCP endpoints.
      String script = "$ErrorActionPreference='Stop'; $rows=@(Get-NetTCPConnection | Where-Object {"
          + "$_.OwningProcess -eq " + ProcessHandle.current().pid()
          + " -and $_.State -ne 'TimeWait'}); $rows.Count";
      Process probe = new ProcessBuilder("powershell.exe","-NoProfile","-NonInteractive","-Command",script)
          .redirectErrorStream(true).start();
      try {
        check(probe.waitFor(45,TimeUnit.SECONDS) && probe.exitValue()==0,"TCP inventory");
        String count=new String(probe.getInputStream().readAllBytes(),UTF_8).trim();
        check("0".equals(count),"JVM still owns TCP endpoints: "+count);
        System.out.println("Wave5 Windows JVM TCP endpoints after teardown = 0");
      } finally { probe.destroyForcibly(); }
    }
    check(cases==500 && (before<0 || after<=before),"descriptor growth "+before+" -> "+after);
    System.out.println("Wave5 tunnels PASS 500 sessions, active=0, permits=32/32, threads=0, socket pairs closed=500, OS FD "
        +(before<0 ? "unavailable" : before+" -> "+after));
  }

  private static void link() {
    Random rng=new Random(SEED+3);
    var active=new ConcurrentHashMap<String,Long>();
    var requests=new LinkOperations.PendingQuotaRefresh();
    var stopped=new AtomicInteger();
    var state=new AtomicReference<>(KeepAlivePolicy.State.ENABLED);
    for (long round=1;round<=500;round++) {
      long old=round*2, current=old+1;
      String node="peer"+rng.nextInt(4);
      LinkOperations.acknowledge(active,node,old);
      check(!LinkOperations.acceptEpoch(null,old,true,true),"network loss");
      active.clear();
      check(!LinkOperations.acceptEpoch(current,old,true,true)
          && !LinkOperations.acceptEpoch(current,current,true,false)
          && !LinkOperations.acceptEpoch(current,current,false,true),"stale job");
      check(LinkOperations.acceptEpoch(current,current,true,true),"recovery");
      LinkOperations.acknowledge(active,node,current);
      LinkOperations.acknowledge(active,node,old);
      check(!LinkOperations.release(active,node,old) && active.get(node)==current,"old finally");
      check(LinkOperations.release(active,node,current) && active.isEmpty(),"current finally");
      long delay=LinkRetry.delayMillis(rng.nextInt(16));
      check(delay>=1600 && delay<=60000,"retry");
      var count=new AtomicInteger();
      int waiters=2+rng.nextInt(10);
      for (int i=0;i<waiters;i++) {
        boolean probe=i==1 || (i>1 && rng.nextBoolean());
        check(requests.offer(probe, ok -> {check(ok,"offline");count.incrementAndGet();})==(i==0),"admission");
      }
      check(requests.finish()==null && count.get()==0,"deferred probe");
      check(!requests.offer(true,ok->count.incrementAndGet()),"coalesced");
      requests.finish().forEach(fn->fn.accept(true));
      check(count.get()==waiters+1,"exactly once");
      boolean failure=rng.nextBoolean();
      KeepAlivePolicy.onTimeout(next -> {
        state.set(next);
        if (failure) throw new IllegalStateException("preferences");
      },stopped::incrementAndGet);
      check(stopped.get()==round && state.get()==KeepAlivePolicy.restore(false,true),"timeout");
    }
    System.out.println("Wave5 link PASS 500 loss/recovery, epoch, probe and timeout sequences");
  }

  private static void tabs() throws Exception {
    Random rng=new Random(SEED+4);
    Map<String,String> saved=new HashMap<>();
    Map<String,SessionSnapshot> snapshots=new HashMap<>();
    for (int generation=1;generation<=200;generation++) {
      String uuid="environment-"+(generation%5);
      if (saved.containsKey(uuid)) {
        JSONObject tabs=new JSONObject(saved.get(uuid)).getJSONObject("tabs");
        var prior=snapshots.get(uuid);
        check(!prior.owns(uuid,generation) && prior.activeIndex==tabs.getInt("activeIndex"),"generation/index");
        check(tabs.getJSONArray("urls").toString().equals(new JSONArray(prior.tabs).toString()),"tabs");
      }
      List<String> urls=new ArrayList<>();
      int size=3+rng.nextInt(48);
      for (int i=0;i<size;i++) urls.add("https://example.invalid/"+generation+"/"+i);
      int selected=rng.nextInt(size);
      var snapshot=new SessionSnapshot(uuid,generation,urls,selected);
      urls.clear();
      JSONObject existing=saved.containsKey(uuid) ? new JSONObject(saved.get(uuid)) : J.obj("syncUuid",uuid);
      saved.put(uuid,snapshot.apply(existing,null,"fixture").json);
      snapshots.put(uuid,snapshot);
      check(snapshot.tabs.size()==size && snapshot.owns(uuid,generation),"immutable");
      Set<Integer> live=new HashSet<>();
      for (int i=0;i<size;i++) live.add(i);
      for (int limit:new int[]{3,2,1}) {
        var entries=new ArrayList<TabHibernationPolicy.Entry>();
        for (int i=0;i<size;i++) entries.add(new TabHibernationPolicy.Entry(i,i==selected,live.contains(i),false,rng.nextLong()));
        live.removeAll(TabHibernationPolicy.selectForHibernation(entries,limit));
        check(live.size()==limit && live.contains(selected),"surface budget");
      }
    }
    for (var entry:snapshots.entrySet()) {
      JSONObject data=new JSONObject(saved.get(entry.getKey())).getJSONObject("tabs");
      check(data.getInt("activeIndex")==entry.getValue().activeIndex
          && data.getJSONArray("urls").toString().equals(new JSONArray(entry.getValue().tabs).toString()),"final tabs");
    }
    System.out.println("Wave5 tabs PASS 200 switches, 600 LRU checks, 3/2/1");
  }

  public static void main(String[] args) throws Exception {
    wire();
    link();
    tabs();
    tunnels();
    cloud();
  }
}
