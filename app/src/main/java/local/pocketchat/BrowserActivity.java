package local.pocketchat;

import android.app.*;
import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumProfile;
import java.util.*;

/** The browser for each environment, backed by the embedded Chromium 158 (Cefrium 0.22.0) engine. */
@SuppressWarnings("deprecation")
public class BrowserActivity extends ThemedActivity {
  static final int MAX_TABS=8;
  private static final String OPEN_DIAGNOSTICS="chromiumDiagnostics";
  private static final String NETWORK_CHECK="network", FINGERPRINT_CHECK="fingerprint";
  EnvironmentSpec.Identity openedEnvironment;
  final ArrayList<Tab> tabs=new ArrayList<>();
  LinearLayout root,findBar,topBar,noticePill;FrameLayout content;LinearLayout startStage;TextView startStageReason;EditText findText;TextView environmentName,notice,findCount,gestureHud;ProgressBar noticeSpinner;View networkLine;Button address,home,windows,tools,menu;
  final BrowserChromeCompose chrome=new BrowserChromeCompose(this);
  BrowserToolbarUi.EnvironmentButton environmentTouch;ChromiumNetworkUi networkUi;BrowserToolsUi toolsPanel;
  BrowserInspector inspector;
  BrowserToolbarUi.NavigationBar browserBar;View identityHeader,networkBand,networkDivider;boolean keyboardVisible,fullscreenMode,routeReady;
  String orientationMode=BrowserOrientationPolicy.MODE_AUTO;
  boolean pullToRefreshEnabled=true;
  boolean autoHideTopBarEnabled=true;
  private boolean topBarAutoHidden;
  private int expandedTopBarHeightPx;
  private Runnable hideGestureHudTask;
  private Runnable hideNoticeTask;
  private android.animation.ObjectAnimator progressAnimator;
  LinearLayout congestionBar;TextView congestionText;Button congestionSwitchBtn;
  private Runnable zoomDialog;BrowserViewportController viewport;
  String lastFindQuery="";boolean findAutoFocused;
  ProgressBar progress;ChromiumRuntime runtime;BrowserFiles files;BrowserLibrary library;BrowserPermissions permissions;
  final Handler fingerprintMain=new Handler(Looper.getMainLooper());
  private long lastHeartbeat=-60000;
  private long pausedAtMono;
  private static final java.util.concurrent.ExecutorService STORAGE =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r,"browser-startup"));
  private boolean resumed, launching;
  private long startTicket, resumeTicket, intentTicket;
  private Bundle pendingState;
  private String homeUrl = BrowserAddressPolicy.home();
  private volatile String heartbeatMode = "线路待核实";
  private volatile boolean closingBrowser;
  private boolean routeSuspendedShowing;
  private Boolean lastSyncedDarkMode;
  private int lastChromeCanvas;
  private Runnable untrackSession;
  private String cachedEnvironmentName="";
  private String lastAddressTooltip="",lastWindowsTooltip="";
  int lastProgressValue=-1;
  private int lastAddressScheme=-1;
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
  BrowserSurfaceBinder surfaceBinder;
  BrowserTabController tabController;
  BrowserActionsUi actionsUi;
  Tab selected;volatile boolean foreground,destroyed;boolean createdSurface;
  volatile boolean adBlockEnabled;
  volatile java.util.Set<String> adBlockWhitelist=Collections.emptySet();

  static final class Tab {
    volatile CefriumBrowser web;ChromiumRouteLease.Handle routeLease;byte[] savedNavigation;
    volatile String url;String title="",lastDesktopOrigin="",lastViewportSignature="",lastZoomHost="";boolean loading,desktop,failed,canGoBack,canGoForward;long generation;
    int lastDesktopW,lastDesktopH,crashRecoveryCount,bindingRetryCount;
    long lastCrashRecoveryMono;
    Tab openerTab;
    boolean committedPage,closeAfterDownload,restoringNavigation,desktopMetricsApplied,googleAuthCompatActive,rendererUnresponsive,surfaceResumed,scrollListenerAttached;
    Boolean lastSyncedDarkMode;
    float lastAppliedZoom=Float.NaN;
    Runnable pendingThumbCapture,pendingThumbSettledCapture,pendingAuthTransition;
    final java.util.concurrent.atomic.AtomicInteger blockedCount=new java.util.concurrent.atomic.AtomicInteger();
    final String thumbId;
    volatile Bitmap thumbnail;
    volatile String thumbnailUrl="";
    long thumbnailCapturedAt,thumbnailEpoch,surfaceShownMono,lastUsedMono,scheduledDocument=-1;
    String scheduledUrl="";
    boolean thumbnailCapturing;
    final java.util.List<Runnable> thumbWaiters=new java.util.ArrayList<>();
    volatile ChromiumFingerprintRuntime.Prepared fingerprint;
    volatile ChromiumFingerprintStore.State fingerprintPolicy;
    volatile ChromiumFingerprintStore.Binding fingerprintBinding;
    volatile boolean fingerprintReady;
    long measuredNavigation,measuredSurface;
    Object measuredRoute;
    int observedScore=-1;
    boolean fingerprintValidating,fingerprintStarted,fingerprintBindingPending,fingerprintBindingReady;
    long surfaceGeneration;String fingerprintProviderPackage="",fingerprintProviderVersion="",fingerprintError="",fingerprintNavigation;
    Tab(String url){this(url,null,"");}
    Tab(String url,String thumbId,String title){
      this.url=url;
      this.thumbId=(thumbId!=null&&!thumbId.trim().isEmpty())?thumbId.trim():java.util.UUID.randomUUID().toString();
      this.title=title==null?"":title;
      this.lastUsedMono=SystemClock.elapsedRealtime();
    }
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
  static boolean openCookies(Activity host,Intent request){return launch(host,null,request,"cookies");}
  static boolean openNetworkDiagnostics(Activity host,Intent request){return launch(host,null,request,NETWORK_CHECK);}
  static boolean openFingerprintDiagnostics(Activity host,Intent request){return launch(host,null,request,FINGERPRINT_CHECK);}

  private static boolean launch(Activity host,String url,Intent request,String diagnostics){
    Intent next=prepareLaunch(host,url,request,diagnostics);
    if(next==null)return false;
    try{host.startActivity(next);return true;}catch(RuntimeException failure){return false;}
  }

  static Intent prepareLaunch(Activity host,String url,Intent request,String diagnostics){
    int slot=Profiles.slot(host);
    if(slot<0||slot>=Profiles.MAX)return null;
    try{
      EnvironmentSpec.Identity identity=ProfileCatalog.get(host).identity(slot);
      if(!EnvironmentOverviewUi.matchesBrowserRequest(request,identity)||!BrowserPreferences.startBrowser(Profiles.context(host,slot)))return null;
      Intent next=new Intent(host,activity(slot)).putExtra(EnvironmentOverviewUi.SLOT,slot)
        .putExtra(EnvironmentOverviewUi.ID,identity.environmentId).putExtra(EnvironmentOverviewUi.GENERATION,identity.generation)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
      if(BrowserAddressPolicy.allowed(url))next.putExtra("url",url);
      if(diagnostics!=null)next.putExtra(OPEN_DIAGNOSTICS,diagnostics);
      return next;
    }catch(java.io.IOException|RuntimeException unavailable){return null;}
  }

  @Override protected void attachBaseContext(Context base){super.attachBaseContext(new ProfileContext(base,profileSlot()));}

  ChromiumFingerprintJobs createFingerprintJobs(){
    return new ChromiumFingerprintJobs(getApplicationContext(),fingerprintMain::post);
  }

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    handleBack(this::navigateBack);
    getWindow().setDecorFitsSystemWindows(false);
    pendingState=state;
    FrameLayout shell=new FrameLayout(this);
    shell.setBackgroundColor(ReferenceUi.canvasBg());
    setContentView(shell);
  }

  // No Surface or route may be created until the requested generation is verified.
  private void beginOpening(){
    if(launching||destroyed||!resumed||runtime!=null)return;
    launching=true;
    final long ticket=++startTicket;
    final Intent opening=getIntent();
    STORAGE.execute(()->{
      try{
        EnvironmentSpec.Identity identity=environmentIdentity();
        if(identity==null)throw new java.io.IOException();
        BrowserLibrary store=new BrowserLibrary(this);
        store.primeForOpening();
        boolean block=BrowserPreferences.adBlockEnabled(this);
        Set<String> allow=BrowserPreferences.adBlockWhitelist(this);
        String orientation=BrowserPreferences.orientationMode(this);
        boolean pull=BrowserPreferences.pullToRefresh(this),hide=BrowserPreferences.autoHideTopBar(this);
        String homePage=BrowserPreferences.home(this);
        String label=Profiles.display(this,identity.slot);
        BrowserLibrary.SavedTabs saved=intentAddress(opening)==null&&BrowserPreferences.restoreTabs(this)
            ?store.restoreTabs(identity):null;
        if(!identity.equals(environmentIdentity()))throw new java.io.IOException();
        fingerprintMain.post(()->{
          if(ticket!=startTicket||destroyed||isFinishing()||!resumed||getIntent()!=opening)return;
          launching=false;
          openedEnvironment=identity;
          if(!acceptsOpening(opening)){finish();return;}
          library=store;adBlockEnabled=block;adBlockWhitelist=allow;orientationMode=orientation;
          pullToRefreshEnabled=pull;autoHideTopBarEnabled=hide;homeUrl=homePage;cachedEnvironmentName=label;
          completeOpening(pendingState,saved);
          pendingState=null;
          resumeVerified();
        });
      }catch(Exception failed){
        fingerprintMain.post(()->{if(!destroyed&&ticket==startTicket)finish();});
      }
    });
  }

  private void completeOpening(Bundle state,BrowserLibrary.SavedTabs saved){
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    untrackSession=CefriumEngine.trackSession(openedEnvironment,this::closeForEnvironmentSwitch);
    fp=new BrowserFingerprintController(this);
    surfaceBinder=new BrowserSurfaceBinder(this);
    tabController=new BrowserTabController(this);
    actionsUi=new BrowserActionsUi(this);
    applyRequestedOrientation();
    viewport=new BrowserViewportController(this,fingerprintMain);
    buildUi();
    if(state!=null&&state.getBoolean("browser.inspector"))inspector.setOpen(true);
    runtime=new ChromiumRuntime(this,this::routeChanged);
    runtime.identity=openedEnvironment;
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
      ArrayList<String> urls=state.getStringArrayList("browser.urls");
      ArrayList<String> ids=state.getStringArrayList("browser.tabIds");
      ArrayList<String> titles=state.getStringArrayList("browser.titles");
      int at=state.getInt("browser.selected");
      for(int i=0;i<urls.size();i++){
        String url=urls.get(i);
        if(tabs.size()<MAX_TABS&&BrowserAddressPolicy.allowed(url)){
          String tid=ids!=null&&i<ids.size()?ids.get(i):null;
          String ttl=titles!=null&&i<titles.size()?titles.get(i):"";
          tabs.add(new Tab(url,tid,ttl));
        }
      }
      if(!tabs.isEmpty())select(tabs.get(Math.max(0,Math.min(at,tabs.size()-1))));
    }
    if(tabs.isEmpty()&&initial==null){
      if(saved!=null&&!saved.urls.isEmpty()){
        for(int i=0;i<saved.urls.size();i++){
          String url=saved.urls.get(i);
          if(tabs.size()<MAX_TABS&&BrowserAddressPolicy.allowed(url)){
            String tid=i<saved.tabIds.size()?saved.tabIds.get(i):null;
            String ttl=i<saved.titles.size()?saved.titles.get(i):"";
            tabs.add(new Tab(url,tid,ttl));
          }
        }
        if(!tabs.isEmpty())select(tabs.get(Math.max(0,Math.min(saved.selected,tabs.size()-1))));
      }
    }
    if(tabs.isEmpty()&&initial!=null)openAddress(initial);
    if(tabs.isEmpty())newTab(homeUrl);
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
    else if("cookies".equals(diagnostics))showCookieSheet();
    else if(FINGERPRINT_CHECK.equals(diagnostics))showFingerprintSettings();
  }

  void openAddress(String url){
    if(url==null)return;
    for(Tab tab:tabs)if(url.equals(tab.url)){select(tab);return;}
    newTab(url);
  }

  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);
    if(runtime==null){
      ++startTicket;launching=false;setIntent(intent);beginOpening();return;
    }
    final long ticket=++intentTicket;
    STORAGE.execute(()->{
      EnvironmentSpec.Identity current=environmentIdentity();
      fingerprintMain.post(()->{
        if(destroyed||isFinishing()||ticket!=intentTicket)return;
        if(!openedEnvironment.equals(current)){leaveBrowser();return;}
        if(!acceptsOpening(intent))return;
        CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
        setIntent(intent);
        openAddress(intentAddress(intent));
        if(foreground)showRequestedDiagnostics();
      });
    });
  }

  int dp(int value){return ReferenceUi.dp(this,value);}

  void buildUi(){
    root=DesignUi.column(this);root.setBackgroundColor(ReferenceUi.canvasBg());root.setClipChildren(false);root.setClipToPadding(false);
    address=DesignUi.button(this,"网址或搜索",false,this::openAddressDialog);
    address.setAllCaps(false);
    BrowserToolbarUi.address(address);
    address.setPadding(dp(12),dp(8),dp(14),dp(8));
    GlassMotion.press(address,false);
    LinearLayout topHeader=DesignUi.column(this);topHeader.setClipChildren(false);topHeader.setClipToPadding(false);
    int initBarH=dp(42+Math.round(Math.max(0f,getResources().getConfiguration().fontScale-1f)*28f));
    expandedTopBarHeightPx=initBarH;
    topBar=DesignUi.row(this);topBar.setGravity(Gravity.CENTER_VERTICAL);topBar.setMinimumHeight(initBarH);topBar.setClipChildren(false);topBar.setClipToPadding(false);
    environmentName=ReferenceUi.text(this,cachedEnvironmentName,14,DesignUi.GLASS_INK,true);ReferenceUi.readable(environmentName);ReferenceUi.single(environmentName);
    environmentName.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    environmentName.setMinWidth(dp(84));environmentName.setMaxWidth(dp(164));environmentName.setMinHeight(dp(36));environmentName.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);environmentName.setPadding(dp(12),dp(5),dp(13),dp(5));
    syncEnvironmentIcon();
    environmentName.setBackground(DesignUi.glass(this,18));GlassMotion.press(environmentName,false);
    environmentTouch=new BrowserToolbarUi.EnvironmentButton(this,environmentName,this::openEnvironmentsHome,()->EnvironmentSwitcherUi.show(this));
    environmentTouch.setContentDescription("当前环境："+environmentName.getText()+"，点按回到环境页，长按切换环境");
    environmentTouch.setTooltipText(environmentName.getText()+" · 点按回环境页 · 长按切换");
    networkUi=new ChromiumNetworkUi(this);networkLine=networkUi.row;
    topBar.addView(chrome.header(),new LinearLayout.LayoutParams(-1,-1));
    topHeader.addView(topBar,new LinearLayout.LayoutParams(-1,initBarH));
    networkDivider=new View(this);networkDivider.setBackgroundColor(ReferenceUi.dividerColor());networkDivider.setAlpha(0.55f);networkDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    topHeader.addView(networkDivider,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(this,0.5f)))));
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
    congestionSwitchBtn.setBackground(ReferenceUi.surface(this,ReferenceUi.activeChipSolid(),16,android.graphics.Color.TRANSPARENT));
    ReferenceUi.attachPressScale(congestionSwitchBtn,0.95f);
    LinearLayout.LayoutParams swLp=new LinearLayout.LayoutParams(-2,-2);swLp.setMarginStart(dp(8));
    congestionBar.addView(congestionSwitchBtn,swLp);
    Button dismissCongestion=ReferenceUi.iconButton(this,"close","暂不提示",()->{if(networkUi!=null)networkUi.snoozeCongestion();});
    congestionBar.addView(dismissCongestion,new LinearLayout.LayoutParams(dp(36),dp(36)));
    congestionBar.setVisibility(View.GONE);
    root.addView(congestionBar,new LinearLayout.LayoutParams(-1,-2));
    findBar=DesignUi.row(this);findBar.setGravity(Gravity.CENTER_VERTICAL);findBar.setPadding(dp(10),dp(6),dp(6),dp(6));findBar.setBackgroundColor(ReferenceUi.frostBg());findText=new EditText(this);findText.setSingleLine(true);findText.setTextSize(14.5f);findText.setTextColor(ReferenceUi.inkPrimary());findText.setHintTextColor(ReferenceUi.secondaryInk());findText.setBackground(new ReferenceUi.FieldWell(this));findText.setIncludeFontPadding(true);findText.setFallbackLineSpacing(true);findText.setMinimumHeight(dp(42));findText.setPadding(dp(12),dp(8),dp(12),dp(8));findText.setHint("在网页中查找");findText.setContentDescription("页内查找文字");findText.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    findText.setOnEditorActionListener((view,action,event)->{if(action==EditorInfo.IME_ACTION_SEARCH||action==EditorInfo.IME_ACTION_DONE||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,true,false,true);}return true;}return false;});
    findCount=ReferenceUi.text(this,"",12,ReferenceUi.secondaryInk(),false);
    findBar.addView(chrome.find(),new LinearLayout.LayoutParams(-1,-2));
    findBar.setVisibility(View.GONE);root.addView(findBar);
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
    progress.setProgressTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
    stage.addView(progress,new FrameLayout.LayoutParams(-1,dp(2),Gravity.TOP));
    noticePill=DesignUi.row(this);
    noticePill.setGravity(Gravity.CENTER_VERTICAL);
    noticePill.setPadding(dp(14),dp(8),dp(14),dp(8));
    noticePill.setBackground(adaptivePillSurface(999));
    noticePill.setElevation(dp(4));
    noticePill.setVisibility(View.GONE);
    ReferenceUi.attachPressScale(noticePill,0.975f);
    noticeSpinner=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
    noticeSpinner.setIndeterminate(true);
    noticeSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
    noticeSpinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    noticeSpinner.setVisibility(View.GONE);
    LinearLayout.LayoutParams spLp=new LinearLayout.LayoutParams(dp(18),dp(18));
    spLp.setMarginEnd(dp(8));
    noticePill.addView(noticeSpinner,spLp);
    notice=ReferenceUi.prose(ReferenceUi.workspaceText(this,"正在校验独立 Chromium 环境…",12,ReferenceUi.inkPrimary(),true));
    notice.setTypeface(ReferenceUi.TYPE_MEDIUM);
    notice.setMaxLines(2);notice.setEllipsize(TextUtils.TruncateAt.END);
    notice.setMaxWidth(dp(310));
    notice.setGravity(Gravity.CENTER_VERTICAL);
    notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    noticePill.addView(notice,new LinearLayout.LayoutParams(-2,-2));
    noticePill.setOnClickListener(v->{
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
    stage.addView(noticePill,noticeLp);
    gestureHud=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"",13,ReferenceUi.inkPrimary(),true));
    gestureHud.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    gestureHud.setSingleLine(true);gestureHud.setEllipsize(TextUtils.TruncateAt.END);
    gestureHud.setMaxWidth(dp(280));
    gestureHud.setPadding(dp(14),dp(8),dp(14),dp(8));
    gestureHud.setBackground(adaptivePillSurface(999));
    gestureHud.setElevation(dp(6));
    gestureHud.setClickable(false);gestureHud.setFocusable(false);
    gestureHud.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    gestureHud.setVisibility(View.GONE);
    FrameLayout.LayoutParams hudLp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    hudLp.bottomMargin=dp(14);
    stage.addView(gestureHud,hudLp);
    LinearLayout workspace=DesignUi.row(this);
    workspace.addView(stage,new LinearLayout.LayoutParams(0,-1,1));
    root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
    inspector=new BrowserInspector(this,workspace);
    content.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->viewport.onContentLayoutChanged(r-l,b-t));
    home=BrowserToolbarUi.action(this,"home","打开当前环境主页，长按切换反重力、ChatGPT、Claude、Gemini 或自定义主页",()->go(BrowserPreferences.home(this)));
    home.setLongClickable(true);
    home.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);BrowserSheetsUi.showHomeQuickSheet(this);return true;});
    home.setTooltipText("主页 · 长按快速切换网站");
    windows=BrowserToolbarUi.tabCountAction(this,"网页窗口",this::showTabs);
    tools=BrowserToolbarUi.action(this,"grid","网页工具",this::toolsSheet);
    menu=BrowserToolbarUi.action(this,"more","浏览器菜单",this::menu);
    browserBar=new BrowserToolbarUi.NavigationBar(this);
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
    wrap.setPadding(dp(24),dp(24),dp(24),dp(24));

    LinearLayout banner=DesignUi.row(this);
    banner.setGravity(Gravity.CENTER_VERTICAL);
    banner.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(this,16f));
    banner.setPadding(dp(16),dp(12),dp(18),dp(12));
    ImageView bDot=new ImageView(this);
    bDot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(this,ReferenceUi.amberAccent()));
    bDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams biLp=new LinearLayout.LayoutParams(dp(10),dp(10));biLp.setMarginEnd(dp(10));
    banner.addView(bDot,biLp);
    startStageReason=ReferenceUi.prose(ReferenceUi.workspaceText(this,"正在准备独立 Chromium 线路…",13,ReferenceUi.inkPrimary(),false));
    startStageReason.setTypeface(ReferenceUi.TYPE_MEDIUM);
    banner.addView(startStageReason,new LinearLayout.LayoutParams(-2,-2));

    wrap.addView(banner,new LinearLayout.LayoutParams(-2,-2));
    return wrap;
  }

  void onHomePreferenceChanged(){
    if(destroyed||isFinishing())return;
    String nextHome=BrowserPreferences.home(this);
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
    if(startStageReason!=null){
      String text=reason==null||reason.trim().isEmpty()?"正在准备独立 Chromium 线路…":reason.trim();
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

  void syncDesktopViewport(Tab tab,CefriumBrowser view){viewport.syncDesktopViewport(tab,view);}
  void syncDesktopViewport(Tab tab,CefriumBrowser view,boolean documentCommitted){viewport.syncDesktopViewport(tab,view,documentCommitted);}
  void syncGoogleAuthCompat(Tab tab,CefriumBrowser view,String url){if(surfaceBinder!=null)surfaceBinder.syncGoogleAuthCompat(tab,view,url);}

  private int themeAccentColor(){
    return AppAppearance.warm()?0xff8c4918:(AppAppearance.dark()?0xff0a84ff:0xff007aff);
  }

  private ReferenceUi.AdaptiveSurface adaptivePillSurface(int radiusDp){
    int lightBg=AppAppearance.warm()?0xf4fbf8f2:0xf2ffffff;
    int lightStroke=AppAppearance.warm()?0x2a6a482d:0x1a0f172a;
    return new ReferenceUi.AdaptiveSurface(this,radiusDp,lightBg,0xf2171a21,lightStroke,0x24ffffff,Math.max(1,dp(1)));
  }

  void syncAutoHideTopBar(){
    autoHideTopBarEnabled=BrowserPreferences.autoHideTopBar(this);
    if(!autoHideTopBarEnabled)setTopBarAutoHidden(false);
  }

  boolean isTopBarAutoHidden(){return topBarAutoHidden;}

  void setTopBarAutoHidden(boolean hidden){
    if(destroyed||identityHeader==null)return;
    boolean target=hidden&&autoHideTopBarEnabled&&!fullscreenMode
        &&(findBar==null||findBar.getVisibility()!=View.VISIBLE);
    if(topBarAutoHidden==target)return;
    topBarAutoHidden=target;
    chrome.setTopBarHidden(target);
    if(topBar!=null)topBar.animate().cancel();
    if(networkDivider!=null)networkDivider.animate().cancel();
    if(fullscreenMode){
      identityHeader.setVisibility(View.GONE);
      return;
    }
    if(target){
      if(ReferenceUi.animationsEnabled()&&identityHeader.getVisibility()==View.VISIBLE){
        if(topBar!=null){
          topBar.animate().alpha(0f).translationY(-dp(12)).setDuration(145)
              .setInterpolator(ReferenceUi.SPRING_OUT)
              .withEndAction(()->{
                if(!destroyed&&topBarAutoHidden&&identityHeader!=null){
                  identityHeader.setVisibility(View.GONE);
                  if(topBar!=null){topBar.setAlpha(1f);topBar.setTranslationY(0f);}
                  if(networkDivider!=null)networkDivider.setAlpha(0.55f);
                }
              }).start();
        }else{
          identityHeader.setVisibility(View.GONE);
        }
        if(networkDivider!=null){
          networkDivider.animate().alpha(0f).setDuration(120).start();
        }
      }else{
        identityHeader.setVisibility(View.GONE);
        if(topBar!=null){topBar.setAlpha(1f);topBar.setTranslationY(0f);}
        if(networkDivider!=null)networkDivider.setAlpha(0.55f);
      }
    }else{
      boolean wasGone=identityHeader.getVisibility()!=View.VISIBLE;
      identityHeader.setVisibility(View.VISIBLE);
      if(ReferenceUi.animationsEnabled()){
        if(topBar!=null){
          if(wasGone){topBar.setAlpha(0f);topBar.setTranslationY(-dp(12));}
          topBar.animate().alpha(1f).translationY(0f).setDuration(190)
              .setInterpolator(ReferenceUi.SPRING_OUT).start();
        }
        if(networkDivider!=null){
          if(wasGone)networkDivider.setAlpha(0f);
          networkDivider.animate().alpha(0.55f).setDuration(170).start();
        }
      }else{
        if(topBar!=null){topBar.setAlpha(1f);topBar.setTranslationY(0f);}
        if(networkDivider!=null)networkDivider.setAlpha(0.55f);
      }
    }
  }

  void updateBrowserBar(){
    if(inspector!=null)inspector.layout();
    if(fullscreenMode){
      if(topBar!=null)topBar.animate().cancel();
      if(networkDivider!=null)networkDivider.animate().cancel();
      if(identityHeader!=null)identityHeader.setVisibility(View.GONE);
      if(networkBand!=null)networkBand.setVisibility(View.GONE);
      if(browserBar!=null)browserBar.setVisibility(View.GONE);
      if(noticePill!=null)noticePill.setVisibility(View.GONE);
      if(startStage!=null)startStage.setVisibility(View.GONE);
      if(congestionBar!=null)congestionBar.setVisibility(View.GONE);
      if(findBar!=null)findBar.setVisibility(View.GONE);
      if(progress!=null)progress.setVisibility(View.GONE);
      return;
    }
    if(identityHeader!=null)identityHeader.setVisibility(topBarAutoHidden?View.GONE:View.VISIBLE);
    if(networkBand!=null)networkBand.setVisibility(View.VISIBLE);
    if(noticePill!=null&&notice!=null&&notice.getText().length()>0&&noticePill.getVisibility()!=View.VISIBLE)ReferenceUi.animateSlideVisibility(noticePill,true,-8f);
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

  private Tab findTab(CefriumBrowser source){return tabController==null?null:tabController.findTab(source);}

  void showEnvironments(){
    if(destroyed||isFinishing())return;
    try{startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
    catch(RuntimeException ignored){}
  }
  CefriumBrowser web(){return selected==null?null:selected.web;}
  String activeUserAgent(){return selected!=null&&selected.fingerprint!=null?selected.fingerprint.userAgent:"";}
  static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}
  static String safeTitle(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getTitle();}catch(RuntimeException ignored){return null;}}
  void syncDarkMode(){
    if(destroyed)return;
    boolean dark=AppAppearance.webDark();
    boolean changed=lastSyncedDarkMode==null||lastSyncedDarkMode!=dark;
    boolean canvasChanged=lastChromeCanvas!=ReferenceUi.canvasBg();
    if(changed||canvasChanged){
      lastChromeCanvas=ReferenceUi.canvasBg();
      lastSyncedDarkMode=dark;
      if(root!=null)root.setBackgroundColor(ReferenceUi.canvasBg());
      if(networkDivider!=null)networkDivider.setBackgroundColor(ReferenceUi.dividerColor());
      syncEnvironmentIcon();
      if(address!=null){BrowserToolbarUi.address(address);address.setPadding(dp(12),dp(8),dp(14),dp(8));GlassMotion.reset(address);}
      lastAddressScheme=-1;
      showCurrentAddress(true);
      chrome.syncAppearance();
      if(windows!=null)windows.invalidate();
      if(inspector!=null)inspector.refresh();
      if(networkUi!=null)networkUi.update();
      if(congestionBar!=null)congestionBar.setBackgroundColor(ReferenceUi.tone(0xfffff6e6,0xff2b2214));
      if(congestionText!=null)congestionText.setTextColor(ReferenceUi.amberInk());
      if(congestionSwitchBtn!=null)congestionSwitchBtn.setBackground(ReferenceUi.surface(this,ReferenceUi.activeChipSolid(),16,android.graphics.Color.TRANSPARENT));
      if(findBar!=null)findBar.setBackgroundColor(ReferenceUi.frostBg());
      if(findText!=null){findText.setTextColor(ReferenceUi.inkPrimary());findText.setHintTextColor(ReferenceUi.secondaryInk());findText.setBackground(new ReferenceUi.FieldWell(this));}
      if(findCount!=null)findCount.setTextColor(ReferenceUi.secondaryInk());
      if(progress!=null)progress.setProgressTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
      if(noticeSpinner!=null)noticeSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
      if(notice!=null)notice.setTextColor(ReferenceUi.inkPrimary());
      if(noticePill!=null)noticePill.setBackground(adaptivePillSurface(999));
      if(startStageReason!=null)startStageReason.setTextColor(ReferenceUi.inkPrimary());
      if(startStage!=null){startStage.setBackgroundColor(ReferenceUi.canvasBg());startStage.invalidate();}
      if(gestureHud!=null){
        gestureHud.setTextColor(ReferenceUi.inkPrimary());
        gestureHud.setBackground(adaptivePillSurface(999));
      }
    }
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      boolean modeChanged=tab.lastSyncedDarkMode==null||tab.lastSyncedDarkMode!=dark;
      if(view!=null&&!view.isClosed()&&(modeChanged||canvasChanged)){
        try{
          // Both light palettes use the same page color scheme. Only the backing color changes.
          if(modeChanged){view.setDarkMode(dark);tab.lastSyncedDarkMode=dark;}
          view.setBackgroundColor(ReferenceUi.canvasBg());
        }catch(RuntimeException ignored){}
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
    if(destroyed||notice==null||noticePill==null)return;
    if(hideNoticeTask!=null){fingerprintMain.removeCallbacks(hideNoticeTask);hideNoticeTask=null;}
    String next=text==null?"":text;
    if(fullscreenMode||next.isEmpty()){
      notice.setText("");
      if(noticeSpinner!=null)noticeSpinner.setVisibility(View.GONE);
      ReferenceUi.animateSlideVisibility(noticePill,false,-8f);
      return;
    }
    boolean same=next.contentEquals(notice.getText())&&noticePill.getVisibility()==View.VISIBLE;
    notice.setText(next);
    if(noticeSpinner!=null)noticeSpinner.setVisibility(next.startsWith("正在")?View.VISIBLE:View.GONE);
    if(!same)ReferenceUi.animateSlideVisibility(noticePill,true,-8f);
    if(isTransientNotice(next)){
      final String token=next;
      hideNoticeTask=()->{
        hideNoticeTask=null;
        if(!destroyed&&notice!=null&&noticePill!=null&&token.contentEquals(notice.getText())){
          notice.setText("");
          if(noticeSpinner!=null)noticeSpinner.setVisibility(View.GONE);
          ReferenceUi.animateSlideVisibility(noticePill,false,-8f);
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
  void recordInspectorScore(Tab tab,FingerprintLiveReport.Report report){
    tab.measuredNavigation=tab.generation;
    tab.measuredSurface=tab.surfaceGeneration;
    ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    tab.measuredRoute=route==null?null:route.ticket;
    tab.observedScore=report==null?-1:report.score;
    if(inspector!=null)inspector.refresh();
  }
  /** Only the last measurement for this document, renderer, policy and admitted route is meaningful. */
  int currentInspectorScore(){
    Tab tab=selected;
    ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    if(tab==null||tab.loading||tab.observedScore<0||!tab.fingerprintReady||fp==null||!fp.stateReady
        ||fp.state==null||tab.fingerprintPolicy!=fp.state||tab.measuredNavigation!=tab.generation
        ||tab.measuredSurface!=tab.surfaceGeneration||route==null||route.ticket!=tab.measuredRoute
        ||!ChromiumRuntime.isOwner(runtime)||!runtime.policy.current(route.ticket)||!route.cachedEvidenceValid)return -1;
    return tab.observedScore;
  }
  void showLanguageSheet(){if(fp!=null)fp.showLanguageSheet();}
  String currentLanguageLabel(){return fp!=null?fp.currentLanguageLabel():FingerprintEnvironmentPolicy.formatLocaleModeLabel(FingerprintEnvironmentPolicy.MODE_APP,"",AppLanguage.currentUiLanguage(this));}
  void requestFingerprintDesktop(boolean desktop){if(fp!=null)fp.requestDesktop(desktop);}

  boolean beginPageNavigation(Tab tab,CefriumBrowser view){
    if(!live(tab,view))return false;
    if(surfaceBinder!=null)surfaceBinder.cancelPendingAuthTransition(tab);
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
      if(!BrowserStabilityPolicy.sameOrigin(tab.url,url)&&tabController!=null){
        tabController.invalidateTabThumbnailForNavigation(tab);
      }
      tab.committedPage=true;
      tab.url=url;
      syncDesktopViewport(tab,source);
      String liveTitle=safeTitle(source);
      if(liveTitle!=null&&!liveTitle.trim().isEmpty())tab.title=BrowserLibrary.title(liveTitle,url);
      library.remember("history",url,tab.title,200);
      persistOpenTabs();
      if(tab==selected&&foreground&&tabController!=null){
        tabController.schedulePageSettledCaptures(tab);
      }
    }
    if(tab==selected)updateChrome();
  }

  void routeChanged(boolean ready,String reason){
    publishHeartbeat(ready,reason,true);
    if(destroyed)return;
    boolean configChanged=runtime==null||runtime.lastRouteLossConfigChanged;
    boolean preserveTabs=!ready&&BrowserStabilityPolicy.shouldPreserveTabsOnRouteLoss(createdSurface,closingBrowser,tabController!=null&&tabController.hasLiveTabSurface(),configChanged);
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
    EnvironmentSpec.Identity owner=openedEnvironment;
    ChromiumRuntime active=runtime;
    STORAGE.execute(()->{
      if(destroyed||closingBrowser||!ChromiumRuntime.isOwner(active))return;
      try{
        ProfileChatPrefs prefs=ProfileChatPrefs.read(this,owner.slot);
        heartbeatMode="internal".equals(prefs.networkMode)?"内置网络":!prefs.proxy.isEmpty()?"应用代理":
            prefs.requireExternalVpn?"手机 VPN":"手机网络";
      }catch(RuntimeException unavailable){heartbeatMode="线路待核实";}
      if(!closingBrowser&&ChromiumRuntime.isOwner(active))
        ProfileCatalog.get(this).heartbeat(owner,ready,heartbeatMode,ready?"":reason,force);
    });
  }

  private void clearHeartbeat(){
    closingBrowser=true;
    if(openedEnvironment!=null&&runtime!=null&&ChromiumRuntime.isOwner(runtime))
      STORAGE.execute(()->ProfileCatalog.get(this).clearHeartbeat(openedEnvironment));
  }

  void newTab(String input){if(tabController!=null)tabController.newTab(input);}
  void switchTabBy(int delta){switchTabBy(delta,false);}
  void switchTabBy(int delta,boolean showHud){if(tabController!=null)tabController.switchTabBy(delta,showHud);}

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
      WindowInsetsController ctrl=w.getInsetsController();
      if(ctrl!=null){
        if(immersive){
          ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
          ctrl.hide(WindowInsets.Type.statusBars()|WindowInsets.Type.navigationBars());
        }else{
          ctrl.show(WindowInsets.Type.statusBars()|WindowInsets.Type.navigationBars());
        }
      }
    }catch(RuntimeException ignored){}
  }

  @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
    chrome.observe(event);
    return super.dispatchTouchEvent(event);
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
    int fontExtra=Math.round(Math.max(0f,cfg.fontScale-1f)*28f);
    int barH=dp(Math.max(36,BrowserOrientationPolicy.topBarHeightDp(wDp,hDp)-4)+fontExtra);
    expandedTopBarHeightPx=barH;
    if(topBar!=null){
      topBar.setMinimumHeight(barH);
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

  void persistOpenTabs(){if(tabController!=null)tabController.persistOpenTabs();}
  void select(Tab tab){if(tabController!=null)tabController.select(tab);}
  static Bitmap downscaleTabThumbnail(Bitmap raw){return BrowserTabController.downscaleTabThumbnail(raw);}
  void captureTabThumbnail(Tab tab,boolean force,Runnable onUpdated){
    if(tabController!=null)tabController.captureTabThumbnail(tab,force,onUpdated);
    else if(onUpdated!=null)onUpdated.run();
  }
  void showSelected(){if(tabController!=null)tabController.showSelected();}
  void enforceTabHotWindow(){enforceTabHotWindow(TabHibernationPolicy.MAX_HOT_TABS);}
  void enforceTabHotWindow(int maxHotTabs){if(tabController!=null)tabController.enforceTabHotWindow(maxHotTabs);}

  @Override public void onTrimMemory(int level){
    super.onTrimMemory(level);
    if(tabController!=null)tabController.onTrimMemory(level);
  }

  @Override public void onLowMemory(){
    super.onLowMemory();
    onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
  }

  void createSurface(Tab tab){if(surfaceBinder!=null)surfaceBinder.createSurface(tab);}

  void go(String input){
    try{
      String url=BrowserAddressPolicy.normalizeInput(input==null||input.trim().isEmpty()?BrowserPreferences.home(this):input);
      hideKeyboard();closeFind();setTopBarAutoHidden(false);
      Tab tab=selected;
      if(tab==null){newTab(url);return;}
      CefriumBrowser view=tab.web;
      if(!beginPageNavigation(tab,view))return;
      long navigation=tab.generation;
      if(!pageNavigationCurrent(tab,view,tab,navigation))return;
      boolean crossOrigin=!BrowserStabilityPolicy.sameOrigin(tab.url,url);
      if(crossOrigin){
        tab.committedPage=false;
        tab.title="";
        if(tabController!=null)tabController.invalidateTabThumbnailForNavigation(tab);
      }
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

  void setLoadingProgress(int target){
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

  private void showCurrentAddress(){showCurrentAddress(false);}

  private void showCurrentAddress(boolean forceRestyle){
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
    if(BrowserStabilityPolicy.shouldRestyleAddressBar(!display.contentEquals(address.getText()),forceRestyle)){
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
    STORAGE.execute(()->{
      String label=Profiles.display(this,Profiles.slot(this));
      fingerprintMain.post(()->{
        if(destroyed||isFinishing())return;
        cachedEnvironmentName=label;
        applyEnvironmentLabel();
      });
    });
  }
  private void applyEnvironmentLabel(){
    if(environmentName!=null&&!cachedEnvironmentName.contentEquals(environmentName.getText()))environmentName.setText(cachedEnvironmentName);
    syncEnvironmentIcon();
    if(environmentTouch!=null){
      environmentTouch.setContentDescription("当前环境："+cachedEnvironmentName+"，点按回到环境页，长按切换环境");
      environmentTouch.setTooltipText(cachedEnvironmentName+" · 点按回环境页 · 长按切换");
    }
  }

  void updateChrome(){
    if(selected==null)return;
    if(inspector!=null)inspector.refresh();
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
    chrome.sync();
    if(toolsPanel!=null)toolsPanel.navigationState(back,fwd,selected.loading);
  }

  void retire(Tab tab){if(tabController!=null)tabController.retire(tab);}
  void closeTab(Tab tab){if(tabController!=null)tabController.closeTab(tab);}
  int closeTabs(java.util.Collection<Tab> targets){return tabController!=null?tabController.closeTabs(targets):0;}
  void showTabs(){BrowserSheetsUi.showTabs(this);}
  void toolsSheet(){if(actionsUi!=null)actionsUi.toolsSheet();}

  private void savePreference(java.util.concurrent.Callable<Boolean> write){
    EnvironmentSpec.Identity id=openedEnvironment;
    STORAGE.execute(()->{
      try{if(ProfileCatalog.get(this).withIdentity(id,write::call))return;}
      catch(Exception ignored){}
      fingerprintMain.post(()->{if(!destroyed)message("偏好保存失败，请重试");});
    });
  }

  void togglePullToRefresh(){
    pullToRefreshEnabled=!pullToRefreshEnabled;
    boolean value=pullToRefreshEnabled;
    savePreference(()->BrowserPreferences.savePullToRefresh(this,value));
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
    savePreference(()->BrowserPreferences.saveOrientationMode(this,next));
    applyRequestedOrientation();
    showGestureHud("屏幕方向 · "+BrowserOrientationPolicy.label(next));
  }

  void exportPagePdf(){if(actionsUi!=null)actionsUi.exportPagePdf();}

  void showZoomSheet(){
    final Runnable[] created={null};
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
  void showBundleExport(){if(actionsUi!=null)actionsUi.showBundleExport();}
  void pinCurrentEnvironmentShortcut(){if(actionsUi!=null)actionsUi.pinCurrentEnvironmentShortcut();}

  void applyAdBlockSettings(boolean enabled,Set<String> whitelist){
    Set<String> safe=whitelist==null||whitelist.isEmpty()
        ?Collections.emptySet()
        :Collections.unmodifiableSet(new LinkedHashSet<>(whitelist));
    boolean changed=this.adBlockEnabled!=enabled||!this.adBlockWhitelist.equals(safe);
    this.adBlockEnabled=enabled;
    this.adBlockWhitelist=safe;
    savePreference(()->BrowserPreferences.saveAdBlock(this,enabled,safe));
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
      startActivity(new Intent(this,Profiles.activity(openedEnvironment.slot)).putExtra("openWindowAction",page).putExtra("openNetworkEditor","network".equals(page))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }catch(RuntimeException ignored){}
  }
  void action(ReferenceUi.Modal dialog,String title,Runnable run){ReferenceUi.menuAction(dialog,title,()->{dialog.dismiss();run.run();});}

  void linkMenu(String url){BrowserSheetsUi.showLinkMenu(this,url);}
  void showLibrary(String key,String title){BrowserSheetsUi.showLibrary(this,key,title);}
  static String providerVersion(){return CefriumEngine.providerVersion();}
  void engineInfo(){BrowserSheetsUi.showEngineInfo(this);}
  void sitePermissions(){BrowserSheetsUi.showSitePermissions(this);}
  void defaultBrowser(){if(actionsUi!=null)actionsUi.defaultBrowser();}
  void external(String url){BrowserSheetsUi.showExternalLinkConfirm(this,url);}
  void openAddressDialog(){setTopBarAutoHidden(false);if(actionsUi!=null)actionsUi.openAddressDialog();}
  void dismissAddressDialog(){if(actionsUi!=null)actionsUi.dismissAddressDialog();}
  void share(){if(actionsUi!=null)actionsUi.share();}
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
    if(surfaceBinder!=null)surfaceBinder.restoreWebSurfaceFocus();
  }
  @Override public void onWindowFocusChanged(boolean hasFocus){
    super.onWindowFocusChanged(hasFocus);
    if(hasFocus&&surfaceBinder!=null)surfaceBinder.restoreWebSurfaceFocus();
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
    topBarAutoHidden=false;
    chrome.setTopBarHidden(false);
    if(topBar!=null){topBar.animate().cancel();topBar.setAlpha(1f);topBar.setTranslationY(0f);}
    if(networkDivider!=null){networkDivider.animate().cancel();networkDivider.setAlpha(0.55f);}
    if(web()!=null&&!web().isClosed())try{web().exitFullscreen();}catch(RuntimeException ignored){}
    applyImmersiveSystemBars(false);
    applyRequestedOrientation();
    updateBrowserBar();
  }

  void openQrScanner(){if(actionsUi!=null)actionsUi.openQrScanner();}
  void handleQrScanResult(String raw){if(actionsUi!=null)actionsUi.handleQrScanResult(raw);}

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
    if(isFinishing())return;
    resumed=true;
    if(runtime==null){beginOpening();return;}
    long ticket=++resumeTicket;
    STORAGE.execute(()->{
      EnvironmentSpec.Identity id=environmentIdentity();
      boolean autoHide=BrowserPreferences.autoHideTopBar(this);
      fingerprintMain.post(()->{
        if(destroyed||isFinishing()||!resumed||resumeTicket!=ticket)return;
        if(!openedEnvironment.equals(id)){leaveBrowser();return;}
        autoHideTopBarEnabled=autoHide;
        resumeVerified();
      });
    });
  }

  private void resumeVerified(){
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    ProfileChatPrefs.invalidate(openedEnvironment.slot);
    if(tabController!=null)tabController.cancelBackgroundTrim();
    foreground=true;
    if(tabController!=null)tabController.runBackgroundMaintenance(getApplicationContext());
    revalidateFingerprintState();
    BrowserCookieUi.consumeStagedBundleCookies(this);
    runtime.refresh();
    if(pausedAtMono>0&&SystemClock.elapsedRealtime()-pausedAtMono>=15000L){
      runtime.probeAfterWake();
    }
    pausedAtMono=0;
    syncDarkMode();
    if(!autoHideTopBarEnabled)setTopBarAutoHidden(false);
    refreshEnvironmentLabel();
    CefriumBrowser activeView=web();
    if(selected!=null&&activeView!=null&&!activeView.isClosed()&&surfaceBinder!=null){
      surfaceBinder.resumeTabSurface(selected,activeView);
    }
    if(permissions!=null)permissions.resume();
    fingerprintMain.removeCallbacks(networkTick);
    networkTick.run();
    showRequestedDiagnostics();
  }

  @Override protected void onStop(){
    if(permissions!=null)permissions.stopped();
    if(files==null||!files.hasActiveDownload()){
      if(tabController!=null)tabController.scheduleBackgroundTrim();
    }
    super.onStop();
  }

  void saveCookies(){
    if(!createdSurface||runtime==null)return;
    CefriumProfile p=runtime.profile();
    if(p!=null)try{p.getCookieManager().flush(()->{});}catch(RuntimeException ignored){}
  }

  @Override protected void onPause(){
    resumed=false;++resumeTicket;++startTicket;launching=false;
    if(tabController!=null)for(Tab tab:tabs)tabController.cancelScheduledThumbCaptures(tab);
    pausedAtMono=SystemClock.elapsedRealtime();
    persistOpenTabs();
    if(runtime!=null&&!closingBrowser)publishHeartbeat(runtime.allowed(),runtime.status(),true);
    foreground=false;fingerprintMain.removeCallbacks(networkTick);invalidateFingerprintObservation();
    if(selected!=null)retireFingerprintBinding(selected);
    exitFullscreenMode();
    boolean choosingFile=files!=null&&files.pending!=null;
    CefriumBrowser activeView=web();
    if(!choosingFile&&selected!=null&&activeView!=null&&!activeView.isClosed()&&surfaceBinder!=null){
      surfaceBinder.pauseTabSurface(selected,activeView);
    }
    saveCookies();
    super.onPause();
  }

  @Override protected void onSaveInstanceState(Bundle state){
    if(runtime==null&&pendingState!=null){state.putAll(pendingState);super.onSaveInstanceState(state);return;}
    ArrayList<String> urls=new ArrayList<>();
    ArrayList<String> ids=new ArrayList<>();
    ArrayList<String> titles=new ArrayList<>();
    for(Tab tab:tabs){urls.add(tab.url);ids.add(tab.thumbId);titles.add(tab.title==null?"":tab.title);}
    state.putStringArrayList("browser.urls",urls);
    state.putStringArrayList("browser.tabIds",ids);
    state.putStringArrayList("browser.titles",titles);
    state.putInt("browser.selected",tabs.indexOf(selected));
    state.putBoolean("browser.inspector",inspector!=null&&inspector.open);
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

  void confirmCloseBrowser(){if(actionsUi!=null)actionsUi.confirmCloseBrowser();}

  private void navigateBack(){
    if(runtime==null){finish();return;}
    if(fullscreenMode){exitFullscreenMode();return;}
    if(actionsUi!=null&&actionsUi.isAddressDialogShowing()){dismissAddressDialog();return;}
    if(zoomDialog!=null){zoomDialog.run();return;}
    if(findBar!=null&&findBar.getVisibility()==View.VISIBLE){closeFind();return;}
    if(inspector!=null&&inspector.visible()){inspector.setOpen(false);return;}
    if(web()!=null&&!web().isClosed()&&web().canGoBack()){history(-1);return;}
    confirmCloseBrowser();
  }

  @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(runtime!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.isCtrlPressed()){
      switch(event.getKeyCode()){
        case KeyEvent.KEYCODE_L:focusAddress();return true;
        case KeyEvent.KEYCODE_T:newTab(BrowserPreferences.home(this));focusAddress();return true;
        case KeyEvent.KEYCODE_W:if(selected!=null)closeTab(selected);return true;
        case KeyEvent.KEYCODE_F:chrome.showFind();return true;
        case KeyEvent.KEYCODE_R:reloadOrStop();return true;
      }
    }
    return super.dispatchKeyEvent(event);
  }

  @Override protected void onDestroy(){
    clearHeartbeat();destroyed=true;
    if(tabController!=null)tabController.cancelBackgroundTrim();
    if(progressAnimator!=null){progressAnimator.cancel();progressAnimator=null;}
    if(topBar!=null)topBar.animate().cancel();
    if(networkDivider!=null)networkDivider.animate().cancel();
    if(progress!=null)progress.animate().cancel();
    if(noticePill!=null)noticePill.animate().cancel();
    if(notice!=null)notice.animate().cancel();
    if(gestureHud!=null)gestureHud.animate().cancel();
    if(startStage!=null)startStage.animate().cancel();
    if(untrackSession!=null){untrackSession.run();untrackSession=null;}
    dismissAddressDialog();
    if(zoomDialog!=null){try{zoomDialog.run();}catch(RuntimeException ignored){}zoomDialog=null;}
    if(toolsPanel!=null){try{toolsPanel.panel.dismiss();}catch(RuntimeException ignored){}toolsPanel=null;}
    if(networkUi!=null)networkUi.close();
    exitFullscreenMode();
    saveCookies();
    if(runtime!=null)runtime.close();
    // Retire all tabs BEFORE closing fp/jobs so pending fingerprint bindings drain cleanly without RejectedExecutionException.
    if(tabController!=null)tabController.retireAllTabs();
    if(fp!=null)fp.onDestroy();
    if(permissions!=null)permissions.close();
    if(files!=null)files.destroy();
    if(viewport!=null)viewport.clearPending();
    if(tabController!=null)tabController.shutdownWorker();
    fingerprintMain.removeCallbacksAndMessages(null);
    super.onDestroy();
  }
}
