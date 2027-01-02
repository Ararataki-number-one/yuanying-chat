package local.pocketchat;

import android.app.*;import android.content.*;import android.os.*;import android.view.*;import android.widget.*;
import org.json.*;import java.util.*;import java.util.concurrent.*;

/** Lifecycle, identity-bound snapshots and operations shared by all network entry points. */
final class NetworkWorkspaceUi {
  private static final ExecutorService libraryWorker=Executors.newSingleThreadExecutor();
  private static final ThreadLocal<Object[]> UPDATED_FORMAT_CACHE=new ThreadLocal<>();
  final Activity a;
  final FrameLayout host;
  final Handler main=new Handler(Looper.getMainLooper());
  final NetworkCatalogUi catalogUi;
  final NetworkSheets sheets;
  final NetworkComposeScreen screen;
  private SubscriptionTask readTask;
  private boolean reloadPending;
  String readFailure="";
  LinearLayout root,feedbackHost;
  View box;
  NetworkCatalog catalog;
  JSONArray windows=new JSONArray();
  List<WindowNetworkState> windowStates=Collections.emptyList();
  Map<String,Integer> sourceNodeCounts=Collections.emptyMap();
  int exitCount=-1;
  int tab,filter,focus=-1;
  boolean focusPending,reading,closed;
  long lastRead;
  Runnable afterRead;

  boolean hasSnapshot(){return catalog!=null||!readFailure.isEmpty();}
  void prewarm(){if(!closed&&!reading&&!hasSnapshot())fetch();}

  NetworkWorkspaceUi(Activity a,FrameLayout host){
    this.a=a;
    this.host=host;
    catalogUi=new NetworkCatalogUi(this);
    sheets=new NetworkSheets(this);
    screen=new NetworkComposeScreen(this);
  }

  void onAppearanceChanged(){render();}
  void show(int requested){
    int before=tab;
    tab=Math.max(0,Math.min(2,requested));
    if(root==null)layout();
    else if(root.getParent()!=host){
      host.removeAllViews();
      host.addView(root,new FrameLayout.LayoutParams(-1,-1));
      render();
    }else if(before!=tab||focusPending)render();
    fetch();
  }
  void layout(){
    root=new LinearLayout(a);
    root.setOrientation(LinearLayout.VERTICAL);
    feedbackHost=DesignUi.column(a);
    root.addView(feedbackHost,new LinearLayout.LayoutParams(-1,-2));
    box=screen.content();
    root.addView(box,new LinearLayout.LayoutParams(-1,0,1));
    host.removeAllViews();
    host.addView(root,new FrameLayout.LayoutParams(-1,-1));
  }
  void setBottomInset(int height){
    // The Compose page owns its dock. Only an external footer needs extra clearance.
    if(root!=null&&root.getPaddingBottom()!=height)root.setPadding(0,0,0,height);
  }
  void select(int next){
    tab=next;
    if(a instanceof MainActivity)((MainActivity)a).hub.networkTab=next;
    filter=0;focus=-1;focusPending=false;render();
  }
  void focus(int slot){focus=slot;focusPending=true;filter=0;tab=0;render();}
  private boolean visible(){
    return a instanceof WindowHomeActivity?((WindowHomeActivity)a).networkVisible():root!=null&&root.getParent()==host;
  }
  void openEditor(int slot,boolean proxy){openEditor(slot,proxy,null);}
  void openEditor(int slot,boolean proxy,EnvironmentSpec.Identity expected){
    afterRead=()->{
      if(!active()||!visible())return;
      JSONObject item=windowItem(slot);
      if(item==null||expected!=null&&!expected.equals(WindowHomeActivity.selectionIdentity(item.optJSONObject("row"))))
        PocketGlasmioDialogs.info(a,"网络设置","环境已变化，请重新选择。");
      else if(proxy)sheets.external(item);
      else edit(item);
    };
    if(!reading)reload();
  }
  void render(){screen.invalidate();}

