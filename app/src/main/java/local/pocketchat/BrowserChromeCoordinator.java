package local.pocketchat;

import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.cefrium.CefriumBrowser;
import java.util.ArrayList;
import local.pocketchat.BrowserActivity.Tab;

final class BrowserChromeCoordinator {
  private final BrowserActivity host;
  private boolean topBarAutoHidden;
  private int expandedTopBarHeightPx;
  private Boolean lastSyncedDarkMode;
  private int lastChromeCanvas;
  private String cachedEnvironmentName="";
  private String lastAddressTooltip="",lastWindowsTooltip="";
  private int lastAddressScheme=-1;

  BrowserChromeCoordinator(BrowserActivity host) { this.host = host; }

  void buildUi(){
    host.root=DesignUi.column(host);host.root.setBackgroundColor(ReferenceUi.canvasBg());host.root.setClipChildren(false);host.root.setClipToPadding(false);
    host.address=DesignUi.button(host,"网址或搜索",false,host::openAddressDialog);
    host.address.setAllCaps(false);
    BrowserToolbarUi.address(host.address);
    host.address.setPadding(host.dp(12),host.dp(8),host.dp(14),host.dp(8));
    GlassMotion.press(host.address,false);
    LinearLayout topHeader=DesignUi.column(host);topHeader.setClipChildren(false);topHeader.setClipToPadding(false);
    int initBarH=host.dp(42+Math.round(Math.max(0f,host.getResources().getConfiguration().fontScale-1f)*28f));
    expandedTopBarHeightPx=initBarH;
    host.topBar=DesignUi.row(host);host.topBar.setGravity(Gravity.CENTER_VERTICAL);host.topBar.setMinimumHeight(initBarH);host.topBar.setClipChildren(false);host.topBar.setClipToPadding(false);
    host.environmentName=ReferenceUi.text(host,cachedEnvironmentName,14,DesignUi.GLASS_INK,true);ReferenceUi.readable(host.environmentName);ReferenceUi.single(host.environmentName);
    host.environmentName.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    host.environmentName.setMinWidth(host.dp(84));host.environmentName.setMaxWidth(host.dp(164));host.environmentName.setMinHeight(host.dp(36));host.environmentName.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);host.environmentName.setPadding(host.dp(12),host.dp(5),host.dp(13),host.dp(5));
    syncEnvironmentIcon();
    host.environmentName.setBackground(DesignUi.glass(host,18));GlassMotion.press(host.environmentName,false);
    host.environmentTouch=new BrowserToolbarUi.EnvironmentButton(host,host.environmentName,host::openEnvironmentsHome,()->EnvironmentSwitcherUi.show(host));
    host.environmentTouch.setContentDescription("当前环境："+host.environmentName.getText()+"，点按回到环境页，长按切换环境");
    host.environmentTouch.setTooltipText(host.environmentName.getText()+" · 点按回环境页 · 长按切换");
    host.networkUi=new ChromiumNetworkUi(host);host.networkLine=host.networkUi.row;
    host.topBar.addView(host.chrome.header(),new LinearLayout.LayoutParams(-1,-1));
    topHeader.addView(host.topBar,new LinearLayout.LayoutParams(-1,initBarH));
    host.networkDivider=new View(host);host.networkDivider.setBackgroundColor(ReferenceUi.dividerColor());host.networkDivider.setAlpha(0.55f);host.networkDivider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    topHeader.addView(host.networkDivider,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(host,0.5f)))));
    host.identityHeader=topHeader;host.networkBand=null;host.root.addView(topHeader,new LinearLayout.LayoutParams(-1,-2));
    host.congestionBar=DesignUi.row(host);
    host.congestionBar.setGravity(Gravity.CENTER_VERTICAL);
    host.congestionBar.setPadding(host.dp(12),host.dp(6),host.dp(8),host.dp(6));
    host.congestionBar.setBackgroundColor(ReferenceUi.tone(0xfffff6e6,0xff2b2214));
    host.congestionText=ReferenceUi.crisp(ReferenceUi.workspaceText(host,"",12,ReferenceUi.amberInk(),false));
    host.congestionText.setMaxLines(2);
    host.congestionText.setEllipsize(TextUtils.TruncateAt.END);
    host.congestionBar.addView(host.congestionText,new LinearLayout.LayoutParams(0,-2,1));
    host.congestionSwitchBtn=new Button(host);
    host.congestionSwitchBtn.setAllCaps(false);
    host.congestionSwitchBtn.setText("一键切换");
    host.congestionSwitchBtn.setTextSize(12);
    host.congestionSwitchBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    host.congestionSwitchBtn.setTextColor(android.graphics.Color.WHITE);
    host.congestionSwitchBtn.setMinHeight(host.dp(32));
    host.congestionSwitchBtn.setMinimumHeight(host.dp(32));
    host.congestionSwitchBtn.setPadding(host.dp(12),host.dp(4),host.dp(12),host.dp(4));
    host.congestionSwitchBtn.setBackground(ReferenceUi.surface(host,ReferenceUi.activeChipSolid(),16,android.graphics.Color.TRANSPARENT));
    ReferenceUi.attachPressScale(host.congestionSwitchBtn,0.95f);
    LinearLayout.LayoutParams swLp=new LinearLayout.LayoutParams(-2,-2);swLp.setMarginStart(host.dp(8));
    host.congestionBar.addView(host.congestionSwitchBtn,swLp);
    Button dismissCongestion=ReferenceUi.iconButton(host,"close","暂不提示",()->{if(host.networkUi!=null)host.networkUi.snoozeCongestion();});
    host.congestionBar.addView(dismissCongestion,new LinearLayout.LayoutParams(host.dp(36),host.dp(36)));
    host.congestionBar.setVisibility(View.GONE);
    host.root.addView(host.congestionBar,new LinearLayout.LayoutParams(-1,-2));
    host.findBar=DesignUi.row(host);host.findBar.setGravity(Gravity.CENTER_VERTICAL);host.findBar.setPadding(host.dp(10),host.dp(6),host.dp(6),host.dp(6));host.findBar.setBackgroundColor(ReferenceUi.frostBg());host.findText=new EditText(host);host.findText.setSingleLine(true);host.findText.setTextSize(14.5f);host.findText.setTextColor(ReferenceUi.inkPrimary());host.findText.setHintTextColor(ReferenceUi.secondaryInk());host.findText.setBackground(new ReferenceUi.FieldWell(host));host.findText.setIncludeFontPadding(true);host.findText.setFallbackLineSpacing(true);host.findText.setMinimumHeight(host.dp(42));host.findText.setPadding(host.dp(12),host.dp(8),host.dp(12),host.dp(8));host.findText.setHint("在网页中查找");host.findText.setContentDescription("页内查找文字");host.findText.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
    host.findText.setOnEditorActionListener((view,action,event)->{if(action==EditorInfo.IME_ACTION_SEARCH||action==EditorInfo.IME_ACTION_DONE||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_DOWN){String q=host.findText.getText().toString();if(host.web()!=null&&!host.web().isClosed()&&!q.isEmpty()){host.findAutoFocused=true;host.web().find(q,true,false,true);}return true;}return false;});
    host.findCount=ReferenceUi.text(host,"",12,ReferenceUi.secondaryInk(),false);
    host.findBar.addView(host.chrome.find(),new LinearLayout.LayoutParams(-1,-2));
    host.findBar.setVisibility(View.GONE);host.root.addView(host.findBar);
    host.findText.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int n){}
      public void onTextChanged(CharSequence s,int a,int b,int c){
        CefriumBrowser bView=host.web();if(bView==null||bView.isClosed())return;
        String q=s==null?"":s.toString();
        host.lastFindQuery=q;host.findAutoFocused=false;
        if(q.isEmpty()){host.findCount.setText("");bView.stopFinding(true);}
        else bView.find(q,true,false,false);
      }
      public void afterTextChanged(Editable e){}
    });
    FrameLayout stage=new FrameLayout(host);
    host.content=new FrameLayout(host);
    host.content.setFocusable(true);
    host.content.setFocusableInTouchMode(true);
    host.content.requestFocus();
    stage.addView(host.content,new FrameLayout.LayoutParams(-1,-1));
    host.startStage=buildStartStage();
    stage.addView(host.startStage,new FrameLayout.LayoutParams(-1,-1));
    host.progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);host.progress.setMax(100);ReferenceUi.styleProgressBar(host.progress,ReferenceUi.brandAccent());host.progress.setVisibility(View.GONE);
    host.progress.setProgressTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
    stage.addView(host.progress,new FrameLayout.LayoutParams(-1,host.dp(2),Gravity.TOP));
    host.noticePill=DesignUi.row(host);
    host.noticePill.setGravity(Gravity.CENTER_VERTICAL);
    host.noticePill.setPadding(host.dp(14),host.dp(8),host.dp(14),host.dp(8));
    host.noticePill.setBackground(adaptivePillSurface(999));
    host.noticePill.setElevation(host.dp(4));
    host.noticePill.setVisibility(View.GONE);
    ReferenceUi.attachPressScale(host.noticePill,0.975f);
    host.noticeSpinner=new ProgressBar(host,null,android.R.attr.progressBarStyleSmall);
    host.noticeSpinner.setIndeterminate(true);
    host.noticeSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
    host.noticeSpinner.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    host.noticeSpinner.setVisibility(View.GONE);
    LinearLayout.LayoutParams spLp=new LinearLayout.LayoutParams(host.dp(18),host.dp(18));
    spLp.setMarginEnd(host.dp(8));
    host.noticePill.addView(host.noticeSpinner,spLp);
    host.notice=ReferenceUi.prose(ReferenceUi.workspaceText(host,"正在校验独立 Chromium 环境…",12,ReferenceUi.inkPrimary(),true));
    host.notice.setTypeface(ReferenceUi.TYPE_MEDIUM);
    host.notice.setMaxLines(2);host.notice.setEllipsize(TextUtils.TruncateAt.END);
    host.notice.setMaxWidth(host.dp(310));
    host.notice.setGravity(Gravity.CENTER_VERTICAL);
    host.notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    host.noticePill.addView(host.notice,new LinearLayout.LayoutParams(-2,-2));
    host.noticePill.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      String cur=host.notice.getText()==null?"":host.notice.getText().toString();
      if(BrowserFeedbackController.isTransientNotice(cur)){host.message("");return;}
      if(host.isRouteSuspendedShowing()&&host.runtime!=null){host.runtime.refresh(true);return;}
      if(host.selected!=null&&host.selected.rendererUnresponsive&&host.fp!=null&&host.fp.readyForSurface()&&host.runtime!=null&&host.runtime.allowed()){
        host.selected.rendererUnresponsive=false;host.selected.failed=false;host.selected.crashRecoveryCount=0;
        host.message("");host.retire(host.selected);host.selected.savedNavigation=null;host.showSelected();updateChrome();return;
      }
      if(host.selected!=null&&host.selected.failed&&host.fp!=null&&host.fp.readyForSurface()&&host.runtime!=null&&host.runtime.allowed()){
        host.selected.failed=false;host.selected.crashRecoveryCount=0;host.message("");host.reloadOrStop();return;
      }
      if(host.selected!=null)host.selected.fingerprintError="";host.loadFingerprintState();if(host.runtime!=null)host.runtime.refresh(true);
    });
    FrameLayout.LayoutParams noticeLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    noticeLp.topMargin=host.dp(10);noticeLp.leftMargin=host.dp(14);noticeLp.rightMargin=host.dp(14);
    stage.addView(host.noticePill,noticeLp);
    host.gestureHud=ReferenceUi.crisp(ReferenceUi.workspaceText(host,"",13,ReferenceUi.inkPrimary(),true));
    host.gestureHud.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    host.gestureHud.setSingleLine(true);host.gestureHud.setEllipsize(TextUtils.TruncateAt.END);
    host.gestureHud.setMaxWidth(host.dp(280));
    host.gestureHud.setPadding(host.dp(14),host.dp(8),host.dp(14),host.dp(8));
    host.gestureHud.setBackground(adaptivePillSurface(999));
    host.gestureHud.setElevation(host.dp(6));
    host.gestureHud.setClickable(false);host.gestureHud.setFocusable(false);
    host.gestureHud.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    host.gestureHud.setVisibility(View.GONE);
    FrameLayout.LayoutParams hudLp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    hudLp.bottomMargin=host.dp(14);
    stage.addView(host.gestureHud,hudLp);
    LinearLayout workspace=DesignUi.row(host);
    workspace.addView(stage,new LinearLayout.LayoutParams(0,-1,1));
    host.root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
    host.inspector=new BrowserInspector(host,workspace);
    host.content.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->host.viewport.onContentLayoutChanged(r-l,b-t));
    host.home=BrowserToolbarUi.action(host,"home","打开当前环境主页，长按切换反重力、ChatGPT、Claude、Gemini 或自定义主页",()->host.go(BrowserPreferences.home(host)));
    host.home.setLongClickable(true);
    host.home.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);BrowserSheetsUi.showHomeQuickSheet(host);return true;});
    host.home.setTooltipText("主页 · 长按快速切换网站");
    host.windows=BrowserToolbarUi.tabCountAction(host,"网页窗口",host::showTabs);
    host.tools=BrowserToolbarUi.action(host,"grid","网页工具",host::toolsSheet);
    host.menu=BrowserToolbarUi.action(host,"more","浏览器菜单",host::menu);
    host.browserBar=new BrowserToolbarUi.NavigationBar(host);
    host.root.addView(host.browserBar,new LinearLayout.LayoutParams(-1,-2));
    applyResponsiveChrome();
    host.setContentView(host.root);ReferenceUi.insets(host,host.root,host.viewport::onKeyboardVisibilityChanged,new ReferenceUi.ImeAnimationListener(){
      @Override public void onImeAnimationStart(){host.viewport.onImeAnimationStart();}
      @Override public void onImeAnimationEnd(boolean visible){host.viewport.onImeAnimationEnd(visible);}
    });
  }

  private LinearLayout buildStartStage(){
    LinearLayout wrap=DesignUi.column(host);
    wrap.setGravity(Gravity.CENTER);
    wrap.setBackgroundColor(ReferenceUi.canvasBg());
    wrap.setPadding(host.dp(24),host.dp(24),host.dp(24),host.dp(24));

    LinearLayout banner=DesignUi.row(host);
    banner.setGravity(Gravity.CENTER_VERTICAL);
    banner.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(host,16f));
    banner.setPadding(host.dp(16),host.dp(12),host.dp(18),host.dp(12));
    ImageView bDot=new ImageView(host);
    bDot.setImageDrawable(new ReferenceSurfaces.HaloDotDrawable(host,ReferenceUi.amberAccent()));
    bDot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams biLp=new LinearLayout.LayoutParams(host.dp(10),host.dp(10));biLp.setMarginEnd(host.dp(10));
    banner.addView(bDot,biLp);
    host.startStageReason=ReferenceUi.prose(ReferenceUi.workspaceText(host,"正在准备独立 Chromium 线路…",13,ReferenceUi.inkPrimary(),false));
    host.startStageReason.setTypeface(ReferenceUi.TYPE_MEDIUM);
    banner.addView(host.startStageReason,new LinearLayout.LayoutParams(-2,-2));

    wrap.addView(banner,new LinearLayout.LayoutParams(-2,-2));
    return wrap;
  }

  void syncStartStage(boolean ready,String reason){
    host.routeReady=ready;
    if(host.startStage==null)return;
    if(ready){
      if(host.startStage.getVisibility()==View.VISIBLE){
        host.startStage.animate().cancel();
        if(ReferenceUi.animationsEnabled()){
          host.startStage.animate().alpha(0f).scaleX(0.98f).scaleY(0.98f).setDuration(180).setInterpolator(ReferenceUi.SPRING_OUT).withEndAction(()->{
            if(host.routeReady&&host.startStage!=null){
              host.startStage.setVisibility(View.GONE);
              host.startStage.setAlpha(1f);host.startStage.setScaleX(1f);host.startStage.setScaleY(1f);
            }
          }).start();
        }else{
          host.startStage.setVisibility(View.GONE);
        }
      }
      return;
    }
    host.startStage.animate().cancel();
    host.startStage.setScaleX(1f);host.startStage.setScaleY(1f);
    if(host.startStageReason!=null){
      String text=reason==null||reason.trim().isEmpty()?"正在准备独立 Chromium 线路…":reason.trim();
      host.startStageReason.setText(text);
      host.startStageReason.setTextColor(ReferenceUi.inkPrimary());
    }
    if(host.startStage.getVisibility()!=View.VISIBLE){
      host.startStage.setVisibility(View.VISIBLE);
      if(ReferenceUi.animationsEnabled()){
        host.startStage.setAlpha(0f);host.startStage.setTranslationY(host.dp(10));host.startStage.setScaleX(0.985f);host.startStage.setScaleY(0.985f);
        host.startStage.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(235).setInterpolator(ReferenceUi.SPRING_OUT).start();
      }else{
        host.startStage.setAlpha(1f);host.startStage.setTranslationY(0f);
      }
    }else if(host.startStage.getAlpha()<0.99f){
      host.startStage.animate().alpha(1f).setDuration(150).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
  }

  private int themeAccentColor(){
    return AppAppearance.warm()?0xff8c4918:(AppAppearance.dark()?0xff0a84ff:0xff007aff);
  }

  private ReferenceUi.AdaptiveSurface adaptivePillSurface(int radiusDp){
    int lightBg=AppAppearance.warm()?0xf4fbf8f2:0xf2ffffff;
    int lightStroke=AppAppearance.warm()?0x2a6a482d:0x1a0f172a;
    return new ReferenceUi.AdaptiveSurface(host,radiusDp,lightBg,0xf2171a21,lightStroke,0x24ffffff,Math.max(1,host.dp(1)));
  }

  void setTopBarAutoHidden(boolean hidden){
    if(host.destroyed||host.identityHeader==null)return;
    boolean target=hidden&&host.autoHideTopBarEnabled&&!host.fullscreenMode
        &&(host.findBar==null||host.findBar.getVisibility()!=View.VISIBLE);
    if(topBarAutoHidden==target)return;
    topBarAutoHidden=target;
    host.chrome.setTopBarHidden(target);
    if(host.topBar!=null)host.topBar.animate().cancel();
    if(host.networkDivider!=null)host.networkDivider.animate().cancel();
    if(host.fullscreenMode){
      host.identityHeader.setVisibility(View.GONE);
      return;
    }
    if(target){
      if(ReferenceUi.animationsEnabled()&&host.identityHeader.getVisibility()==View.VISIBLE){
        if(host.topBar!=null){
          host.topBar.animate().alpha(0f).translationY(-host.dp(12)).setDuration(145)
              .setInterpolator(ReferenceUi.SPRING_OUT)
              .withEndAction(()->{
                if(!host.destroyed&&topBarAutoHidden&&host.identityHeader!=null){
                  host.identityHeader.setVisibility(View.GONE);
                  if(host.topBar!=null){host.topBar.setAlpha(1f);host.topBar.setTranslationY(0f);}
                  if(host.networkDivider!=null)host.networkDivider.setAlpha(0.55f);
                }
              }).start();
        }else{
          host.identityHeader.setVisibility(View.GONE);
        }
        if(host.networkDivider!=null){
          host.networkDivider.animate().alpha(0f).setDuration(120).start();
        }
      }else{
        host.identityHeader.setVisibility(View.GONE);
        if(host.topBar!=null){host.topBar.setAlpha(1f);host.topBar.setTranslationY(0f);}
        if(host.networkDivider!=null)host.networkDivider.setAlpha(0.55f);
      }
    }else{
      boolean wasGone=host.identityHeader.getVisibility()!=View.VISIBLE;
      host.identityHeader.setVisibility(View.VISIBLE);
      if(ReferenceUi.animationsEnabled()){
        if(host.topBar!=null){
          if(wasGone){host.topBar.setAlpha(0f);host.topBar.setTranslationY(-host.dp(12));}
          host.topBar.animate().alpha(1f).translationY(0f).setDuration(190)
              .setInterpolator(ReferenceUi.SPRING_OUT).start();
        }
        if(host.networkDivider!=null){
          if(wasGone)host.networkDivider.setAlpha(0f);
          host.networkDivider.animate().alpha(0.55f).setDuration(170).start();
        }
      }else{
        if(host.topBar!=null){host.topBar.setAlpha(1f);host.topBar.setTranslationY(0f);}
        if(host.networkDivider!=null)host.networkDivider.setAlpha(0.55f);
      }
    }
  }

  void updateBrowserBar(){
    if(host.inspector!=null)host.inspector.layout();
    if(host.fullscreenMode){
      if(host.topBar!=null)host.topBar.animate().cancel();
      if(host.networkDivider!=null)host.networkDivider.animate().cancel();
      if(host.identityHeader!=null)host.identityHeader.setVisibility(View.GONE);
      if(host.networkBand!=null)host.networkBand.setVisibility(View.GONE);
      if(host.browserBar!=null)host.browserBar.setVisibility(View.GONE);
      if(host.noticePill!=null)host.noticePill.setVisibility(View.GONE);
      if(host.startStage!=null)host.startStage.setVisibility(View.GONE);
      if(host.congestionBar!=null)host.congestionBar.setVisibility(View.GONE);
      if(host.findBar!=null)host.findBar.setVisibility(View.GONE);
      if(host.progress!=null)host.progress.setVisibility(View.GONE);
      return;
    }
    if(host.identityHeader!=null)host.identityHeader.setVisibility(topBarAutoHidden?View.GONE:View.VISIBLE);
    if(host.networkBand!=null)host.networkBand.setVisibility(View.VISIBLE);
    if(host.noticePill!=null&&host.notice!=null&&host.notice.getText().length()>0&&host.noticePill.getVisibility()!=View.VISIBLE)ReferenceUi.animateSlideVisibility(host.noticePill,true,-8f);
    if(host.networkUi!=null)host.networkUi.renderCongestionBar();
    if(host.progress!=null){
      if(host.selected!=null&&host.selected.loading){
        if(host.progress.getVisibility()!=View.VISIBLE)host.setLoadingProgress(Math.max(12,host.lastProgressValue>0&&host.lastProgressValue<100?host.lastProgressValue:15));
      }else if(host.progress.getVisibility()==View.VISIBLE){
        host.lastProgressValue=100;host.setLoadingProgress(100);
      }
    }
    if(host.browserBar!=null){int visible=host.keyboardVisible?View.GONE:View.VISIBLE;if(host.browserBar.getVisibility()!=visible)host.browserBar.setVisibility(visible);}
  }

  void syncDarkMode(){
    if(host.destroyed)return;
    boolean dark=AppAppearance.webDark();
    boolean changed=lastSyncedDarkMode==null||lastSyncedDarkMode!=dark;
    boolean canvasChanged=lastChromeCanvas!=ReferenceUi.canvasBg();
    if(changed||canvasChanged){
      lastChromeCanvas=ReferenceUi.canvasBg();
      lastSyncedDarkMode=dark;
      if(host.root!=null)host.root.setBackgroundColor(ReferenceUi.canvasBg());
      if(host.networkDivider!=null)host.networkDivider.setBackgroundColor(ReferenceUi.dividerColor());
      syncEnvironmentIcon();
      if(host.address!=null){BrowserToolbarUi.address(host.address);host.address.setPadding(host.dp(12),host.dp(8),host.dp(14),host.dp(8));GlassMotion.reset(host.address);}
      lastAddressScheme=-1;
      showCurrentAddress(true);
      host.chrome.syncAppearance();
      if(host.windows!=null)host.windows.invalidate();
      if(host.inspector!=null)host.inspector.refresh();
      if(host.networkUi!=null)host.networkUi.update();
      if(host.congestionBar!=null)host.congestionBar.setBackgroundColor(ReferenceUi.tone(0xfffff6e6,0xff2b2214));
      if(host.congestionText!=null)host.congestionText.setTextColor(ReferenceUi.amberInk());
      if(host.congestionSwitchBtn!=null)host.congestionSwitchBtn.setBackground(ReferenceUi.surface(host,ReferenceUi.activeChipSolid(),16,android.graphics.Color.TRANSPARENT));
      if(host.findBar!=null)host.findBar.setBackgroundColor(ReferenceUi.frostBg());
      if(host.findText!=null){host.findText.setTextColor(ReferenceUi.inkPrimary());host.findText.setHintTextColor(ReferenceUi.secondaryInk());host.findText.setBackground(new ReferenceUi.FieldWell(host));}
      if(host.findCount!=null)host.findCount.setTextColor(ReferenceUi.secondaryInk());
      if(host.progress!=null)host.progress.setProgressTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
      if(host.noticeSpinner!=null)host.noticeSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(themeAccentColor()));
      if(host.notice!=null)host.notice.setTextColor(ReferenceUi.inkPrimary());
      if(host.noticePill!=null)host.noticePill.setBackground(adaptivePillSurface(999));
      if(host.startStageReason!=null)host.startStageReason.setTextColor(ReferenceUi.inkPrimary());
      if(host.startStage!=null){host.startStage.setBackgroundColor(ReferenceUi.canvasBg());host.startStage.invalidate();}
      if(host.gestureHud!=null){
        host.gestureHud.setTextColor(ReferenceUi.inkPrimary());
        host.gestureHud.setBackground(adaptivePillSurface(999));
      }
    }
    for(Tab tab:new ArrayList<>(host.tabs)){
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

  void applyResponsiveChrome(){
    android.content.res.Configuration cfg=host.getResources().getConfiguration();
    int wDp=cfg.screenWidthDp,hDp=cfg.screenHeightDp;
    if(wDp<=0||hDp<=0){
      float d=host.getResources().getDisplayMetrics().density;
      if(d<=0f)d=1f;
      wDp=Math.round(host.getResources().getDisplayMetrics().widthPixels/d);
      hDp=Math.round(host.getResources().getDisplayMetrics().heightPixels/d);
    }
    int fontExtra=Math.round(Math.max(0f,cfg.fontScale-1f)*28f);
    int barH=host.dp(Math.max(36,BrowserOrientationPolicy.topBarHeightDp(wDp,hDp)-4)+fontExtra);
    expandedTopBarHeightPx=barH;
    if(host.topBar!=null){
      host.topBar.setMinimumHeight(barH);
      ViewGroup.LayoutParams lp=host.topBar.getLayoutParams();
      if(lp!=null&&lp.height!=barH){lp.height=barH;host.topBar.setLayoutParams(lp);}
    }
    if(host.environmentName!=null){
      host.environmentName.setMaxWidth(host.dp(BrowserOrientationPolicy.envPillMaxWidthDp(wDp)));
    }
  }

  private void syncEnvironmentIcon(){
    if(host.environmentName==null)return;
    int slot=Profiles.slot(host);
    Ui.Icon environmentIcon=new Ui.Icon(EnvironmentPresentation.glyph(slot),EnvironmentWorkspaceStyle.emblemColor(slot));
    environmentIcon.setBounds(0,0,host.dp(16),host.dp(16));
    host.environmentName.setCompoundDrawables(environmentIcon,null,null,null);
    host.environmentName.setCompoundDrawablePadding(host.dp(7));
  }

  private void showCurrentAddress(){showCurrentAddress(false);}

  private void showCurrentAddress(boolean forceRestyle){
    if(host.selected==null||host.address==null)return;
    String url=host.selected.url==null?"":host.selected.url;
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
      int sz=host.dp(14);
      lead.setBounds(0,0,sz,sz);
      host.address.setCompoundDrawables(lead,null,null,null);
      host.address.setCompoundDrawablePadding(host.dp(6));
    }
    if(BrowserStabilityPolicy.shouldRestyleAddressBar(!display.contentEquals(host.address.getText()),forceRestyle)){
      int slash=display.indexOf('/');
      if(slash>0&&slash<display.length()&&!display.equals("网址或搜索")&&!isHttp){
        android.text.SpannableString styled=new android.text.SpannableString(display);
        styled.setSpan(new android.text.style.ForegroundColorSpan(DesignUi.GLASS_MUTED),slash,display.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        host.address.setText(styled);
      }else{
        host.address.setText(display);
      }
    }
    host.address.setContentDescription("当前网址 "+url+"，点击输入网址或搜索");
  }

  void applyEnvironmentLabel(){
    if(host.environmentName!=null&&!cachedEnvironmentName.contentEquals(host.environmentName.getText()))host.environmentName.setText(cachedEnvironmentName);
    syncEnvironmentIcon();
    if(host.environmentTouch!=null){
      host.environmentTouch.setContentDescription("当前环境："+cachedEnvironmentName+"，点按回到环境页，长按切换环境");
      host.environmentTouch.setTooltipText(cachedEnvironmentName+" · 点按回环境页 · 长按切换");
    }
  }

  void updateChrome(){
    if(host.selected==null)return;
    if(host.inspector!=null)host.inspector.refresh();
    showCurrentAddress();
    if(cachedEnvironmentName.isEmpty())host.refreshEnvironmentLabel();
    String addrTip=host.selected.url==null?"":host.selected.url;
    if(!addrTip.equals(lastAddressTooltip)){lastAddressTooltip=addrTip;host.address.setTooltipText(addrTip);}
    String winTip="网页窗口 · "+host.tabs.size()+" 个标签页";
    if(!winTip.equals(lastWindowsTooltip)){lastWindowsTooltip=winTip;host.windows.setTooltipText(winTip);}
    BrowserToolbarUi.setTabCount(host.windows,host.tabs.size(),true);
    if(host.fullscreenMode){
      host.setLoadingProgress(100);
    }else if(host.selected.loading){
      if(host.progress.getVisibility()!=View.VISIBLE)host.setLoadingProgress(Math.max(12,host.lastProgressValue>0&&host.lastProgressValue<100?host.lastProgressValue:15));
    }else if(host.progress.getVisibility()==View.VISIBLE){
      host.lastProgressValue=100;
      host.setLoadingProgress(100);
    }
    CefriumBrowser current=host.web();
    boolean back=current!=null&&!current.isClosed()&&(host.selected.canGoBack||current.canGoBack());
    boolean fwd=current!=null&&!current.isClosed()&&(host.selected.canGoForward||current.canGoForward());
    host.chrome.sync();
    if(host.toolsPanel!=null)host.toolsPanel.navigationState(back,fwd,host.selected.loading);
  }

  boolean isTopBarAutoHidden(){return topBarAutoHidden;}
  void resetAutoHide(){topBarAutoHidden=false;}
  void setEnvironmentName(String name){cachedEnvironmentName=name;}
}
