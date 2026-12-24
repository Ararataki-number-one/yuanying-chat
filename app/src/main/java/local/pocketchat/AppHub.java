package local.pocketchat;

import android.content.*;
import android.view.*;
import android.widget.*;
import java.util.WeakHashMap;

/** Hosts the native management pages alongside the separate browser activity. */
final class AppHub {
  static final int CHAT=0, DOWNLOADS=1, ENVIRONMENTS=2, SETTINGS=3, NETWORK=4;
  final MainActivity a;
  final LinearLayout root,bar,workspaceBar,feedbackBar,footer;
  final TextView feedbackText;
  final View divider;
  final FrameLayout workspace;
  final GlassBackdrop panel;
  int page,settingsTab,networkTab,downloadFilter;
  String rendered="";
  private boolean feedbackError;
  private final boolean feedbackFallbackLineSpacing;
  private int markedPage=-1;private boolean markedDark,marked;
  private final WeakHashMap<ScrollView,ScrollPadding> scrollPadding=new WeakHashMap<>();
  final Button[] workspaceTabs=new Button[5];
  final NetworkWorkspaceUi networkWorkspace;
  final SettingsWorkspaceUi settingsWorkspace;
  DesignDownloads.Controller downloadController;
  View downloadScreen;
  final Runnable tick=this::updateTick;

