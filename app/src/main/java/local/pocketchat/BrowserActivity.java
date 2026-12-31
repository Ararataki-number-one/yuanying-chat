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
public class BrowserActivity extends ThemedActivity implements BrowserPreferences.SnapshotOwner {
  @Override public Boolean openedRestoreTabs() {
    return Looper.myLooper() == Looper.getMainLooper() && openedEnvironment != null ? restoreTabsEnabled : null;
  }
  @Override public String openedHome() {
    return Looper.myLooper() == Looper.getMainLooper() && openedEnvironment != null ? homeUrl : null;
  }
  static final int MAX_TABS=8;
  private static final String OPEN_DIAGNOSTICS="chromiumDiagnostics";
  private static final String NETWORK_CHECK="network", FINGERPRINT_CHECK="fingerprint";
  EnvironmentSpec.Identity openedEnvironment;
  final ArrayList<Tab> tabs=new ArrayList<>();
  LinearLayout root,findBar,topBar,noticePill;FrameLayout content;LinearLayout startStage;TextView startStageReason;EditText findText;TextView environmentName,notice,findCount,gestureHud;ProgressBar noticeSpinner;View networkLine;Button address,home,windows,tools,menu;
  final BrowserChromeCompose chrome=new BrowserChromeCompose(this);
  private final BrowserChromeCoordinator toolbar = new BrowserChromeCoordinator(this);
  private final BrowserFeedbackController feedback = new BrowserFeedbackController(this);
  private final BrowserMenuController menus = new BrowserMenuController(this);
  BrowserToolbarUi.EnvironmentButton environmentTouch;ChromiumNetworkUi networkUi;BrowserToolsUi toolsPanel;
  BrowserInspector inspector;
  BrowserToolbarUi.NavigationBar browserBar;View identityHeader,networkBand,networkDivider;boolean keyboardVisible,fullscreenMode,routeReady;
  String orientationMode=BrowserOrientationPolicy.MODE_AUTO;
  boolean pullToRefreshEnabled=true;
  boolean autoHideTopBarEnabled=true;
  LinearLayout congestionBar;TextView congestionText;Button congestionSwitchBtn;
  BrowserViewportController viewport;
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
  final BrowserEpoch.Once<String> scan = new BrowserEpoch.Once<>();
  BrowserCookieUi.ImportWait cookieWait;
  String homeUrl = BrowserAddressPolicy.home();
  boolean restoreTabsEnabled = true;
  private volatile String heartbeatMode = "线路待核实";
  private volatile boolean closingBrowser;
  private boolean routeSuspendedShowing;
  private Runnable untrackSession;
  int lastProgressValue=-1;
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
    final BrowserEpoch.Download pendingDownload=new BrowserEpoch.Download();
    boolean committedPage,restoringNavigation,desktopMetricsApplied,googleAuthCompatActive,rendererUnresponsive,surfaceResumed,scrollListenerAttached;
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
        ProfileChatPrefs.invalidate(profileSlot());
        EnvironmentSpec.Identity identity=environmentIdentity();
        if(identity==null)throw new java.io.IOException();
        BrowserLibrary store=new BrowserLibrary(this);
        store.primeForOpening();
        boolean block=BrowserPreferences.adBlockEnabled(this);
        Set<String> allow=BrowserPreferences.adBlockWhitelist(this);
        String orientation=BrowserPreferences.orientationMode(this);
        boolean pull=BrowserPreferences.pullToRefresh(this),hide=BrowserPreferences.autoHideTopBar(this);
        float zoom=BrowserPreferences.pageZoom(this);
        boolean restore=BrowserPreferences.restoreTabs(this);
        String homePage=BrowserPreferences.home(this);
        String label=Profiles.display(this,identity.slot);
        String initial=intentAddress(opening);
        BrowserLibrary.SavedTabs saved=initial==null&&restore
            ?store.restoreTabs(identity):null;
        ChromiumRuntime.Startup startup=new ChromiumRuntime.Startup(this);
        if(!identity.equals(environmentIdentity()))throw new java.io.IOException();
        fingerprintMain.post(()->{
          if(ticket!=startTicket||destroyed||isFinishing()||!resumed||getIntent()!=opening)return;
          launching=false;
          openedEnvironment=identity;
          if(!acceptsOpening(opening)){finish();return;}
          library=store;adBlockEnabled=block;adBlockWhitelist=allow;orientationMode=orientation;
          pullToRefreshEnabled=pull;autoHideTopBarEnabled=hide;homeUrl=homePage;toolbar.setEnvironmentName(label);
          restoreTabsEnabled=restore;
          completeOpening(pendingState,saved,initial,zoom,startup);
          pendingState=null;
          resumeVerified(true);
        });
      }catch(Exception failed){
        fingerprintMain.post(()->{if(!destroyed&&ticket==startTicket)finish();});
      }
    });
  }

  private void completeOpening(Bundle state,BrowserLibrary.SavedTabs saved,String initial,float zoom,
      ChromiumRuntime.Startup startup){
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
    untrackSession=CefriumEngine.trackSession(openedEnvironment,this::closeForEnvironmentSwitch);
    fp=new BrowserFingerprintController(this);
    surfaceBinder=new BrowserSurfaceBinder(this);
    tabController=new BrowserTabController(this);
    actionsUi=new BrowserActionsUi(this);
    applyRequestedOrientation();
    viewport=new BrowserViewportController(this,fingerprintMain,zoom);
    buildUi();
    if(state!=null&&state.getBoolean("browser.inspector"))inspector.setOpen(true);
    runtime=new ChromiumRuntime(this,this::routeChanged,startup);
    runtime.identity=openedEnvironment;
    files=new BrowserFiles(this,this::message,runtime);
    files.setDownloadLifecycle(new BrowserDownloadBridge(this));
    permissions=new BrowserPermissions(this,this::web,this::message);
    loadFingerprintState();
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
    String scanned=scan.take(openedEnvironment.environmentId,openedEnvironment.generation);
    if(scanned!=null)actionsUi.handleQrScanResult(scanned);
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

  void buildUi(){ toolbar.buildUi(); }

  void onHomePreferenceChanged(){
    if(destroyed||isFinishing())return;
    STORAGE.execute(()->{
      String nextHome=BrowserPreferences.home(this);
      fingerprintMain.post(()->{
        if(!destroyed&&!isFinishing())applyHome(nextHome);
      });
    });
  }

  private void applyHome(String nextHome){
    homeUrl=nextHome;
    if(selected!=null&&!selected.committedPage&&!routeReady){
      selected.url=nextHome;
      updateChrome();
    }
  }

  void syncDesktopViewport(Tab tab,CefriumBrowser view){viewport.syncDesktopViewport(tab,view);}
  void syncDesktopViewport(Tab tab,CefriumBrowser view,boolean documentCommitted){viewport.syncDesktopViewport(tab,view,documentCommitted);}
  void syncGoogleAuthCompat(Tab tab,CefriumBrowser view,String url){if(surfaceBinder!=null)surfaceBinder.syncGoogleAuthCompat(tab,view,url);}

  void applyBrowserSettings(String homePage,boolean restore,boolean autoHide){
    applyHome(homePage);
    restoreTabsEnabled=restore;
    autoHideTopBarEnabled=autoHide;
    if(!autoHideTopBarEnabled)setTopBarAutoHidden(false);
  }

  boolean isRouteSuspendedShowing(){return routeSuspendedShowing;}
  boolean isTopBarAutoHidden(){return toolbar.isTopBarAutoHidden();}

  void setTopBarAutoHidden(boolean hidden){ toolbar.setTopBarAutoHidden(hidden); }

  void updateBrowserBar(){ toolbar.updateBrowserBar(); }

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

  Tab findTab(CefriumBrowser source){return tabController==null?null:tabController.findTab(source);}

  void showEnvironments(){
    if(destroyed||isFinishing())return;
    try{startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
    catch(RuntimeException ignored){}
  }
  CefriumBrowser web(){return selected==null?null:selected.web;}
  String activeUserAgent(){return selected!=null&&selected.fingerprint!=null?selected.fingerprint.userAgent:"";}
  static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}
  static String safeTitle(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getTitle();}catch(RuntimeException ignored){return null;}}
  void syncDarkMode(){ toolbar.syncDarkMode(); }

  boolean live(Tab tab,CefriumBrowser source){return !destroyed&&tabs.contains(tab)&&tab.web==source&&source!=null&&!source.isClosed();}
  void message(String text){ feedback.message(text); }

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
    tab.pendingDownload.cancel();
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
      tab.pendingDownload.cancel();tab.committedPage=true;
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
      toolbar.syncStartStage(ready,reason);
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

  void showGestureHud(String text,int direction){ feedback.showGestureHud(text,direction); }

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

  void applyResponsiveChrome(){ toolbar.applyResponsiveChrome(); }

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
    if(tabController!=null)tabController.onTrimMemory(BrowserStabilityPolicy.effectiveTrim(level,foreground));
  }

  @Override public void onLowMemory(){
    super.onLowMemory();
    onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
  }

  void createSurface(Tab tab){if(surfaceBinder!=null)surfaceBinder.createSurface(tab);}

  void go(String input){
    try{
      String url=BrowserAddressPolicy.normalizeInput(input==null||input.trim().isEmpty()?homeUrl:input);
      hideKeyboard();closeFind();setTopBarAutoHidden(false);
      Tab tab=selected;
      if(tab==null){newTab(url);return;}
      CefriumBrowser view=tab.web;
      // An Activity result may arrive before Chromium's asynchronous route and surface.
      // Preserve the target on this tab until startSurface admits it through the usual gates.
      if(view==null){
        tab.url=url;tab.savedNavigation=null;tab.fingerprintNavigation=url;
        tab.title="";tab.committedPage=false;
        if(tabController!=null)tabController.invalidateTabThumbnailForNavigation(tab);
        showSelected();
        updateChrome();
        return;
      }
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
      if(fingerprintTraffic(tab,view)){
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

  void setLoadingProgress(int target){ feedback.setLoadingProgress(target); }

  void refreshEnvironmentLabel(){
    STORAGE.execute(()->{
      String label=Profiles.display(this,Profiles.slot(this));
      fingerprintMain.post(()->{
        if(destroyed||isFinishing())return;
        toolbar.setEnvironmentName(label);
        toolbar.applyEnvironmentLabel();
      });
    });
  }
  void updateChrome(){ toolbar.updateChrome(); }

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

  void showZoomSheet(){ menus.showZoomSheet(); }
  String currentAdBlockMenuLabel(){return menus.currentAdBlockMenuLabel();}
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
    toolbar.resetAutoHide();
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
      if(result==RESULT_OK&&data!=null){
        String raw=data.getStringExtra(QrScanActivity.EXTRA_RESULT);
        if(actionsUi!=null)handleQrScanResult(raw);
        else if(pendingState!=null)scan.set(pendingState.getString(EnvironmentOverviewUi.ID),
            pendingState.getInt(EnvironmentOverviewUi.GENERATION,-1),raw);
      }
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
    ChromiumRuntime.Route retained=runtime.route;
    STORAGE.execute(()->{
      ProfileChatPrefs.invalidate(profileSlot());
      EnvironmentSpec.Identity id=environmentIdentity();
      boolean configured=retained==null||retained.configured();
      boolean autoHide=BrowserPreferences.autoHideTopBar(this);
      boolean restore=BrowserPreferences.restoreTabs(this);
      String homePage=BrowserPreferences.home(this);
      fingerprintMain.post(()->{
        if(destroyed||isFinishing()||!resumed||resumeTicket!=ticket)return;
        if(!openedEnvironment.equals(id)){leaveBrowser();return;}
        if(!configured&&runtime.route==retained)runtime.changedRoute(true);
        autoHideTopBarEnabled=autoHide;restoreTabsEnabled=restore;homeUrl=homePage;
        resumeVerified(false);
      });
    });
  }

  private void resumeVerified(boolean opening){
    CefriumEngine.enforceSingleActiveSlot(openedEnvironment.slot);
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
    if(!opening)refreshEnvironmentLabel();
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
    if(menus.dismissZoom())return;
    if(findBar!=null&&findBar.getVisibility()==View.VISIBLE){closeFind();return;}
    if(inspector!=null&&inspector.visible()){inspector.setOpen(false);return;}
    if(web()!=null&&!web().isClosed()&&web().canGoBack()){history(-1);return;}
    confirmCloseBrowser();
  }

  @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(runtime!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.isCtrlPressed()){
      switch(event.getKeyCode()){
        case KeyEvent.KEYCODE_L:focusAddress();return true;
        case KeyEvent.KEYCODE_T:newTab(homeUrl);focusAddress();return true;
        case KeyEvent.KEYCODE_W:if(selected!=null)closeTab(selected);return true;
        case KeyEvent.KEYCODE_F:chrome.showFind();return true;
        case KeyEvent.KEYCODE_R:reloadOrStop();return true;
      }
    }
    return super.dispatchKeyEvent(event);
  }

  @Override protected void onDestroy(){
    clearHeartbeat();destroyed=true;
    BrowserCookieUi.detach(this);
    if(tabController!=null)tabController.cancelBackgroundTrim();
    feedback.cancelProgress();
    if(topBar!=null)topBar.animate().cancel();
    if(networkDivider!=null)networkDivider.animate().cancel();
    if(progress!=null)progress.animate().cancel();
    if(noticePill!=null)noticePill.animate().cancel();
    if(notice!=null)notice.animate().cancel();
    if(gestureHud!=null)gestureHud.animate().cancel();
    if(startStage!=null)startStage.animate().cancel();
    if(untrackSession!=null){untrackSession.run();untrackSession=null;}
    dismissAddressDialog();
    menus.destroy();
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
