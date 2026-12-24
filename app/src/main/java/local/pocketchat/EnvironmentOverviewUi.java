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
  private final Set<String> consumed=new LinkedHashSet<>();
  private Dialog dialog;
  private EnvironmentOverviewState state;
  private EnvironmentDashboardCompose dashboard;
  private volatile boolean externalChecking;
  private volatile NetworkRegion.GeoInfo externalGeo;
  private volatile String externalError="";

  EnvironmentOverviewUi(MainActivity a){
    this.a=a;
    String seen=a.getSharedPreferences(SEEN,0).getString("consumed","");
    for(String nonce:seen.split("\n"))if(!nonce.isEmpty())consumed.add(nonce);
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

  boolean consume(Intent intent){
    if(!requested(intent)){close();return false;}
    EnvironmentSpec.Identity identity=identity();
    String nonce=intent.getStringExtra(NONCE);
    boolean accepted=identity!=null&&fresh(intent,identity)&&!consumed.contains(nonce);
    for(String key:new String[]{SOURCE,NONCE,ID,SLOT,GENERATION,AT})intent.removeExtra(key);
    if(!accepted){close();return false;}
    consumed.add(nonce);
    if(consumed.size()>32)consumed.remove(consumed.iterator().next());
    if(!a.getSharedPreferences(SEEN,0).edit().putString("consumed",TextUtils.join("\n",consumed)).commit())return false;
    close();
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
    render();
    resume();
    return true;
  }

  private void autoProbeOnOpen(EnvironmentSpec.Identity identity){
    if(identity==null||identity.slot!=Profiles.processSlot())return;
    externalChecking=false;externalGeo=null;externalError="";
    try{
      ProfileChatPrefs prefs=ProfileChatPrefs.read(a,identity.slot);
      if(!prefs.networkConfigured)return;
      if("internal".equals(prefs.networkMode)){
        NativeNetwork n=NativeNetwork.get(a);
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

  private EnvironmentSpec.Identity visibleIdentity(){
    if(dialog==null||!dialog.isShowing()||state==null||a.isDestroyed()||a.isFinishing())return null;
    EnvironmentSpec.Identity identity=identity();
    return identity!=null&&state.matches(identity.environmentId,identity.slot,identity.generation)?identity:null;
  }

  void render(){
    EnvironmentSpec.Identity identity=visibleIdentity();
    if(identity==null)return;
    EnvironmentOverviewInfo.Snapshot snap=EnvironmentOverviewInfo.read(a,identity);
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
    dashboard.render(snap,ProfileCatalog.get(a).item(identity.slot));
  }

  private void continueBrowsing(){openDashboardDestination(Destination.BROWSER);}
  private void checkRoute(){openDashboardDestination(Destination.NETWORK);}
  private void queryIp(){openDashboardDestination(Destination.IP_LOOKUP);}
  private void inspectIdentity(){openDashboardDestination(Destination.FINGERPRINT);}

  private void openDashboardDestination(Destination destination){
    EnvironmentSpec.Identity identity=visibleIdentity();
    if(identity==null)return;
    Intent opening=browserOpening(a,identity.slot);
    if(!fresh(opening,identity))return;
    boolean opened;
    switch(destination){
      case COOKIE: opened=BrowserActivity.openCookies(a,opening);break;
      case NETWORK: opened=BrowserActivity.openNetworkDiagnostics(a,opening);break;
      case IP_LOOKUP: opened=BrowserActivity.open(a,IP_LOOKUP_URL,opening);break;
      case FINGERPRINT: opened=BrowserActivity.openFingerprintDiagnostics(a,opening);break;
      default: opened=BrowserActivity.open(a,null,opening);break;
    }
    if(opened)close();
    else ReferenceUi.message(a,"环境暂不可用","请返回环境列表后重新打开。");
  }

  private void details(){
    EnvironmentSpec.Identity identity=visibleIdentity();
    if(identity!=null)PocketGlasmioDialogs.info(a,"环境信息与来源",EnvironmentOverviewInfo.text(EnvironmentOverviewInfo.read(a,identity)));
  }

  private final Runnable tick=new Runnable(){
    @Override public void run(){
      if(visibleIdentity()==null){close();return;}
      render();
      a.handler.postDelayed(this,1000);
    }
  };

  void resume(){pause();if(dialog!=null)a.handler.post(tick);}
  void pause(){a.handler.removeCallbacks(tick);}
  boolean back(){if(dialog==null)return false;close();return true;}

  void close(){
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
