package local.pocketchat;
import android.app.ActivityManager;import android.content.*;import android.os.Bundle;import org.json.*;import java.util.*;import java.nio.charset.StandardCharsets;

/** Read model shared by the chat strip and window cards; missing/stale readings stay explicit. */
final class WindowNetworkState {
  final int slot;final String environmentId;final long environmentGeneration;final String name,state,region,ip,latency,latencyTimer,entry,subscription,entryMode;final JSONObject config,runtime;final boolean internal,connected;final long now;
  /** A saved slot or a coercible/missing value cannot establish observation ownership. */
  static boolean sameEnvironment(JSONObject row,JSONObject observation){
    if(row==null||observation==null)return false;
    Object id=row.opt("environmentId"),generation=row.opt("generation"),observedId=observation.opt("environmentId"),observedGeneration=observation.opt("generation");
    return id instanceof String&&!((String)id).isEmpty()&&id.equals(observedId)
      &&(generation instanceof Integer||generation instanceof Long)&&(observedGeneration instanceof Integer||observedGeneration instanceof Long)
      &&((Number)generation).longValue()>=0&&((Number)generation).longValue()<=Integer.MAX_VALUE
      &&((Number)observedGeneration).longValue()==((Number)generation).longValue();
  }
  WindowNetworkState(Context c,JSONObject row,JSONObject config,JSONObject runtime,boolean live,long now){
    if(!sameEnvironment(row,runtime))runtime=new JSONObject();
    else if(runtime.has("runningConfiguration")&&!sameEnvironment(row,runtime.optJSONObject("runningConfiguration"))){
      try{runtime=new JSONObject(runtime.toString());runtime.remove("runningConfiguration");}catch(JSONException invalid){runtime=new JSONObject();}
    }
    this.slot=row.optInt("slot");environmentId=row.optString("environmentId");environmentGeneration=row.optLong("generation");name=row.optString("name");this.config=config;this.runtime=runtime;this.now=now;ProfileChatPrefs prefs=ProfileChatPrefs.read(c,slot);JSONObject observed=runtime.optJSONObject("runningConfiguration");boolean hasObserved=observed!=null;JSONObject shown=hasObserved?observed:config;internal="internal".equals(runtime.optString("mode",prefs.networkMode));boolean configured=runtime.has("configured")?runtime.optBoolean("configured"):prefs.networkConfigured;long observedAt=runtime.optLong("at");boolean fresh=live&&observedAt>0&&now>=observedAt-60000&&now-observedAt<45000;
    boolean independentHealth=runtime.has("healthDelayAt");long healthAt=runtime.optLong(independentHealth?"healthDelayAt":"delayAt");int healthDelay=runtime.optInt(independentHealth?"healthDelay":"delay",-1);
    boolean targetAnswered=NetworkStatusPolicy.freshTargetResponse(runtime.optString("healthStatus"),runtime.optInt("healthTargetCode"),runtime.optLong("healthObservedAt"),now);
    boolean healthFailed=!targetAnswered&&internal&&(independentHealth||runtime.optBoolean("delayHealth",true))&&healthAt>0&&now-healthAt<90000&&healthDelay<=0;
    // Availability alone does not establish a current route; missing evidence is not a stopped process.
    connected=fresh&&runtime.optBoolean("connected")&&!runtime.optBoolean("offline")&&!runtime.optBoolean("blocked")&&!runtime.optBoolean("starting")&&runtime.optString("issue").isEmpty()&&!healthFailed;state=!configured?"未配置":!live?"未运行":!fresh?"状态待核实":runtime.optBoolean("offline")?"离线":runtime.optBoolean("blocked")?"出口异常":runtime.optBoolean("starting")?"连接中":!runtime.optString("issue").isEmpty()||healthFailed?"需检查":connected?"DEGRADED_VERIFICATION".equals(runtime.optString("admission"))?"核验待恢复":"正常":"未连接";
    subscription=internal?hasObserved?observed.optString("subscriptionName"):NetworkCatalog.subscriptionName(config):(runtime.has("proxy")?runtime.optBoolean("proxy"):!prefs.proxy.isEmpty())?"应用代理":"手机网络 / VPN";
    entryMode=NetworkOptimizationPolicy.label(shown.optString("entryMode"));
    boolean sameExit=internal&&(hasObserved?observed.optString("exitId"):NativeNetwork.exitIdentity(config)).equals(runtime.optString("exitId")),sameSubscription=internal&&(hasObserved?observed.optString("subscriptionId"):NativeNetwork.hash(config.optString("subscriptionUrl"))).equals(runtime.optString("subscriptionId"));
    ip=sameExit?runtime.optBoolean("blocked")&&!runtime.optString("observedIp").isEmpty()?runtime.optString("observedIp"):runtime.optString("ip"):!internal?runtime.optString("ip"):"";String identified=NetworkRegion.region(Profiles.context(c,slot),ip);entry=sameSubscription?runtime.optString("entry"):shown.optString("entry");String fallbackRegion=internal?shown.optString("exitRegion"):"";if(fallbackRegion.isEmpty()&&internal&&NetworkRoutePolicy.isEntryOnlyExit(shown.optString("exitSource"))){String hint=NetworkCountryHint.code(entry);if(!hint.isEmpty())fallbackRegion=NodeRegion.country(hint);}region=runtime.optBoolean("blocked")?"":!identified.isEmpty()?identified:fallbackRegion;
    long measured=runtime.optLong("delayAt");boolean measuredHere=internal?sameExit&&sameSubscription&&entry.equals(runtime.optString("delayEntry")):!runtime.optString("route").isEmpty()&&runtime.optString("route").equals(runtime.optString("delayRoute"));int delay=runtime.optInt("delay",-1);
    String measuredText=LatencyProbePolicy.label(runtime.optString("delayKind","unknown"),delay);
    latency=!measuredHere||measured<=0?"延迟未测":delay<=0?"探测未通过":!connected||now-measured>=LatencyRefreshPolicy.INTERVAL||now<measured-60000?measuredText+"（上次）":measuredText;
    latencyTimer=!internal?"":!configured||!fresh||!runtime.optBoolean("connected")||runtime.optBoolean("offline")||runtime.optBoolean("starting")||runtime.optBoolean("blocked")?"（等待连接）":runtime.optBoolean("latencyMeasuring")?"（测速中）":LatencyRefreshPolicy.countdown(runtime.optLong("latencyRemaining"));
  }
  int color(){return connected&&state.equals("正常")?ReferenceUi.GREEN:state.equals("离线")||state.equals("出口异常")?ReferenceUi.RED:state.equals("需检查")||state.equals("连接中")||state.equals("核验待恢复")?ReferenceUi.ORANGE:ReferenceUi.MUTED;}
  String mainline(){return (region.isEmpty()?"地区未标注":region)+" · "+(ip.isEmpty()?"IP 未核验":connected?ip:"上次 "+ip)+" · "+latency;}
  String strip(){return mainline()+" · "+(state.equals("正常")?"已连接":state);}
  String subline(){if(!internal)return subscription;if(config.optString("subscriptionUrl").isEmpty())return "尚未选择订阅入口";return subscription+" · "+entryMode+" · "+(entry.isEmpty()?"入口待选择":NativeNetwork.display(entry));}
  /** Present only a route admitted by its current owner. */
  private static JSONObject runningCore(NativeNetwork n,NetworkCoreApplication proof){
    if(n==null||proof==null)return new JSONObject();
    NativeNetwork.ExitRouteReceipt receipt=n.verifiedRoute;
    JSONObject settings=n.settings;
    NetworkHealthPolicy.Admission admission=n.connectionAdmission();
    if(n.starting||n.transport==null||settings==null||receipt==null||!admission.usable()
        ||receipt.configuration.isEmpty()||!receipt.configuration.equals(NativeNetwork.transportFingerprint(settings)))return new JSONObject();
    boolean entryOnly=NativeNetwork.entryOnlyExit(settings);
    String exit=entryOnly?"":(NativeNetwork.subscribedExit(settings)?settings.optString("exitNodeName"):settings.optString("exitName"));
    if(!entryOnly&&exit.trim().isEmpty())exit=settings.optString("exitHost");
    JSONObject result=J.obj("environmentId",proof.identity.environmentId,"generation",proof.identity.generation,
        "mode","internal","configurationFingerprint",receipt.configuration,"entry",receipt.entry,
        "entryMode",settings.optString("entryMode"),"subscriptionName",NetworkCatalog.subscriptionName(settings),
        "exitSource",settings.optString("exitSource"),
        "exitName",exit,"exitRegion",settings.optString("exitRegion"),"exitId",receipt.fingerprint,
        "subscriptionId",NativeNetwork.hash(settings.optString("subscriptionUrl")),
        "verified",admission==NetworkHealthPolicy.Admission.VERIFIED,"scope","core");
    return receipt==n.verifiedRoute&&receipt.matches(n,n.transport.state)&&proof.current(n)&&proof.route==receipt
        ?result:new JSONObject();
  }