  AppHub(MainActivity a,LinearLayout root){
    this.a=a;this.root=root;
    workspace=new FrameLayout(a);
    workspace.setClipChildren(false);workspace.setClipToPadding(false);
    panel=new GlassBackdrop(a);panel.setVisibility(View.GONE);
    workspace.addView(panel,new FrameLayout.LayoutParams(-1,-1));
    footer=DesignUi.column(a);
    footer.setClipChildren(false);footer.setClipToPadding(false);
    workspace.addView(footer,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    // Browser controls keep a measured bottom slot. Native management pages
    // retain their own five-item navigation without reparenting the browser.
    root.addView(workspace,new LinearLayout.LayoutParams(-1,-2));
    feedbackBar=DesignUi.row(a);feedbackBar.setPadding(a.dp(14),a.dp(4),a.dp(14),a.dp(4));feedbackBar.setVisibility(View.GONE);
    // Footer-based pages overlay content; the notice's empty area must not
    // activate an obscured row beneath it. The close button keeps its action.
    feedbackBar.setClickable(true);feedbackBar.setFocusable(false);
    feedbackText=DesignUi.text(a,"",13,DesignUi.TEXT);feedbackText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    feedbackFallbackLineSpacing=android.os.Build.VERSION.SDK_INT>=28&&feedbackText.isFallbackLineSpacing();
    feedbackBar.addView(feedbackText,new LinearLayout.LayoutParams(0,-2,1));
    Button close=DesignUi.button(a,"×",false,()->feedbackBar.setVisibility(View.GONE));close.setTextSize(20);close.setContentDescription("关闭提示");
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(a.dp(48),a.dp(48));cp.leftMargin=a.dp(8);feedbackBar.addView(close,cp);
    footer.addView(feedbackBar,new LinearLayout.LayoutParams(-1,-2));
    divider=new View(a);footer.addView(divider,new LinearLayout.LayoutParams(-1,0));
    bar=DesignUi.column(a);bar.setClipChildren(false);bar.setClipToPadding(false);
    workspaceBar=ReferenceUi.workspaceNav(a,CHAT,this::select,workspaceTabs);workspaceBar.setVisibility(View.GONE);
    bar.addView(workspaceBar,new LinearLayout.LayoutParams(-1,-2));
    bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    footer.addView(bar,new LinearLayout.LayoutParams(-1,-2));panel.bindControls(bar);
    footer.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)updateNativeInsets();});
    networkWorkspace=new NetworkWorkspaceUi(a,panel);settingsWorkspace=new SettingsWorkspaceUi(a,panel);mark();
  }
  void updateTick(){if(!a.active||a.destroyed||page==CHAT)return;if(page==DOWNLOADS||page==NETWORK)refresh();a.handler.postDelayed(tick,2500);}
  void select(int target){
    if(target<CHAT||target>NETWORK)return;
    if(target==ENVIRONMENTS){a.startActivity(new Intent(a,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));ReferenceUi.applyTabCrossfade(a);return;}
    if(target==DOWNLOADS){
      a.startActivity(new Intent(a,DownloadCenterActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
      ReferenceUi.applyTabCrossfade(a);
      return;
    }
    if(target==SETTINGS){
      AppSettingsActivity.openFrom(a);
      ReferenceUi.applyTabCrossfade(a);
      return;
    }
    if(target==CHAT){
      a.openBoundBrowser();ReferenceUi.applyTabCrossfade(a);return;
    }
    show(target);
  }
  void show(int target){
    int prev=page;
    if(target!=page||target==CHAT)feedbackBar.setVisibility(View.GONE);
    page=target;placeFeedback();downloadsVisible(a.active);
    workspaceMode();mark();a.handler.removeCallbacks(tick);
    if(page!=CHAT){
      a.hideKeyboard();refresh();
      if(prev!=target&&prev!=CHAT)ReferenceUi.animateContentReveal(panel,target>prev?1:-1);
      a.handler.postDelayed(tick,2500);
    }
  }
  private void workspaceMode(){
    boolean nativePage=page!=CHAT;
    LinearLayout.LayoutParams layout=(LinearLayout.LayoutParams)workspace.getLayoutParams();
    int height=nativePage?0:ViewGroup.LayoutParams.WRAP_CONTENT;float weight=nativePage?1f:0f;
    if(layout.height!=height||layout.weight!=weight){layout.height=height;layout.weight=weight;workspace.setLayoutParams(layout);}
    panel.setVisibility(nativePage?View.VISIBLE:View.GONE);panel.setGlassActive(nativePage);
  }

  private void updateNativeInsets(){
    if(page==CHAT)return;
    int footerHeight=Math.max(0,footer.getHeight());
    if(page==NETWORK&&networkWorkspace.root!=null&&networkWorkspace.root.getParent()==panel){
      networkWorkspace.setBottomInset(footerHeight);return;
    }
    if(page==SETTINGS&&settingsWorkspace.root!=null&&settingsWorkspace.root.getParent()==panel){
      settingsWorkspace.setBottomInset(footerHeight);return;
    }
    insetScrollViews(panel,footerHeight);
  }

  private void insetScrollViews(View view,int footerHeight){
    if(view.getVisibility()==View.GONE)return;
    if(view instanceof ScrollView){
      ScrollView scroll=(ScrollView)view;ScrollPadding padding=scrollPadding.get(scroll);
      if(padding==null){padding=new ScrollPadding(scroll.getPaddingBottom());scrollPadding.put(scroll,padding);}
      else if(scroll.getPaddingBottom()!=padding.applied)padding.base=scroll.getPaddingBottom();
      padding.applied=padding.base+footerHeight;
      if(scroll.getPaddingBottom()!=padding.applied)
        scroll.setPadding(scroll.getPaddingLeft(),scroll.getPaddingTop(),scroll.getPaddingRight(),padding.applied);
      if(scroll.getClipToPadding())scroll.setClipToPadding(false);
      // The outer vertical scroller owns the safe end space; nested scrollers
      // must not each add another full navigation height.
      return;
    }
    if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)insetScrollViews(group.getChildAt(i),footerHeight);}
  }

  private static final class ScrollPadding {
    int base,applied;
    ScrollPadding(int bottom){base=applied=bottom;}
  }
  void mark(){
    boolean dark=AppAppearance.dark();
    if(marked&&markedPage==page&&markedDark==dark)return;
    marked=true;markedPage=page;markedDark=dark;
    workspaceBar.setVisibility(page==CHAT?View.GONE:View.VISIBLE);
    // Keep the native scroll edge consistent outside and inside the clear lens.
    // GlassBackdrop draws only this background, never the footer's controls.
    bar.setBackground(page==CHAT?null:EnvironmentWorkspaceStyle.scrollEdge(a));
    panel.setScrollEdge(page==CHAT?null:bar);
    // Faded rows must not be activated through the empty gaps in the dock.
    bar.setClickable(page!=CHAT);bar.setFocusable(false);
    ReferenceUi.markWorkspaceNav(workspaceTabs,page);
  }
  void onAppearanceChanged(){
    marked=false;mark();
    if(networkWorkspace!=null)networkWorkspace.onAppearanceChanged();
    if(settingsWorkspace!=null)settingsWorkspace.onAppearanceChanged();
    if(downloadScreen!=null){
      downloadScreen.setBackgroundColor(ReferenceUi.BG);
      AppAppearance.apply(downloadScreen);
    }
    if(downloadController!=null)downloadController.discoveryLabels();
  }
  LinearLayout layout(String title){
    return layout(title,"",false);
  }
  LinearLayout layout(String title,boolean downloadsPage){
    return layout(title,"",downloadsPage);
  }
  LinearLayout layout(String title,String subtitle,boolean downloadsPage){
    String identity=page+"|"+settingsTab+"|"+networkTab+"|"+downloadFilter+"|"+title;int oldY=0;
    if(identity.equals(rendered)&&panel.getChildCount()>0){ViewGroup old=(ViewGroup)panel.getChildAt(0);if(old.getChildCount()>1&&old.getChildAt(1) instanceof ScrollView)oldY=old.getChildAt(1).getScrollY();}
    rendered=identity;final int restoreY=oldY;LinearLayout screen=DesignUi.screen(a),box;
    if(downloadsPage){
      screen.addView(DesignDownloads.header(a,()->{if(downloadController!=null)downloadController.toggleSearch();}),new LinearLayout.LayoutParams(-1,-2));
      FrameLayout viewport=new FrameLayout(a);viewport.setClipChildren(true);viewport.setClipToPadding(true);
      box=DesignUi.column(a);box.setPadding(a.dp(20),a.dp(4),a.dp(20),a.dp(20));
      ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setClipToPadding(false);
      scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
      viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
      ReferenceUi.attachScrollTopEdge(viewport,scroll);
      screen.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
    }else box=DesignUi.body(a,screen,title,subtitle,()->select(CHAT));
    panel.removeAllViews();panel.addView(screen,new FrameLayout.LayoutParams(-1,-1));
    placeFeedback();updateNativeInsets();
    if(screen.getChildCount()>1){
      View second=screen.getChildAt(1);
      ScrollView scroll=second instanceof ScrollView?(ScrollView)second
          :(second instanceof ViewGroup&&((ViewGroup)second).getChildCount()>0&&((ViewGroup)second).getChildAt(0) instanceof ScrollView?(ScrollView)((ViewGroup)second).getChildAt(0):null);
      if(scroll!=null)scroll.post(()->scroll.scrollTo(0,restoreY));
    }
    return box;
  }
  void action(LinearLayout box,String label,Runnable run){DesignUi.action(box,label,false,run);}
  void note(LinearLayout box,String text){DesignUi.note(box,text);}
  private void placeFeedback(){
    // Attached network/settings pages keep the existing notice beneath their
    // heading, with the original text and close action.
    boolean networkInline=page==NETWORK&&networkWorkspace.feedbackHost!=null
      &&networkWorkspace.root!=null&&networkWorkspace.root.getParent()==panel;
    boolean settingsInline=page==SETTINGS&&settingsWorkspace.feedbackHost!=null
      &&settingsWorkspace.root!=null&&settingsWorkspace.root.getParent()==panel;
    boolean inline=networkInline||settingsInline;
    LinearLayout target=networkInline?networkWorkspace.feedbackHost:settingsInline?settingsWorkspace.feedbackHost:footer;
    if(feedbackBar.getParent()==target)return;
    if(feedbackBar.getParent() instanceof ViewGroup)((ViewGroup)feedbackBar.getParent()).removeView(feedbackBar);
    LinearLayout.LayoutParams notice=new LinearLayout.LayoutParams(-1,-2);
    if(inline){notice.leftMargin=a.dp(20);notice.rightMargin=a.dp(20);notice.bottomMargin=a.dp(12);}
    target.addView(feedbackBar,0,notice);styleFeedback();
  }
  private void styleFeedback(){
    boolean inline=feedbackBar.getParent()!=footer;
    feedbackBar.setContentDescription(inline?(page==SETTINGS?"应用提示":"网络连接提示"):null);
    feedbackBar.setPadding(a.dp(14),a.dp(inline?10:4),a.dp(inline?10:14),a.dp(inline?10:4));
    feedbackText.setIncludeFontPadding(inline);
    if(android.os.Build.VERSION.SDK_INT>=28)feedbackText.setFallbackLineSpacing(inline||feedbackFallbackLineSpacing);
    feedbackText.setTextColor(inline?DesignUi.TEXT:feedbackError?DesignUi.RED:DesignUi.TEXT);
    if(inline)feedbackBar.setBackground(DesignUi.surface(a,DesignUi.CARD,20,
        feedbackError?(DesignUi.RED&0x00ffffff)|0x22000000:DesignUi.LINE));
    else feedbackBar.setBackgroundColor(AppAppearance.color(feedbackError?0xfffff1f2:0xffedf5ff));
  }
  void feedback(String message,boolean error){
    if(page==CHAT)return;feedbackError=error;feedbackText.setText(message);
    placeFeedback();styleFeedback();feedbackBar.setVisibility(View.VISIBLE);
  }
  void refresh(){mark();if(page==DOWNLOADS)downloads();if(page==SETTINGS)settings();if(page==NETWORK)networkWorkspace.show(networkTab);placeFeedback();updateNativeInsets();}
  void downloadsVisible(boolean foreground){if(downloadController!=null)downloadController.setVisible(foreground&&page==DOWNLOADS);}
  void downloads(){
    if(downloadController==null||panel.getChildCount()==0||panel.getChildAt(0)!=downloadScreen){
      LinearLayout box=layout("下载",true);downloadScreen=panel.getChildAt(0);
      downloadController=new DesignDownloads.Controller(a,box,downloadFilter,n->{downloadFilter=n;downloads();},a.nativeSavedFiles);
      if(a.downloadUiState!=null){downloadController.restoreState(a.downloadUiState);a.downloadUiState=null;}
    }else{
      if(downloadScreen!=null){downloadScreen.setBackgroundColor(ReferenceUi.BG);AppAppearance.apply(downloadScreen);}
      downloadController.discoveryLabels();
      downloadController.refresh(downloadFilter);
    }
    downloadsVisible(a.active);
  }
  void settings(){rendered="settings-workspace";settingsWorkspace.show();}
  void network(){show(NETWORK);}
  void networkFor(int slot){networkTab=0;networkWorkspace.focus(slot);select(NETWORK);}
  void text(String title,String value){ReferenceUi.message(a,title,value);}
  private void topicSheet(String title,String[][] sections){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,title).asSheet();
    LinearLayout card=ReferenceUi.modalGroup(a);
    for(String[] s:sections)ReferenceUi.modalTopicItem(card,s[0],s[1],s[2]);
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    d.show();
  }
  void about(){
    LinearLayout box=layout("关于元婴期院士","版本信息、功能说明与隐私边界",false);
    LinearLayout hero=ReferenceUi.modalGroup(a);
    hero.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(14));
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);
    ImageView mark=new ImageView(a);mark.setImageDrawable(new ReferenceUi.IconTileDrawable(a,"brand",44,false,true));
    mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(a.dp(44),a.dp(44));mp.setMarginEnd(a.dp(13));
    head.addView(mark,mp);
    LinearLayout titles=DesignUi.column(a);
    titles.addView(ReferenceUi.heroTitle(a,"元婴期院士"));
    LinearLayout statusRow=DesignUi.row(a);statusRow.setGravity(Gravity.CENTER_VERTICAL);statusRow.setPadding(0,a.dp(5),0,0);
    ImageView led=new ImageView(a);led.setImageDrawable(new ReferenceUi.HaloDotDrawable(a,ReferenceUi.greenInk()));
    led.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(10),a.dp(10));lp.setMarginEnd(a.dp(6));
    statusRow.addView(led,lp);
    TextView sub=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"独立 Chromium "+CefriumEngine.chromiumVersion(),ReferenceUi.SECONDARY_SIZE,ReferenceUi.greenInk(),false));
    sub.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    statusRow.addView(sub,new LinearLayout.LayoutParams(-2,-2));
    TextView pledge=ReferenceUi.crisp(ReferenceUi.workspaceText(a," · 零广告零遥测",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    statusRow.addView(pledge,new LinearLayout.LayoutParams(0,-2,1));
    titles.addView(statusRow,new LinearLayout.LayoutParams(-1,-2));
    head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
    hero.addView(head,new LinearLayout.LayoutParams(-1,-2));
    String abi=android.os.Build.SUPPORTED_ABIS!=null&&android.os.Build.SUPPORTED_ABIS.length>0?android.os.Build.SUPPORTED_ABIS[0]:"未知";
    LinearLayout specs=ReferenceUi.specStrip(a,new String[][]{{"版本","v"+AppVersion.name(a)},{"设备架构",abi},{"隔离","多环境独立"}});
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=a.dp(13);
    hero.addView(specs,sp);
    box.addView(hero,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(box,"帮助与说明");
    LinearLayout docs=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(docs,"info","功能介绍",false,()->topicSheet("功能介绍",new String[][]{
      {"window","多环境独立隔离","最多 8 个独立环境，支持分组、备注和收藏。"},
      {"browser","官方网页与文件传输","官方 ChatGPT 网页、图片与文件上传、下载。"},
      {"shield","固定出口与隐私自检","固定出口、隐私保护与环境自检。"}
    }));
    ReferenceUi.modalRowAction(docs,"book","使用帮助",false,()->topicSheet("使用帮助",new String[][]{
      {"new","环境创建与编辑","在环境列表新建或编辑环境。编辑页分为基本信息、网络配置、浏览器与使用偏好。"},
      {"globe","登录、网络与下载","各环境分别登录，网络页对应所属环境；应用设置管理默认入口与权限，下载页统一汇总全部文件。"},
      {"shield","保护等级与边界","保护等级改变后会重新加载连接。草稿保存不会应用设置。尚未开放的能力列在功能支持范围。"}
    }));
    ReferenceUi.modalRowAction(docs,"file","第三方许可",false,()->topicSheet("第三方许可",new String[][]{
      {"file","核心开源组件","内置 Mihomo（GPL-3.0）、Cefrium（LGPL-3.0，内嵌 Chromium "+CefriumEngine.chromiumVersion()+"）与 AndroidX 随软件保留各自许可。"}
    }));
    ReferenceUi.modalRowAction(docs,"shield","隐私说明",false,()->topicSheet("隐私说明",new String[][]{
      {"shield","零广告零遥测","没有广告或遥测。网络配置与检查基线按环境加密保存。"},
      {"globe","授权联网自检","联网自检每次需要授权，结果只覆盖对应路径。"}
    }));
    box.addView(docs,new LinearLayout.LayoutParams(-1,-2));
  }
}
