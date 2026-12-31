package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

class NativeNetwork {
  interface Callback{void done(boolean ok,String message);}
  enum RecoveryState { RECOVERED, RETAINED, FAILED }
  static final class RecoveryOutcome {
    final RecoveryState state;final String message;final ExitRouteReceipt receipt;
    RecoveryOutcome(RecoveryState state,String message,ExitRouteReceipt receipt){this.state=state;this.message=message;this.receipt=receipt;}
  }
  interface RecoveryCallback {void done(RecoveryOutcome outcome);}
  static final class RecoveryAdapter implements Callback {
    final RecoveryCallback callback;RecoveryAdapter(RecoveryCallback callback){this.callback=callback;}
    public void done(boolean ok,String message){callback.done(new RecoveryOutcome(ok?RecoveryState.RECOVERED:RecoveryState.FAILED,message,null));}
    void complete(RecoveryOutcome outcome){callback.done(outcome);}
  }
  private static NativeNetwork instance;
  final Set<Runnable> routeListeners=new CopyOnWriteArraySet<>();
  void addRouteListener(Runnable listener){routeListeners.add(listener);}
  void removeRouteListener(Runnable listener){routeListeners.remove(listener);}
  void routeChanged(){for(Runnable listener:routeListeners)try{listener.run();}catch(RuntimeException ignored){}}
  static synchronized NativeNetwork get(Context c){if(Profiles.slot(c)!=Profiles.processSlot())throw new IllegalStateException("网络操作必须由当前环境进程执行");if(instance==null)instance=new NativeNetwork(c);if(Profiles.slot(instance.context)!=Profiles.slot(c))throw new IllegalStateException("网络实例属于其他环境");return instance;}
  static synchronized NativeNetwork peek(){return instance;}
  volatile NetworkApplyCoordinator.RuntimeBinding activeConfiguration;ExitRouteReceipt queuedProof;boolean proofQueued;
  synchronized void scheduleProofRefresh(ExitRouteReceipt receipt){
    if(receipt==null||!ready||starting)return;queuedProof=receipt;if(proofQueued)return;proofQueued=true;
    try{worker.execute(()->{ExitRouteReceipt expected;synchronized(this){expected=queuedProof;queuedProof=null;proofQueued=false;}if(ready&&!starting&&expected!=null&&expected==verifiedRoute)NetworkCoreApplication.observeRunning(this);});}catch(RejectedExecutionException retired){proofQueued=false;queuedProof=null;}
  }
  final ThreadLocal<ConfigurationSources> configurationSources=new ThreadLocal<>();
  static final class ConfigurationSources {
    final NetworkApplyCoordinator.RuntimeBinding binding;final Map<String,byte[]> records=new LinkedHashMap<>();final String previousGeneration;
    ConfigurationSources(NetworkApplyCoordinator.RuntimeBinding binding,SecretStore vault,String previousGeneration)throws Exception{this.binding=binding;this.previousGeneration=previousGeneration;NetworkSourceSelection.withActiveSnapshot(vault.context,()->{for(String key:NetworkSourceSelection.ActiveSnapshot.RECORDS)records.put(key,vault.get(key));return null;});}
    byte[] bytes(String key){byte[] value=records.get(key);return value==null?null:value.clone();}
    boolean unchanged(SecretStore vault)throws Exception{return NetworkSourceSelection.withActiveSnapshot(vault.context,()->{for(Map.Entry<String,byte[]> row:records.entrySet())if(!Arrays.equals(row.getValue(),vault.get(row.getKey())))return false;return true;});}
  }
  void restartConfiguration(NetworkApplyCoordinator.RuntimeBinding expected,Callback callback){configurationOperation(expected,callback,false);}
  void stopConfiguration(NetworkApplyCoordinator.RuntimeBinding expected,Callback callback){configurationOperation(expected,callback,true);}
  synchronized void configurationOperation(NetworkApplyCoordinator.RuntimeBinding expected,Callback callback,boolean stop){
    if(starting||activeConfiguration!=null){main.post(()->callback.done(false,"网络操作正在进行，请重试应用"));return;}
    ChromiumRouteLease.Handle change=ChromiumRouteLease.tryChange(context,Profiles.slot(context));if(change==null){main.post(()->callback.done(false,ChromiumRouteLease.REASON));return;}
    activeConfiguration=expected;starting=true;routeChanged();cancelMaintenance();worker.execute(()->{try{runConfigurationOperation(expected,callback,stop);}finally{change.close();}});
  }
  void runConfigurationOperation(NetworkApplyCoordinator.RuntimeBinding expected,Callback callback,boolean stop){
    boolean ok=false;String detail="网络应用尚未确认";ExitRouteReceipt launched=null;
    try{
      if(transport==null)throw new IOException("独立网络服务尚未就绪");expected.requireCurrent(context);JSONObject before=transport.call("snapshot","");
      if(before.optInt("slot",expected.identity.slot)!=expected.identity.slot)throw new IOException("独立网络环境不匹配");
      String previous=expected.expectedGeneration==null?before.optString("generation"):expected.expectedGeneration;
      if(!previous.equals(before.optString("generation")))throw new IOException("网络核心已变化，旧应用操作未替换新核心");
      if(stop){transport.callBound("stop","",NetworkDiagnostics.Reason.REQUESTED,previous,expected.identity);expected.requireCurrent(context);ok=true;detail="环境网络已停止";}
      else{
        ConfigurationSources frozen=new ConfigurationSources(expected,secrets,previous);expected.requireCurrent(context);configurationSources.set(frozen);
        startNow();launched=verifiedRoute;expected.requireCurrent(context);
        if(!frozen.unchanged(secrets)||!verifiedRouteCurrent()||connectionAdmission()!=NetworkHealthPolicy.Admission.VERIFIED)throw new IOException("本次网络应用核验尚未完成");ok=true;detail=message;
      }
    }catch(Exception failure){
      if(launched!=null)stopOwnedCore(launched,NetworkDiagnostics.Reason.START_FAILED);
      detail=failure instanceof IOException&&failure.getMessage()!=null?failure.getMessage():"网络应用失败，请重试";
    }finally{configurationSources.remove();synchronized(this){starting=false;activeConfiguration=null;}}
    if(ok&&!stop)NetworkCoreApplication.observeRunning(this);
    final boolean result=ok;final String text=detail;main.post(()->callback.done(result,text));
  }
  final Context context;final SecretStore secrets;final Handler main=new Handler(Looper.getMainLooper());
  final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();final ExecutorService probes=Executors.newFixedThreadPool(4);final ExecutorService closers=Executors.newFixedThreadPool(4);final ThreadLocal<NetworkWork> maintenance=new ThreadLocal<>();volatile NetworkWork backgroundWork;volatile long maintenanceGeneration=0,lastMaintenanceAt=0;
  final NetworkTransportClient transport;final NetworkDiagnostics diagnostics;volatile String coreGeneration=NetworkDiagnostics.UNKNOWN;volatile java.util.concurrent.atomic.AtomicReference<NetworkDiagnostics.Reason> coreStopReason=new java.util.concurrent.atomic.AtomicReference<>(NetworkDiagnostics.Reason.UNKNOWN);long reconnectAttempts;final RouteQuality quality,websiteQuality;final NetworkDns dns;volatile JSONObject websiteResult=new JSONObject();volatile int webProbePort;int scanCursor,optimizationRounds;final Map<String,JSONObject> websiteSamples=new HashMap<>();String websiteSampleEpoch="";volatile String activeDns="";final TrafficMonitor traffic;volatile boolean measuringLatency=false;volatile long lastManualProbe=-5000;final File root;volatile boolean ready=false,starting=false;volatile String message="未连接",currentEntry="",exitIp="",observedExitIp="";volatile JSONArray results=new JSONArray();
  volatile boolean recoveryBlocked=false,switchingEntry=false;boolean restartQueued=false;final List<Callback> startWaiters=new ArrayList<>();volatile long lastVerified=0,lastObserved=0;
  java.lang.Process process;JSONObject settings;volatile int controllerPort,proxyPort;int failures;volatile String token="";String fingerprint="";List<String> names=new ArrayList<>();long lastScan=0;int totalEntries=0;volatile long startupDuration=0;volatile String startupPath="";volatile long startupBeganAt=0,coreDuration=0,providerDuration=0,exitCheckDuration=0;volatile boolean startupCached=false;
  static final String MEASUREMENT_PROFILE="unified-delay-trace-v2";volatile long lastProbeDuration=0,lastProbeDurationAt=0;volatile String lastProbeEntry="";
  final java.util.concurrent.atomic.AtomicLong probeSequence=new java.util.concurrent.atomic.AtomicLong();final ThreadLocal<ProbeTicket> probeTicket=new ThreadLocal<>();volatile ProbeResult currentProbe;
  static final class ProbeTicket {final LatencyProbePolicy.Binding binding;final RecoveryRoute recovery;LatencyProbePolicy.Trace trace;long duration;ProbeTicket(LatencyProbePolicy.Binding binding,RecoveryRoute recovery){this.binding=binding;this.recovery=recovery;}}
  static final class ProbeResult {
    final LatencyProbePolicy.Binding binding;final int delay;final long at,duration;final LatencyProbePolicy.Trace trace;final RecoveryRoute recovery;
    ProbeResult(LatencyProbePolicy.Binding binding,int delay,long at,long duration,LatencyProbePolicy.Trace trace,RecoveryRoute recovery){this.binding=binding;this.delay=delay;this.at=at;this.duration=duration;this.trace=trace;this.recovery=recovery;}
    String kind(){return trace==null?"unknown":trace.kind;}
    JSONObject publicSummary(){return J.obj("schema",1,"measurement",binding.measurement,"routeSerial",binding.route,"at",at,"delay",delay,"kind",kind(),"comparable",trace!=null&&trace.comparable(),"probe",trace==null?new JSONObject():new JSONObject(trace.values()));}
  }
  ProbeResult probeMeasured(String proxy,String exactEntry){
    return probeMeasured(proxy,exactEntry,null);
  }
  ProbeResult probeMeasured(String proxy,String exactEntry,RecoveryRoute recovery){
    LatencyProbePolicy.Binding binding=new LatencyProbePolicy.Binding(proxy,exactEntry,token,routeSerial,probeSequence.incrementAndGet(),controllerPort);ProbeTicket ticket=new ProbeTicket(binding,recovery);probeTicket.set(ticket);
    try{int delay=probeBindingCurrent(binding,recovery)?probe(proxy):-1;if(!probeBindingCurrent(binding,recovery)||Thread.currentThread().isInterrupted())delay=-1;return new ProbeResult(binding,delay,System.currentTimeMillis(),ticket.duration,delay>0?ticket.trace:null,recovery);}finally{probeTicket.remove();}
  }
  boolean probeBindingCurrent(LatencyProbePolicy.Binding binding,RecoveryRoute recovery){
    if(recovery==null)return binding.matches(token,routeSerial,controllerPort,currentEntry);
    // Only an isolated candidate owned by this live recovery search can survive
    // its own EntryChoice changes. FixedExit and ordinary optimization stay strict.
    try{
      maintenanceCheck();JSONObject state=transport==null?null:transport.state;
      // Durable/controller state is freshly checked by the search owner before
      // selection and commit; probe threads only inspect the frozen live identity.
      return !binding.current&&binding.proxy.matches("ProbeExit[0-9]+")&&recovery.active&&recovery.maintenance==maintenanceGeneration&&ready&&!recoveryBlocked&&recovery.accepts(routeSerial)&&recovery.core!=null&&recovery.core.sameCore(this,state)&&binding.epoch.equals(token)&&binding.controller==controllerPort&&recovery.configuration.equals(recovery.core.configuration)&&recovery.configuration.equals(transportFingerprint(settings))&&android.os.SystemClock.elapsedRealtime()<recovery.deadline;
    }catch(Exception unavailable){return false;}
  }
  boolean probeCallCurrent(String name,String epoch,long serial,int controller,ProbeTicket ticket){
    if(!epoch.equals(token)||controller!=controllerPort||Thread.currentThread().isInterrupted())return false;
    return ticket!=null&&ticket.recovery!=null&&ticket.binding.proxy.equals(name)?probeBindingCurrent(ticket.binding,ticket.recovery):serial==routeSerial;
  }
  static LatencyProbePolicy.Trace probeTrace(JSONObject value,int delay){
    if(value==null)return null;Map<String,Object> safe=new LinkedHashMap<>();for(String key:LatencyProbePolicy.FIELDS)if(value.has(key))safe.put(key,value.opt(key));return LatencyProbePolicy.parse(safe,delay);
  }
  boolean probeCurrent(ProbeResult result){return result!=null&&probeBindingCurrent(result.binding,result.recovery);}
  synchronized void publishCurrentProbe(ProbeResult result){
    if(!probeCurrent(result)||!result.binding.current||currentProbe!=null&&currentProbe.binding.measurement>result.binding.measurement)return;
    currentProbe=result;latencyReading=J.obj("entry",result.binding.entry,"generation",result.binding.epoch,"routeSerial",result.binding.route,"measurement",result.binding.measurement,"at",result.at,"delay",result.delay,"kind",result.kind(),"probe",result.trace==null?new JSONObject():new JSONObject(result.trace.values()));
    lastProbeEntry=result.binding.entry;lastProbeDuration=result.duration;lastProbeDurationAt=result.at;
  }
  private String probeRouteEpoch="",cachedProbeRoute="";private long probeRouteSerial=-1;private int probeRouteController=-1;
  synchronized String probeRouteKey(){String epoch=token;long serial=routeSerial;int controller=controllerPort;if(!epoch.equals(probeRouteEpoch)||serial!=probeRouteSerial||controller!=probeRouteController){probeRouteEpoch=epoch;probeRouteSerial=serial;probeRouteController=controller;cachedProbeRoute=hash(epoch+"|"+serial+"|"+controller);}return cachedProbeRoute;}
  void recordProbe(ProbeResult result,long now){if(probeCurrent(result))quality.record(result.binding.entry,result.delay,now,result.kind(),result.trace==null?new JSONObject():new JSONObject(result.trace.values()),J.obj("route",hash(result.binding.epoch+"|"+result.binding.route+"|"+result.binding.controller),"measurement",result.binding.measurement,"origin",result.binding.current?"current":"candidate"));}
  /** Already sanitized immutable values; no controller secret, URL, node or raw error. */
  JSONObject probeSnapshot(){ProbeResult result=currentProbe;if(!probeCurrent(result)||!result.binding.current)return new JSONObject();JSONObject value=result.publicSummary();return probeCurrent(result)?value:new JSONObject();}
  volatile boolean latencyRefreshQueued;volatile JSONObject latencyReading=new JSONObject();long latencyRefreshAttempted=-LatencyRefreshPolicy.INTERVAL;String latencyRefreshRoute="";
  // A detector outage can retain connections only for this exact, previously
  // verified route and core lifetime. A saved IP alone is never admission proof.
  volatile ExitRouteReceipt verifiedRoute;volatile long routeSerial,nextExitCheckAt;volatile int exitCheckFailures;
  volatile NetworkHealthPolicy.Admission admission=NetworkHealthPolicy.Admission.BLOCKED;
  volatile String healthStatus="unknown";volatile int healthTargetCode;volatile long healthObservedAt;
  long nextOptimizationAt;int optimizationFailures;volatile long lastReadOnlyDiagnostic=-120000;volatile boolean readOnlyDiagnosticQueued;
  static final class ExitRouteReceipt {
    final String fingerprint,token,entry,configuration,generation;final long serial;final int controller,proxy,pid,servicePid;final java.lang.Process process;
    ExitRouteReceipt(NativeNetwork n,JSONObject state){fingerprint=n.fingerprint;token=n.token;entry=n.currentEntry;serial=n.routeSerial;controller=n.controllerPort;proxy=n.proxyPort;process=n.process;configuration=state==null?n.settings==null?"":transportFingerprint(n.settings):state.optString("configuration");generation=state==null?"":state.optString("generation");pid=state==null?0:state.optInt("pid");servicePid=state==null?0:state.optInt("servicePid");}
    boolean matches(NativeNetwork n,JSONObject state){
      if(entry.isEmpty()||serial!=n.routeSerial||!entry.equals(n.currentEntry))return false;return sameCore(n,state);
    }
    boolean sameCore(NativeNetwork n,JSONObject state){
      if(fingerprint.isEmpty()||token.isEmpty()||!fingerprint.equals(n.fingerprint)||!token.equals(n.token)||controller!=n.controllerPort||proxy!=n.proxyPort)return false;
      if(n.transport==null)return process!=null&&process==n.process&&process.isAlive();
      return state!=null&&state.optBoolean("alive")&&!generation.isEmpty()&&pid>1&&servicePid>1&&generation.equals(state.optString("generation"))&&pid==state.optInt("pid")&&servicePid==state.optInt("servicePid")&&configuration.equals(state.optString("configuration"))&&controller==state.optInt("controllerPort")&&proxy==state.optInt("proxyPort");
    }
  }
  static final String PROBE="https://www.gstatic.com/generate_204";
  NativeNetwork(Context c){this(c,new File(c.getNoBackupFilesDir(),"network-runtime"),true);}
  NativeNetwork(Context c,File directory,boolean monitor){context=c.getApplicationContext();quality=new RouteQuality(context);websiteQuality=new RouteQuality(context,"website-quality");dns=new NetworkDns(context);traffic=new TrafficMonitor(this);secrets=new SecretStore(c);root=directory;root.mkdirs();diagnostics=NetworkDiagnosticStore.forContext(context,root.getName().equals("network-runtime")?NetworkDiagnostics.Source.CONTROL:NetworkDiagnostics.Source.PREVIEW);transport=root.getName().equals("network-runtime")?new NetworkTransportClient(context,this::transportChanged):null;if(monitor){ChromiumRouteLease.addListener(this::pauseBackgroundWhenBusy);worker.scheduleWithFixedDelay(()->runHealth(),30,30,TimeUnit.SECONDS);}}
  static void validateSourceUrl(String url,String role)throws Exception{if(!NetworkRoutePolicy.isValidSubscriptionUrl(url))throw new IOException("请填写有效的 HTTP/HTTPS 格式"+role+"订阅地址");}
  static void validateBoundSource(JSONObject config,String prefix,String field,String label)throws Exception{
    String url=config.optString(field),id=config.optString(prefix+"SubscriptionId");
    if(id.matches("[0-9a-f-]{36}")&&url.equals("pocketnet:"+id))return;
    validateSourceUrl(url,label);
  }
  static boolean entryOnlyExit(JSONObject s){return s!=null&&NetworkRoutePolicy.isEntryOnlyExit(s.optString("exitSource"));}
  static boolean hasFixedExit(JSONObject s){return !entryOnlyExit(s);}
  static boolean subscribedExit(JSONObject s){return s!=null&&NetworkRoutePolicy.EXIT_SOURCE_SUBSCRIPTION.equals(s.optString("exitSource"));}
  static void validate(JSONObject s)throws Exception{
    validateBoundSource(s,"entry","subscriptionUrl","入口");
    if(entryOnlyExit(s))return;
    if(subscribedExit(s)){validateBoundSource(s,"exit","exitSubscriptionUrl","出口");if(s.optString("exitSubscriptionId").isEmpty()||!s.optString("exitNodeKey").matches("[0-9a-f]{64}")||!s.optString("exitNodeName").startsWith("Exit|")||s.optString("exitNodeName").length()<=5)throw new IOException("请选择出口订阅中的固定 SOCKS5 节点");return;}
    String host=s.optString("exitHost");if(host.isEmpty()||host.matches(".*[\\s/\\\\@].*"))throw new IOException("请填写有效的固定出口地址");int port=s.optInt("exitPort");if(port<1||port>65535)throw new IOException("固定出口端口应为 1–65535");
  }
  static String exitIdentity(JSONObject s){return entryOnlyExit(s)?NetworkRoutePolicy.entryOnlyExitIdentity(s.optString("subscriptionUrl"),s.optString("entrySubscriptionId")):subscribedExit(s)?hash("subscription|"+s.optString("exitSubscriptionId")+"|"+s.optString("exitNodeKey")):NetworkCatalog.exitId(s);}
  /** Legacy entry caches remain readable; new snapshots bind bytes and source address. */
  static boolean sourceCacheMatches(JSONObject s,String role,JSONObject meta,byte[] bytes){
    boolean entry=NetworkCatalog.ENTRY.equals(role);String prefix=entry?"entry":"exit",url=s.optString(entry?"subscriptionUrl":"exitSubscriptionUrl"),id=s.optString(prefix+"SubscriptionId");
    if(bytes==null||bytes.length==0||!hash(url).equals(meta.optString("urlHash")))return false;
    if(meta.has("payloadHash")&&!NetworkSourceSelection.payloadHash(bytes).equals(meta.optString("payloadHash")))return false;
    if(meta.has("role")&&!role.equals(meta.optString("role")))return false;
    if(!id.isEmpty()&&(!id.equals(meta.optString("sourceId"))||!role.equals(meta.optString("role"))||!url.equals(meta.optString("sourceUrl"))||!meta.has("payloadHash")||!meta.has("addressRevision")||meta.optLong("addressRevision")<1||meta.optLong("addressRevision")!=s.optLong(prefix+"SubscriptionAddressRevision")||!NetworkSourceSelection.snapshotGeneration(role,id,meta.optLong("addressRevision"),bytes).equals(meta.optString("cacheGeneration"))))return false;
    return entry||!id.isEmpty()&&meta.has("payloadHash");
  }
  /** Actual core providers must still be the same frozen bytes as authority.
   * Called only during real verification/proof publication, never by sharing. */
  boolean authoritySourcesCurrent(){try{
    if(settings==null)return false;byte[] entry=secrets.get("subscription");if(!sourceCacheMatches(settings,NetworkCatalog.ENTRY,sourceMeta("subscription-meta"),entry))return false;
    try(InputStream in=new FileInputStream(new File(root,"subscription.yaml"))){if(!Arrays.equals(entry,J.read(in,16*1024*1024)))return false;}
    if(subscribedExit(settings)){byte[] exit=secrets.get("exit-subscription");if(!sourceCacheMatches(settings,NetworkCatalog.EXIT,sourceMeta("exit-subscription-meta"),exit))return false;try(InputStream in=new FileInputStream(new File(root,"exit-subscription.yaml"))){if(!Arrays.equals(exit,J.read(in,16*1024*1024)))return false;}}
    return true;
  }catch(Exception unavailable){return false;}}
  JSONObject sourceMeta(String slot)throws Exception{byte[] bytes=secrets.get(slot);return bytes==null?new JSONObject():J.parse(new String(bytes,StandardCharsets.UTF_8));}
  void prepareExitSnapshot()throws Exception{
    File file=new File(root,"exit-subscription.yaml");if(!subscribedExit(settings)){if(file.exists()&&!file.delete())throw new IOException("旧出口缓存无法清理");return;}
    ConfigurationSources frozen=configurationSources.get();byte[] bytes=frozen==null?secrets.get("exit-subscription"):frozen.bytes("exit-subscription");JSONObject meta=frozen==null?sourceMeta("exit-subscription-meta"):EnvironmentSpecRepository.strictObject(frozen.bytes("exit-subscription-meta"));if(!sourceCacheMatches(settings,NetworkCatalog.EXIT,meta,bytes))throw new IOException("固定出口缓存与所选订阅不一致，请重新保存网络");
    try(FileOutputStream out=new FileOutputStream(file)){out.write(bytes);}
  }
  void bindDiagnostics(){if(Looper.myLooper()!=Looper.getMainLooper())NetworkDiagnosticStore.bind(diagnostics,context);}
  void note(NetworkDiagnostics.Event event,NetworkDiagnostics.Reason reason,NetworkDiagnostics.Stage stage,long value){diagnostics.record(event,transport==null?coreGeneration:transport.state.optString("generation",NetworkDiagnostics.UNKNOWN),reason,stage,value);}
  void report(String text){message=text;routeChanged();WindowNetworkState.save(context,this);}
  String proxy(){return "http://127.0.0.1:"+proxyPort;}
  static int freePort()throws Exception{try(ServerSocket s=new ServerSocket(0,0,InetAddress.getByName("127.0.0.1"))){return s.getLocalPort();}}
  boolean coreAlive(){return transport!=null?transport.alive():process!=null&&process.isAlive();}
  void transportChanged(JSONObject state){routeChanged();if(!state.optBoolean("alive")){verifiedRoute=null;admission=NetworkHealthPolicy.Admission.BLOCKED;if(ready){ready=false;cancelMaintenance();report("独立网络服务暂时退出，请重新连接");}}}
  static class ExitMismatch extends IOException{ExitMismatch(){super("出口 IP 与保存记录不一致，连接已停止；请检查固定出口设置");}}
  static final class ExitCheckUnavailable extends IOException {
    final String reason;
    ExitCheckUnavailable(String reason,Throwable cause){super("出口核验服务暂时不可用，请稍后再试",cause);this.reason=reason;}
  }
  void invalidateVerifiedRoute(){verifiedRoute=null;admission=NetworkHealthPolicy.Admission.BLOCKED;routeSerial++;exitCheckFailures=0;nextExitCheckAt=0;failures=0;healthStatus="unknown";healthTargetCode=0;healthObservedAt=0;routeChanged();}
  /** Nonblocking read for UI/fast admission; worker retention checks fresh IPC state. */
  NetworkHealthPolicy.Admission connectionAdmission(){ExitRouteReceipt receipt=verifiedRoute;return ready&&!recoveryBlocked&&receipt!=null&&receipt.matches(this,transport==null?null:transport.state)?admission:NetworkHealthPolicy.Admission.BLOCKED;}
  ExitRouteReceipt exitRouteReceipt()throws Exception{JSONObject state=transport==null?null:transport.call("snapshot","");ExitRouteReceipt receipt=new ExitRouteReceipt(this,state);if(!receipt.matches(this,state))throw new IOException("内置网络实例已变化，请重新连接");return receipt;}
  /** Worker-only: fresh service state prevents stale IPC liveness retaining a dead core. */
  boolean verifiedRouteCurrent(){ExitRouteReceipt receipt=verifiedRoute;if(!ready||recoveryBlocked||receipt==null)return false;try{JSONObject state=transport==null?null:transport.call("snapshot","");return verifiedRoute==receipt&&ready&&receipt.matches(this,state);}catch(Exception unavailable){return false;}}
  boolean cancelledVerifiedRouteCurrent(){
    // NetworkWork's cancellation interrupts this worker. It already owns the
    // cancelled flag; clear that interrupt before checking actual service life.
    Thread.interrupted();return verifiedRouteCurrent();
  }
  static long exitRetryDelayMs(int failures){return failures<=3?60000L<<(Math.max(1,failures)-1):15*60000L;}
  boolean retainVerifiedRoute(Exception failure){
    boolean detectorUnavailable=failure instanceof ExitCheckUnavailable;
    NetworkHealthPolicy.Admission result=NetworkHealthPolicy.afterFailure(detectorUnavailable,detectorUnavailable&&verifiedRouteCurrent());
    if(!result.usable())return false;admission=result;note(NetworkDiagnostics.Event.FAILURE,NetworkDiagnostics.Reason.DETECTOR_UNAVAILABLE,NetworkDiagnostics.Stage.VERIFY,exitCheckFailures+1);
    exitCheckFailures=Math.min(4,exitCheckFailures+1);nextExitCheckAt=android.os.SystemClock.elapsedRealtime()+exitRetryDelayMs(exitCheckFailures);
    report("出口核验暂不可用 · 已核验的原线路保持连接");return true;
  }
  void start(Callback callback){startOperation(callback,0);}
  void restart(Callback callback){startOperation(callback,2);}
  void recover(Callback callback){if(recoveryBlocked){main.post(()->callback.done(false,message));return;}startOperation(callback,1);}
  void recoverOutcome(RecoveryCallback callback){recover(new RecoveryAdapter(callback));}
  /** Main-thread read: the worker already revalidated this exact outcome using fresh IPC. */
  boolean retainedOutcomeCurrent(RecoveryOutcome outcome){
    ExitRouteReceipt receipt=outcome==null?null:outcome.receipt;
    return outcome!=null&&outcome.state==RecoveryState.RETAINED&&receipt!=null&&receipt==verifiedRoute&&ready&&!recoveryBlocked&&admission.usable()&&receipt.matches(this,transport==null?null:transport.state);
  }
  synchronized void startOperation(Callback callback,int mode){
    if(activeConfiguration!=null){main.post(()->callback.done(false,"网络设置正在应用"));return;}
    if(mode==0&&connectionAdmission().usable()&&coreAlive()){main.post(()->callback.done(true,message));return;}
    if(ChromiumRouteLease.held()){main.post(()->callback.done(false,ChromiumRouteLease.REASON));return;}
    startWaiters.add(callback);
    if(starting){if(mode==2)restartQueued=true;return;}
    ChromiumRouteLease.Handle change=ChromiumRouteLease.tryChange();
    if(change==null){startWaiters.remove(callback);main.post(()->callback.done(false,ChromiumRouteLease.REASON));return;}
    boolean blockedBefore=recoveryBlocked;
    if(mode==2)recoveryBlocked=false;
    starting=true;
    routeChanged();
    cancelMaintenance();
    try{
      worker.execute(()->{
        try{
          // All merged restarts belong to this admitted batch. Keep its barrier
          // until the final result; another queued worker must not lose ownership.
          int nextMode=mode;
          while(runStartOperation(nextMode))nextMode=2;
        }finally{change.close();}
      });
    }catch(RejectedExecutionException retired){
      // Retire the rejected batch before closing the handle: a lease listener
      // may synchronously start another operation when the barrier is released.
      starting=false;
      restartQueued=false;
      recoveryBlocked=blockedBefore;
      List<Callback> rejected=new ArrayList<>(startWaiters);
      startWaiters.clear();
      main.post(()->{for(Callback waiter:rejected)waiter.done(false,"暂时无法启动网络，请重新打开当前环境");});
      change.close();
    }
  }
  /** Returns true only when this batch has another merged restart to run. */
  boolean runStartOperation(int mode){
    bindDiagnostics();
    if(mode!=0)note(NetworkDiagnostics.Event.RECONNECT_ATTEMPT,NetworkDiagnostics.Reason.REQUESTED,NetworkDiagnostics.Stage.RECOVER,++reconnectAttempts);
    boolean ok=false,retainedResult=false;
    try{
      if(mode==1&&recoveryBlocked)throw new ExitMismatch();
      if(mode==1&&ready&&coreAlive()&&configurationMatches()){
        report("正在检查代理链与固定出口…");
        if(verifiedRouteCurrent()){recoverExistingRoute();ok=true;}
        else{try{verifyExit();ok=true;}catch(ExitMismatch|ExitCheckUnavailable e){throw e;}catch(Exception transientFailure){ok=false;}}
        if(ok)report("手机独立网络已连接 · "+display(currentEntry));
      }
      if(!ok&&mode!=2)ok=adoptTransport();
      if(!ok){stopNow(NetworkDiagnostics.Reason.REPLACE);startNow();ok=true;}
    }catch(Exception e){
      // Retention is useful admission evidence, but is not a completed recovery.
      boolean retained=retainedFailure(e)||retainVerifiedRoute(e);retainedResult=retained;ok=false;
      if(!retained&&!(e instanceof RouteTransactionFailure)&&!(e instanceof StartupRouteFailure)){note(NetworkDiagnostics.Event.FAILURE,e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.START_FAILED,NetworkDiagnostics.Stage.RECOVER,mode);stopNow(e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.START_FAILED);if(e instanceof ExitMismatch)recoveryBlocked=true;report(e instanceof IOException&&e.getMessage()!=null?e.getMessage():"应用网络连接失败，请检查节点与固定出口");}
    }
    final boolean success=ok;
    final String detail=message;
    final ExitRouteReceipt kept=retainedResult&&verifiedRouteCurrent()?verifiedRoute:null;
    final RecoveryOutcome outcome=new RecoveryOutcome(ok?RecoveryState.RECOVERED:kept!=null?RecoveryState.RETAINED:RecoveryState.FAILED,detail,kept);
    final List<Callback> callbacks;
    synchronized(this){
      if(restartQueued){restartQueued=false;return true;}
      starting=false;
      callbacks=new ArrayList<>(startWaiters);
      startWaiters.clear();
    }
    if(success){NetworkCoreApplication.observeRunning(this);refreshLatency(true);}
    main.post(()->{for(Callback cb:callbacks)if(cb instanceof RecoveryAdapter)((RecoveryAdapter)cb).complete(outcome);else cb.done(success,detail);});
    return false;
  }
  /** A detector's retry timer never suppresses current-chain reachability checks. */
  void recoverExistingRoute()throws Exception{
    if(routeBusy())throw retained("正在回复或处理附件，原线路继续保持；尚未完成重连");
    ProbeResult sample=probeMeasured("FixedExit",currentEntry);
    if(!probeCurrent(sample)||!verifiedRouteCurrent())throw new IOException("网络实例已变化，请重新连接");
    if(sample.delay<0&&secondaryHealth(sample)==NetworkHealthPolicy.TargetEvidence.TRANSPORT_UNAVAILABLE){
      if(routeBusy())throw retained("当前操作继续使用原线路；尚未完成重连");
      if(settings!=null&&"manual".equals(settings.optString("entryMode")))throw new IOException("指定入口与目标网站连接失败，请重连或编辑网络");
      recoverFirstVerifiedRoute(currentEntry);return;
    }
    if(exitCheckFailures>0&&android.os.SystemClock.elapsedRealtime()<nextExitCheckAt)
      throw retained("出口核验正在等待重试，原线路保持；尚未完成重连");
    verifyExit();
  }
  static final class RouteTransactionFailure extends IOException {
    RouteTransactionFailure(){this("原入口重新核验未完成，当前窗口连接已暂停",null);}
    RouteTransactionFailure(String message,Throwable cause){super(message,cause);}
  }
  static final class RetainedRouteFailure extends IOException {final ExitRouteReceipt receipt;RetainedRouteFailure(String text,ExitRouteReceipt receipt){super(text);this.receipt=receipt;}}
  RetainedRouteFailure retained(String text){report(text);return new RetainedRouteFailure(text,verifiedRoute);}
  boolean retainedFailure(Exception failure){return failure instanceof RetainedRouteFailure&&((RetainedRouteFailure)failure).receipt!=null&&verifiedRoute==((RetainedRouteFailure)failure).receipt&&verifiedRouteCurrent();}
  static String transportFingerprint(JSONObject s){List<String> pool=EntrySelection.strings(s.optJSONArray("entryPool"));Collections.sort(pool);JSONObject route=J.obj("subscription",s.optString("subscriptionUrl"),"host",s.optString("exitHost"),"port",s.optInt("exitPort"),"user",s.optString("exitUser"),"password",s.optString("exitPassword"),"mode",s.optString("entryMode"),"pool",new JSONArray(pool),"entry",s.optString("entry"));if(s.has("entrySubscriptionId")||subscribedExit(s)||entryOnlyExit(s)){for(String key:new String[]{"entrySubscriptionId","entrySubscriptionAddressRevision","entryNodeKey","exitSource","exitSubscriptionId","exitSubscriptionUrl","exitSubscriptionAddressRevision","exitNodeKey","exitNodeName"})NetworkCatalog.put(route,key,s.opt(key));List<String> keys=NetworkSourceSelection.keys(s.optJSONArray("entryPoolKeys"));Collections.sort(keys);NetworkCatalog.put(route,"entryPoolKeys",new JSONArray(keys));JSONObject refs=s.optJSONObject("entryPoolNodeKeys"),ordered=new JSONObject();for(String name:pool)if(refs!=null)NetworkCatalog.put(ordered,name,refs.optString(name));NetworkCatalog.put(route,"entryPoolNodeKeys",ordered);}return hash(route.toString());}
  boolean adoptTransport()throws Exception{
    bindDiagnostics();if(transport==null)return false;JSONObject state=transport.call("snapshot","");JSONObject value=secrets.settings();
    if(!state.optBoolean("alive")||!transportFingerprint(value).equals(state.optString("configuration")))return false;JSONObject meta=J.parse(new String(new android.util.AtomicFile(new File(root,"transport.json")).readFully(),StandardCharsets.UTF_8));if(!meta.optBoolean("ready"))return false;
    invalidateVerifiedRoute();validate(value);settings=value;JSONObject config=J.parse(new String(java.nio.file.Files.readAllBytes(new File(root,"config.json").toPath()),StandardCharsets.UTF_8));
    token=config.optString("secret");controllerPort=state.optInt("controllerPort");proxyPort=state.optInt("proxyPort");webProbePort=state.optInt("webProbePort");
    if(token.isEmpty()||controllerPort<=0||proxyPort<=0)return false;
    fingerprint=exitIdentity(settings);
    String scope=fingerprint+":"+hash(settings.optString("subscriptionUrl"));quality.configure(MEASUREMENT_PROFILE+":"+scope);websiteQuality.configure("chatgpt-head-v1:"+scope);dns.configure(scope);activeDns=dns.primary(System.currentTimeMillis());
    JSONArray restoredNodes=readProvider();validateEntryIdentities(restoredNodes);if(subscribedExit(settings))validateExitProvider("ExitSource","FixedExit");List<String> provider=providerNames(restoredNodes);EntrySelection.validate(settings,provider);names=EntrySelection.strings(meta.optJSONArray("names"));if(names.isEmpty()||!provider.containsAll(names))return false;totalEntries=names.size();
    JSONObject selected=api("GET","/proxies/EntryChoice",null,3000);currentEntry=selected.optString("now");List<String> configured=EntrySelection.strings(selected.optJSONArray("all"));if(!configured.isEmpty())names.retainAll(configured);activeDns=config.getJSONObject("dns").getJSONArray("nameserver").getString(0).replace("#FixedExit","");if(!names.contains(currentEntry))return false;
    report(entryOnlyExit(settings)?"正在恢复独立网络连接并核实出口…":"正在恢复独立网络连接并核实固定出口…");verifyExit();ready=true;recoveryBlocked=false;startupPath="service-adopted";return true;
  }
  void startNow()throws Exception{
    bindDiagnostics();clearReadyState();long startupBegan=android.os.SystemClock.elapsedRealtime();startupBeganAt=startupBegan;startupDuration=coreDuration=providerDuration=0;startupPath="";optimizationRounds=0;optimizationFailures=0;nextOptimizationAt=0;
    LaunchOwnership launch=new LaunchOwnership();try{
    ConfigurationSources frozen=configurationSources.get();settings=frozen==null?secrets.settings():EnvironmentSpecRepository.strictObject(frozen.bytes("network"));validate(settings);if(transport==null)cleanupOwnedPid();token=UUID.randomUUID().toString()+UUID.randomUUID();controllerPort=freePort();proxyPort=freePort();webProbePort=freePort();
    fingerprint=exitIdentity(settings);
    String scope=fingerprint+":"+hash(settings.optString("subscriptionUrl"));quality.configure(MEASUREMENT_PROFILE+":"+scope);websiteQuality.configure("chatgpt-head-v1:"+scope);dns.configure(scope);activeDns=dns.primary(System.currentTimeMillis());byte[] cached=frozen==null?secrets.get("subscription"):frozen.bytes("subscription");JSONObject meta=frozen==null?J.parse(new String(Optional.ofNullable(secrets.get("subscription-meta")).orElse(new byte[0]),StandardCharsets.UTF_8)):EnvironmentSpecRepository.strictObject(frozen.bytes("subscription-meta"));
    boolean fromCache=sourceCacheMatches(settings,NetworkCatalog.ENTRY,meta,cached);startupCached=fromCache;
    if((frozen!=null||!settings.optString("entrySubscriptionId").isEmpty())&&!fromCache)throw new IOException("入口缓存与所选订阅不一致，请重新保存网络");prepareExitSnapshot();
    byte[] initialPayload=cached;
    if(!fromCache){
      report("正在下载订阅并启动手机独立网络…");
      initialPayload=SubscriptionFetchPolicy.fetch(settings.optString("subscriptionUrl"));
    }
    try(FileOutputStream out=new FileOutputStream(new File(root,"subscription.yaml"))){out.write(initialPayload);}
    J.write(new File(root,"config.json"),config(true,false).toString().replace("\\/","/"));
    if(fromCache)report("正在从加密缓存启动手机独立网络…");
    launchCore(launch);
    coreDuration=android.os.SystemClock.elapsedRealtime()-startupBegan;long providerBegan=android.os.SystemClock.elapsedRealtime();
    JSONArray nodes=readProvider(true);names=new ArrayList<>(providerNames(nodes));
    long updated=fromCache?meta.optLong("updatedAt"):System.currentTimeMillis();
    validateEntryIdentities(nodes);if(subscribedExit(settings))validateExitProvider("ExitSource","FixedExit");
    publishStartupSource(new File(root,"subscription.yaml"),fromCache,cached,meta,updated,nodes);
    EntrySelection.validate(settings,names);names=EntrySelection.allowed(settings,names);if(lowLatency())names=rankedRoutes();
    String remembered=context.getSharedPreferences("chat",0).getString("lastGoodEntry","");if(names.remove(remembered))names.add(0,remembered);totalEntries=names.size();if(names.isEmpty())throw new IOException("订阅未读到可用节点；请确认它是 Clash / Mihomo 格式");if(names.size()>64&&!lowLatency())names=new ArrayList<>(names.subList(0,64));
    J.write(new File(root,"config.json"),config(false,false).toString().replace("\\/","/"));api("PUT","/configs?force=true",J.obj("path",new File(root,"config.json").getAbsolutePath()),5000);
    providerDuration=android.os.SystemClock.elapsedRealtime()-providerBegan;StartupRoute bootstrap=startupRoute(launch.core);
    chooseStartupRoute(bootstrap);JSONObject admitted=startupState(bootstrap,false);if(verifiedRoute==null||!verifiedRoute.matches(this,admitted))throw new IOException("启动线路核验回执已变化");writeTransportMetadata(true);ready=true;recoveryBlocked=false;failures=0;startupDuration=android.os.SystemClock.elapsedRealtime()-startupBegan;report("手机独立网络已连接 · "+display(currentEntry));}
    catch(Exception failure){abortStartup(launch.core,failure);}

  }