  static boolean matchesLatencyReading(NativeNetwork network,JSONObject reading){
    return network.currentEntry.equals(reading.optString("entry"))
      &&network.token.equals(reading.optString("generation"))
      &&network.routeSerial==reading.optLong("routeSerial")&&reading.optLong("at")>0;
  }

  static JSONObject live(NativeNetwork n){
    return live(n.context,n);
  }

  static JSONObject live(Context context,NativeNetwork n){
    int slot=Profiles.slot(context);
    JSONObject row=ProfileCatalog.get(context).item(slot);
    ProfileChatPrefs prefs=ProfileChatPrefs.read(context,slot);
    String mode=prefs.networkMode;
    boolean internal="internal".equals(mode);
    NetworkCoreApplication proof=internal&&n!=null?NetworkCoreApplication.observed(n):null;
    JSONObject running=runningCore(n,proof);
    if(!sameEnvironment(row,running))running=new JSONObject();

    ChromiumRuntime browser=ChromiumRuntime.owner(slot);
    EnvironmentSpec.Identity browserIdentity=browser==null?null:browser.identity;
    boolean ownsBrowser=browserIdentity!=null&&browserIdentity.slot==slot
        &&sameEnvironment(row,browserIdentity.json());
    boolean browserConnected=ownsBrowser&&browser.allowed();
    String browserIssue=ownsBrowser&&!browserConnected?browser.status():"";
    if(!ownsBrowser&&slot>0&&!CefriumSetupProvider.isMainProcess(context)){
      Bundle remote=ChromiumRuntime.querySlotStatus(context,slot);
      if(remote!=null&&remote.getBoolean("open")){
        String remoteId=remote.getString("environmentId","");
        int remoteGen=remote.getInt("generation",-1);
        if(remoteId.equals(row.optString("environmentId"))&&remoteGen==row.optInt("generation",-1)){
          ownsBrowser=true;
          browserConnected=remote.getBoolean("connected");
          browserIssue=browserConnected?"":remote.getString("status","");
        }
      }
    }
    boolean verified=internal&&running.optBoolean("verified");
    if(!internal&&browserConnected){
      running=J.obj("environmentId",row.optString("environmentId"),"generation",row.optInt("generation",-1),"mode","external",
          "proxy",!prefs.proxy.isEmpty(),"configurationFingerprint",NetworkChanges.hash(context),
          "verified",false,"scope","cefrium");
    }

    long now=System.currentTimeMillis();
    boolean nativeAvailable=internal&&n!=null;
    if(nativeAvailable)n.refreshLatency();
    int liveProxyPort=nativeAvailable&&verified&&n.proxyPort>0?n.proxyPort
        :(internal&&browserConnected&&browser!=null&&browser.route!=null?browser.route.internalProxyPort():0);
    JSONObject config=n==null||n.settings==null?new JSONObject():n.settings;
    JSONObject health=nativeAvailable?n.quality.currentSample(n.currentEntry,now,n.probeRouteKey()):new JSONObject();
    JSONObject displayed=nativeAvailable?n.latencyReading:new JSONObject();
    boolean displaySample=nativeAvailable&&matchesLatencyReading(n,displayed);
    JSONObject delay=displaySample?displayed:health;
    return J.obj("runtimeKind","chromium","environmentId",row.optString("environmentId"),"generation",row.optInt("generation",-1),
        "runningConfiguration",running,"appliedRevision",0,"admission",nativeAvailable?n.connectionAdmission().name():"",
        "healthStatus",nativeAvailable?n.healthStatus:"","healthTargetCode",nativeAvailable?n.healthTargetCode:0,
        "healthObservedAt",nativeAvailable?n.healthObservedAt:0,"at",now,"pid",android.os.Process.myPid(),
        "mode",mode,"configured",prefs.networkConfigured,"proxy",!prefs.proxy.isEmpty(),
        "proxyPort",liveProxyPort,"proxyAddress",!internal?prefs.proxy:"","requireExternalVpn",!internal&&prefs.requireExternalVpn,
        "connected",internal?verified:browserConnected,"offline",false,
        "starting",nativeAvailable&&n.starting,"blocked",nativeAvailable&&n.recoveryBlocked,
        "issue",nativeAvailable&&n.recoveryBlocked?n.message:!internal&&ownsBrowser&&!browserConnected?browserIssue:"",
        "exitId",nativeAvailable?n.fingerprint:"","subscriptionId",nativeAvailable?NativeNetwork.hash(config.optString("subscriptionUrl")):"",
        "ip",verified?n.exitIp:"","observedIp",nativeAvailable?n.observedExitIp:"","verifiedAt",verified?n.lastVerified:0,
        "entry",nativeAvailable?n.currentEntry:"","delay",delay.optInt("delay",-1),"delayAt",delay.optLong("at"),
        "delayEntry",nativeAvailable?n.currentEntry:"","latencyMeasuring",nativeAvailable&&(n.latencyRefreshQueued||n.measuringLatency),
        "latencyRemaining",nativeAvailable?n.latencyRemaining(now):0,"delayHealth",nativeAvailable&&!displaySample,
        "healthDelay",health.optInt("delay",-1),"healthDelayAt",health.optLong("at"),"delayKind",delay.optString("kind","unknown"),
        "delayProbe",delay.optJSONObject("probe"),"delayMeasurement",delay.optLong("measurement"),
        "route","","delayRoute","","website",nativeAvailable?n.websiteResult:new JSONObject(),
        "dnsNext",nativeAvailable?n.dns.primary(now):"","dnsActive",nativeAvailable?n.activeDns:"");
  }

