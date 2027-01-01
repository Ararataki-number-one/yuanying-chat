package local.pocketchat;

import android.app.Activity;
import android.content.*;
import android.database.ContentObserver;
import android.net.*;
import android.os.*;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumProxyMode;
import com.cefrium.CefriumResourceInterceptor;
import com.cefrium.CefriumWebRtcIpPolicy;
import java.io.*;
import java.net.*;
import java.net.Proxy;
import java.util.concurrent.*;
import org.json.*;

/** Per-environment route, proxy, WebRTC, and Worker network policy backed by CefriumProfile. */
final class ChromiumRuntime implements AutoCloseable {
  interface Listener {void changed(boolean ready,String reason);}
  private static final ChromiumRuntime[] OWNERS=new ChromiumRuntime[Profiles.MAX];
  // Owned from attach until close(), which clears the matching process and slot references.
  @android.annotation.SuppressLint("StaticFieldLeak")
  static volatile ChromiumRuntime owner;
  final Activity activity;final int slot;final Context context;final Listener listener;final SharedPreferences prefs;
  final Handler main=new Handler(Looper.getMainLooper());
  final ExecutorService reader;
  final ChromiumRoutePolicy policy=new ChromiumRoutePolicy();
  final ConnectivityManager connectivity;
  final NativeNetwork network; // Non-null only for slot 0 (which shares the main process).
  final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener=(p,key)->{if("networkMode".equals(key)||"proxy".equals(key)||"requireExternalVpn".equals(key)||"networkConfigured".equals(key))changedRoute(true);};
  final Runnable nativeListener=this::nativeChanged;
  final Runnable leaseListener=this::leaseChanged;
  final ConnectivityManager.NetworkCallback networkListener=new ConnectivityManager.NetworkCallback(){
    public void onAvailable(Network value){defaultNetworkChanged();}
    public void onLost(Network value){defaultNetworkChanged();}
    public void onCapabilitiesChanged(Network value,NetworkCapabilities capabilities){defaultNetworkChanged();}
    public void onLinkPropertiesChanged(Network value,LinkProperties properties){defaultNetworkChanged();}
  };
  final ContentObserver catalogListener=new ContentObserver(main){public void onChange(boolean self){checkIdentity();}};
  volatile Route route;volatile CefriumProfile activeProfile;
  volatile boolean closed,observing;volatile String message="浏览器网络尚未就绪";
  boolean refreshQueued,protectionReady,surfaceDeferred;int leaseChanges;String observedNetworkKey="";
  volatile boolean lastRouteLossConfigChanged;
  private int autoReconnectAttempts;
  private Runnable pendingAutoReconnect;
  // Hooks are installed before asynchronous admission. A rejected ticket must
  // not leave the activity reachable from Cefrium's process-wide profile maps.
  private CefriumProfile hookedProfile;
  private static final CefriumResourceInterceptor BLOCK_ALL = new CefriumResourceInterceptor(){
    @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request){return true;}
  };
  private volatile long lastProxyErrorMono;
  volatile EnvironmentSpec.Identity identity;
  volatile WorkerPolicy workerPolicy;volatile long workerPolicyGeneration;
  volatile Boolean workerNativeBlocked;volatile boolean workerNativeObserved,workerNativeMatches;volatile String workerNativeProblem="";

  static final class WorkerPolicy {
    final long token,revision;final EnvironmentSpec.Identity identity;final boolean restrict;
    WorkerPolicy(long token,EnvironmentSpec.Identity identity,long revision,boolean restrict){this.token=token;this.identity=identity;this.revision=revision;this.restrict=restrict;}
  }

  static final class RemoteInternalReceipt {
    final int proxyPort;final String generation,exitIp,message,entry,exitRegion,exitCountryCode;final long verifiedAt;final boolean degraded,entryOnly;
    RemoteInternalReceipt(int proxyPort,String generation,String exitIp,long verifiedAt,boolean degraded,String message,String entry,String exitRegion,String exitCountryCode,boolean entryOnly){
      this.proxyPort=proxyPort;this.generation=generation;this.exitIp=exitIp;this.verifiedAt=verifiedAt;this.degraded=degraded;this.message=message;this.entry=entry;
      this.exitRegion=exitRegion==null?"":exitRegion;this.exitCountryCode=exitCountryCode==null?"":exitCountryCode;this.entryOnly=entryOnly;
    }
  }

  // Constructed on browser-startup. SharedPreferences may stat another process's
  // XML, and creating NativeNetwork opens the route caches and runtime directory.
  static final class Startup {
    final Context context;
    final SharedPreferences prefs;
    final ConnectivityManager connectivity;
    final NativeNetwork network;
    Startup(Context host){
      HotPathPolicy.requireWorker(Looper.getMainLooper().getThread());
      int slot=Profiles.slot(host);
      context=Profiles.context(host,slot);
      prefs=context.getSharedPreferences("chat",0);
      connectivity=context.getSystemService(ConnectivityManager.class);
      network=slot==Profiles.processSlot()?NativeNetwork.get(context):null;
    }
  }

  ChromiumRuntime(Activity activity,Listener listener,Startup startup){
    this.activity=activity;this.listener=listener;
    slot=Profiles.slot(activity);
    reader=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"chromium-route-"+slot);t.setPriority(Thread.NORM_PRIORITY-1);return t;});
    context=startup.context;
    prefs=startup.prefs;
    connectivity=startup.connectivity;
    network=startup.network;
  }

  static ChromiumRuntime owner(int slot){
    return slot>=0&&slot<Profiles.MAX?OWNERS[slot]:null;
  }

  static boolean isOwner(ChromiumRuntime candidate){
    return candidate!=null&&candidate.slot>=0&&candidate.slot<Profiles.MAX&&OWNERS[candidate.slot]==candidate;
  }

  static boolean currentRoute(Context context,EnvironmentSpec.Identity expected){
    if(expected==null)return false;
    if(!CefriumSetupProvider.isMainProcess(context)){
      try{
        Bundle args=new Bundle();
        args.putInt("slot",expected.slot);args.putInt("generation",expected.generation);args.putString("environmentId",expected.environmentId);
        Bundle reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"chromiumRouteCurrent",null,args);
        return reply!=null&&reply.getBoolean("current");
      }catch(RuntimeException unavailable){return false;}
    }
    ChromiumRuntime active=owner(expected.slot);
    Route selected=active==null?null:active.route;
    return active!=null&&selected!=null&&"external".equals(selected.mode)
        &&expected.equals(selected.identity)&&active.current(selected.ticket);
  }

  static boolean refreshRoute(Context context){
    int targetSlot=Profiles.slot(context);
    if(!CefriumSetupProvider.isMainProcess(context)){
      try{
        Bundle args=new Bundle();args.putInt("slot",targetSlot);
        Bundle reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"chromiumRouteRefresh",null,args);
        return reply!=null&&reply.getBoolean("refreshed");
      }catch(RuntimeException unavailable){return false;}
    }
    ChromiumRuntime active=owner(targetSlot);
    if(active==null||active.closed)return false;
    active.changedRoute();
    return true;
  }

  void start(){onMain(()->{
    if(closed)return;
    if(OWNERS[slot]==this&&protectionReady){refresh();return;}
    ChromiumRuntime previous=OWNERS[slot];
    if(previous!=null&&previous!=this)previous.close();
    OWNERS[slot]=this;owner=this;
    if(!observing){
      observing=true;
      prefs.registerOnSharedPreferenceChangeListener(preferenceListener);
      if(network!=null)network.addRouteListener(nativeListener);
      leaseChanges=ChromiumRouteLease.snapshot(slot).changes;
      ChromiumRouteLease.addListener(slot,leaseListener);
      try{
        if(connectivity==null)throw new IllegalStateException();
        observedNetworkKey=defaultNetworkKey();
        connectivity.registerDefaultNetworkCallback(networkListener);
      }catch(RuntimeException unavailable){block("无法监测当前网络，浏览器已暂停");return;}
      context.getContentResolver().registerContentObserver(DownloadLibraryChanges.uri(context),false,catalogListener);
    }
    protectionReady=true;
    refresh();
  });}

  void refresh(){refresh(false);}
  void refresh(boolean force){onMain(()->{
    if(closed||OWNERS[slot]!=this)return;
    if(!protectionReady){block("浏览器请求保护尚未建立，请重新打开浏览器");return;}
    Route retained=route;
    if(retained!=null&&policy.retain(retained.ticket,retained.evidenceCurrent()))return;
    if(!force&&policy.hasPending())return;
    block("正在准备独立 Chromium 线路…");
    ChromiumRoutePolicy.Ticket ticket=policy.begin();
    try{reader.execute(()->prepare(ticket));}catch(RejectedExecutionException ignored){}
  });}

  void prepare(ChromiumRoutePolicy.Ticket ticket){
    try{
      EnvironmentSpec.Identity expected=ProfileCatalog.get(context).identity(slot);
      WorkerPolicy requested=workerPolicy;
      if(requested!=null&&!requested.identity.equals(expected))throw new IOException("Worker 设置的环境身份已变化，请重新打开浏览器");
      if(identity!=null&&!identity.equals(expected))throw new IOException("环境身份已变化，请重新打开浏览器");
      identity=expected;
      if(!policy.pending(ticket))return;
      ProfileChatPrefs currentPrefs=ProfileChatPrefs.read(context,slot);
      String mode=currentPrefs.networkMode,proxy=currentPrefs.proxy;
      boolean required=currentPrefs.requireExternalVpn,configured=currentPrefs.networkConfigured;
      if(!configured)throw new IOException("请先在环境网络中配置浏览器线路");
      if("internal".equals(mode)){
        if(network!=null){
          if(network.recoveryBlocked)throw new IOException("固定出口尚未确认，请先检查环境网络");
          main.post(()->{
            if(!policy.pending(ticket)||closed)return;
            network.start((ok,text)->{
              if(!policy.pending(ticket)||closed)return;
              if(!ok){fail(ticket,new IOException(text==null||text.isEmpty()?"内置网络启动失败，正在重试…":text));return;}
              try{reader.execute(()->prepareLocalInternal(ticket,expected,mode,proxy,required));}catch(RejectedExecutionException ignored){}
            });
          });
          return;
        }
        prepareRemoteInternal(ticket,expected,mode,proxy,required);
        return;
      }
      if(!"external".equals(mode))throw new IOException("网络模式无效，浏览器已暂停");
      if(!proxy.isEmpty()&&!validProxy(proxy))throw new IOException("代理地址无效，浏览器已暂停");
      if(proxy.isEmpty()&&!required&&(!currentPrefs.hasProxy||!currentPrefs.hasNetworkMode))
        throw new IOException("请先在网络设置确认此环境使用直连");
      Network vpn=null;
      if(BrowserNetworkGuard.needsVpn(false,proxy,required)){
        if(!BrowserNetworkGuard.vpnDefaultRouteIssue(context).isEmpty())throw new IOException("VPN 路由覆盖尚未确认，请使用完整覆盖的 VPN、应用内线路或显式代理");
        vpn=connectivity.getActiveNetwork();if(vpn==null)throw new IOException("VPN 已断开");
      }
      Route selected=new Route(ticket,expected,mode,proxy,required,null,null,vpn);
      apply(selected);
    }catch(Exception error){fail(ticket,error);}
  }

  void prepareLocalInternal(ChromiumRoutePolicy.Ticket ticket,EnvironmentSpec.Identity expected,String mode,String proxy,boolean required){
    try{
      EnvironmentSpecRuntime.requireIdentity(context,expected);
      NativeNetwork.ExitRouteReceipt receipt=network.verifiedRoute;
      if(!internalCurrent(receipt))throw new IOException("内置网络尚未通过线路核验");
      apply(new Route(ticket,expected,mode,proxy,required,receipt,null,null));
    }catch(Exception error){fail(ticket,error);}
  }

  void prepareRemoteInternal(ChromiumRoutePolicy.Ticket ticket,EnvironmentSpec.Identity expected,String mode,String proxy,boolean required){
    try{
      EnvironmentSpecRuntime.requireIdentity(context,expected);
      Bundle args=new Bundle();
      args.putInt("slot",expected.slot);args.putInt("generation",expected.generation);args.putString("environmentId",expected.environmentId);
      Bundle reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,slot),"startChromiumInternal",null,args);
      if(reply==null)throw new IOException("无法连接此环境的独立网络进程");
      if(!reply.getBoolean("ok")){
        throw new IOException(reply.getString("message","内置网络尚未通过线路核验"));
      }
      int port=reply.getInt("proxyPort",0);
      if(port<=0||port>65535)throw new IOException("独立网络代理端口无效");
      RemoteInternalReceipt remote=new RemoteInternalReceipt(
          port,reply.getString("generation",""),reply.getString("exitIp",""),
          reply.getLong("verifiedAt",0L),reply.getBoolean("degraded",false),
          reply.getString("message",""),reply.getString("entry",""),
          reply.getString("exitRegion",""),reply.getString("exitCountryCode",""),
          reply.getBoolean("entryOnly",false));
      apply(new Route(ticket,expected,mode,proxy,required,null,remote,null));
    }catch(Exception error){fail(ticket,error);}
  }

  void apply(Route selected){
    if (android.os.Looper.myLooper()==android.os.Looper.getMainLooper()) {
      try{reader.execute(()->apply(selected));}catch(RejectedExecutionException ignored){}
      return;
    }
    try { CefriumEngine.prepare(context); } catch(IOException error){fail(selected.ticket,error);return;}
    verifyBeforeAdmission(selected,()->applyCefriumProfile(selected));
  }

  // Both sides of setProxy require a storage check. The route stays blocked
  // throughout. An owner or network change invalidates either queued completion.
  private void verifyBeforeAdmission(Route selected,Runnable ready){
    if(closed||!policy.pending(selected.ticket))return;
    try{
      if(slot!=Profiles.processSlot())ProfileChatPrefs.invalidate(slot);
      if(!selected.evidenceCurrent()){
        fail(selected.ticket,new IOException("线路已变化，正在重新连接…"));
        return;
      }
    }catch(RuntimeException unavailable){fail(selected.ticket,new IOException("线路状态待核实"));return;}
    main.post(()->{
      if(closed||OWNERS[slot]!=this||!policy.pending(selected.ticket))return;
      if(!selected.liveEvidence()){fail(selected.ticket,new IOException("线路已变化，正在重新连接…"));return;}
      ready.run();
    });
  }

  void applyCefriumProfile(Route selected){
    try{
      CefriumProfile profile=CefriumEngine.profile(context,selected.identity);
      profile.setWebRtcIpHandlingPolicy(CefriumWebRtcIpPolicy.DISABLE_NON_PROXIED_UDP);
      String rule=selected.proxyRule();
      boolean proxyOk=rule.isEmpty()
          ?profile.setProxy(CefriumProxyMode.SYSTEM,"")
          :profile.setProxy(CefriumProxyMode.FIXED,rule);
      if(!proxyOk)throw new IllegalStateException("Chromium 独立环境代理应用失败");
      if(hookedProfile!=profile){
        detachProfileHooks();
        hookedProfile=profile;
      }
      installProfileInterceptor(profile,selected.ticket);
      installProxyErrorListener(profile);
      reader.execute(()->verifyBeforeAdmission(selected,()->admitProfile(selected,profile)));
    }catch(IOException|RuntimeException|LinkageError unavailable){
      String reason=unavailable.getMessage();
      block(reason==null||reason.isEmpty()?"独立 Chromium 启动或线路配置失败，联网已暂停":reason);
    }
  }

  private void admitProfile(Route selected,CefriumProfile profile){
    try{
      if(!policy.admit(selected.ticket,true)){block("线路已变化，请重新连接");return;}
      cancelAutoReconnect();
      autoReconnectAttempts=0;
      lastRouteLossConfigChanged=false;
      activeProfile=profile;
      identity=selected.identity;route=selected;
      WorkerPolicy workers=workerPolicy;
      if(workers!=null&&!workers.identity.equals(selected.identity))throw new IllegalStateException("Worker 设置的环境身份已变化");
      if(!updateWorkerNetwork())throw new IllegalStateException("后台请求设置未确认");
      message=selected.hasInternal()?"独立 Chromium · 已核验应用内线路"
          :selected.proxyAddress.isEmpty()?(selected.vpn!=null?"独立 Chromium · 已确认 VPN 路由":"独立 Chromium · 系统网络")
          :"独立 Chromium · 显式代理";
      listener.changed(true,message);
      if(slot==0)NetworkUiProvider.chromiumRouteReady();
      else notifyRemoteRouteReady();
    }catch(RuntimeException|LinkageError unavailable){
      String reason=unavailable.getMessage();
      block(reason==null||reason.isEmpty()?"独立 Chromium 启动或线路配置失败，联网已暂停":reason);
    }
  }

  private void detachProfileHooks(){
    CefriumProfile profile=hookedProfile;
    hookedProfile=null;
    if(profile==null)return;
    try{profile.setProxyErrorListener(null);}catch(RuntimeException|LinkageError ignored){}
    try{profile.setResourceInterceptor(BLOCK_ALL);}catch(RuntimeException|LinkageError ignored){}
  }

  private void installProxyErrorListener(CefriumProfile profile){
    try{
      profile.setProxyErrorListener((browser,proxyUrl,errorCode,isDirect)->{
        if(closed||isDirect||OWNERS[slot]!=this)return;
        onProxyErrorReported();
      });
    }catch(RuntimeException|LinkageError ignored){}
  }

  /**
   * Self-heals internal proxy tunnels when Chromium reports ERR_PROXY_CONNECTION_FAILED / ERR_TUNNEL_CONNECTION_FAILED:
   * probes 127.0.0.1:port off the main thread; if the local/remote Mihomo port died or rotated, triggers non-destructive
   * route re-acquisition (preserving live tabs & drafts); if the local port is alive, nudges upstream verification.
   */
  void onProxyErrorReported(){
    if(closed||OWNERS[slot]!=this)return;
    long now=SystemClock.elapsedRealtime();
    if(!BrowserStabilityPolicy.shouldTriggerProxyRecovery(lastProxyErrorMono,now,false))return;
    lastProxyErrorMono=now;
    main.post(()->{
      if(closed||OWNERS[slot]!=this)return;
      final Route current=route;
      if(current==null||!current.hasInternal())return;
      final int localPort=current.internalProxyPort();
      if(localPort<=0){
        current.invalidateEvidenceCache();
        changedRoute(false);
        return;
      }
      try{
        reader.execute(()->{
          if(closed||route!=current)return;
          boolean portAlive=isLoopbackPortReachable(localPort,500);
          main.post(()->{
            if(closed||OWNERS[slot]!=this||route!=current)return;
            if(!portAlive){
              current.invalidateEvidenceCache();
              changedRoute(false);
            }else if(current.evidenceCurrentFast()){
              probeAfterWake();
            }
          });
        });
      }catch(RejectedExecutionException ignored){}
    });
  }

  private static boolean isLoopbackPortReachable(int port,int timeoutMs){
    try(Socket socket=new Socket()){
      socket.connect(new InetSocketAddress("127.0.0.1",port),timeoutMs);
      return true;
    }catch(IOException|RuntimeException unreachable){
      return false;
    }
  }

  private void installProfileInterceptor(CefriumProfile profile,ChromiumRoutePolicy.Ticket ticket){
    profile.setResourceInterceptor(new CefriumResourceInterceptor(){
      @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request){
        try{
          if(request==null)return true;
          if(!current(ticket))return true;
          if(request.resourceType==CefriumBrowser.ResourceRequest.TYPE_WORKER
              ||request.resourceType==CefriumBrowser.ResourceRequest.TYPE_SHARED_WORKER
              ||request.resourceType==CefriumBrowser.ResourceRequest.TYPE_SERVICE_WORKER){
            if(!workerRequestsAllowed())return true;
          }
          String url=request.url;
          if(url==null)return true;
          if("about:blank".equals(url)||url.startsWith("data:"))return false;
          if(url.startsWith("blob:"))return BrowserFiles.downloadAddress(request.documentUrl,url)==null;
          if(url.regionMatches(true,0,"wss://",0,6))url="https://"+url.substring(6);
          else if(url.regionMatches(true,0,"ws://",0,5))url="http://"+url.substring(5);
          return !BrowserAddressPolicy.allowedResourceFast(url);
        }catch(Throwable t){return true;}
      }
    });
  }

  CefriumProfile profile(){return activeProfile;}

  static boolean validProxy(String value){
    try{
      URI uri=new URI(value);String scheme=uri.getScheme();
      return ("http".equals(scheme)||"https".equals(scheme)||"socks".equals(scheme))
        &&uri.getHost()!=null&&uri.getPort()>0&&uri.getPort()<65536&&uri.getRawUserInfo()==null
        &&"".equals(uri.getRawPath())&&uri.getRawQuery()==null&&uri.getRawFragment()==null
        &&!uri.getRawAuthority().contains("%");
    }catch(RuntimeException|URISyntaxException invalid){return false;}
  }

  static Proxy parseJavaProxy(String value){
    if(value==null||value.isEmpty()||!validProxy(value))return null;
    try{
      URI uri=new URI(value);
      Proxy.Type type="socks".equals(uri.getScheme())?Proxy.Type.SOCKS:Proxy.Type.HTTP;
      return new Proxy(type,InetSocketAddress.createUnresolved(uri.getHost(),uri.getPort()));
    }catch(RuntimeException|URISyntaxException invalid){return null;}
  }

  static boolean publicWeb(Uri uri){return uri!=null&&BrowserAddressPolicy.allowed(uri.toString());}

  boolean internalCurrent(NativeNetwork.ExitRouteReceipt receipt){
    if(network==null||receipt==null||!network.ready||network.starting||network.recoveryBlocked)return false;
    JSONObject state=network.transport==null?null:network.transport.state;
    if(network.switchingEntry)return receipt.sameCore(network,state);
    NativeNetwork.ExitRouteReceipt admitted=network.verifiedRoute;
    if(admitted==null||!network.connectionAdmission().usable())return false;
    return admitted.matches(network,state)&&receipt.sameCore(network,state)&&admitted==network.verifiedRoute&&network.ready&&!network.starting&&!network.recoveryBlocked;
  }

  boolean allowed(){
    Route selected=route;
    boolean valid=!closed&&OWNERS[slot]==this&&selected!=null&&policy.current(selected.ticket)&&selected.evidenceCurrentFast();
    if(!valid&&selected!=null)onMain(()->{
      if(route==selected){
        lastRouteLossConfigChanged=false;
        block("浏览器线路已中断，正在尝试重连…");
        scheduleAutoReconnect();
      }
    });
    return valid;
  }

  String status(){return message;}
  Object routeStamp(){Route selected=route;return allowed()?selected.ticket:null;}
  boolean current(Object stamp){Route selected=route;return selected!=null&&stamp==selected.ticket&&allowed();}
  Proxy verifiedProxy(){DownloadRoute lease=downloadRoute();return lease==null?null:lease.proxy();}
  DownloadRoute downloadRoute(){Route selected=route;return allowed()?new DownloadRoute(selected):null;}

  String defaultNetworkKey(){
    Network active=connectivity==null?null:connectivity.getActiveNetwork();
    NetworkCapabilities caps=active==null?null:connectivity.getNetworkCapabilities(active);
    return active==null||caps==null?"unavailable":active.toString()+"|"+caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)+"|"+caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
  }

  void defaultNetworkChanged(){onMain(()->{
    if(closed||OWNERS[slot]!=this)return;
    String key;try{key=defaultNetworkKey();}catch(RuntimeException unavailable){key="unavailable";}
    String previousKey=observedNetworkKey;
    observedNetworkKey=key;
    Route selected=route;
    if(selected!=null){
      // Ignore noisy signal-strength / RSSI capability ticks when the active network key & route evidence are unchanged.
      if(key.equals(previousKey)&&selected.vpn==null&&selected.evidenceCurrent()){
        return;
      }
      if(!selected.evidenceCurrent()){
        selected.invalidateEvidenceCache();
        changedRoute(false);
        return;
      }
      if(selected.hasInternal()&&!"unavailable".equals(key)&&!previousKey.isEmpty()&&!key.equals(previousKey)){
        probeAfterNetworkChange(selected);
      }
      return;
    }
    if(!"unavailable".equals(key)&&(!key.equals(previousKey)||!policy.hasPending()))changedRoute(false);
  });}

  void probeAfterWake(){onMain(()->{
    if(closed||OWNERS[slot]!=this)return;
    Route selected=route;
    if(selected!=null&&selected.hasInternal()&&selected.evidenceCurrent()){
      probeAfterNetworkChange(selected);
    }
  });}

  private void probeAfterNetworkChange(Route selected){
    if(selected==null||closed)return;
    if(network!=null){
      network.onUnderlyingNetworkChanged();
    }else if(selected.remoteInternal!=null){
      final int targetSlot=slot;
      final Context global=Profiles.global(context);
      try{
        reader.execute(()->{
          if(closed)return;
          try{global.getContentResolver().call(NetworkBridge.uri(global,targetSlot),"chromiumNetworkSwitch",null,null);}catch(RuntimeException ignored){}
        });
      }catch(RejectedExecutionException ignored){}
    }
  }

  void changedRoute(){changedRoute(true);}
  void changedRoute(boolean configChanged){onMain(()->{
    if(closed||OWNERS[slot]!=this)return;
    if(configChanged)lastRouteLossConfigChanged=true;
    cancelAutoReconnect();
    ProfileChatPrefs.invalidate(slot);
    Route existing=route;
    if(existing!=null)existing.invalidateEvidenceCache();
    block(configChanged?"网络设置已变化，正在重新连接…":"网络切换中，正在自动重连…");
    if(refreshQueued)return;refreshQueued=true;
    main.post(()->{refreshQueued=false;if(!closed)refresh(true);});
  });}

  private void cancelAutoReconnect(){
    if(pendingAutoReconnect!=null){
      main.removeCallbacks(pendingAutoReconnect);
      pendingAutoReconnect=null;
    }
  }

  private void scheduleAutoReconnect(){
    if(closed||OWNERS[slot]!=this||pendingAutoReconnect!=null||lastRouteLossConfigChanged)return;
    long delay=BrowserStabilityPolicy.routeReconnectDelayMs(autoReconnectAttempts);
    if(delay<0L)return;
    autoReconnectAttempts++;
    Runnable task=()->{
      pendingAutoReconnect=null;
      if(closed||OWNERS[slot]!=this||route!=null)return;
      refresh(true);
    };
    pendingAutoReconnect=task;
    main.postDelayed(task,delay);
  }

  void nativeChanged(){onMain(()->{
    if(closed||OWNERS[slot]!=this)return;
    Route selected=route;
    if(selected!=null&&selected.receipt!=null){
      if(network!=null&&!network.switchingEntry){
        NativeNetwork.ExitRouteReceipt admitted=network.verifiedRoute;
        JSONObject state=network.transport==null?null:network.transport.state;
        if(admitted!=null&&admitted!=selected.receipt&&selected.receipt.sameCore(network,state)&&admitted.matches(network,state)){
          route=selected.withReceipt(admitted);
          return;
        }
      }
      if(!selected.evidenceCurrent()){
        selected.invalidateEvidenceCache();
        lastRouteLossConfigChanged=false;
        block("应用内线路暂不可用，正在等待恢复…");
        scheduleAutoReconnect();
      }
    }
    if(route==null&&"internal".equals(prefs.getString("networkMode","external"))&&network!=null&&network.ready&&!network.starting&&!network.recoveryBlocked)changedRoute(false);
  });}

  private void notifyRemoteRouteReady(){
    final int targetSlot=slot;
    final Context global=Profiles.global(context);
    try{
      reader.execute(()->{
        if(closed)return;
        boolean hasPending=false;
        try{hasPending=NetworkChanges.pending(Profiles.context(global,targetSlot)).length()>0;}catch(RuntimeException ignored){}
        if(!hasPending&&!ChromiumRouteLease.isProcessRunning(global,global.getPackageName()+":profile"+targetSlot))return;
        try{global.getContentResolver().call(NetworkBridge.uri(global,targetSlot),"chromiumRouteReady",null,null);}catch(RuntimeException ignored){}
      });
    }catch(RejectedExecutionException ignored){}
  }

  static Bundle slotStatusBundle(Context context,int targetSlot){
    Bundle out=new Bundle();
    ChromiumRuntime active=owner(targetSlot);
    if(active==null||active.closed){out.putBoolean("open",false);return out;}
    EnvironmentSpec.Identity id=active.identity;
    out.putBoolean("open",true);
    out.putBoolean("connected",active.allowed());
    out.putString("status",active.status()==null?"":active.status());
    if(id!=null){
      out.putInt("slot",id.slot);
      out.putInt("generation",id.generation);
      out.putString("environmentId",id.environmentId);
    }
    Route selected=active.route;
    if(selected!=null){
      out.putString("mode",selected.mode==null?"":selected.mode);
      out.putBoolean("hasProxy",selected.proxyAddress!=null&&!selected.proxyAddress.isEmpty());
      if(selected.remoteInternal!=null){
        out.putString("exitIp",selected.remoteInternal.exitIp==null?"":selected.remoteInternal.exitIp);
        out.putLong("verifiedAt",selected.remoteInternal.verifiedAt);
        out.putBoolean("degraded",selected.remoteInternal.degraded);
        out.putBoolean("entryOnly",selected.remoteInternal.entryOnly);
        out.putString("exitRegion",selected.remoteInternal.exitRegion==null?"":selected.remoteInternal.exitRegion);
        out.putString("exitCountryCode",selected.remoteInternal.exitCountryCode==null?"":selected.remoteInternal.exitCountryCode);
      }
    }
    if(active.activity instanceof BrowserActivity){
      BrowserActivity browser=(BrowserActivity)active.activity;
      if(!browser.destroyed){
        BrowserFingerprintController fp=browser.fp;
        ChromiumFingerprintSpec spec=fp==null?null:fp.spec;
        boolean ready=fp!=null&&spec!=null&&fp.stateReady&&fp.state!=null
            &&(id==null||id.equals(fp.state.identity));
        out.putBoolean("fingerprintReady",ready);
        if(ready)out.putBoolean("desktop",spec.desktop());
        if(browser.selected!=null&&browser.selected.fingerprintReady){
          out.putString("userAgent",browser.activeUserAgent());
        }
      }
    }
    return out;
  }

  static Bundle querySlotStatus(Context context,int targetSlot){
    if(context==null||targetSlot<0||targetSlot>=Profiles.MAX)return null;
    if(CefriumSetupProvider.isMainProcess(context))return slotStatusBundle(context,targetSlot);
    if(!ChromiumRouteLease.isProcessRunning(context,context.getPackageName()))return null;
    try{
      Bundle args=new Bundle();args.putInt("slot",targetSlot);
      return Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"chromiumSlotStatus",null,args);
    }catch(RuntimeException unavailable){return null;}
  }

  void surfaceDeferred(){surfaceDeferred=true;if(ChromiumRouteLease.snapshot(slot).changes==0)main.post(this::leaseChanged);}
  void leaseChanged(){
    int changes=ChromiumRouteLease.snapshot(slot).changes;
    onMain(()->{
      boolean finished=changes==0&&(leaseChanges>0||surfaceDeferred);leaseChanges=changes;
      if(finished&&!closed&&OWNERS[slot]==this){surfaceDeferred=false;if(allowed())listener.changed(true,message);else refresh();}
    });
  }

  void checkIdentity(){try{reader.execute(()->{try{EnvironmentSpec.Identity expected=identity;if(expected!=null&&!expected.equals(ProfileCatalog.get(context).identity(slot)))onMain(()->close());}catch(Exception removed){onMain(()->close());}});}catch(RejectedExecutionException ignored){}}
  void fail(ChromiumRoutePolicy.Ticket ticket,Exception error){main.post(()->{
    if(!policy.pending(ticket))return;
    block(error.getMessage()==null?"浏览器线路尚未就绪":error.getMessage());
    if(!lastRouteLossConfigChanged&&identity!=null&&!"unavailable".equals(observedNetworkKey))scheduleAutoReconnect();
  });}
  void block(String reason){policy.block();route=null;message=reason==null?"浏览器线路尚未就绪":reason;updateWorkerNetwork();if(!closed)listener.changed(false,message);}

  long beginWorkerPolicy(){
    if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Worker 设置必须在界面线程确认");
    if(closed)return -1;workerPolicy=null;
    if(workerPolicyGeneration==Long.MAX_VALUE){block("Worker 设置版本已达到上限，请重新打开浏览器");return -1;}
    long token=++workerPolicyGeneration;
    if(OWNERS[slot]==this&&!updateWorkerNetwork())block("后台 Worker 联网设置无法确认，浏览器已暂停");
    return token;
  }

  boolean confirmWorkerPolicy(long token,EnvironmentSpec.Identity expected,long revision,boolean restrict){
    if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Worker 设置必须在界面线程确认");
    if(closed||OWNERS[slot]!=this||token<1||token!=workerPolicyGeneration||expected==null||revision<1||expected.slot!=slot||(identity!=null&&!identity.equals(expected)))return false;
    WorkerPolicy before=workerPolicy;
    if(before!=null&&(before.token!=token||before.revision!=revision||!before.identity.equals(expected)||before.restrict!=restrict))return false;
    workerPolicy=new WorkerPolicy(token,expected,revision,restrict);
    if(updateWorkerNetwork())return true;
    workerPolicy=null;block("后台 Worker 联网设置无法确认，浏览器已暂停");return false;
  }

  boolean workerRequestsAllowed(){
    WorkerPolicy requested=workerPolicy;
    return requested!=null&&requested.token==workerPolicyGeneration&&!requested.restrict&&identity!=null&&requested.identity.equals(identity)&&allowed();
  }

  boolean updateWorkerNetwork(){
    if(OWNERS[slot]!=this||closed)return false;
    boolean blocked=!workerRequestsAllowed();
    workerNativeBlocked=blocked;workerNativeObserved=true;workerNativeMatches=true;workerNativeProblem="";
    return true;
  }

  JSONObject workerPolicyReceipt(){
    boolean admitted=allowed(),current=!closed&&OWNERS[slot]==this;
    WorkerPolicy requested=workerPolicy;Boolean actual=current?workerNativeBlocked:null;
    boolean observed=current&&workerNativeObserved,matches=current&&workerNativeMatches;
    return J.obj("scope","cefrium-profile-resource-interceptor","mode",requested==null?"unconfirmed":requested.restrict?"restrict":"allow",
        "desiredRevision",requested==null?0:requested.revision,"confirmed",current&&requested!=null&&requested.token==workerPolicyGeneration,
        "identityBound",current&&requested!=null&&identity!=null&&requested.identity.equals(identity),
        "nativeReadbackObserved",observed,"nativeBlockNetworkLoads",actual==null?JSONObject.NULL:actual,
        "nativeSettingMatches",matches,"routeAdmitted",admitted,"problem",workerNativeProblem,
        "existingOrCachedExecutionControlled",false,"workerCoverageVerified",false);
  }

  static void stopSlot(int slot){ChromiumRuntime active=owner(slot);if(active!=null)active.close();}
  static void stopOtherSlots(int keepSlot){for(int i=0;i<Profiles.MAX;i++)if(i!=keepSlot){ChromiumRuntime active=OWNERS[i];if(active!=null)active.close();}}
  static void stopProcess(){for(int i=0;i<Profiles.MAX;i++){ChromiumRuntime active=OWNERS[i];if(active!=null)active.close();}}

  @Override public void close(){onMain(()->{
    if(closed)return;cancelAutoReconnect();lastRouteLossConfigChanged=true;block("浏览器已停止联网");closed=true;policy.close();
    if(OWNERS[slot]==this)OWNERS[slot]=null;
    if(owner==this)owner=null;
    activeProfile=null;
    detachProfileHooks();
    workerPolicy=null;
    if(observing){
      observing=false;ChromiumRouteLease.removeListener(slot,leaseListener);
      prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener);
      if(network!=null)network.removeRouteListener(nativeListener);
      try{connectivity.unregisterNetworkCallback(networkListener);}catch(RuntimeException ignored){}
      try{context.getContentResolver().unregisterContentObserver(catalogListener);}catch(RuntimeException ignored){}
    }
    reader.shutdownNow();
    main.removeCallbacksAndMessages(null);
  });}

  void onMain(Runnable task){if(closed)return;if(Looper.myLooper()==Looper.getMainLooper())task.run();else main.post(task);}

  final class Route {
    final ChromiumRoutePolicy.Ticket ticket;final EnvironmentSpec.Identity identity;final String mode,proxyAddress;final boolean requireVpn;
    final NativeNetwork.ExitRouteReceipt receipt;final RemoteInternalReceipt remoteInternal;final Network vpn;
    volatile boolean cachedEvidenceValid=true;
    volatile long cachedEvidenceMono=SystemClock.elapsedRealtime();
    final java.util.concurrent.atomic.AtomicBoolean revalidatingEvidence=new java.util.concurrent.atomic.AtomicBoolean(false);
    Route(ChromiumRoutePolicy.Ticket ticket,EnvironmentSpec.Identity identity,String mode,String proxy,boolean required,
          NativeNetwork.ExitRouteReceipt receipt,RemoteInternalReceipt remoteInternal,Network vpn){
      this.ticket=ticket;this.identity=identity;this.mode=mode;proxyAddress=proxy;requireVpn=required;
      this.receipt=receipt;this.remoteInternal=remoteInternal;this.vpn=vpn;
    }
    boolean hasInternal(){return receipt!=null||remoteInternal!=null;}
    Route withReceipt(NativeNetwork.ExitRouteReceipt next){return new Route(ticket,identity,mode,proxyAddress,requireVpn,next,remoteInternal,vpn);}
    int internalProxyPort(){return receipt!=null?receipt.proxy:remoteInternal!=null?remoteInternal.proxyPort:0;}
    void invalidateEvidenceCache(){cachedEvidenceValid=false;cachedEvidenceMono=0L;}
    /**
     * Lock-free IO-thread route evidence check: evaluates volatile internal core liveness immediately,
     * caches prefs/VPN Binder checks within a 400ms TTL, and refreshes asynchronously off the IO thread.
     */
    boolean evidenceCurrentFast(){
      if(closed||!policy.pending(ticket)||!cachedEvidenceValid)return false;
      if(receipt!=null&&!internalCurrent(receipt)){cachedEvidenceValid=false;return false;}
      if(remoteInternal!=null&&remoteInternal.proxyPort<=0){cachedEvidenceValid=false;return false;}
      long now=SystemClock.elapsedRealtime();
      if(now-cachedEvidenceMono<=BrowserStabilityPolicy.EVIDENCE_CACHE_TTL_MS)return true;
      if(revalidatingEvidence.compareAndSet(false,true)){
        try{
          reader.execute(()->{
            try{
              boolean ok=evidenceCurrent();
              if(!ok)onMain(()->{if(route==Route.this&&!closed){lastRouteLossConfigChanged=false;block("浏览器线路已中断，正在尝试重连…");scheduleAutoReconnect();}});
            }finally{
              revalidatingEvidence.set(false);
            }
          });
        }catch(RejectedExecutionException gone){
          revalidatingEvidence.set(false);
        }
      }
      return cachedEvidenceValid;
    }
    boolean liveEvidence(){
      try{
        if(closed||!policy.pending(ticket))return false;
        if(receipt!=null)return internalCurrent(receipt);
        if(remoteInternal!=null)return remoteInternal.proxyPort>0;
        if(vpn!=null)return vpn.equals(connectivity.getActiveNetwork())&&BrowserNetworkGuard.vpnDefaultRouteIssue(context).isEmpty();
        return !BrowserNetworkGuard.needsVpn(false,proxyAddress,requireVpn);
      }catch(RuntimeException unavailable){return false;}
    }
    boolean configured(){
      try{
        ProfileChatPrefs currentPrefs=ProfileChatPrefs.read(context,slot);
        return mode.equals(currentPrefs.networkMode)&&proxyAddress.equals(currentPrefs.proxy)
            &&requireVpn==currentPrefs.requireExternalVpn&&currentPrefs.networkConfigured;
      }catch(RuntimeException unavailable){return false;}
    }
    boolean evidenceCurrent(){
      if(Looper.myLooper()==Looper.getMainLooper())return liveEvidence()&&evidenceCurrentFast();
      boolean ok=configured()&&liveEvidence();
      cachedEvidenceValid=ok;
      cachedEvidenceMono=SystemClock.elapsedRealtime();
      return ok;
    }
    String proxyRule(){
      int port=internalProxyPort();
      if(port>0)return "http://127.0.0.1:"+port;
      return proxyAddress.startsWith("socks://")?"socks5"+proxyAddress.substring(5):proxyAddress;
    }
    Proxy javaProxy(){
      int port=internalProxyPort();
      if(port>0)return new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",port));
      if(proxyAddress.isEmpty())return Proxy.NO_PROXY;
      Proxy parsed=parseJavaProxy(proxyAddress);
      return parsed!=null?parsed:Proxy.NO_PROXY;
    }
  }

  final class DownloadRoute {
    final Route selected;DownloadRoute(Route selected){this.selected=selected;}
    Proxy proxy(){return selected.javaProxy();}
    boolean current(){return ChromiumRuntime.this.current(selected.ticket);}
    HttpURLConnection open(URL url)throws IOException{
      if(!current())throw new IOException("下载线路已变化，请重新下载");
      if(!publicWeb(Uri.parse(url.toExternalForm())))throw new IOException("下载地址必须是公共 HTTP(S) 网址");
      URLConnection connection=selected.vpn!=null?selected.vpn.openConnection(url,proxy()):url.openConnection(proxy());
      if(!(connection instanceof HttpURLConnection))throw new IOException("下载连接类型无效");
      HttpURLConnection http=(HttpURLConnection)connection;
      if(!current()){http.disconnect();throw new IOException("下载线路已变化，请重新下载");}
      return http;
    }
  }
}
