package local.pocketchat;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumChromeClient;
import com.cefrium.CefriumContextMenu;
import com.cefrium.CefriumFileChooserCallback;
import com.cefrium.CefriumFileChooserParams;
import com.cefrium.CefriumJsDialogType;
import com.cefrium.CefriumLoadError;
import com.cefrium.CefriumNavigationClient;
import com.cefrium.CefriumNavigationRequest;
import com.cefrium.CefriumPermissionRequest;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumRendererTerminationStatus;
import com.cefrium.CefriumResourceInterceptor;
import com.cefrium.CefriumSslError;
import java.util.*;
import org.json.*;

/** The browser for each environment, backed by the embedded Chromium 158 (Cefrium 0.22.0) engine. */
@SuppressWarnings("deprecation")
public class BrowserActivity extends ThemedActivity {
  static final int MAX_TABS=8;
  private static final int NAVIGATION_ABORTED=-3;
  private static final String OPEN_DIAGNOSTICS="chromiumDiagnostics";
  private static final String NETWORK_CHECK="network", FINGERPRINT_CHECK="fingerprint";
  EnvironmentSpec.Identity openedEnvironment;
  final ArrayList<Tab> tabs=new ArrayList<>();
  LinearLayout root,findBar,topBar;FrameLayout content;LinearLayout startStage;TextView startStageTitle,startStageReason,startStageHomeVal;ImageView startStageHomeIcon;Button startStageConfigBtn,startStageRetryBtn;EditText findText;TextView environmentName,notice,findCount,gestureHud;View networkLine;Button address,home,windows,tools,menu;
  BrowserToolbarUi.EnvironmentButton environmentTouch;ChromiumNetworkUi networkUi;BrowserToolsUi toolsPanel;
  BrowserToolbarUi.NavigationBar browserBar;View identityHeader,networkBand,networkDivider;boolean keyboardVisible,fullscreenMode,routeReady;
  String orientationMode=BrowserOrientationPolicy.MODE_AUTO;
  boolean pullToRefreshEnabled=true;
  private Runnable hideGestureHudTask;
  private Runnable hideNoticeTask;
  private android.animation.ObjectAnimator progressAnimator;
  LinearLayout congestionBar;TextView congestionText;Button congestionSwitchBtn;
  private ReferenceUi.Modal addressDialog;private EditText addressEditor;
  private ReferenceUi.Modal zoomDialog;BrowserViewportController viewport;
  String lastFindQuery="";boolean findAutoFocused;
  ProgressBar progress;ChromiumRuntime runtime;BrowserFiles files;BrowserLibrary library;BrowserPermissions permissions;
  final Handler fingerprintMain=new Handler(Looper.getMainLooper());
  private long lastHeartbeat=-60000;
  private long pausedAtMono;
  private boolean closingBrowser;
  private boolean routeSuspendedShowing;
  private Boolean lastSyncedDarkMode;
  private Runnable untrackSession;
  private String lastSavedTabsSignature="";
  private String cachedEnvironmentName="";
  private String lastAddressTooltip="",lastWindowsTooltip="";
  private int lastProgressValue=-1,lastAddressScheme=-1;
  private final java.util.concurrent.ExecutorService thumbnailWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{
    Thread t=new Thread(r,"browser-thumbnail-io");
    t.setDaemon(true);
    t.setPriority(Math.max(Thread.MIN_PRIORITY,Thread.NORM_PRIORITY-2));
    return t;
  });
  private final Runnable reapRenderersTask=()->{
    if(!this.destroyed)CefriumEngine.reapIdleRenderers();
  };
  private final Runnable backgroundTrimTask=()->{
    if(this.destroyed||this.foreground)return;
    if(files!=null&&(files.hasActiveDownload()||files.pending!=null))return;
    enforceTabHotWindow(TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS);
    CefriumEngine.reapIdleRenderers();
  };
  final Runnable networkTick=new Runnable(){public void run(){
    if(!foreground||destroyed)return;
    long delay=3000L;
    if(networkUi!=null){
      networkUi.update();
      delay=networkUi.suggestedTickDelayMs();
    }
    if(runtime!=null&&SystemClock.elapsedRealtime()-lastHeartbeat>=25000)publishHeartbeat(runtime.allowed(),runtime.status(),false);
    fingerprintMain.postDelayed(this,delay);
  }};
  BrowserFingerprintController fp;
  Tab selected;volatile boolean foreground,destroyed;boolean createdSurface;
  volatile boolean adBlockEnabled;
  volatile java.util.Set<String> adBlockWhitelist=Collections.emptySet();

  static final class Tab {
    volatile CefriumBrowser web;ChromiumRouteLease.Handle routeLease;byte[] savedNavigation;
    volatile String url;String title="",lastDesktopOrigin="",lastViewportSignature="",lastZoomHost="";boolean loading,desktop,failed,canGoBack,canGoForward;long generation;
    int lastDesktopW,lastDesktopH,crashRecoveryCount,bindingRetryCount;
    long lastCrashRecoveryMono;
    Tab openerTab;
    boolean committedPage,closeAfterDownload,restoringNavigation,desktopMetricsApplied,googleAuthCompatActive,rendererUnresponsive,surfaceResumed;
    Boolean lastSyncedDarkMode;
    float lastAppliedZoom=Float.NaN;
    Runnable pendingThumbCapture,pendingAuthTransition;
    final java.util.concurrent.atomic.AtomicInteger blockedCount=new java.util.concurrent.atomic.AtomicInteger();
    volatile Bitmap thumbnail;
    long thumbnailCapturedAt,lastUsedMono;
    boolean thumbnailCapturing;
    volatile ChromiumFingerprintRuntime.Prepared fingerprint;
    volatile ChromiumFingerprintStore.State fingerprintPolicy;
    volatile ChromiumFingerprintStore.Binding fingerprintBinding;
    volatile boolean fingerprintReady;
    boolean fingerprintValidating,fingerprintStarted,fingerprintBindingPending,fingerprintBindingReady;
    long surfaceGeneration;String fingerprintProviderPackage="",fingerprintProviderVersion="",fingerprintError="",fingerprintNavigation;
    Tab(String url){this.url=url;this.lastUsedMono=SystemClock.elapsedRealtime();}
  }

  int profileSlot(){return 0;}
  public static class Profile1 extends BrowserActivity {@Override int profileSlot(){return 1;}}
  public static class Profile2 extends BrowserActivity {@Override int profileSlot(){return 2;}}
  public static class Profile3 extends BrowserActivity {@Override int profileSlot(){return 3;}}
  public static class Profile4 extends BrowserActivity {@Override int profileSlot(){return 4;}}
  public static class Profile5 extends BrowserActivity {@Override int profileSlot(){return 5;}}
  public static class Profile6 extends BrowserActivity {@Override int profileSlot(){return 6;}}
  public static class Profile7 extends BrowserActivity {@Override int profileSlot(){return 7;}}

  static Class<?> activity(int slot){return new Class<?>[]{BrowserActivity.class,Profile1.class,Profile2.class,Profile3.class,Profile4.class,Profile5.class,Profile6.class,Profile7.class}[slot];}
  static boolean open(Activity host,String url){return open(host,url,null);}
  static boolean open(Activity host,String url,Intent request){return launch(host,url,request,null);}
  /** Environment re-entry resumes its existing tabs; only a cold start chooses home. */
  static boolean resume(Activity host){return open(host,null);}
  static boolean openNetworkDiagnostics(Activity host,Intent request){return launch(host,null,request,NETWORK_CHECK);}
  static boolean openFingerprintDiagnostics(Activity host,Intent request){return launch(host,null,request,FINGERPRINT_CHECK);}

  private static boolean launch(Activity host,String url,Intent request,String diagnostics){
    int slot=Profiles.slot(host);
    if(slot<0||slot>=Profiles.MAX||slot>0&&Build.VERSION.SDK_INT<28)return false;
    try{
      EnvironmentSpec.Identity identity=ProfileCatalog.get(host).identity(slot);
      if(!EnvironmentOverviewUi.matchesBrowserRequest(request,identity)||!BrowserPreferences.startBrowser(Profiles.context(host,slot)))return false;
      Intent next=new Intent(host,activity(slot)).putExtra(EnvironmentOverviewUi.SLOT,slot)
        .putExtra(EnvironmentOverviewUi.ID,identity.environmentId).putExtra(EnvironmentOverviewUi.GENERATION,identity.generation)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
      if(BrowserAddressPolicy.allowed(url))next.putExtra("url",url);
      if(diagnostics!=null)next.putExtra(OPEN_DIAGNOSTICS,diagnostics);
      host.startActivity(next);
      return true;
    }catch(java.io.IOException|RuntimeException unavailable){return false;}
  }

  @Override protected void attachBaseContext(Context base){super.attachBaseContext(new ProfileContext(base,profileSlot()));}

  ChromiumFingerprintJobs createFingerprintJobs(){
    return new ChromiumFingerprintJobs(getApplicationContext(),fingerprintMain::post);
  }

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    openedEnvironment=environmentIdentity();
    if(openedEnvironment==null||!acceptsOpening(getIntent())){finish();return;}
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    untrackSession=CefriumEngine.trackSession(openedEnvironment,this::closeForEnvironmentSwitch);
    fp=new BrowserFingerprintController(this);
    library=new BrowserLibrary(this);
    adBlockEnabled=BrowserPreferences.adBlockEnabled(this);
    adBlockWhitelist=BrowserPreferences.adBlockWhitelist(this);
    orientationMode=BrowserPreferences.orientationMode(this);
    pullToRefreshEnabled=BrowserPreferences.pullToRefresh(this);
    applyRequestedOrientation();
    viewport=new BrowserViewportController(this,fingerprintMain);
    buildUi();
    runtime=new ChromiumRuntime(this,this::routeChanged);
    files=new BrowserFiles(this,this::message,runtime);
    files.setDownloadLifecycle(new BrowserFiles.DownloadLifecycle(){
      @Override public void onDownloadStarted(CefriumBrowser source){
        Tab tab=findTab(source);
        if(tab!=null&&tab.openerTab!=null&&!tab.committedPage){
          tab.closeAfterDownload=true;
          if(selected==tab&&tabs.contains(tab.openerTab))select(tab.openerTab);
        }
      }
      @Override public void onDownloadFinished(CefriumBrowser source){
        Tab tab=findTab(source);
        if(tab!=null&&(tab.closeAfterDownload||tab.openerTab!=null&&!tab.committedPage)){
          closeTab(tab);
        }
      }
    });
    permissions=new BrowserPermissions(this,this::web,this::message);
    loadFingerprintState();
    String initial=intentAddress(getIntent());
    if(state!=null&&openedEnvironment.environmentId.equals(state.getString(EnvironmentOverviewUi.ID))
        &&openedEnvironment.generation==state.getInt(EnvironmentOverviewUi.GENERATION,-1)
        &&state.getStringArrayList("browser.urls")!=null){
      ArrayList<String> urls=state.getStringArrayList("browser.urls");int at=state.getInt("browser.selected");
      for(String url:urls)if(tabs.size()<MAX_TABS&&BrowserAddressPolicy.allowed(url))tabs.add(new Tab(url));
      if(!tabs.isEmpty())select(tabs.get(Math.max(0,Math.min(at,tabs.size()-1))));
    }
    if(tabs.isEmpty()&&initial==null&&BrowserPreferences.restoreTabs(this)){
      BrowserLibrary.SavedTabs saved=library.restoreTabs(openedEnvironment);
      if(saved!=null&&!saved.urls.isEmpty()){
        for(String url:saved.urls)if(tabs.size()<MAX_TABS&&BrowserAddressPolicy.allowed(url))tabs.add(new Tab(url));
        if(!tabs.isEmpty())select(tabs.get(Math.max(0,Math.min(saved.selected,tabs.size()-1))));
      }
    }
    if(tabs.isEmpty()&&initial!=null)openAddress(initial);
    if(tabs.isEmpty())newTab(BrowserPreferences.home(this));
    if(tabs.isEmpty())newTab(BrowserAddressPolicy.home());
    runtime.start();
  }

  static String intentAddress(Intent intent){return BrowserPreferences.openingAddress(intent);}
  static boolean legacyFixtureEnabled(Context context){
    if(!"local.pocketchat.test".equals(context.getPackageName()))return false;
    Bundle flags=AppVersion.metadata(context);
    return flags!=null&&flags.getBoolean("local.pocketchat.LEGACY_WEBVIEW_FIXTURE");
  }

  private EnvironmentSpec.Identity environmentIdentity(){
    int slot=Profiles.slot(this);
    try{
      return BrowserPreferences.startBrowser(this)?ProfileCatalog.get(this).identity(slot):null;
    }catch(java.io.IOException|RuntimeException unavailable){return null;}
  }

  private boolean acceptsOpening(Intent intent){
    if(intent==null)return true;
    if(Intent.ACTION_VIEW.equals(intent.getAction()))return Profiles.slot(this)==0;
    if(!intent.hasExtra(EnvironmentOverviewUi.SLOT)&&!intent.hasExtra(EnvironmentOverviewUi.ID)&&!intent.hasExtra(EnvironmentOverviewUi.GENERATION))
      return !intent.hasExtra(OPEN_DIAGNOSTICS);
    return openedEnvironment.slot==intent.getIntExtra(EnvironmentOverviewUi.SLOT,-1)
      &&openedEnvironment.generation==intent.getIntExtra(EnvironmentOverviewUi.GENERATION,-1)
      &&openedEnvironment.environmentId.equals(intent.getStringExtra(EnvironmentOverviewUi.ID));
  }

  private void showRequestedDiagnostics(){
    Intent intent=getIntent();
    if(intent==null||Intent.ACTION_VIEW.equals(intent.getAction()))return;
    String diagnostics=intent.getStringExtra(OPEN_DIAGNOSTICS);
    intent.removeExtra(OPEN_DIAGNOSTICS);
    if(NETWORK_CHECK.equals(diagnostics)&&networkUi!=null)networkUi.show(true);
    else if(FINGERPRINT_CHECK.equals(diagnostics))showFingerprintSettings();
  }

  void openAddress(String url){
    if(url==null)return;
    for(Tab tab:tabs)if(url.equals(tab.url)){select(tab);return;}
    newTab(url);
  }

  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);
    if(openedEnvironment==null||!openedEnvironment.equals(environmentIdentity())){leaveBrowser();return;}
    if(!acceptsOpening(intent))return;
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    setIntent(intent);
    if(runtime!=null)openAddress(intentAddress(intent));
  }

  int dp(int value){return ReferenceUi.dp(this,value);}

  void buildUi(){
    root=DesignUi.column(this);root.setBackgroundColor(ReferenceUi.canvasBg());root.setClipChildren(false);root.setClipToPadding(false);
    address=DesignUi.button(this,"网址或搜索",false,this::openAddressDialog);
    address.setAllCaps(false);
    BrowserToolbarUi.address(address);
    address.setPadding(dp(12),dp(8),dp(14),dp(8));
    GlassMotion.press(address,false);
    BrowserToolbarUi.attachAddressGestures(address,()->switchTabBy(-1,true),()->switchTabBy(1,true),this::showTabs,()->BrowserSheetsUi.showAddressLongPress(this));
    LinearLayout topHeader=DesignUi.column(this);topHeader.setClipChildren(false);topHeader.setClipToPadding(false);
    topBar=DesignUi.row(this);topBar.setGravity(Gravity.CENTER_VERTICAL);topBar.setPadding(dp(12),dp(3),dp(12),dp(5));topBar.setMinimumHeight(dp(46));topBar.setClipChildren(false);topBar.setClipToPadding(false);
    environmentName=ReferenceUi.text(this,Profiles.display(this,Profiles.slot(this)),14,DesignUi.GLASS_INK,true);ReferenceUi.readable(environmentName);ReferenceUi.single(environmentName);
    environmentName.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    environmentName.setMinWidth(dp(84));environmentName.setMaxWidth(dp(164));environmentName.setMinHeight(dp(36));environmentName.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);environmentName.setPadding(dp(12),dp(5),dp(13),dp(5));
    syncEnvironmentIcon();
    environmentName.setBackground(DesignUi.glass(this,18));GlassMotion.press(environmentName,false);
    environmentTouch=new BrowserToolbarUi.EnvironmentButton(this,environmentName,this::openEnvironmentsHome,()->EnvironmentSwitcherUi.show(this));
    environmentTouch.setContentDescription("当前环境："+environmentName.getText()+"，点按回到环境页，长按切换环境");
    environmentTouch.setTooltipText(environmentName.getText()+" · 点按回环境页 · 长按切换");
    topBar.addView(environmentTouch,new LinearLayout.LayoutParams(-2,-2));
    networkUi=new ChromiumNetworkUi(this);networkLine=networkUi.row;
    LinearLayout.LayoutParams netLp=new LinearLayout.LayoutParams(0,dp(40),1);netLp.setMarginStart(dp(8));
    topBar.addView(networkLine,netLp);
    topHeader.addView(topBar,new LinearLayout.LayoutParams(-1,dp(46)));
    networkDivider=new View(this);networkDivider.setBackgroundColor(ReferenceUi.dividerColor());networkDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    topHeader.addView(networkDivider,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(this,0.55f)))));
    identityHeader=topHeader;networkBand=null;root.addView(topHeader,new LinearLayout.LayoutParams(-1,-2));
    congestionBar=DesignUi.row(this);
    congestionBar.setGravity(Gravity.CENTER_VERTICAL);
    congestionBar.setPadding(dp(12),dp(6),dp(8),dp(6));
    congestionBar.setBackgroundColor(ReferenceUi.tone(0xfffff6e6,0xff2b2214));
    congestionText=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"",12,ReferenceUi.amberInk(),false));
    congestionText.setMaxLines(2);
    congestionText.setEllipsize(TextUtils.TruncateAt.END);
    congestionBar.addView(congestionText,new LinearLayout.LayoutParams(0,-2,1));
    congestionSwitchBtn=new Button(this);
    congestionSwitchBtn.setAllCaps(false);
    congestionSwitchBtn.setText("一键切换");
    congestionSwitchBtn.setTextSize(12);
    congestionSwitchBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    congestionSwitchBtn.setTextColor(android.graphics.Color.WHITE);
    congestionSwitchBtn.setMinHeight(dp(32));
    congestionSwitchBtn.setMinimumHeight(dp(32));
    congestionSwitchBtn.setPadding(dp(12),dp(4),dp(12),dp(4));
    congestionSwitchBtn.setBackground(ReferenceUi.surface(this,ReferenceUi.brandBlue(),16,android.graphics.Color.TRANSPARENT));
    ReferenceUi.attachPressScale(congestionSwitchBtn,0.95f);
    LinearLayout.LayoutParams swLp=new LinearLayout.LayoutParams(-2,-2);swLp.setMarginStart(dp(8));
    congestionBar.addView(congestionSwitchBtn,swLp);
    Button dismissCongestion=ReferenceUi.iconButton(this,"close","暂不提示",()->{if(networkUi!=null)networkUi.snoozeCongestion();});
    congestionBar.addView(dismissCongestion,new LinearLayout.LayoutParams(dp(36),dp(36)));
    congestionBar.setVisibility(View.GONE);
    root.addView(congestionBar,new LinearLayout.LayoutParams(-1,-2));
    findBar=DesignUi.row(this);findBar.setGravity(Gravity.CENTER_VERTICAL);findBar.setPadding(dp(10),dp(6),dp(6),dp(6));findBar.setBackgroundColor(ReferenceUi.frostBg());findText=new EditText(this);findText.setSingleLine(true);findText.setTextSize(14.5f);findText.setTextColor(ReferenceUi.inkPrimary());findText.setHintTextColor(ReferenceUi.secondaryInk());findText.setBackground(new ReferenceUi.FieldWell(this));findText.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)findText.setFallbackLineSpacing(true);findText.setMinimumHeight(dp(42));findText.setPadding(dp(12),dp(8),dp(12),dp(8));findText.setHint("在网页中查找");findText.setContentDescription("页内查找文字");findText.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    findText.setOnEditorActionListener((view,action,event)->{if(action==EditorInfo.IME_ACTION_SEARCH||action==EditorInfo.IME_ACTION_DONE||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,true,false,true);}return true;}return false;});
    findBar.addView(findText,new LinearLayout.LayoutParams(0,-2,1));
    findCount=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(this,"",12,ReferenceUi.secondaryInk(),true)));findCount.setPadding(dp(8),0,dp(4),0);findBar.addView(findCount);
    findBar.addView(BrowserToolbarUi.action(this,"back","上一个匹配",()->{String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,false,false,true);}}),new LinearLayout.LayoutParams(dp(44),dp(44)));
    findBar.addView(BrowserToolbarUi.action(this,"chevron-right","下一个匹配",()->{String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,true,false,true);}}),new LinearLayout.LayoutParams(dp(44),dp(44)));
    findBar.addView(BrowserToolbarUi.action(this,"close","关闭页内查找",this::closeFind),new LinearLayout.LayoutParams(dp(44),dp(44)));findBar.setVisibility(View.GONE);root.addView(findBar);
    findText.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int n){}
      public void onTextChanged(CharSequence s,int a,int b,int c){
        CefriumBrowser bView=web();if(bView==null||bView.isClosed())return;
        String q=s==null?"":s.toString();
        lastFindQuery=q;findAutoFocused=false;
        if(q.isEmpty()){findCount.setText("");bView.stopFinding(true);}
        else bView.find(q,true,false,false);
      }
      public void afterTextChanged(Editable e){}
    });
    FrameLayout stage=new FrameLayout(this);
    content=new FrameLayout(this);
    content.setFocusable(true);
    content.setFocusableInTouchMode(true);
    content.requestFocus();
    stage.addView(content,new FrameLayout.LayoutParams(-1,-1));
    startStage=buildStartStage();
    stage.addView(startStage,new FrameLayout.LayoutParams(-1,-1));
    progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);ReferenceUi.styleProgressBar(progress,ReferenceUi.brandAccent());progress.setVisibility(View.GONE);
    stage.addView(progress,new FrameLayout.LayoutParams(-1,Math.max(dp(2),Math.round(ReferenceUi.dpF(this,2.5f))),Gravity.TOP));
    notice=ReferenceUi.prose(ReferenceUi.workspaceText(this,"正在准备独立 Chromium 引擎与网络…",12,ReferenceUi.inkPrimary(),true));
    notice.setTypeface(ReferenceUi.TYPE_MEDIUM);
    notice.setMaxLines(2);notice.setEllipsize(TextUtils.TruncateAt.END);
    notice.setMaxWidth(dp(344));
    notice.setGravity(Gravity.CENTER_VERTICAL);
    notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    notice.setPadding(dp(14),dp(8),dp(14),dp(8));
    notice.setBackground(new ReferenceUi.AdaptiveSurface(this,14,0xf2ffffff,0xf2171a21,0x1a0f172a,0x24ffffff,Math.max(1,dp(1))));
    notice.setElevation(dp(4));
    notice.setVisibility(View.GONE);
    ReferenceUi.attachPressScale(notice,0.975f);
    notice.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      String cur=notice.getText()==null?"":notice.getText().toString();
      if(isTransientNotice(cur)){message("");return;}
      if(routeSuspendedShowing&&runtime!=null){runtime.refresh(true);return;}
      if(selected!=null&&selected.rendererUnresponsive&&fp!=null&&fp.readyForSurface()&&runtime!=null&&runtime.allowed()){
        selected.rendererUnresponsive=false;selected.failed=false;selected.crashRecoveryCount=0;
        message("");retire(selected);selected.savedNavigation=null;showSelected();updateChrome();return;
      }
      if(selected!=null&&selected.failed&&fp!=null&&fp.readyForSurface()&&runtime!=null&&runtime.allowed()){
        selected.failed=false;selected.crashRecoveryCount=0;message("");reloadOrStop();return;
      }
      if(selected!=null)selected.fingerprintError="";loadFingerprintState();if(runtime!=null)runtime.refresh(true);
    });
    FrameLayout.LayoutParams noticeLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    noticeLp.topMargin=dp(10);noticeLp.leftMargin=dp(14);noticeLp.rightMargin=dp(14);
    stage.addView(notice,noticeLp);
    gestureHud=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"",13,ReferenceUi.inkPrimary(),true));
    gestureHud.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    gestureHud.setSingleLine(true);gestureHud.setEllipsize(TextUtils.TruncateAt.END);
    gestureHud.setMaxWidth(dp(280));
    gestureHud.setPadding(dp(14),dp(8),dp(14),dp(8));
    gestureHud.setBackground(new ReferenceUi.AdaptiveSurface(this,999,0xf0ffffff,0xf0171a21,0x1a0f172a,0x24ffffff,Math.max(1,dp(1))));
    gestureHud.setElevation(dp(6));
    gestureHud.setClickable(false);gestureHud.setFocusable(false);
    gestureHud.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    gestureHud.setVisibility(View.GONE);
    FrameLayout.LayoutParams hudLp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    hudLp.bottomMargin=dp(14);
    stage.addView(gestureHud,hudLp);
    root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
    content.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->viewport.onContentLayoutChanged(r-l,b-t));
    home=BrowserToolbarUi.action(this,"home","打开当前环境主页，长按切换反重力、ChatGPT、Claude、Gemini 或自定义主页",()->go(BrowserPreferences.home(this)));
    home.setLongClickable(true);
    home.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);BrowserSheetsUi.showHomeQuickSheet(this);return true;});
    home.setTooltipText("主页 · 长按快速切换网站");
    windows=BrowserToolbarUi.tabCountAction(this,"网页窗口",this::showTabs);
    tools=BrowserToolbarUi.action(this,"grid","网页工具",this::toolsSheet);
    menu=BrowserToolbarUi.action(this,"more","浏览器菜单",this::menu);
    browserBar=new BrowserToolbarUi.NavigationBar(this,address,home,windows,tools,menu);
    browserBar.attachBarSwipeGestures(()->switchTabBy(-1,true),()->switchTabBy(1,true));
    root.addView(browserBar,new LinearLayout.LayoutParams(-1,-2));
    applyResponsiveChrome();
    setContentView(root);ReferenceUi.insets(this,root,viewport::onKeyboardVisibilityChanged,new ReferenceUi.ImeAnimationListener(){
      @Override public void onImeAnimationStart(){viewport.onImeAnimationStart();}
      @Override public void onImeAnimationEnd(boolean visible){viewport.onImeAnimationEnd(visible);}
    });
  }

  private LinearLayout buildStartStage(){
    LinearLayout wrap=DesignUi.column(this);
    wrap.setGravity(Gravity.CENTER);
    wrap.setBackgroundColor(ReferenceUi.canvasBg());
    wrap.setPadding(dp(22),dp(24),dp(22),dp(24));
    LinearLayout card=DesignUi.column(this);
    card.setGravity(Gravity.CENTER_HORIZONTAL);
    card.setPadding(dp(22),dp(28),dp(22),dp(22));
    card.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(this,24f));

    int slot=openedEnvironment!=null?openedEnvironment.slot:Profiles.slot(this);
    EnvironmentWorkspaceStyle.Emblem emblem=new EnvironmentWorkspaceStyle.Emblem(this,true);
    emblem.bind(slot);
    card.addView(emblem,new LinearLayout.LayoutParams(dp(60),dp(60)));

    startStageTitle=ReferenceUi.heroTitle(this,Profiles.display(this,slot));
    startStageTitle.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams tLp=new LinearLayout.LayoutParams(-1,-2);tLp.topMargin=dp(14);
    card.addView(startStageTitle,tLp);

    LinearLayout pills=DesignUi.row(this);
    pills.setGravity(Gravity.CENTER);
    String rawVer=CefriumEngine.chromiumVersion();
    String major=rawVer!=null&&rawVer.contains(".")?rawVer.substring(0,rawVer.indexOf('.')):"158";
    TextView p1=ReferenceUi.microTag(this,"Chromium "+major,2);
    TextView p2=ReferenceUi.microTag(this,"17 项反指纹",1);
    TextView p3=ReferenceUi.microTag(this,"隔离槽 "+String.format(Locale.ROOT,"%02d",slot+1),0);
    LinearLayout.LayoutParams p2Lp=new LinearLayout.LayoutParams(-2,-2);p2Lp.setMarginStart(dp(6));
    LinearLayout.LayoutParams p3Lp=new LinearLayout.LayoutParams(-2,-2);p3Lp.setMarginStart(dp(6));
    pills.addView(p1);pills.addView(p2,p2Lp);pills.addView(p3,p3Lp);
    LinearLayout.LayoutParams pillsLp=new LinearLayout.LayoutParams(-1,-2);pillsLp.topMargin=dp(10);
    card.addView(pills,pillsLp);

    LinearLayout homeRow=DesignUi.row(this);
    homeRow.setGravity(Gravity.CENTER_VERTICAL);
    homeRow.setPadding(dp(14),dp(10),dp(12),dp(10));
    homeRow.setMinimumHeight(dp(44));
    homeRow.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new ReferenceSurfaces.RecessedBoxDrawable(this,14f),
        new ReferenceSurfaces.AdaptiveSurface(this,14,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
    startStageHomeIcon=new ImageView(this);
    startStageHomeIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams hiLp=new LinearLayout.LayoutParams(dp(24),dp(24));hiLp.setMarginEnd(dp(9));
    homeRow.addView(startStageHomeIcon,hiLp);
    syncStartStageHomeIcon(false);
    TextView hKey=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"默认主页",12,ReferenceUi.secondaryInk(),false));
    homeRow.addView(hKey,new LinearLayout.LayoutParams(-2,-2));
    startStageHomeVal=ReferenceUi.crisp(ReferenceUi.workspaceText(this,BrowserPreferences.homeLabel(this),13,ReferenceUi.inkPrimary(),true));
    startStageHomeVal.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    startStageHomeVal.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    startStageHomeVal.setSingleLine(true);startStageHomeVal.setEllipsize(TextUtils.TruncateAt.END);
    startStageHomeVal.setPadding(dp(8),0,dp(4),0);
    homeRow.addView(startStageHomeVal,new LinearLayout.LayoutParams(0,-2,1));
    ImageView hChev=new ImageView(this);
    hChev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    hChev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    homeRow.addView(hChev,new LinearLayout.LayoutParams(dp(13),dp(13)));
    homeRow.setClickable(true);homeRow.setFocusable(true);
    homeRow.setContentDescription("切换默认主页，支持反重力、ChatGPT、Claude、Gemini 与自定义");
    ReferenceUi.attachPressScale(homeRow,0.975f);
    homeRow.setOnClickListener(v->{ReferenceUi.hapticTick(v);BrowserSettingsUi.show(this,this::onHomePreferenceChanged);});
    LinearLayout.LayoutParams hrLp=new LinearLayout.LayoutParams(-1,-2);hrLp.topMargin=dp(16);
    card.addView(homeRow,hrLp);

    LinearLayout banner=DesignUi.row(this);
    banner.setGravity(Gravity.CENTER_VERTICAL);
    banner.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(this,14f));
    banner.setPadding(dp(14),dp(12),dp(14),dp(12));
    ImageView bDot=new ImageView(this);
    bDot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(this,ReferenceUi.amberAccent()));
    bDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams biLp=new LinearLayout.LayoutParams(dp(10),dp(10));biLp.setMarginEnd(dp(10));
    banner.addView(bDot,biLp);
    startStageReason=ReferenceUi.prose(ReferenceUi.workspaceText(this,"正在准备独立 Chromium 引擎与网络…",13,ReferenceUi.inkPrimary(),false));
    startStageReason.setTypeface(ReferenceUi.TYPE_MEDIUM);
    banner.addView(startStageReason,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams bnLp=new LinearLayout.LayoutParams(-1,-2);bnLp.topMargin=dp(10);
    card.addView(banner,bnLp);

    startStageConfigBtn=DesignUi.button(this,"配置当前环境线路",true,()->{
      ReferenceUi.hapticClick(startStageConfigBtn);
      openNetworkSettings();
    });
    ReferenceUi.stylePill(startStageConfigBtn,true,false);
    LinearLayout.LayoutParams cLp=new LinearLayout.LayoutParams(-1,dp(48));cLp.topMargin=dp(18);
    card.addView(startStageConfigBtn,cLp);

    startStageRetryBtn=DesignUi.button(this,"重新检测连接",false,()->{
      ReferenceUi.hapticTick(startStageRetryBtn);
      if(selected!=null)selected.fingerprintError="";
      loadFingerprintState();
      if(runtime!=null)runtime.refresh(true);
    });
    ReferenceUi.stylePill(startStageRetryBtn,false,false);
    LinearLayout.LayoutParams rLp=new LinearLayout.LayoutParams(-1,dp(46));rLp.topMargin=dp(10);
    card.addView(startStageRetryBtn,rLp);

    LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);
    card.setLayoutParams(cardLp);
    wrap.addView(card,cardLp);
    return wrap;
  }

  private void syncStartStageHomeIcon(boolean animate){
    if(startStageHomeIcon==null)return;
    BrowserHomePresets.Preset p=BrowserHomePresets.match(BrowserPreferences.home(this));
    String glyph=p!=null?p.glyph:"home";
    startStageHomeIcon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(this,glyph,24,false,false));
    if(animate&&ReferenceUi.animationsEnabled()){
      startStageHomeIcon.animate().cancel();
      startStageHomeIcon.setScaleX(0.82f);startStageHomeIcon.setScaleY(0.82f);
      startStageHomeIcon.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
    }
  }

  void onHomePreferenceChanged(){
    if(destroyed||isFinishing())return;
    String nextHome=BrowserPreferences.home(this);
    if(startStageHomeVal!=null){
      startStageHomeVal.setText(BrowserPreferences.homeLabel(this));
      startStageHomeVal.setTextColor(ReferenceUi.inkPrimary());
      ReferenceUi.animateContentReveal(startStageHomeVal,0);
    }
    syncStartStageHomeIcon(true);
    if(selected!=null&&!selected.committedPage&&!routeReady){
      selected.url=nextHome;
      updateChrome();
    }
  }

  private void syncStartStage(boolean ready,String reason){
    routeReady=ready;
    if(startStage==null)return;
    if(ready){
      if(startStage.getVisibility()==View.VISIBLE){
        startStage.animate().cancel();
        if(ReferenceUi.animationsEnabled()){
          startStage.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(180).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
            if(routeReady&&startStage!=null){
              startStage.setVisibility(View.GONE);
              startStage.setAlpha(1f);startStage.setScaleX(1f);startStage.setScaleY(1f);
            }
          }).start();
        }else{
          startStage.setVisibility(View.GONE);
        }
      }
      return;
    }
    startStage.animate().cancel();
    startStage.setScaleX(1f);startStage.setScaleY(1f);
    if(startStageHomeVal!=null){
      startStageHomeVal.setText(BrowserPreferences.homeLabel(this));
      startStageHomeVal.setTextColor(ReferenceUi.inkPrimary());
    }
    syncStartStageHomeIcon(false);
    if(startStageTitle!=null){
      int slot=openedEnvironment!=null?openedEnvironment.slot:Profiles.slot(this);
      startStageTitle.setText(Profiles.display(this,slot));
      startStageTitle.setTextColor(ReferenceUi.inkPrimary());
    }
    if(startStageReason!=null){
      String text=reason==null||reason.trim().isEmpty()?"请先为当前环境配置浏览器线路":reason.trim();
      startStageReason.setText(text);
      startStageReason.setTextColor(ReferenceUi.inkPrimary());
    }
    if(startStage.getVisibility()!=View.VISIBLE){
      startStage.setVisibility(View.VISIBLE);
      if(ReferenceUi.animationsEnabled()){
        startStage.setAlpha(0f);startStage.setTranslationY(dp(10));startStage.setScaleX(0.985f);startStage.setScaleY(0.985f);
        startStage.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(235).setInterpolator(ReferenceUi.SPRING_OUT).start();
      }else{
        startStage.setAlpha(1f);startStage.setTranslationY(0f);
      }
    }else if(startStage.getAlpha()<0.99f){
      startStage.animate().alpha(1f).setDuration(150).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
  }

  private void syncDesktopViewport(Tab tab,CefriumBrowser view){viewport.syncDesktopViewport(tab,view);}
  private void syncDesktopViewport(Tab tab,CefriumBrowser view,boolean documentCommitted){viewport.syncDesktopViewport(tab,view,documentCommitted);}

  private void cancelPendingAuthTransition(Tab tab){
    if(tab!=null&&tab.pendingAuthTransition!=null){
      fingerprintMain.removeCallbacks(tab.pendingAuthTransition);
      tab.pendingAuthTransition=null;
    }
  }

  /**
   * Executes Google Auth UA/Client-Hints switching asynchronously on the main looper so
   * CefriumBrowser.setUserAgentOverride is never called synchronously inside Chromium's
   * NavigationThrottle (onBeforeNavigate) or navigation-commit callbacks.
   */
  private void scheduleDeferredGoogleAuthNavigation(Tab tab,CefriumBrowser source,String url,boolean reloadUrl){
    if(destroyed||tab==null||source==null||url==null||url.isEmpty())return;
    cancelPendingAuthTransition(tab);
    final long navGen=tab.generation;
    final Runnable task=new Runnable(){
      @Override public void run(){
        if(tab.pendingAuthTransition==this)tab.pendingAuthTransition=null;
        if(destroyed||!live(tab,source)||tab.generation!=navGen)return;
        if(reloadUrl){
          if(!fingerprintTraffic(tab,source)||!BrowserAddressPolicy.allowed(url))return;
          tab.url=url;
          tab.committedPage=false;
          tab.lastDesktopOrigin="";
          tab.lastViewportSignature="";
          tab.lastZoomHost="";
          syncGoogleAuthCompat(tab,source,url);
          tab.loading=true;
          tab.failed=false;
          try{source.loadUrl(url);}catch(RuntimeException ignored){}
          if(tab==selected)updateChrome();
          return;
        }
        tab.lastDesktopOrigin="";
        tab.lastViewportSignature="";
        tab.lastZoomHost="";
        syncGoogleAuthCompat(tab,source,url);
        if(!tab.googleAuthCompatActive)syncDesktopViewport(tab,source,true);
      }
    };
    tab.pendingAuthTransition=task;
    fingerprintMain.post(task);
  }

  void syncGoogleAuthCompat(Tab tab,CefriumBrowser view,String url){
    if(destroyed||tab==null||view==null||view.isClosed()||fp==null||fp.spec==null||fp.state==null)return;
    boolean want=GoogleAuthCompatPolicy.isGoogleAuthUrl(url);
    if(want==tab.googleAuthCompatActive)return;
    tab.googleAuthCompatActive=want;
    tab.lastViewportSignature="";
    tab.lastZoomHost="";
    if(want){
      tab.desktopMetricsApplied=false;
      tab.lastDesktopOrigin="";
      ChromiumFingerprintRuntime.applyGoogleAuthIdentity(view,fp.spec,fp.currentExitCountryCode());
    }else{
      double[] coords=fp.currentExitCoordinates();
      ChromiumFingerprintRuntime.restoreEnvironmentIdentity(
          view,runtime==null?null:runtime.profile(),fp.spec,fp.state.seed,
          fp.currentExitCountryCode(),fp.currentExitTimezone(),
          coords!=null?coords[0]:Double.NaN,coords!=null?coords[1]:Double.NaN);
      if(tab.desktop)applyDesktopPresentation(tab,view,true,false,false,null);
    }
  }

  void updateBrowserBar(){
    if(fullscreenMode){
      if(identityHeader!=null)identityHeader.setVisibility(View.GONE);
      if(networkBand!=null)networkBand.setVisibility(View.GONE);
      if(browserBar!=null)browserBar.setVisibility(View.GONE);
      if(notice!=null)notice.setVisibility(View.GONE);
      if(startStage!=null)startStage.setVisibility(View.GONE);
      if(congestionBar!=null)congestionBar.setVisibility(View.GONE);
      if(findBar!=null)findBar.setVisibility(View.GONE);
      if(progress!=null)progress.setVisibility(View.GONE);
      return;
    }
    if(identityHeader!=null)identityHeader.setVisibility(View.VISIBLE);
    if(networkBand!=null)networkBand.setVisibility(View.VISIBLE);
    if(notice!=null&&notice.getText().length()>0&&notice.getVisibility()!=View.VISIBLE)ReferenceUi.animateSlideVisibility(notice,true,-8f);
    if(networkUi!=null)networkUi.renderCongestionBar();
    if(progress!=null){
      if(selected!=null&&selected.loading){
        if(progress.getVisibility()!=View.VISIBLE)setLoadingProgress(Math.max(12,lastProgressValue>0&&lastProgressValue<100?lastProgressValue:15));
      }else if(progress.getVisibility()==View.VISIBLE){
        lastProgressValue=100;setLoadingProgress(100);
      }
    }
    if(browserBar!=null){int visible=keyboardVisible?View.GONE:View.VISIBLE;if(browserBar.getVisibility()!=visible)browserBar.setVisibility(visible);}
  }

  void applyDesktopPresentation(CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply){
    applyDesktopPresentation(null,view,desktop,resetZoom,forceReapply,null);
  }

  void applyDesktopPresentation(CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(null,view,desktop,resetZoom,forceReapply,onReady);
  }

  void applyDesktopPresentation(Tab tab,CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply,Runnable onReady){
    viewport.applyDesktopPresentation(tab,view,desktop,resetZoom,forceReapply,onReady);
  }

  int zoomPercent(){return viewport.zoomPercent();}

  void setPageZoom(float next){viewport.setPageZoom(next);}

  private Tab findTab(CefriumBrowser source){
    if(source==null)return null;
    for(Tab tab:tabs)if(tab.web==source)return tab;
    return null;
  }

  void showEnvironments(){
    if(destroyed||isFinishing())return;
    try{startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
    catch(RuntimeException ignored){}
  }
  CefriumBrowser web(){return selected==null?null:selected.web;}
  String activeUserAgent(){return selected!=null&&selected.fingerprint!=null?selected.fingerprint.userAgent:"";}
  static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}
  private static String safeTitle(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getTitle();}catch(RuntimeException ignored){return null;}}
  void syncDarkMode(){
    if(destroyed)return;
    boolean dark=AppAppearance.dark();
    boolean changed=lastSyncedDarkMode==null||lastSyncedDarkMode!=dark;
    if(changed){
      lastSyncedDarkMode=dark;
      if(root!=null)root.setBackgroundColor(ReferenceUi.canvasBg());
      if(networkDivider!=null)networkDivider.setBackgroundColor(ReferenceUi.dividerColor());
      syncEnvironmentIcon();
      lastAddressScheme=-1;
      showCurrentAddress();
      if(windows!=null)windows.invalidate();
      if(networkUi!=null)networkUi.update();
      if(congestionBar!=null)congestionBar.setBackgroundColor(ReferenceUi.tone(0xfffff6e6,0xff2b2214));
      if(congestionText!=null)congestionText.setTextColor(ReferenceUi.amberInk());
      if(congestionSwitchBtn!=null)congestionSwitchBtn.setBackground(ReferenceUi.surface(this,ReferenceUi.brandBlue(),16,android.graphics.Color.TRANSPARENT));
      if(findBar!=null)findBar.setBackgroundColor(ReferenceUi.frostBg());
      if(findText!=null){findText.setTextColor(ReferenceUi.inkPrimary());findText.setHintTextColor(ReferenceUi.secondaryInk());findText.setBackground(new ReferenceUi.FieldWell(this));}
      if(findCount!=null)findCount.setTextColor(ReferenceUi.secondaryInk());
      if(progress!=null)ReferenceUi.styleProgressBar(progress,ReferenceUi.brandAccent());
      if(notice!=null){
        notice.setTextColor(ReferenceUi.inkPrimary());
        notice.setBackground(new ReferenceUi.AdaptiveSurface(this,14,0xf2ffffff,0xf2171a21,0x1a0f172a,0x24ffffff,Math.max(1,dp(1))));
      }
      if(startStageTitle!=null)startStageTitle.setTextColor(ReferenceUi.inkPrimary());
      if(startStageReason!=null)startStageReason.setTextColor(ReferenceUi.inkPrimary());
      if(startStageConfigBtn!=null)ReferenceUi.stylePill(startStageConfigBtn,true,false);
      if(startStageRetryBtn!=null)ReferenceUi.stylePill(startStageRetryBtn,false,false);
      if(startStage!=null)startStage.setBackgroundColor(ReferenceUi.canvasBg());
      if(address!=null){BrowserToolbarUi.address(address);address.setPadding(dp(12),dp(8),dp(14),dp(8));GlassMotion.press(address,false);}
      if(gestureHud!=null){
        gestureHud.setTextColor(ReferenceUi.inkPrimary());
        gestureHud.setBackground(new ReferenceUi.AdaptiveSurface(this,999,0xf0ffffff,0xf0171a21,0x1a0f172a,0x24ffffff,Math.max(1,dp(1))));
      }
    }
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()&&(changed||tab.lastSyncedDarkMode==null||tab.lastSyncedDarkMode!=dark)){
        tab.lastSyncedDarkMode=dark;
        try{view.setDarkMode(dark);view.setBackgroundColor(ReferenceUi.canvasBg());}catch(RuntimeException ignored){}
      }
    }
  }
  boolean live(Tab tab,CefriumBrowser source){return !destroyed&&tabs.contains(tab)&&tab.web==source&&source!=null&&!source.isClosed();}
  private static boolean isTransientNotice(String text){
    if(text==null||text.isEmpty())return false;
    return text.startsWith("已")||text.startsWith("当前网页自测已完成")
        ||text.startsWith("当前已是系统默认浏览器")||text.startsWith("拦截配置未发生变化");
  }
  void message(String text){
    if(destroyed||notice==null)return;
    if(hideNoticeTask!=null){fingerprintMain.removeCallbacks(hideNoticeTask);hideNoticeTask=null;}
    String next=text==null?"":text;
    if(fullscreenMode||next.isEmpty()){
      notice.setText("");
      ReferenceUi.animateSlideVisibility(notice,false,-8f);
      return;
    }
    boolean same=next.contentEquals(notice.getText())&&notice.getVisibility()==View.VISIBLE;
    notice.setText(next);
    if(!same)ReferenceUi.animateSlideVisibility(notice,true,-8f);
    if(isTransientNotice(next)){
      final String token=next;
      hideNoticeTask=()->{
        hideNoticeTask=null;
        if(!destroyed&&notice!=null&&token.contentEquals(notice.getText())){
          notice.setText("");
          ReferenceUi.animateSlideVisibility(notice,false,-8f);
        }
      };
      fingerprintMain.postDelayed(hideNoticeTask,3400L);
    }
  }
  boolean fingerprintTraffic(Tab tab,CefriumBrowser view){return fp!=null&&fp.traffic(tab,view);}
  boolean fingerprintTrafficIo(Tab tab,CefriumBrowser view){return fp!=null&&fp.trafficIo(tab,view);}
  void loadFingerprintState(){if(fp!=null)fp.loadState();}
  void revalidateFingerprintState(){if(fp!=null)fp.revalidateOnResume();}
  void retireFingerprintBinding(Tab tab){if(fp!=null)fp.retireBinding(tab);}
  void validateFingerprintSurface(Tab tab,CefriumBrowser view){if(fp!=null)fp.validateSurface(tab,view);}
  void ensureFingerprintBinding(Tab tab){if(fp!=null)fp.ensureBinding(tab);}
  void startFingerprintSurface(Tab tab,CefriumBrowser view){if(fp!=null)fp.startSurface(tab,view);}
  void failFingerprintSurface(Tab tab,CefriumBrowser view,Exception failure){if(fp!=null)fp.failSurface(tab,view,failure);}
  void invalidateFingerprintObservation(){if(fp!=null)fp.invalidateObservation();}
  void beforeFingerprintNavigation(Tab tab){if(fp!=null)fp.beforeNavigation(tab);}
  void showFingerprintSettings(){if(fp!=null)fp.showSettings();}
  void showLanguageSheet(){if(fp!=null)fp.showLanguageSheet();}
  String currentLanguageLabel(){return fp!=null?fp.currentLanguageLabel():"跟随出口 IP";}
  void requestFingerprintDesktop(boolean desktop){if(fp!=null)fp.requestDesktop(desktop);}

  boolean beginPageNavigation(Tab tab,CefriumBrowser view){
    if(!live(tab,view))return false;
    cancelPendingAuthTransition(tab);
    Tab selection=selected;
    beforeFingerprintNavigation(tab);
    long navigation=tab.generation;
    if(view!=null){
      files.cancelFor(view);
      if(!pageNavigationCurrent(tab,view,selection,navigation))return false;
      permissions.onNavigation(view);
    }
    return pageNavigationCurrent(tab,view,selection,navigation);
  }

  boolean pageNavigationCurrent(Tab tab,CefriumBrowser view,Tab selection,long navigation){
    return live(tab,view)&&selected==selection&&tab.generation==navigation;
  }

  void finishedPage(Tab tab,CefriumBrowser source,String url){
    if(!live(tab,source))return;
    boolean wasRestoring=tab.restoringNavigation;
    tab.restoringNavigation=false;
    if(wasRestoring&&!BrowserAddressPolicy.allowed(url)&&BrowserAddressPolicy.allowed(tab.url)&&fingerprintTraffic(tab,source)){
      tab.loading=true;
      try{source.loadUrl(tab.url);}catch(RuntimeException ignored){}
      if(tab==selected)updateChrome();
      return;
    }
    tab.loading=false;
    if(!tab.failed&&BrowserAddressPolicy.allowed(url)){
      tab.committedPage=true;
      tab.url=url;
      syncDesktopViewport(tab,source);
      String liveTitle=safeTitle(source);
      if(liveTitle!=null&&!liveTitle.trim().isEmpty())tab.title=BrowserLibrary.title(liveTitle,url);
      library.remember("history",url,tab.title,200);
      persistOpenTabs();
      if(tab==selected&&foreground){
        if(tab.pendingThumbCapture!=null)fingerprintMain.removeCallbacks(tab.pendingThumbCapture);
        final long doneGen=tab.generation;
        Runnable task=()->{
          tab.pendingThumbCapture=null;
          if(!destroyed&&foreground&&selected==tab&&tab.generation==doneGen&&!tab.loading&&(viewport==null||!viewport.imeAnimating)){
            captureTabThumbnail(tab,true,null);
          }
        };
        tab.pendingThumbCapture=task;
        fingerprintMain.postDelayed(task,1800L);
      }
    }
    if(tab==selected)updateChrome();
  }

  private boolean hasLiveTabSurface(){
    for(Tab tab:tabs){
      if(tab.web!=null&&!tab.web.isClosed())return true;
    }
    return false;
  }

  void routeChanged(boolean ready,String reason){
    publishHeartbeat(ready,reason,true);
    if(destroyed)return;
    boolean configChanged=runtime==null||runtime.lastRouteLossConfigChanged;
    boolean preserveTabs=!ready&&BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(createdSurface,closingBrowser,hasLiveTabSurface(),configChanged);
    if(preserveTabs){
      routeReady=false;
      routeSuspendedShowing=true;
      if(files!=null)files.cancelActiveDownload();
      String banner=(reason!=null&&!reason.trim().isEmpty())?reason.trim()+"（已保留当前页，点此重试）":"线路重连中，已暂停联网并保留当前页";
      message(banner);
    }else{
      syncStartStage(ready,reason);
      if(ready){
        boolean recovered=routeSuspendedShowing;
        routeSuspendedShowing=false;
        message("");
        if(recovered)showGestureHud("线路已恢复");
        if(selected!=null)showSelected();
      }else{
        routeSuspendedShowing=false;
        message("");
        if(files!=null)files.cancelActiveDownload();
        exitFullscreenMode();
        for(Tab tab:tabs)retire(tab);
        content.removeAllViews();
      }
    }
    if(networkUi!=null)networkUi.update();
    updateChrome();
  }

  private void publishHeartbeat(boolean ready,String reason,boolean force){
    if(closingBrowser||destroyed||openedEnvironment==null||runtime==null||!ChromiumRuntime.isOwner(runtime))return;
    lastHeartbeat=SystemClock.elapsedRealtime();
    String mode;
    try{
      ProfileChatPrefs currentPrefs=ProfileChatPrefs.read(this,openedEnvironment.slot);
      if("internal".equals(currentPrefs.networkMode))mode="内置网络";
      else if(!currentPrefs.proxy.isEmpty())mode="应用代理";
      else mode=currentPrefs.requireExternalVpn?"手机 VPN":"手机网络";
    }catch(RuntimeException unavailable){mode="线路待核实";}
    ProfileCatalog.get(this).heartbeat(openedEnvironment,ready,mode,ready?"":reason,force);
  }

  private void clearHeartbeat(){
    closingBrowser=true;
    if(openedEnvironment!=null&&runtime!=null&&ChromiumRuntime.isOwner(runtime))
      ProfileCatalog.get(this).clearHeartbeat(openedEnvironment);
  }

  void newTab(String input){
    if(tabs.size()>=MAX_TABS){message("最多打开 8 个标签页，请先关闭一个标签页");showTabs();return;}
    try{Tab tab=new Tab(BrowserAddressPolicy.normalizeInput(input));tabs.add(tab);select(tab);persistOpenTabs();}catch(IllegalArgumentException invalid){message(invalid.getMessage());}
  }

  void switchTabBy(int delta){switchTabBy(delta,false);}

  void switchTabBy(int delta,boolean showHud){
    if(destroyed||tabs.isEmpty())return;
    if(tabs.size()==1){
      if(address!=null&&ReferenceUi.animationsEnabled()){
        float bump=-Math.signum(delta==0?1:delta)*ReferenceUi.dpF(this,9f);
        android.animation.ObjectAnimator a=android.animation.ObjectAnimator.ofFloat(address,View.TRANSLATION_X,0f,bump,-bump*0.32f,0f);
        a.setDuration(220);a.setInterpolator(ReferenceUi.DAMPED);a.start();
      }
      ReferenceUi.hapticTick(address!=null?address:root);
      if(showHud)showGestureHud("当前仅 1 个标签页 · 上滑地址栏新建",delta);
      else showGestureHud("当前仅 1 个标签页 · 上滑地址栏新建",delta);
      return;
    }
    int idx=tabs.indexOf(selected);
    if(idx<0)idx=0;
    int next=(idx+delta+tabs.size())%tabs.size();
    Tab target=tabs.get(next);
    select(target);
    if(address!=null&&ReferenceUi.animationsEnabled()){
      address.animate().cancel();
      float nudge=delta<0?-dp(8):dp(8);
      address.setTranslationX(nudge);
      address.animate().translationX(0f).setDuration(210).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
    if(showHud){
      String host=BrowserTrackerBlocker.normalizeSiteHost(target.url);
      String lbl=!host.isEmpty()?host:(target.title!=null&&!target.title.isEmpty()?target.title:"新标签页");
      String text=delta<0?("← "+(next+1)+"/"+tabs.size()+" · "+lbl):((next+1)+"/"+tabs.size()+" · "+lbl+" →");
      showGestureHud(text,delta);
    }
  }

  void showGestureHud(String text){showGestureHud(text,0);}

  void showGestureHud(String text,int direction){
    if(destroyed||gestureHud==null||text==null||text.isEmpty())return;
    if(hideGestureHudTask!=null)fingerprintMain.removeCallbacks(hideGestureHudTask);
    gestureHud.animate().cancel();
    gestureHud.setText(text);
    gestureHud.setVisibility(View.VISIBLE);
    if(ReferenceUi.animationsEnabled()){
      float dx=direction==0?0f:(direction<0?-dp(10):dp(10));
      gestureHud.setAlpha(0f);
      gestureHud.setTranslationX(dx);
      gestureHud.setTranslationY(dp(8));
      gestureHud.setScaleX(0.92f);gestureHud.setScaleY(0.92f);
      gestureHud.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(215).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
    }else{
      gestureHud.setAlpha(1f);gestureHud.setTranslationX(0f);gestureHud.setTranslationY(0f);gestureHud.setScaleX(1f);gestureHud.setScaleY(1f);
    }
    hideGestureHudTask=()->{
      hideGestureHudTask=null;
      if(destroyed||gestureHud==null)return;
      if(ReferenceUi.animationsEnabled()){
        gestureHud.animate().alpha(0f).translationY(dp(5)).scaleX(0.96f).scaleY(0.96f).setDuration(185).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
          if(!destroyed&&gestureHud!=null&&hideGestureHudTask==null)gestureHud.setVisibility(View.GONE);
        }).start();
      }else{
        gestureHud.setVisibility(View.GONE);
      }
    };
    fingerprintMain.postDelayed(hideGestureHudTask,1100L);
  }

  @Override protected boolean supportsAdaptiveOrientation(){return true;}

  void applyRequestedOrientation(){
    try{setRequestedOrientation(BrowserOrientationPolicy.androidOrientationValue(orientationMode,fullscreenMode));}
    catch(RuntimeException ignored){}
  }

  void applyImmersiveSystemBars(boolean immersive){
    try{
      Window w=getWindow();if(w==null)return;
      if(Build.VERSION.SDK_INT>=30){
        WindowInsetsController ctrl=w.getInsetsController();
        if(ctrl!=null){
          if(immersive){
            ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            ctrl.hide(WindowInsets.Type.statusBars()|WindowInsets.Type.navigationBars());
          }else{
            ctrl.show(WindowInsets.Type.statusBars()|WindowInsets.Type.navigationBars());
          }
        }
      }else{
        View decor=w.getDecorView();
        int flags=decor.getSystemUiVisibility();
        int mask=View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
        decor.setSystemUiVisibility(immersive?(flags|mask):(flags&~mask));
      }
    }catch(RuntimeException ignored){}
  }

  void applyResponsiveChrome(){
    android.content.res.Configuration cfg=getResources().getConfiguration();
    int wDp=cfg.screenWidthDp,hDp=cfg.screenHeightDp;
    if(wDp<=0||hDp<=0){
      float d=getResources().getDisplayMetrics().density;
      if(d<=0f)d=1f;
      wDp=Math.round(getResources().getDisplayMetrics().widthPixels/d);
      hDp=Math.round(getResources().getDisplayMetrics().heightPixels/d);
    }
    int barH=dp(BrowserOrientationPolicy.topBarHeightDp(wDp,hDp));
    boolean compact=BrowserOrientationPolicy.isCompactLandscape(wDp,hDp);
    if(topBar!=null){
      topBar.setMinimumHeight(barH);
      topBar.setPadding(dp(BrowserOrientationPolicy.isWideScreen(wDp)?16:12),dp(compact?1:3),dp(BrowserOrientationPolicy.isWideScreen(wDp)?16:12),dp(compact?2:5));
      ViewGroup.LayoutParams lp=topBar.getLayoutParams();
      if(lp!=null&&lp.height!=barH){lp.height=barH;topBar.setLayoutParams(lp);}
    }
    if(environmentName!=null){
      environmentName.setMaxWidth(dp(BrowserOrientationPolicy.envPillMaxWidthDp(wDp)));
    }
  }

  @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
    super.onConfigurationChanged(newConfig);
    if(destroyed)return;
    applyResponsiveChrome();
    updateBrowserBar();
    if(viewport!=null)viewport.onOrientationChanged();
  }

  void persistOpenTabs(){
    if(destroyed||library==null||openedEnvironment==null)return;
    if(!BrowserPreferences.restoreTabs(this)){
      if(!lastSavedTabsSignature.isEmpty()){lastSavedTabsSignature="";library.clearSavedTabs();}
      return;
    }
    ArrayList<String> urls=new ArrayList<>(tabs.size());
    StringBuilder sig=new StringBuilder();
    int selIdx=Math.max(0,tabs.indexOf(selected));
    sig.append(selIdx).append('|');
    for(Tab tab:tabs){
      if(tab.url!=null&&BrowserAddressPolicy.allowed(tab.url)){
        urls.add(tab.url);
        sig.append(tab.url).append('\n');
      }
    }
    String nextSig=sig.toString();
    if(nextSig.equals(lastSavedTabsSignature))return;
    lastSavedTabsSignature=nextSig;
    library.saveTabs(openedEnvironment,urls,selIdx);
  }

  void select(Tab tab){
    if(selected==tab)return;
    exitFullscreenMode();closeFind();invalidateFingerprintObservation();
    lastProgressValue=-1;
    if(selected!=null){
      Tab leaving=selected;
      if(leaving.pendingThumbCapture!=null){fingerprintMain.removeCallbacks(leaving.pendingThumbCapture);leaving.pendingThumbCapture=null;}
      retireFingerprintBinding(leaving);
      if(leaving.web!=null&&!leaving.web.isClosed()){
        viewport.onTabDeselected(leaving);
        files.cancelFor(leaving.web);permissions.onNavigation(leaving.web);
        pauseTabSurface(leaving,leaving.web);
        try{
          FrameLayout prevContainer=leaving.web.getSurfaceContainer();
          if(prevContainer!=null&&prevContainer.getVisibility()!=View.GONE)prevContainer.setVisibility(View.GONE);
        }catch(RuntimeException ignored){}
      }
    }
    selected=tab;
    if(selected!=null)selected.lastUsedMono=SystemClock.elapsedRealtime();
    showSelected();updateChrome();persistOpenTabs();
  }

  private static final int TAB_THUMB_WIDTH=360,TAB_THUMB_HEIGHT=256;

  /** Crops the upper viewport of a raw webpage bitmap and downscales into a compact RGB_565 thumbnail (~180 KB). */
  static Bitmap downscaleTabThumbnail(Bitmap raw){
    if(raw==null||raw.isRecycled())return null;
    int sw=raw.getWidth(),sh=raw.getHeight();
    if(sw<=2||sh<=2)return null;
    try{
      int targetW=Math.min(TAB_THUMB_WIDTH,sw);
      int targetH=Math.max(1,(int)Math.round(targetW*(TAB_THUMB_HEIGHT/(double)TAB_THUMB_WIDTH)));
      int cropH=Math.min(sh,Math.max(1,(int)Math.round(sw*(targetH/(double)targetW))));
      Bitmap out=Bitmap.createBitmap(targetW,targetH,Bitmap.Config.RGB_565);
      Canvas canvas=new Canvas(out);
      Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
      canvas.drawBitmap(raw,new Rect(0,0,sw,cropH),new Rect(0,0,targetW,targetH),paint);
      return out;
    }catch(RuntimeException|OutOfMemoryError ignored){
      return null;
    }
  }

  /** Asynchronously captures and caches a compact visual preview for a live Chromium tab. */
  void captureTabThumbnail(Tab tab,boolean force,Runnable onUpdated){
    if(destroyed||tab==null||!tabs.contains(tab)){if(onUpdated!=null)onUpdated.run();return;}
    CefriumBrowser view=tab.web;
    if(view==null||view.isClosed()){if(onUpdated!=null)onUpdated.run();return;}
    long now=SystemClock.elapsedRealtime();
    if(!force&&tab.thumbnail!=null&&!tab.thumbnail.isRecycled()&&now-tab.thumbnailCapturedAt<1800L){
      if(onUpdated!=null)onUpdated.run();return;
    }
    if(tab.thumbnailCapturing){if(onUpdated!=null)onUpdated.run();return;}
    tab.thumbnailCapturing=true;
    final long navGen=tab.generation;
    final Runnable safetyReset=()->{
      if(tab.thumbnailCapturing)tab.thumbnailCapturing=false;
    };
    fingerprintMain.postDelayed(safetyReset,2500L);
    try{
      view.captureBitmap(raw->{
        if(destroyed||raw==null||raw.isRecycled()){
          if(raw!=null&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
          fingerprintMain.post(()->{
            fingerprintMain.removeCallbacks(safetyReset);
            tab.thumbnailCapturing=false;
            if(onUpdated!=null&&!destroyed)onUpdated.run();
          });
          return;
        }
        try{
          thumbnailWorker.execute(()->{
            Bitmap scaled=null;
            try{
              if(!destroyed)scaled=downscaleTabThumbnail(raw);
            }finally{
              if(raw!=scaled&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
            }
            final Bitmap result=scaled;
            fingerprintMain.post(()->{
              fingerprintMain.removeCallbacks(safetyReset);
              tab.thumbnailCapturing=false;
              if(!destroyed&&tabs.contains(tab)&&tab.web==view&&tab.generation==navGen&&result!=null&&!result.isRecycled()){
                Bitmap old=tab.thumbnail;
                tab.thumbnail=result;
                tab.thumbnailCapturedAt=SystemClock.elapsedRealtime();
                if(old!=null&&old!=result&&!old.isRecycled())try{old.recycle();}catch(RuntimeException ignored){}
              }else if(result!=null&&!result.isRecycled()){
                try{result.recycle();}catch(RuntimeException ignored){}
              }
              if(onUpdated!=null&&!destroyed)onUpdated.run();
            });
          });
        }catch(java.util.concurrent.RejectedExecutionException closed){
          if(!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
          fingerprintMain.post(()->{
            fingerprintMain.removeCallbacks(safetyReset);
            tab.thumbnailCapturing=false;
          });
        }
      });
    }catch(RuntimeException ignored){
      fingerprintMain.removeCallbacks(safetyReset);
      tab.thumbnailCapturing=false;
      if(onUpdated!=null)onUpdated.run();
    }
  }

  void showSelected(){
    if(selected==null||runtime==null||!runtime.allowed())return;
    if(fp==null||!fp.readyForSurface()){message(fp==null?"正在确认此环境的独立 Chromium 配置…":fp.pendingReason());return;}
    if(!selected.fingerprintError.isEmpty()){message(selected.fingerprintError);return;}
    Tab tab=selected;
    tab.lastUsedMono=SystemClock.elapsedRealtime();
    boolean createdNow=tab.web==null;
    if(createdNow)createSurface(tab);
    CefriumBrowser view=tab.web;if(view==null||view.isClosed())return;
    FrameLayout container=view.getSurfaceContainer();
    for(int i=0;i<content.getChildCount();i++){
      View child=content.getChildAt(i);
      if(child!=container&&child.getVisibility()!=View.GONE)child.setVisibility(View.GONE);
    }
    boolean newlyAttached=container.getParent()!=content;
    if(newlyAttached){
      if(container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      content.addView(container,new FrameLayout.LayoutParams(-1,-1));
    }
    if(container.getVisibility()!=View.VISIBLE)container.setVisibility(View.VISIBLE);
    container.bringToFront();
    if(foreground){
      resumeTabSurface(tab,view);
    }else{
      pauseTabSurface(tab,view,createdNow);
    }
    if(!createdNow&&!tab.googleAuthCompatActive){
      syncDesktopViewport(tab,view);
    }
    if(tab.fingerprintReady){ensureFingerprintBinding(tab);startFingerprintSurface(tab,view);}
    else validateFingerprintSurface(tab,view);
    if(createdNow||newlyAttached)enforceTabHotWindow();
  }

  private static View findFocusableSurfaceChild(ViewGroup group){
    for(int i=group.getChildCount()-1;i>=0;i--){
      View child=group.getChildAt(i);
      if(child==null||child.getVisibility()!=View.VISIBLE)continue;
      if(child.isFocusable())return child;
      if(child instanceof ViewGroup){
        View nested=findFocusableSurfaceChild((ViewGroup)child);
        if(nested!=null)return nested;
      }
    }
    return null;
  }

  private void focusWebSurface(CefriumBrowser view){
    if(destroyed||view==null||view.isClosed())return;
    if(findBar!=null&&findBar.getVisibility()==View.VISIBLE)return;
    try{
      if(findText!=null&&findText.hasFocus())findText.clearFocus();
      FrameLayout container=view.getSurfaceContainer();
      if(container!=null){
        View target=findFocusableSurfaceChild(container);
        if(target!=null){
          if(!target.hasFocus())target.requestFocus();
        }else if(container.isFocusable()&&!container.hasFocus()){
          container.requestFocus();
        }
      }
      view.setFocus(true);
    }catch(RuntimeException ignored){}
  }

  private void resumeTabSurface(Tab tab,CefriumBrowser view){
    if(destroyed||tab==null||view==null||view.isClosed())return;
    try{
      if(BrowserStabilityPolicy.shouldResumeSurface(tab.surfaceResumed,true)){
        tab.surfaceResumed=true;
        view.onResume();
      }
      focusWebSurface(view);
      ChromiumFingerprintRuntime.nudgeSurfaceComposite(view);
    }catch(RuntimeException ignored){}
  }

  private void pauseTabSurface(Tab tab,CefriumBrowser view){pauseTabSurface(tab,view,false);}

  private void pauseTabSurface(Tab tab,CefriumBrowser view,boolean force){
    if(tab==null||view==null||view.isClosed())return;
    try{
      view.setFocus(false);
      if(force||BrowserStabilityPolicy.shouldPauseSurface(tab.surfaceResumed,false)){
        tab.surfaceResumed=false;
        view.onPause();
      }
    }catch(RuntimeException ignored){}
  }

  private void restoreWebSurfaceFocus(){
    if(destroyed||!foreground||selected==null)return;
    if(findBar!=null&&findBar.getVisibility()==View.VISIBLE)return;
    focusWebSurface(selected.web);
  }

  /** Hibernates excess cold background tabs beyond the hot LRU window, preserving saved navigation & thumbnails. */
  void enforceTabHotWindow(){enforceTabHotWindow(TabHibernationPolicy.MAX_HOT_TABS);}
  void enforceTabHotWindow(int maxHotTabs){
    if(destroyed||tabs.size()<=maxHotTabs)return;
    List<TabHibernationPolicy.Entry> entries=new ArrayList<>(tabs.size());
    for(int i=0;i<tabs.size();i++){
      Tab t=tabs.get(i);
      boolean live=t.web!=null&&!t.web.isClosed();
      boolean busy=live&&files!=null&&(files.isDownloadingFrom(t.web)||(files.pending!=null&&files.pending.owner==t.web));
      entries.add(new TabHibernationPolicy.Entry(i,t==selected,live,busy,t.lastUsedMono));
    }
    List<Integer> victims=TabHibernationPolicy.selectForHibernation(entries,maxHotTabs);
    if(victims.isEmpty())return;
    for(int idx:victims){
      if(idx>=0&&idx<tabs.size())retire(tabs.get(idx));
    }
    fingerprintMain.removeCallbacks(reapRenderersTask);
    fingerprintMain.postDelayed(reapRenderersTask,600L);
  }

  private void recycleTabThumbnail(Tab tab){
    if(tab==null||tab.thumbnail==null)return;
    Bitmap bmp=tab.thumbnail;
    tab.thumbnail=null;
    tab.thumbnailCapturedAt=0;
    if(!bmp.isRecycled())try{bmp.recycle();}catch(RuntimeException ignored){}
  }

  private void recycleBackgroundThumbnails(){
    for(Tab tab:tabs){
      if(tab!=selected)recycleTabThumbnail(tab);
    }
  }

  @Override public void onTrimMemory(int level){
    super.onTrimMemory(level);
    if(destroyed)return;
    int budget=TabHibernationPolicy.maxHotTabsForTrimLevel(level);
    if(budget<TabHibernationPolicy.MAX_HOT_TABS){
      enforceTabHotWindow(budget);
    }
    if(TabHibernationPolicy.shouldRecycleBackgroundThumbnails(level)){
      recycleBackgroundThumbnails();
      CefriumEngine.reapIdleRenderers();
    }
  }

  @Override public void onLowMemory(){
    super.onLowMemory();
    onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
  }

  private boolean stagedCookiesChecked;

  void createSurface(Tab tab){
    CefriumProfile profile=runtime==null?null:runtime.profile();
    if(fp==null||!fp.readyForSurface()||profile==null)return;
    if(!stagedCookiesChecked){
      stagedCookiesChecked=true;
      BrowserCookieUi.consumeStagedBundleCookies(this);
    }
    ChromiumRouteLease.Handle lease=ChromiumRouteLease.acquireSurface(this,Profiles.slot(this));
    if(lease==null){runtime.surfaceDeferred();message("正在应用环境线路，完成后再打开网页");return;}
    CefriumBrowser view;
    try{
      view=CefriumBrowser.createWithSurface(this,profile);
    }catch(RuntimeException|LinkageError failure){
      lease.close();
      message("独立 Chromium 引擎启动失败："+failure.getMessage());
      return;
    }
    wireSurface(tab,view,lease,false);
  }

  private boolean wireSurface(Tab tab,CefriumBrowser view,ChromiumRouteLease.Handle lease,boolean adoptedPopup){
    if(fp==null||!fp.readyForSurface()){
      lease.close();
      return false;
    }
    tab.web=view;tab.routeLease=lease;createdSurface=true;
    tab.canGoBack=false;tab.canGoForward=false;
    tab.lastDesktopW=0;
    tab.lastDesktopH=0;
    tab.lastDesktopOrigin="";
    tab.lastViewportSignature="";
    tab.lastZoomHost="";
    try{
      boolean dark=AppAppearance.dark();
      view.setDarkMode(dark);
      view.setBackgroundColor(ReferenceUi.canvasBg());
      tab.lastSyncedDarkMode=dark;
      view.setMediaPlaybackRequiresUserGesture(true);
      view.setPullToRefreshEnabled(pullToRefreshEnabled);
      view.setDialogActivity(this);
      files.bind(view);
      fp.prepareSurface(tab,view,adoptedPopup);
      boolean googleAuth=GoogleAuthCompatPolicy.isGoogleAuthUrl(tab.url);
      tab.googleAuthCompatActive=googleAuth;
      if(googleAuth){
        ChromiumFingerprintRuntime.applyGoogleAuthIdentity(view,fp.spec,fp.currentExitCountryCode());
      }else{
        applyDesktopPresentation(tab,view,tab.desktop,true,false,null);
      }
    }catch(Exception failure){failFingerprintSurface(tab,view,failure);return false;}

    view.setResourceInterceptor(new CefriumResourceInterceptor(){
      @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request){
        try{
          if(request==null||!fingerprintTrafficIo(tab,view))return true;
          String target=request.url;
          if(target==null)return true;
          if("about:blank".equals(target)||target.startsWith("data:"))return false;
          if(target.startsWith("blob:")){
            String doc=(request.documentUrl!=null&&!request.documentUrl.isEmpty())?request.documentUrl
                :(request.topLevelUrl!=null&&!request.topLevelUrl.isEmpty()?request.topLevelUrl:tab.url);
            return BrowserFiles.downloadAddress(doc,target)==null;
          }
          if(target.regionMatches(true,0,"wss://",0,6))target="https://"+target.substring(6);
          else if(target.regionMatches(true,0,"ws://",0,5))target="http://"+target.substring(5);
          if(!BrowserAddressPolicy.allowedResourceFast(target))return true;
          if(adBlockEnabled){
            String pageUrl=(request.topLevelUrl!=null&&!request.topLevelUrl.isEmpty())?request.topLevelUrl
                :(request.documentUrl!=null&&!request.documentUrl.isEmpty()?request.documentUrl:tab.url);
            if(!GoogleAuthCompatPolicy.isGoogleAuthUrl(pageUrl)&&!GoogleAuthCompatPolicy.isGoogleAuthUrl(target)
                &&BrowserTrackerBlocker.shouldBlock(true,target,pageUrl,request.isMainFrame,adBlockWhitelist)){
              tab.blockedCount.incrementAndGet();
              return true;
            }
          }
          return false;
        }catch(Throwable t){return true;}
      }
    });

    view.setNavigationClient(new CefriumNavigationClient(){
      @Override public boolean onBeforeNavigate(CefriumBrowser source,CefriumNavigationRequest request){
        if(!live(tab,source)||request==null)return true;
        String url=request.getUrl();
        if("about:blank".equals(url)&&request.isForMainFrame()){
          return !fingerprintTraffic(tab,source);
        }
        if(url!=null&&url.startsWith("blob:")){
          return BrowserFiles.downloadAddress(safeUrl(source),url)==null||!fingerprintTraffic(tab,source);
        }
        if(BrowserAddressPolicy.allowed(url)){
          if(!fingerprintTraffic(tab,source))return true;
          if(request.isForMainFrame()){
            files.cancelFor(source);
            GoogleAuthCompatPolicy.NavigationTransition transition=
                GoogleAuthCompatPolicy.planBeforeNavigateTransition(
                    tab.googleAuthCompatActive,url,request.getMethod(),true);
            if(transition==GoogleAuthCompatPolicy.NavigationTransition.DEFER_RELOAD_GET){
              scheduleDeferredGoogleAuthNavigation(tab,source,url,true);
              return true;
            }
            if(transition==GoogleAuthCompatPolicy.NavigationTransition.DEFER_IN_PLACE){
              scheduleDeferredGoogleAuthNavigation(tab,source,url,false);
            }else if(!tab.googleAuthCompatActive){
              syncDesktopViewport(tab,source);
            }
          }
          return false;
        }
        if(request.isForMainFrame()&&request.hasGesture()&&url!=null)external(url);
        return true;
      }
      @Override public void onUrlChanged(CefriumBrowser source,String url){
        if(!live(tab,source)||!BrowserAddressPolicy.allowed(url))return;
        if(!url.equals(tab.url)){
          boolean crossOrigin=!BrowserStabilityPolicy.sameOrigin(tab.url,url);
          tab.url=url;
          if(crossOrigin){
            beforeFingerprintNavigation(tab);
            ensureFingerprintBinding(tab);
          }
        }
        if(tab==selected)updateChrome();
      }
      @Override public void onLoadStart(CefriumBrowser source,String url){
        if(!beginPageNavigation(tab,source))return;
        tab.loading=true;tab.failed=false;tab.rendererUnresponsive=false;tab.blockedCount.set(0);
        if(BrowserAddressPolicy.allowed(url)){
          boolean crossOrigin=!BrowserStabilityPolicy.sameOrigin(tab.url,url);
          if(!url.equals(tab.url))tab.title="";
          tab.url=url;
          if(crossOrigin){
            tab.committedPage=false;
            tab.lastViewportSignature="";
            tab.lastZoomHost="";
          }
        }
        if(!fingerprintTraffic(tab,source)||!BrowserAddressPolicy.allowed(url)&&!"about:blank".equals(url)){
          try{source.stopLoading();}catch(RuntimeException ignored){}
          tab.loading=false;tab.failed=true;
          if(tab==selected){message("网页地址、线路或指纹配置未确认，已暂停加载");updateChrome();}
          return;
        }
        ensureFingerprintBinding(tab);
        syncDesktopViewport(tab,source,false);
        if(tab==selected){message("");updateChrome();}
      }
      @Override public void onDocumentAvailable(CefriumBrowser source){
        if(!live(tab,source))return;
        String curUrl=safeUrl(source);
        if(BrowserAddressPolicy.allowed(curUrl)){
          tab.committedPage=true;
          if(!curUrl.equals(tab.url))tab.url=curUrl;
        }
        if(GoogleAuthCompatPolicy.isGoogleAuthUrl(curUrl)!=tab.googleAuthCompatActive){
          scheduleDeferredGoogleAuthNavigation(tab,source,curUrl,false);
        }else if(!tab.googleAuthCompatActive){
          syncDesktopViewport(tab,source,true);
        }
        if(tab==selected&&foreground&&hasWindowFocus())focusWebSurface(source);
      }
      @Override public void onLoadingStateChanged(CefriumBrowser source,boolean isLoading,boolean canGoBack,boolean canGoForward){
        if(!live(tab,source))return;
        tab.loading=isLoading;tab.canGoBack=canGoBack;tab.canGoForward=canGoForward;
        if(!isLoading)finishedPage(tab,source,safeUrl(source));
        else if(tab==selected)updateChrome();
      }
      @Override public void onProgressChanged(CefriumBrowser source,int value){
        if(live(tab,source)&&tab==selected){
          if(value!=lastProgressValue){
            lastProgressValue=value;
            setLoadingProgress(value);
          }
        }
      }
      @Override public void onLoadError(CefriumBrowser source,CefriumLoadError error){
        if(!live(tab,source)||error==null||BrowserStabilityPolicy.isIgnorableLoadError(error.getErrorCode()))return;
        tab.loading=false;tab.failed=true;
        if(BrowserStabilityPolicy.isProxyRouteError(error.getErrorCode())&&runtime!=null){
          runtime.onProxyErrorReported();
        }
        if(tab==selected){message(BrowserStabilityPolicy.describeLoadError(error.getErrorCode(),error.getDescription()));updateChrome();}
      }
      @Override public void onSslError(CefriumBrowser source,CefriumSslError error,CefriumBrowser.SslErrorCallback callback){
        if(callback!=null)callback.cancel();
        if(live(tab,source)){tab.failed=true;if(tab==selected)message("网站证书无法验证，已停止连接");}
      }
      @Override public void onRenderProcessTerminated(CefriumBrowser source,CefriumRendererTerminationStatus status,int exitCode){
        if(!live(tab,source))return;
        boolean wasSelected=(tab==selected);
        boolean oom=status==CefriumRendererTerminationStatus.OOM;
        retire(tab);
        tab.savedNavigation=null;
        if(oom){
          enforceTabHotWindow(BrowserStabilityPolicy.maxHotTabsAfterCrash(true));
          recycleBackgroundThumbnails();
          CefriumEngine.reapIdleRenderers();
        }
        if(!wasSelected){
          tab.failed=false;
          return;
        }
        long now=SystemClock.elapsedRealtime();
        long elapsed=tab.lastCrashRecoveryMono>0?now-tab.lastCrashRecoveryMono:-1L;
        if(foreground&&BrowserStabilityPolicy.shouldAutoRecoverCrash(tab.crashRecoveryCount,elapsed)){
          tab.crashRecoveryCount=BrowserStabilityPolicy.nextCrashRecoveryCount(tab.crashRecoveryCount,elapsed);
          tab.lastCrashRecoveryMono=now;
          tab.failed=false;
          content.removeAllViews();
          updateChrome();
          fingerprintMain.postDelayed(()->{
            if(!destroyed&&foreground&&selected==tab&&tabs.contains(tab)&&tab.web==null){
              showSelected();
              showGestureHud(oom?"内存已整理，页面已自动恢复":"页面渲染已自动恢复");
            }
          },BrowserStabilityPolicy.crashRecoveryDelayMs(oom));
        }else{
          tab.failed=true;
          content.removeAllViews();
          message(oom?"设备可用内存不足导致页面中断，点击此处重新加载":"网页渲染多次异常，点击此处重新加载");
          updateChrome();
        }
      }
      @Override public void onRenderProcessUnresponsive(CefriumBrowser source){
        if(!live(tab,source))return;
        boolean showNotice=BrowserStabilityPolicy.shouldFlagUnresponsive(tab==selected,foreground,tab.rendererUnresponsive);
        tab.rendererUnresponsive=true;
        if(showNotice){
          message("页面暂时无响应，点击此处重新加载");
          updateChrome();
        }
      }
      @Override public void onRenderProcessResponsive(CefriumBrowser source){
        if(!live(tab,source)||!tab.rendererUnresponsive)return;
        tab.rendererUnresponsive=false;
        if(tab==selected&&notice!=null&&"页面暂时无响应，点击此处重新加载".contentEquals(notice.getText())){
          message("");
        }
      }
      @Override public void onHttpAuthRequest(CefriumBrowser source,String host,String realm,int port,boolean isProxy,CefriumBrowser.HttpAuthCallback callback){
        if(callback!=null)try{callback.cancel();}catch(RuntimeException ignored){}
      }
      @Override public void onSelectClientCertificate(CefriumBrowser source,boolean isProxy,String host,int port,List<String> certs,com.cefrium.CefriumClientCertificateCallback callback){
        if(callback!=null)try{callback.cancel();}catch(RuntimeException ignored){}
      }
    });

    view.setChromeClient(new CefriumChromeClient(){
      @Override public void onTitleChanged(CefriumBrowser source,String title){
        if(live(tab,source)){
          tab.title=BrowserLibrary.title(title,tab.url);
          if(!tab.loading&&!tab.failed&&BrowserAddressPolicy.allowed(tab.url))library.remember("history",tab.url,tab.title,200);
          if(tab==selected)updateChrome();
        }
      }
      @Override public void onFullscreenChanged(CefriumBrowser source,boolean fullscreen){
        if(!live(tab,source)||tab!=selected)return;
        fullscreenMode=fullscreen;
        applyImmersiveSystemBars(fullscreen);
        applyRequestedOrientation();
        updateBrowserBar();
      }
      @Override public void onFindResult(CefriumBrowser source,int activeMatchOrdinal,int totalMatches){
        if(!live(tab,source)||tab!=selected)return;
        if(totalMatches>0&&activeMatchOrdinal<=0&&!findAutoFocused){
          String q=findText==null?"":findText.getText().toString();
          if(!q.isEmpty()&&q.equals(lastFindQuery)){
            findAutoFocused=true;
            try{source.find(q,true,false,true);}catch(RuntimeException ignored){}
          }
        }
        findCount.setText(totalMatches==0?"0/0":Math.max(1,activeMatchOrdinal)+"/"+totalMatches);
      }
      @Override public boolean onShowFileChooser(CefriumBrowser source,CefriumFileChooserParams params,CefriumFileChooserCallback callback){
        if(!live(tab,source)||selected!=tab||!foreground||!fingerprintTraffic(tab,source)){
          if(callback!=null)callback.cancel();
          message("请等待原网页、线路与指纹配置确认完成后再选择文件");return true;
        }
        if(fp!=null)fp.cancelFileResult(null);
        boolean handled=files.choose(source,params,callback);
        if(files.pending!=null&&files.pending.owner==source&&fp!=null)fp.onFileChooserPending(files.pending,tab);
        return handled;
      }
      @Override public boolean onContextMenu(CefriumBrowser source,CefriumContextMenu menu){
        if(!live(tab,source)||menu==null)return false;
        String target=menu.getLinkUrl();
        if(target!=null&&BrowserAddressPolicy.allowed(target)){
          menu.cancel();linkMenu(target);return true;
        }
        return false;
      }
      @Override public void onPermissionRequest(CefriumBrowser source,CefriumPermissionRequest request){
        if(live(tab,source)&&tab==selected&&fingerprintTraffic(tab,source))permissions.request(source,request);
        else if(request!=null)request.deny();
      }
      @Override public void onPermissionRequestCanceled(CefriumBrowser source,CefriumPermissionRequest request){
        permissions.cancel(request);
      }
      @Override public boolean onJsDialog(CefriumBrowser source,CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
        if(!live(tab,source)||tab!=selected||!foreground||callback==null){if(callback!=null)callback.continueDialog(false,"");return true;}
        showJsDialog(type,text,defaultPrompt,callback);
        return true;
      }
      @Override public boolean onBeforeUnloadDialog(CefriumBrowser source,String text,boolean isReload,CefriumBrowser.JsDialogCallback callback){
        if(!live(tab,source)||tab!=selected||!foreground||callback==null){if(callback!=null)callback.continueDialog(true,"");return true;}
        ReferenceUi.Modal d=new ReferenceUi.Modal(BrowserActivity.this,isReload?"重新加载此页面？":"离开此页面？").hideClose();
        d.note(text==null||text.isEmpty()?"页面上有尚未保存的更改，继续可能丢失输入。":text);
        final boolean[] answered={false};
        d.setOnDismissListener(ignored->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}});
        d.buttons("留下",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}d.dismiss();},
            isReload?"重新加载":"离开",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,"");}d.dismiss();});
        d.show();
        return true;
      }
      @Override public boolean onCreateWindow(CefriumBrowser opener,CefriumBrowser popup,String targetUrl,boolean userGesture){
        if(popup==null||!userGesture||!foreground||!live(tab,opener)||tab!=selected||!tab.fingerprintReady||!fingerprintTraffic(tab,opener))return false;
        if(tabs.size()>=MAX_TABS){message("最多打开 8 个标签页，请先关闭一个标签页");return false;}
        boolean blank=targetUrl==null||targetUrl.isEmpty()||"about:blank".equals(targetUrl);
        if(!blank&&!BrowserAddressPolicy.allowed(targetUrl))return false;
        ChromiumRouteLease.Handle popupLease=ChromiumRouteLease.acquireSurface(BrowserActivity.this,Profiles.slot(BrowserActivity.this));
        if(popupLease==null)return false;
        Tab popupTab=new Tab(blank?"about:blank":BrowserAddressPolicy.normalizeInput(targetUrl));
        popupTab.openerTab=tab;
        if(!wireSurface(popupTab,popup,popupLease,true))return false;
        tabs.add(popupTab);
        select(popupTab);
        return true;
      }
      @Override public void onCloseWindow(CefriumBrowser opener,CefriumBrowser popup){
        if(destroyed||popup==null)return;
        Tab targetTab=null;
        for(Tab candidate:new ArrayList<>(tabs))if(candidate.web==popup){targetTab=candidate;break;}
        if(targetTab==null)return;
        Tab parent=targetTab.openerTab;
        if(files!=null&&files.isDownloadingFrom(popup)){
          targetTab.closeAfterDownload=true;
          if(parent!=null&&tabs.contains(parent))select(parent);
          return;
        }
        closeTab(targetTab);
        if(parent!=null&&tabs.contains(parent)&&selected!=parent)select(parent);
      }
    });

    view.setPopupHandler((target,userGesture)->{
      if(!userGesture||!foreground||!live(tab,view)||tab!=selected||!fingerprintTraffic(tab,view))return true;
      if(target!=null&&BrowserAddressPolicy.allowed(target)&&tabs.size()<MAX_TABS){
        newTab(target);
        return true;
      }
      // Return false to keep Chromium's same-browser fallback (including native downloads).
      return BrowserFiles.downloadAddress(safeUrl(view),target)==null;
    });

    if(!adoptedPopup)validateFingerprintSurface(tab,view);
    return true;
  }

  private void showJsDialog(CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
    BrowserSheetsUi.showJsDialog(this,type,text,defaultPrompt,callback);
  }

  void go(String input){
    try{
      String url=BrowserAddressPolicy.normalizeInput(input==null||input.trim().isEmpty()?BrowserPreferences.home(this):input);
      hideKeyboard();closeFind();
      Tab tab=selected;
      if(tab==null){newTab(url);return;}
      CefriumBrowser view=tab.web;
      if(!beginPageNavigation(tab,view))return;
      long navigation=tab.generation;
      if(!pageNavigationCurrent(tab,view,tab,navigation))return;
      tab.url=url;tab.savedNavigation=null;
      if(view!=null&&fingerprintTraffic(tab,view)){
        tab.fingerprintNavigation=null;
        tab.fingerprintStarted=true;
        tab.loading=true;
        syncGoogleAuthCompat(tab,view,url);
        view.loadUrl(url);
      }else{
        tab.fingerprintNavigation=url;
        if(runtime!=null)runtime.refresh();
        showSelected();
      }
      updateChrome();
    }catch(IllegalArgumentException invalid){message(invalid.getMessage());}
  }

  void history(int direction){
    Tab tab=selected;CefriumBrowser view=web();
    if(view==null||!fingerprintTraffic(tab,view))return;
    boolean backward=direction<0&&view.canGoBack();
    boolean forward=direction>0&&view.canGoForward();
    if(!backward&&!forward)return;
    closeFind();
    if(!beginPageNavigation(tab,view)||!fingerprintTraffic(tab,view))return;
    if(backward){tab.loading=true;view.goBack();}
    else{tab.loading=true;view.goForward();}
    updateChrome();
  }

  void reloadOrStop(){
    Tab tab=selected;
    if(tab==null)return;
    CefriumBrowser view=tab.web;
    if(tab.rendererUnresponsive){
      tab.rendererUnresponsive=false;tab.failed=false;tab.crashRecoveryCount=0;
      message("");retire(tab);tab.savedNavigation=null;showSelected();updateChrome();return;
    }
    if(tab.loading&&view!=null&&!view.isClosed()){
      beforeFingerprintNavigation(tab);
      long navigation=tab.generation;
      tab.fingerprintNavigation=null;tab.loading=false;
      try{view.stopLoading();}catch(RuntimeException ignored){}
      if(pageNavigationCurrent(tab,view,tab,navigation))ensureFingerprintBinding(tab);
      updateChrome();return;
    }
    if(!tab.fingerprintError.isEmpty()){
      retire(tab);tab.savedNavigation=null;tab.fingerprintError="";loadFingerprintState();return;
    }
    if(runtime==null)return;
    if(!runtime.allowed()){runtime.refresh();return;}
    tab.failed=false;tab.crashRecoveryCount=0;
    if(view==null||view.isClosed()){showSelected();return;}
    if(fingerprintTraffic(tab,view)&&beginPageNavigation(tab,view)&&fingerprintTraffic(tab,view)){
      tab.loading=true;view.reload();updateChrome();
    }
  }

  private void setLoadingProgress(int target){
    if(destroyed||progress==null)return;
    int clamped=Math.max(0,Math.min(100,target));
    if(fullscreenMode){
      if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
      progress.animate().cancel();
      progress.setVisibility(View.GONE);
      return;
    }
    if(clamped<100){
      progress.animate().cancel();
      progress.setAlpha(1f);
      if(progress.getVisibility()!=View.VISIBLE){
        progress.setProgress(Math.min(clamped,12));
        progress.setVisibility(View.VISIBLE);
      }
      int cur=progress.getProgress();
      if(ReferenceUi.animationsEnabled()&&clamped>cur){
        if(progressAnimator!=null)progressAnimator.cancel();
        progressAnimator=android.animation.ObjectAnimator.ofInt(progress,"progress",cur,clamped);
        progressAnimator.setDuration(150);
        progressAnimator.setInterpolator(ReferenceUi.DAMPED);
        progressAnimator.start();
      }else{
        if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
        progress.setProgress(clamped);
      }
    }else{
      if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
      if(progress.getVisibility()==View.VISIBLE&&ReferenceUi.animationsEnabled()){
        int cur=progress.getProgress();
        Runnable fadeOut=()->{
          if(destroyed||progress==null||lastProgressValue<100)return;
          progress.animate().cancel();
          progress.animate().alpha(0f).setDuration(190).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
            if(!destroyed&&progress!=null&&lastProgressValue>=100){
              progress.setVisibility(View.GONE);
              progress.setAlpha(1f);
              progress.setProgress(0);
            }
          }).start();
        };
        if(cur<98){
          progressAnimator=android.animation.ObjectAnimator.ofInt(progress,"progress",cur,100);
          progressAnimator.setDuration(135);
          progressAnimator.setInterpolator(ReferenceUi.SPRING_OUT);
          progressAnimator.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){
              if(progressAnimator==animation)progressAnimator=null;
              fadeOut.run();
            }
          });
          progressAnimator.start();
        }else{
          progress.setProgress(100);
          fadeOut.run();
        }
      }else{
        progress.setVisibility(View.GONE);
        progress.setAlpha(1f);
        progress.setProgress(0);
      }
    }
  }

  private void syncEnvironmentIcon(){
    if(environmentName==null)return;
    int slot=Profiles.slot(this);
    Ui.Icon environmentIcon=new Ui.Icon(EnvironmentPresentation.glyph(slot),EnvironmentWorkspaceStyle.emblemColor(slot));
    environmentIcon.setBounds(0,0,dp(16),dp(16));
    environmentName.setCompoundDrawables(environmentIcon,null,null,null);
    environmentName.setCompoundDrawablePadding(dp(7));
  }

  private void showCurrentAddress(){
    if(selected==null||address==null)return;
    String url=selected.url==null?"":selected.url;
    boolean isHttps=url.startsWith("https://");
    boolean isHttp=url.startsWith("http://");
    String display=isHttps?url.substring(8):url;
    if(display.isEmpty())display="网址或搜索";
    int scheme=display.equals("网址或搜索")?0:isHttps?2:isHttp?1:0;
    if(scheme!=lastAddressScheme){
      lastAddressScheme=scheme;
      String glyph=scheme==2?"lock":scheme==1?"globe":"search";
      int iconInk=scheme==2?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
      Ui.Icon lead=new Ui.Icon(glyph,iconInk);
      int sz=dp(14);
      lead.setBounds(0,0,sz,sz);
      address.setCompoundDrawables(lead,null,null,null);
      address.setCompoundDrawablePadding(dp(6));
    }
    if(!display.contentEquals(address.getText())){
      int slash=display.indexOf('/');
      if(slash>0&&slash<display.length()&&!display.equals("网址或搜索")&&!isHttp){
        android.text.SpannableString styled=new android.text.SpannableString(display);
        styled.setSpan(new android.text.style.ForegroundColorSpan(DesignUi.GLASS_MUTED),slash,display.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        address.setText(styled);
      }else{
        address.setText(display);
      }
    }
    address.setContentDescription("当前网址 "+url+"，点击输入网址或搜索");
  }

  void refreshEnvironmentLabel(){
    cachedEnvironmentName=Profiles.display(this,Profiles.slot(this));
    if(environmentName!=null&&!cachedEnvironmentName.contentEquals(environmentName.getText()))environmentName.setText(cachedEnvironmentName);
    syncEnvironmentIcon();
    if(environmentTouch!=null){
      environmentTouch.setContentDescription("当前环境："+cachedEnvironmentName+"，点按回到环境页，长按切换环境");
      environmentTouch.setTooltipText(cachedEnvironmentName+" · 点按回环境页 · 长按切换");
    }
  }

  void updateChrome(){
    if(selected==null)return;
    showCurrentAddress();
    if(cachedEnvironmentName.isEmpty())refreshEnvironmentLabel();
    String addrTip=selected.url==null?"":selected.url;
    if(!addrTip.equals(lastAddressTooltip)){lastAddressTooltip=addrTip;address.setTooltipText(addrTip);}
    String winTip="网页窗口 · "+tabs.size()+" 个标签页";
    if(!winTip.equals(lastWindowsTooltip)){lastWindowsTooltip=winTip;windows.setTooltipText(winTip);}
    BrowserToolbarUi.setTabCount(windows,tabs.size(),true);
    if(fullscreenMode){
      setLoadingProgress(100);
    }else if(selected.loading){
      if(progress.getVisibility()!=View.VISIBLE)setLoadingProgress(Math.max(12,lastProgressValue>0&&lastProgressValue<100?lastProgressValue:15));
    }else if(progress.getVisibility()==View.VISIBLE){
      lastProgressValue=100;
      setLoadingProgress(100);
    }
    CefriumBrowser current=web();
    boolean back=current!=null&&!current.isClosed()&&(selected.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(selected.canGoForward||current.canGoForward());
    if(toolsPanel!=null)toolsPanel.navigationState(back,fwd,selected.loading);
  }

  void retire(Tab tab){
    if(tab.pendingThumbCapture!=null){fingerprintMain.removeCallbacks(tab.pendingThumbCapture);tab.pendingThumbCapture=null;}
    cancelPendingAuthTransition(tab);
    if(fp!=null)fp.clearTabOnRetire(tab);
    ChromiumFingerprintRuntime.Prepared prepared=tab.fingerprint;tab.fingerprint=null;tab.fingerprintPolicy=null;
    CefriumBrowser view=tab.web;ChromiumRouteLease.Handle lease=tab.routeLease;tab.routeLease=null;
    if(view==null){
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      if(lease!=null)lease.close();
      return;
    }
    try{
      boolean canSerialize=!tab.loading&&!tab.failed&&tab.committedPage&&(tab.canGoBack||tab.canGoForward)&&BrowserAddressPolicy.allowed(safeUrl(view));
      tab.web=null;tab.loading=false;tab.canGoBack=false;tab.canGoForward=false;tab.committedPage=false;tab.restoringNavigation=false;tab.desktopMetricsApplied=false;tab.lastDesktopOrigin="";tab.rendererUnresponsive=false;tab.surfaceResumed=false;tab.bindingRetryCount=0;tab.lastSyncedDarkMode=null;tab.lastViewportSignature="";tab.lastZoomHost="";tab.generation++;
      files.unbind(view);permissions.onNavigation(view);
      if(!view.isClosed()){
        if(canSerialize){
          byte[] nav=null;
          try{nav=view.serializeNavigationState();}catch(RuntimeException gone){nav=null;}
          tab.savedNavigation=nav!=null&&nav.length>0?nav:null;
        }else{
          tab.savedNavigation=null;
        }
        try{view.stopLoading();view.setFocus(false);view.onPause();}catch(RuntimeException gone){}
      }
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      try{
        FrameLayout container=view.getSurfaceContainer();
        if(container!=null&&container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      }catch(RuntimeException ignored){}
      try{view.setDialogActivity(null);}catch(RuntimeException ignored){}
      try{if(!view.isClosed())view.close();}catch(RuntimeException gone){}
    }finally{if(lease!=null)lease.close();}
  }

  void closeTab(Tab tab){
    if(!tabs.contains(tab))return;
    int index=tabs.indexOf(tab);boolean active=tab==selected;Tab parent=tab.openerTab;
    recycleTabThumbnail(tab);
    retire(tab);tabs.remove(tab);
    if(active){
      selected=null;
      if(tabs.isEmpty())newTab(BrowserPreferences.home(this));
      else if(parent!=null&&tabs.contains(parent))select(parent);
      else select(tabs.get(Math.min(index,tabs.size()-1)));
    }
    updateChrome();
    persistOpenTabs();
    fingerprintMain.removeCallbacks(reapRenderersTask);
    fingerprintMain.postDelayed(reapRenderersTask,600L);
  }

  void showTabs(){BrowserSheetsUi.showTabs(this);}

  void toolsSheet(){
    final Tab curTab=selected;
    if(curTab==null||destroyed||isFinishing())return;
    final String curUrl=curTab.url==null?"":curTab.url;
    String safety=curUrl.startsWith("https://")?"HTTPS":"HTTP · 不安全";
    BrowserToolsUi sheet=new BrowserToolsUi(this,"独立 Chromium · "+safety);toolsPanel=sheet;
    sheet.panel.setOnDismissListener(ignored->{if(toolsPanel==sheet)toolsPanel=null;});
    CefriumBrowser current=web();
    boolean back=current!=null&&!current.isClosed()&&(curTab.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(curTab.canGoForward||current.canGoForward());
    sheet.navigation(back,()->history(-1),fwd,()->history(1),curTab.loading,this::reloadOrStop);
    boolean isBookmarked=library.bookmarked(curUrl);
    int curZoom=zoomPercent();
    sheet.action("scan","扫一扫","网址 / 2FA",false,this::openQrScanner);
    sheet.action("clipboard","复制网址",()->{
      if(curUrl.isEmpty())return;
      try{
        android.content.ClipboardManager cm=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        if(cm!=null){cm.setPrimaryClip(ClipData.newPlainText("网址",curUrl));message("已复制网址");}
        else message("系统剪贴板暂不可用");
      }catch(RuntimeException ignored){message("系统剪贴板暂不可用");}
    });
    sheet.action("share","分享网址",this::share);
    sheet.action("search","页内查找",()->{
      if(destroyed||findBar==null||findText==null)return;
      ReferenceUi.animateSlideVisibility(findBar,true,-8f);
      findText.requestFocus();
      try{
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(imm!=null)imm.showSoftInput(findText,InputMethodManager.SHOW_IMPLICIT);
      }catch(RuntimeException ignored){}
    });
    sheet.action("zoom","网页缩放",curZoom+"%",curZoom!=100,this::showZoomSheet);
    sheet.action("star",isBookmarked?"已收藏":"收藏此页",isBookmarked?"点按取消":"",isBookmarked,()->{
      if(curUrl.isEmpty())return;
      if(library.bookmarked(curUrl))library.remove("bookmarks",curUrl);else library.remember("bookmarks",curUrl,curTab.title,100);
      message(library.bookmarked(curUrl)?"已收藏此页":"已取消收藏");
    });
    sheet.action("file-pdf","导出 PDF",this::exportPagePdf);
    sheet.action("refresh","下拉刷新",pullToRefreshEnabled?"已开启":"已关闭",pullToRefreshEnabled,this::togglePullToRefresh);
    sheet.action("rotate","屏幕方向",BrowserOrientationPolicy.label(orientationMode),!BrowserOrientationPolicy.MODE_AUTO.equals(orientationMode),this::showOrientationSheet);
    sheet.action(curTab.desktop?"desktop":"phone","网页模式",curTab.desktop?"电脑版":"手机版",curTab.desktop,()->requestFingerprintDesktop(!curTab.desktop));
    sheet.action("shield","网站权限",this::sitePermissions);sheet.show();
  }

  void togglePullToRefresh(){
    pullToRefreshEnabled=!pullToRefreshEnabled;
    BrowserPreferences.savePullToRefresh(this,pullToRefreshEnabled);
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()){
        try{view.setPullToRefreshEnabled(pullToRefreshEnabled);}catch(RuntimeException ignored){}
      }
    }
    showGestureHud(pullToRefreshEnabled?"网页顶部下拉刷新 · 已开启":"网页顶部下拉刷新 · 已关闭");
  }

  void showOrientationSheet(){BrowserSheetsUi.showOrientationSheet(this);}

  void applyOrientationMode(String mode){
    String next=BrowserOrientationPolicy.normalize(mode);
    orientationMode=next;
    BrowserPreferences.saveOrientationMode(this,next);
    applyRequestedOrientation();
    showGestureHud("屏幕方向 · "+BrowserOrientationPolicy.label(next));
  }

  void exportPagePdf(){
    Tab tab=selected;CefriumBrowser view=web();
    if(tab==null||view==null||view.isClosed()||files==null){message("请先打开网页后再导出 PDF");return;}
    String title=tab.title!=null&&!tab.title.isEmpty()?tab.title:safeTitle(view);
    files.exportPagePdf(view,title,tab.url,openedEnvironment);
  }

  void showZoomSheet(){
    final ReferenceUi.Modal[] created={null};
    created[0]=BrowserSheetsUi.showZoomSheet(this,zoomDialog,()->{if(zoomDialog==created[0])zoomDialog=null;});
    zoomDialog=created[0];
  }

  String currentAdBlockMenuLabel(){
    if(!adBlockEnabled)return "广告与追踪拦截 · 已关闭";
    String host=selected==null?"":BrowserTrackerBlocker.normalizeSiteHost(selected.url);
    if(!host.isEmpty()&&BrowserTrackerBlocker.isWhitelisted(host,adBlockWhitelist)){
      return "广告与追踪拦截 · 此站已放行";
    }
    int blocked=selected==null?0:selected.blockedCount.get();
    return blocked>0?"广告与追踪拦截 · 已拦截 "+blocked+" 项":"广告与追踪拦截 · 已开启";
  }

  void showAdBlockSheet(){BrowserSheetsUi.showAdBlockSheet(this);}
  void showCookieSheet(){BrowserCookieUi.show(this);}
  void showVaultSheet(){EnvironmentVaultUi.showForBrowser(this);}
  void showDnsLeakSheet(){DnsLeakUi.showForBrowser(this);}
  void showBundleExport(){
    int slot=Profiles.slot(this);
    CefriumBrowser view=web();
    if(view==null||view.isClosed()){
      startActivity(new Intent(this,EnvironmentConfigBackupActivity.class)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,slot)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,false));
      return;
    }
    showGestureHud("正在准备此环境 Cookie 与迁移包…");
    BrowserCookieUi.fetchAllCookies(this,view,entries->{
      if(destroyed)return;
      new Thread(()->{
        boolean hasCookies=false;
        if(entries!=null&&!entries.isEmpty()){
          try{
            new SecretStore(this).put(EnvironmentConfigBackupActivity.EXPORT_COOKIES_SLOT,
                BrowserCookieCodec.toJson(entries).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            hasCookies=true;
          }catch(Exception ignored){}
        }
        final boolean staged=hasCookies;
        fingerprintMain.post(()->{
          if(destroyed)return;
          startActivity(new Intent(this,EnvironmentConfigBackupActivity.class)
              .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,slot)
              .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,staged));
        });
      },"pcenv-stage-cookies").start();
    });
  }
  void pinCurrentEnvironmentShortcut(){
    int slot=Profiles.slot(this);
    if(!EnvironmentShortcutHelper.isPinSupported(this)){
      message("当前系统桌面暂不支持固定快捷方式");
      return;
    }
    boolean ok=EnvironmentShortcutHelper.pinEnvironmentShortcut(this,slot);
    showGestureHud(ok?"已向系统桌面请求添加「"+Profiles.display(this,slot)+"」快捷方式":"请检查系统桌面快捷方式权限");
  }

  void applyAdBlockSettings(boolean enabled,Set<String> whitelist){
    Set<String> safe=whitelist==null||whitelist.isEmpty()
        ?Collections.emptySet()
        :Collections.unmodifiableSet(new LinkedHashSet<>(whitelist));
    boolean changed=this.adBlockEnabled!=enabled||!this.adBlockWhitelist.equals(safe);
    this.adBlockEnabled=enabled;
    this.adBlockWhitelist=safe;
    BrowserPreferences.saveAdBlockEnabled(this,enabled);
    BrowserPreferences.saveAdBlockWhitelist(this,safe);
    if(!changed){
      message("拦截配置未发生变化");
      return;
    }
    CefriumBrowser current=web();
    if(selected!=null&&current!=null&&!current.isClosed()){
      selected.blockedCount.set(0);
      try{current.reload();}catch(RuntimeException ignored){}
    }
    message(enabled?"已更新当前环境的广告与追踪拦截并刷新网页":"已关闭当前环境的广告与追踪拦截并刷新网页");
  }

  void menu(){BrowserSheetsUi.showMenu(this);}

  boolean fileOperationPending(){return files!=null&&(files.pending!=null||files.hasActiveDownload()||(fp!=null&&fp.fileResult!=null));}
  void openEnvironmentsHome(){
    if(destroyed||isFinishing())return;
    try{
      startActivity(new Intent(this,WindowHomeActivity.class)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }catch(RuntimeException ignored){}
  }
  void openNetworkSettings(){openWorkspace("network");}
  void openWorkspace(String page){
    if(destroyed||isFinishing())return;
    if(openedEnvironment==null||!openedEnvironment.equals(environmentIdentity())){leaveBrowser();return;}
    try{
      startActivity(new Intent(this,Profiles.activity(openedEnvironment.slot)).putExtra("openWindowAction",page)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }catch(RuntimeException ignored){}
  }
  void action(ReferenceUi.Modal dialog,String title,Runnable run){ReferenceUi.menuAction(dialog,title,()->{dialog.dismiss();run.run();});}

  void linkMenu(String url){BrowserSheetsUi.showLinkMenu(this,url);}
  void showLibrary(String key,String title){BrowserSheetsUi.showLibrary(this,key,title);}
  static String providerVersion(){return CefriumEngine.providerVersion();}
  void engineInfo(){BrowserSheetsUi.showEngineInfo(this);}
  void sitePermissions(){BrowserSheetsUi.showSitePermissions(this);}
  void defaultBrowser(){try{if(Build.VERSION.SDK_INT>=29){android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)){if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)){message("当前已是系统默认浏览器");return;}startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),0x2800);return;}}startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));}catch(ActivityNotFoundException unavailable){message("请在系统设置中选择默认浏览器");}}
  void external(String url){BrowserSheetsUi.showExternalLinkConfirm(this,url);}

  void openAddressDialog(){
    if(destroyed||isFinishing())return;
    if(addressDialog!=null&&addressDialog.isShowing()){
      if(addressEditor!=null){addressEditor.requestFocus();addressEditor.selectAll();}
      return;
    }
    String currentUrl=selected!=null&&selected.url!=null?selected.url:BrowserPreferences.home(this);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"打开网址").anchorTop(12);
    FrameLayout inputHost=new FrameLayout(this);
    EditText input=new EditText(this);
    NativeControls.prepare(input,true);
    input.setText(currentUrl);
    input.setHint("输入网址或搜索内容");
    input.setContentDescription("网址或搜索");
    input.setTextSize(15f);
    input.setTextColor(ReferenceUi.inkPrimary());
    input.setHintTextColor(ReferenceUi.secondaryInk());
    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
    input.setSingleLine(true);
    input.setMinHeight(dp(48));
    input.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    input.setBackground(new ReferenceUi.FieldWell(this));
    Ui.Icon globe=new Ui.Icon("globe",ReferenceUi.secondaryInk());
    globe.setBounds(0,0,dp(17),dp(17));
    input.setCompoundDrawables(globe,null,null,null);
    input.setCompoundDrawablePadding(dp(9));
    input.setPadding(dp(13),dp(10),dp(currentUrl.isEmpty()?46:84),dp(10));
    inputHost.addView(input,new FrameLayout.LayoutParams(-1,-2));
    Button clearBtn=ReferenceUi.iconButton(this,"close","清空网址",()->{
      ReferenceUi.hapticTick(input);input.setText("");input.requestFocus();
    });
    clearBtn.setMinWidth(0);clearBtn.setMinimumWidth(0);clearBtn.setMinHeight(0);clearBtn.setMinimumHeight(0);
    clearBtn.setVisibility(currentUrl.isEmpty()?View.GONE:View.VISIBLE);
    ReferenceUi.attachPressScale(clearBtn,0.90f);
    FrameLayout.LayoutParams clrLp=new FrameLayout.LayoutParams(dp(40),dp(44),Gravity.END|Gravity.CENTER_VERTICAL);
    clrLp.setMarginEnd(dp(42));
    inputHost.addView(clearBtn,clrLp);
    Button scanBtn=ReferenceUi.iconButton(this,"scan","扫一扫识别网址或 2FA",()->{
      ReferenceUi.hapticTick(input);
      if(dialog.isShowing())dialog.dismiss();
      openQrScanner();
    });
    scanBtn.setMinWidth(0);scanBtn.setMinimumWidth(0);scanBtn.setMinHeight(0);scanBtn.setMinimumHeight(0);
    ReferenceUi.attachPressScale(scanBtn,0.90f);
    FrameLayout.LayoutParams scanLp=new FrameLayout.LayoutParams(dp(42),dp(44),Gravity.END|Gravity.CENTER_VERTICAL);
    scanLp.setMarginEnd(dp(2));
    inputHost.addView(scanBtn,scanLp);
    dialog.body.addView(inputHost,new LinearLayout.LayoutParams(-1,-2));

    TextView err=ReferenceUi.modalErrorBanner(dialog.body);
    input.addTextChangedListener(new android.text.TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
      @Override public void onTextChanged(CharSequence s,int st,int b,int c){
        boolean empty=s==null||s.length()==0;
        clearBtn.setVisibility(empty?View.GONE:View.VISIBLE);
        input.setPadding(dp(13),dp(10),dp(empty?46:84),dp(10));
        if(err.getVisibility()==View.VISIBLE){ReferenceUi.fieldError(input,err,null);dialog.resize();}
      }
      @Override public void afterTextChanged(android.text.Editable e){}
    });

    BrowserSheetsUi.addQuickAddressChips(this,dialog.body,currentUrl,target->{
      if(dialog.isShowing())dialog.dismiss();
      go(target);
    });
    addressDialog=dialog;addressEditor=input;
    Runnable submit=()->{
      if(destroyed||isFinishing()||addressDialog!=dialog||!dialog.isShowing())return;
      try{
        String raw=input.getText().toString();
        String target=BrowserAddressPolicy.normalizeInput(raw.trim().isEmpty()?BrowserPreferences.home(this):raw);
        ReferenceUi.hapticConfirm(dialog.root);
        dialog.dismiss();
        go(target);
      }catch(IllegalArgumentException invalid){
        ReferenceUi.fieldError(input,err,invalid.getMessage());
        dialog.resize();
      }
    };
    dialog.buttons("主页",()->{input.setText(BrowserPreferences.home(this));submit.run();},"前往",submit);
    if(dialog.getWindow()!=null){
      dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
    }
    dialog.show();
    input.setImeOptions((input.getImeOptions()&~EditorInfo.IME_MASK_ACTION)|EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    final IBinder inputToken=input.getWindowToken();
    dialog.setOnDismissListener(ignored->{
      InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
      IBinder token=input.getWindowToken()!=null?input.getWindowToken():inputToken;
      if(imm!=null&&token!=null)imm.hideSoftInputFromWindow(token,0);
      if(addressDialog==dialog)addressDialog=null;
      if(addressEditor==input)addressEditor=null;
    });
    input.setOnEditorActionListener((v,action,event)->{
      if(action==EditorInfo.IME_ACTION_GO||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){
        submit.run();return true;
      }
      return false;
    });
    input.requestFocus();input.selectAll();
    input.post(()->{
      if(addressDialog==dialog&&dialog.isShowing()&&input.isFocused()){
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(imm!=null)imm.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);
      }
    });
  }
  void dismissAddressDialog(){if(addressDialog!=null){try{addressDialog.dismiss();}catch(RuntimeException ignored){}addressDialog=null;addressEditor=null;}}
  void share(){
    String url=selected!=null?selected.url:null;
    if(destroyed||isFinishing()||url==null||url.isEmpty())return;
    try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"分享网址"));}
    catch(ActivityNotFoundException|SecurityException missing){message("暂无可用的分享应用");}
  }
  void focusAddress(){openAddressDialog();}
  void hideKeyboard(){
    if(findText!=null)findText.clearFocus();
    if(root!=null&&root.hasFocus())root.clearFocus();
    IBinder token=root!=null?root.getWindowToken():null;
    if(token!=null){
      try{
        InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(imm!=null)imm.hideSoftInputFromWindow(token,0);
      }catch(RuntimeException ignored){}
    }
    restoreWebSurfaceFocus();
  }
  @Override public void onWindowFocusChanged(boolean hasFocus){
    super.onWindowFocusChanged(hasFocus);
    if(hasFocus)restoreWebSurfaceFocus();
  }
  void closeFind(){
    if(findBar==null)return;
    boolean wasVisible=findBar.getVisibility()==View.VISIBLE;
    ReferenceUi.animateSlideVisibility(findBar,false,-8f);
    lastFindQuery="";findAutoFocused=false;
    if(findText!=null)findText.setText("");
    if(findCount!=null)findCount.setText("");
    if(web()!=null&&!web().isClosed())try{web().stopFinding(true);}catch(RuntimeException ignored){}
    if(wasVisible){hideKeyboard();updateBrowserBar();}
  }
  void exitFullscreenMode(){
    if(!fullscreenMode)return;
    fullscreenMode=false;
    if(web()!=null&&!web().isClosed())try{web().exitFullscreen();}catch(RuntimeException ignored){}
    applyImmersiveSystemBars(false);
    applyRequestedOrientation();
    updateBrowserBar();
  }

  void openQrScanner(){
    if(destroyed||isFinishing())return;
    dismissAddressDialog();
    try{startActivityForResult(new Intent(this,QrScanActivity.class),QrScanActivity.REQUEST_CODE);}
    catch(RuntimeException unavailable){message("扫一扫界面暂时无法打开");}
  }

  void handleQrScanResult(String raw){
    if(destroyed||isFinishing())return;
    QrScanPolicy.Result parsed=QrScanPolicy.classify(raw);
    if(parsed.kind==QrScanPolicy.Kind.EMPTY)return;
    if(parsed.kind==QrScanPolicy.Kind.URL){
      ReferenceUi.hapticConfirm(root);
      showGestureHud("已识别网址，正在打开");
      go(parsed.normalizedUrl);
      return;
    }
    ReferenceUi.hapticConfirm(root);
    BrowserSheetsUi.showQrResultSheet(this,parsed);
  }

  @Override protected void onActivityResult(int request,int result,Intent data){
    if(request==QrScanActivity.REQUEST_CODE){
      if(result==RESULT_OK&&data!=null)handleQrScanResult(data.getStringExtra(QrScanActivity.EXTRA_RESULT));
      return;
    }
    if(fp!=null&&fp.handleFileResult(request,result,data))return;
    if(web()!=null&&!web().isClosed()&&web().onActivityResult(request,result,data))return;
    super.onActivityResult(request,result,data);
  }

  @Override public void onRequestPermissionsResult(int request,String[] names,int[] grants){
    if(permissions!=null&&permissions.result(request,names,grants))return;
    if(web()!=null&&!web().isClosed()&&web().onRequestPermissionsResult(request,names,grants))return;
    super.onRequestPermissionsResult(request,names,grants);
  }

  @Override protected void onResume(){
    super.onResume();
    if(isFinishing()||runtime==null)return;
    if(openedEnvironment==null||!openedEnvironment.equals(environmentIdentity())){leaveBrowser();return;}
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    ProfileChatPrefs.invalidate(openedEnvironment.slot);
    fingerprintMain.removeCallbacks(backgroundTrimTask);
    foreground=true;
    try{
      final Context appCtx=getApplicationContext();
      thumbnailWorker.execute(()->{try{AppPrefs.maintainCache(appCtx);}catch(RuntimeException ignored){}});
    }catch(RuntimeException ignored){}
    revalidateFingerprintState();
    runtime.refresh();
    if(pausedAtMono>0&&SystemClock.elapsedRealtime()-pausedAtMono>=15000L){
      runtime.probeAfterWake();
    }
    pausedAtMono=0;
    syncDarkMode();
    refreshEnvironmentLabel();
    CefriumBrowser activeView=web();
    if(selected!=null&&activeView!=null&&!activeView.isClosed()){
      resumeTabSurface(selected,activeView);
    }
    if(permissions!=null)permissions.resume();
    fingerprintMain.removeCallbacks(networkTick);
    networkTick.run();
    showRequestedDiagnostics();
  }

  @Override protected void onStop(){
    if(permissions!=null)permissions.stopped();
    if(files==null||!files.hasActiveDownload()){
      CefriumEngine.reapIdleRenderers();
      fingerprintMain.removeCallbacks(backgroundTrimTask);
      fingerprintMain.postDelayed(backgroundTrimTask,BrowserStabilityPolicy.BACKGROUND_HIBERNATION_DELAY_MS);
    }
    super.onStop();
  }

  void saveCookies(){
    if(!createdSurface||runtime==null)return;
    CefriumProfile p=runtime.profile();
    if(p!=null)try{p.getCookieManager().flush(()->{});}catch(RuntimeException ignored){}
  }

  @Override protected void onPause(){
    pausedAtMono=SystemClock.elapsedRealtime();
    persistOpenTabs();
    if(runtime!=null&&!closingBrowser)publishHeartbeat(runtime.allowed(),runtime.status(),true);
    foreground=false;fingerprintMain.removeCallbacks(networkTick);invalidateFingerprintObservation();
    if(selected!=null)retireFingerprintBinding(selected);
    exitFullscreenMode();
    boolean choosingFile=files!=null&&files.pending!=null;
    CefriumBrowser activeView=web();
    if(!choosingFile&&selected!=null&&activeView!=null&&!activeView.isClosed()){
      pauseTabSurface(selected,activeView);
    }
    saveCookies();
    super.onPause();
  }

  @Override protected void onSaveInstanceState(Bundle state){
    ArrayList<String> urls=new ArrayList<>();for(Tab tab:tabs)urls.add(tab.url);
    state.putStringArrayList("browser.urls",urls);state.putInt("browser.selected",tabs.indexOf(selected));
    if(openedEnvironment!=null){state.putString(EnvironmentOverviewUi.ID,openedEnvironment.environmentId);state.putInt(EnvironmentOverviewUi.GENERATION,openedEnvironment.generation);}
    super.onSaveInstanceState(state);
  }

  void leaveBrowser(){closeBrowserWindow(false);}
  void closeForEnvironmentSwitch(){closeBrowserWindow(true);}
  private void closeBrowserWindow(boolean removeTask){
    clearHeartbeat();
    saveCookies();
    if(runtime!=null)runtime.close();
    if(files!=null)files.destroy();
    for(Tab tab:tabs)retire(tab);
    if(removeTask&&isTaskRoot())finishAndRemoveTask();
    else finish();
  }

  void confirmCloseBrowser(){
    if(destroyed||isFinishing())return;
    boolean downloading=files!=null&&files.hasActiveDownload();
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"关闭浏览器？").hideClose();
    d.body.addView(ReferenceUi.modalBanner(this,"info",downloading?"关闭将取消正在进行的下载":"将关闭全部标签页",
        "将关闭全部标签页，未保存的网页输入可能丢失。"+(downloading?"正在进行的下载会取消。":"")+"关闭后，此环境等待中的网络设置可以应用。",false),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("继续浏览",d::dismiss,downloading?"关闭并取消下载":"关闭浏览器",()->{d.dismiss();leaveBrowser();});
    d.show();
  }

  @Override public void onBackPressed(){
    if(fullscreenMode){exitFullscreenMode();return;}
    if(addressDialog!=null&&addressDialog.isShowing()){dismissAddressDialog();return;}
    if(zoomDialog!=null&&zoomDialog.isShowing()){zoomDialog.dismiss();return;}
    if(findBar!=null&&findBar.getVisibility()==View.VISIBLE){closeFind();return;}
    if(web()!=null&&!web().isClosed()&&web().canGoBack()){history(-1);return;}
    confirmCloseBrowser();
  }

  @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(event.getAction()==KeyEvent.ACTION_DOWN&&event.isCtrlPressed()){
      switch(event.getKeyCode()){
        case KeyEvent.KEYCODE_L:focusAddress();return true;
        case KeyEvent.KEYCODE_T:newTab(BrowserPreferences.home(this));focusAddress();return true;
        case KeyEvent.KEYCODE_W:if(selected!=null)closeTab(selected);return true;
        case KeyEvent.KEYCODE_F:ReferenceUi.animateSlideVisibility(findBar,true,-8f);findText.requestFocus();return true;
        case KeyEvent.KEYCODE_R:reloadOrStop();return true;
      }
    }
    return super.dispatchKeyEvent(event);
  }

  @Override protected void onDestroy(){
    clearHeartbeat();destroyed=true;
    fingerprintMain.removeCallbacks(backgroundTrimTask);
    if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
    if(progress!=null)progress.animate().cancel();
    if(notice!=null)notice.animate().cancel();
    if(gestureHud!=null)gestureHud.animate().cancel();
    if(startStage!=null)startStage.animate().cancel();
    if(untrackSession!=null){untrackSession.run();untrackSession=null;}
    dismissAddressDialog();
    if(zoomDialog!=null){try{zoomDialog.dismiss();}catch(RuntimeException ignored){}zoomDialog=null;}
    if(toolsPanel!=null){try{toolsPanel.panel.dismiss();}catch(RuntimeException ignored){}toolsPanel=null;}
    if(networkUi!=null)networkUi.close();
    exitFullscreenMode();
    saveCookies();
    if(runtime!=null)runtime.close();
    // Retire all tabs BEFORE closing fp/jobs so pending fingerprint bindings drain cleanly without RejectedExecutionException.
    for(Tab tab:new ArrayList<>(tabs)){recycleTabThumbnail(tab);retire(tab);}
    if(fp!=null)fp.onDestroy();
    if(permissions!=null)permissions.close();
    if(files!=null)files.destroy();
    if(viewport!=null)viewport.clearPending();
    thumbnailWorker.shutdownNow();
    fingerprintMain.removeCallbacksAndMessages(null);
    super.onDestroy();
  }
}