  /** Runs on the metadata reader. UI callbacks consume this captured identity only. */
  static void readUiMetadata(Context c,JSONArray list){readUiMetadata(c,list,null);}
  static void readUiMetadata(Context c,JSONArray list,Map<Integer,JSONObject> loadedConfigs){for(int i=0;i<list.length();i++){
    JSONObject item=list.optJSONObject(i),row=item==null?null:item.optJSONObject("row");if(row==null)continue;
    int slot=row.optInt("slot");
    NetworkCatalog.put(item,"pendingNetwork",false);item.remove("pendingConfig");item.remove("pendingAction");
    try{
      Context profile=Profiles.context(c,slot);EnvironmentSpec.Identity expected=new EnvironmentSpec.Identity(slot,row.optInt("generation"),row.optString("environmentId"));
      NetworkRegion.read(profile);
      JSONObject metadata=EnvironmentSpecRuntime.withIntent(profile,()->{
        EnvironmentSpecRuntime.requireIdentity(profile,expected);JSONObject pending=NetworkChanges.pendingStrict(profile);
        if(!NetworkChanges.identityMatches(pending,expected.json()))throw new java.io.IOException("Changed environment");
        if(pending.length()>0&&(!("apply".equals(pending.optString("action"))||"external".equals(pending.optString("action")))||pending.optJSONObject("config")==null))throw new java.io.IOException("Invalid saved candidate");
        EnvironmentSpec spec=new EnvironmentSpecRepository(profile).load();if(!spec.identity.equals(expected))throw new java.io.IOException("Changed environment");
        SharedPreferences preferences=profile.getSharedPreferences("chat",0);JSONObject marker=NetworkChanges.intent(pending);
        byte[] activeBytes=new SecretStore(profile).get("network");JSONObject activeConfig=activeBytes==null?new JSONObject():EnvironmentSpecRepository.strictObject(activeBytes);
        try{NetworkShareSelection.migrate(profile,expected,activeConfig,pending.toString(),spec);}catch(Exception unavailable){/* Sharing reports its own typed read failure; editing stays independent. */}
        JSONObject result=J.obj("available",true,"environmentId",expected.environmentId,"generation",expected.generation,"desiredRevision",spec.desiredRevision,"appliedRevision",spec.appliedRevision,"pending",pending,"candidateId",pendingCandidateId(pending,marker),"pendingReady",marker==null||"ready".equals(marker.optString("state")),"mode",preferences.getString("networkMode","external"),"currentConfig",activeConfig,"externalConfig",J.obj("proxy",preferences.getString("proxy",""),"requireExternalVpn",preferences.getBoolean("requireExternalVpn",true)),"baseline",NetworkChanges.hash(activeConfig,preferences));
        EnvironmentSpecRuntime.requireIdentity(profile,expected);return result;
      });
      JSONObject pending=metadata.optJSONObject("pending"),currentConfig=metadata.optJSONObject("currentConfig");
      NetworkCatalog.put(item,"uiMetadata",metadata);NetworkCatalog.put(item,"config",currentConfig);NetworkCatalog.put(item,"pendingNetwork",pending.length()>0);NetworkCatalog.put(item,"pendingAction",pending.optString("action"));NetworkCatalog.put(item,"pendingConfig",pending.optJSONObject("config"));
      if(loadedConfigs!=null&&currentConfig!=null)loadedConfigs.put(slot,currentConfig);
    }catch(Exception unavailable){
      JSONObject existing=item.optJSONObject("config");
      if(existing==null||existing.length()==0){
        JSONObject fallback=new SecretStore(Profiles.context(c,slot)).settings();
        NetworkCatalog.put(item,"config",fallback);
        if(loadedConfigs!=null)loadedConfigs.put(slot,fallback);
      }
      NetworkCatalog.put(item,"uiMetadata",J.obj("available",false,"environmentId",row.optString("environmentId"),"generation",row.optLong("generation")));
    }
  }}
  static final class LibrarySnapshot {
    final NetworkCatalog catalog;
    final JSONArray windows;
    final List<WindowNetworkState> windowStates;
    final Map<String,Integer> sourceNodeCounts;
    final int exitCount;
    LibrarySnapshot(NetworkCatalog catalog,JSONArray windows,List<WindowNetworkState> windowStates,Map<String,Integer> sourceNodeCounts,int exitCount){
      this.catalog=catalog;this.windows=windows;this.windowStates=windowStates;this.sourceNodeCounts=sourceNodeCounts;this.exitCount=exitCount;
    }
  }
  private static final class FetchResult {
    final LibrarySnapshot snapshot;
    final NetworkComposeScreen.PreparedDisplay prepared;
    FetchResult(LibrarySnapshot snapshot,NetworkComposeScreen.PreparedDisplay prepared){this.snapshot=snapshot;this.prepared=prepared;}
  }
  static NetworkCatalog openCatalog(Context context,SubscriptionTask task)throws Exception{
    task.check();
    NetworkCatalog catalog=new NetworkCatalog(context);
    task.check();
    if(!catalog.readError().isEmpty())throw new SubscriptionTask.Failure(catalog.readError());
    return catalog;
  }
  static <T> void readSource(Activity a,SubscriptionTask.Work<T> work,SubscriptionTask.Done<T> done){
    SubscriptionTask.start("read",SubscriptionTask.LOCAL_MS,a::runOnUiThread,work,done);
  }
  static LibrarySnapshot readLibrary(Context context,SubscriptionTask task)throws Exception{
    JSONArray list=WindowNetworkState.windows(context,false);
    task.check();
    Map<Integer,JSONObject> slotConfigs=new HashMap<>();
    readUiMetadata(context,list,slotConfigs);
    task.check();
    NetworkCatalog next=new NetworkCatalog(context,slotConfigs);
    task.check();
    long now=System.currentTimeMillis();
    List<WindowNetworkState> states=new ArrayList<>(list.length());
    for(int i=0;i<list.length();i++){
      JSONObject item=list.optJSONObject(i);
      if(item!=null)states.add(stateFor(context,item,now));
    }
    Map<String,Integer> counts=new HashMap<>();
    int exitCount=0;
    JSONArray entries=next.subscriptions(NetworkCatalog.ENTRY);
    if(entries!=null)for(int i=0;i<entries.length();i++){
      JSONObject src=entries.optJSONObject(i);
      if(src!=null)counts.put(src.optString("id"),NetworkSourceSelection.names(src).size());
    }
    JSONArray exits=next.subscriptions(NetworkCatalog.EXIT);
    if(exits!=null)for(int i=0;i<exits.length();i++){
      JSONObject src=exits.optJSONObject(i);
      if(src!=null){
        counts.put(src.optString("id"),NetworkSourceSelection.names(src).size());
        exitCount+=NetworkCatalogUi.selectableExitNodesCount(src);
      }
    }
    JSONArray manual=next.exits();
    if(manual!=null)exitCount+=manual.length();
    return new LibrarySnapshot(next,list,Collections.unmodifiableList(states),Collections.unmodifiableMap(counts),exitCount);
  }
  void fetch(){
    if(closed||reading||lastRead!=0&&SystemClock.elapsedRealtime()-lastRead<1800)return;
    reading=true;lastRead=SystemClock.elapsedRealtime();
    final int reqTab=tab,reqFilter=filter,reqFocus=focus;
    readTask=SubscriptionTask.start("read",SubscriptionTask.LOCAL_MS,main::post,task->{
      LibrarySnapshot snap=readLibrary(a,task);
      task.check();
      boolean english=AppLanguage.english(a);
      NetworkComposeScreen.PreparedDisplay prepared=screen.buildPreparedDisplay(
          snap.catalog,snap.windows,snap.windowStates,snap.sourceNodeCounts,snap.exitCount,
          "",reqTab,reqFilter,reqFocus,english);
      return new FetchResult(snap,prepared);
    },(result,error)->{
      reading=false;readTask=null;
      if(!active())return;
      // An intervening publication invalidates this snapshot, including its refresh flags.
      if(reloadPending){reloadPending=false;reload();return;}
      Runnable done=afterRead;afterRead=null;
      readFailure=error;
      if(result!=null){
        catalog=result.snapshot.catalog;
        windows=result.snapshot.windows;
        windowStates=result.snapshot.windowStates;
        sourceNodeCounts=result.snapshot.sourceNodeCounts;
        exitCount=result.snapshot.exitCount;
        screen.commitPrepared(result.prepared);
      }else{
        screen.invalidate();
      }
      if(done!=null&&visible()){
        if(error.isEmpty())done.run();
        else PocketGlasmioDialogs.info(a,"无法读取环境",error);
      }
    });
  }
  void reload(){if(reading){reloadPending=true;return;}lastRead=0;fetch();}
  void close(){
    closed=true;
    if(readTask!=null)readTask.cancel();
    // Already posted subscription callbacks also own refresh-token cleanup.
    // Their lifecycle checks suppress all view updates after close.
  }
  private static JSONObject copyShallow(JSONObject source){
    JSONObject copy=new JSONObject();
    if(source==null)return copy;
    Iterator<String> keys=source.keys();
    while(keys.hasNext()){
      String key=keys.next();
      try{copy.put(key,source.opt(key));}catch(JSONException ignored){}
    }
    return copy;
  }
  WindowNetworkState state(JSONObject item){return stateFor(a,item,System.currentTimeMillis());}
  static WindowNetworkState stateFor(Context context,JSONObject item,long now){JSONObject row=item.optJSONObject("row"),stored=item.optJSONObject("runtime"),runtime=copyShallow(stored);boolean live=item.optBoolean("live");JSONObject metadata=item.optJSONObject("uiMetadata");if(metadata!=null&&metadata.optBoolean("available")&&row.optString("environmentId").equals(metadata.optString("environmentId"))&&row.optLong("generation")==metadata.optLong("generation")){NetworkCatalog.put(runtime,"uiDesiredRevision",metadata.optLong("desiredRevision"));NetworkCatalog.put(runtime,"uiAppliedRevision",metadata.optLong("appliedRevision"));}NetworkCatalog.put(runtime,"uiLive",live);return new WindowNetworkState(context,row,item.optJSONObject("config"),runtime,live,now);}
  /** Only replace empty placeholders; observations and pending work keep their full detail. */
  static boolean setupOnly(WindowNetworkState state,JSONObject item){
    JSONObject meta=metadata(item);
    return "未配置".equals(state.state)&&!state.connected&&state.ip.isEmpty()&&state.region.isEmpty()
      &&"延迟未测".equals(state.latency)&&runningConfiguration(state)==null&&!item.optBoolean("pendingNetwork")
      &&meta.optBoolean("available")&&!state.environmentId.isEmpty()&&state.environmentId.equals(meta.optString("environmentId"))
      &&state.environmentGeneration==meta.optLong("generation",-1);
  }
  String windowSubline(WindowNetworkState state){
    JSONObject running=runningConfiguration(state);if(running==null)return "未运行".equals(state.state)?"当前没有运行线路":"运行线路待确认";
    if(!"internal".equals(running.optString("mode")))return "运行线路 · "+externalName(running);
    return "运行线路 · "+entryModeLabel(running.optString("entryMode"))+(running.optBoolean("verified")?" · 出口已核验":" · 出口核验未完成");
  }
  static String entryModeLabel(String mode){return NetworkOptimizationPolicy.label(mode);}
  static JSONObject runningConfiguration(WindowNetworkState state){JSONObject value=state.runtime.optJSONObject("runningConfiguration");long at=state.runtime.optLong("at");return state.runtime.optBoolean("uiLive")&&at>0&&state.now>=at-60000&&state.now-at<45000&&value!=null&&!state.environmentId.isEmpty()&&state.environmentId.equals(value.optString("environmentId"))&&state.environmentGeneration==value.optLong("generation",-1)&&!value.optString("mode").isEmpty()&&!value.optString("configurationFingerprint").isEmpty()?value:null;}
  static String displayEntry(JSONObject config){String entry=config.optString("entry");return entry.isEmpty()?"入口待确认":nodeName(entry);}
  static String displayExit(JSONObject config){if(NetworkRoutePolicy.isEntryOnlyExit(config.optString("exitSource")))return "入口直出（无固定出口）";String exit=config.optString("exitName");if("subscription".equals(config.optString("exitSource")))exit=config.optString("exitNodeName",exit);if(exit.isEmpty())exit=config.optString("exitHost");return exit.isEmpty()?"固定出口待确认":nodeName(exit);}
  static String externalName(JSONObject config){Object proxy=config.opt("proxy");return Boolean.TRUE.equals(proxy)||proxy instanceof String&&!((String)proxy).isEmpty()?"应用专用代理":"手机网络 / VPN";}
  static JSONObject metadata(JSONObject item){JSONObject value=item==null?null:item.optJSONObject("uiMetadata");return value==null?new JSONObject():value;}
  static String version(long value){return value>0?"v"+value:"待确认";}
  static String metadataSummary(JSONObject item){
    JSONObject meta=metadata(item);
    if(!meta.optBoolean("available"))return "配置状态暂时无法读取";
    return meta.optLong("appliedRevision")>0?"已保存配置 · 网页已生效":"配置已保存 · 等待应用到网页";
  }
  static String pendingCandidateId(JSONObject pending,JSONObject marker){return marker==null?pending.length()==0?"":"legacy:"+NativeNetwork.hash(pending.toString()):marker.optString("id");}
  static String pendingSummary(JSONObject item){JSONObject config=item.optJSONObject("pendingConfig");if(!metadata(item).optBoolean("pendingReady",true))return "保存状态待恢复";if(config==null)return "配置待确认";if("external".equals(item.optString("pendingAction")))return externalName(config);if(NetworkRoutePolicy.isEntryOnlyExit(config.optString("exitSource")))return entryModeLabel(config.optString("entryMode"))+" · "+displayEntry(config)+"（仅入口）";return entryModeLabel(config.optString("entryMode"))+" · "+displayEntry(config)+" → "+displayExit(config);}
  static String exitCountry(JSONObject config){
    String name="subscription".equals(config.optString("exitSource"))?config.optString("exitNodeName",config.optString("exitName")):config.optString("exitName");
    return NetworkCountryHint.code(name,config.optString("exitRegion"));
  }
  static String sourceCountry(JSONObject source){
    return source==null||source.optBoolean("stale")?"":NetworkCountryHint.commonCode(NetworkSourceSelection.names(source));
  }
  JSONObject windowItem(int slot){for(int i=0;i<windows.length();i++){JSONObject item=windows.optJSONObject(i);if(item!=null&&item.optJSONObject("row").optInt("slot",-1)==slot)return item;}return null;}
  boolean matches(WindowNetworkState s){return filter==0||filter==1&&s.connected||filter==2&&!s.connected;}
  static String roleName(String role){return NetworkCatalog.EXIT.equals(role)?"出口":"入口";}
  static String nodeName(String name){return name.startsWith("Entry|")?name.substring(6):name.startsWith("Exit|")?name.substring(5):name;}
  static boolean hasCurrentCacheMetadata(JSONObject source){return NetworkCatalogUi.hasCurrentCacheMetadata(source);}
  boolean references(JSONObject config,String role,String id){
    if(config==null)return false;String field=NetworkCatalog.EXIT.equals(role)?"exitSubscriptionId":"entrySubscriptionId";
    if(NetworkCatalog.EXIT.equals(role)&&!"subscription".equals(config.optString("exitSource")))return false;
    String ref=config.optString(field);if(ref.isEmpty()&&NetworkCatalog.ENTRY.equals(role))ref=NativeNetwork.hash(config.optString("subscriptionUrl"));
    JSONObject source=catalog.subscription(role,ref);return source!=null&&id.equals(source.optString("id"));
  }
  boolean manualReference(JSONObject config,String id){
    if(config==null||"subscription".equals(config.optString("exitSource"))||NetworkRoutePolicy.isEntryOnlyExit(config.optString("exitSource")))return false;
    JSONObject row=catalog.exit(config.optString("exitLibraryId",NetworkCatalog.exitId(config)));return row!=null&&id.equals(row.optString("id"));
  }
  int uses(String id){return referenceCount(null,id);}
  int sourceUses(String role,String id){return referenceCount(role,id);}
  int referenceCount(String role,String id){
    int n=0;for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i),config=item.optJSONObject("config"),pending=item.optJSONObject("pendingConfig");
      if(role==null?(manualReference(config,id)||manualReference(pending,id)):(references(config,role,id)||references(pending,role,id)))n++;
    }return n;
  }
  String updated(long at){
    if(at<=0)return "未记录";
    Calendar now=Calendar.getInstance(),date=Calendar.getInstance();date.setTimeInMillis(at);
    boolean today=now.get(Calendar.YEAR)==date.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==date.get(Calendar.DAY_OF_YEAR);
    Locale locale=Locale.getDefault();
    Object[] cached=UPDATED_FORMAT_CACHE.get();
    java.text.SimpleDateFormat todayFmt,otherFmt;
    if(cached!=null&&locale.equals(cached[0])){
      todayFmt=(java.text.SimpleDateFormat)cached[1];
      otherFmt=(java.text.SimpleDateFormat)cached[2];
    }else{
      todayFmt=new java.text.SimpleDateFormat("'今天' HH:mm",locale);
      otherFmt=new java.text.SimpleDateFormat("MM-dd HH:mm",locale);
      UPDATED_FORMAT_CACHE.set(new Object[]{locale,todayFmt,otherFmt});
    }
    return (today?todayFmt:otherFmt).format(new Date(at));
  }
  void openChat(int slot){if(a instanceof MainActivity&&slot==Profiles.slot(a)){((MainActivity)a).hub.select(AppHub.CHAT);return;}a.startActivity(EnvironmentOverviewUi.opening(a,slot));}
  boolean diagnosticWindowCurrent(WindowNetworkState window){
    for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i),row=item==null?null:item.optJSONObject("row");
      if(row!=null&&row.optInt("slot",-1)==window.slot)return !window.environmentId.isEmpty()
        &&window.environmentId.equals(row.optString("environmentId"))&&window.environmentGeneration==row.optLong("generation")
        &&row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting");
    }return false;
  }
  static final class EditorSession {
    final NetworkDraft draft;
    final Runnable refresh;
    JSONObject operationResult;
    boolean completed;
    EditorSession(NetworkDraft draft,Runnable refresh){this.draft=draft;this.refresh=refresh;}
  }
  static String editingContext(JSONObject item,boolean pending){
    String summary=metadataSummary(item);
    if(pending){
      return metadata(item).optLong("appliedRevision")>0?"待应用配置 · 保存后将切换网页线路":summary;
    }
    return summary+(item.optBoolean("pendingNetwork")?"\n另有待应用配置，保存后将替换它。":"");
  }
  static EnvironmentSpec.Identity identity(WindowNetworkState expected){return new EnvironmentSpec.Identity(expected.slot,(int)expected.environmentGeneration,expected.environmentId);}
  static JSONObject operationResult(WindowNetworkState expected,JSONObject snapshot){JSONObject result=snapshot==null?null:snapshot.optJSONObject("operationResult");return result!=null&&!expected.environmentId.isEmpty()&&expected.environmentId.equals(result.optString("environmentId"))&&expected.environmentGeneration==result.optLong("generation",-1)?result:null;}
  static String operationText(JSONObject result,String message){
    if(result==null)return "操作结果待确认"+(message==null||message.isEmpty()?"":"\n"+message);
    String save=result.optString("saveState"),application=result.optString("applicationState"),scope=result.optString("scope"),title;
    if("uncertain".equals(save))title="保存结果待确认";
    else if("failed".equals(save))title="未能保存";
    else if("superseded".equals(save)||"superseded".equals(application))title="已由较新的设置替换";
    else if("cancelled".equals(application))title="待应用设置已取消";
    else if("pending".equals(application))title="等待应用";
    else if("applying".equals(application))title="连接中";
    else if("applied".equals(application))title="session".equals(scope)||"core".equals(scope)||"chromium-route".equals(scope)?"已应用":"等待应用";
    else if("failed".equals(application))title="verified".equals(result.optString("rollbackState"))?"应用失败，仍使用原线路":"stopped".equals(result.optString("rollbackState"))?"应用失败，当前未连接":"应用失败，线路状态待确认";
    else if("saved-unconfirmed".equals(application))title="已保存 · 核验未完成";
    else title="saved".equals(save)?"已保存 · 应用状态待确认":"操作结果待确认";
    String detail=result.optString("message");if(detail.isEmpty())detail=message==null?"":message;
    return title+(detail.isEmpty()||detail.equals(title)?"":"\n"+detail);
  }
  EditorSession edit(JSONObject item){return sheets.edit(item,false);}
  EditorSession editInternal(JSONObject item){return sheets.edit(item,true);}
  void networkMode(int slot){openEditor(slot,false);}
  interface PoolCompletion { void done(boolean ok,String message); }
  boolean active(){return !closed&&!a.isDestroyed()&&!a.isFinishing();}
  static void libraryWork(Runnable task){libraryWorker.execute(task);}
}
