package local.pocketchat;

import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import local.pocketchat.CloudSyncClient.Problem;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Real loopback sockets, durable files and explicitly ordered callbacks. */
public final class Wave6BlindAuditFixTest {
  interface Action { void run() throws Exception; }
  private static void check(boolean value,String message){
    if(!value)throw new AssertionError(message);
  }
  private static void reject(Action task)throws Exception{
    try{task.run();}catch(IOException expected){return;}
    throw new AssertionError("expected rejection");
  }
  private static final Path ROOT=Path.of(System.getProperty("pocketchat.repo.root","."));

  private static void transfers(Path temp)throws Exception{
    String node="a".repeat(64), other="b".repeat(64);
    long epoch=PeerAccess.epoch(node);
    var lease=PeerAccess.claim(node,"ticket");
    Path part=temp.resolve("transfer.part");
    byte[] data="entire contents".getBytes(UTF_8);
    Files.write(part,data);
    String hash=Sha256.hash(data);
    var worker=Executors.newSingleThreadExecutor();
    try{
      worker.submit(()->{
        reject(()->{
          try(var duplicate=PeerAccess.claim(node,"ticket")){Files.write(part,new byte[0]);}
        });
        try(var independent=PeerAccess.claim(other,"ticket")){return true;}
      }).get(5,TimeUnit.SECONDS);
      byte[] copied=Files.readAllBytes(part);
      var digest=MessageDigest.getInstance("SHA-256");
      PeerAccess.verify(data.length,copied.length,hash,digest.digest(copied));
      reject(()->PeerAccess.verify(data.length,0,hash,digest.digest(new byte[0])));
      reject(()->PeerAccess.verify(data.length,data.length,hash,digest.digest(new byte[data.length])));
      var registry=BlobTicketRegistry.shared();
      var ticket=registry.issue("safe.txt",data.length,hash,"text/plain",node,"fixture");
      var closes=new AtomicInteger();
      try(var hook=PeerAccess.watch(node,epoch,closes::incrementAndGet)){
        var queued=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var send=worker.submit(()->{
          queued.countDown();
          check(release.await(5,TimeUnit.SECONDS),"dequeue");
          reject(()->PeerAccess.require(node,epoch));
          return true;
        });
        check(queued.await(5,TimeUnit.SECONDS),"queued");
        PeerAccess.revoke(node);
        check(closes.get()==1&&!PeerAccess.valid(node,PeerAccess.epoch(node)),"disabled");
        reject(()->PeerAccess.watch(node,epoch,()->{}));
        check(!registry.validateAccess(ticket.ticketId,node,0,System.currentTimeMillis()).ok,"old ticket");
        new PeerAccess.Pairings().replace(node,PeerAccess.epoch(node),blocked->{},()->{},()->{});
        release.countDown();
        check(send.get(5,TimeUnit.SECONDS)&&PeerAccess.valid(other,0),"fixed recipient");
      }
    }finally{lease.close();worker.shutdownNow();}
    try(var next=PeerAccess.claim(node,"ticket")){check(Files.size(part)==data.length,"part integrity");}
    System.out.println("Wave6 P1-06/07/08 PASS publication owner, pinned queue, revoke and re-pair");
  }

  private static void tls()throws Exception{
    reject(()->LumaProxyTunnel.startStandardProxy(J.obj("scheme","unknown","host","localhost","port",443)));
    var loop=InetAddress.getByName("127.0.0.1");
    try(var upstream=new ServerSocket(0,1,loop);
        var tunnel=LumaProxyTunnel.startStandardProxy(J.obj("scheme","https","host","127.0.0.1",
            "port",upstream.getLocalPort(),"username","fixture","password","fixture"));
        var browser=new Socket(loop,tunnel.localPort())){
      upstream.setSoTimeout(5000);browser.setSoTimeout(10000);
      browser.getOutputStream().write("CONNECT test.invalid:443 HTTP/1.1\r\n\r\n".getBytes(UTF_8));
      try(var server=upstream.accept()){
        server.setSoTimeout(5000);
        check(server.getInputStream().read()==22,"TLS handshake before CONNECT");
      }
      check(new String(browser.getInputStream().readAllBytes(),UTF_8).contains("502"),"no direct fallback");
    }
    System.out.println("Wave6 P1-09 PASS real TLS ClientHello and handshake failure");
  }