  /** Bound apply consumes frozen authoritative sources and writes runtime files
   * only. Ordinary startup may refresh its existing cached presentation. */
  void publishStartupSource(File provider,boolean fromCache,byte[] cached,JSONObject meta,long updated,JSONArray nodes)throws Exception{
    ConfigurationSources frozen=configurationSources.get();
    if(provider.exists())try(FileInputStream in=new FileInputStream(provider)){
      byte[] raw=J.read(in,16*1024*1024);if(fromCache&&!Arrays.equals(raw,cached))throw new IOException("入口缓存已变化，请重新保存网络");
      if(frozen==null){secrets.put("subscription",raw);NetworkCatalog.put(meta,"urlHash",hash(settings.optString("subscriptionUrl")));NetworkCatalog.put(meta,"updatedAt",updated);NetworkCatalog.put(meta,"payloadHash",NetworkSourceSelection.payloadHash(raw));secrets.put("subscription-meta",meta.toString().getBytes(StandardCharsets.UTF_8));}
    }
    if(frozen==null){JSONObject ui=J.parse(meta.toString());NetworkCatalog.put(ui,"nodes",new JSONArray(names));NetworkCatalog.put(ui,"nodeDetails",safeNodeDetails(nodes));secrets.put("subscription-ui",ui.toString().getBytes(StandardCharsets.UTF_8));}
  }

