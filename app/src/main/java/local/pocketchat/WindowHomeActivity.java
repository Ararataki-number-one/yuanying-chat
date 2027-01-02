package local.pocketchat;

import android.app.*;
import android.content.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Native environment workspace. Metadata management never needs an account session. */
public class WindowHomeActivity extends ThemedActivity {
  public static final String EXTRA_HUB_TAB="hubTab",EXTRA_NETWORK_SLOT="networkSlot";
  static final String EXTRA_START_LUMA_QR="startLumaQr";
  static final int REQUEST_LUMA_QR=0x2851;
  private HomeWorkbenchScreen screen;
  private boolean resumed;
  private SavedFileActions fileActions;
  private Bundle savedDownloadState;
  DownloadsComposeScreen downloads;
  NetworkWorkspaceUi networkUi;
  SettingsComposeScreen settings;
  ExtensionsComposeScreen extensions;
  private String lastRenderedSnapshotKey="";
  private long lastRecentMinuteBucket=-1L;
  private static final ThreadLocal<Object[]> RECENT_FORMAT_CACHE=new ThreadLocal<>();
  final EnvironmentWorkbench workbench=new EnvironmentWorkbench(this);
  final List<JSONObject> shown=new ArrayList<>(),maintenance=new ArrayList<>();
  final List<String> filters=new ArrayList<>();
  static final String FILTER_FAVORITE="__favorite__";
  String activeFilter="",notice="";
  boolean noticeError;
  int indexed=-1;
  private Runnable clearNoticeTask;
  boolean selecting,preparing;
  final Map<Integer,EnvironmentSpec.Identity> selectedEnvironments=new LinkedHashMap<>();
  final Set<Integer> selectedIds=Collections.unmodifiableSet(selectedEnvironments.keySet());
  final List<Integer> visibleIds=new ArrayList<>();
  final Handler handler=new Handler(Looper.getMainLooper());
  static final String SNAPSHOT_READ_PROBLEM="环境记录暂时无法读取，请稍后重试";
  volatile boolean detailedCards;
  boolean workspaceVisible,snapshotReadIssue;
  EnvironmentHomeSnapshot snapshot;
  EnvironmentRefreshQueue<EnvironmentHomeSnapshot> snapshotQueue;
  final java.util.concurrent.ExecutorService snapshotWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread thread=new Thread(r,"environment-workspace-read");thread.setDaemon(true);return thread;});
  List<BrowserHomePresets.CustomSite> cachedCustomHomes=Collections.emptyList();
  final Runnable update=new Runnable(){public void run(){if(!workspaceVisible)return;if(snapshotQueue!=null)snapshotQueue.request();handler.postDelayed(this,3000);}};
  private final Runnable deferredIndexRefresh=()->{if(workspaceVisible&&!isDestroyed()&&!isFinishing())refreshIndex();};
  private boolean networkPrewarmed;
  private final Runnable deferredNetworkPrewarm=()->{if(resumed&&!isDestroyed()&&!isFinishing()&&!networkVisible())ensureNetworkUi().prewarm();};
  private final Runnable deferredNetworkRefresh=()->{if(networkVisible()&&!isDestroyed()&&!isFinishing())ensureNetworkUi().fetch();};
  void requestSnapshot(){if(snapshotQueue!=null)snapshotQueue.request();}
  void renderCached(){if(workspaceVisible&&snapshot!=null)renderSnapshot(snapshot);}



  int dp(int n){return DesignUi.dp(this,n);}
  void invalidateScreen(){if(screen!=null)screen.refresh();}
  void showProblem(String message){showNotice(message,true);}
  void showNotice(String message,boolean error){
    if(clearNoticeTask!=null)handler.removeCallbacks(clearNoticeTask);
    snapshotReadIssue=error&&SNAPSHOT_READ_PROBLEM.equals(message);
    notice=message==null?"":message;
    noticeError=error;
    invalidateScreen();
    if(!error&&!notice.isEmpty()){
      clearNoticeTask=()->showNotice("",false);
      handler.postDelayed(clearNoticeTask,3200L);
    }
  }

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    fileActions=SavedFileActions.restore(this,state);
    if(fileActions==null)fileActions=new SavedFileActions(this);
    if(state!=null)savedDownloadState=new Bundle(state);
    int initial=state==null?getIntent().getIntExtra(EXTRA_HUB_TAB,AppHub.ENVIRONMENTS)
        :state.getInt(EXTRA_HUB_TAB,AppHub.ENVIRONMENTS);
    screen=new HomeWorkbenchScreen(this,validTab(initial));
    if(state==null)focusFrom(getIntent());
    if(state==null)handleLumaIntent(getIntent());
    setContentView(screen.view());
    Context workspaceContext=Profiles.global(this);
    snapshotQueue=new EnvironmentRefreshQueue<>(snapshotWorker,task->handler.post(task),
        ()->EnvironmentHomeSnapshot.read(workspaceContext),
        value->{screen.finishRefresh();acceptSnapshot(value);},
        error->{screen.finishRefresh();if(workspaceVisible)showProblem(SNAPSHOT_READ_PROBLEM);});

    // This small workspace always shows every eligible environment. Old saved
    // searches and views must never silently hide a card on this page.
    if(state!=null){
      workbench.restore(state);
      selecting=state.getBoolean("selecting");
      int[] ids=state.getIntArray("selectedIds");
      int[] generations=state.getIntArray("selectedGenerations");
      String[] environments=state.getStringArray("selectedEnvironmentIds");
      // A slot from older saved state cannot prove which environment was selected.
      if(selecting&&ids!=null&&generations!=null&&environments!=null&&ids.length==generations.length&&ids.length==environments.length){
        for(int i=0;i<ids.length;i++){
          if(environments[i]==null)continue;
          try{selectedEnvironments.put(ids[i],new EnvironmentSpec.Identity(ids[i],generations[i],environments[i]));}
          catch(IllegalArgumentException invalidIdentity){}
        }
      }
    }
    // The first visible(true) starts the queue. No work is needed before onResume.
  }
  DownloadsComposeScreen ensureDownloads(){
    if(downloads==null){
      downloads=new DownloadsComposeScreen(this,fileActions,savedDownloadState);
      savedDownloadState=null;
    }
    return downloads;
  }
  NetworkWorkspaceUi ensureNetworkUi(){
    if(networkUi==null)networkUi=new NetworkWorkspaceUi(this,null);
    return networkUi;
  }
  SettingsComposeScreen ensureSettings(){
    if(settings==null)settings=new SettingsComposeScreen(this);
    return settings;
  }
  ExtensionsComposeScreen ensureExtensions(){
    if(extensions==null)extensions=new ExtensionsComposeScreen(this);
    return extensions;
  }
  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    state.putInt(EXTRA_HUB_TAB,screen.getTab());
    fileActions.saveState(state);
    if(downloads!=null)downloads.save(state);
    else if(savedDownloadState!=null){
      state.putInt("filter",savedDownloadState.getInt("filter",0));
      state.putString("downloadAnchor",savedDownloadState.getString("downloadAnchor",""));
      state.putString("downloadCollection",savedDownloadState.getString("downloadCollection","[]"));
      state.putBoolean("downloadCollecting",savedDownloadState.getBoolean("downloadCollecting",false));
    }
    workbench.save(state);
    state.putBoolean("selecting",selecting);
    state.putIntArray("selectedIds",selectedIds.stream().mapToInt(Integer::intValue).toArray());
    state.putIntArray("selectedGenerations",selectedEnvironments.values().stream().mapToInt(id->id.generation).toArray());
    state.putStringArray("selectedEnvironmentIds",selectedEnvironments.values().stream().map(id->id.environmentId).toArray(String[]::new));
  }
  private static int validTab(int tab){
    return tab>=AppHub.DOWNLOADS&&tab<=AppHub.EXTENSIONS?tab:AppHub.ENVIRONMENTS;
  }
  private void focusFrom(Intent intent){
    if(screen.getTab()!=AppHub.NETWORK)return;
    int slot=intent.getIntExtra(EXTRA_NETWORK_SLOT,intent.getIntExtra("slot",-1));
    if(slot>=0&&slot<Profiles.MAX)ensureNetworkUi().focus(slot);
  }
  boolean networkVisible(){return resumed&&screen.getTab()==AppHub.NETWORK;}
  void selectTab(int target){
    if(target==AppHub.CHAT){
      long ticket=++actionGeneration;
      snapshotWorker.execute(()->{
        int slot=AppSettings.recentSlot(this);
        JSONObject row=slot<0?null:ProfileCatalog.get(this).item(slot);
        handler.post(()->{
          if(!resumed||isDestroyed()||ticket!=actionGeneration||AppLockManager.shieldVisible())return;
          if(row!=null)workbench.openBrowser(row);
          else {selectTab(AppHub.ENVIRONMENTS);showProblem("请先创建或选择一个环境");}
        });
      });
      return;
    }
    int next=validTab(target);
    if(next==screen.getTab())return;
    if(screen.getTab()==AppHub.NETWORK&&networkUi!=null)networkUi.afterRead=null;
    actionGeneration++;
    screen.select(next);
    updateVisibility(false);
  }
  private void updateVisibility(boolean fromResume){
    int tab=screen.getTab();
    workspaceVisible=resumed&&tab==AppHub.ENVIRONMENTS;
    handler.removeCallbacks(update);
    handler.removeCallbacks(deferredIndexRefresh);
    handler.removeCallbacks(deferredNetworkRefresh);
    snapshotQueue.visible(workspaceVisible);
    if(workspaceVisible){
      handler.postDelayed(deferredIndexRefresh,900L);
      renderCached();
      handler.postDelayed(update,3000);
    }else screen.finishRefresh();
    if(resumed&&tab==AppHub.DOWNLOADS)ensureDownloads().resume();else if(downloads!=null)downloads.pause();
    if(networkVisible()){
      handler.removeCallbacks(deferredNetworkPrewarm);
      NetworkWorkspaceUi net=ensureNetworkUi();
      if(fromResume){
        net.reload();
      }else if(net.hasSnapshot()){
        net.render();
        handler.postDelayed(deferredNetworkRefresh,420L);
      }else{
        net.fetch();
      }
    }
    if(resumed&&tab==AppHub.SETTINGS){
      ensureSettings().refresh();
      Context app=Profiles.global(this);
      snapshotWorker.execute(()->AppUpdates.schedule(app));
    }
    if(resumed&&tab==AppHub.EXTENSIONS){ensureExtensions().refresh();}
  }
  @Override protected void onResume(){
    super.onResume();resumed=true;updateVisibility(true);
  }
  @Override protected void onPause(){
    resumed=false;updateVisibility(false);super.onPause();
  }
  void switchToPcSyncTab(){
    if(screen!=null){
      selectTab(AppHub.ENVIRONMENTS);
      screen.selectSpaceSection(1);
    }
  }
  void startDeviceLinkQrScan(){
    if(isFinishing()||isDestroyed())return;
    try{
      startActivityForResult(new Intent(this,QrScanActivity.class),REQUEST_LUMA_QR);
    }catch(RuntimeException unavailable){
      DeviceLinkComposeSheets.showPastePairUriSheet(this,"");
    }
  }
  private void handleLumaIntent(Intent intent){
    if(intent==null)return;
    if(intent.getBooleanExtra(EXTRA_START_LUMA_QR,false)){
      intent.removeExtra(EXTRA_START_LUMA_QR);
      handler.post(this::startDeviceLinkQrScan);
    }
  }
  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(request==SavedFileActions.EXPORT&&fileActions!=null)fileActions.result(result,data);
    else if(request==REQUEST_LUMA_QR&&result==RESULT_OK&&data!=null){
      String raw=data.getStringExtra(QrScanActivity.EXTRA_RESULT);
      QrScanPolicy.Result parsed=QrScanPolicy.classify(raw);
      if(parsed.kind==QrScanPolicy.Kind.LUMA_PAIR){
        switchToPcSyncTab();
        DeviceLinkComposeSheets.showPastePairUriSheet(this,parsed.rawText);
      }else if(raw!=null&&!raw.trim().isEmpty()){
        showProblem("未检测到 LumaBrowse 设备配对二维码");
      }
    }
  }
  @Override protected void onDestroy(){
    workspaceVisible=false;
    handler.removeCallbacksAndMessages(null);
    snapshotQueue.close();snapshotWorker.shutdown();
    if(downloads!=null)downloads.close();
    if(fileActions!=null)fileActions.close();
    if(networkUi!=null)networkUi.close();
    super.onDestroy();
  }
  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);setIntent(intent);
    int target=validTab(intent.getIntExtra(EXTRA_HUB_TAB,AppHub.ENVIRONMENTS));
    if(target==AppHub.NETWORK){
      int slot=intent.getIntExtra(EXTRA_NETWORK_SLOT,intent.getIntExtra("slot",-1));
      if(slot>=0&&slot<Profiles.MAX)ensureNetworkUi().focus(slot);
    }
    if(target!=screen.getTab())selectTab(target);
    else if(resumed)updateVisibility(true);
    handleLumaIntent(intent);
  }
  @Override protected void onAppearanceChanged(){renderCached();}

  void refreshIndex(){
    PocketMemoryStore.refresh(this,total->{
      if(!isDestroyed()&&indexed!=total){indexed=total;invalidateScreen();}
    });
  }
  @Override public void onConfigurationChanged(android.content.res.Configuration config){
    super.onConfigurationChanged(config);
    renderCached();
  }
  Set<Integer> live(){return snapshot==null?Collections.emptySet():snapshot.running;}
  static boolean matches(JSONObject row,String query,String group){
    if(group!=null&&!group.equals(row.optString("group")))return false;
    return EnvironmentWorkspacePolicy.matches(row,query);
  }
  static String recentUse(long opened,long now){
    if(opened<=0)return "尚未打开";
    long elapsed=Math.max(0,now-opened);
    if(elapsed<60000)return "刚刚";
    if(elapsed<3600000)return elapsed/60000+" 分钟前";
    if(elapsed<86400000)return elapsed/3600000+" 小时前";
    if(elapsed<604800000)return elapsed/86400000+" 天前";
    Locale locale=Locale.getDefault();
    Object[] cached=RECENT_FORMAT_CACHE.get();
    java.text.SimpleDateFormat fmt;
    if(cached!=null&&locale.equals(cached[0])){
      fmt=(java.text.SimpleDateFormat)cached[1];
    }else{
      fmt=new java.text.SimpleDateFormat("MM-dd HH:mm",locale);
      RECENT_FORMAT_CACHE.set(new Object[]{locale,fmt});
    }
    return fmt.format(new Date(opened));
  }
  static String networkStatus(JSONObject row,boolean active,boolean fresh){return EnvironmentPresentation.network(row,active,fresh);}
  void acceptSnapshot(EnvironmentHomeSnapshot value){
    if(!workspaceVisible||isDestroyed()||isFinishing())return;
    boolean hadIssue=snapshotReadIssue;
    if(hadIssue)showProblem("");
    long now=System.currentTimeMillis();
    boolean hasRecentRow=false;
    for(int i=0;i<value.rows.length();i++){
      JSONObject row=value.rows.optJSONObject(i);
      if(row==null||!EnvironmentWorkspacePolicy.eligible(row))continue;
      long opened=row.optLong("opened");
      if(opened>0&&now-opened<86400000L){hasRecentRow=true;break;}
    }
    long minuteBucket=hasRecentRow?(now/60000L):-1L;
    String liveKey=workbench.liveStateFingerprint(value,now);
    boolean unchanged=!hadIssue&&snapshot!=null&&snapshot.fingerprint.equals(value.fingerprint)
        &&liveKey.equals(lastRenderedSnapshotKey)&&minuteBucket==lastRecentMinuteBucket;
    snapshot=value;
    detailedCards=value.detailed;
    DesignUi.Stars.setting(value.stars);
    if(!unchanged){
      lastRenderedSnapshotKey=liveKey;
      lastRecentMinuteBucket=minuteBucket;
      renderSnapshot(value);
    }
    if(!networkPrewarmed&&!networkVisible()){
      networkPrewarmed=true;
      handler.postDelayed(deferredNetworkPrewarm,1400L);
    }
  }
  void refresh(){requestSnapshot();renderCached();if(workspaceVisible)refreshIndex();}
  void renderSnapshot(EnvironmentHomeSnapshot value){
    Map<Integer,EnvironmentSpec.Identity> created=new HashMap<>();
    List<JSONObject> all=new ArrayList<>();
    filters.clear();shown.clear();maintenance.clear();visibleIds.clear();
    for(int i=0;i<value.rows.length();i++){
      JSONObject row=value.rows.optJSONObject(i);
      if(row.optBoolean("resetting")||row.optBoolean("deleting"))maintenance.add(row);
      EnvironmentSpec.Identity id=selectionIdentity(row);
      if(id==null)continue;
      created.put(id.slot,id);
      all.add(row);
      String group=row.optString("group").trim();
      if(!group.isEmpty()&&!filters.contains(group))filters.add(group);
      if(row.optBoolean("favorite")&&!filters.contains(FILTER_FAVORITE))filters.add(0,FILTER_FAVORITE);
    }
    selectedEnvironments.entrySet().removeIf(e->!e.getValue().equals(created.get(e.getKey())));
    if(!filters.contains(activeFilter))activeFilter="";
    if(!filters.isEmpty())filters.add(0,"");
    for(JSONObject row:all){
      if(activeFilter.isEmpty()||(FILTER_FAVORITE.equals(activeFilter)?row.optBoolean("favorite"):
          activeFilter.equals(row.optString("group").trim()))){
        shown.add(row);
        visibleIds.add(row.optInt("slot"));
      }
    }
    cachedCustomHomes=value.customHomes;
    workbench.render(all,shown,value,System.currentTimeMillis());
    invalidateScreen();
  }
  void renderMaintenance(JSONObject row){
    int id=row.optInt("slot");
    if(row.optBoolean("deleting")){
      try{startDelete(new EnvironmentSpec.Identity(id,row.optInt("generation"),row.getString("environmentId")));}
      catch(Exception invalid){showProblem("删除环境已变化，请刷新列表");}
    }else if(row.optBoolean("resetting"))startReset(id,row.optInt("generation")-1,row.optString("environmentId"));
  }
  static void setText(TextView view,String text){if(!android.text.TextUtils.equals(view.getText(),text))view.setText(text);}
  private long actionGeneration;
  void checkedAction(JSONObject expected,java.util.concurrent.Callable<Runnable> prepare){
    EnvironmentSpec.Identity id=selectionIdentity(expected);
    if(id==null)return;
    long generation=++actionGeneration;
    snapshotWorker.execute(()->{
      Runnable result=null;
      try{result=ProfileCatalog.get(this).withIdentity(id,prepare::call);}catch(Exception ignored){}
      Runnable ready=result;
      handler.post(()->{
        if(generation!=actionGeneration||isDestroyed()||isFinishing()||!resumed||AppLockManager.shieldVisible())return;
        if(ready==null){showProblem("环境已变化，请刷新后重新选择");return;}
        ready.run();
      });
    });
  }

  void openExpected(JSONObject expected,String action,boolean overview){
    checkedAction(expected,()->{
      if("network".equals(action)||"networkPage".equals(action)||"proxy".equals(action)){
        EnvironmentSpec.Identity id=selectionIdentity(expected);
        return ()->{
          selectTab(AppHub.NETWORK);
          NetworkWorkspaceUi ui=ensureNetworkUi();
          ui.focus(id.slot);
          if(!"networkPage".equals(action))ui.openEditor(id.slot,"proxy".equals(action),id);
        };
      }
      Intent intent=EnvironmentSwitcherUi.prepare(this,expected,action,overview);
      return intent==null?null:()->startActivity(intent);
    });
  }

  void setSelecting(boolean value){
    selecting=value;if(!value)selectedEnvironments.clear();renderCached();
  }
  static EnvironmentSpec.Identity selectionIdentity(JSONObject row){
    if(!EnvironmentWorkspacePolicy.eligible(row))return null;
    try{return new EnvironmentSpec.Identity(row.optInt("slot",-1),row.optInt("generation",-1),row.optString("environmentId"));}
    catch(IllegalArgumentException invalidIdentity){return null;}
  }
  void toggleSelection(JSONObject row){
    EnvironmentSpec.Identity identity=selectionIdentity(row);
    if(identity==null)return;
    selecting=true;
    if(identity.equals(selectedEnvironments.get(identity.slot)))selectedEnvironments.remove(identity.slot);
    else selectedEnvironments.put(identity.slot,identity);
    renderCached();
  }
  void selectVisible(){
    if(visibleIds.isEmpty()||snapshot==null)return;
    selecting=true;
    if(selectedIds.containsAll(visibleIds))selectedEnvironments.keySet().removeAll(visibleIds);
    else for(int i=0;i<snapshot.rows.length();i++){
      EnvironmentSpec.Identity identity=selectionIdentity(snapshot.rows.optJSONObject(i));
      if(identity!=null&&visibleIds.contains(identity.slot))selectedEnvironments.put(identity.slot,identity);
    }
    renderCached();
  }
  void batchFavorite(boolean favorite){
    if(selectedIds.isEmpty())return;
    List<EnvironmentSpec.Identity> selection=new ArrayList<>(selectedEnvironments.values());
    snapshotWorker.execute(()->{
      int changed=ProfileCatalog.get(this).favorites(selection,favorite);
      handler.post(()->{if(!isDestroyed())finishSelectionUpdate(changed,selection.size());});
    });
  }
  void finishSelectionUpdate(int changed,int expected){
    refresh();
    if(changed<expected)showProblem(changed==0?"所选环境已变化，请刷新后重新选择":"部分环境已变化，已更新仍匹配的环境");
  }
  void batchGroup(){EnvironmentDialogsUi.showBatchGroup(this);}
  void menu(JSONObject expected){
    checkedAction(expected,()->{
      JSONObject row=ProfileCatalog.get(this).item(expected.optInt("slot"));
      EnvironmentSpec.Identity shown=selectionIdentity(row);
      return shown==null?null:()->HomeManagementSheets.menu(this,row,shown,()->resetEnvironment(row),()->deleteEnvironment(row));
    });
  }
  void saveMenuChoice(ProfileCatalog catalog,EnvironmentSpec.Identity shown,ProfileCatalog.IdentityAction<Boolean> change){
    snapshotWorker.execute(()->{
      try{
        if(catalog.withIdentity(shown,change)){handler.post(()->{if(!isDestroyed())refresh();});return;}
      }catch(Exception unavailable){}
      handler.post(()->{if(!isDestroyed())showProblem("环境已变化或暂时无法保存，请重新选择");});
    });
  }
  void startReset(int id,int generation,String environmentId){startActivity(new Intent(this,EnvironmentResetActivity.class).putExtra("slot",id).putExtra("confirmedGeneration",generation).putExtra("confirmedEnvironmentId",environmentId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
  void resetEnvironment(JSONObject row){
    EnvironmentSpec.Identity shown=selectionIdentity(row);
    if(shown==null){showProblem("环境已变化，请刷新列表");return;}
    HomeMaintenanceAlert dialog=new HomeMaintenanceAlert(this,row.optString("name"),false);
    confirmMaintenance(dialog,shown,false);
  }

  void confirmMaintenance(HomeMaintenanceAlert dialog,EnvironmentSpec.Identity shown,boolean deleting){
    HomeMaintenanceAlert.Confirm confirm=dialog.getConfirm();
    dialog.show(()->{
      confirm.setEnabled(false);
      new Thread(()->{
        String failure="";
        try{
          ProfileCatalog.get(this).withIdentity(shown,()->{
            DownloadLibrary.get(this).preflightRemoval(shown.slot);
            return null;
          });
        }catch(DownloadLibrary.LegacyHistoryUnreadable unreadable){
          failure="旧下载记录无法读取。此环境尚未进入维护，已保存的文件保留在原位置。";
        }catch(Exception unavailable){
          failure="环境已变化或暂时无法检查。此操作尚未开始，请刷新后重试。";
        }
        String issue=failure;
        handler.post(()->{
          if(!dialog.isShowing()||isFinishing()||isDestroyed())return;

          confirm.setEnabled(true);
          if(!workspaceVisible)return;
          if(AppLockManager.shieldVisible())return;
          dialog.dismiss();
          if(!issue.isEmpty()){showProblem(issue);return;}
          try{
            if(deleting)startDelete(ProfileCatalog.get(this).beginDelete(shown));
            else startReset(shown.slot,shown.generation,shown.environmentId);
          }catch(Exception unavailable){
            String detail=unavailable.getMessage();
            showProblem(detail==null?"暂时无法进入维护，请刷新后重试。":detail);
          }
        });
      },"environment-maintenance-preflight").start();
    });
  }
  void copyEnvironment(JSONObject source){EnvironmentDialogsUi.showCopyEnvironment(this,source);}
  void startDelete(EnvironmentSpec.Identity expected){startActivity(new Intent(this,EnvironmentDeleteActivity.class).putExtra("slot",expected.slot).putExtra("confirmedGeneration",expected.generation).putExtra("confirmedEnvironmentId",expected.environmentId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
  void deleteEnvironment(JSONObject row){
    EnvironmentSpec.Identity shown=selectionIdentity(row);
    if(shown==null){showProblem("环境已变化，请刷新列表");return;}
    HomeMaintenanceAlert dialog=new HomeMaintenanceAlert(this,row.optString("name"),true);
    confirmMaintenance(dialog,shown,true);
  }
  void metadata(JSONObject row){EnvironmentDialogsUi.showMetadata(this,row);}
  void createWindow(){
    if(preparing)return;
    long generation=++actionGeneration;
    snapshotWorker.execute(()->{
      JSONObject next=firstEmptySlot(ProfileCatalog.get(this).list());
      handler.post(()->{
        if(generation!=actionGeneration||isDestroyed()||!resumed||AppLockManager.shieldVisible())return;
        if(next==null){showProblem("已达到 8 个环境");return;}
        new EnvironmentCreationWizard(this,next.optInt("slot"),next.optInt("generation",-1)).show();
      });
    });
  }
  static JSONObject firstEmptySlot(JSONArray rows){
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row!=null&&!row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting"))return row;
    }
    return null;
  }
}
