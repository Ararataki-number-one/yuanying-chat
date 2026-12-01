package local.pocketchat;

import android.app.*;
import android.content.*;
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
  LinearLayout root,findBar;FrameLayout content;EditText findText;TextView environmentName,notice,findCount;View networkLine;Button address,home,windows,tools,menu;
  BrowserToolbarUi.EnvironmentButton environmentTouch;ChromiumNetworkUi networkUi;BrowserToolsUi toolsPanel;
  BrowserToolbarUi.NavigationBar browserBar;View identityHeader,networkBand;boolean keyboardVisible,fullscreenMode;
  private AlertDialog addressDialog;private EditText addressEditor;
  private ReferenceUi.Modal zoomDialog;private float pageZoom=BrowserPreferences.ZOOM_DEFAULT;
  String lastFindQuery="";boolean findAutoFocused;
  ProgressBar progress;ChromiumRuntime runtime;BrowserFiles files;BrowserLibrary library;BrowserPermissions permissions;
  final Handler fingerprintMain=new Handler(Looper.getMainLooper());
  private long lastHeartbeat=-60000;
  private long pausedAtMono;
  private boolean closingBrowser;
  private Runnable untrackSession;
  private Runnable pendingViewportResize;
  private Runnable pendingInputScroll;
  private boolean imeAnimating;
  private long lastDesktopResizeMono;
  private static final String SCROLL_FOCUSED_INPUT_JS=
      "(function(){var e=document.activeElement;if(!e||e===document.body||e===document.documentElement)return;"
      +"var t=(e.tagName||'').toUpperCase();"
      +"if(t==='INPUT'||t==='TEXTAREA'||e.isContentEditable){"
      +"var r=e.getBoundingClientRect();"
      +"var vh=(window.visualViewport&&window.visualViewport.height)||window.innerHeight;"
      +"if(r.bottom>vh-8||r.top<0){try{e.scrollIntoView({block:'center',inline:'nearest'});}catch(_){}}}})();";
  final Runnable networkTick=new Runnable(){public void run(){
    if(!foreground||destroyed)return;
    if(networkUi!=null)networkUi.update();
    if(runtime!=null&&SystemClock.elapsedRealtime()-lastHeartbeat>=25000)publishHeartbeat(runtime.allowed(),runtime.status(),false);
    fingerprintMain.postDelayed(this,1000);
  }};
  ChromiumFingerprintJobs fingerprintJobs;
  final String fingerprintRuntimeEpoch=UUID.randomUUID().toString();
  volatile ChromiumFingerprintStore.State fingerprintState;
  ChromiumFingerprintSpec fingerprintSpec;String fingerprintScript,fingerprintError="",fingerprintProvider="";
  JSONObject fingerprintReceipt=new JSONObject();
  volatile boolean fingerprintLoading,fingerprintSaving,fingerprintStateReady;
  boolean fingerprintObserving,fingerprintOpenAfterLoad;long fingerprintLoadGeneration,fingerprintSurfaceGeneration,fingerprintObservationGeneration;
  Runnable fingerprintObservationTimeout;
  FingerprintFileChoice fingerprintFileChoice;Intent fingerprintFileResult;int fingerprintFileRequest;
  Tab selected;volatile boolean foreground,destroyed;boolean createdSurface;

  static final class Tab {
    volatile CefriumBrowser web;ChromiumRouteLease.Handle routeLease;byte[] savedNavigation;
    String url,title="",lastDesktopOrigin="";boolean loading,desktop,failed,canGoBack,canGoForward;long generation;
    int lastDesktopW,lastDesktopH;
    Tab openerTab;
    boolean committedPage,closeAfterDownload,restoringNavigation;
    volatile ChromiumFingerprintRuntime.Prepared fingerprint;
    volatile ChromiumFingerprintStore.State fingerprintPolicy;
    volatile ChromiumFingerprintStore.Binding fingerprintBinding;
    volatile boolean fingerprintReady;
    boolean fingerprintValidating,fingerprintStarted,fingerprintBindingPending,fingerprintBindingReady;
    long surfaceGeneration;String fingerprintProviderPackage="",fingerprintProviderVersion="",fingerprintError="",fingerprintNavigation;
    Tab(String url){this.url=url;}
  }

  static final class FingerprintFileChoice {
    final BrowserFiles.Pending pending;final Tab tab;final CefriumBrowser view;final ChromiumFingerprintStore.State policy;
    final long surface,navigation;final String url,providerPackage,providerVersion;
    FingerprintFileChoice(BrowserFiles.Pending pending,Tab tab){
      this.pending=pending;this.tab=tab;view=tab.web;policy=tab.fingerprintPolicy;surface=tab.surfaceGeneration;
      navigation=tab.generation;url=pending.url;providerPackage=tab.fingerprintProviderPackage;providerVersion=tab.fingerprintProviderVersion;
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
    fingerprintJobs=createFingerprintJobs();
    library=new BrowserLibrary(this);
    pageZoom=BrowserPreferences.pageZoom(this);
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
    root=DesignUi.column(this);root.setBackgroundColor(ReferenceUi.CHAT_BG);root.setClipChildren(false);root.setClipToPadding(false);
    address=DesignUi.button(this,"网址或搜索",false,this::openAddressDialog);
    address.setAllCaps(false);
    BrowserToolbarUi.address(address);
    GlassMotion.press(address,false);
    LinearLayout topHeader=DesignUi.column(this);topHeader.setClipChildren(false);topHeader.setClipToPadding(false);
    LinearLayout topBar=DesignUi.row(this);topBar.setPadding(dp(12),dp(3),dp(12),dp(5));topBar.setMinimumHeight(dp(46));topBar.setClipChildren(false);topBar.setClipToPadding(false);
    environmentName=ReferenceUi.text(this,Profiles.display(this,Profiles.slot(this)),14,DesignUi.GLASS_INK,true);ReferenceUi.readable(environmentName);ReferenceUi.single(environmentName);
    environmentName.setMinWidth(dp(84));environmentName.setMaxWidth(dp(164));environmentName.setMinHeight(dp(36));environmentName.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);environmentName.setPadding(dp(13),dp(5),dp(13),dp(5));
    Ui.Icon environmentIcon=new Ui.Icon("globe",DesignUi.GLASS_MUTED);environmentIcon.setBounds(0,0,dp(16),dp(16));environmentName.setCompoundDrawables(environmentIcon,null,null,null);environmentName.setCompoundDrawablePadding(dp(7));
    environmentName.setBackground(DesignUi.glass(this,18));GlassMotion.press(environmentName,false);
    environmentTouch=new BrowserToolbarUi.EnvironmentButton(this,environmentName,()->EnvironmentSwitcherUi.show(this));
    environmentTouch.setContentDescription("当前环境："+environmentName.getText()+"，点按切换环境");
    topBar.addView(environmentTouch,new LinearLayout.LayoutParams(-2,-2));
    networkUi=new ChromiumNetworkUi(this);networkLine=networkUi.row;
    LinearLayout.LayoutParams netLp=new LinearLayout.LayoutParams(0,dp(40),1);netLp.setMarginStart(dp(8));
    topBar.addView(networkLine,netLp);
    topHeader.addView(topBar,new LinearLayout.LayoutParams(-1,dp(46)));
    View networkDivider=new View(this);networkDivider.setBackgroundColor(ReferenceUi.LINE);networkDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    topHeader.addView(networkDivider,new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)/2)));
    identityHeader=topHeader;networkBand=null;root.addView(topHeader,new LinearLayout.LayoutParams(-1,-2));
    notice=ReferenceUi.text(this,"正在准备独立 Chromium 引擎与网络…",13,ReferenceUi.TEXT,false);notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);notice.setPadding(dp(12),dp(6),dp(12),dp(6));notice.setOnClickListener(v->{if(selected!=null)selected.fingerprintError="";loadFingerprintState();if(runtime!=null)runtime.refresh(true);});root.addView(notice);
    findBar=DesignUi.row(this);findBar.setPadding(dp(8),dp(4),dp(8),dp(4));findText=new EditText(this);findText.setSingleLine(true);findText.setTextSize(15);findText.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)findText.setFallbackLineSpacing(true);findText.setMinimumHeight(dp(48));findText.setPadding(dp(10),dp(10),dp(10),dp(10));findText.setHint("在网页中查找");findText.setContentDescription("页内查找文字");findText.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    findText.setOnEditorActionListener((view,action,event)->{if(action==EditorInfo.IME_ACTION_SEARCH||action==EditorInfo.IME_ACTION_DONE||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,true,false,true);}return true;}return false;});
    findBar.addView(findText,new LinearLayout.LayoutParams(0,-2,1));
    findCount=ReferenceUi.text(this,"",12,ReferenceUi.MUTED,false);findBar.addView(findCount);
    findBar.addView(BrowserToolbarUi.action(this,"back","上一个匹配",()->{String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,false,false,true);}}),new LinearLayout.LayoutParams(dp(48),dp(48)));
    findBar.addView(BrowserToolbarUi.action(this,"chevron-right","下一个匹配",()->{String q=findText.getText().toString();if(web()!=null&&!web().isClosed()&&!q.isEmpty()){findAutoFocused=true;web().find(q,true,false,true);}}),new LinearLayout.LayoutParams(dp(48),dp(48)));
    findBar.addView(BrowserToolbarUi.action(this,"close","关闭页内查找",this::closeFind),new LinearLayout.LayoutParams(dp(48),dp(48)));findBar.setVisibility(View.GONE);root.addView(findBar);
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
    stage.addView(content,new FrameLayout.LayoutParams(-1,-1));
    progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setVisibility(View.GONE);
    stage.addView(progress,new FrameLayout.LayoutParams(-1,dp(2),Gravity.TOP));
    root.addView(stage,new LinearLayout.LayoutParams(-1,0,1));
    content.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
      int w=r-l,h=b-t;
      if(w<=0||h<=0||destroyed||selected==null)return;
      Tab tab=selected;
      CefriumBrowser cur=tab.web;
      if(cur==null||cur.isClosed())return;
      if(w==tab.lastDesktopW&&h==tab.lastDesktopH)return;
      boolean heightShrunk=tab.lastDesktopH>0&&h<tab.lastDesktopH-dp(80);
      tab.lastDesktopW=w;tab.lastDesktopH=h;
      scheduleViewportResize(tab,cur,w,h,keyboardVisible||heightShrunk);
    });
    home=BrowserToolbarUi.action(this,"home","打开当前环境主页",()->go(BrowserPreferences.home(this)));
    windows=BrowserToolbarUi.action(this,"window","网页窗口",this::showTabs);
    tools=BrowserToolbarUi.action(this,"grid","网页工具",this::toolsSheet);
    menu=BrowserToolbarUi.action(this,"more","浏览器菜单",this::menu);
    browserBar=new BrowserToolbarUi.NavigationBar(this,address,home,windows,tools,menu);root.addView(browserBar,new LinearLayout.LayoutParams(-1,-2));
    root.setFocusableInTouchMode(true);root.requestFocus();
    setContentView(root);ReferenceUi.insets(this,root,visible->{
      boolean opened=visible&&!keyboardVisible;
      keyboardVisible=visible;
      updateBrowserBar();
      if(opened&&!imeAnimating&&selected!=null&&selected.web!=null&&!selected.web.isClosed()){
        final Tab tab=selected;final CefriumBrowser cur=tab.web;
        scheduleInputScrollNudge(tab,cur,80);
        fingerprintMain.postDelayed(()->{
          if(!destroyed&&selected==tab&&live(tab,cur)&&keyboardVisible&&!imeAnimating){
            syncCurrentViewportAfterIme(tab,cur,true);
          }
        },260);
      }
    },new ReferenceUi.ImeAnimationListener(){
      @Override public void onImeAnimationStart(){
        imeAnimating=true;
      }
      @Override public void onImeAnimationEnd(boolean visible){
        imeAnimating=false;
        keyboardVisible=visible;
        updateBrowserBar();
        if(!destroyed&&selected!=null&&selected.web!=null&&!selected.web.isClosed()){
          final Tab tab=selected;final CefriumBrowser cur=tab.web;
          syncCurrentViewportAfterIme(tab,cur,visible);
          if(visible)scheduleInputScrollNudge(tab,cur,120);
        }
      }
    });
  }

  private void syncCurrentViewportAfterIme(Tab tab,CefriumBrowser cur,boolean scrollInput){
    int cw=content!=null?content.getWidth():0,ch=content!=null?content.getHeight():0;
    if(cw>0&&ch>0&&(cw!=tab.lastDesktopW||ch!=tab.lastDesktopH)){
      tab.lastDesktopW=cw;tab.lastDesktopH=ch;
      scheduleViewportResize(tab,cur,cw,ch,scrollInput,true);
    }else if(scrollInput){
      scrollFocusedInputIntoView(cur);
    }
  }

  private void scheduleInputScrollNudge(Tab tab,CefriumBrowser cur,long delayMs){
    if(pendingInputScroll!=null)fingerprintMain.removeCallbacks(pendingInputScroll);
    pendingInputScroll=()->{
      pendingInputScroll=null;
      if(!destroyed&&selected==tab&&live(tab,cur)&&keyboardVisible){
        scrollFocusedInputIntoView(cur);
      }
    };
    fingerprintMain.postDelayed(pendingInputScroll,delayMs);
  }

  private void scheduleViewportResize(Tab tab,CefriumBrowser cur,int pxW,int pxH,boolean scrollInput){
    scheduleViewportResize(tab,cur,pxW,pxH,scrollInput,false);
  }

  private void scheduleViewportResize(Tab tab,CefriumBrowser cur,int pxW,int pxH,boolean scrollInput,boolean immediate){
    if(pendingViewportResize!=null)fingerprintMain.removeCallbacks(pendingViewportResize);
    pendingViewportResize=()->{
      pendingViewportResize=null;
      if(destroyed||selected!=tab||!live(tab,cur))return;
      float density=getResources().getDisplayMetrics().density;
      if(density<=0f)density=1f;
      if(tab.desktop){
        lastDesktopResizeMono=SystemClock.elapsedRealtime();
        ChromiumFingerprintRuntime.updateDesktopViewport(cur,pxW/density,pxH/density,density,pageZoom,()->{
          if(scrollInput&&!imeAnimating&&!destroyed&&selected==tab&&live(tab,cur)){
            scheduleInputScrollNudge(tab,cur,40);
          }
        });
      }else if(scrollInput&&!imeAnimating){
        scheduleInputScrollNudge(tab,cur,40);
      }
    };
    if(!immediate&&imeAnimating&&tab.desktop){
      long elapsed=SystemClock.elapsedRealtime()-lastDesktopResizeMono;
      long delay=elapsed>=48L?0L:(48L-elapsed);
      if(delay>0L){fingerprintMain.postDelayed(pendingViewportResize,delay);return;}
    }
    fingerprintMain.post(pendingViewportResize);
  }

  private void scrollFocusedInputIntoView(CefriumBrowser view){
    if(destroyed||view==null||view.isClosed())return;
    try{view.evaluateJavaScriptInFocusedFrame(SCROLL_FOCUSED_INPUT_JS);}catch(RuntimeException ignored){}
  }

  private void syncDesktopViewport(Tab tab,CefriumBrowser view){
    if(destroyed||tab==null||view==null||view.isClosed())return;
    if(!tab.desktop){
      if(Math.abs(pageZoom-1.0f)>0.001f)ChromiumFingerprintRuntime.applyZoom(view,pageZoom);
      return;
    }
    int w=content!=null&&content.getWidth()>0?content.getWidth():getResources().getDisplayMetrics().widthPixels;
    int h=content!=null&&content.getHeight()>0?content.getHeight():(int)(getResources().getDisplayMetrics().heightPixels*0.80f);
    String origin="";
    try{Uri u=tab.url==null?null:Uri.parse(tab.url);if(u!=null&&u.getHost()!=null)origin=u.getScheme()+"://"+u.getHost();}catch(RuntimeException ignored){}
    boolean originChanged=!origin.isEmpty()&&!origin.equals(tab.lastDesktopOrigin);
    if(w!=tab.lastDesktopW||h!=tab.lastDesktopH||originChanged){
      tab.lastDesktopW=w;tab.lastDesktopH=h;
      if(!origin.isEmpty())tab.lastDesktopOrigin=origin;
      float density=getResources().getDisplayMetrics().density;
      if(density<=0f)density=1f;
      ChromiumFingerprintRuntime.updateDesktopViewport(view,w/density,h/density,density,pageZoom,null);
    }else if(Math.abs(pageZoom-1.0f)>0.001f){
      ChromiumFingerprintRuntime.applyZoom(view,pageZoom);
    }
  }

  void updateBrowserBar(){
    if(fullscreenMode){
      if(identityHeader!=null)identityHeader.setVisibility(View.GONE);
      if(networkBand!=null)networkBand.setVisibility(View.GONE);
      if(browserBar!=null)browserBar.setVisibility(View.GONE);
      if(notice!=null)notice.setVisibility(View.GONE);
      if(findBar!=null)findBar.setVisibility(View.GONE);
      if(progress!=null)progress.setVisibility(View.GONE);
      return;
    }
    if(identityHeader!=null)identityHeader.setVisibility(View.VISIBLE);
    if(networkBand!=null)networkBand.setVisibility(View.VISIBLE);
    if(notice!=null)notice.setVisibility(notice.getText().length()>0?View.VISIBLE:View.GONE);
    if(progress!=null)progress.setVisibility(selected!=null&&selected.loading?View.VISIBLE:View.GONE);
    if(browserBar!=null){int visible=keyboardVisible?View.GONE:View.VISIBLE;if(browserBar.getVisibility()!=visible)browserBar.setVisibility(visible);}
  }

  void applyDesktopPresentation(CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply){
    applyDesktopPresentation(view,desktop,resetZoom,forceReapply,null);
  }

  void applyDesktopPresentation(CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply,Runnable onReady){
    float density=getResources().getDisplayMetrics().density;
    if(density<=0f)density=1f;
    View container=view!=null&&!view.isClosed()?view.getSurfaceContainer():null;
    int pxW=container!=null&&container.getWidth()>0?container.getWidth():(content!=null&&content.getWidth()>0?content.getWidth():getResources().getDisplayMetrics().widthPixels);
    int pxH=container!=null&&container.getHeight()>0?container.getHeight():(content!=null&&content.getHeight()>0?content.getHeight():(int)(getResources().getDisplayMetrics().heightPixels*0.80f));
    ChromiumFingerprintRuntime.applyDesktopPresentation(view,desktop,pxW/density,pxH/density,density,pageZoom,resetZoom,forceReapply,onReady);
  }

  int zoomPercent(){return Math.round(BrowserPreferences.clampZoom(pageZoom)*100f);}

  void setPageZoom(float next){
    float clamped=BrowserPreferences.clampZoom(next);
    pageZoom=clamped;
    BrowserPreferences.savePageZoom(this,clamped);
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()){
        ChromiumFingerprintRuntime.applyZoom(view,clamped);
      }
    }
  }

  private Tab findTab(CefriumBrowser source){
    if(source==null)return null;
    for(Tab tab:tabs)if(tab.web==source)return tab;
    return null;
  }

  void showEnvironments(){startActivity(new Intent(this,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
  CefriumBrowser web(){return selected==null?null:selected.web;}
  String activeUserAgent(){return selected!=null&&selected.fingerprint!=null?selected.fingerprint.userAgent:"";}
  private static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}
  private static String safeTitle(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getTitle();}catch(RuntimeException ignored){return null;}}
  void syncDarkMode(){
    if(destroyed)return;
    boolean dark=AppAppearance.dark();
    if(root!=null)root.setBackgroundColor(ReferenceUi.CHAT_BG);
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()){
        try{view.setDarkMode(dark);view.setBackgroundColor(ReferenceUi.CHAT_BG);}catch(RuntimeException ignored){}
      }
    }
  }
  boolean live(Tab tab,CefriumBrowser source){return !destroyed&&tabs.contains(tab)&&tab.web==source&&source!=null&&!source.isClosed();}
  void message(String text){if(destroyed)return;notice.setText(text==null?"":text);notice.setVisibility(!fullscreenMode&&text!=null&&!text.isEmpty()?View.VISIBLE:View.GONE);}
  static boolean sameFingerprintPolicy(ChromiumFingerprintStore.State first,ChromiumFingerprintStore.State second){return ChromiumFingerprintJobs.samePolicy(first,second);}
  String fingerprintProviderKey(){return CefriumEngine.providerKey();}
  boolean fingerprintProviderMatches(Tab tab){return tab!=null&&CefriumEngine.PROVIDER_PACKAGE.equals(tab.fingerprintProviderPackage)&&CefriumEngine.chromiumVersion().equals(tab.fingerprintProviderVersion);}
  boolean fingerprintTraffic(Tab tab,CefriumBrowser view){return fingerprintTrafficIo(tab,view)&&!view.isClosed();}
  /** Thread-safe check callable from Chromium's IO thread (never touches main-thread-only CefriumBrowser methods). */
  boolean fingerprintTrafficIo(Tab tab,CefriumBrowser view){return !destroyed&&fingerprintStateReady&&!fingerprintLoading&&!fingerprintSaving&&tab!=null&&view!=null&&tab.web==view&&tab.fingerprintReady&&tab.fingerprint!=null&&fingerprintState!=null&&tab.fingerprintPolicy==fingerprintState&&runtime!=null&&runtime.allowed();}

  boolean fingerprintBindingCurrent(Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State state,ChromiumFingerprintStore.Binding binding){
    return tab!=null&&foreground&&selected==tab&&live(tab,view)
        &&!fingerprintLoading&&!fingerprintSaving&&fingerprintStateReady
        &&fingerprintState==state&&tab.fingerprintPolicy==state&&tab.fingerprint!=null
        &&binding!=null&&tab.fingerprintBinding==binding
        &&binding.providerPackage.equals(tab.fingerprintProviderPackage)
        &&binding.providerVersion.equals(tab.fingerprintProviderVersion)
        &&binding.runtimeEpoch.equals(fingerprintRuntimeEpoch)
        &&binding.surfaceGeneration==tab.surfaceGeneration
        &&binding.navigationGeneration==tab.generation&&fingerprintProviderMatches(tab);
  }

  boolean fingerprintCurrent(Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State state,ChromiumFingerprintStore.Binding binding){
    return fingerprintBindingCurrent(tab,view,state,binding)&&tab.fingerprintReady;
  }

  void syncFingerprintTraffic(){
    for(Tab tab:new ArrayList<>(tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!fingerprintTraffic(tab,view)){
        try{if(!view.isClosed())view.stopLoading();}catch(RuntimeException ignored){}
      }
    }
  }

  String fingerprintProblem(Exception error){String value=error.getMessage();return value==null||value.trim().isEmpty()?"配置或内核能力未确认":value.replace('\n',' ').replace('\r',' ').substring(0,Math.min(220,value.length()));}

  void loadFingerprintState(){
    if(destroyed||fingerprintLoading||fingerprintSaving)return;
    fingerprintLoading=true;fingerprintStateReady=false;long generation=++fingerprintLoadGeneration;
    final long workerPolicy=runtime==null?0:runtime.beginWorkerPolicy();
    invalidateFingerprintObservation();
    if(selected!=null)retireFingerprintBinding(selected);
    syncFingerprintTraffic();
    fingerprintJobs.load(fingerprintScript,loaded->{
      if(destroyed||generation!=fingerprintLoadGeneration)return;
      ChromiumFingerprintStore.State state=loaded.state;
      ChromiumFingerprintSpec spec=loaded.spec;
      String provider=fingerprintProviderKey();
      boolean changed=!sameFingerprintPolicy(fingerprintState,state)||!provider.equals(fingerprintProvider);
      boolean rebuild=changed&&fingerprintState!=null;
      if(changed){
        if(files!=null)files.cancelActiveDownload();
        for(Tab tab:new ArrayList<>(tabs)){
          retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=spec.desktop();
        }
        fingerprintState=state;
      }
      fingerprintSpec=spec;fingerprintScript=loaded.script;fingerprintProvider=provider;
      fingerprintError="";fingerprintLoading=false;
      if(runtime==null||!runtime.confirmWorkerPolicy(workerPolicy,state.identity,state.revision,spec.restrictWorkers())){
        fingerprintStateReady=false;
        fingerprintError="Chromium 后台 Worker 策略未获内核确认，网页联网已暂停";
        syncFingerprintTraffic();
        cancelFingerprintFileResult("指纹配置未确认，未向网页交付所选文件");
        message(fingerprintError);return;
      }
      fingerprintStateReady=true;
      if(rebuild&&runtime.allowed())for(Tab tab:new ArrayList<>(tabs))createSurface(tab);
      syncFingerprintTraffic();showSelected();drainFingerprintFileResult();updateChrome();
      if(fingerprintOpenAfterLoad){fingerprintOpenAfterLoad=false;showFingerprintSettings();}
    },failure->{
      if(destroyed||generation!=fingerprintLoadGeneration)return;
      fingerprintLoading=false;fingerprintStateReady=false;
      fingerprintError="Chromium 指纹配置未确认："+fingerprintProblem(failure);
      syncFingerprintTraffic();
      cancelFingerprintFileResult("指纹配置未确认，未向网页交付所选文件");
      message(fingerprintError);
    });
  }

  JSONObject fingerprintNativeFields(JSONObject receipt){
    JSONObject workerNetwork=runtime==null?new JSONObject():runtime.workerPolicyReceipt();
    boolean workerReadback=workerNetwork.optBoolean("confirmed")&&workerNetwork.optBoolean("nativeReadbackObserved")&&workerNetwork.optBoolean("nativeSettingMatches");
    return J.obj("nativeSetup",J.obj("state","native-readback","value",receipt),
      "documentStart",J.obj("state",receipt.optBoolean("documentStartRegistered")?"requested":"saved","registered",receipt.optBoolean("documentStartRegistered"),"scope","document-start-frames"),
      "workerNetwork",J.obj("state",workerReadback?"native-readback":"requested","value",workerNetwork,"workerCoverageVerified",false),
      "workers",J.obj("state","unsupported","detail","Worker、Service Worker、OffscreenCanvas、AudioWorklet、字体与 TLS 等未获完整覆盖确认"));
  }

  ChromiumFingerprintStore.Binding fingerprintBinding(Tab tab){return new ChromiumFingerprintStore.Binding(tab.fingerprintProviderPackage,tab.fingerprintProviderVersion,fingerprintRuntimeEpoch,tab.surfaceGeneration,tab.generation);}

  void retireFingerprintBinding(Tab tab){
    ChromiumFingerprintStore.Binding binding=tab.fingerprintBinding;
    ChromiumFingerprintStore.State state=tab.fingerprintPolicy;
    tab.fingerprintBinding=null;tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=false;
    if(tab==selected)fingerprintReceipt=new JSONObject();
    if(binding==null||state==null)return;
    fingerprintJobs.retire(state,binding,failure->{});
  }

  void validateFingerprintSurface(Tab tab,CefriumBrowser view){
    ChromiumFingerprintStore.State state=fingerprintState;
    if(!live(tab,view)||tab.fingerprint==null||tab.fingerprintReady||tab.fingerprintValidating||state==null||tab.fingerprintPolicy!=state||!fingerprintStateReady||fingerprintLoading||fingerprintSaving)return;
    if(!fingerprintProviderMatches(tab)){failFingerprintSurface(tab,view,new IllegalStateException("Chromium 组件已变化，请重新打开浏览器"));return;}
    tab.fingerprintValidating=true;
    ChromiumFingerprintStore.Binding binding=selected==tab&&foreground?fingerprintBinding(tab):null;
    if(binding!=null){retireFingerprintBinding(tab);tab.fingerprintBinding=binding;tab.fingerprintBindingPending=true;}
    JSONObject fields=fingerprintNativeFields(tab.fingerprint.receipt());
    fingerprintJobs.validate(state,binding,fields,receipt->{
      if(!live(tab,view)||tab.fingerprintPolicy!=state)return;
      tab.fingerprintValidating=false;
      if(fingerprintState!=state||fingerprintLoading||fingerprintSaving||!fingerprintStateReady)return;
      if(!fingerprintProviderMatches(tab)){failFingerprintSurface(tab,view,new IllegalStateException("Chromium 组件已变化，旧确认已作废"));return;}
      tab.fingerprintReady=true;
      if(binding!=null&&fingerprintCurrent(tab,view,state,binding)){
        tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=true;fingerprintReceipt=receipt;
      }
      syncFingerprintTraffic();startFingerprintSurface(tab,view);ensureFingerprintBinding(tab);drainFingerprintFileResult();
    },failure->{
      if(!live(tab,view)||tab.fingerprintPolicy!=state)return;
      tab.fingerprintValidating=false;failFingerprintSurface(tab,view,failure);
      fingerprintStateReady=false;syncFingerprintTraffic();loadFingerprintState();
    });
  }

  void ensureFingerprintBinding(Tab tab){
    CefriumBrowser view=tab.web;ChromiumFingerprintStore.State state=fingerprintState;
    if(selected!=tab||!foreground||!fingerprintTraffic(tab,view)||!fingerprintProviderMatches(tab)||tab.fingerprintBindingPending||tab.fingerprintBindingReady)return;
    ChromiumFingerprintStore.Binding binding=fingerprintBinding(tab);
    tab.fingerprintBinding=binding;tab.fingerprintBindingPending=true;
    JSONObject fields=fingerprintNativeFields(tab.fingerprint.receipt());
    fingerprintJobs.activate(state,binding,fields,receipt->{
      if(!fingerprintCurrent(tab,view,state,binding))return;
      tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=true;fingerprintReceipt=receipt;
      drainFingerprintFileResult();
    },failure->{
      if(!fingerprintCurrent(tab,view,state,binding))return;
      tab.fingerprintBindingPending=false;failFingerprintSurface(tab,view,failure);
      fingerprintStateReady=false;syncFingerprintTraffic();loadFingerprintState();
    });
  }

  void startFingerprintSurface(Tab tab,CefriumBrowser view){
    if(!fingerprintTraffic(tab,view)||tab.fingerprintStarted&&tab.fingerprintNavigation==null)return;
    try{
      if(!beginPageNavigation(tab,view)||!fingerprintTraffic(tab,view))return;
      final long navGeneration=tab.generation;
      tab.fingerprintStarted=true;tab.loading=true;
      final String pending=tab.fingerprintNavigation;
      tab.fingerprintNavigation=null;
      final byte[] restored=pending!=null?null:tab.savedNavigation;
      tab.savedNavigation=null;
      final Runnable startLoad=()->{
        if(!live(tab,view)||tab.generation!=navGeneration||!fingerprintTraffic(tab,view))return;
        try{
          if(pending!=null){view.loadUrl(pending);return;}
          if(restored!=null&&restored.length>0){
            try{
              view.restoreNavigationState(restored);
              tab.restoringNavigation=true;
              return;
            }catch(RuntimeException ignored){}
          }
          view.loadUrl(tab.url);
        }catch(RuntimeException failure){failFingerprintSurface(tab,view,failure);}
      };
      if(tab.desktop){
        final boolean[] launched={false};
        final Runnable launchOnce=()->{if(!launched[0]){launched[0]=true;startLoad.run();}};
        applyDesktopPresentation(view,true,false,false,launchOnce);
        fingerprintMain.postDelayed(launchOnce,150);
      }else{
        startLoad.run();
      }
    }catch(RuntimeException failure){failFingerprintSurface(tab,view,failure);}
  }

  void failFingerprintSurface(Tab tab,CefriumBrowser view,Exception failure){
    if(tab.web!=view)return;
    String reason="独立 Chromium 配置未能应用，网页保持暂停："+fingerprintProblem(failure);
    retire(tab);tab.savedNavigation=null;tab.failed=true;tab.fingerprintError=reason;fingerprintError=reason;
    if(selected==tab)message(reason);
  }

  void invalidateFingerprintObservation(){fingerprintObservationGeneration++;fingerprintObserving=false;if(fingerprintObservationTimeout!=null){fingerprintMain.removeCallbacks(fingerprintObservationTimeout);fingerprintObservationTimeout=null;}}
  void beforeFingerprintNavigation(Tab tab){retireFingerprintBinding(tab);if(tab==selected)invalidateFingerprintObservation();tab.generation++;}

  boolean beginPageNavigation(Tab tab,CefriumBrowser view){
    if(!live(tab,view))return false;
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
    }
    if(tab==selected)updateChrome();
  }

  boolean fingerprintFileChoiceCurrent(FingerprintFileChoice choice){
    return choice!=null&&files!=null&&files.pending==choice.pending&&selected==choice.tab&&live(choice.tab,choice.view)
        &&fingerprintState==choice.policy&&choice.tab.fingerprintPolicy==choice.policy&&choice.surface==choice.tab.surfaceGeneration
        &&choice.navigation==choice.tab.generation&&Objects.equals(choice.url,safeUrl(choice.view))
        &&choice.providerPackage.equals(choice.tab.fingerprintProviderPackage)&&choice.providerVersion.equals(choice.tab.fingerprintProviderVersion)
        &&fingerprintProviderMatches(choice.tab);
  }

  void cancelFingerprintFileResult(String reason){
    FingerprintFileChoice choice=fingerprintFileChoice;fingerprintFileChoice=null;fingerprintFileResult=null;fingerprintFileRequest=0;
    if(choice!=null&&files!=null&&files.pending==choice.pending){files.cancelFor(choice.view);if(reason!=null&&files.pending==null&&fingerprintFileChoice==null)message(reason);}
  }

  void drainFingerprintFileResult(){
    if(fingerprintFileResult==null)return;
    FingerprintFileChoice choice=fingerprintFileChoice;
    if(!fingerprintFileChoiceCurrent(choice)){cancelFingerprintFileResult("原网页或指纹配置已改变，未交付所选文件");return;}
    if(!foreground||fingerprintLoading||fingerprintSaving||!fingerprintTraffic(choice.tab,choice.view)||!choice.tab.fingerprintBindingReady)return;
    Intent result=fingerprintFileResult;int request=fingerprintFileRequest;fingerprintFileChoice=null;fingerprintFileResult=null;fingerprintFileRequest=0;
    if(notice!=null&&"正在确认原网页与指纹配置，确认后交付所选文件…".contentEquals(notice.getText()))message("");
    files.result(request,RESULT_OK,result);
  }

  boolean fingerprintFileResult(int request,int result,Intent data){
    if(files==null||request<BrowserFiles.FIRST_REQUEST||request>BrowserFiles.LAST_REQUEST)return false;
    if(files.pending==null||files.pending.request!=request)return files.result(request,result,data);
    if(result!=RESULT_OK||data==null){fingerprintFileChoice=null;fingerprintFileResult=null;fingerprintFileRequest=0;return files.result(request,result,data);}
    if(!fingerprintFileChoiceCurrent(fingerprintFileChoice)){cancelFingerprintFileResult("原网页或指纹配置已改变，未交付所选文件");if(files.pending!=null&&files.pending.request==request)files.result(request,RESULT_CANCELED,null);return true;}
    FingerprintFileChoice choice=fingerprintFileChoice;
    Intent selectedFile=new Intent(data);fingerprintFileResult=selectedFile;fingerprintFileRequest=request;
    message("正在确认原网页与指纹配置，确认后交付所选文件…");
    fingerprintMain.post(this::drainFingerprintFileResult);
    fingerprintMain.postDelayed(()->{
      if(fingerprintFileChoice==choice&&fingerprintFileResult==selectedFile)
        cancelFingerprintFileResult("网页连接或指纹配置确认超时，未添加附件，请重新选择");
    },15000);
    return true;
  }

  void showFingerprintSettings(){
    if(fingerprintState==null||!fingerprintStateReady){fingerprintOpenAfterLoad=true;loadFingerprintState();message(fingerprintError.isEmpty()?"正在读取此环境的 Chromium 指纹配置…":fingerprintError);return;}
    ChromiumFingerprintStore.State state=fingerprintState;JSONObject receipt=fingerprintReceipt;
    ChromiumFingerprintUi.show(this,state,receipt,fingerprintObserving,new ChromiumFingerprintUi.Callback(){public void save(JSONObject spec,boolean rotateSeed){saveFingerprint(state,spec,rotateSeed);}public void observe(){observeFingerprint();}});
  }

  void saveFingerprint(ChromiumFingerprintStore.State expected,JSONObject desired,boolean rotateSeed){
    if(destroyed||expected!=fingerprintState||!fingerprintStateReady||fingerprintLoading||fingerprintSaving){message("指纹配置已改变或正在读取，请重新打开设置");return;}
    final JSONObject selectedSpec;
    try{
      selectedSpec=ChromiumFingerprintSpec.from(desired).json();
      if(rotateSeed&&!selectedSpec.toString().equals(ChromiumFingerprintSpec.from(expected.spec()).json().toString()))
        throw new IllegalArgumentException("请先保存配置，再单独更换稳定种子");
    }catch(Exception failure){message("指纹配置未保存："+fingerprintProblem(failure));return;}
    fingerprintSaving=true;
    final long workerPolicy=runtime==null?0:runtime.beginWorkerPolicy();
    invalidateFingerprintObservation();
    if(files!=null)files.cancelActiveDownload();
    if(selected!=null)retireFingerprintBinding(selected);
    syncFingerprintTraffic();
    fingerprintJobs.save(expected,selectedSpec,rotateSeed,saved->{
      if(destroyed)return;
      fingerprintSaving=false;fingerprintStateReady=false;
      for(Tab tab:new ArrayList<>(tabs)){
        retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=saved.spec.desktop();
      }
      fingerprintState=saved.state;fingerprintSpec=saved.spec;fingerprintError="";
      if(runtime==null||!runtime.confirmWorkerPolicy(workerPolicy,saved.state.identity,saved.state.revision,saved.spec.restrictWorkers())){
        fingerprintError="Chromium 后台 Worker 策略未获内核确认，网页联网已暂停";
        syncFingerprintTraffic();message(fingerprintError);return;
      }
      fingerprintStateReady=true;
      if(runtime.allowed())for(Tab tab:new ArrayList<>(tabs))createSurface(tab);
      showSelected();updateChrome();message("此环境的独立 Chromium 配置已保存，正在按新配置重新加载全部标签页");
    },failure->{
      if(destroyed)return;
      fingerprintSaving=false;fingerprintStateReady=false;
      fingerprintError="指纹配置保存未确认："+fingerprintProblem(failure);
      syncFingerprintTraffic();
      ReferenceUi.Modal alert=new ReferenceUi.Modal(this,"指纹配置未确认");
      alert.body.addView(ReferenceUi.modalBanner(this,"shield","保存结果未获确认",fingerprintError+"\n将重新读取实际保存结果；不会回退为未配置的浏览器。",false),new LinearLayout.LayoutParams(-1,-2));
      alert.buttons("",()->{},"知道了",alert::dismiss);alert.show();
      loadFingerprintState();
    });
  }

  void requestFingerprintDesktop(boolean desktop){
    ChromiumFingerprintStore.State state=fingerprintState;if(state==null||fingerprintLoading||fingerprintSaving){message("请先等待指纹配置读取完成");return;}
    JSONObject spec=state.spec();try{spec.put("display",desktop?"desktop":"mobile");}catch(JSONException invalid){return;}
    ReferenceUi.Modal confirm=new ReferenceUi.Modal(this,desktop?"切换此环境为电脑版网站？":"切换此环境为手机版网站？").hideClose();
    confirm.body.addView(ReferenceUi.modalWarning(this,"browser","将重新加载此环境全部标签页","将统一此环境所有标签页的 UA 与 UA-CH 身份，并重新加载全部网页。未提交的网页输入可能丢失。"),new LinearLayout.LayoutParams(-1,-2));
    confirm.buttons("取消",confirm::dismiss,"保存并重新加载",()->{confirm.dismiss();saveFingerprint(state,spec,false);});
    confirm.show();
  }

  void observeFingerprint(){
    Tab tab=selected;CefriumBrowser view=web();ChromiumFingerprintStore.State state=fingerprintState;ChromiumFingerprintStore.Binding binding=tab==null?null:tab.fingerprintBinding;
    String currentUrl=safeUrl(view);
    if(tab==null||view==null||state==null||!fingerprintCurrent(tab,view,state,binding)||!tab.fingerprintBindingReady||tab.loading||!fingerprintTraffic(tab,view)||!BrowserAddressPolicy.allowed(currentUrl)){message("请等待当前前台网页、线路与指纹原生确认完成后再自测");return;}
    if(fingerprintObserving)return;String url=currentUrl;long operation=++fingerprintObservationGeneration;fingerprintObserving=true;
    fingerprintObservationTimeout=()->finishFingerprintObservation(tab,view,state,binding,url,operation,null,"当前网页自测未响应");fingerprintMain.postDelayed(fingerprintObservationTimeout,8000);
    String script="JSON.stringify((()=>{const f=globalThis.__pocketchatChromiumFingerprintObserve;if(typeof f!=='function')throw new Error('Document-start self-test unavailable');return f();})())";
    try{view.evaluateJavaScript(script,raw->{JSONObject result=null;String error=null;try{result=fingerprintObservation(raw);}catch(Exception invalid){error="当前网页未提供有效的文档自测确认";}finishFingerprintObservation(tab,view,state,binding,url,operation,result,error);});}catch(RuntimeException unavailable){finishFingerprintObservation(tab,view,state,binding,url,operation,null,"当前网页已不可用");}
  }

  static JSONObject fingerprintObservation(String raw)throws JSONException{
    if(raw==null||raw.length()>32768)throw new JSONException("Self-test response size");
    JSONTokener outer=new JSONTokener(raw);Object decoded=outer.nextValue();
    JSONObject value;
    if(decoded instanceof String){
      if(outer.nextClean()!=0)throw new JSONException("Self-test response trailing");
      JSONTokener inner=new JSONTokener((String)decoded);Object parsed=inner.nextValue();
      if(!(parsed instanceof JSONObject)||inner.nextClean()!=0)throw new JSONException("Self-test JSON differs");
      value=(JSONObject)parsed;
    }else if(decoded instanceof JSONObject&&outer.nextClean()==0){
      value=(JSONObject)decoded;
    }else throw new JSONException("Self-test response missing");
    if(!Integer.valueOf(1).equals(value.opt("schema"))||!"document-start-frames".equals(value.optString("scope"))||!Boolean.FALSE.equals(value.opt("fingerprintProtectionVerified")))throw new JSONException("Self-test scope differs");
    JSONObject fields=value.getJSONObject("fields"),safe=new JSONObject();
    for(String name:new String[]{"canvas","webgl","audio","webrtc"}){JSONObject field=fields.getJSONObject(name);String status=field.getString("state");if(!Arrays.asList("page-observed","unsupported","failed","not-requested").contains(status))throw new JSONException("Self-test field state differs");safe.put(name,J.obj("state",status));}
    JSONObject observed=J.obj("schema",1,"scope","document-start-frames","fingerprintProtectionVerified",false,"fields",safe);
    if(value.has("workerCreation")){
      JSONObject worker=value.getJSONObject("workerCreation");
      String mode=worker.getString("mode"),status=worker.getString("state");
      if(!"page-frame-new-workers-only".equals(worker.optString("scope"))||!Arrays.asList("allow","restrict").contains(mode)
          ||!Arrays.asList("page-observed","requested","unsupported","failed","not-requested").contains(status)
          ||!Boolean.FALSE.equals(worker.opt("existingExecutionControlled")))throw new JSONException("Worker observation scope differs");
      JSONObject current=J.obj("scope","page-frame-new-workers-only","mode",mode,"state",status,"existingExecutionControlled",false,"workerCoverageVerified",false);
      for(String name:new String[]{"dedicatedAvailable","sharedAvailable","dedicatedCreationDenied","sharedCreationDenied","serviceRegistrationAvailable","serviceRegistrationGuardInstalled","serviceRegistrationDenied"}){
        Object flag=worker.get(name);if(!(flag instanceof Boolean))throw new JSONException("Worker observation flag differs");current.put(name,flag);
      }
      boolean dedicated=worker.getBoolean("dedicatedAvailable"),shared=worker.getBoolean("sharedAvailable"),service=worker.getBoolean("serviceRegistrationAvailable");
      boolean dedicatedDenied=worker.getBoolean("dedicatedCreationDenied"),sharedDenied=worker.getBoolean("sharedCreationDenied"),guard=worker.getBoolean("serviceRegistrationGuardInstalled"),serviceDenied=worker.getBoolean("serviceRegistrationDenied");
      if(dedicatedDenied&&!dedicated||sharedDenied&&!shared||guard&&!service||serviceDenied&&(!service||!guard))throw new JSONException("Worker observation availability differs");
      if("allow".equals(mode)){
        if(!"not-requested".equals(status)||dedicatedDenied||sharedDenied||guard||serviceDenied)throw new JSONException("Unrestricted Worker observation differs");
      }else{
        if("not-requested".equals(status)||"unsupported".equals(status)&&(dedicated||shared||service))throw new JSONException("Restricted Worker observation differs");
        if("page-observed".equals(status)&&(!(dedicated||shared||service)||dedicated&&!dedicatedDenied||shared&&!sharedDenied||service&&(!guard||!serviceDenied)))throw new JSONException("Worker restriction has not been observed");
        if("requested".equals(status)&&(!service||!guard||serviceDenied||dedicated&&!dedicatedDenied||shared&&!sharedDenied))throw new JSONException("Worker observation is not waiting on a registration promise");
      }
      observed.put("workerCreation",current);
    }
    return observed;
  }

  void finishFingerprintObservation(Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State state,ChromiumFingerprintStore.Binding binding,String url,long operation,JSONObject result,String error){
    if(operation!=fingerprintObservationGeneration||!fingerprintCurrent(tab,view,state,binding)||tab.loading||!Objects.equals(url,safeUrl(view)))return;
    invalidateFingerprintObservation();long completedGeneration=fingerprintObservationGeneration;
    boolean failed=error!=null;
    if(result!=null){
      JSONObject observed=result.optJSONObject("fields");
      for(String name:new String[]{"canvas","webgl","audio","webrtc"})
        if(observed.optJSONObject(name).optString("state").equals("failed"))failed=true;
      JSONObject worker=result.optJSONObject("workerCreation");
      if(fingerprintSpec.restrictWorkers()&&(worker==null||!"restrict".equals(worker.optString("mode"))||"failed".equals(worker.optString("state"))))failed=true;
    }
    JSONObject fields=fingerprintNativeFields(tab.fingerprint.receipt());
    try{
      fields.put("pageSelfTest",J.obj("state",failed?"failed":"page-observed","value",result==null?J.obj("error",error):result));
      JSONObject worker=result==null?null:result.optJSONObject("workerCreation");
      if(worker!=null)fields.put("workerCreation",J.obj("state","not-requested".equals(worker.optString("state"))?"saved":worker.optString("state"),"value",worker));
    }catch(JSONException impossible){return;}
    final boolean pause=failed&&(fingerprintSpec.protectedMode()||fingerprintSpec.restrictWorkers());
    if(pause&&!pauseFingerprintObservation(tab,view,state,binding,url,completedGeneration))return;
    fingerprintJobs.record(state,binding,fields,receipt->{
      if(!fingerprintObservationCurrent(tab,view,state,binding,url,completedGeneration))return;
      fingerprintReceipt=receipt;
      message(pause?tab.fingerprintError:error==null
          ?"当前网页自测已记录；原生确认与页内观测分开显示，不代表完整指纹保护"
          :"网页自测失败："+error);
    },failure->{
      if(!fingerprintObservationCurrent(tab,view,state,binding,url,completedGeneration))return;
      message((pause?tab.fingerprintError+"\n":"")+"自测结果未保存："+fingerprintProblem(failure));
    });
  }

  boolean fingerprintObservationCurrent(Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State state,ChromiumFingerprintStore.Binding binding,String url,long operation){
    return operation==fingerprintObservationGeneration&&fingerprintBindingCurrent(tab,view,state,binding)&&Objects.equals(url,safeUrl(view));
  }

  boolean pauseFingerprintObservation(Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State state,ChromiumFingerprintStore.Binding binding,String url,long operation){
    if(!fingerprintObservationCurrent(tab,view,state,binding,url,operation))return false;
    tab.fingerprintReady=false;
    tab.fingerprintError="当前网页的指纹自测失败，已暂停此页联网。刷新可重新应用配置。";
    syncFingerprintTraffic();
    if(!fingerprintObservationCurrent(tab,view,state,binding,url,operation))return false;
    try{view.stopLoading();}catch(RuntimeException ignored){}
    if(!fingerprintObservationCurrent(tab,view,state,binding,url,operation))return false;
    files.cancelFor(view);
    if(!fingerprintObservationCurrent(tab,view,state,binding,url,operation))return false;
    files.cancelActiveDownload();
    return fingerprintObservationCurrent(tab,view,state,binding,url,operation);
  }

  void routeChanged(boolean ready,String reason){
    publishHeartbeat(ready,reason,true);
    if(destroyed)return;message(ready?"":reason);
    if(!ready){if(files!=null)files.cancelActiveDownload();exitFullscreenMode();for(Tab tab:tabs)retire(tab);content.removeAllViews();}
    else if(selected!=null)showSelected();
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
    try{Tab tab=new Tab(BrowserAddressPolicy.normalizeInput(input));tabs.add(tab);select(tab);}catch(IllegalArgumentException invalid){message(invalid.getMessage());}
  }

  void select(Tab tab){
    if(selected==tab)return;
    exitFullscreenMode();closeFind();invalidateFingerprintObservation();
    if(selected!=null){
      retireFingerprintBinding(selected);
      if(selected.web!=null&&!selected.web.isClosed()){
        files.cancelFor(selected.web);permissions.onNavigation(selected.web);
        try{selected.web.setPageVisible(false);selected.web.onPause();}catch(RuntimeException ignored){}
      }
    }
    selected=tab;content.removeAllViews();showSelected();updateChrome();
  }

  void showSelected(){
    if(selected==null||runtime==null||!runtime.allowed())return;
    if(!fingerprintStateReady||fingerprintLoading||fingerprintSaving){message(fingerprintError.isEmpty()?"正在确认此环境的独立 Chromium 配置…":fingerprintError);return;}
    if(!selected.fingerprintError.isEmpty()){message(selected.fingerprintError);return;}
    Tab tab=selected;if(tab.web==null)createSurface(tab);
    CefriumBrowser view=tab.web;if(view==null||view.isClosed())return;
    FrameLayout container=view.getSurfaceContainer();
    boolean reattached=container.getParent()!=content;
    if(reattached){
      content.removeAllViews();
      if(container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      content.addView(container,new FrameLayout.LayoutParams(-1,-1));
    }
    try{
      view.setPageVisible(foreground);
      if(foreground)view.onResume();else view.onPause();
    }catch(RuntimeException ignored){}
    if(reattached&&foreground){
      container.post(()->{
        if(live(tab,view)&&selected==tab&&foreground){
          try{view.setPageVisible(false);view.setPageVisible(true);container.requestLayout();container.invalidate();}catch(RuntimeException ignored){}
        }
      });
    }
    if(tab.fingerprintReady){ensureFingerprintBinding(tab);startFingerprintSurface(tab,view);}
    else validateFingerprintSurface(tab,view);
  }

  void createSurface(Tab tab){
    ChromiumFingerprintStore.State policy=fingerprintState;
    CefriumProfile profile=runtime==null?null:runtime.profile();
    if(!fingerprintStateReady||fingerprintLoading||fingerprintSaving||policy==null||fingerprintSpec==null||fingerprintScript==null||profile==null)return;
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
    ChromiumFingerprintStore.State policy=fingerprintState;
    if(!fingerprintStateReady||fingerprintLoading||fingerprintSaving||policy==null||fingerprintSpec==null||fingerprintScript==null){
      lease.close();
      return false;
    }
    tab.web=view;tab.routeLease=lease;createdSurface=true;
    tab.fingerprintPolicy=policy;tab.surfaceGeneration=++fingerprintSurfaceGeneration;
    tab.fingerprintReady=adoptedPopup;tab.fingerprintStarted=adoptedPopup;tab.canGoBack=false;tab.canGoForward=false;
    tab.lastDesktopW=0;
    tab.lastDesktopH=0;
    tab.lastDesktopOrigin="";
    try{
      view.setDarkMode(AppAppearance.dark());
      view.setBackgroundColor(ReferenceUi.CHAT_BG);
      view.setMediaPlaybackRequiresUserGesture(true);
      view.setPullToRefreshEnabled(false);
      view.setDialogActivity(this);
      files.bind(view);
      tab.fingerprint=ChromiumFingerprintRuntime.prepare(view,fingerprintSpec,policy.seed,fingerprintScript);
      JSONObject nativeReceipt=tab.fingerprint.receipt();
      tab.fingerprintProviderPackage=nativeReceipt.getString("providerPackage");
      tab.fingerprintProviderVersion=nativeReceipt.getString("providerVersion");
      tab.desktop=fingerprintSpec.desktop();
      if(!fingerprintProviderMatches(tab))throw new IllegalStateException("Chromium 内核版本不一致，请重新打开浏览器");
      applyDesktopPresentation(view,tab.desktop,true,false);
    }catch(Exception failure){failFingerprintSurface(tab,view,failure);return false;}

    view.setResourceInterceptor(new CefriumResourceInterceptor(){
      @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request){
        try{
          if(request==null||!fingerprintTrafficIo(tab,view))return true;
          String target=request.url;
          if(target==null)return true;
          if("about:blank".equals(target)||target.startsWith("data:"))return false;
          if(target.startsWith("blob:"))return BrowserFiles.downloadAddress(request.documentUrl,target)==null;
          if(target.regionMatches(true,0,"wss://",0,6))target="https://"+target.substring(6);
          else if(target.regionMatches(true,0,"ws://",0,5))target="http://"+target.substring(5);
          return !BrowserAddressPolicy.allowed(target);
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
            syncDesktopViewport(tab,source);
          }
          return false;
        }
        if(request.isForMainFrame()&&request.hasGesture()&&url!=null)external(url);
        return true;
      }
      @Override public void onUrlChanged(CefriumBrowser source,String url){
        if(!live(tab,source)||!BrowserAddressPolicy.allowed(url))return;
        if(!url.equals(tab.url)){beforeFingerprintNavigation(tab);tab.url=url;ensureFingerprintBinding(tab);}
        if(tab==selected)updateChrome();
      }
      @Override public void onLoadStart(CefriumBrowser source,String url){
        if(!beginPageNavigation(tab,source))return;
        tab.loading=true;tab.failed=false;
        if(BrowserAddressPolicy.allowed(url)){
          if(!url.equals(tab.url))tab.title="";
          tab.url=url;
        }
        if(!fingerprintTraffic(tab,source)||!BrowserAddressPolicy.allowed(url)&&!"about:blank".equals(url)){
          try{source.stopLoading();}catch(RuntimeException ignored){}
          tab.loading=false;tab.failed=true;
          if(tab==selected){message("网页地址、线路或指纹配置未确认，已暂停加载");updateChrome();}
          return;
        }
        ensureFingerprintBinding(tab);
        syncDesktopViewport(tab,source);
        if(tab==selected){message("");updateChrome();}
      }
      @Override public void onDocumentAvailable(CefriumBrowser source){
        if(!live(tab,source))return;
        if(BrowserAddressPolicy.allowed(safeUrl(source)))tab.committedPage=true;
        syncDesktopViewport(tab,source);
      }
      @Override public void onLoadingStateChanged(CefriumBrowser source,boolean isLoading,boolean canGoBack,boolean canGoForward){
        if(!live(tab,source))return;
        tab.loading=isLoading;tab.canGoBack=canGoBack;tab.canGoForward=canGoForward;
        if(!isLoading)finishedPage(tab,source,safeUrl(source));
        else if(tab==selected)updateChrome();
      }
      @Override public void onProgressChanged(CefriumBrowser source,int value){
        if(live(tab,source)&&tab==selected){
          progress.setProgress(value);
          progress.setVisibility(fullscreenMode?View.GONE:(value<100?View.VISIBLE:View.GONE));
        }
      }
      @Override public void onLoadError(CefriumBrowser source,CefriumLoadError error){
        if(!live(tab,source)||error==null||error.getErrorCode()==NAVIGATION_ABORTED)return;
        tab.loading=false;tab.failed=true;
        if(tab==selected){message("网页暂时无法打开，检查网络后可刷新重试");updateChrome();}
      }
      @Override public void onSslError(CefriumBrowser source,CefriumSslError error,CefriumBrowser.SslErrorCallback callback){
        if(callback!=null)callback.cancel();
        if(live(tab,source)){tab.failed=true;if(tab==selected)message("网站证书无法验证，已停止连接");}
      }
      @Override public void onRenderProcessTerminated(CefriumBrowser source,CefriumRendererTerminationStatus status,int exitCode){
        if(live(tab,source)){
          tab.failed=true;
          retire(tab);
          tab.savedNavigation=null;
          if(tab==selected){content.removeAllViews();message("网页渲染进程已退出，点击刷新恢复这个标签页");updateChrome();}
        }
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
        cancelFingerprintFileResult(null);
        boolean handled=files.choose(source,params,callback);
        if(files.pending!=null&&files.pending.owner==source)fingerprintFileChoice=new FingerprintFileChoice(files.pending,tab);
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
        if(popupTab.desktop)applyDesktopPresentation(popup,true,false,false);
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
    String title=type==CefriumJsDialogType.PROMPT?"网页输入提示":type==CefriumJsDialogType.CONFIRM?"网页确认":"网页提示";
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,title).hideClose();
    if(text!=null&&!text.isEmpty())d.note(text);
    final EditText input=type==CefriumJsDialogType.PROMPT?ReferenceUi.modalInput(d.body,"输入内容",defaultPrompt==null?"":defaultPrompt,""):null;
    final boolean[] answered={false};
    d.setOnDismissListener(ignored->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}});
    if(type==CefriumJsDialogType.ALERT){
      d.buttons("",()->{},"知道了",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,"");}d.dismiss();});
    }else{
      d.buttons("取消",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}d.dismiss();},
          "确定",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,input==null?"":input.getText().toString());}d.dismiss();});
    }
    d.show();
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
    if(view==null||view.isClosed()){showSelected();return;}
    if(fingerprintTraffic(tab,view)&&beginPageNavigation(tab,view)&&fingerprintTraffic(tab,view)){
      tab.loading=true;view.reload();updateChrome();
    }
  }

  private void showCurrentAddress(){
    if(selected==null||address==null)return;
    String url=selected.url==null?"":selected.url;
    String display=url.startsWith("https://")?url.substring(8):url;
    if(display.isEmpty())display="网址或搜索";
    if(!display.contentEquals(address.getText()))address.setText(display);
    address.setContentDescription("当前网址 "+url+"，点击输入网址或搜索");
  }

  void updateChrome(){
    if(selected==null)return;
    showCurrentAddress();
    String environment=Profiles.display(this,Profiles.slot(this));if(!environment.contentEquals(environmentName.getText()))environmentName.setText(environment);
    environmentTouch.setContentDescription("当前环境："+environment+"，点按切换环境");environmentTouch.setTooltipText(environment);
    address.setTooltipText(selected.url);windows.setTooltipText("网页窗口 · "+tabs.size()+" 个标签页");
    progress.setVisibility(fullscreenMode?View.GONE:(selected.loading?View.VISIBLE:View.GONE));if(networkUi!=null)networkUi.update();
    CefriumBrowser current=web();
    boolean back=current!=null&&!current.isClosed()&&(selected.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(selected.canGoForward||current.canGoForward());
    if(toolsPanel!=null)toolsPanel.navigationState(back,fwd,selected.loading);
  }

  void retire(Tab tab){
    retireFingerprintBinding(tab);if(tab==selected)invalidateFingerprintObservation();
    tab.fingerprintReady=false;tab.fingerprintValidating=false;tab.fingerprintStarted=false;
    ChromiumFingerprintRuntime.Prepared prepared=tab.fingerprint;tab.fingerprint=null;tab.fingerprintPolicy=null;
    CefriumBrowser view=tab.web;ChromiumRouteLease.Handle lease=tab.routeLease;tab.routeLease=null;
    if(fingerprintFileChoice!=null&&fingerprintFileChoice.tab==tab)cancelFingerprintFileResult(null);
    if(view==null){
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      if(lease!=null)lease.close();
      return;
    }
    try{
      boolean canSerialize=!tab.loading&&!tab.failed&&tab.committedPage&&(tab.canGoBack||tab.canGoForward)&&BrowserAddressPolicy.allowed(safeUrl(view));
      tab.web=null;tab.loading=false;tab.canGoBack=false;tab.canGoForward=false;tab.committedPage=false;tab.restoringNavigation=false;tab.generation++;
      files.unbind(view);permissions.onNavigation(view);
      if(!view.isClosed()){
        if(canSerialize){
          byte[] nav=null;
          try{nav=view.serializeNavigationState();}catch(RuntimeException gone){nav=null;}
          tab.savedNavigation=nav!=null&&nav.length>0?nav:null;
        }else{
          tab.savedNavigation=null;
        }
        try{view.stopLoading();view.onPause();}catch(RuntimeException gone){}
      }
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      try{
        FrameLayout container=view.getSurfaceContainer();
        if(container!=null&&container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      }catch(RuntimeException ignored){}
      try{if(!view.isClosed())view.close();}catch(RuntimeException gone){}
    }finally{if(lease!=null)lease.close();}
  }

  void closeTab(Tab tab){
    if(!tabs.contains(tab))return;
    int index=tabs.indexOf(tab);boolean active=tab==selected;Tab parent=tab.openerTab;
    retire(tab);tabs.remove(tab);
    if(active){
      selected=null;
      if(tabs.isEmpty())newTab(BrowserPreferences.home(this));
      else if(parent!=null&&tabs.contains(parent))select(parent);
      else select(tabs.get(Math.min(index,tabs.size()-1)));
    }
    updateChrome();
  }

  void showTabs(){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"网页窗口").asSheet();
    LinearLayout cap=ReferenceUi.capacityBar(this,Profiles.display(this,Profiles.slot(this))+" · 标签容量",tabs.size(),MAX_TABS);
    LinearLayout.LayoutParams capLp=new LinearLayout.LayoutParams(-1,-2);capLp.bottomMargin=dp(10);
    dialog.body.addView(cap,capLp);
    LinearLayout group=ReferenceUi.modalGroup(this);
    List<Tab> currentTabs=new ArrayList<>(tabs);
    for(int i=0;i<currentTabs.size();i++){
      if(i>0)group.addView(ReferenceUi.modalDivider(this,56));
      Tab tab=currentTabs.get(i);boolean active=tab==selected;
      LinearLayout row=DesignUi.row(this);row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(dp(14),dp(11),dp(8),dp(11));row.setMinimumHeight(dp(60));
      row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
      ImageView icon=new ImageView(this);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(this,"browser",32,false,active));
      icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(32),dp(32));ip.setMarginEnd(dp(12));row.addView(icon,ip);
      LinearLayout copy=DesignUi.column(this);
      TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(this,tab.title.isEmpty()?tab.url:tab.title,15,active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),active));
      title.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
      copy.addView(title,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout subLine=DesignUi.row(this);subLine.setGravity(Gravity.CENTER_VERTICAL);subLine.setPadding(0,dp(3),0,0);
      if(active){
        LinearLayout badge=DesignUi.row(this);badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(6),dp(1),dp(6),dp(1));
        badge.setBackground(new ReferenceUi.AdaptiveSurface(this,5,0x140067d8,0x246da4ff));
        ImageView dot=new ImageView(this);dot.setImageDrawable(new ReferenceUi.HaloDotDrawable(this,ReferenceUi.brandAccent()));
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(dp(7),dp(7));dlp.setMarginEnd(dp(4));
        badge.addView(dot,dlp);
        TextView bTxt=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"当前",ReferenceUi.STATUS_SIZE,ReferenceUi.brandBlue(),true));
        bTxt.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        badge.addView(bTxt,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.setMarginEnd(dp(6));
        subLine.addView(badge,bp);
      }
      TextView urlLine=ReferenceUi.tabular(ReferenceUi.workspaceText(this,tab.url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      urlLine.setMaxLines(1);urlLine.setEllipsize(TextUtils.TruncateAt.END);
      subLine.addView(urlLine,new LinearLayout.LayoutParams(0,-2,1));
      copy.addView(subLine,new LinearLayout.LayoutParams(-1,-2));
      row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
      Button closeTabBtn=ReferenceUi.iconButton(this,"close","关闭标签页 "+tab.url,()->{ReferenceUi.hapticTick(dialog.root);dialog.dismiss();closeTab(tab);});
      int closeInset=dp(9);
      closeTabBtn.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
          new android.graphics.drawable.InsetDrawable(new ReferenceUi.AdaptiveSurface(this,999,0x10111827,0x1affffff),closeInset,closeInset,closeInset,closeInset),
          new android.graphics.drawable.InsetDrawable(new ReferenceUi.AdaptiveSurface(this,999,android.graphics.Color.WHITE,android.graphics.Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
      row.addView(closeTabBtn,new LinearLayout.LayoutParams(dp(44),dp(44)));
      row.setClickable(true);row.setFocusable(true);row.setSelected(active);
      row.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();if(tabs.contains(tab))select(tab);});
      group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
    dialog.buttons("返回",dialog::dismiss,"新标签页",()->{dialog.dismiss();newTab(BrowserPreferences.home(this));focusAddress();});
    dialog.show();
  }

  void toolsSheet(){
    if(selected==null||destroyed||isFinishing())return;
    String safety=selected.url.startsWith("https://")?"HTTPS":"HTTP · 不安全";
    BrowserToolsUi sheet=new BrowserToolsUi(this,"独立 Chromium · "+safety);toolsPanel=sheet;
    sheet.panel.setOnDismissListener(ignored->{if(toolsPanel==sheet)toolsPanel=null;});
    CefriumBrowser current=web();
    boolean back=current!=null&&!current.isClosed()&&(selected.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(selected.canGoForward||current.canGoForward());
    sheet.navigation(back,()->history(-1),fwd,()->history(1),selected.loading,this::reloadOrStop);
    sheet.action("clipboard","复制当前网址",()->{((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("网址",selected.url));message("已复制网址");});
    sheet.action("share","分享当前网址",this::share);
    sheet.action("search","网页内查找",()->{findBar.setVisibility(View.VISIBLE);findText.requestFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(findText,InputMethodManager.SHOW_IMPLICIT);});
    sheet.action("zoom","网页缩放 · "+zoomPercent()+"%",this::showZoomSheet);
    sheet.action("star",library.bookmarked(selected.url)?"取消收藏此页":"收藏此页",()->{if(library.bookmarked(selected.url))library.remove("bookmarks",selected.url);else library.remember("bookmarks",selected.url,selected.title,100);message(library.bookmarked(selected.url)?"已收藏此页":"已取消收藏");});
    sheet.action("browser",selected.desktop?"手机版网站 · 此环境全部标签页":"电脑版网站 · 此环境全部标签页",()->requestFingerprintDesktop(!selected.desktop));
    sheet.action("shield","当前网站权限",this::sitePermissions);sheet.show();
  }

  void showZoomSheet(){
    if(destroyed||isFinishing())return;
    if(zoomDialog!=null&&zoomDialog.isShowing())zoomDialog.dismiss();
    boolean desktop=selected==null||selected.desktop;
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"网页缩放").asSheet();
    zoomDialog=d;
    d.setOnDismissListener(ignored->{if(zoomDialog==d)zoomDialog=null;});
    TextView sub=ReferenceUi.workspaceText(this,Profiles.display(this,Profiles.slot(this))+" · "+BrowserDisplay.label(desktop)+" · 调整后立即生效",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    sub.setPadding(0,0,0,dp(12));
    d.body.addView(sub,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout card=ReferenceUi.modalGroup(this);
    card.setPadding(dp(14),dp(14),dp(14),dp(14));
    LinearLayout stepper=DesignUi.row(this);
    stepper.setGravity(Gravity.CENTER_VERTICAL);
    TextView amount=ReferenceUi.tabular(ReferenceUi.text(this,"",24,ReferenceUi.inkPrimary(),true));
    amount.setGravity(Gravity.CENTER);
    final Button[] minusRef={null},plusRef={null};
    final float[] presets={0.75f,1.00f,1.25f,1.50f,1.75f,2.00f};
    final Button[] presetBtns=new Button[presets.length];
    Runnable refresh=()->{
      int pct=zoomPercent();
      amount.setText(pct+"%");
      if(minusRef[0]!=null){boolean ok=pageZoom>BrowserPreferences.ZOOM_MIN+0.001f;minusRef[0].setEnabled(ok);minusRef[0].setAlpha(ok?1f:.38f);}
      if(plusRef[0]!=null){boolean ok=pageZoom<BrowserPreferences.ZOOM_MAX-0.001f;plusRef[0].setEnabled(ok);plusRef[0].setAlpha(ok?1f:.38f);}
      for(int i=0;i<presets.length;i++){
        Button pb=presetBtns[i];if(pb==null)continue;
        boolean active=Math.abs(pageZoom-presets[i])<0.025f;
        pb.setTextColor(active?android.graphics.Color.WHITE:ReferenceUi.inkPrimary());
        pb.setBackground(DesignUi.surface(this,active?ReferenceUi.brandBlue():ReferenceUi.recessedBg(),12,android.graphics.Color.TRANSPARENT));
      }
    };
    Button minus=DesignUi.button(this,"−",false,()->{ReferenceUi.hapticTick(d.root);setPageZoom(pageZoom-0.10f);refresh.run();});
    minus.setTextSize(20);minus.setContentDescription("缩小网页");minusRef[0]=minus;
    stepper.addView(minus,new LinearLayout.LayoutParams(dp(56),dp(48)));
    stepper.addView(amount,new LinearLayout.LayoutParams(0,dp(48),1));
    Button plus=DesignUi.button(this,"+",false,()->{ReferenceUi.hapticTick(d.root);setPageZoom(pageZoom+0.10f);refresh.run();});
    plus.setTextSize(20);plus.setContentDescription("放大网页");plusRef[0]=plus;
    stepper.addView(plus,new LinearLayout.LayoutParams(dp(56),dp(48)));
    card.addView(stepper,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout presetRow=DesignUi.row(this);
    presetRow.setPadding(0,dp(12),0,0);
    for(int i=0;i<presets.length;i++){
      final float val=presets[i];
      String lbl=Math.round(val*100)+"%";
      Button pb=DesignUi.button(this,lbl,false,()->{ReferenceUi.hapticClick(d.root);setPageZoom(val);refresh.run();});
      pb.setTextSize(12);pb.setMinHeight(dp(36));pb.setMinimumHeight(dp(36));
      pb.setPadding(dp(2),dp(4),dp(2),dp(4));
      presetBtns[i]=pb;
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(36),1);
      if(i>0)lp.setMarginStart(dp(6));
      presetRow.addView(pb,lp);
    }
    card.addView(presetRow,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"支持 50%–250% 缩放，自动记住当前环境设置且不重新加载网页；页面内仍可双指缩放。");
    d.buttons("恢复 100%",()->{ReferenceUi.hapticClick(d.root);setPageZoom(BrowserPreferences.ZOOM_DEFAULT);refresh.run();},"完成",d::dismiss);
    refresh.run();
    d.show();
    if(d.getWindow()!=null){
      d.getWindow().setDimAmount(AppAppearance.dark()?.20f:.08f);
      if(Build.VERSION.SDK_INT>=31){
        d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        d.getWindow().setBackgroundBlurRadius(0);
      }
    }
  }

  void menu(){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"浏览器菜单").asSheet();
    TextView envCaption=ReferenceUi.workspaceText(this,"当前环境："+Profiles.display(this,Profiles.slot(this)),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    envCaption.setPadding(0,0,0,dp(12));dialog.body.addView(envCaption,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(dialog.body,"当前环境");
    action(dialog,"此环境的网络设置",this::openNetworkSettings);
    action(dialog,BrowserSettingsUi.TITLE,()->BrowserSettingsUi.show(this));
    if(selected!=null){
      action(dialog,selected.desktop?"当前为电脑版 · 切换手机版":"当前为手机版 · 切换电脑版",
          ()->requestFingerprintDesktop(!selected.desktop));
    }
    action(dialog,"网页缩放 · "+zoomPercent()+"%",this::showZoomSheet);
    action(dialog,"Chromium 指纹配置与当前网页自测",this::showFingerprintSettings);
    action(dialog,"内核信息",this::engineInfo);
    ReferenceUi.modalSection(dialog.body,"浏览与工作区");
    action(dialog,"收藏夹",()->showLibrary("bookmarks","收藏夹"));
    action(dialog,"浏览历史",()->showLibrary("history","浏览历史"));
    action(dialog,"下载文件",files::showDownloads);
    action(dialog,"下载中心",()->startActivity(new Intent(this,DownloadCenterActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
    action(dialog,"环境管理",this::showEnvironments);
    action(dialog,"设置",()->openWorkspace("settings"));
    action(dialog,"设为系统默认浏览器",this::defaultBrowser);
    action(dialog,"关闭浏览器",this::confirmCloseBrowser);
    dialog.show();
  }

  boolean fileOperationPending(){return files!=null&&(files.pending!=null||files.hasActiveDownload()||fingerprintFileResult!=null);}
  void openNetworkSettings(){openWorkspace("network");}
  void openWorkspace(String page){
    if(openedEnvironment==null||!openedEnvironment.equals(environmentIdentity())){leaveBrowser();return;}
    startActivity(new Intent(this,Profiles.activity(openedEnvironment.slot)).putExtra("openWindowAction",page)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
  }
  void action(ReferenceUi.Modal dialog,String title,Runnable run){ReferenceUi.menuAction(dialog,title,()->{dialog.dismiss();run.run();});}

  void linkMenu(String url){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"链接").asSheet();
    boolean secure=url!=null&&url.startsWith("https://"),plainHttp=url!=null&&url.startsWith("http://");
    LinearLayout urlCard=ReferenceUi.modalGroup(this);urlCard.setPadding(dp(14),dp(12),dp(14),dp(12));
    LinearLayout head=DesignUi.row(this);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(2),0,dp(2),dp(8));
    TextView cap=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    cap.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(cap,new LinearLayout.LayoutParams(0,-2,1));
    if(secure||plainHttp)head.addView(ReferenceUi.microTag(this,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlCard.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(this);well.setBackground(new ReferenceUi.RecessedBoxDrawable(this,12f));
    well.setPadding(dp(12),dp(10),dp(12),dp(10));
    TextView link=ReferenceUi.mono(ReferenceUi.workspaceText(this,url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    link.setMaxLines(3);link.setEllipsize(TextUtils.TruncateAt.END);link.setTextIsSelectable(true);
    well.addView(link,new LinearLayout.LayoutParams(-1,-2));
    urlCard.addView(well,new LinearLayout.LayoutParams(-1,-2));
    dialog.body.addView(urlCard,new LinearLayout.LayoutParams(-1,-2));
    action(dialog,"在新标签页打开",()->newTab(url));action(dialog,"在当前标签页打开",()->go(url));action(dialog,"复制链接",()->{ReferenceUi.hapticConfirm(dialog.root);((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("链接",url));});
    dialog.show();
  }

  void showLibrary(String key,String title){
    JSONArray rows=library.list(key);boolean history="history".equals(key);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,title).asSheet();
    if(rows.length()==0){
      dialog.body.addView(ReferenceUi.modalEmpty(this,history?"book":"star","暂无记录",
          history?"访问网页后会按时间记录在此处。":"在网页工具中点击“收藏此页”即可添加到收藏夹。"),new LinearLayout.LayoutParams(-1,-2));
    }else{
      TextView count=ReferenceUi.tabular(ReferenceUi.workspaceText(this,rows.length()+(history?" 条浏览历史":" 条网页收藏"),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      count.setPadding(0,0,0,dp(12));
      dialog.body.addView(count,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout group=ReferenceUi.modalGroup(this);
      for(int i=0;i<rows.length();i++){
        if(i>0)group.addView(ReferenceUi.modalDivider(this,56));
        JSONObject row=rows.optJSONObject(i);String targetUrl=row.optString("url");
        LinearLayout item=DesignUi.row(this);item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(16),dp(11),dp(14),dp(11));item.setMinimumHeight(dp(58));
        item.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
        ImageView icon=new ImageView(this);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(this,history?"globe":"star",28,false,false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(28),dp(28));ip.setMarginEnd(dp(12));item.addView(icon,ip);
        LinearLayout copy=DesignUi.column(this);
        TextView name=ReferenceUi.crisp(ReferenceUi.workspaceText(this,row.optString("title"),15,ReferenceUi.inkPrimary(),true));
        name.setTypeface(ReferenceUi.TYPE_MEDIUM);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
        TextView urlText=ReferenceUi.tabular(ReferenceUi.workspaceText(this,targetUrl,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));urlText.setMaxLines(1);urlText.setEllipsize(TextUtils.TruncateAt.END);urlText.setPadding(0,dp(3),0,0);copy.addView(urlText);
        item.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        ImageView arrow=new ImageView(this);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(14),dp(14));ap.setMarginStart(dp(8));item.addView(arrow,ap);
        item.setClickable(true);item.setFocusable(true);
        item.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();go(targetUrl);});
        group.addView(item,new LinearLayout.LayoutParams(-1,-2));
      }
      dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      if(history){
        LinearLayout clearCard=ReferenceUi.modalActionCard(this);
        ReferenceUi.modalRowAction(clearCard,"trash","清空浏览历史",true,()->{
          dialog.dismiss();
          ReferenceUi.Modal confirm=new ReferenceUi.Modal(this,"清空浏览历史？").hideClose();
          confirm.body.addView(ReferenceUi.modalImpactPair(this,"将清空全部浏览历史","此环境保存的访问网址记录将被永久清除。","网站登录状态会安全保留","已登录的网站会话、Cookie 与收藏夹不受影响。"),new LinearLayout.LayoutParams(-1,-2));
          confirm.buttons("取消",confirm::dismiss,"清空",()->{confirm.dismiss();library.clearHistory();});
          confirm.show();
        });
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=dp(10);
        dialog.body.addView(clearCard,cp);
      }
    }
    dialog.buttons("关闭",dialog::dismiss,"",()->{});dialog.show();
  }

  static String providerVersion(){return CefriumEngine.providerVersion();}

  void engineInfo(){
    String fpShort=fingerprintState==null?"待确认":"v"+fingerprintState.revision;
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"独立 Chromium 内核");
    LinearLayout spec=ReferenceUi.modalGroup(this);
    LinearLayout strip=ReferenceUi.specStrip(this,new String[][]{{"引擎","Blink / V8"},{"隔离","独立 Profile"},{"指纹版本",fpShort}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
    spec.addView(strip,stp);
    ReferenceUi.modalFieldRow(spec,"内置内核",providerVersion(),true);
    d.body.addView(spec,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"说明与边界");
    LinearLayout notes=ReferenceUi.modalGroup(this);
    String[][] sections={
      {"browser","独立 Chromium 引擎","直接内置 Chromium "+CefriumEngine.chromiumVersion()+"（Cefrium "+CefriumEngine.sdkVersion()+"），不依赖手机系统 WebView。默认打开电脑版视口，支持原生双指缩放。"},
      {"shield","指纹与自检边界","原生桌面 UA / Client Hints、文档起始脚本注册与 WebRTC 禁用非代理 UDP 独立生效；Worker、OffscreenCanvas、字体、时区、硬件与 TLS 仍不宣称完整伪装。"},
      {"globe","网络与隔离范围","每个环境对应独立 CefriumProfile 数据目录与 Cookie，独立绑定应用内线路、HTTP/HTTPS/SOCKS5 代理或系统网络；下载（含 Blob 文件）走内核原生网络栈。"},
      {"lock","权限与扩展限制","摄像头、麦克风和大致位置按网站逐次授权。Chrome 商店 .crx 扩展暂不支持。"}
    };
    for(String[] s:sections)ReferenceUi.modalTopicItem(notes,s[0],s[1],s[2]);
    d.body.addView(notes,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"",()->{});d.show();
  }

  void sitePermissions(){
    Tab tab=selected;if(tab==null)return;
    CefriumBrowser view=tab.web;long navigation=tab.generation;
    boolean secure=tab.url!=null&&tab.url.startsWith("https://");
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"当前网站权限");
    LinearLayout siteCard=ReferenceUi.modalGroup(this);
    LinearLayout urlBlock=DesignUi.column(this);urlBlock.setTag("horology.spec");
    urlBlock.setPadding(dp(12),dp(12),dp(12),dp(4));
    LinearLayout urlHead=DesignUi.row(this);urlHead.setGravity(Gravity.CENTER_VERTICAL);urlHead.setPadding(dp(4),0,dp(4),dp(8));
    TextView urlKey=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"当前网址",ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
    urlKey.setTypeface(ReferenceUi.TYPE_REGULAR);
    urlHead.addView(urlKey,new LinearLayout.LayoutParams(0,-2,1));
    urlHead.addView(ReferenceUi.microTag(this,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlBlock.addView(urlHead,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout urlWell=DesignUi.column(this);urlWell.setBackground(new ReferenceUi.RecessedBoxDrawable(this,12f));
    urlWell.setPadding(dp(12),dp(9),dp(12),dp(9));
    TextView urlVal=ReferenceUi.mono(ReferenceUi.workspaceText(this,tab.url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    urlVal.setTextIsSelectable(true);
    urlWell.addView(urlVal,new LinearLayout.LayoutParams(-1,-2));
    urlBlock.addView(urlWell,new LinearLayout.LayoutParams(-1,-2));
    siteCard.addView(urlBlock,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout posture=ReferenceUi.permissionPostureStrip(this,new String[][]{{"摄像头","按次确认"},{"麦克风","按次确认"},{"大致位置","按次确认"}});
    LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.setMargins(dp(12),dp(4),dp(12),dp(2));
    siteCard.addView(posture,pp);
    LinearLayout policyRow=ReferenceUi.modalFieldRow(siteCard,"授权策略","摄像头、麦克风和大致位置在网站请求时逐次确认；系统授权不等于自动允许网站。",false);
    if(policyRow.getChildCount()>1&&policyRow.getChildAt(1) instanceof TextView){
      TextView pv=(TextView)policyRow.getChildAt(1);
      pv.setTextColor(ReferenceUi.secondaryInk());pv.setTypeface(ReferenceUi.TYPE_REGULAR);
      pv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);ReferenceUi.prose(pv);
    }
    d.body.addView(siteCard,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout warn=ReferenceUi.modalWarning(this,"info","结束网页会丢失未提交输入","结束当前网页可停止此页已开始的媒体访问；未提交的网页输入可能丢失。");
    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.topMargin=dp(10);
    d.body.addView(warn,wp);
    d.buttons("返回",d::dismiss,"结束网页并重载",()->{
      d.dismiss();
      if(!pageNavigationCurrent(tab,view,tab,navigation)){message("网页已变化，请重新打开当前网站权限");return;}
      exitFullscreenMode();
      if(!pageNavigationCurrent(tab,view,tab,navigation))return;
      retire(tab);tab.savedNavigation=null;showSelected();updateChrome();
    });
    d.show();
  }

  void defaultBrowser(){try{if(Build.VERSION.SDK_INT>=29){android.app.role.RoleManager roles=getSystemService(android.app.role.RoleManager.class);if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)){if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)){message("当前已是系统默认浏览器");return;}startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),0x2800);return;}}startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));}catch(ActivityNotFoundException unavailable){message("请在系统设置中选择默认浏览器");}}

  void external(String url){
    Uri uri;try{uri=Uri.parse(url);}catch(RuntimeException invalid){return;}String scheme=uri.getScheme();
    if(!"mailto".equalsIgnoreCase(scheme)&&!"tel".equalsIgnoreCase(scheme)&&!"sms".equalsIgnoreCase(scheme)){message("已阻止此链接类型");return;}
    ReferenceUi.Modal d=new ReferenceUi.Modal(this,"打开外部应用？").hideClose();
    LinearLayout card=ReferenceUi.modalGroup(this);card.setPadding(dp(14),dp(12),dp(14),dp(12));
    LinearLayout head=DesignUi.row(this);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(2),0,dp(2),dp(8));
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(this,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(ReferenceUi.microTag(this,scheme.toUpperCase(java.util.Locale.ROOT),2),new LinearLayout.LayoutParams(-2,-2));
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(this);well.setBackground(new ReferenceUi.RecessedBoxDrawable(this,12f));
    well.setPadding(dp(12),dp(10),dp(12),dp(10));
    TextView target=ReferenceUi.mono(ReferenceUi.workspaceText(this,url,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),false));
    target.setTextIsSelectable(true);
    well.addView(target,new LinearLayout.LayoutParams(-1,-2));
    card.addView(well,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"将交给手机中对应的外部应用处理此链接。");
    d.buttons("取消",d::dismiss,"打开",()->{d.dismiss();try{startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}catch(ActivityNotFoundException missing){message("没有可以打开此链接的应用");}});
    d.show();
  }

  void openAddressDialog(){
    if(destroyed||isFinishing())return;
    if(addressDialog!=null&&addressDialog.isShowing()){
      if(addressEditor!=null){addressEditor.requestFocus();addressEditor.selectAll();}
      return;
    }
    String currentUrl=selected!=null&&selected.url!=null?selected.url:BrowserPreferences.home(this);
    LinearLayout box=DesignUi.column(this);box.setPadding(dp(18),dp(8),dp(18),dp(12));
    EditText input=DesignUi.input(box,"",currentUrl,"输入网址或搜索内容");
    input.setContentDescription("网址或搜索");
    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
    input.setSingleLine(true);
    input.setImeOptions(EditorInfo.IME_ACTION_GO|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    TextView err=DesignUi.text(this,"",13,DesignUi.RED);
    err.setVisibility(View.GONE);
    err.setPadding(dp(2),dp(8),dp(2),0);
    err.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    box.addView(err);
    AlertDialog dialog=AppAppearance.dialog(this).setTitle("打开网址").setView(box)
        .setPositiveButton("前往",null).setNeutralButton("主页",null).setNegativeButton("取消",null).create();
    addressDialog=dialog;addressEditor=input;
    Runnable submit=()->{
      if(destroyed||isFinishing()||addressDialog!=dialog||!dialog.isShowing())return;
      try{
        String raw=input.getText().toString();
        String target=BrowserAddressPolicy.normalizeInput(raw.trim().isEmpty()?BrowserPreferences.home(this):raw);
        dialog.dismiss();
        go(target);
      }catch(IllegalArgumentException invalid){
        err.setText(invalid.getMessage());
        err.setVisibility(View.VISIBLE);
      }
    };
    if(dialog.getWindow()!=null){
      dialog.getWindow().setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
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
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->submit.run());
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{input.setText(BrowserPreferences.home(this));submit.run();});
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
  void share(){try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,selected.url),"分享网址"));}catch(ActivityNotFoundException missing){message("暂无可用的分享应用");}}
  void focusAddress(){openAddressDialog();}
  void hideKeyboard(){
    if(findText!=null)findText.clearFocus();
    if(root!=null)root.requestFocus();
    IBinder token=root!=null?root.getWindowToken():null;
    if(token!=null){
      InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
      if(imm!=null)imm.hideSoftInputFromWindow(token,0);
    }
  }
  void closeFind(){
    if(findBar==null)return;
    boolean wasVisible=findBar.getVisibility()==View.VISIBLE;
    findBar.setVisibility(View.GONE);
    lastFindQuery="";findAutoFocused=false;
    if(findText!=null)findText.setText("");
    if(findCount!=null)findCount.setText("");
    if(web()!=null&&!web().isClosed())try{web().stopFinding(true);}catch(RuntimeException ignored){}
    if(wasVisible){hideKeyboard();updateBrowserBar();}
  }
  void exitFullscreenMode(){if(!fullscreenMode)return;fullscreenMode=false;if(web()!=null&&!web().isClosed())try{web().exitFullscreen();}catch(RuntimeException ignored){}updateBrowserBar();}

  @Override protected void onActivityResult(int request,int result,Intent data){
    if(fingerprintFileResult(request,result,data))return;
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
    foreground=true;
    AppPrefs.maintainCache(this);
    loadFingerprintState();
    runtime.refresh();
    if(pausedAtMono>0&&SystemClock.elapsedRealtime()-pausedAtMono>=15000L){
      runtime.probeAfterWake();
    }
    pausedAtMono=0;
    syncDarkMode();
    if(web()!=null&&!web().isClosed())try{web().setPageVisible(true);web().onResume();}catch(RuntimeException ignored){}
    if(permissions!=null)permissions.resume();
    fingerprintMain.removeCallbacks(networkTick);
    networkTick.run();
    showRequestedDiagnostics();
  }

  @Override protected void onStop(){if(permissions!=null)permissions.stopped();super.onStop();}

  void saveCookies(){
    if(!createdSurface||runtime==null)return;
    CefriumProfile p=runtime.profile();
    if(p!=null)try{p.getCookieManager().flush(()->{});}catch(RuntimeException ignored){}
  }

  @Override protected void onPause(){
    pausedAtMono=SystemClock.elapsedRealtime();
    if(runtime!=null&&!closingBrowser)publishHeartbeat(runtime.allowed(),runtime.status(),true);
    foreground=false;fingerprintMain.removeCallbacks(networkTick);invalidateFingerprintObservation();
    if(selected!=null)retireFingerprintBinding(selected);
    exitFullscreenMode();
    boolean choosingFile=files!=null&&files.pending!=null;
    if(!choosingFile&&web()!=null&&!web().isClosed())try{web().setPageVisible(false);web().onPause();}catch(RuntimeException ignored){}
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
        case KeyEvent.KEYCODE_F:findBar.setVisibility(View.VISIBLE);findText.requestFocus();return true;
        case KeyEvent.KEYCODE_R:reloadOrStop();return true;
      }
    }
    return super.dispatchKeyEvent(event);
  }

  @Override protected void onDestroy(){
    clearHeartbeat();destroyed=true;
    if(untrackSession!=null){untrackSession.run();untrackSession=null;}
    dismissAddressDialog();
    if(zoomDialog!=null){try{zoomDialog.dismiss();}catch(RuntimeException ignored){}zoomDialog=null;}
    if(toolsPanel!=null)toolsPanel.panel.dismiss();
    if(networkUi!=null)networkUi.close();
    fingerprintStateReady=false;invalidateFingerprintObservation();exitFullscreenMode();
    saveCookies();
    if(runtime!=null)runtime.close();
    for(Tab tab:tabs)retire(tab);
    if(permissions!=null)permissions.close();
    if(files!=null)files.destroy();
    fingerprintMain.removeCallbacksAndMessages(null);
    if(fingerprintJobs!=null)fingerprintJobs.close();
    super.onDestroy();
  }
}