  private static JSONObject item(String id, boolean done){return J.obj("id",id,"text",id,"done",done);}
  private static String memo(Object... items){return J.obj("items",J.arr(items)).toString();}

  private static void expectProblem(Problem problem, Action task) throws Exception {
    try { task.run(); }
    catch (CloudSyncClient.Failure failure) {
      check(failure.problem == problem, "expected " + problem + ", saw " + failure.problem);
      return;
    }
    throw new AssertionError("missing rejection " + problem);
  }

  private static void expectConflict(Action task) throws Exception {
    try { task.run(); }
    catch (CloudSyncClient.Conflict expected) { return; }
    throw new AssertionError("must re-merge before publication");
  }

  private static void cloud()throws Exception{
    var test=new Wave2CloudTest();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),8);
    var target = new AtomicReference<String>();
    var previous = new AtomicReference<String>();
    var status = new AtomicInteger();
    var previousReads = new AtomicInteger();
    var restoreDuringUpload = new AtomicReference<Runnable>();
    server.createContext("/sync/",http -> {
      String path = http.getRequestURI().getPath().substring("/sync/".length());
      if ("GET".equals(http.getRequestMethod())) {
        if (path.equals(previous.get())) previousReads.incrementAndGet();
        int code = status.get();
        if (path.equals(target.get()) && code != 0) {
          try (http) {
            if (code == -1) return; // Close before response headers, including any transport retry.
            if (code == -2) {
              http.getResponseHeaders().set("Connection", "close");
              http.sendResponseHeaders(200, test.files.get(path).length);
              http.getResponseBody().write(0);
              return;
            }
            http.sendResponseHeaders(code, -1);
          }
          return;
        }
      } else if (path.startsWith("manifests/") && "PUT".equals(http.getRequestMethod())) {
        Runnable restore = restoreDuringUpload.getAndSet(null);
        if (restore != null) restore.run();
      }
      test.serve(http);
    });
    server.start();
    try(var config=new CloudSyncClient.Config("webdav","http://127.0.0.1:"+server.getAddress().getPort(),
        "/sync/","wave6-fixture","u","fixture","","","","")){
      var client=new CloudSyncClient(config);
      var bundle=J.obj("schema","lumapocket.bundle.v2","exportedAtMs",1L,"vault",J.arr(),"environments",J.arr());
      var first=client.uploadSnapshot(bundle,"initial");
      String base=CloudSyncClient.version(first);
      client.requireBase(base);
      var pointer=test.files.get(Wave2CloudTest.INDEX);
      for(String mode:List.of("weak","noTag","conflict")){
        test.fault=mode;
        try{client.uploadSnapshot(bundle,"blocked");throw new AssertionError(mode);}
        catch(CloudSyncClient.Conflict expected){check(Arrays.equals(pointer,test.files.get(Wave2CloudTest.INDEX)),mode);}
      }
      test.fault="";
      var other=new CloudSyncClient(config);
      other.uploadSnapshot(bundle,"new generation");
      var stale=new CloudSyncClient(config);
      stale.requireBase(base);
      reject(()->stale.uploadSnapshot(bundle,"stale retry"));
      stale.downloadAndVerifySnapshot();
      stale.requireBase(CloudSyncClient.version(stale.lastManifest));
      var merged=stale.uploadSnapshot(bundle,"merged");
      stale.requireBase(CloudSyncClient.version(merged));
      var duplicate=J.obj("memos",J.arr(J.obj("id","board","items",J.arr(item("x",true),item("x",false)))));
      bundle.put("workbench",duplicate);
      expectProblem(Problem.STRUCTURE, () -> stale.uploadSnapshot(bundle, "invalid"));
      reject(()->CloudSyncClient.validateBundle(J.obj("schema","lumapocket.bundle.v2","environments",J.arr(),
          "extra",new JSONArray("[".repeat(65)+"]".repeat(65)))));
      // A valid pointer alone cannot prove that the current object is broken.
      target.set(merged.snapshotPath);
      previous.set(merged.previous.snapshotPath);
      var clean = client.downloadAndVerifySnapshot();
      int published = test.version.get();
      for (int code : List.of(503, 408, 429, 401, 403, 206, -1, -2)) {
        status.set(code);
        Problem kind = code == 401 || code == 403 ? Problem.AUTH : Problem.TRANSPORT;
        expectProblem(kind, client::downloadAndVerifySnapshot);
        check(client.lastManifest == null && !client.recoveredPrevious && client.recoveryCause == null,
            "stale recovery state " + code);
        expectConflict(() -> CloudSyncClient.restoreBase(merged, kind));
      }
      status.set(0);
      try (var wrong = new CloudSyncClient.Config("webdav",config.endpointUrl,"/sync/","wrong",
          "u","fixture","","","","")) {
        expectProblem(Problem.UNLOCK, new CloudSyncClient(wrong)::downloadAndVerifySnapshot);
      }
      check(previousReads.get() == 0, "transient failure or wrong credentials read the previous generation");
      status.set(404);
      var fallback = client.downloadAndVerifySnapshot();
      check(client.recoveryCause == Problem.MISSING && client.recoveredPrevious, "missing object");
      expectProblem(Problem.CONFIRM_REPAIR, () -> client.uploadSnapshot(fallback, "same client"));
      var repair = new CloudSyncClient(config);
      repair.requireBase(CloudSyncClient.restoreBase(client.lastManifest, client.recoveryCause));
      expectProblem(Problem.CONFIRM_REPAIR, () -> repair.uploadSnapshot(fallback, "ordinary"));
      status.set(503);
      expectProblem(Problem.TRANSPORT, client::downloadAndVerifySnapshot);
      check(client.recoveryCause == null && !client.recoveredPrevious && client.lastManifest == null,
          "failed retry retained previous authorization");
      expectProblem(Problem.TRANSPORT, () -> repair.repairSnapshot(fallback, "repair", ""));
      status.set(0);
      expectConflict(() -> repair.repairSnapshot(fallback, "recovered", ""));
      byte[] healthy = test.files.get(merged.snapshotPath);
      byte[] corrupt = healthy.clone();
      corrupt[0] ^= 1;
      test.files.put(merged.snapshotPath, corrupt);
      expectConflict(() -> repair.repairSnapshot(fallback, "cause changed", ""));
      client.downloadAndVerifySnapshot();
      check(client.recoveryCause == Problem.DIGEST, "digest mismatch");
      repair.requireBase(CloudSyncClient.restoreBase(client.lastManifest, client.recoveryCause));
      restoreDuringUpload.set(() -> test.files.put(merged.snapshotPath, healthy));
      expectConflict(() -> repair.repairSnapshot(fallback, "recovered after staging", ""));
      check(restoreDuringUpload.get() == null && test.version.get() == published
          && client.downloadAndVerifySnapshot().toString().equals(clean.toString())
          && client.lastManifest.generation.equals(merged.generation), "healthy generation lost");
      System.out.println("W6-02 PASS 503/408/429, auth, partial, disconnect, short read, passphrase, missing, digest, recovery before and during repair");

      // Valid envelope and digest, invalid business structure. Recover the predecessor.
      byte[] compressed=BundleLimits.compress(bundle.toString());
      byte[] sealed=AgeV1Codec.encryptWithPassphrase(compressed,"wave6-fixture".toCharArray());
      var bad=CloudSyncClient.Manifest.prepare(bundle,"external","n",sealed,merged);
      test.files.put(bad.snapshotPath,sealed);
      test.files.put(bad.manifestPath,bad.encode());
      test.files.put(Wave2CloudTest.INDEX,bad.encode());
      var restored=client.downloadAndVerifySnapshot();
      check(client.recoveredPrevious && client.lastManifest.generation.equals(merged.generation),"schema fallback");
      check(client.recoveryCause == Problem.STRUCTURE, "business structure");
      client.requireBase("repair/" + CloudSyncClient.version(bad));
      expectConflict(() -> client.repairSnapshot(restored, "legacy authorization", ""));
      client.requireBase(CloudSyncClient.restoreBase(client.lastManifest,client.recoveryCause));
      check(client.repairSnapshot(restored,"repair","").previous.generation.equals(merged.generation),"repair base");
    }finally{server.stop(0);}
    System.out.println("Wave6 P1-01/02 PASS no/weak ETag, 412, stale restart, merge, business fallback and repair");
  }

  private static void workbench(Path root)throws Exception{
    var dir=Files.createDirectory(root.resolve("plugins"));
    var store=new PluginStore(dir.toFile());
    byte[] raw=Files.readAllBytes(ROOT.resolve("plugins/widget-memo.pcplugin"));
    String id=store.install(raw,Sha256.hash(raw),"fixture").manifest.id;
    String duplicated=memo(item("a",false),item("a",true));
    store.updateWidgetData(id,duplicated);
    String fixed=store.getInstalled(id).record.widgetDataJson;
    check(!fixed.equals(duplicated)&&fixed.equals(new PluginStore(dir.toFile()).getInstalled(id).record.widgetDataJson),"stable migration");
    Path disk=root.resolve("board.json");
    String target=memo(item("a",true));
    reject(()->MemoOps.prepare(new JSONObject(),target,b->Files.writeString(disk,b.toString()),
        data->{throw new IOException("power loss before projection");}));
    var reopened=new PluginStore(dir.toFile());
    MemoOps.recover(new JSONObject(Files.readString(disk)),b->Files.writeString(disk,b.toString()),
        data->reopened.updateWidgetData(id,data));
    check(target.equals(reopened.getInstalled(id).record.widgetDataJson),"projection replay");
    check(!new JSONObject(Files.readString(disk)).has("pendingProjection"),"phase");
    var serial=Executors.newSingleThreadExecutor();
    try{
      String edited=memo(item("b",false),item("a",true));
      String synced=memo(item("a",true),item("c",false));
      var pending=serial.submit(()->reopened.updateWidgetData(id,synced));
      var edit=serial.submit(()->reopened.updateWidgetData(id,MemoOps.patch(target,edited,
          reopened.getInstalled(id).record.widgetDataJson)));
      check(pending.get()&&edit.get(),"race");
      String result=reopened.getInstalled(id).record.widgetDataJson;
      check(new JSONObject(result).getJSONArray("items").length()==3,"lost memo");
      result=MemoOps.patch(target,memo(item("a",false)),result);
      result=MemoOps.patch(target,memo(item("a",false)),result);
      check(new JSONObject(result).getJSONArray("items").getJSONObject(1).getBoolean("done"),"double toggle");
    }finally{serial.shutdownNow();}
    MemoOps.prepare(new JSONObject(),memo(),b->Files.writeString(disk,b.toString()),data->reopened.updateWidgetData(id,data));
    check(memo().equals(reopened.getInstalled(id).record.widgetDataJson),"empty projection");
    reject(()->reopened.updateWidgetData(id,J.obj("text","\"".repeat(33000)).toString()));
    check(memo().equals(reopened.getInstalled(id).record.widgetDataJson),"oversized save retained prior data");
    Path original=dir.resolve(id+"-"+Sha256.hash(raw)+".pcplugin");
    byte[] next=Arrays.copyOf(raw,raw.length+1);
    next[raw.length]='\n';
    reopened.install(next,Sha256.hash(next),"fixture");
    check(Files.exists(original),"previous generation retained");
    reopened.setEnabled(id,false);
    check(!Files.exists(original),"orphan collected");
    var failed=new PluginStore(dir.toFile(),step->{if(step.equals("package"))throw new IOException("interrupted");});
    reject(()->failed.install(raw,Sha256.hash(raw),"fixture"));
    check(!Files.exists(original)&&reopened.getInstalled(id)!=null,"failed install GC");
    System.out.println("Wave6 P1-02/03/04 P2-05/06 P3-05 PASS real plugin files, interrupted projection, replay, edit and GC");
  }

  private static void callbacks()throws Exception{
    check(BrowserEpoch.reusable(false,true,1,1,"a","a",true),"identical open");
    check(!BrowserEpoch.reusable(true,true,1,1,"a","a",true)
        && !BrowserEpoch.reusable(false,false,1,1,"a","a",true)
        && !BrowserEpoch.reusable(false,true,1,2,"a","a",true)
        && !BrowserEpoch.reusable(false,true,1,1,"a","b",true)
        && !BrowserEpoch.reusable(false,true,1,1,"a","a",false),"reopen");
    check(BrowserEpoch.needsPull(1,2,true)&&BrowserEpoch.needsPull(1,2,true)
        && !BrowserEpoch.needsPull(2,2,true),"failed pull retry");
    var qr=new BrowserEpoch.Once<String>();
    qr.set("A",4,"scan");
    check(qr.take("B",4)==null,"different identity");
    qr.set("A",4,"scan");
    check(qr.take("A",5)==null,"different generation");
    qr.set("A",4,"scan");
    check("scan".equals(qr.take("A",4))&&qr.take("A",4)==null,"single delivery");
    var tab=new BrowserEpoch.Download();
    tab.start(7,3);
    check(!tab.finish(8,3)&&!tab.finish(7,4),"stale download");
    tab.cancel();
    check(!tab.finish(7,3),"navigated tab");
    tab.start(8,5);
    check(tab.finish(8,5)&&!tab.finish(8,5),"exactly one close");
    var first=new BrowserEpoch.Waiters();
    var second=new BrowserEpoch.Waiters();
    var released=new AtomicInteger();
    first.pending.add(()->{throw new AssertionError("dead host");});
    first.cancel();
    second.pending.add(released::incrementAndGet);
    first.drain(second).forEach(Runnable::run);
    second.drain(second).forEach(Runnable::run);
    second.drain(second).forEach(Runnable::run);
    check(released.get()==1,"old timeout cannot release new host");

    var busy=new ThreadPoolExecutor(6,6,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(48));
    var gate=new CountDownLatch(1);
    try{
      for(int i=0;i<54;i++)busy.execute(()->{
        try{gate.await();}catch(InterruptedException stop){Thread.currentThread().interrupt();}
      });
      AtomicReference<List<String>> result=new AtomicReference<>();
      LinkOperations.submit(busy,()->{throw new AssertionError("unexpected admission");},()->result.set(List.of()));
      check(result.get()!=null&&result.get().isEmpty(),"RPC saturation");
    }finally{gate.countDown();busy.shutdownNow();}
    System.out.println("Wave6 P2-13/15 PASS saturated 6+48 executor and old host timeout");

    var executor=Executors.newFixedThreadPool(3);
    try {
      for(int round=0;round<100;round++){
        var calls=new AtomicInteger();
        var batch=new BrowserEpoch.Batch(4,calls::incrementAndGet);
        batch.result(0,true);
        batch.result(1,false);
        batch.result(2,null);
        var a=executor.submit(batch::timeout);
        var b=executor.submit(()->batch.result(0,true));
        a.get();b.get();
        batch.result(3,true);
        check(batch.ok==1&&batch.errors==1&&batch.rejected==1&&batch.timedOut==1
            &&!batch.success()&&calls.get()==1,"late callback");
      }
      var reads=new DownloadReadGate();
      var posted=new LinkedBlockingQueue<Runnable>();
      check(reads.begin(1,1),"read");
      executor.submit(()->posted.add(reads::complete)).get();
      check(!reads.begin(2,1),"queued resume");
      posted.take().run();
      check(reads.replay(2)&&reads.begin(2,1),"resume after posted completion");
      var req=new LinkOperations.PendingQuotaRefresh();
      AtomicInteger sent=new AtomicInteger();
      check(req.offer(false,ok->sent.incrementAndGet()),"initial quota");
      check(!executor.submit(()->req.offer(false,true,ok->sent.incrementAndGet())).get(),"switch");
      check(req.finish()==null&&!req.probing(),"changed data needs a new query");
      check(!req.offer(true,ok->sent.incrementAndGet())&&req.finish()==null&&req.probing(),"forced probe");
      req.finish().forEach(f->f.accept(true));
      check(sent.get()==3,"quota callbacks");
    }finally{executor.shutdownNow();}
    System.out.println("Wave6 P1-05 P2-04/08/09/10/12/14/16 PASS stale generations, cookie timeouts, resume and quota");
  }

  public static void main(String[] args)throws Exception{
    Path root=Files.createTempDirectory("wave6-");
    try{
      transfers(root);
      tls();
      cloud();
      workbench(root);
      callbacks();
    }finally{
      try(var paths=Files.walk(root)){
        for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(path);
      }
    }
  }
}
