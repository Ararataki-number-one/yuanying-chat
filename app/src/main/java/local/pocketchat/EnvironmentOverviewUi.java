package local.pocketchat;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Window;
import android.view.WindowManager;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** The environment dashboard is admitted by the same slot and generation as the browser. */
final class EnvironmentOverviewUi {
  static final String NONCE="manualEnvironmentOverview", ID="overviewEnvironmentId", SLOT="overviewSlot",
    GENERATION="overviewGeneration", AT="overviewRequestedAt", SOURCE="overviewSource";
  static final String DIRECT="openBrowserDirect";
  private static final String LIST_SOURCE="environment-list-chat", SEEN="environment-overview-display";
  private static final String IP_LOOKUP_URL="https://ip123.in/zh/";
  private enum Destination { BROWSER, NETWORK, IP_LOOKUP, COOKIE, FINGERPRINT }
  private final MainActivity a;
  private static final java.util.concurrent.ExecutorService STORAGE =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r,"overview-storage"));
  private long request, refresh, action;
  private boolean reading;
  private Runnable pendingShow;
  private Dialog dialog;
  private EnvironmentOverviewState state;
  private EnvironmentDashboardCompose dashboard;
  private volatile boolean externalChecking;
  private volatile NetworkRegion.GeoInfo externalGeo;
  private volatile String externalError="";

  EnvironmentOverviewUi(MainActivity a){
    this.a=a;
  }

  static Intent opening(Context context,int slot){
    Intent intent=new Intent(context,Profiles.activity(slot)).putExtra("openWindowAction","chat")
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    mark(intent,context,slot);
    return intent;
  }

  static Intent browserOpening(Context context,int slot){return opening(context,slot).putExtra(DIRECT,true);}
  static Intent detailsOpening(Context context,int slot){return opening(context,slot).putExtra("openWindowAction","overview");}

  static boolean requested(Intent intent){
    if(intent==null||intent.getBooleanExtra(DIRECT,false)||Intent.ACTION_VIEW.equals(intent.getAction())
        ||intent.hasExtra("url")||intent.hasExtra("openConversation")||intent.hasExtra("openDownload")
        ||intent.getBooleanExtra("openEnvironmentEditor",false))return false;
    String action=intent.getStringExtra("openWindowAction");
    return ("chat".equals(action)||"overview".equals(action))&&LIST_SOURCE.equals(intent.getStringExtra(SOURCE))
      &&intent.hasExtra(NONCE);
  }

  static void mark(Intent intent,Context context,int slot){
    try{
      EnvironmentSpec.Identity identity=ProfileCatalog.get(context).identity(slot);
      intent.putExtra(SOURCE,LIST_SOURCE).putExtra(NONCE,UUID.randomUUID().toString())
        .putExtra(ID,identity.environmentId).putExtra(SLOT,slot).putExtra(GENERATION,identity.generation)
        .putExtra(AT,SystemClock.elapsedRealtime());
    }catch(IOException|RuntimeException unavailable){}
  }

  static boolean matchesBrowserRequest(Intent intent,EnvironmentSpec.Identity identity){
    if(intent==null||Intent.ACTION_VIEW.equals(intent.getAction()))return true;
    if(!intent.hasExtra(DIRECT)&&!intent.hasExtra(NONCE)&&!intent.hasExtra(SOURCE)
        &&!intent.hasExtra(ID)&&!intent.hasExtra(SLOT)&&!intent.hasExtra(GENERATION)&&!intent.hasExtra(AT))return true;
    return fresh(intent,identity);
  }

  private static boolean fresh(Intent intent,EnvironmentSpec.Identity identity){
    String nonce=intent.getStringExtra(NONCE);
    long at=intent.getLongExtra(AT,-1), now=SystemClock.elapsedRealtime();
    return LIST_SOURCE.equals(intent.getStringExtra(SOURCE))&&nonce!=null
      &&nonce.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
      &&at>=0&&now>=at&&now-at<=60000
      &&identity.slot==intent.getIntExtra(SLOT,-1)&&identity.generation==intent.getIntExtra(GENERATION,-1)
      &&identity.environmentId.equals(intent.getStringExtra(ID));
  }

  void consume(Intent intent){
    close();
    if(!requested(intent))return;
    Intent opening=new Intent(intent);
    for(String key:new String[]{SOURCE,NONCE,ID,SLOT,GENERATION,AT})intent.removeExtra(key);
    long ticket=request;
    STORAGE.execute(()->{
      EnvironmentSpec.Identity identity=identity();
      if(identity==null||!fresh(opening,identity))return;
      String nonce=opening.getStringExtra(NONCE);
      // Serialize the durable single-use check across Activity recreation.
      try{
        android.content.SharedPreferences prefs=a.getSharedPreferences(SEEN,0);
        Set<String> consumed=new LinkedHashSet<>();
        for(String value:prefs.getString("consumed","").split("\n"))if(!value.isEmpty())consumed.add(value);
        if(!consumed.add(nonce))return;
        while(consumed.size()>32)consumed.remove(consumed.iterator().next());
        if(!prefs.edit().putString("consumed",TextUtils.join("\n",consumed)).commit())return;
        if(!identity.equals(identity()))return;
      }catch(RuntimeException unavailable){return;}
      a.handler.post(()->{
        if(ticket!=request||a.isFinishing()||a.isDestroyed())return;
        pendingShow=()->{
          if(ticket==request&&fresh(opening,identity))show(nonce,identity);
        };
        if(a.active)resume();
      });
    });
  }

  private void show(String nonce,EnvironmentSpec.Identity identity){
    state=new EnvironmentOverviewState(nonce,identity.environmentId,identity.slot,identity.generation);
    Dialog shown=new androidx.activity.ComponentDialog(a,AppAppearance.theme());
    dialog=shown;
    shown.requestWindowFeature(Window.FEATURE_NO_TITLE);
    dashboard=new EnvironmentDashboardCompose(a,identity,this::checkRoute,this::queryIp,
      this::inspectIdentity,this::details,this::continueBrowsing,()->openDashboardDestination(Destination.COOKIE),shown::dismiss);
    shown.setContentView(dashboard.view());
    shown.setOnDismissListener(unused->{if(dialog==shown)close();});
    shown.show();
    Window window=shown.getWindow();
    if(window!=null){
      window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      window.setDimAmount(0);
      window.setDecorFitsSystemWindows(false);
      window.setLayout(-1,-1);
      AppAppearance.window(window);
      window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ReferenceUi.canvasBg()));
      window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
      window.setStatusBarColor(android.graphics.Color.TRANSPARENT);
      window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }
    autoProbeOnOpen(identity);
    resume();
  }

  private void autoProbeOnOpen(EnvironmentSpec.Identity identity){
    if(identity==null||identity.slot!=Profiles.processSlot())return;
    externalChecking=false;externalGeo=null;externalError="";
    EnvironmentOverviewState owner=state;
    STORAGE.execute(()->{
      try{
        ProfileChatPrefs prefs=ProfileChatPrefs.read(a,identity.slot);
        if(!prefs.networkConfigured||!identity.equals(identity()))return;
        NativeNetwork network="internal".equals(prefs.networkMode)?NativeNetwork.get(a):null;
        a.handler.post(()->{if(visible(owner))probe(prefs,network);});
      }catch(RuntimeException ignored){}
    });
  }

  private void probe(ProfileChatPrefs prefs,NativeNetwork n){
    try{
      if(n!=null){
        if(n.recoveryBlocked)return;
        if(n.ready&&n.connectionAdmission().usable()&&n.coreAlive()){
          if(!n.exitIp.isEmpty()&&n.proxyPort>0){
            NetworkRegion.lookupAsync(a,n.exitIp,new java.net.Proxy(java.net.Proxy.Type.HTTP,new java.net.InetSocketAddress("127.0.0.1",n.proxyPort)),this::render);
          }
          return;
        }
        if(!n.starting){
          n.start((ok,text)->a.handler.post(this::render));
        }
        return;
      }
      if(!"external".equals(prefs.networkMode))return;
      String proxyText=prefs.proxy;
      boolean needsVpn=BrowserNetworkGuard.needsVpn(false,proxyText,prefs.requireExternalVpn);
      if(!proxyText.isEmpty()&&!ChromiumRuntime.validProxy(proxyText))return;
      if(proxyText.isEmpty()&&!needsVpn&&(!prefs.hasProxy||!prefs.hasNetworkMode))return;
      if(needsVpn&&!BrowserNetworkGuard.vpnDefaultRouteIssue(a).isEmpty())return;
      android.net.ConnectivityManager cm=a.getSystemService(android.net.ConnectivityManager.class);
      android.net.Network activeNet=cm==null?null:cm.getActiveNetwork();
      if(activeNet==null)return;
      java.net.Proxy proxy=java.net.Proxy.NO_PROXY;
      if(!proxyText.isEmpty()){
        java.net.URI u=new java.net.URI(proxyText);
        proxy=new java.net.Proxy("socks".equals(u.getScheme())?java.net.Proxy.Type.SOCKS:java.net.Proxy.Type.HTTP,
            java.net.InetSocketAddress.createUnresolved(u.getHost(),u.getPort()));
      }
      final java.net.Proxy useProxy=proxy;
      final android.net.Network useNet=needsVpn?activeNet:null;
      final EnvironmentOverviewState bound=state;
      externalChecking=true;
      NetworkRegion.lookups.execute(()->{
        NetworkRegion.GeoInfo info=NetworkRegion.lookupExternal(useNet,useProxy);
        a.handler.post(()->{
          if(state!=bound)return;
          externalChecking=false;
          if(info!=null){externalGeo=info;externalError="";}
          else{externalError="出口核验暂未取得结果";}
          render();
        });
      });
    }catch(Exception ignored){externalChecking=false;}
  }

  private EnvironmentSpec.Identity identity(){
    try{return ProfileCatalog.get(a).identity(Profiles.slot(a));}
    catch(IOException|RuntimeException unavailable){return null;}
  }

  private boolean visible(EnvironmentOverviewState owner){
    return owner!=null&&state==owner&&a.active&&dialog!=null&&dialog.isShowing()
        &&!a.isDestroyed()&&!a.isFinishing();
  }

  void render(){
    EnvironmentOverviewState owner=state;
    if(reading||owner==null||!a.active||dialog==null||!dialog.isShowing())return;
    reading=true;
    long ticket=refresh;
    STORAGE.execute(()->{
      org.json.JSONObject row;
      ProfileChatPrefs prefs;
      try{
        row=ProfileCatalog.get(a).item(owner.slot);
        prefs=ProfileChatPrefs.read(a,owner.slot);
      }catch(RuntimeException unavailable){
        a.handler.post(()->{if(ticket==refresh&&owner==state)close();});
        return;
      }
      a.handler.post(()->{
        if(ticket!=refresh||owner!=state)return;
        reading=false;
        if(!a.active||a.isFinishing()||a.isDestroyed()||dialog==null||!dialog.isShowing())return;
        if(!AppSettings.selectable(row)||!owner.matches(row.optString("environmentId"),row.optInt("slot",-1),
            row.optInt("generation",-1))){close();return;}
        present(new EnvironmentSpec.Identity(owner.slot,owner.generation,owner.environmentId),row,prefs);
      });
    });
  }

  private void present(EnvironmentSpec.Identity identity,org.json.JSONObject row,ProfileChatPrefs prefs){
    EnvironmentOverviewInfo.Snapshot snap=EnvironmentOverviewInfo.read(a,identity,prefs);
    if(!snap.connected&&!snap.checking){
      if(externalChecking){
        snap.checking=true;snap.ipValue="检测中…";snap.connection="正在检测当前线路与出口 IP…";
      }else if(externalGeo!=null){
        snap.connected=true;snap.verified=true;
        snap.ip=externalGeo.ip;snap.ipValue=externalGeo.ip;
        snap.region=externalGeo.region;snap.regionCode=externalGeo.countryCode;
        snap.regionSource=externalGeo.source;snap.ipSource="线路出口核验 · "+externalGeo.source;
        snap.ipTime=new java.text.SimpleDateFormat("MM-dd HH:mm:ss",java.util.Locale.getDefault()).format(new java.util.Date());
        snap.connection="已连接 · "+externalGeo.region;
      }else if(!externalError.isEmpty()){
        snap.connection=externalError;
      }
    }
    dashboard.render(snap,row);
  }

  private void continueBrowsing(){openDashboardDestination(Destination.BROWSER);}
  private void checkRoute(){openDashboardDestination(Destination.NETWORK);}
  private void queryIp(){openDashboardDestination(Destination.IP_LOOKUP);}
  private void inspectIdentity(){openDashboardDestination(Destination.FINGERPRINT);}

  private void openDashboardDestination(Destination destination){
    EnvironmentOverviewState owner=state;
    if(!visible(owner))return;
    long ticket=++action;
    STORAGE.execute(()->{
      EnvironmentSpec.Identity expected=new EnvironmentSpec.Identity(owner.slot,owner.generation,owner.environmentId);
      Intent opening=browserOpening(a,owner.slot);
      String diagnostic=switch(destination){
        case COOKIE -> "cookies";
        case NETWORK -> "network";
        case FINGERPRINT -> "fingerprint";
        default -> null;
      };
      Intent next=fresh(opening,expected)?BrowserActivity.prepareLaunch(a,
          destination==Destination.IP_LOOKUP?IP_LOOKUP_URL:null,opening,diagnostic):null;
      a.handler.post(()->{
        if(ticket!=action||!visible(owner)||AppLockManager.shieldVisible())return;
        if(next!=null&&fresh(opening,expected)){
          try{a.startActivity(next);close();return;}catch(RuntimeException unavailable){}
        }
        ReferenceUi.message(a,"环境暂不可用","请返回环境列表后重新打开。");
      });
    });
  }

  private void details(){
    EnvironmentOverviewState owner=state;
    if(!visible(owner))return;
    long ticket=++action;
    STORAGE.execute(()->{
      EnvironmentSpec.Identity identity=identity();
      if(identity==null)return;
      ProfileChatPrefs prefs=ProfileChatPrefs.read(a,owner.slot);
      a.handler.post(()->{
        if(ticket!=action||!visible(owner)||AppLockManager.shieldVisible()
            ||!owner.matches(identity.environmentId,identity.slot,identity.generation))return;
        PocketGlasmioDialogs.info(a,"环境信息与来源",EnvironmentOverviewInfo.text(EnvironmentOverviewInfo.read(a,identity,prefs)));
      });
    });
  }

  private final Runnable tick=new Runnable(){
    @Override public void run(){
      if(dialog==null||!dialog.isShowing()||!a.active)return;
      render();
      a.handler.postDelayed(this,1000);
    }
  };

  void resume(){
    if(pendingShow!=null){
      Runnable next=pendingShow;
      pendingShow=null;
      next.run();
      return;
    }
    a.handler.removeCallbacks(tick);
    if(dialog!=null)a.handler.post(tick);
  }
  void pause(){refresh++;action++;reading=false;a.handler.removeCallbacks(tick);}
  boolean back(){if(dialog==null)return false;close();return true;}

  void close(){
    request++;pendingShow=null;
    pause();
    if(state!=null)state.close();
    Dialog old=dialog;
    dialog=null;
    state=null;
    dashboard=null;
    externalChecking=false;externalGeo=null;externalError="";
    if(old!=null)old.dismiss();
  }
}
