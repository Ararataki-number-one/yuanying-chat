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

  @Override protected void attachBaseContext(Context base){
    super.attachBaseContext(new ProfileContext(base,Profiles.processSlot()));
  }

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    if(!ProfileCatalog.get(this).available(Profiles.slot(this))){
      startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      finish();return;
    }
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    prefs=getSharedPreferences("chat",MODE_PRIVATE);
    nativeSavedFiles=SavedFileActions.restore(this,state);
    downloadUiState=state==null?null:state.getBundle("uxDownloads");
    environmentOverview=new EnvironmentOverviewUi(this);
    if(nativeSavedFiles!=null){
      Intent restoring=new Intent().putExtra("openWindowAction","settings");
      setIntent(restoring);openNativeWorkspace(restoring);
    }else handleOpening(getIntent());
  }

  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);setIntent(intent);handleOpening(intent);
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
    if(!ProfileCatalog.get(this).available(Profiles.slot(this))){finish();return;}
    if(BrowserPreferences.engine(this)!=EnvironmentEngine.CHROMIUM
        ||!BrowserActivity.open(this,BrowserPreferences.openingAddress(intent),intent)){
      openNativeWorkspace(new Intent().putExtra("openWindowAction","settings"));
      status("环境暂时无法打开，请返回环境列表重新选择。");return;
    }
    finish();
  }

  void openBoundBrowser(){
    if(nativeFileWorkPending()){status("请完成当前文件操作，然后重新打开此环境。");return;}
    dispatchBrowser(EnvironmentOverviewUi.browserOpening(this,Profiles.slot(this)));
  }

  void openNativeWorkspace(Intent intent){
    if(nativeSavedFiles==null)nativeSavedFiles=new SavedFileActions(this);
    if(hub==null){
      LinearLayout root=DesignUi.screen(this);DesignUi.chrome(this);
      hub=new AppHub(this,root);setContentView(root);
      AppHub workspace=hub;
      ReferenceUi.insets(this,root,keyboard->{if(hub==workspace)workspace.bar.setVisibility(keyboard?View.GONE:View.VISIBLE);});
    }
    String action=intent.getStringExtra("openWindowAction");
    boolean editor="edit".equals(action)||intent.getBooleanExtra("openEnvironmentEditor",false);
    String download=intent.getStringExtra("openDownload");
    boolean network="network".equals(action)||"overview".equals(action)||EnvironmentOverviewUi.requested(intent);
    if("network".equals(action))hub.networkWorkspace.focus(Profiles.slot(this));
    hub.show(network?AppHub.NETWORK:AppHub.SETTINGS);
    environmentOverview.consume(intent);
    if(editor)handler.post(()->{if(!isFinishing()&&!destroyed)EnvironmentEditorUi.show(this);});
    if(download!=null)showNativeDownload(download);
    intent.putExtra("openWindowAction",network?"network":"settings");
    intent.removeExtra("openEnvironmentEditor");
    intent.removeExtra("openDownload");
    BrowserSettingsUi.showRequestedOwner(this,intent);
  }

  void showNativeDownload(String id){
    JSONObject row=null;
    try{row=DownloadTaskRevisions.find(new JSONArray(getSharedPreferences("download-tasks",MODE_PRIVATE).getString("rows","[]")),id);}
    catch(JSONException unavailable){}
    if(row==null){ReferenceUi.message(this,"下载任务","请在下载中心查看已保存的文件。");return;}
    if("saved".equals(row.optString("state"))){nativeSavedFiles.show(row);return;}
    ReferenceUi.message(this,row.optString("name","下载任务"),"请在原网页重新开始下载。已保存的文件可在下载中心打开。");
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
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"应用专用代理");
    TextView envLine=ReferenceUi.workspaceText(this,Profiles.display(this,Profiles.slot(this))+" · 使用已配置好完整链路的应用代理。",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    envLine.setPadding(dp(4),0,dp(4),dp(10));dialog.body.addView(envLine,new LinearLayout.LayoutParams(-1,-2));
    String saved=prefs.getString("proxy","");
    LinearLayout card=ReferenceUi.modalGroup(this);
    EditText proxy=ReferenceUi.modalInput(card,"代理地址",saved,"http://主机:端口 或 socks://主机:端口",true);
    proxy.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
    proxy.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,"本机代理可填写 http://127.0.0.1:7890，其中 127.0.0.1 指这部手机。保存后会重新连接此环境。");
    TextView notice=ReferenceUi.workspaceText(this,"",ReferenceUi.ACTION_SIZE,DesignUi.RED,false);
    notice.setPadding(dp(16),dp(8),dp(16),0);notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    notice.setVisibility(View.GONE);dialog.body.addView(notice,new LinearLayout.LayoutParams(-1,-2));
    Runnable close=()->{
      if(saved.equals(proxy.getText().toString())){dialog.dismiss();return;}
      ReferenceUi.Modal confirm=new ReferenceUi.Modal(this,"保留正在填写的内容？").hideClose();
      LinearLayout descCard=ReferenceUi.modalGroup(this);descCard.setPadding(dp(16),dp(14),dp(16),dp(14));
      descCard.addView(ReferenceUi.workspaceText(this,"继续编辑可保留本次填写；放弃修改后会退出此表单。",ReferenceUi.BODY_SIZE,DesignUi.TEXT,false));
      confirm.body.addView(descCard,new LinearLayout.LayoutParams(-1,-2));
      confirm.buttons("放弃修改",()->{confirm.dismiss();dialog.dismiss();},"继续编辑",confirm::dismiss);
      confirm.show();
    };
    dialog.cancel=close;
    dialog.buttons("取消",close,"保存并连接",()->{
      if(DesignNetworkUi.busy(this)){notice.setText("当前操作还未完成，请稍后再保存。");notice.setVisibility(View.VISIBLE);dialog.resize();return;}
      String value=proxy.getText().toString().trim();
      if(!validProxy(value)){notice.setText(R.string.proxy_endpoint_hint);notice.setVisibility(View.VISIBLE);proxy.setError("填写有效代理地址");proxy.requestFocus();dialog.resize();return;}
      if(!prefs.edit().putBoolean("networkConfigured",true).putString("proxy",value).putString("networkMode","external").commit()){
        notice.setText("网络设置未能保存，请重试");notice.setVisibility(View.VISIBLE);dialog.resize();return;
      }
      dialog.dismiss();
    });
    dialog.show();
  }
  static boolean chatUrl(String url){try{Uri u=Uri.parse(url);return "https".equals(u.getScheme())&&"chatgpt.com".equals(u.getHost())&&u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}

  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(request==SavedFileActions.EXPORT&&nativeSavedFiles!=null)nativeSavedFiles.result(result,data);
  }

  @Override protected void onResume(){
    super.onResume();
    if(isFinishing())return;
    if(!ProfileCatalog.get(this).available(Profiles.slot(this))){finish();return;}
    active=true;
    if(environmentOverview!=null)environmentOverview.resume();
    if(hub!=null){hub.downloadsVisible(true);hub.refresh();handler.removeCallbacks(hub.tick);handler.post(hub.tick);}
  }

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

  @Override public void onBackPressed(){
    if(environmentOverview!=null&&environmentOverview.back())return;
    finish();
  }
}
