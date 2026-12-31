package local.pocketchat;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.Arrays;
import org.json.*;

/** Routes the selected environment to Chromium or to a native workspace. */
public class MainActivity extends ThemedActivity {
  static final String ORIGIN="https://chatgpt.com/";
  final Handler handler=new Handler(Looper.getMainLooper());
  SharedPreferences prefs;
  AppHub hub;
  EnvironmentOverviewUi environmentOverview;
  SavedFileActions nativeSavedFiles;
  Bundle downloadUiState;
  boolean active,destroyed;
  private boolean deferredBrowser, deferredOverview;
  private boolean pendingOpening;
  private long launchSequence;
  private static final java.util.concurrent.ExecutorService LAUNCH =
      java.util.concurrent.Executors.newSingleThreadExecutor(r->new Thread(r,"profile-launch"));

  @Override protected void attachBaseContext(Context base){
    super.attachBaseContext(new ProfileContext(base,Profiles.processSlot()));
  }

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    handleBack(this::navigateBack);
    Intent requested=getIntent();
    if(state==null && EnvironmentOverviewUi.requested(requested)){
      deferredOverview=true;
      return;
    }
    if(state==null && !BrowserSettingsUi.ownerOpening(this,requested)
        && !BrowserPreferences.nativeOpening(requested) && !EnvironmentOverviewUi.requested(requested)){
      deferredBrowser=true;
      return;
    }
    initializeWorkspace(state);
  }

  private void initializeWorkspace(Bundle state){
    // Export results may be delivered before the first onResume/worker reply.
    nativeSavedFiles=SavedFileActions.restore(this,state);
    downloadUiState=state==null?null:state.getBundle("uxDownloads");
    deferredOverview=true;
    if(active)verifyWorkspace();
  }

  private void initializeAdmittedWorkspace(SharedPreferences settings){
    deferredOverview=false;
    getWindow().setDecorFitsSystemWindows(false);
    prefs=settings;
    environmentOverview=new EnvironmentOverviewUi(this);
    if(nativeSavedFiles!=null){
      Intent restoring=new Intent().putExtra("openWindowAction","settings");
      setIntent(restoring);openNativeWorkspace(restoring);
    }else handleOpening(getIntent());
  }

  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);
    launchSequence++;
    setIntent(intent);
    if(deferredOverview){
      if(active) verifyWorkspace();
      return;
    }
    if(deferredBrowser){
      deferredBrowser=false;
      initializeWorkspace(null);
    }else {
      pendingOpening=true;
      if(active&&!isFinishing())verifyWorkspace();
    }
  }

  void handleOpening(Intent intent){
    if(BrowserSettingsUi.ownerOpening(this,intent)||BrowserPreferences.nativeOpening(intent)
        ||EnvironmentOverviewUi.requested(intent)){
      openNativeWorkspace(intent);return;
    }
    if(nativeFileWorkPending()){
      status("请完成当前文件操作，然后重新打开此环境。");return;
    }
    dispatchBrowser(intent);
  }

  private void dispatchBrowser(Intent intent){
    long ticket=++launchSequence;
    pendingOpening=intent!=null;
    LAUNCH.execute(()->{
      Intent requested=intent==null?EnvironmentOverviewUi.browserOpening(this,Profiles.slot(this)):intent;
      Intent next=BrowserActivity.prepareLaunch(this,BrowserPreferences.openingAddress(requested),requested,null);
      handler.post(()->{
        if(!active||destroyed||isFinishing()||ticket!=launchSequence)return;
        pendingOpening=false;
        if(nativeFileWorkPending())return;
        if(next!=null){
          try{startActivity(next);finish();return;}catch(RuntimeException unavailable){}
        }
        openNativeWorkspace(new Intent().putExtra("openWindowAction","settings"));
        status("环境暂时无法打开，请返回环境列表重新选择。");
      });
    });
  }

  void openBoundBrowser(){
    if(nativeFileWorkPending()){status("请完成当前文件操作，然后重新打开此环境。");return;}
    dispatchBrowser(null);
  }

  void openNativeWorkspace(Intent intent){
    if(nativeSavedFiles==null)nativeSavedFiles=new SavedFileActions(this);
    if(hub==null){
      LinearLayout root=DesignUi.screen(this);DesignUi.chrome(this);
      hub=new AppHub(this,root);setContentView(root);
    }
    String action=intent.getStringExtra("openWindowAction");
    boolean editor="edit".equals(action)||intent.getBooleanExtra("openEnvironmentEditor",false);
    String download=intent.getStringExtra("openDownload");
    boolean network="network".equals(action)||"overview".equals(action)||EnvironmentOverviewUi.requested(intent);
    if("network".equals(action)){hub.networkTab=0;hub.networkWorkspace.focus(Profiles.slot(this));}
    hub.show(network?AppHub.NETWORK:AppHub.SETTINGS);
    if(network&&intent.getBooleanExtra("openNetworkEditor",false)){
      intent.removeExtra("openNetworkEditor");
      hub.networkWorkspace.openEditor(Profiles.slot(this),false);
    }
    environmentOverview.consume(intent);
    if(editor)handler.post(()->{if(!isFinishing()&&!destroyed)EnvironmentEditorUi.show(this);});
    if(download!=null)showNativeDownload(download);
    intent.putExtra("openWindowAction",network?"network":"settings");
    intent.removeExtra("openEnvironmentEditor");
    intent.removeExtra("openDownload");
    BrowserSettingsUi.showRequestedOwner(this,intent);
    CefriumEngine.prewarmOnIdle(this);
  }

  void showNativeDownload(String id){
    if(ChromiumDownloadTasks.ownsId(id)){
      int slot=Profiles.slot(this);
      nativeSavedFiles.worker.execute(()->{
        JSONObject tracked=null;
        try{tracked=ChromiumDownloadTasks.find(this,slot,id);}catch(RuntimeException unavailable){}
        JSONObject task=tracked;
        handler.post(()->{
          if(destroyed||isFinishing())return;
          if(task==null){PocketGlasmioDialogs.info(this,"下载任务","请在下载中心查看当前状态和已保存的文件。");return;}
          String state=task.optString("state");
          String detail;
          switch(state){
            case "failed":detail=task.optString("reason","请在原网页重新开始下载。");break;
            case "saving":detail="正在保存文件。完成后可以在下载中心打开。";break;
            case "downloading":
              long received=task.optLong("received"),total=task.optLong("total");
              detail="正在下载 · "+BrowserFiles.bytes(received)+(total>0?" / "+BrowserFiles.bytes(total):"");break;
            default:detail="正在连接下载地址。";
          }
          PocketGlasmioDialogs.info(this,task.optString("name","下载任务"),detail);
        });
      });
      return;
    }
    long ticket=launchSequence;
    nativeSavedFiles.worker.execute(()->{
      JSONObject tracked=null;
      try{tracked=DownloadTaskRevisions.find(new JSONArray(getSharedPreferences("download-tasks",MODE_PRIVATE).getString("rows","[]")),id);}
      catch(JSONException|RuntimeException unavailable){}
      JSONObject row=tracked;
      handler.post(()->{
        if(destroyed||isFinishing()||ticket!=launchSequence)return;
        if(row==null){PocketGlasmioDialogs.info(this,"下载任务","请在下载中心查看已保存的文件。");return;}
        if("saved".equals(row.optString("state"))){nativeSavedFiles.show(row);return;}
        PocketGlasmioDialogs.info(this,row.optString("name","下载任务"),"请在原网页重新开始下载。已保存的文件可在下载中心打开。");
      });
    });
  }

  boolean nativeFileWorkPending(){return nativeSavedFiles!=null&&nativeSavedFiles.exporting!=null;}
  int dp(int n){return ReferenceUi.dp(this,n);}
  void status(String text){if(hub!=null)hub.feedback(text,true);else Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
  void hideKeyboard(){
    View focus=getCurrentFocus();
    if(focus!=null)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);
  }
  void networkSettings(){if(hub!=null)hub.select(AppHub.NETWORK);}
  void showStatusDetails(){networkSettings();}
  static boolean validProxy(String value){return ChromiumRuntime.validProxy(value);}
  static void chromeVisibility(View view,boolean visible){int visibility=visible?View.VISIBLE:View.GONE;if(view.getVisibility()!=visibility)view.setVisibility(visibility);}
  void externalNetworkSettings(){
    if(DesignNetworkUi.busy(this)){status("请等待当前操作完成，再修改网络。");return;}
    hub.select(AppHub.NETWORK);
    hub.networkWorkspace.openEditor(Profiles.slot(this),true);
  }
  static boolean chatUrl(String url){try{Uri u=Uri.parse(url);return "https".equals(u.getScheme())&&"chatgpt.com".equals(u.getHost())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}

  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(request==SavedFileActions.EXPORT&&nativeSavedFiles!=null)nativeSavedFiles.result(result,data);
  }

  @Override protected void onResume(){
    super.onResume();
    if(isFinishing())return;
    if(deferredBrowser){
      active=true;
      long ticket=++launchSequence;
      Intent requested=getIntent();
      LAUNCH.execute(()->{
        Intent next=BrowserActivity.prepareLaunch(this,BrowserPreferences.openingAddress(requested),requested,null);
        handler.post(()->{
          if(!active||destroyed||isFinishing()||ticket!=launchSequence||!deferredBrowser)return;
          deferredBrowser=false;
          if(next!=null){
            try{startActivity(next);finish();return;}catch(RuntimeException unavailable){}
          }
          initializeWorkspace(null);
        });
      });
      return;
    }
    active=true;
    verifyWorkspace();
  }

  private void verifyWorkspace(){
    long ticket=++launchSequence;
    boolean initializing=deferredOverview;
    LAUNCH.execute(()->{
      boolean available;
      SharedPreferences settings=null;
      try{
        available=ProfileCatalog.get(this).available(Profiles.slot(this));
        if(available&&initializing){
          settings=getSharedPreferences("chat",MODE_PRIVATE);
          settings.contains("networkConfigured"); // Wait for the XML reader here, never on main.
        }
      }
      catch(RuntimeException unavailable){available=false;}
      boolean admitted=available;
      SharedPreferences loaded=settings;
      handler.post(()->{
        if(!active||destroyed||isFinishing()||ticket!=launchSequence)return;
        if(!admitted){
          if(deferredOverview)startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
          finish();
          return;
        }
        if(deferredOverview)initializeAdmittedWorkspace(loaded);
        else if(pendingOpening){pendingOpening=false;handleOpening(getIntent());}
        resumeWorkspace();
      });
    });
  }

  private void resumeWorkspace(){
    if(environmentOverview!=null)environmentOverview.resume();
    if(hub!=null){hub.downloadsVisible(true);hub.refresh();handler.removeCallbacks(hub.tick);handler.post(hub.tick);}
  }
  @Override protected void onAppearanceChanged(){if(hub!=null)hub.onAppearanceChanged();}

  @Override protected void onPause(){
    super.onPause();active=false;
    if(environmentOverview!=null)environmentOverview.pause();
    if(hub!=null){hub.downloadsVisible(false);handler.removeCallbacks(hub.tick);}
  }

  @Override protected void onDestroy(){
    destroyed=true;
    if(environmentOverview!=null)environmentOverview.close();
    if(hub!=null){hub.downloadsVisible(false);hub.networkWorkspace.close();}
    if(nativeSavedFiles!=null)nativeSavedFiles.close();
    handler.removeCallbacksAndMessages(null);
    super.onDestroy();
  }

  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    if(nativeSavedFiles!=null)nativeSavedFiles.saveState(state);
    Bundle downloadsState=new Bundle();
    if(hub!=null&&hub.downloadController!=null)hub.downloadController.saveState(downloadsState);
    else if(downloadUiState!=null) downloadsState.putAll(downloadUiState);
    state.putBundle("uxDownloads",downloadsState);
  }

  private void navigateBack(){
    if(environmentOverview!=null&&environmentOverview.back())return;
    finish();
  }
}