  static WindowNetworkState current(MainActivity a){
    NativeNetwork n=NativeNetwork.get(a);
    JSONObject config=n.settings==null?new JSONObject():n.settings;
    return new WindowNetworkState(a,ProfileCatalog.get(a).item(Profiles.slot(a)),config,live(a,n),true,System.currentTimeMillis());
  }
  static JSONArray windows(Context c){return windows(c,true);}
  static JSONArray windows(Context c,boolean includeSettings){JSONArray out=new JSONArray(),rows=ProfileCatalog.get(c).list();Set<Integer> processes=new HashSet<>();try{List<ActivityManager.RunningAppProcessInfo> all=c.getSystemService(ActivityManager.class).getRunningAppProcesses();if(all!=null)for(ActivityManager.RunningAppProcessInfo p:all)if(p.uid==android.os.Process.myUid())for(int slot=0;slot<Profiles.MAX;slot++)if(p.processName.equals(c.getPackageName()+(slot==0?"":":profile"+slot)))processes.add(slot);}catch(Exception ignored){}
    for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(!row.optBoolean("created"))continue;int slot=row.optInt("slot");SecretStore vault=new SecretStore(Profiles.context(c,slot));JSONObject state=new JSONObject();try{byte[] raw=vault.get("network-ui");if(raw!=null){JSONObject saved=J.parse(new String(raw,StandardCharsets.UTF_8));if("chromium".equals(saved.optString("runtimeKind")))state=saved;}}catch(Exception ignored){}
      ChromiumRuntime liveBrowser=CefriumSetupProvider.isMainProcess(c)?ChromiumRuntime.owner(slot):null;
      boolean browserLive=liveBrowser!=null&&!liveBrowser.closed;
      boolean processLive=processes.contains(slot);
      boolean running=processLive||browserLive;
      if(processLive)try{Bundle current=c.getContentResolver().call(NetworkBridge.uri(c,slot),"state",null,null);if(current!=null)state=J.parse(current.getString("json","{}"));}catch(Exception ignored){}
      else if(browserLive)try{state=live(Profiles.context(c,slot),null);}catch(Exception ignored){}
      JSONObject config=includeSettings?vault.settings():new JSONObject();
      out.put(J.obj("row",row,"config",config,"runtime",state,"live",running));}return out;
  }
  static final java.util.concurrent.ExecutorService snapshots=java.util.concurrent.Executors.newSingleThreadExecutor();static long savedAt;static String savedSignature="";
  static synchronized void save(Context c,NativeNetwork n){if(n==null||!n.root.getName().equals("network-runtime"))return;try{save(c,n,live(c,n));}catch(Exception ignored){}}
  /** A caller rendering this exact current observation can persist it without deriving it twice. */
  static synchronized void save(Context c,NativeNetwork n,JSONObject value){if(!n.root.getName().equals("network-runtime"))return;try{String signature=value.optString("admission")+"|"+value.optString("healthStatus")+"|"+value.optInt("healthTargetCode")+"|"+value.optLong("healthObservedAt")+"|"+value.optString("mode")+"|"+value.optBoolean("configured")+"|"+value.optBoolean("proxy")+"|"+value.optBoolean("connected")+"|"+value.optBoolean("starting")+"|"+value.optBoolean("blocked")+"|"+value.optString("issue")+"|"+value.optString("ip")+"|"+value.optString("entry")+"|"+value.optLong("delayAt")+"|"+value.optLong("healthDelayAt")+"|"+value.optInt("healthDelay",-1);long now=System.currentTimeMillis();if(signature.equals(savedSignature)&&now-savedAt<5000)return;savedAt=now;savedSignature=signature;snapshots.execute(()->{try{new SecretStore(c).put("network-ui",value.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception ignored){}});}catch(Exception ignored){}}
}