  // A successful HTTPS exit check already proves that the entire selected chain works.
  // Keep the persisted exit-IP gate, and avoid probing every entry before trying it.
  void chooseStartupRoute()throws Exception{chooseStartupRoute(null);}
  void chooseStartupRoute(StartupRoute bootstrap)throws Exception{
    results=new JSONArray();String remembered=context.getSharedPreferences("chat",0).getString("lastGoodEntry","");
    if(names.contains(remembered)){
      report("正在恢复上次可用入口并核实固定出口…");
      try{selectVerifiedRoute(remembered,false,bootstrap);startupPath="remembered";lastScan=System.currentTimeMillis();return;}
      catch(StartupRouteFailure stale){throw stale;}
      catch(ExitMismatch mismatch){throw mismatch;}
      catch(ExitCheckUnavailable unavailable){throw unavailable;}
      catch(Exception unavailable){quality.record(remembered,-1,System.currentTimeMillis());}
    }
    firstVerifiedRoute(remembered,bootstrap);
  }
  static final class RouteProbe{final String name;final int delay;final ProbeResult sample;RouteProbe(String n,int d){name=n;delay=d;sample=null;}RouteProbe(String n,ProbeResult result){name=n;delay=result.delay;sample=result;}}
  RouteProbe startupProbe(String name,int index,String epoch){
    return startupProbe(name,index,epoch,null);
  }
  RouteProbe startupProbe(String name,int index,String epoch,RecoveryRoute recovery){
    if(!epoch.equals(token)||Thread.currentThread().isInterrupted())return new RouteProbe(name,-1);
    try{api("PUT","/proxies/ProbeEntry"+index,J.obj("name",name),3000);if(!epoch.equals(token)||Thread.currentThread().isInterrupted())return new RouteProbe(name,-1);return new RouteProbe(name,probeMeasured("ProbeExit"+index,name,recovery));}catch(Exception unavailable){return new RouteProbe(name,-1);}
  }
  void firstVerifiedRoute(String rejected)throws Exception{firstVerifiedRoute(rejected,null);}
  void firstVerifiedRoute(String rejected,StartupRoute bootstrap)throws Exception{
    firstVerifiedRoute(rejected,bootstrap,null);
  }
  void firstVerifiedRoute(String rejected,StartupRoute bootstrap,RecoveryRoute recovery)throws Exception{
    report(entryOnlyExit(settings)?"正在寻找可用入口并核实出口…":"正在寻找可用入口并核实固定出口…");
    final List<String> candidates=new ArrayList<>(names);final String epoch=token;
    // Startup normally has no parent maintenance scope. Own every candidate's
    // controller socket until the search ends, including successful searches.
    final NetworkWork parent=maintenance.get(),search=new NetworkWork(true);search.owner=null;
    CompletionService<RouteProbe> completed=new ExecutorCompletionService<>(probes);List<Future<RouteProbe>> active=new ArrayList<>();
    JSONArray measured=new JSONArray();int next=0,running=0;long deadline=recovery==null?android.os.SystemClock.elapsedRealtime()+startupSearchBudgetMs():recovery.deadline;
    try{
      while(next<candidates.size()||running>0){maintenanceCheck();
        while(running<4&&next<candidates.size()){
          final int index=next++;final String name=candidates.get(index);if(name.equals(rejected))continue;
          Future<RouteProbe> task=completed.submit(()->{maintenance.set(search);try{return startupProbe(name,index,epoch,recovery);}finally{maintenance.remove();}});
          active.add(task);search.add(task);if(parent!=null)parent.add(task);running++;
        }
        if(running==0)break;
        long remaining=deadline-android.os.SystemClock.elapsedRealtime();Future<RouteProbe> finished=remaining>0?completed.poll(remaining,TimeUnit.MILLISECONDS):null;
        if(finished==null)throw new IOException("入口检查超时，请重试；不会改为直连");
        active.remove(finished);RouteProbe r=finished.get();running--;maintenanceCheck();
        if(!epoch.equals(token))throw new IOException("网络连接已改变，请重试");
        if(recovery!=null&&r.sample!=null&&(r.sample.recovery!=recovery||!probeCurrent(r.sample)))throw new RouteTransactionFailure("候选探测的恢复实例已变化，当前窗口连接已暂停",null);
        long now=System.currentTimeMillis();if(r.sample!=null)recordProbe(r.sample,now);else quality.record(r.name,r.delay,now,"unknown",new JSONObject());measured.put(J.obj("name",display(r.name),"internalName",r.name,"delay",r.delay,"probe",r.sample==null?new JSONObject():r.sample.publicSummary()));results=measured;
        if(r.delay<=0)continue;
        try{selectVerifiedRoute(r.name,false,bootstrap,recovery);startupPath="first-verified";lastScan=System.currentTimeMillis();return;}
        catch(StartupRouteFailure stale){throw stale;}
        catch(RouteTransactionFailure failed){throw failed;}
        catch(RetainedRouteFailure restored){throw restored;}
        catch(ExitMismatch mismatch){throw mismatch;}
        catch(ExitCheckUnavailable unavailable){throw unavailable;}
        catch(Exception unavailable){
          if(recovery!=null){
            recoveryState(recovery);
            if(!ordinaryRecoveryFailure(unavailable)||!r.name.equals(currentEntry)||verifiedRoute!=null)throw new RouteTransactionFailure("候选入口状态未得到确认，当前窗口连接已暂停",unavailable);
          }
          quality.record(r.name,-1,System.currentTimeMillis());
        }
      }
      throw new IOException("全部入口的完整代理链均不可用；不会改为直连");
    }finally{search.cancel(closers);search.finish();}
  }
  long startupSearchBudgetMs(){return 45000;}
  void writeTransportMetadata(boolean active)throws IOException{
    if(transport==null)return;android.util.AtomicFile file=new android.util.AtomicFile(new File(root,"transport.json"));FileOutputStream out=file.startWrite();try{out.write(J.obj("proxyPort",proxyPort,"webProbePort",webProbePort,"ready",active,"names",new JSONArray(names)).toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);}catch(Exception e){file.failWrite(out);throw new IOException("网络运行状态未能保存",e);}
  }
  static final class LaunchOwnership {ExitRouteReceipt core;}
  void launchCore()throws Exception{launchCore(null);}
  void launchCore(LaunchOwnership ownership)throws Exception{
    bindDiagnostics();coreGeneration=UUID.randomUUID().toString();coreStopReason=new java.util.concurrent.atomic.AtomicReference<>(NetworkDiagnostics.Reason.UNKNOWN);diagnostics.record(NetworkDiagnostics.Event.CORE_START,transport==null?coreGeneration:NetworkDiagnostics.UNKNOWN,NetworkDiagnostics.Reason.UNKNOWN,NetworkDiagnostics.Stage.START,0);
    File binary=new File(context.getApplicationInfo().nativeLibraryDir,"libmihomo.so");if(!binary.isFile())throw new IOException("该手机架构没有可用的内置网络内核");
    if(transport!=null){writeTransportMetadata(false);ConfigurationSources frozen=configurationSources.get();if(frozen!=null){frozen.binding.requireCurrent(context);if(!frozen.unchanged(secrets))throw new IOException("保存的来源快照已变化");}JSONObject launched=frozen==null?transport.call("launch",transportFingerprint(settings)):transport.callBound("launch",transportFingerprint(settings),NetworkDiagnostics.Reason.REPLACE,frozen.previousGeneration,frozen.binding.identity);if(ownership!=null&&launched!=null)ownership.core=new ExitRouteReceipt(this,launched);}
    else{
    process=new ProcessBuilder("/system/bin/sh","-c","umask 077; echo $$ > \"$1/core.pid\"; exec \"$2\" -d \"$1\" -f \"$1/config.json\"","pocket-core",root.getAbsolutePath(),binary.getAbsolutePath()).redirectErrorStream(true).start();
    if(ownership!=null)ownership.core=new ExitRouteReceipt(this,null);
    final java.lang.Process owned=process;final String lifetime=coreGeneration;final java.util.concurrent.atomic.AtomicReference<NetworkDiagnostics.Reason> stopReason=coreStopReason;
    new Thread(()->{try(NetworkDiagnostics.Output output=diagnostics.output(lifetime);InputStream in=owned.getInputStream()){byte[] b=new byte[4096];int count;while((count=in.read(b))>=0)output.add(count);}catch(Exception unavailable){diagnostics.record(NetworkDiagnostics.Event.FAILURE,lifetime,NetworkDiagnostics.Reason.CONTROL_UNAVAILABLE,NetworkDiagnostics.Stage.OUTPUT,0);}},"core-output-count").start();
    new Thread(()->{try{int code=owned.waitFor();diagnostics.record(NetworkDiagnostics.Event.CORE_EXIT,lifetime,stopReason.get(),NetworkDiagnostics.Stage.CORE,code);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}},"core-exit-diagnostics").start();
    }
    long deadline=System.currentTimeMillis()+20000;for(int i=0;i<100;i++){if(System.currentTimeMillis()>deadline)throw new IOException("内置代理启动超时");if(!coreAlive())throw new IOException("安卓代理内核启动后退出");try{api("GET","/version",null,2000);if(transport!=null)transport.call("ready","");note(NetworkDiagnostics.Event.CORE_STARTED,NetworkDiagnostics.Reason.UNKNOWN,NetworkDiagnostics.Stage.START,0);return;}catch(Exception e){Thread.sleep(150);}}throw new IOException("内置代理控制服务未就绪");
  }
  JSONArray readProvider()throws Exception{return readProvider(false);}
  JSONArray readProvider(boolean localFile)throws Exception{
    long deadline=System.currentTimeMillis()+(localFile?12000:35000);
    boolean probed=false;
    for(int i=0;i<60&&System.currentTimeMillis()<deadline;i++){
      if(!coreAlive())throw new IOException("订阅解析进程已退出");
      try{
        JSONArray nodes=api("GET","/providers/proxies/Subscription",null,3000).optJSONArray("proxies");
        if(nodes!=null&&nodes.length()>0)return nodes;
        if(localFile&&!probed&&i>=4){
          probed=true;
          String reason=probeProviderFailure();
          if(!reason.isEmpty())throw new IOException(reason);
          nodes=api("GET","/providers/proxies/Subscription",null,3000).optJSONArray("proxies");
          if(nodes!=null&&nodes.length()>0)return nodes;
        }
      }catch(IOException known){
        if(probed)throw known;
      }catch(Exception ignored){}
      Thread.sleep(localFile?250:500);
    }
    throw new IOException("订阅未读到可用节点，请检查订阅格式或网络");
  }
  String probeProviderFailure(){
    HttpURLConnection c=null;
    try{
      maintenanceCheck();
      c=(HttpURLConnection)new URL("http://127.0.0.1:"+controllerPort+"/providers/proxies/Subscription").openConnection(Proxy.NO_PROXY);
      track(c);
      c.setRequestMethod("PUT");c.setConnectTimeout(3000);c.setReadTimeout(8000);c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Authorization","Bearer "+token);
      int code=c.getResponseCode();
      if(code>=200&&code<300)return "";
      String raw="";
      try(InputStream err=c.getErrorStream()){if(err!=null)raw=J.text(err,16*1024);}catch(Exception ignored){}
      String msg="";
      if(!raw.isEmpty()){try{msg=J.parse(raw).optString("message","");}catch(Exception ignored){msg=raw;}}
      return SubscriptionFetchPolicy.classifyProviderError(msg);
    }catch(Exception ignored){
      return "";
    }finally{
      if(c!=null){untrack(c);c.disconnect();}
    }
  }
  private static final java.util.regex.Pattern NODE_DIGEST = java.util.regex.Pattern.compile("[0-9a-f]{64}");
  static List<String> providerNames(JSONArray nodes){
    Set<String> unique = new LinkedHashSet<>();
    for(int i=0;i<nodes.length();i++){
      JSONObject node=nodes.optJSONObject(i);
      if(node==null)continue;
      String name=node.optString("name");
      if(name.startsWith("Entry|"))unique.add(name);
    }
    return new ArrayList<>(unique);
  }

