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
  private HomeWorkbenchScreen screen;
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
  boolean workspaceVisible,snapshotReadIssue;
  EnvironmentHomeSnapshot snapshot;
  EnvironmentRefreshQueue<EnvironmentHomeSnapshot> snapshotQueue;
  final java.util.concurrent.ExecutorService snapshotWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread thread=new Thread(r,"environment-workspace-read");thread.setDaemon(true);return thread;});
  List<BrowserHomePresets.CustomSite> cachedCustomHomes=Collections.emptyList();
  final Runnable update=new Runnable(){public void run(){if(!workspaceVisible)return;if(snapshotQueue!=null)snapshotQueue.request();handler.postDelayed(this,3000);}};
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
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    screen=new HomeWorkbenchScreen(this);
    setContentView(screen.view());
    Context workspaceContext=Profiles.global(this);
    snapshotQueue=new EnvironmentRefreshQueue<>(snapshotWorker,task->handler.post(task),()->EnvironmentHomeSnapshot.read(workspaceContext),this::acceptSnapshot,error->{if(workspaceVisible)showProblem(SNAPSHOT_READ_PROBLEM);});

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
    refresh();
  }
  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    workbench.save(state);
    state.putBoolean("selecting",selecting);
    state.putIntArray("selectedIds",selectedIds.stream().mapToInt(Integer::intValue).toArray());
    state.putIntArray("selectedGenerations",selectedEnvironments.values().stream().mapToInt(id->id.generation).toArray());
    state.putStringArray("selectedEnvironmentIds",selectedEnvironments.values().stream().map(id->id.environmentId).toArray(String[]::new));
  }
  @Override protected void onResume(){super.onResume();workspaceVisible=true;refreshIndex();renderCached();if(snapshotQueue!=null)snapshotQueue.visible(true);handler.removeCallbacks(update);handler.postDelayed(update,3000);CefriumEngine.prewarmOnIdle(this);}
  @Override protected void onPause(){workspaceVisible=false;handler.removeCallbacks(update);if(snapshotQueue!=null)snapshotQueue.visible(false);super.onPause();}
  @Override protected void onDestroy(){workspaceVisible=false;handler.removeCallbacksAndMessages(null);if(snapshotQueue!=null)snapshotQueue.close();snapshotWorker.shutdown();super.onDestroy();}
  @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);refresh();}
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
  @Override public void onBackPressed(){if(selecting){setSelecting(false);return;}if(!activeFilter.isEmpty()){activeFilter="";renderCached();return;}super.onBackPressed();}
  Set<Integer> live(){return snapshot==null?Collections.emptySet():snapshot.running;}
  int lastWindow(){return AppSettings.recentSlot(this);}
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
    return new java.text.SimpleDateFormat("MM-dd HH:mm",Locale.getDefault()).format(new Date(opened));
  }
  static String networkStatus(JSONObject row,boolean active,boolean fresh){return EnvironmentPresentation.network(row,active,fresh);}
  void acceptSnapshot(EnvironmentHomeSnapshot value){
    if(!workspaceVisible||isDestroyed()||isFinishing())return;
    if(snapshotReadIssue)showProblem("");snapshot=value;DesignUi.Stars.setting(value.stars);renderSnapshot(value);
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
    cachedCustomHomes=BrowserPreferences.customHomeSites(this);
    workbench.render(all,shown,value,System.currentTimeMillis());
    invalidateScreen();
  }
  void resumeMaintenance(JSONObject row){
    int id=row.optInt("slot");
    if(row.optBoolean("deleting")){
      try{startDelete(new EnvironmentSpec.Identity(id,row.optInt("generation"),row.getString("environmentId")));}
      catch(Exception invalid){showProblem("删除环境已变化，请刷新列表");}
    }else if(row.optBoolean("resetting"))startReset(id,row.optInt("generation")-1,row.optString("environmentId"));
  }
  static void setText(TextView view,String text){if(!android.text.TextUtils.equals(view.getText(),text))view.setText(text);}
  void openExpected(JSONObject expected,String action,boolean overview){
    if(!EnvironmentSwitcherUi.open(this,expected,action,overview))showProblem("环境已变化，请刷新后重新选择");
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
    int changed=ProfileCatalog.get(this).favorites(selection,favorite);
    finishSelectionUpdate(changed,selection.size());
  }
  void finishSelectionUpdate(int changed,int expected){
    refresh();
    if(changed<expected)showProblem(changed==0?"所选环境已变化，请刷新后重新选择":"部分环境已变化，已更新仍匹配的环境");
  }
  ReferenceUi.Modal batchGroup(){return EnvironmentDialogsUi.showBatchGroup(this);}
  void menu(JSONObject expected){
    int id=expected.optInt("slot");
    ProfileCatalog catalog=ProfileCatalog.get(this);
    JSONObject row=catalog.item(id);
    EnvironmentSpec.Identity shown=selectionIdentity(row);
    if(shown==null||!EnvironmentWorkspacePolicy.sameIdentity(expected,row)){refresh();return;}
    boolean isFav=row.optBoolean("favorite");
    boolean isDef=id==AppSettings.defaultSlot(this);
    String group=row.optString("group");
    String meta="环境 "+String.format(Locale.ROOT,"%02d",id+1)+(group.isEmpty()?"":" · "+group)+(isDef?" · 默认启动":"");
    ReferenceUi.Modal panel=new ReferenceUi.Modal(this,row.optString("name")).subtitle(meta).asSheet();

    // High-frequency 3-tile dock right at top for 1-tap access
    LinearLayout quickDock=DesignUi.row(this);
    quickDock.setClipChildren(false);quickDock.setClipToPadding(false);
    int tileGap=dp(8);
    LinearLayout netTile=ReferenceUi.quickActionTile(this,"globe","网络配置",false,()->{panel.dismiss();openExpected(row,"network",false);});
    LinearLayout editTile=ReferenceUi.quickActionTile(this,"new","编辑环境",false,()->{panel.dismiss();openExpected(row,"edit",false);});
    LinearLayout vaultTile=ReferenceUi.quickActionTile(this,"lock","密码本/2FA",false,()->{panel.dismiss();EnvironmentVaultUi.showForEnvironment(this,shown.slot);});
    quickDock.addView(netTile,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams editLp=new LinearLayout.LayoutParams(0,-2,1);editLp.setMarginStart(tileGap);
    quickDock.addView(editTile,editLp);
    LinearLayout.LayoutParams vaultLp=new LinearLayout.LayoutParams(0,-2,1);vaultLp.setMarginStart(tileGap);
    quickDock.addView(vaultTile,vaultLp);
    LinearLayout.LayoutParams dockLp=new LinearLayout.LayoutParams(-1,-2);dockLp.bottomMargin=dp(6);
    panel.body.addView(quickDock,dockLp);

    // Group 1: Environment Preferences
    ReferenceUi.modalSection(panel.body,"常用设置");
    LinearLayout manageGroup=ReferenceUi.modalGroup(this);
    String currentHomeUrl=BrowserPreferences.home(Profiles.context(this,id));
    BrowserHomePresets.Preset currentHomePreset=BrowserHomePresets.match(currentHomeUrl);
    String currentHomeLabel=BrowserHomePresets.label(currentHomeUrl,cachedCustomHomes);
    ReferenceUi.modalSelectorRow(manageGroup,currentHomePreset!=null?currentHomePreset.glyph:"home","默认主页",currentHomeLabel,false,()->{panel.dismiss();BrowserSettingsUi.showForEnvironment(this,shown,this::refresh);});
    ReferenceUi.modalRowAction(manageGroup,"tag","分组与备注",false,()->{panel.dismiss();metadata(row);});
    ReferenceUi.modalRowAction(manageGroup,"star",isFav?"取消收藏":"收藏环境",false,()->{panel.dismiss();saveMenuChoice(catalog,shown,()->catalog.favorite(shown.slot,!isFav));});
    if(!isDef){
      ReferenceUi.modalRowAction(manageGroup,"window","设为默认启动环境",false,()->{panel.dismiss();saveMenuChoice(catalog,shown,()->AppSettings.defaultSlot(this,shown.slot));});
    }
    ReferenceUi.modalRowAction(manageGroup,"info","环境详情",false,()->{panel.dismiss();openExpected(row,"overview",true);});
    panel.body.addView(manageGroup,new LinearLayout.LayoutParams(-1,-2));

    // Group 2: Migration & Shortcut
    ReferenceUi.modalSection(panel.body,"迁移与快捷方式");
    LinearLayout opsGroup=ReferenceUi.modalGroup(this);
    ReferenceUi.modalRowAction(opsGroup,"backup","打包迁移 (.pcenv)",false,()->{
      panel.dismiss();
      startActivity(EnvironmentConfigBackupActivity.exportIntent(this,shown,false));
    });
    ReferenceUi.modalRowAction(opsGroup,"clipboard","复制环境配置",false,()->{panel.dismiss();copyEnvironment(row);});
    ReferenceUi.modalRowAction(opsGroup,"shortcut","固定到手机桌面",false,()->{
      panel.dismiss();
      boolean ok=EnvironmentShortcutHelper.pinEnvironmentShortcut(this,shown.slot);
      showNotice(ok?"已向系统桌面请求添加「"+row.optString("name")+"」快捷方式":"当前桌面暂不支持固定快捷方式",!ok);
    });
    panel.body.addView(opsGroup,new LinearLayout.LayoutParams(-1,-2));

    // Group 3: Maintenance & Danger Zone (clearly isolated)
    ReferenceUi.modalSection(panel.body,"维护与危险操作");
    LinearLayout dangerGroup=ReferenceUi.modalGroup(this);
    ReferenceUi.modalRowAction(dangerGroup,"refresh","重置登录数据",true,()->{panel.dismiss();resetEnvironment(row);});
    ReferenceUi.modalRowAction(dangerGroup,"trash","删除环境",true,()->{panel.dismiss();deleteEnvironment(row);});
    panel.body.addView(dangerGroup,new LinearLayout.LayoutParams(-1,-2));

    panel.show();
    ReferenceUi.staggerReveal(quickDock,24,80);
  }
  void saveMenuChoice(ProfileCatalog catalog,EnvironmentSpec.Identity shown,ProfileCatalog.IdentityAction<Boolean> change){
    try{
      if(catalog.withIdentity(shown,change)){refresh();return;}
    }catch(Exception unavailable){}
    showProblem("环境已变化或暂时无法保存，请重新选择");
  }
  void startReset(int id,int generation,String environmentId){startActivity(new Intent(this,EnvironmentResetActivity.class).putExtra("slot",id).putExtra("confirmedGeneration",generation).putExtra("confirmedEnvironmentId",environmentId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
  void resetEnvironment(JSONObject row){
    EnvironmentSpec.Identity shown=selectionIdentity(row);
    if(shown==null){showProblem("环境已变化，请刷新列表");return;}
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"重置 "+row.optString("name")+" 的登录？").hideClose();
    dialog.body.addView(ReferenceUi.modalImpactPair(this,
        "将关闭此环境并清理以下数据","登录、Cookie、网页存储和本地草稿、聊天缓存。正在进行的回复、上传和下载任务会中断。",
        "以下内容会安全保留","环境名称、模板、网络与使用偏好，以及已保存的下载文件；其他环境不受影响。完成后需重新登录对应网站账号。"),
        new LinearLayout.LayoutParams(-1,-2));
    dialog.buttons("取消",dialog::dismiss,"重置登录数据",()->{});
    dialog.show();
    confirmMaintenance(dialog,shown,false);
  }

  void confirmMaintenance(ReferenceUi.Modal dialog,EnvironmentSpec.Identity shown,boolean deleting){
    Button confirm=dialog.primary();
    if(confirm==null)return;
    confirm.setOnClickListener(view->{
      ReferenceUi.hapticClick(view);
      confirm.setEnabled(false);
      CharSequence title=confirm.getText();
      confirm.setText("正在检查…");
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
          confirm.setText(title);
          confirm.setEnabled(true);
          if(!workspaceVisible)return;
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
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"删除 "+row.optString("name")+"？").hideClose();
    dialog.body.addView(ReferenceUi.modalImpactPair(this,
        "将关闭并永久清理此环境","此环境的登录、草稿、聊天缓存和网络配置会被删除；正在进行的回复和文件操作会中断。",
        "以下内容会安全保留","其他环境、订阅与固定出口，以及已保存到下载目录的文件不受影响。"),
        new LinearLayout.LayoutParams(-1,-2));
    dialog.buttons("取消",dialog::dismiss,"删除环境",()->{});
    dialog.show();
    confirmMaintenance(dialog,shown,true);
  }
  void metadata(JSONObject row){EnvironmentDialogsUi.showMetadata(this,row);}
  void openWindow(int id,String action){
    if(id<0||id>=Profiles.MAX)return;
    if(!ProfileCatalog.get(this).available(id))return;
    if(id>0&&Build.VERSION.SDK_INT<28){showProblem("独立环境需要 Android 9 或更新版本");return;}
    ProfileCatalog.get(this).opened(id);
    Intent opening="chat".equals(action)?EnvironmentOverviewUi.browserOpening(this,id):new Intent(this,Profiles.activity(id)).putExtra("openWindowAction",action).putExtra("returnToEnvironmentList","edit".equals(action))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    startActivity(opening);
  }
  void createWindow(){
    if(preparing)return;
    if(Build.VERSION.SDK_INT<28){showProblem("独立环境需要 Android 9 或更新版本");return;}
    JSONArray rows=ProfileCatalog.get(this).list();
    JSONObject next=firstEmptySlot(rows);
    if(next==null){showProblem("已达到 8 个环境");return;}
    new EnvironmentCreationWizard(this,next.optInt("slot"),next.optInt("generation",-1)).show();
  }
  static JSONObject firstEmptySlot(JSONArray rows){
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row!=null&&!row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting"))return row;
    }
    return null;
  }
}
