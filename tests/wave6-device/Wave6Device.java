package local.pocketchat;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

/** Disposable x86_64 emulator only. Exercise the application's actual storage and Activity queue. */
public final class Wave6Device extends Instrumentation {
  @Override public void onCreate(Bundle options){ super.onCreate(options); start(); }

  private static void check(boolean ok,String step){ if(!ok)throw new AssertionError(step); }

  @Override public void onStart(){
    Bundle result=new Bundle();
    try {
      Context app=getTargetContext();
      check(app.getPackageName().equals("local.pocketchat.debug"),"debug target");
      projection(app);
      queues(app);
      inbox();
      browser(app);
      cookies(app);
      downloads(app);
      qr(app);
      result.putString("wave6","PASS");
      finish(Activity.RESULT_OK,result);
    }catch(Throwable e){
      result.putString("failure",android.util.Log.getStackTraceString(e));
      finish(Activity.RESULT_CANCELED,result);
    }
  }

  private java.util.concurrent.ExecutorService pool(String name)throws Exception{
    var ref=LumaLinkManager.class.getDeclaredField(name);
    ref.setAccessible(true);
    return (java.util.concurrent.ExecutorService)ref.get(null);
  }
  private void queues(Context app)throws Exception{
    String node="a".repeat(64);
    var peer=new LumaLinkStore.TrustedPeer(node,"A","windows","",List.of(),1,1);
    var alternate=new LumaLinkStore.TrustedPeer("b".repeat(64),"B","windows","",List.of(),2,2);
    LumaLinkStore.upsertTrustedPeer(app,peer,peer.epoch);
    LumaLinkStore.upsertTrustedPeer(app,alternate,alternate.epoch);
    long generation=PeerAccess.epoch(node);
    var transfers=pool("TRANSFERS");
    var ready=new CountDownLatch(2);
    var release=new CountDownLatch(1);
    Runnable block=()->{
      ready.countDown();
      try{release.await(15,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    };
    var cancelled=new CountDownLatch(1);
    try{
      transfers.execute(block);
      transfers.execute(block);
      check(ready.await(5,TimeUnit.SECONDS),"file queue");
      LumaLinkManager.sendDownloadedFileToPc(app,node,generation,J.obj(),"workbench",
          (ok,id,msg)->{if(!ok&&msg.contains("尚未配对"))cancelled.countDown();});
      LumaLinkStore.revokePending(node);
      long revoked=PeerAccess.epoch(node);
      // Simulate unavailable storage on this isolated emulator, then restore the original fixture.
      SecretStore secrets=new SecretStore(app);
      byte[] previous=secrets.get("lumalink-trusted-peers");
      secrets.remove("lumalink-trusted-peers");
      check(!LumaLinkStore.retryRemoval(app,node,revoked),"missing peer store");
      secrets.put("lumalink-trusted-peers",previous);
      check(!LumaLinkStore.isTrusted(app,node)&&LumaLinkStore.isTrusted(app,alternate.nodeId),"disabled after failure");
      check(LumaLinkStore.retryRemoval(app,node,revoked),"retry delete");
      check(!LumaLinkStore.isTrusted(app,node),"unpaired");
    }finally{release.countDown();}
    check(cancelled.await(5,TimeUnit.SECONDS),"did not cancel old target");
    var rpc=pool("RPC");
    var saturated=new CountDownLatch(1);
    var delivered=new CountDownLatch(1);
    try{
      for(int i=0;i<54;i++)rpc.execute(()->{
        try{saturated.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
      });
      LumaLinkManager.fetchRemoteDownloadStatus(app,"",20,(ok,rows,msg)->{
        if(!ok&&rows!=null)delivered.countDown();
      });
      check(delivered.await(5,TimeUnit.SECONDS),"saturation response");
    }finally{saturated.countDown();}
    check(LumaLinkStore.removeTrustedPeer(app,alternate.nodeId),"cleanup peer");
  }

  private void projection(Context app)throws Exception{
    var registry=new PluginStore(new File(app.getFilesDir(),"plugins"));
    byte[] raw;
    try(var in=app.getAssets().open("plugins-mirror/widget-memo.pcplugin")){
      raw=in.readAllBytes();
    }
    String id=registry.install(raw,Sha256.hash(raw),"device").manifest.id;
    JSONObject row=J.obj("id","x","text","fixture","done",false);
    registry.updateWidgetData(id,J.obj("items",J.arr(row)).toString());
    row.put("done",true);
    String target=J.obj("items",J.arr(row)).toString();
    JSONObject memo=J.obj("id","pocketchat-widget-memo","title","test","items",J.arr(row),"updatedAtMs",17L);
    SecretStore secrets=new SecretStore(app);
    String storage="lumalink-workbench-state";
    try{
      MemoOps.prepare(J.obj("memos",J.arr(memo)),target,
          value->secrets.put(storage,value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)),
          value->{throw new IOException("interrupted");});
      throw new AssertionError("missed fault");
    }catch(IOException expected){check("interrupted".equals(expected.getMessage()),"journal write");}
    for(int replay=0;replay<2;replay++){
      var state=SyncedWorkbenchStore.loadChecked(app);
      check(state.memos.get(0).items.get(0).done && state.memos.get(0).updatedAtMs==17,"version drift");
      check(target.equals(registry.getInstalled(id).record.widgetDataJson),"projection");
    }
    var deleted=new LumaLinkProtocol.SyncMemo("pocketchat-widget-memo","test","",List.of(),18,true);
    SyncedWorkbenchStore.mergeFromRemote(app,List.of(deleted),List.of(),List.of());
    check(new JSONObject(registry.getInstalled(id).record.widgetDataJson).getJSONArray("items").length()==0,"empty projection");
    check(SyncedWorkbenchStore.loadChecked(app).memos.get(0).deleted,"resurrection");
  }

  private void inbox()throws Exception{
    var delivered=new CountDownLatch(1);
    var count=new AtomicInteger();
    SyncedWorkbenchStore.InboxListener listener=scope->{count.incrementAndGet();delivered.countDown();};
    var msg=new LumaLinkProtocol.InboxItem("wave6","clipboard","text","fixture","",1);
    SyncedWorkbenchStore.addInboxListener(listener);
    SyncedWorkbenchStore.deliverIncomingInbox(msg);
    check(delivered.await(5,TimeUnit.SECONDS),"missing inbox delivery");
    SyncedWorkbenchStore.removeInboxListener(listener);
    SyncedWorkbenchStore.deliverIncomingInbox(msg);
    waitForIdleSync();
    check(count.get()==1,"listener lifetime");
  }

  private static Object field(Object host,String name)throws Exception{
    var f=host.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(host);
  }

  private void waitForBrowser(Activity host,String uuid)throws Exception{
    long until=android.os.SystemClock.elapsedRealtime()+45000;
    while(android.os.SystemClock.elapsedRealtime()<until){
      waitForIdleSync();
      if(uuid.equals(field(host,"syncUuid"))&&field(host,"browser")!=null)return;
      Thread.sleep(100);
    }
    throw new AssertionError("browser startup "+uuid);
  }

  private void cookies(Context app)throws Exception{
    var db=SyncedEnvironmentCatalog.get(app);
    String peer="a".repeat(64),a="wave6-cookies-a",b="wave6-cookies-b";
    var net=J.obj("preferPcTunnel",false,"standard",J.obj("scheme","http","host","127.0.0.1","port",9));
    String url="https://fixture.invalid/";
    for(String uuid:List.of(a,b)){
      var cookies=J.arr(J.obj("name","w6","value","old","domain","fixture.invalid","path","/","hostOnly",true));
      db.upsertPayload(J.obj("syncUuid",uuid,"revision",1,"network",net,"cookies",cookies,
          "tabs",J.obj("urls",J.arr(url))),peer,false);
    }
    Intent intent=new Intent().setClassName(app,"local.pocketchat.SyncedBrowserActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("luma.syncUuid",a);
    Activity host=startActivitySync(intent);
    try{
      waitForBrowser(host,a);
      CountDownLatch set=new CountDownLatch(1);
      runOnMainSync(()->{
        try{
          var profile=field(host,"profile");
          var manager=profile.getClass().getMethod("getCookieManager").invoke(profile);
          java.util.function.Consumer<Boolean> done=ok->{if(ok)set.countDown();};
          manager.getClass().getMethod("setCookie",String.class,String.class,java.util.function.Consumer.class)
              .invoke(manager,url,"w6=live; Path=/",done);
        }catch(Exception failure){throw new IllegalStateException(failure);}
      });
      check(set.await(10,TimeUnit.SECONDS),"set live cookie");
      for(String next:List.of(b,a,b)){
        runOnMainSync(()->callActivityOnNewIntent(host,new Intent(intent).putExtra("luma.syncUuid",next)));
        waitForBrowser(host,next);
        check(db.verifiedLocal(a).getJSONArray("cookies").toString().contains("live"),"cookie rollback");
      }
    }finally{runOnMainSync(host::finish);}
  }

  private void downloads(Context app)throws Exception{
    Activity host=startActivitySync(new Intent().setClassName(app,"local.pocketchat.DownloadCenterActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    try{
      waitForIdleSync();
      Object screen=field(host,"screen");
      var controller=field(screen,"controller");
      var handler=(android.os.Handler)field(controller,"main");
      var completion=new CountDownLatch(1);
      runOnMainSync(()->{
        try{
          handler.post(completion::countDown);
          screen.getClass().getMethod("pause").invoke(screen);
          screen.getClass().getMethod("resume").invoke(screen);
        }catch(Exception error){throw new IllegalStateException(error);}
      });
      check(completion.await(5,TimeUnit.SECONDS),"download handler dropped completion");
    }finally{runOnMainSync(host::finish);}
  }

  private volatile Activity recreated;
  private volatile boolean injecting;
  private final CountDownLatch staged=new CountDownLatch(1);
  @Override public void callActivityOnCreate(Activity host,Bundle saved){
    super.callActivityOnCreate(host,saved);
    if(!injecting||saved==null||!host.getClass().getName().equals("local.pocketchat.BrowserActivity"))return;
    try{
      var method=host.getClass().getDeclaredMethod("onActivityResult",int.class,int.class,Intent.class);
      method.setAccessible(true);
      var qr=Class.forName("local.pocketchat.QrScanActivity");
      var request=qr.getDeclaredField("REQUEST_CODE");
      var result=qr.getDeclaredField("EXTRA_RESULT");
      request.setAccessible(true);
      result.setAccessible(true);
      method.invoke(host,request.getInt(null),Activity.RESULT_OK,
          new Intent().putExtra((String)result.get(null),"wave6-scan"));
      if("wave6-scan".equals(field(field(host,"scan"),"value"))){
        recreated=host;
        staged.countDown();
      }
    }catch(Exception failure){throw new IllegalStateException(failure);}
  }

  private void qr(Context app)throws Exception{
    Activity host=startActivitySync(new Intent().setClassName(app,"local.pocketchat.BrowserActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    long end=android.os.SystemClock.elapsedRealtime()+20000;
    while(field(host,"runtime")==null&&android.os.SystemClock.elapsedRealtime()<end)Thread.sleep(100);
    check(field(host,"runtime")!=null,"browser not initialized");
    injecting=true;
    runOnMainSync(host::recreate);
    check(staged.await(20,TimeUnit.SECONDS),"staged QR");
    injecting=false;
    end=android.os.SystemClock.elapsedRealtime()+20000;
    while(field(field(recreated,"scan"),"value")!=null&&android.os.SystemClock.elapsedRealtime()<end)Thread.sleep(100);
    check(field(field(recreated,"scan"),"value")==null && field(recreated,"runtime")!=null,"QR replay");
    runOnMainSync(recreated::finish);
  }

  private void browser(Context app)throws Exception{
    String uuid="wave6-device";
    String peer="a".repeat(64);
    var db=SyncedEnvironmentCatalog.get(app);
    var net=J.obj("preferPcTunnel",false,"standard",J.obj("scheme","unsupported","host","fixture.invalid","port",443));
    var payload=J.obj("syncUuid",uuid,"revision",1,"network",net,"tabs",J.obj("urls",J.arr("https://fixture.invalid/")));
    var first=db.upsertPayload(payload,peer,false);
    var intent=new Intent().setClassName(app,"local.pocketchat.SyncedBrowserActivity")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("luma.syncUuid",uuid).putExtra("luma.mirrorOnly",true);
    Activity host=startActivitySync(intent);
    try{
      waitForIdleSync();
      long generation=(Long)field(host,"loadGeneration");
      db.upsertSummaryFromPc(peer,J.obj("syncUuid",uuid,"revision",2));
      check(db.find(uuid).remoteRevision<2,"summary is not payload");
      var second=db.upsertPayload(payload.put("revision",2),peer,false);
      check(second.remoteRevision==2&&!first.payloadToken.equals(second.payloadToken),"payload token");
      try {
        db.updateLiveBrowserState(new SessionSnapshot(uuid,generation,List.of("https://old.invalid/"),0),null,first.payloadToken);
        throw new AssertionError("stale write");
      }catch(IOException expected){check(db.verifiedLocal(uuid).getLong("revision")==2,"stale overwrite");}
      Intent handoff=new Intent(intent).putExtra("freshHandoff",true).putExtra("luma.mirrorOnly",false);
      runOnMainSync(()->callActivityOnNewIntent(host,handoff));
      long until=android.os.SystemClock.elapsedRealtime()+15000;
      boolean changed=false;
      while(android.os.SystemClock.elapsedRealtime()<until){
        waitForIdleSync();
        if((Long)field(host,"loadGeneration")>generation && second.payloadToken.equals(field(host,"payloadToken"))){
          changed=true;break;
        }
        Thread.sleep(50);
      }
      check(changed&&!((Boolean)field(host,"mirrorOnly")),"handoff generation");
      Thread.sleep(1000);
      waitForIdleSync();
      check(field(host,"browser")==null,"proxy failure must not navigate");
    }finally{runOnMainSync(host::finish);}
  }
}