  static JSONArray safeNodeDetails(JSONArray nodes){
    JSONArray out=new JSONArray();
    for(int i=0;i<nodes.length();i++){
      JSONObject node=nodes.optJSONObject(i);
      if(node==null||node.optInt("configFingerprintVersion")!=1)continue;
      String digest=node.optString("configFingerprint");
      if(NODE_DIGEST.matcher(digest).matches()){
        out.put(J.obj("name",node.optString("name"),"type",node.optString("type"),
            "configFingerprint",digest,"configFingerprintVersion",1));
      }
    }
    return out;
  }
  void validateEntryIdentities(JSONArray nodes)throws Exception{validateEntryIdentities(settings,nodes);}
  static void validateEntryIdentities(JSONObject settings,JSONArray nodes)throws Exception{
    Map<String,String> actual=new HashMap<>();for(int i=0;i<nodes.length();i++){JSONObject node=nodes.optJSONObject(i);if(node!=null)actual.put(node.optString("name"),node.optString("configFingerprint"));}
    String chosen=settings.optString("entry"),key=settings.optString("entryNodeKey");if(!key.isEmpty()&&!key.equals(actual.get(chosen)))throw new IOException("当前入口与保存的节点不同，请重新选择");
    JSONObject refs=settings.optJSONObject("entryPoolNodeKeys");List<String> keys=NetworkSourceSelection.keys(settings.optJSONArray("entryPoolKeys"));if(settings.has("entryPoolKeys"))for(String name:EntrySelection.strings(settings.optJSONArray("entryPool"))){String expected=refs==null?actual.get(name):refs.optString(name);if(expected==null||expected.isEmpty()||!keys.contains(expected)||!expected.equals(actual.get(name)))throw new IOException("入口池与保存的节点不同，请重新选择");}
  }
  static void validateSnapshotSelection(JSONObject settings,String role,JSONObject ui)throws Exception{JSONArray nodes=ui.optJSONArray("nodeDetails");if(nodes==null)throw new IOException("订阅快照缺少节点信息，请重新保存网络");if(NetworkCatalog.ENTRY.equals(role)){validateEntryIdentities(settings,nodes);return;}for(int i=0;i<nodes.length();i++){JSONObject node=nodes.optJSONObject(i);if(node!=null&&settings.optString("exitNodeName").equals(node.optString("name"))&&settings.optString("exitNodeKey").equals(node.optString("configFingerprint"))&&"socks5".equalsIgnoreCase(node.optString("type")))return;}throw new IOException("固定出口快照与所选节点不一致，请重新保存网络");}
  void validateExitProvider(String provider,String expectedName)throws Exception{JSONArray nodes=api("GET","/providers/proxies/"+provider,null,3000).optJSONArray("proxies");if(nodes==null||nodes.length()!=1)throw new IOException("固定出口不是唯一节点，请重新选择");JSONObject node=nodes.getJSONObject(0);if(!expectedName.equals(node.optString("name"))||!"socks5".equalsIgnoreCase(node.optString("type"))||!settings.optString("exitNodeKey").equals(node.optString("configFingerprint")))throw new IOException("固定出口已变化，请重新选择");}
  interface PreviewCallback{void done(boolean ok,String message,JSONArray names,byte[] provider);}
  interface SourcePreviewCallback{void done(boolean ok,String message,JSONArray names,JSONArray nodeDetails,byte[] provider);}
  static void previewSubscription(Context c,String url,byte[] cache,PreviewCallback callback){
    previewSubscription(c,NetworkCatalog.ENTRY,url,cache,(ok,message,names,details,provider)->callback.done(ok,message,names,provider));
  }
  static void previewSubscription(Context c,String role,String url,byte[] cache,SourcePreviewCallback callback){
    Handler main=new Handler(Looper.getMainLooper());
    SubscriptionTask.start("core",SubscriptionTask.REFRESH_MS,main::post,
        task->preview(task,c,role,url,cache),(result,error)->{
          if(result==null)callback.done(false,error,new JSONArray(),new JSONArray(),null);
          else callback.done(true,"",result.names,result.details,result.bytes);
        });
  }
  static final class Preview {
    final JSONArray names,details;
    final byte[] bytes;
    Preview(JSONArray names,JSONArray details,byte[] bytes){this.names=names;this.details=details;this.bytes=bytes;}
  }
  static Preview preview(SubscriptionTask task,Context c,String role,String url,byte[] cache)throws Exception{
    return preview(task,c,role,url,cache,null);
  }
  static Preview preview(SubscriptionTask task,Context c,String role,String url,byte[] cache,
                         java.util.function.IntConsumer previewCount)throws Exception{
    if(!NetworkCatalog.ENTRY.equals(role)&&!NetworkCatalog.EXIT.equals(role))
      throw new SubscriptionTask.Failure("[parse] 订阅类型无效");
    byte[] payload=cache;
    if(payload==null){
      task.stage("fetch");
      if(url!=null&&url.startsWith("pocketnet:"))throw new SubscriptionTask.Failure("[fetch] 本地分享缓存不可用，请重新导入");
      try{payload=SubscriptionFetchPolicy.fetch(url);}
      catch(SubscriptionFetchPolicy.FetchException failure){throw new SubscriptionTask.Failure("[fetch] "+failure.getMessage());}
    }
    if(payload.length==0||payload.length>SubscriptionFetchPolicy.MAX_BYTES)
      throw new SubscriptionTask.Failure("[parse] 订阅为空或超过 16 MB 大小限制");

    // Advisory, bounded preflight. Never derive saved nodes or route grants from this count.
    if(previewCount!=null && payload.length<=1024*1024 && PocketRustCore.isNativeActive()){
      task.stage("parse");
      JSONObject preview=PocketRustCore.parseSubscriptionPayload(new String(payload,StandardCharsets.UTF_8));
      task.check();
      if(preview!=null && preview.optInt("count")>0)previewCount.accept(preview.optInt("count"));
    }
    task.stage("core");
    File base=c.getNoBackupFilesDir();
    if(base==null)throw new SubscriptionTask.Failure("[core] 无法访问应用私有目录");
    File binary=new File(c.getApplicationInfo().nativeLibraryDir,"libmihomo.so");
    if(!binary.isFile())throw new SubscriptionTask.Failure("[core] 当前设备缺少可用的内置网络内核");
    File directory=new File(base,"subscription-preview-"+UUID.randomUUID());
    String prefix=NetworkCatalog.EXIT.equals(role)?"Exit|":"Entry|";
    // Execute the parser directly. No shell, PID file, shared route state or output pipe.
    ProcessBuilder command=new ProcessBuilder(binary.getAbsolutePath(),"-d",directory.getAbsolutePath(),
        "-f",new File(directory,"config.json").getAbsolutePath())
        .redirectErrorStream(true).redirectOutput(new File("/dev/null"));
    int port;
    try{port=freePort();}
    catch(IOException unavailable){throw new SubscriptionTask.Failure("[core] 无法分配本地控制端口，请稍后重试");}
    JSONArray parsed=new SubscriptionPreviewCore(task,directory,port).read(command,payload,prefix);

    task.stage("parse");
    JSONArray nodes=new JSONArray(),details=new JSONArray();
    Set<String> seen=new HashSet<>();
    for(int i=0;i<parsed.length();i++){
      task.check();
      JSONObject node=parsed.optJSONObject(i);
      if(node==null||!node.optString("name").startsWith(prefix))continue;
      String name=node.optString("name"),key=node.optString("configFingerprint");
      if(!key.matches("[0-9a-f]{64}")||node.optInt("configFingerprintVersion")!=1)
        throw new SubscriptionTask.Failure("[parse] 内核未能识别节点，请更新后重试");
      if(!seen.add(name))throw new SubscriptionTask.Failure("[parse] 订阅内有同名节点，请先整理订阅");
      nodes.put(name);
      details.put(J.obj("name",name,"type",node.optString("type"),"configFingerprint",key,"configFingerprintVersion",1));
    }
    if(nodes.length()==0)throw new SubscriptionTask.Failure(NetworkCatalog.EXIT.equals(role)
        ?"[parse] 订阅没有可读取的出口节点":"[parse] 订阅没有可选入口");
    return new Preview(nodes,NetworkShareCodec.candidates(payload,role,details),payload);
  }
  static void deletePreview(File directory){SubscriptionPreviewCore.delete(directory);}
  void configureProbeEntries()throws Exception{for(int i=0;i<names.size();i++)api("PUT","/proxies/ProbeEntry"+i,J.obj("name",names.get(i)),3000);}

  boolean configurationMatches(){try{ConfigurationSources frozen=configurationSources.get();if(frozen!=null){frozen.binding.requireCurrent(context);return settings!=null&&frozen.binding.configuration.equals(transportFingerprint(settings))&&frozen.unchanged(secrets);}return settings!=null&&transportFingerprint(settings).equals(transportFingerprint(secrets.settings()));}catch(Exception e){return false;}}
  synchronized void pauseBackgroundWhenBusy(){NetworkWork work=backgroundWork;if(work!=null&&!work.allowBusy&&routeBusy())cancelMaintenance();}
  synchronized void cancelMaintenance(){maintenanceGeneration++;lastMaintenanceAt=android.os.SystemClock.elapsedRealtime();NetworkWork work=backgroundWork;if(work!=null)work.cancel(closers);}
  synchronized NetworkWork beginMaintenance(long expected){return beginMaintenance(expected,false);}
  synchronized NetworkWork beginMaintenance(long expected,boolean allowBusy){if(starting||expected!=maintenanceGeneration)return null;NetworkWork work=new NetworkWork(allowBusy);backgroundWork=work;maintenance.set(work);return work;}
  void finishMaintenance(NetworkWork work){work.finish();maintenance.remove();synchronized(this){if(backgroundWork==work)backgroundWork=null;}Thread.interrupted();}
  void maintenanceCheck()throws InterruptedIOException{NetworkWork work=maintenance.get();if(work!=null){if(!work.allowBusy&&routeBusy())work.cancel(closers);work.check();}}
  boolean maintenanceCancelled(){NetworkWork work=maintenance.get();return work!=null&&work.cancelled;}
  void track(HttpURLConnection c)throws InterruptedIOException{NetworkWork work=maintenance.get();if(work!=null)work.add(c);}
  void untrack(HttpURLConnection c){NetworkWork work=maintenance.get();if(work!=null)work.remove(c);}
  boolean backgroundIdle(){return !ChromiumRouteLease.held()&&AppVisibility.snapshot().getInt("actualActivityStartedCount")==0;}
  long latestLatencyAt(String entry,String epoch){long at=quality.currentSample(entry,System.currentTimeMillis(),probeRouteKey()).optLong("at");JSONObject displayed=latencyReading;if(entry.equals(displayed.optString("entry"))&&epoch.equals(displayed.optString("generation"))&&routeSerial==displayed.optLong("routeSerial"))at=Math.max(at,displayed.optLong("at"));return at;}
  long latencyRemaining(long now){
    long left=LatencyRefreshPolicy.remaining(latestLatencyAt(currentEntry,token),now),mono=android.os.SystemClock.elapsedRealtime();
    if(probeRouteKey().equals(latencyRefreshRoute)&&mono>=latencyRefreshAttempted)left=Math.max(left,Math.max(0,LatencyRefreshPolicy.INTERVAL-(mono-latencyRefreshAttempted)));
    return left;
  }
  static boolean freshLatency(long at,long now){return LatencyRefreshPolicy.fresh(at,now);}
  /** One current-chain sample for the UI; never scans or changes the live route. */
  synchronized void refreshLatency(){refreshLatency(false);}
  synchronized void refreshLatency(boolean foregroundBrowser){
    if(!foregroundBrowser&&backgroundIdle())return;
    if(!ready||starting||!coreAlive()||currentEntry.isEmpty()||latencyRefreshQueued)return;
    long now=System.currentTimeMillis(),mono=android.os.SystemClock.elapsedRealtime();long at=latestLatencyAt(currentEntry,token);
    if(freshLatency(at,now))return;
    String route=probeRouteKey();
    if(route.equals(latencyRefreshRoute)&&mono>=latencyRefreshAttempted&&mono-latencyRefreshAttempted<LatencyRefreshPolicy.INTERVAL)return;
    latencyRefreshAttempted=mono;latencyRefreshRoute=route;latencyRefreshQueued=true;
    final String entry=currentEntry,epoch=token;final long generation=maintenanceGeneration;
    worker.execute(()->{NetworkWork work=beginMaintenance(generation,true);boolean probed=false;
      try{if(work==null||!ready||starting||!entry.equals(currentEntry)||!epoch.equals(token)||!route.equals(probeRouteKey()))return;
        // Health may have measured the same route while this display request waited.
        if(freshLatency(latestLatencyAt(entry,epoch),System.currentTimeMillis()))return;
        probed=true;ProbeResult result=probeMeasured("FixedExit",entry);maintenanceCheck();if(ready&&!starting&&probeCurrent(result)){publishCurrentProbe(result);if(result.delay>0)recordProbe(result,result.at);}}
      catch(Exception cancelled){/* A new user operation keeps priority; no failed sample is fabricated. */}
      finally{if(work!=null)finishMaintenance(work);synchronized(this){if(!probed&&route.equals(latencyRefreshRoute)){latencyRefreshAttempted=-LatencyRefreshPolicy.INTERVAL;latencyRefreshRoute="";}latencyRefreshQueued=false;}WindowNetworkState.save(context,this);}
    });
  }
  private volatile long lastNetworkSwitchProbeMono=-5000L;
  /** Lightweight debounced liveness check after Wi-Fi/5G handoff or sleep wake; heals via health(false) only on failure. */
  synchronized void onUnderlyingNetworkChanged(){
    if(!ready||starting||recoveryBlocked||activeConfiguration!=null||!coreAlive()||currentEntry.isEmpty())return;
    long mono=android.os.SystemClock.elapsedRealtime();
    if(mono-lastNetworkSwitchProbeMono<3000L)return;
    lastNetworkSwitchProbeMono=mono;
    final String entry=currentEntry,epoch=token;final long generation=maintenanceGeneration;
    try{
      worker.execute(()->{
        NetworkWork work=beginMaintenance(generation,true);
        if(work==null)return;
        boolean needsHealth=false;
        try{
          if(!ready||starting||recoveryBlocked||!coreAlive()||!entry.equals(currentEntry)||!epoch.equals(token))return;
          ProbeResult sample=probeMeasured("FixedExit",entry);
          maintenanceCheck();
          if(ready&&!starting&&probeCurrent(sample)){
            publishCurrentProbe(sample);
            if(sample.delay>0)recordProbe(sample,sample.at);
            else needsHealth=true;
          }
        }catch(Exception ignored){
        }finally{
          finishMaintenance(work);
          WindowNetworkState.save(context,this);
        }
        if(needsHealth&&ready&&!starting&&!recoveryBlocked&&!routeBusy()){
          NetworkWork heal=beginMaintenance(maintenanceGeneration);
          if(heal!=null){
            try{health(false);}
            finally{finishMaintenance(heal);WindowNetworkState.save(context,this);}
          }
        }
      });
    }catch(RejectedExecutionException ignored){}
  }
  void runHealth(){
    if(!ready||starting)return;
    if(!coreAlive()){stopNow(NetworkDiagnostics.Reason.CORE_EXITED);report("内置网络进程已退出，请重新连接");return;}
    if(routeBusy()){cancelMaintenance();return;}
    long now=android.os.SystemClock.elapsedRealtime();if(now-lastMaintenanceAt<(backgroundIdle()?NetworkOptimizationPolicy.BACKGROUND_INTERVAL:NetworkOptimizationPolicy.ACTIVE_INTERVAL))return;
    NetworkWork work=beginMaintenance(maintenanceGeneration);if(work==null)return;lastMaintenanceAt=now;
    try{health(true);}finally{finishMaintenance(work);WindowNetworkState.save(context,this);}
  }
  JSONObject group(String name,String filter){JSONObject g=J.obj("name",name,"type","select","proxies",J.arr("REJECT"),"use",J.arr("Subscription"),"empty-fallback","REJECT","interval",0,"hidden",true);if(filter!=null)try{g.put("filter",filter);}catch(Exception ignored){}return g;}
  JSONObject exit(String name,String group){JSONObject result=J.obj("name",name,"type","socks5","server",settings.optString("exitHost"),"port",settings.optInt("exitPort"),"username",settings.optString("exitUser"),"password",settings.optString("exitPassword"),"udp",false,"dialer-proxy",group);if("FixedExit".equals(name)){NetworkCatalog.put(result,"pocket-preconnect",true);NetworkCatalog.put(result,"pocket-preconnect-capacity",4);NetworkCatalog.put(result,"pocket-preconnect-epoch-file",new File(root,ExitPreconnectEpoch.FILE).getAbsolutePath());}return result;}
  static String literalRegex(String s){StringBuilder b=new StringBuilder();for(char c:s.toCharArray()){if(c=='`'){b.append("\\x60");continue;}if("\\.+*?()|[]{}^$".indexOf(c)>=0)b.append('\\');b.append(c);}return b.toString();}
  void configuredExit(String name,String entryGroup,String providerName,JSONObject providers,JSONArray proxies,JSONArray groups){
    if(entryOnlyExit(settings)){groups.put(J.obj("name",name,"type","select","proxies",J.arr(entryGroup),"disable-udp",true,"empty-fallback","REJECT","interval",0,"hidden",true));return;}
    if(!subscribedExit(settings)){proxies.put(exit(name,entryGroup));return;}
    JSONObject override=J.obj("pocket-config-fingerprint",settings.optString("exitNodeKey"),"dialer-proxy",entryGroup,"udp",false,"proxy-name",J.arr(J.obj("pattern","^.*$","target",name)),"pocket-preconnect",name.equals("FixedExit"));
    if(name.equals("FixedExit")){NetworkCatalog.put(override,"pocket-preconnect-epoch-file",new File(root,ExitPreconnectEpoch.FILE).getAbsolutePath());NetworkCatalog.put(override,"pocket-preconnect-capacity",4);}
    NetworkCatalog.put(providers,providerName,J.obj("type","file","path","./exit-subscription.yaml","filter","^(?:"+literalRegex(settings.optString("exitNodeName").substring(5))+")$","health-check",J.obj("enable",false),"override",override));
    groups.put(J.obj("name",name,"type","select","proxies",new JSONArray(),"use",J.arr(providerName),"filter","^(?:"+literalRegex(name)+")$","empty-fallback","REJECT","interval",0,"hidden",true));
  }
  JSONObject config(boolean bootstrap,boolean download){
    if(download&&settings.optString("subscriptionUrl").startsWith("pocketnet:"))throw new IllegalStateException("本地分享缓存不可用，请重新导入");
    JSONObject provider=J.obj("type",download?"http":"file","path","./subscription.yaml","health-check",J.obj("enable",false),"override",J.obj("additional-prefix","Entry|","dialer-proxy",""));
    if(download)try{provider.put("url",settings.optString("subscriptionUrl"));provider.put("interval",0);provider.put("proxy","DIRECT");provider.put("size-limit",16*1024*1024);provider.put("header",J.obj("User-Agent",J.arr("mihomo")));}catch(Exception ignored){}
    JSONObject providers=J.obj("Subscription",provider);JSONArray proxies=new JSONArray(),groups=J.arr(group("EntryChoice",!bootstrap&&!settings.optString("entryMode").isEmpty()?EntrySelection.filter(names):null));configuredExit("FixedExit","EntryChoice","ExitSource",providers,proxies,groups);if(!bootstrap){groups.put(group("WebProbeEntry",EntrySelection.filter(names)));configuredExit("WebProbeExit","WebProbeEntry","WebExitSource",providers,proxies,groups);}if(!bootstrap)for(int i=0;i<names.size();i++){groups.put(group("ProbeEntry"+i,"^(?:"+literalRegex(names.get(i))+")$"));configuredExit("ProbeExit"+i,"ProbeEntry"+i,"ProbeExitSource"+i,providers,proxies,groups);}
    NetworkDns.UserPolicy dnsPolicy=NetworkDns.loadPolicy(context,Profiles.slot(context));
    long nowMs=System.currentTimeMillis();
    JSONArray resolvedNameservers=new JSONArray();
    if(bootstrap){
      resolvedNameservers.put(NetworkDns.SERVERS[0]);
      resolvedNameservers.put(NetworkDns.SERVERS[1]);
    }else{
      for(String ns:DnsProtectionPolicy.resolveMihomoNameservers(dnsPolicy.mode,dnsPolicy.customDoh,dnsPolicy.forceRemote,dns.primary(nowMs),dns.backup(nowMs))){
        resolvedNameservers.put(ns);
      }
    }
    return J.obj("port",0,"socks-port",0,"mixed-port",0,"redir-port",0,"tproxy-port",0,"allow-lan",false,"bind-address","127.0.0.1","mode","rule","unified-delay",true,"tcp-concurrent",true,"log-level","silent","ipv6",false,"external-controller","127.0.0.1:"+controllerPort,"secret",token,
      "external-controller-cors",J.obj("allow-origins",new JSONArray(),"allow-private-network",false),"profile",J.obj("store-selected",false,"store-fake-ip",false),"tun",J.obj("enable",false),"sniffer",J.obj("enable",false),"geo-auto-update",false,
      "dns",J.obj("enable",true,"listen","127.0.0.1:0","ipv6",false,"enhanced-mode","redir-host","cache-algorithm","arc","default-nameserver",J.arr("https://223.5.5.5/dns-query","https://1.1.1.1/dns-query"),"nameserver",resolvedNameservers,"proxy-server-nameserver",J.arr("https://dns.alidns.com/dns-query","https://cloudflare-dns.com/dns-query")),
      "proxy-providers",providers,"proxies",proxies,"proxy-groups",groups,"rules",J.arr("MATCH,REJECT"),"listeners",bootstrap?new JSONArray():J.arr(J.obj("name","PocketOnly","type","mixed","listen","127.0.0.1","port",proxyPort,"udp",false,"proxy","FixedExit"),J.obj("name","WebsiteCheck","type","mixed","listen","127.0.0.1","port",webProbePort,"udp",false,"proxy","WebProbeExit")));
  }
  JSONObject api(String method,String path,JSONObject body,int timeout)throws Exception{
    maintenanceCheck();if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("网络检查已取消");
    HttpURLConnection c=(HttpURLConnection)new URL("http://127.0.0.1:"+controllerPort+path).openConnection(Proxy.NO_PROXY);track(c);
    try{c.setRequestMethod(method);c.setConnectTimeout(timeout);c.setReadTimeout(timeout);c.setInstanceFollowRedirects(false);c.setRequestProperty("Authorization","Bearer "+token);
      if(body!=null){c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}}
      int code=c.getResponseCode();maintenanceCheck();if(code<200||code>=300)throw new IOException("内置网络控制请求失败");try(InputStream in=c.getInputStream()){return J.parse(J.text(in,8*1024*1024));}
    }finally{untrack(c);c.disconnect();}
  }
  int probe(String name){
    long began=System.currentTimeMillis(),monotonic=android.os.SystemClock.elapsedRealtime();String entry=currentEntry,epoch=token,target=probeUrl();long serial=routeSerial;int controller=controllerPort;ProbeTicket ticket=probeTicket.get();
    try{
      JSONObject response=api("GET","/proxies/"+URLEncoder.encode(name,"UTF-8")+"/delay?timeout=8000&expected=204&url="+URLEncoder.encode(target,"UTF-8"),null,11000);int delay=response.optInt("delay",-1);
      if(!probeCallCurrent(name,epoch,serial,controller,ticket))return -1;
      long duration=android.os.SystemClock.elapsedRealtime()-monotonic;
      JSONObject info=api("GET","/proxies/"+URLEncoder.encode(name,"UTF-8"),null,3000).optJSONObject("extra");JSONObject state=info==null?null:info.optJSONObject(target);JSONArray history=state==null?null:state.optJSONArray("history");
      if(delay<=0||state==null||!state.optBoolean("alive")||history==null||history.length()==0)return -1;
      JSONObject latest=history.getJSONObject(history.length()-1);if(Instant.parse(latest.getString("time")).toEpochMilli()<began-1500)return -1;
      if(!probeCallCurrent(name,epoch,serial,controller,ticket))return -1;
      // The trace is from this exact controller response, not a matching history value.
      if(ticket!=null&&ticket.binding.proxy.equals(name)&&probeBindingCurrent(ticket.binding,ticket.recovery)){ticket.trace=probeTrace(response.optJSONObject("probe"),delay);ticket.duration=duration;}
      if(name.equals("FixedExit")&&entry.equals(currentEntry)&&epoch.equals(token)){lastProbeEntry=entry;lastProbeDuration=duration;lastProbeDurationAt=System.currentTimeMillis();}
      return delay;
    }catch(Exception e){return -1;}
  }
  HttpURLConnection openProbeConnection(String target,int port)throws IOException{return (HttpURLConnection)new URL(target).openConnection(new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",port)));}
  String probeUrl(){return PROBE;}
  String exitCheckUrl(){return "https://api.ipify.org?format=json";}
  boolean lowLatency(){return settings!=null&&"latency".equals(settings.optString("entryMode"));}
  boolean routeBusy(){return ChromiumRouteLease.held();}
  List<String> rankedRoutes() {
    long now = System.currentTimeMillis();
    List<String> ordered = quality.ranked(names, now);
    if (!lowLatency() || ordered.size() < 2) return ordered;
    Map<String, JSONObject> measurements = new HashMap<>();
    Map<String, Double> scores = new HashMap<>();
    for (String name : ordered) {
      JSONObject web = websiteQuality.stats(name, now);
      boolean mature = web.optInt("samples") >= 3 && web.optInt("latest") > 0;
      JSONObject sample = mature ? web : quality.stats(name, now);
      measurements.put(name, sample);
      scores.put(name, (mature ? 0 : 1000000) + sample.optDouble("score"));
    }
    // Stable input order preserves the existing quality score within native buckets.
    ordered.sort(Comparator.comparingDouble(scores::get));
    if (!PocketRustCore.isNativeActive()) return ordered;
    JSONArray candidates = new JSONArray();
    for (String name : ordered) {
      JSONObject sample = measurements.get(name);
      int latest = sample.optInt("latest");
      boolean warm = LatencyProbePolicy.comparable(sample.optString("kind"), latest);
      candidates.put(J.obj("id", Integer.toString(candidates.length()),
          "verified", warm, "reachable", sample.optInt("samples") > 0 ? latest > 0 : null,
          "rtt_ms", warm ? latest : null, "congested", latest >= EntryCongestionPolicy.HIGH_LATENCY_MS,
          "failure_streak", sample.optInt("failures")));
    }
    // A ranking is only a probe/startup preference. Route checks, leases and switching rules stay in force.
    return EntrySelection.ranked(ordered, PocketRustCore.rankProxyCandidates(candidates.toString(), null));
  }
  List<String> optimizationBatch(){
    long now=System.currentTimeMillis();Map<String,Integer> samples=new HashMap<>(),delays=new HashMap<>();
    for(String name:names){JSONObject q=quality.stats(name,now);samples.put(name,q.optInt("warmSamples"));delays.put(name,LatencyProbePolicy.comparable(q.optString("kind"),q.optInt("latest"))?q.optInt("warmLatest"):-1);}
    return NetworkOptimizationPolicy.adaptiveBatch(names,rankedRoutes(),currentEntry,scanCursor++,samples,delays);
  }
  boolean websiteProbeDue(String entry,long now){JSONObject old=probeRouteKey().equals(websiteSampleEpoch)?websiteSamples.get(entry):null;return old==null||NetworkOptimizationPolicy.websiteDue(old.optString("status"),old.optLong("at"),now);}
  void measureWebsiteCandidates(List<String> batch)throws Exception{
    for(String name:NetworkOptimizationPolicy.websiteBatch(batch,quality.ranked(batch,System.currentTimeMillis()),currentEntry)){
      maintenanceCheck();if(quality.stats(name,System.currentTimeMillis()).optInt("latest")>0&&websiteProbeDue(name,System.currentTimeMillis()))measureWebsite(name);
    }
  }
  String websiteUrl(){return "https://chatgpt.com/";}
  void closeWebsiteConnections()throws Exception{
    JSONArray connections=api("GET","/connections",null,3000).optJSONArray("connections");if(connections==null)return;
    for(int i=0;i<connections.length();i++){JSONObject c=connections.optJSONObject(i);JSONArray chains=c==null?null:c.optJSONArray("chains");boolean probe=false;if(chains!=null)for(int j=0;j<chains.length();j++)if("WebProbeExit".equals(chains.optString(j)))probe=true;
      if(probe&&!c.optString("id").isEmpty())api("DELETE","/connections/"+URLEncoder.encode(c.optString("id"),"UTF-8"),null,3000);
    }
  }
  JSONObject measureWebsite(String entry)throws Exception{
    maintenanceCheck();if(!names.contains(entry))throw new IOException("入口不属于允许池");String epoch=token,route=probeRouteKey();
    // Only the probe's own tunnels are closed; the actual FixedExit never changes here.
    JSONObject value;try{closeWebsiteConnections();api("PUT","/proxies/WebProbeEntry",J.obj("name",entry),3000);value=WebsiteProbe.run(this,entry,webProbePort,websiteUrl());}catch(InterruptedIOException cancelled){maintenanceCheck();if(Thread.currentThread().isInterrupted())throw cancelled;value=J.obj("entry",entry,"at",System.currentTimeMillis(),"status","unreachable");}catch(IOException unavailable){value=J.obj("entry",entry,"at",System.currentTimeMillis(),"status","unreachable");}
    maintenanceCheck();if(!epoch.equals(token)||!route.equals(probeRouteKey()))throw new InterruptedIOException("连接已变化");
    if("ok".equals(value.optString("status")))websiteQuality.record(entry,(int)value.optLong("firstMs"),value.optLong("at"));
    // A site-side challenge is inconclusive, rather than a failed proxy sample.
    else if("unreachable".equals(value.optString("status")))websiteQuality.record(entry,-1,value.optLong("at"));
    if(!route.equals(websiteSampleEpoch)){websiteSamples.clear();websiteSampleEpoch=route;}websiteSamples.put(entry,value);
    if(entry.equals(currentEntry))websiteResult=value;return value;
  }
  void scanAndSelect(boolean force)throws Exception{scanSubset(new ArrayList<>(names),force,false);}
  void scanSubset(List<String> batch,boolean force,boolean background)throws Exception{
    maintenanceCheck();if(!background)report("正在检查线路稳定性 · "+batch.size()+" 个入口");
    ExitRouteReceipt before=verifiedRoute;JSONArray measured=new JSONArray();int good=0;final NetworkWork work=maintenance.get();
    try{for(int offset=0;offset<batch.size();offset+=2){
      maintenanceCheck();List<Future<ProbeResult>> tasks=new ArrayList<>();List<String> round=batch.subList(offset,Math.min(offset+2,batch.size()));
      try{for(String name:round){final int index=names.indexOf(name);if(index<0)throw new IOException("入口池已变化");api("PUT","/proxies/ProbeEntry"+index,J.obj("name",name),3000);Future<ProbeResult> task=probes.submit(()->{if(work!=null)maintenance.set(work);try{return probeMeasured("ProbeExit"+index,name);}finally{maintenance.remove();}});tasks.add(task);if(work!=null)work.add(task);}
        for(int i=0;i<tasks.size();i++){ProbeResult result=tasks.get(i).get();maintenanceCheck();String name=round.get(i);if(!probeCurrent(result)||!name.equals(result.binding.entry))throw new IOException("测速线路已变化");int delay=result.delay;long now=System.currentTimeMillis();recordProbe(result,now);JSONObject stats=quality.stats(name,now);measured.put(J.obj("name",display(name),"internalName",name,"delay",delay,"samples",stats.optInt("samples"),"successRate",stats.optDouble("rate"),"mean",stats.optLong("mean"),"jitter",stats.optLong("jitter"),"score",stats.optDouble("score"),"kind",result.kind(),"probe",result.publicSummary()));if(delay>0)good++;}
      }finally{for(Future<ProbeResult> task:tasks)if(!task.isDone())task.cancel(true);}
    }
    maintenanceCheck();results=measured;lastScan=System.currentTimeMillis();if(good==0)throw new IOException("本轮入口的完整代理链均不可用；不会改为直连");
    if(lowLatency()&&!force)measureWebsiteCandidates(batch);
    }catch(Exception candidateFailure){
      if(!maintenanceCancelled()&&unchangedVerifiedSelection(before)){
        optimizationFailures=Math.min(4,optimizationFailures+1);note(NetworkDiagnostics.Event.CANDIDATE_FAILURE,NetworkDiagnostics.Reason.CANDIDATE_UNAVAILABLE,NetworkDiagnostics.Stage.PROBE,optimizationFailures);nextOptimizationAt=android.os.SystemClock.elapsedRealtime()+exitRetryDelayMs(optimizationFailures);
        throw retained("候选线路检查暂未完成，已核验的原线路保持连接");
      }
      throw candidateFailure;
    }
    optimizationFailures=0;nextOptimizationAt=0;
    maintenanceCheck();String mode=settings==null?"":settings.optString("entryMode"),chosen=currentEntry;
    if(lowLatency()){
      chosen=quality.chooseWithWebsite(websiteQuality,probeRouteKey().equals(websiteSampleEpoch)?websiteSamples:Collections.emptyMap(),batch,currentEntry,force,routeBusy(),System.currentTimeMillis());
    }else if(mode.isEmpty())chosen=quality.choose(batch,currentEntry,force,routeBusy(),System.currentTimeMillis());
    else if(force&&!mode.equals("manual")){List<String> healthy=new ArrayList<>();for(String name:batch)if(quality.stats(name,lastScan).optInt("latest")>0)healthy.add(name);chosen=EntrySelection.random(healthy,new Random());}
    maintenanceCheck();if(!routeBusy()&&!chosen.isEmpty()&&!chosen.equals(currentEntry))selectVerifiedRoute(chosen,false);
  }
  boolean unchangedVerifiedSelection(ExitRouteReceipt expected){
    if(expected==null||expected!=verifiedRoute||!verifiedRouteCurrent())return false;
    try{return expected.entry.equals(api("GET","/proxies/EntryChoice",null,3000).optString("now"))&&expected==verifiedRoute&&verifiedRouteCurrent();}catch(Exception unavailable){return false;}
  }
  void selectNow(String name)throws Exception{selectNow(name,false);}
  void selectNow(String name,boolean userInitiated)throws Exception{
    ChromiumRouteLease.Handle change=userInitiated?null:ChromiumRouteLease.tryChange();
    if(!userInitiated&&change==null)throw retained(ChromiumRouteLease.REASON);
    try{
    invalidateVerifiedRoute();api("PUT","/proxies/EntryChoice",J.obj("name",name),3000);
    if(!name.equals(api("GET","/proxies/EntryChoice",null,3000).optString("now")))throw new IOException("入口切换未得到确认");currentEntry=name;

    }finally{if(change!=null)change.close();}
  }
  void commitSelection(){long now=System.currentTimeMillis();quality.selected(currentEntry,now);websiteQuality.selected(currentEntry,now);websiteResult=new JSONObject();}
  /** Only startNow can grant initial-route admission for a newly launched core.
   * It is not derived from starting/busy or a receipt invalidated by a live switch. */
  static final class StartupRoute {
    final ExitRouteReceipt core;final String configuration;
    private StartupRoute(ExitRouteReceipt core,String configuration){this.core=core;this.configuration=configuration;}
  }
  static final class StartupRouteFailure extends IOException {StartupRouteFailure(Exception cause){super(cause.getMessage()==null?"初始网络连接未完成":cause.getMessage(),cause);}}
  /** A corroborated failed route is not a rollback destination. Freeze its core
   * and durable configuration while the original bounded search tries successors. */
  static final class RecoveryRoute {
    final ExitRouteReceipt core;final String configuration;final long deadline,maintenance;volatile boolean active=true;volatile long serial;
    private RecoveryRoute(ExitRouteReceipt core,String configuration,long deadline,long maintenance){this.core=core;this.configuration=configuration;this.deadline=deadline;this.maintenance=maintenance;serial=core==null?-1:core.serial;}
    // routeSerial only increases. Advance this single upper bound before an
    // owned invalidation, then require that invalidation to reach it exactly.
    // A probe can read either side of that own transition without observing a
    // torn pair of old/new authorization fields; any extra advance is rejected.
    boolean accepts(long serial){return core!=null&&serial>=core.serial&&serial<=this.serial;}
  }
  private void recoverFirstVerifiedRoute(String rejected)throws Exception{
    ChromiumRouteLease.Handle change=ChromiumRouteLease.tryChange();if(change==null)throw retained(ChromiumRouteLease.REASON);
    try{
    maintenanceCheck();if(routeBusy())throw retained("当前操作继续使用原线路；尚未完成重连");
    ExitRouteReceipt owned=verifiedRoute;RecoveryRoute recovery=null;
    try{
      recovery=new RecoveryRoute(owned,transportFingerprint(settings),android.os.SystemClock.elapsedRealtime()+startupSearchBudgetMs(),maintenanceGeneration);
      if(owned==null||owned!=verifiedRoute||!rejected.equals(owned.entry)||!verifiedRouteCurrent())throw new IOException("故障线路的网络实例已变化");
      JSONObject observed=recoveryState(recovery);if(owned!=verifiedRoute||!owned.matches(this,observed))throw new IOException("故障线路的核验回执已变化");
      // A was previously verified, but its transport has now failed. Revoke its
      // old admission before trying B; B must not roll back to known-broken A.
      recovery.serial++;invalidateVerifiedRoute();if(routeSerial!=recovery.serial)throw new IOException("故障线路的选择代次已变化");firstVerifiedRoute(rejected,null,recovery);
      if(verifiedRoute==null||!verifiedRoute.matches(this,transport==null?null:transport.state))throw new IOException("恢复线路未得到确认");
    }catch(Exception failure){
      if(owned==null)clearReadyState();else stopOwnedCore(owned,failure instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);
      if(failure instanceof ExitMismatch)recoveryBlocked=true;
      String detail=failure.getMessage()==null?"故障线路恢复未完成，当前窗口连接已暂停":failure.getMessage();report(detail);
      throw failure instanceof RouteTransactionFailure?(RouteTransactionFailure)failure:new RouteTransactionFailure(detail,failure);
    }finally{if(recovery!=null)recovery.active=false;}

    }finally{change.close();}
  }
  JSONObject recoveryState(RecoveryRoute recovery)throws Exception{
    maintenanceCheck();try{
      long remaining=recovery.deadline-android.os.SystemClock.elapsedRealtime();if(remaining<=0)throw new IOException("入口检查超时，请重试；不会改为直连");
      String selected=api("GET","/proxies/EntryChoice",null,(int)Math.min(3000,remaining)).optString("now");
      JSONObject state=transport==null?null:transport.call("snapshot","");
      if(!recovery.active||recovery.maintenance!=maintenanceGeneration||!recovery.accepts(routeSerial)||recovery.core==null||!ready||recoveryBlocked||!recovery.core.sameCore(this,state)||!recovery.configuration.equals(recovery.core.configuration)||!recovery.configuration.equals(transportFingerprint(settings))||!configurationMatches())throw new IOException("故障恢复时网络实例或保存配置已变化");
      if(currentEntry.isEmpty()||!currentEntry.equals(selected))throw new IOException("故障恢复时控制器入口状态未得到确认");
      if(android.os.SystemClock.elapsedRealtime()>=recovery.deadline)throw new IOException("入口检查超时，请重试；不会改为直连");
      maintenanceCheck();
      return state;
    }catch(Exception failure){throw new RouteTransactionFailure(failure.getMessage()==null?"故障恢复状态未得到确认，当前窗口连接已暂停":failure.getMessage(),failure);}
  }
  static boolean ordinaryRecoveryFailure(Exception failure){
    Throwable cause=failure;
    for(int depth=0;cause!=null&&depth<8;depth++,cause=cause.getCause()){
      if(!(cause instanceof IOException)||cause instanceof InterruptedIOException||cause instanceof javax.net.ssl.SSLException||cause instanceof ExitMismatch||cause instanceof ExitCheckUnavailable||cause instanceof RouteTransactionFailure||cause instanceof RetainedRouteFailure||cause instanceof StartupRouteFailure)return false;
    }
    // A cyclic/deep or uninspected cause chain cannot authorize another switch.
    return cause==null;
  }
  private StartupRoute startupRoute(ExitRouteReceipt owned)throws Exception{
    maintenanceCheck();if(ready||verifiedRoute!=null)throw new IOException("已有线路不能使用初始建路流程");
    JSONObject state=transport==null?null:transport.call("snapshot","");
    if(owned==null||!owned.sameCore(this,state)||!configurationMatches()||transport!=null&&!transportFingerprint(settings).equals(owned.configuration))throw new IOException("初始网络实例或保存配置尚未就绪");
    return new StartupRoute(owned,transportFingerprint(settings));
  }
  JSONObject startupState(StartupRoute bootstrap,boolean selecting)throws Exception{
    maintenanceCheck();try{JSONObject state=transport==null?null:transport.call("snapshot","");
      if(bootstrap==null||ready||selecting&&verifiedRoute!=null||!bootstrap.core.sameCore(this,state)||!bootstrap.configuration.equals(transportFingerprint(settings))||!configurationMatches())throw new IOException("初始网络实例或保存配置已变化，启动结果未应用");
      return state;
    }catch(Exception failure){throw new StartupRouteFailure(failure);}
  }
  void abortStartup(ExitRouteReceipt owned,Exception failure)throws StartupRouteFailure{
    if(owned==null){clearReadyState();note(NetworkDiagnostics.Event.FAILURE,NetworkDiagnostics.Reason.CONTROL_UNAVAILABLE,NetworkDiagnostics.Stage.START,0);}else stopOwnedCore(owned,failure instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.START_FAILED);
    if(failure instanceof ExitMismatch)recoveryBlocked=true;report(failure.getMessage()==null?"初始网络连接未完成":failure.getMessage());throw failure instanceof StartupRouteFailure?(StartupRouteFailure)failure:new StartupRouteFailure(failure);
  }
  /** Manual, optimization and recovery use the same select/verify/commit transaction.
   * A failed tentative selection can only retain a newly verified rollback receipt. */
  void selectVerifiedRoute(String name,boolean measure)throws Exception{selectVerifiedRoute(name,measure,null);}
  void selectVerifiedRoute(String name,boolean measure,StartupRoute bootstrap)throws Exception{
    selectVerifiedRoute(name,measure,bootstrap,null);
  }
  void selectVerifiedRoute(String name,boolean measure,StartupRoute bootstrap,RecoveryRoute recovery)throws Exception{
    selectVerifiedRoute(name,measure,bootstrap,recovery,false);
  }
  void selectVerifiedRoute(String name,boolean measure,StartupRoute bootstrap,RecoveryRoute recovery,boolean userInitiated)throws Exception{
    ChromiumRouteLease.Handle change=userInitiated?null:ChromiumRouteLease.tryChange();
    if(!userInitiated&&change==null)throw retained(ChromiumRouteLease.REASON);
    try{
    maintenanceCheck();if(bootstrap==null&&!userInitiated&&routeBusy())throw retained("正在回复或处理附件，入口切换已暂停");
    ExitRouteReceipt previous=bootstrap==null&&verifiedRouteCurrent()?verifiedRoute:null;String old=currentEntry;
    maintenanceCheck();if(bootstrap!=null)startupState(bootstrap,true);else if(!userInitiated&&routeBusy())throw retained("正在回复或处理附件，入口切换已暂停");if(recovery!=null)recoveryState(recovery);
    try{
      if(recovery==null)selectNow(name,userInitiated);else{
        recovery.serial++;selectNow(name,userInitiated);if(routeSerial!=recovery.serial)throw new RouteTransactionFailure("恢复入口的选择代次已变化，当前窗口连接已暂停",null);
      }
      ProbeResult sample=null;
      if(measure){sample=probeMeasured("FixedExit",name);if(sample.delay<=0||!probeCurrent(sample))throw new IOException("候选入口未通过探测");}
      verifyExit();ExitRouteReceipt candidate=verifiedRoute;JSONObject observed=bootstrap!=null?startupState(bootstrap,false):recovery!=null?recoveryState(recovery):transport==null?null:transport.call("snapshot","");
      if(candidate==null||candidate!=verifiedRoute||!name.equals(candidate.entry)||!candidate.matches(this,observed)){if(recovery!=null)throw new RouteTransactionFailure("提交恢复入口前核验回执已变化，当前窗口连接已暂停",null);throw new IOException("提交入口前网络实例已变化");}
      maintenanceCheck();if(bootstrap==null&&!userInitiated&&routeBusy())throw new InterruptedIOException("当前操作需要保留原入口");
      if(recovery!=null&&(android.os.SystemClock.elapsedRealtime()>=recovery.deadline||candidate!=verifiedRoute||!candidate.matches(this,transport==null?null:transport.state)))throw new RouteTransactionFailure("恢复入口的核验期限或实例已变化，当前窗口连接已暂停",null);
      commitSelection();if(sample!=null)publishCurrentProbe(sample);return;
    }catch(Exception failed){
      if(previous==null)throw failed;
      note(NetworkDiagnostics.Event.CANDIDATE_FAILURE,NetworkDiagnostics.Reason.CANDIDATE_UNAVAILABLE,NetworkDiagnostics.Stage.SELECT,0);
      NetworkWork work=maintenance.get();boolean interrupted=Thread.interrupted();maintenance.remove();
      try{
        JSONObject state=transport==null?null:transport.call("snapshot","");
        if(!previous.sameCore(this,state))throw new IOException("回退前网络实例已变化");
        selectNow(old,userInitiated);verifyExit();
        state=transport==null?null:transport.call("snapshot","");
        if(!previous.sameCore(this,state)||verifiedRoute==null||!verifiedRoute.matches(this,state))throw new IOException("原入口重新核验未得到确认");
        recoveryBlocked=false;commitSelection();optimizationFailures=Math.min(4,optimizationFailures+1);nextOptimizationAt=android.os.SystemClock.elapsedRealtime()+exitRetryDelayMs(optimizationFailures);note(NetworkDiagnostics.Event.ROLLBACK,NetworkDiagnostics.Reason.CANDIDATE_UNAVAILABLE,NetworkDiagnostics.Stage.VERIFY,1);
      }catch(Exception rollback){note(NetworkDiagnostics.Event.ROLLBACK,NetworkDiagnostics.Reason.ROLLBACK_FAILED,NetworkDiagnostics.Stage.VERIFY,0);stopFailedTransaction(previous);if(rollback instanceof ExitMismatch)recoveryBlocked=true;report("原入口重新核验未完成，当前窗口连接已暂停");throw new RouteTransactionFailure();}
      finally{if(work!=null)maintenance.set(work);if(interrupted)Thread.currentThread().interrupt();}
      throw retained("候选入口未通过验证，已恢复并重新核验原入口");
    }

    }finally{if(change!=null)change.close();}
  }
  /** A stale transaction can revoke its own admission, never stop a replacement core. */
  void stopFailedTransaction(ExitRouteReceipt owned){stopOwnedCore(owned,NetworkDiagnostics.Reason.ROLLBACK_FAILED);}
  void stopOwnedCore(ExitRouteReceipt owned,NetworkDiagnostics.Reason reason){
    Thread.interrupted();clearReadyState();if(owned==null)return;
    try{
      if(transport!=null){if(owned.generation.isEmpty()){note(NetworkDiagnostics.Event.FAILURE,NetworkDiagnostics.Reason.CONTROL_UNAVAILABLE,NetworkDiagnostics.Stage.STOP,0);return;}transport.call("stop","",reason,owned.generation);}
      else if(owned.process!=null){
        if(process==owned.process)coreStopReason.set(reason);
        owned.process.destroy();if(!owned.process.waitFor(2,TimeUnit.SECONDS)){owned.process.destroyForcibly();owned.process.waitFor(2,TimeUnit.SECONDS);}
        if(process==owned.process)process=null;
      }
    }catch(Exception unavailable){note(NetworkDiagnostics.Event.FAILURE,reason,NetworkDiagnostics.Stage.STOP,0);}
  }
  String verifyExit()throws Exception{long began=android.os.SystemClock.elapsedRealtime();try{return verifyExitRequest();}finally{exitCheckDuration=android.os.SystemClock.elapsedRealtime()-began;}}
  static boolean validExitIp(String ip){
    if(ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")){for(String part:ip.split("\\."))if(Integer.parseInt(part)>255)return false;return true;}
    if(!ip.contains(":")||!ip.matches("[0-9a-fA-F:]+"))return false;
    try{InetAddress.getByName(ip);return true;}catch(UnknownHostException invalid){return false;}
  }
  static String exitResponse(InputStream in)throws IOException{ByteArrayOutputStream body=new ByteArrayOutputStream();byte[] bytes=new byte[1024];int count;while((count=in.read(bytes))!=-1){if(body.size()+count>4096)throw new ExitCheckUnavailable("invalid-response",null);body.write(bytes,0,count);}return new String(body.toByteArray(),StandardCharsets.UTF_8);}
  /** Only an interrupted detector exchange, never cancellation or TLS identity failure. */
  static boolean exitTransportInterrupted(IOException failure){
    boolean interrupted=false;Throwable cause=failure;
    for(int depth=0;cause!=null&&depth<8;depth++,cause=cause.getCause()){
      if(cause instanceof InterruptedIOException||cause instanceof javax.net.ssl.SSLHandshakeException||cause instanceof javax.net.ssl.SSLPeerUnverifiedException||cause instanceof java.security.cert.CertificateException||cause instanceof UnknownHostException||cause instanceof ConnectException||cause instanceof NoRouteToHostException)return false;
      String message=cause.getMessage()==null?"":cause.getMessage().toLowerCase(Locale.ROOT);
      interrupted|=cause instanceof EOFException||(cause instanceof SocketException||cause instanceof javax.net.ssl.SSLException)&&message.contains("connection reset")||message.startsWith("unexpected end of stream")||message.contains("unexpected eof");
    }
    return interrupted;
  }
  String verifyExitRequest()throws Exception{
    maintenanceCheck();ExitRouteReceipt attempted=exitRouteReceipt();HttpURLConnection c=openProbeConnection(exitCheckUrl(),proxyPort);track(c);c.setConnectTimeout(10000);c.setReadTimeout(10000);String ip;boolean reusable=false;
    try{int status=c.getResponseCode();if(status!=200)throw new ExitCheckUnavailable("http-"+status,null);
      try(InputStream in=c.getInputStream()){try{ip=new JSONObject(exitResponse(in)).optString("ip");}catch(JSONException invalid){throw new ExitCheckUnavailable("invalid-response",invalid);}}
      if(!validExitIp(ip))throw new ExitCheckUnavailable("invalid-response",null);reusable=true;
    }catch(SocketTimeoutException timeout){maintenanceCheck();if(Thread.currentThread().isInterrupted())throw timeout;throw new ExitCheckUnavailable("timeout",timeout);}
    catch(IOException interrupted){maintenanceCheck();if(Thread.currentThread().isInterrupted()||!exitTransportInterrupted(interrupted))throw interrupted;throw new ExitCheckUnavailable("transport-reset-or-eof",interrupted);}
    finally{untrack(c);if(!reusable)c.disconnect();}
    maintenanceCheck();JSONObject state=transport==null?null:transport.state;if(!attempted.matches(this,state))throw new IOException("网络实例已变化，出口核验结果未应用");
    observedExitIp=ip;lastObserved=System.currentTimeMillis();
    String exitSource=settings==null?"":settings.optString("exitSource");
    if(NetworkRoutePolicy.requiresFixedExitPinning(exitSource)){
      byte[] stored=secrets.get("exit-baseline");JSONObject old=stored==null?new JSONObject():J.parse(new String(stored,StandardCharsets.UTF_8));
      if(NetworkRoutePolicy.shouldRejectExitIpChange(exitSource,old.optString("fingerprint"),fingerprint,old.optString("ip"),ip)){verifiedRoute=null;recoveryBlocked=true;if(exitIp.isEmpty())exitIp=old.optString("ip");throw new ExitMismatch();}
      if(!fingerprint.equals(old.optString("fingerprint")))secrets.put("exit-baseline",J.obj("fingerprint",fingerprint,"ip",ip).toString().getBytes(StandardCharsets.UTF_8));
    }
    exitIp=ip;lastVerified=System.currentTimeMillis();verifiedRoute=attempted;admission=NetworkHealthPolicy.Admission.VERIFIED;exitCheckFailures=0;nextExitCheckAt=0;context.getSharedPreferences("chat",0).edit().putString("lastGoodEntry",currentEntry).apply();scheduleProofRefresh(attempted);if(proxyPort>0)NetworkRegion.lookupAsync(context,ip,new Proxy(Proxy.Type.HTTP,new InetSocketAddress("127.0.0.1",proxyPort)),this::routeChanged);return ip;
  }
  synchronized void measureLatency(Callback cb){
    long now=android.os.SystemClock.elapsedRealtime();if(measuringLatency||now-lastManualProbe<5000){main.post(()->cb.done(false,"请稍后再测"));return;}if(!ready||starting||!coreAlive()){main.post(()->cb.done(false,"请先恢复应用网络"));return;}
    measuringLatency=true;lastManualProbe=now;cancelMaintenance();long generation=maintenanceGeneration;
    worker.execute(()->{boolean ok=false;String text="线路暂未通过探测，可稍后再试";NetworkWork work=beginMaintenance(generation,true);
      try{if(work==null)throw new IOException("连接已变化");if(ready&&!starting&&coreAlive()){String entry=currentEntry;ProbeResult result=probeMeasured("FixedExit",entry);maintenanceCheck();if(ready&&probeCurrent(result)){publishCurrentProbe(result);recordProbe(result,result.at);ok=result.delay>0;if(ok){JSONObject site=measureWebsite(entry);text="线路 "+LatencyProbePolicy.label(result.kind(),result.delay)+" · "+WebsiteProbe.line(site,System.currentTimeMillis());}}}}
      catch(Exception cancelled){ok=false;text="测速已暂停，当前操作继续进行";}finally{if(work!=null)finishMaintenance(work);measuringLatency=false;WindowNetworkState.save(context,this);}
      final boolean success=ok;final String message=text;main.post(()->cb.done(success,message));});
  }
  void checkExit(Callback cb){cancelMaintenance();worker.execute(()->{try{if(!ready||!coreAlive())throw new IOException("请先恢复应用网络");verifyExit();main.post(()->cb.done(true,"出口已核实"));}catch(Exception e){if(!retainVerifiedRoute(e)){stopNow(e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);if(e instanceof ExitMismatch)recoveryBlocked=true;report(e.getMessage()==null?"出口核实失败":e.getMessage());}main.post(()->cb.done(false,message));}});}
  void beforeSend(Callback cb){cancelMaintenance();worker.execute(()->{try{if(!ready||!coreAlive())throw new IOException("内置网络尚未连接");verifyExit();main.post(()->cb.done(true,""));}catch(Exception e){boolean usable=retainVerifiedRoute(e);if(!usable){stopNow(e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);if(e instanceof ExitMismatch)recoveryBlocked=true;report(e instanceof IOException?e.getMessage():"固定出口验证失败");}final String detail=message;main.post(()->cb.done(usable,detail));}});}
  void rescan(Callback cb){long generation=maintenanceGeneration;worker.execute(()->{NetworkWork work=beginMaintenance(generation);if(work==null){main.post(()->cb.done(false,"测速已让位于连接恢复，请稍后再测"));return;}try{if(!ready)throw new IOException("请先连接内置网络");scanAndSelect(false);verifyExit();report("测速完成 · "+display(currentEntry));main.post(()->cb.done(true,message));}catch(Exception e){if(work.cancelled&&!(e instanceof ExitMismatch)&&cancelledVerifiedRouteCurrent()){main.post(()->cb.done(false,"测速已让位于连接恢复，请稍后再测"));}else{if(!(e instanceof RouteTransactionFailure)&&!retainedFailure(e)&&!retainVerifiedRoute(e)){stopNow(e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);if(e instanceof ExitMismatch)recoveryBlocked=true;report("测速或出口验证失败，连接已停止；不会改为直连");}main.post(()->cb.done(false,message));}}finally{finishMaintenance(work);}});}


  void select(String name,Callback cb){cancelMaintenance();worker.execute(()->{
    try{if(!ready||!names.contains(name))throw new IOException("请先连接并选择有效入口");selectVerifiedRoute(name,true);report("已切换入口 · "+display(currentEntry));main.post(()->cb.done(true,message));}
    catch(Exception failure){if(!(failure instanceof RouteTransactionFailure)&&!retainedFailure(failure)){if(verifiedRouteCurrent())report("入口未切换，原线路保持连接");else{stopNow(NetworkDiagnostics.Reason.HEALTH_FAILED);report("出口无法通过核实，连接已停止");}}main.post(()->cb.done(false,message));}
  });}
  /** Explicit user-initiated hot-switch from inside the browser: keeps tabs open, still enforces probe + fixed-exit verification + rollback. */
  void selectInteractive(String name,Callback cb){
    cancelMaintenance();
    worker.execute(()->{
      boolean ok=false;
      String text="入口未切换，原线路保持连接";
      switchingEntry=true;
      try{
        if(!ready||starting||recoveryBlocked||!coreAlive())throw new IOException("请先连接内置网络");
        if(name==null||!names.contains(name))throw new IOException("入口不在当前允许池中");
        if(name.equals(currentEntry)){ok=true;text="当前已在使用 "+display(name);}
        else{
          selectVerifiedRoute(name,true,null,null,true);
          ok=true;
          text="已切换入口 · "+display(currentEntry);
          report(text);
        }
      }catch(Exception failure){
        if(failure instanceof RetainedRouteFailure){text=failure.getMessage();}
        else if(failure instanceof RouteTransactionFailure){text=message;}
        else if(verifiedRouteCurrent()){text=failure.getMessage()==null||failure.getMessage().isEmpty()?"入口未切换，原线路保持连接":failure.getMessage();}
        else{
          stopNow(failure instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);
          if(failure instanceof ExitMismatch)recoveryBlocked=true;
          text="出口无法通过核实，连接已停止";
          report(text);
        }
      }finally{
        switchingEntry=false;
        WindowNetworkState.save(context,this);
        routeChanged();
      }
      final boolean success=ok;final String detail=text;
      main.post(()->cb.done(success,detail));
    });
  }
  /** Explicit user-initiated batch probe from inside the browser: measures isolated ProbeExit chains without interrupting active tabs. */
  void rescanInteractive(Callback cb){rescanInteractive(false,cb);}
  /** Explicit user-initiated batch probe + auto-switch to the lowest-latency verified entry. */
  void rescanAndSelectFastestInteractive(Callback cb){rescanInteractive(true,cb);}
  private void rescanInteractive(boolean autoSelectFastest,Callback cb){
    cancelMaintenance();
    long generation=maintenanceGeneration;
    worker.execute(()->{
      NetworkWork work=beginMaintenance(generation,true);
      if(work==null){main.post(()->cb.done(false,"测速已让位于其他网络操作，请稍后再试"));return;}
      boolean ok=false;String text="批量测速未完成";
      try{
        if(!ready||starting||recoveryBlocked||!coreAlive())throw new IOException("请先连接内置网络");
        List<String> batch=new ArrayList<>(names);
        if(batch.isEmpty())throw new IOException("当前允许池为空");
        int good=0;
        JSONArray measured=new JSONArray();
        Map<String,int[]> freshSamples=new HashMap<>(batch.size()*2);
        for(int offset=0;offset<batch.size();offset+=2){
          maintenanceCheck();
          List<Future<ProbeResult>> tasks=new ArrayList<>();
          List<String> round=batch.subList(offset,Math.min(offset+2,batch.size()));
          try{
            for(String entryName:round){
              final int index=names.indexOf(entryName);
              if(index<0)throw new IOException("入口池已变化");
              api("PUT","/proxies/ProbeEntry"+index,J.obj("name",entryName),3000);
              final NetworkWork activeWork=work;
              Future<ProbeResult> task=probes.submit(()->{
                if(activeWork!=null)maintenance.set(activeWork);
                try{return probeMeasured("ProbeExit"+index,entryName);}
                finally{maintenance.remove();}
              });
              tasks.add(task);
              work.add(task);
            }
            for(int i=0;i<tasks.size();i++){
              ProbeResult result=tasks.get(i).get();
              maintenanceCheck();
              String entryName=round.get(i);
              if(!probeCurrent(result)||!entryName.equals(result.binding.entry))throw new IOException("测速线路已变化");
              long now=System.currentTimeMillis();
              recordProbe(result,now);
              freshSamples.put(entryName,new int[]{1,result.delay});
              JSONObject stats=quality.stats(entryName,now);
              measured.put(J.obj("name",display(entryName),"internalName",entryName,"delay",result.delay,"samples",stats.optInt("samples"),"successRate",stats.optDouble("rate"),"mean",stats.optLong("mean"),"jitter",stats.optLong("jitter"),"score",stats.optDouble("score"),"kind",result.kind(),"probe",result.publicSummary()));
              if(result.delay>0)good++;
            }
          }finally{
            for(Future<ProbeResult> task:tasks)if(!task.isDone())task.cancel(true);
          }
        }
        results=measured;lastScan=System.currentTimeMillis();
        if(!autoSelectFastest){
          ok=good>0;
          text=ok?"测速完成 · "+good+"/"+batch.size()+" 个入口可用":"本轮探测全部超时，已保留当前线路";
        }else{
          List<String> ranked=EntryLatencyPolicy.healthyByLatency(batch,freshSamples);
          if(ranked.isEmpty()){
            ok=false;
            text="本轮探测全部超时，已保留当前线路";
          }else{
            finishMaintenance(work);work=null;
            String fastest=ranked.get(0);
            int fastestDelay=EntryLatencyPolicy.delayOf(freshSamples,fastest);
            if(fastest.equals(currentEntry)){
              ok=true;
              text="测速完成 · 当前入口 "+display(currentEntry)+" 已是最低延迟（"+fastestDelay+"ms）";
            }else{
              switchingEntry=true;
              try{
                int attempts=Math.min(3,ranked.size());
                String lastFailure="";
                for(int idx=0;idx<attempts;idx++){
                  String candidate=ranked.get(idx);
                  int candDelay=EntryLatencyPolicy.delayOf(freshSamples,candidate);
                  if(candidate.equals(currentEntry)){
                    ok=true;
                    text="测速完成 · 当前入口 "+display(currentEntry)+" 已是最快可用节点（"+candDelay+"ms）";
                    break;
                  }
                  try{
                    selectVerifiedRoute(candidate,true,null,null,true);
                    ok=true;
                    text="已测速并切至最低延迟入口 · "+display(currentEntry)+"（"+candDelay+"ms）";
                    report(text);
                    break;
                  }catch(Exception switchFailure){
                    lastFailure=switchFailure.getMessage()==null?"":switchFailure.getMessage();
                    if(!verifiedRouteCurrent()){
                      if(!(switchFailure instanceof RouteTransactionFailure)){
                        stopNow(switchFailure instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);
                        if(switchFailure instanceof ExitMismatch)recoveryBlocked=true;
                      }
                      text=message==null||message.isEmpty()?(entryOnlyExit(settings)?"出口核验未通过，连接已停止":"固定出口核验未通过，连接已停止"):message;
                      break;
                    }
                  }
                }
                if(!ok&&verifiedRouteCurrent()){
                  text="测速完成（"+good+"/"+batch.size()+" 可用），但更低延迟入口未通过"+(entryOnlyExit(settings)?"出口核验":"固定出口核验")+"，已保留原线路"+(lastFailure.isEmpty()?"":"："+lastFailure);
                }
              }finally{
                switchingEntry=false;
              }
            }
          }
        }
      }catch(Exception failure){
        text=failure.getMessage()==null||failure.getMessage().isEmpty()?"批量测速已暂停，当前线路保持不变":failure.getMessage();
      }finally{
        if(work!=null)finishMaintenance(work);
        WindowNetworkState.save(context,this);
      }
      final boolean success=ok;final String detail=text;
      main.post(()->cb.done(success,detail));
    });
  }
  JSONObject entryPoolSnapshot(){
    List<String> entries;
    String subscription,current;
    synchronized(this){
      entries = new ArrayList<>(names);
      subscription = settings==null ? null : settings.optString("subscriptionUrl");
      current = currentEntry;
    }
    // Do not hold the network monitor across hashing, quality locking and JSON encoding.
    String subHash = subscription==null ? "" : hash(subscription);
    return J.obj("entries",new JSONArray(entries),"current",current==null?"":current,
        "latencies",quality.snapshotForSubscription(subHash,System.currentTimeMillis()));
  }
  /** A bounded HEAD on the current protected route after primary failure only.
   * No cookies, redirects, candidate selection, response body or application replay. */
  NetworkHealthPolicy.TargetEvidence secondaryHealth(ProbeResult primary)throws Exception{
    maintenanceCheck();if(routeBusy()||!probeCurrent(primary)||!verifiedRouteCurrent())return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;
    HttpURLConnection c=openProbeConnection(websiteUrl(),proxyPort);track(c);
    try{
      c.setRequestMethod("HEAD");c.setConnectTimeout(3000);c.setReadTimeout(3000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
      c.setRequestProperty("User-Agent","PocketChat-RouteHealth/1.6");int code=c.getResponseCode();
      maintenanceCheck();if(!probeCurrent(primary)||!verifiedRouteCurrent())return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;
      healthTargetCode=code;return NetworkHealthPolicy.response(code);
    }catch(IOException unavailable){maintenanceCheck();if(Thread.currentThread().isInterrupted()||!probeCurrent(primary)||!verifiedRouteCurrent())return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;return NetworkHealthPolicy.failure(unavailable);}
    finally{untrack(c);c.disconnect();}
  }
  String healthProbeRoute="";long healthProbeMeasurement;
  /** Explicit diagnostics request a new observation; periodic checks reuse recent UI probes. */
  void health(){health(false);}
  void health(boolean reuseRecent){
    if(!ready||starting||routeBusy())return;
    try{
      maintenanceCheck();if(!coreAlive())throw new IOException("内置网络进程已退出");
      if(exitCheckFailures>0&&!verifiedRouteCurrent())throw new IOException("网络实例已变化，请重新核验出口");
      // Backoff belongs only to the exit detector; corroborated transport failure
      // still permits candidate recovery, whose new exit must pass verification.
      ProbeResult result=currentProbe;long now=System.currentTimeMillis();
      boolean reused=reuseRecent&&probeCurrent(result)&&freshLatency(result.at,now);
      if(!reused)result=probeMeasured("FixedExit",currentEntry);
      maintenanceCheck();if(!probeCurrent(result))return;int delay=result.delay;now=System.currentTimeMillis();publishCurrentProbe(result);
      boolean assessedBefore=probeRouteKey().equals(healthProbeRoute)&&healthProbeMeasurement==result.binding.measurement;
      healthProbeRoute=probeRouteKey();healthProbeMeasurement=result.binding.measurement;
      if(delay<0){
        if(assessedBefore)return;
        healthTargetCode=0;NetworkHealthPolicy.TargetEvidence target=secondaryHealth(result);maintenanceCheck();
        NetworkHealthPolicy.Assessment assessed=NetworkHealthPolicy.assess(routeBusy(),probeCurrent(result)&&verifiedRouteCurrent(),false,target,failures);
        if(assessed.action==NetworkHealthPolicy.Action.DEFER)return;failures=assessed.consecutiveFailures;healthObservedAt=now;
        healthStatus=target==NetworkHealthPolicy.TargetEvidence.HTTP_RESPONSE?"primary-detector-unavailable":assessed.action==NetworkHealthPolicy.Action.SUSPECT?"suspect":"transport-unavailable";
        // Website restrictions/TLS ambiguity are not failed proxy quality samples.
        if(target==NetworkHealthPolicy.TargetEvidence.TRANSPORT_UNAVAILABLE)recordProbe(result,now);
        if(assessed.action==NetworkHealthPolicy.Action.RECOVER){if(settings!=null&&"manual".equals(settings.optString("entryMode")))throw new IOException("指定入口与目标网站连续连接失败，请重连或编辑网络");recoverFirstVerifiedRoute(currentEntry);maintenanceCheck();if(routeBusy())return;failures=0;healthStatus="recovered";report("已自动恢复入口 · "+display(currentEntry));}
        else if(assessed.action==NetworkHealthPolicy.Action.HEALTHY)verifyExitWhenDue(now);return;
      }
      if(!reused)recordProbe(result,now);healthStatus=exitCheckFailures>0?"reachable-verification-pending":"healthy";healthTargetCode=0;healthObservedAt=now;
      failures=0;verifyExitWhenDue(now);
      if(exitCheckFailures==0&&android.os.SystemClock.elapsedRealtime()>=nextOptimizationAt&&(lowLatency()||settings!=null&&settings.optString("entryMode").isEmpty())&&now-lastScan>=NetworkOptimizationPolicy.scanInterval(optimizationRounds)&&!backgroundIdle()){
        List<String> batch=optimizationBatch();scanSubset(batch,false,true);optimizationRounds++;
      }
      // Website hostnames are handed to the fixed SOCKS exit for remote resolution.
      // Periodically benchmarking unrelated DoH services cannot tune that resolver;
      // keep diagnostics on demand instead of competing with browser traffic.
    }catch(Exception e){if(maintenanceCancelled()&&!(e instanceof ExitMismatch)&&cancelledVerifiedRouteCurrent())return;if(!(e instanceof RouteTransactionFailure)&&!retainedFailure(e)&&!retainVerifiedRoute(e)){stopNow(e instanceof ExitMismatch?NetworkDiagnostics.Reason.EXIT_MISMATCH:NetworkDiagnostics.Reason.HEALTH_FAILED);if(e instanceof ExitMismatch)recoveryBlocked=true;report(e instanceof IOException?e.getMessage():"内置网络已停止；请检查节点与固定出口");}}
  }
  void verifyExitWhenDue(long now)throws Exception{if(now-lastVerified>=NetworkOptimizationPolicy.ACTIVE_INTERVAL&&android.os.SystemClock.elapsedRealtime()>=nextExitCheckAt)verifyExit();}
  /** Bounded observation during a reply; does not alter route, receipt or health state. */
  synchronized void diagnoseReadOnly(Callback cb){
    long now=android.os.SystemClock.elapsedRealtime();
    if(readOnlyDiagnosticQueued||now-lastReadOnlyDiagnostic<120000){main.post(()->cb.done(false,"只读网络检查正在等待下次采样"));return;}
    readOnlyDiagnosticQueued=true;lastReadOnlyDiagnostic=now;
    worker.execute(()->{boolean ok=false;String detail="连接状态尚未确认，当前操作继续保留";
      try{ExitRouteReceipt before=verifiedRoute;if(before!=null&&ready&&coreAlive()&&verifiedRouteCurrent()){
        ProbeResult sample=probeMeasured("FixedExit",currentEntry);
        if(before==verifiedRoute&&probeCurrent(sample)&&verifiedRouteCurrent()){ok=sample.delay>0;detail=ok?"当前线路探测可达；网页回复状态仍待确认":"当前线路探测未通过；已保留当前回复和连接";}
      }}catch(Exception unavailable){detail="只读网络检查暂未完成，当前操作继续保留";}
      finally{readOnlyDiagnosticQueued=false;}final boolean success=ok;final String text=detail;main.post(()->cb.done(success,text));
    });
  }
  void stop(){cancelMaintenance();worker.execute(()->stopNow(NetworkDiagnostics.Reason.REQUESTED));}
  void clearReadyState(){invalidateVerifiedRoute();ready=false;currentProbe=null;latencyReading=new JSONObject();websiteResult=new JSONObject();lastProbeDuration=0;lastProbeDurationAt=0;lastProbeEntry="";}
  boolean stopNow(){return stopNow(NetworkDiagnostics.Reason.REQUESTED);}
  boolean stopNow(NetworkDiagnostics.Reason reason){bindDiagnostics();note(NetworkDiagnostics.Event.STOP_REQUEST,reason,NetworkDiagnostics.Stage.STOP,0);if(process!=null&&process.isAlive())coreStopReason.set(reason);if(maintenanceCancelled())Thread.interrupted();clearReadyState();if(transport!=null){try{return !transport.call("stop","",reason).optBoolean("alive");}catch(Exception e){note(NetworkDiagnostics.Event.FAILURE,reason,NetworkDiagnostics.Stage.STOP,0);message="独立网络停止尚未确认";return false;}}else{if(process!=null){process.destroy();process=null;}cleanupOwnedPid();return !coreAlive();}}
  void cleanupOwnedPid(){try{File pidFile=new File(root,"core.pid");if(!pidFile.exists())return;int pid;try(FileInputStream in=new FileInputStream(pidFile)){pid=Integer.parseInt(J.text(in,32).trim());}if(pid<=1||pid==android.os.Process.myPid())return;String cmd,status;try(FileInputStream in=new FileInputStream("/proc/"+pid+"/cmdline")){cmd=J.text(in,8192);}try(FileInputStream in=new FileInputStream("/proc/"+pid+"/status")){status=J.text(in,8192);}if(cmd.contains("libmihomo.so")&&cmd.contains(root.getAbsolutePath())&&status.matches("(?s).*Uid:\\s+"+android.os.Process.myUid()+"\\s+.*"))android.os.Process.killProcess(pid);pidFile.delete();}catch(Exception ignored){}}
  static String display(String name){return name.startsWith("Entry|")?name.substring(6):name;}
  static String hash(String s){return Sha256.hash(s);}
}
