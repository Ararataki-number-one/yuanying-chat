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
  LinearLayout root,cards,selectionBar;
  TextView count,selectionCount,problem;
  Button selectionButton,visibleSelectionButton;
  Button batchGroupButton,favoriteSelectedButton,unfavoriteSelectedButton;
  Button createButton;
  LinearLayout preparation;
  boolean selecting,preparing;
  final Map<Integer,EnvironmentSpec.Identity> selectedEnvironments=new LinkedHashMap<>();
  final Set<Integer> selectedIds=Collections.unmodifiableSet(selectedEnvironments.keySet());
  final List<Integer> visibleIds=new ArrayList<>();
  final Handler handler=new Handler(Looper.getMainLooper());
  String maintenanceSignature="",emptySignature="";
  static final String SNAPSHOT_READ_PROBLEM="环境记录暂时无法读取，请稍后重试";
  boolean workspaceVisible,snapshotReadIssue;
  EnvironmentHomeSnapshot snapshot;
  EnvironmentRefreshQueue<EnvironmentHomeSnapshot> snapshotQueue;
  final java.util.concurrent.ExecutorService snapshotWorker=java.util.concurrent.Executors.newSingleThreadExecutor(r->{Thread thread=new Thread(r,"environment-workspace-read");thread.setDaemon(true);return thread;});
  LinearLayout environmentList,maintenanceRows,emptyRows,overviewHost,quickAddHost;
  String overviewSignature="",quickAddSignature="";
  GlassBackdrop backdrop;
  ScrollView workspaceScroll;
  LinearLayout workspaceContent,workspaceFooter,navigationBar;
  Object renderPositionToken;
  final Map<String,EnvironmentRow> rowViews=new LinkedHashMap<>();
  List<BrowserHomePresets.CustomSite> cachedCustomHomes=Collections.emptyList();
  final Runnable update=new Runnable(){public void run(){if(!workspaceVisible)return;if(snapshotQueue!=null)snapshotQueue.request();handler.postDelayed(this,3000);}};
  void requestSnapshot(){if(snapshotQueue!=null)snapshotQueue.request();}
  void renderCached(){if(workspaceVisible&&snapshot!=null)renderSnapshot(snapshot);}


  boolean keyboardVisible;
  int dp(int n){return DesignUi.dp(this,n);}
  void showProblem(String message){snapshotReadIssue=SNAPSHOT_READ_PROBLEM.equals(message);problem.setText(message);problem.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE);}

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    root=DesignUi.screen(this);
    root.setClipChildren(false);root.setClipToPadding(false);
    boolean largeText=getResources().getConfiguration().fontScale>=1.4f;
    LinearLayout heading=DesignUi.row(this);heading.setClipChildren(false);heading.setClipToPadding(false);heading.setPadding(dp(22),dp(14),dp(18),dp(14));
    LinearLayout headingCopy=DesignUi.column(this);
    TextView title=ReferenceUi.displayTitle(this,"环境",false);title.setContentDescription("环境管理");
    headingCopy.addView(title);
    count=ReferenceUi.tabular(workspaceText("",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));count.setPadding(0,dp(4),dp(6),0);headingCopy.addView(count);
    heading.addView(headingCopy,new LinearLayout.LayoutParams(0,-2,1));
    selectionButton=ReferenceUi.link(this,"多选",()->{ReferenceUi.hapticTick(selectionButton);setSelecting(!selecting);});selectionButton.setTextSize(ReferenceUi.ACTION_SIZE);ReferenceUi.readable(selectionButton);
    LinearLayout.LayoutParams selectionAction=new LinearLayout.LayoutParams(DesignUi.actionWidth(selectionButton,54),dp(50));selectionAction.rightMargin=dp(7);heading.addView(selectionButton,selectionAction);
    createButton=ReferenceUi.iconButton(this,"plus","新建环境",()->{ReferenceUi.hapticClick(createButton);createWindow();});
    createButton.setBackground(DesignUi.glass(this,25));GlassMotion.press(createButton,true);ReferenceUi.attachPressScale(createButton,0.92f);
    heading.addView(createButton,new LinearLayout.LayoutParams(dp(50),dp(50)));
    root.addView(heading,new LinearLayout.LayoutParams(-1,-2));

    FrameLayout workspace=new FrameLayout(this);workspace.setClipChildren(false);workspace.setClipToPadding(false);
    // Clip the scrolling source, not the floating controls. Stars fills the
    // canvas clip; an unbounded source would paint over the fixed page heading.
    FrameLayout viewport=new FrameLayout(this);viewport.setClipChildren(true);viewport.setClipToPadding(true);
    workspace.addView(viewport,new FrameLayout.LayoutParams(-1,-1));
    backdrop=new GlassBackdrop(this);backdrop.setBackground(new DesignUi.Stars(this));
    viewport.addView(backdrop,new FrameLayout.LayoutParams(-1,-1));
    workspaceScroll=new ScrollView(this);workspaceScroll.setFillViewport(true);workspaceScroll.setClipToPadding(false);
    LinearLayout box=workspaceContent=DesignUi.column(this);box.setPadding(dp(20),dp(4),dp(20),dp(20));
    workspaceScroll.addView(box,new ScrollView.LayoutParams(-1,-2));backdrop.addView(workspaceScroll,new FrameLayout.LayoutParams(-1,-1));
    ReferenceUi.attachScrollTopEdge(viewport,workspaceScroll);
    root.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
    preparation=DesignUi.progress(this,"正在创建环境…","完成后会打开新环境，请稍候。");
    preparation.setVisibility(View.GONE);DesignUi.addCard(box,preparation);
    problem=workspaceText("",ReferenceUi.BODY_SIZE,DesignUi.RED,false);problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);problem.setVisibility(View.GONE);box.addView(problem);
    cards=DesignUi.column(this);box.addView(cards);
    overviewHost=DesignUi.column(this);cards.addView(overviewHost,new LinearLayout.LayoutParams(-1,-2));
    maintenanceRows=DesignUi.column(this);cards.addView(maintenanceRows);
    environmentList=DesignUi.column(this);cards.addView(environmentList,new LinearLayout.LayoutParams(-1,-2));
    quickAddHost=DesignUi.column(this);cards.addView(quickAddHost,new LinearLayout.LayoutParams(-1,-2));
    emptyRows=DesignUi.column(this);cards.addView(emptyRows);

    workspaceFooter=DesignUi.column(this);workspaceFooter.setClipChildren(false);workspaceFooter.setClipToPadding(false);workspaceFooter.setClickable(true);
    workspace.addView(workspaceFooter,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
    selectionBar=DesignUi.column(this);
    selectionBar.setPadding(dp(14),dp(10),dp(14),dp(12));
    selectionBar.setBackground(new ReferenceUi.CardSurfaceDrawable(this,20f));
    LinearLayout selectionTools=DesignUi.row(this);
    selectionTools.setGravity(Gravity.CENTER_VERTICAL);
    selectionCount=ReferenceUi.tabular(ReferenceUi.crisp(workspaceText("",13,ReferenceUi.inkPrimary(),true)));
    selectionCount.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    selectionTools.addView(selectionCount,new LinearLayout.LayoutParams(0,-2,1));
    visibleSelectionButton=DesignUi.button(this,"全选",false,()->{ReferenceUi.hapticTick(visibleSelectionButton);selectVisible();});
    ReferenceUi.stylePill(visibleSelectionButton,false,false);
    visibleSelectionButton.setTextSize(12.5f);visibleSelectionButton.setMinHeight(dp(36));visibleSelectionButton.setMinimumHeight(dp(36));
    visibleSelectionButton.setPadding(dp(12),dp(6),dp(12),dp(6));
    visibleSelectionButton.setMaxWidth(dp(Math.max(150,(int)((getResources().getConfiguration().screenWidthDp-28)*.64f))));
    LinearLayout.LayoutParams visibleParams=new LinearLayout.LayoutParams(-2,-2);visibleParams.leftMargin=dp(8);
    selectionTools.addView(visibleSelectionButton,visibleParams);
    selectionBar.addView(selectionTools);
    LinearLayout batchActions=DesignUi.row(this);
    batchActions.setPadding(0,dp(10),0,0);
    batchGroupButton=DesignUi.button(this,"批量分组",true,()->{ReferenceUi.hapticClick(batchGroupButton);batchGroup();});
    favoriteSelectedButton=DesignUi.button(this,"收藏",false,()->{ReferenceUi.hapticClick(favoriteSelectedButton);batchFavorite(true);});
    unfavoriteSelectedButton=DesignUi.button(this,"取消收藏",false,()->{ReferenceUi.hapticClick(unfavoriteSelectedButton);batchFavorite(false);});
    ReferenceUi.stylePill(batchGroupButton,true,false);
    ReferenceUi.stylePill(favoriteSelectedButton,false,false);
    ReferenceUi.stylePill(unfavoriteSelectedButton,false,false);
    Button[] actions={batchGroupButton,favoriteSelectedButton,unfavoriteSelectedButton};
    for(int i=0;i<actions.length;i++){
      actions[i].setTextSize(13f);actions[i].setMinHeight(dp(40));actions[i].setMinimumHeight(dp(40));
      actions[i].setPadding(dp(10),dp(6),dp(10),dp(6));
      LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(largeText?DesignUi.actionWidth(actions[i],64):0,-2,largeText?0:1);
      if(i>0)params.leftMargin=dp(8);
      batchActions.addView(actions[i],params);
    }
    if(largeText){HorizontalScrollView batchScroll=new HorizontalScrollView(this);batchScroll.setHorizontalScrollBarEnabled(false);batchScroll.addView(batchActions);selectionBar.addView(batchScroll,new LinearLayout.LayoutParams(-1,-2));}
    else selectionBar.addView(batchActions);
    selectionBar.setVisibility(View.GONE);selectionBar.setClickable(true);
    LinearLayout.LayoutParams selectionParams=new LinearLayout.LayoutParams(-1,-2);
    selectionParams.setMargins(dp(20),dp(6),dp(20),dp(6));workspaceFooter.addView(selectionBar,selectionParams);
    navigationBar=DesignUi.workspaceNav(this,AppHub.ENVIRONMENTS,page->WorkspaceNavigation.selectPage(this,AppHub.ENVIRONMENTS,page),null);
    navigationBar.setBackground(EnvironmentWorkspaceStyle.scrollEdge(this));navigationBar.setClickable(true);navigationBar.setFocusable(false);
    workspaceFooter.addView(navigationBar,new LinearLayout.LayoutParams(-1,-2));
    backdrop.bindControls(navigationBar);backdrop.setScrollEdge(navigationBar);
    workspaceFooter.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)updateWorkspaceInsets();});
    setContentView(root);
    if(Build.VERSION.SDK_INT>=30)root.setFitsSystemWindows(false);
    ReferenceUi.insets(this,root,keyboard->{keyboardVisible=keyboard;if(navigationBar!=null)navigationBar.setVisibility(keyboard||selecting?View.GONE:View.VISIBLE);updateWorkspaceInsets();});
    Context workspaceContext=Profiles.global(this);
    snapshotQueue=new EnvironmentRefreshQueue<>(snapshotWorker,task->handler.post(task),()->EnvironmentHomeSnapshot.read(workspaceContext),this::acceptSnapshot,error->{if(workspaceVisible)showProblem(SNAPSHOT_READ_PROBLEM);});

    // This small workspace always shows every eligible environment. Old saved
    // searches and views must never silently hide a card on this page.
    if(state!=null){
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
  TextView workspaceText(String value,int size,int color,boolean strong){
    return ReferenceUi.workspaceText(this,value,size,color,strong);
  }
  void updateWorkspaceInsets(){
    if(workspaceContent==null||workspaceFooter==null)return;
    // Keep dock clearance inside the scrolling child. On Android 12, padding
    // on ScrollView alone can advertise accessibility overflow while its
    // touch interceptor still sees a child shorter than the outer viewport.
    int bottom=dp(20)+workspaceFooter.getHeight();
    if(workspaceContent.getPaddingBottom()!=bottom)
      workspaceContent.setPadding(dp(20),dp(4),dp(20),bottom);
  }
  int windowTop(View view){int[] point=new int[2];view.getLocationInWindow(point);return point[1];}
  int environmentContentTop(View row,ScrollView scroll){return windowTop(row)-windowTop(scroll)+scroll.getScrollY();}
  View visibleEnvironmentAnchor(){
    if(workspaceScroll==null||workspaceScroll.getScrollY()==0)return null;
    int top=windowTop(workspaceScroll),bottom=top+workspaceScroll.getHeight()-workspaceFooter.getHeight();
    for(int i=0;i<environmentList.getChildCount();i++){View row=environmentList.getChildAt(i);if(row.getVisibility()!=View.VISIBLE)continue;int y=windowTop(row);if(y+row.getHeight()>top&&y<bottom)return row;}
    return null;
  }
  void restoreEnvironmentPosition(ScrollView scroll,View anchor,int anchorTop,Object token){
    scroll.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
      @Override public boolean onPreDraw(){
        if(scroll.getViewTreeObserver().isAlive())scroll.getViewTreeObserver().removeOnPreDrawListener(this);
        if(!workspaceVisible||renderPositionToken!=token)return true;
        if(anchor!=null&&anchor.getParent()==environmentList&&anchor.getVisibility()==View.VISIBLE)
          // Content coordinates cancel any drag/fling since the snapshot. Only
          // the actual row-layout delta belongs in this compensation.
          scroll.scrollBy(0,environmentContentTop(anchor,scroll)-anchorTop);
        return true;
      }
    });
  }
  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    state.putBoolean("selecting",selecting);
    state.putIntArray("selectedIds",selectedIds.stream().mapToInt(Integer::intValue).toArray());
    state.putIntArray("selectedGenerations",selectedEnvironments.values().stream().mapToInt(id->id.generation).toArray());
    state.putStringArray("selectedEnvironmentIds",selectedEnvironments.values().stream().map(id->id.environmentId).toArray(String[]::new));
  }
  @Override protected void onResume(){super.onResume();workspaceVisible=true;if(backdrop!=null)backdrop.setGlassActive(true);renderCached();if(snapshotQueue!=null)snapshotQueue.visible(true);handler.removeCallbacks(update);handler.postDelayed(update,3000);CefriumEngine.prewarmOnIdle(this);}
  @Override protected void onPause(){workspaceVisible=false;if(backdrop!=null)backdrop.setGlassActive(false);handler.removeCallbacks(update);if(snapshotQueue!=null)snapshotQueue.visible(false);super.onPause();}
  @Override protected void onDestroy(){workspaceVisible=false;handler.removeCallbacksAndMessages(null);if(snapshotQueue!=null)snapshotQueue.close();snapshotWorker.shutdown();super.onDestroy();}
  @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);refresh();}
  @Override public void onConfigurationChanged(android.content.res.Configuration config){
    super.onConfigurationChanged(config);
    if(batchGroupButton!=null){
      ReferenceUi.stylePill(batchGroupButton,true,false);
      ReferenceUi.stylePill(favoriteSelectedButton,false,false);
      ReferenceUi.stylePill(unfavoriteSelectedButton,false,false);
      ReferenceUi.stylePill(visibleSelectionButton,false,false);
      visibleSelectionButton.setTextSize(12.5f);visibleSelectionButton.setMinHeight(dp(36));visibleSelectionButton.setMinimumHeight(dp(36));
      visibleSelectionButton.setPadding(dp(12),dp(6),dp(12),dp(6));
      for(Button b:new Button[]{batchGroupButton,favoriteSelectedButton,unfavoriteSelectedButton}){
        b.setTextSize(13f);b.setMinHeight(dp(40));b.setMinimumHeight(dp(40));b.setPadding(dp(10),dp(6),dp(10),dp(6));
      }
    }
  }
  @Override public void onBackPressed(){if(selecting){setSelecting(false);return;}super.onBackPressed();}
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
  void refresh(){requestSnapshot();renderCached();}
  void renderSnapshot(EnvironmentHomeSnapshot value){
    if(cards==null||selectionBar==null)return;
    View anchor=visibleEnvironmentAnchor();int anchorTop=anchor==null?0:environmentContentTop(anchor,workspaceScroll);
    Object positionToken=new Object();renderPositionToken=positionToken;
    JSONArray rows=value.rows;Set<Integer> running=value.running;long now=System.currentTimeMillis();
    Map<Integer,EnvironmentSpec.Identity> created=new HashMap<>();
    List<JSONObject> ordered=new ArrayList<>();
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);if(!EnvironmentWorkspacePolicy.eligible(row))continue;
      ordered.add(row);EnvironmentSpec.Identity identity=selectionIdentity(row);
      if(identity!=null)created.put(identity.slot,identity);
    }
    selectedEnvironments.entrySet().removeIf(entry->!entry.getValue().equals(created.get(entry.getKey())));
    String previousMaintenance=maintenanceSignature;renderMaintenance(rows);
    cachedCustomHomes=BrowserPreferences.customHomeSites(this);
    boolean structure=!previousMaintenance.equals(maintenanceSignature);
    visibleIds.clear();Set<String> retained=new HashSet<>();int index=0;
    for(JSONObject row:ordered){
      String key=EnvironmentPresentation.key(row);retained.add(key);EnvironmentRow holder=rowViews.get(key);
      if(holder==null){holder=new EnvironmentRow();rowViews.put(key,holder);structure=true;}
      holder.value=row;visibleIds.add(row.optInt("slot"));holder.bind(row,running,now,value.defaultSlot);
      holder.separator.setVisibility(index==0?View.GONE:View.VISIBLE);
      if(index>=environmentList.getChildCount()||environmentList.getChildAt(index)!=holder.root){
        if(holder.root.getParent()==environmentList)environmentList.removeView(holder.root);
        environmentList.addView(holder.root,index,new LinearLayout.LayoutParams(-1,-2));structure=true;
      }
      index++;
    }
    for(Iterator<Map.Entry<String,EnvironmentRow>> it=rowViews.entrySet().iterator();it.hasNext();){
      Map.Entry<String,EnvironmentRow> entry=it.next();if(!retained.contains(entry.getKey())){
        environmentList.removeView(entry.getValue().root);it.remove();structure=true;
      }
    }
    environmentList.setVisibility(visibleIds.isEmpty()?View.GONE:View.VISIBLE);
    int maintenance=0;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row.optBoolean("resetting")||row.optBoolean("deleting"))maintenance++;}
    int activeCount=0;
    for(JSONObject row:ordered)if(EnvironmentPresentation.active(row,running))activeCount++;
    setText(count,ordered.isEmpty()&&maintenance>0?maintenance+" 个环境待完成维护":ordered.size()+" 个环境 · "+activeCount+" 个运行中");
    renderOverviewStrip(ordered.size(),activeCount);
    renderQuickAddCard(ordered.size());
    if(!ordered.isEmpty())ReferenceUi.staggerReveal(cards,32,120);
    String empty=ordered.isEmpty()?(maintenance>0?"maintenance":"empty"):"";
    if(!empty.equals(emptySignature)){
      emptySignature=empty;emptyRows.removeAllViews();
      if("maintenance".equals(empty))DesignUi.note(emptyRows,"有环境等待完成维护，请点击上方继续重置或清理。");
      else if("empty".equals(empty))DesignUi.empty(emptyRows,"还没有环境","创建一个环境，打开独立的浏览器。","新建环境",this::createWindow);
    }
    updateSelectionBar(rows);
    // Only compensate actual content-layout changes; preserve the user's drag.
    if(anchor!=null&&(structure||environmentList.isLayoutRequested()||maintenanceRows.isLayoutRequested()
        ||selectionBar.getVisibility()==View.VISIBLE&&selectionBar.isLayoutRequested()))
      restoreEnvironmentPosition(workspaceScroll,anchor,anchorTop,positionToken);
  }
  private void renderOverviewStrip(int total,int activeCount){
    if(overviewHost==null)return;
    boolean show=!selecting&&total>0;
    String sig=(AppAppearance.dark()?"D|":"L|")+show+"|"+total+"|"+activeCount;
    if(sig.equals(overviewSignature))return;
    overviewSignature=sig;
    overviewHost.removeAllViews();
    if(!show){overviewHost.setVisibility(View.GONE);return;}
    overviewHost.setVisibility(View.VISIBLE);
    String rawVer=CefriumEngine.chromiumVersion();
    String majorVer=rawVer!=null&&rawVer.contains(".")?rawVer.substring(0,rawVer.indexOf('.')):(rawVer==null||rawVer.isEmpty()?"158":rawVer);

    LinearLayout hero=DesignUi.column(this);
    hero.setPadding(dp(18),dp(14),dp(18),dp(15));
    hero.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(this,22f));

    // Top metadata line + quiet status pill
    LinearLayout topRow=DesignUi.row(this);
    topRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView eyebrow=ReferenceUi.crisp(workspaceText("独立隔离工作台 · Chromium "+majorVer,12,ReferenceUi.secondaryInk(),true));
    eyebrow.setTypeface(ReferenceUi.TYPE_SEMIBOLD);eyebrow.setLetterSpacing(0.015f);
    topRow.addView(eyebrow,new LinearLayout.LayoutParams(0,-2,1));

    int statusColor=activeCount>0?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
    TextView livePill=ReferenceUi.tabular(ReferenceUi.crisp(workspaceText(activeCount>0?(activeCount+" 运行中"):"待命就绪",11,statusColor,true)));
    livePill.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    livePill.setGravity(Gravity.CENTER_VERTICAL);
    livePill.setPadding(dp(9),dp(4),dp(9),dp(4));
    livePill.setCompoundDrawables(new ReferenceSurfaces.HaloDotDrawable(this,statusColor),null,null,null);
    livePill.setCompoundDrawablePadding(dp(5));
    livePill.setBackground(new ReferenceSurfaces.AdaptiveSurface(this,999,
        activeCount>0?0x160f7344:0x0e0f172a,activeCount>0?0x2634d38b:0x16ffffff));
    topRow.addView(livePill,new LinearLayout.LayoutParams(-2,-2));
    hero.addView(topRow,new LinearLayout.LayoutParams(-1,-2));

    // Editorial metric row with tightened optical baseline
    LinearLayout metricRow=DesignUi.row(this);
    metricRow.setGravity(Gravity.BOTTOM);
    LinearLayout.LayoutParams mrLp=new LinearLayout.LayoutParams(-1,-2);mrLp.topMargin=dp(10);
    TextView bigNum=ReferenceUi.tabular(ReferenceUi.crisp(workspaceText(String.valueOf(total),26,ReferenceUi.inkPrimary(),true)));
    bigNum.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,26f);
    bigNum.setTypeface(ReferenceUi.TYPE_DISPLAY);
    metricRow.addView(bigNum,new LinearLayout.LayoutParams(-2,-2));
    TextView unit=ReferenceUi.tabular(ReferenceUi.crisp(workspaceText(" / "+Profiles.MAX+" 隔离槽位",12,ReferenceUi.secondaryInk(),false)));
    unit.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
    unit.setTypeface(ReferenceUi.TYPE_MEDIUM);
    unit.setPadding(dp(3),0,dp(8),dp(2));
    metricRow.addView(unit,new LinearLayout.LayoutParams(0,-2,1));
    TextView shieldChip=ReferenceUi.microTag(this,"17 项原生反指纹",0);
    metricRow.addView(shieldChip,new LinearLayout.LayoutParams(-2,-2));
    hero.addView(metricRow,mrLp);

    // 8-segment precision capacity bar (zero redundant CTA duplication with environment cards below)
    LinearLayout segBar=DesignUi.row(this);
    LinearLayout.LayoutParams sbLp=new LinearLayout.LayoutParams(-1,-2);sbLp.topMargin=dp(11);
    for(int i=0;i<Profiles.MAX;i++){
      View seg=new View(this);
      boolean used=i<total;
      seg.setBackground(new ReferenceSurfaces.AdaptiveSurface(this,999,
          used?0xff0067d8:0x16111827,used?0xff6da4ff:0x1cffffff));
      seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,dp(4),1);
      if(i>0)sp.setMarginStart(dp(5));
      segBar.addView(seg,sp);
    }
    hero.addView(segBar,sbLp);
    ReferenceUi.animateCapacitySegments(segBar);

    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.bottomMargin=dp(12);
    overviewHost.addView(hero,lp);
  }
  private void renderQuickAddCard(int total){
    if(quickAddHost==null)return;
    int remaining=Math.max(0,Profiles.MAX-total);
    boolean show=!selecting&&total>0&&remaining>0;
    String sig=(AppAppearance.dark()?"D|":"L|")+show+"|"+remaining;
    if(sig.equals(quickAddSignature))return;
    quickAddSignature=sig;
    quickAddHost.removeAllViews();
    if(!show){quickAddHost.setVisibility(View.GONE);return;}
    quickAddHost.setVisibility(View.VISIBLE);
    LinearLayout card=DesignUi.row(this);
    card.setGravity(Gravity.CENTER_VERTICAL);
    card.setPadding(dp(16),dp(14),dp(14),dp(14));
    card.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new ReferenceSurfaces.DashedGlassDrawable(this,20f),
        new ReferenceSurfaces.AdaptiveSurface(this,20,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
    ImageView plusIcon=new ImageView(this);
    plusIcon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(this,"plus",42,false,false));
    plusIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    card.addView(plusIcon,new LinearLayout.LayoutParams(dp(42),dp(42)));
    LinearLayout copy=DesignUi.column(this);
    copy.setPadding(dp(12),0,dp(8),0);
    TextView title=ReferenceUi.crisp(workspaceText("新建独立隔离环境",15,ReferenceUi.inkPrimary(),true));
    title.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    copy.addView(title);
    TextView sub=ReferenceUi.tabular(workspaceText("独立 Cookie · 17 项指纹防护 · 还可创建 "+remaining+" 个",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    sub.setPadding(0,dp(3),0,0);
    copy.addView(sub);
    card.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    ImageView chev=new ImageView(this);
    chev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    card.addView(chev,new LinearLayout.LayoutParams(dp(14),dp(14)));
    card.setClickable(true);card.setFocusable(true);
    card.setContentDescription("新建独立隔离环境，还可创建 "+remaining+" 个");
    ReferenceUi.attachPressScale(card,0.985f);
    card.setOnClickListener(v->{ReferenceUi.hapticClick(v);createWindow();});
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.topMargin=dp(12);
    quickAddHost.addView(card,lp);
  }
  static void setText(TextView view,String text){if(!android.text.TextUtils.equals(view.getText(),text))view.setText(text);}
  void renderMaintenance(JSONArray rows){
    JSONArray signature=new JSONArray();for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row.optBoolean("deleting")||row.optBoolean("resetting"))signature.put(new JSONArray().put(EnvironmentPresentation.key(row)).put(row.optString("name")).put(row.optBoolean("deleting")).put(row.optBoolean("resetting")));}
    if(signature.toString().equals(maintenanceSignature))return;maintenanceSignature=signature.toString();maintenanceRows.removeAllViews();
    for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);int id=row.optInt("slot");if(row.optBoolean("deleting"))DesignUi.action(maintenanceRows,"继续清理 · "+row.optString("name"),false,()->{try{startDelete(new EnvironmentSpec.Identity(id,row.optInt("generation"),row.getString("environmentId")));}catch(Exception invalid){showProblem("删除环境已变化，请刷新列表");}});else if(row.optBoolean("resetting"))DesignUi.action(maintenanceRows,"继续重置登录 · "+row.optString("name"),false,()->startReset(id,row.optInt("generation")-1,row.optString("environmentId")));}
  }
  final class EnvironmentRow {
    final LinearLayout root=DesignUi.column(WindowHomeActivity.this),card=DesignUi.card(WindowHomeActivity.this),head=DesignUi.row(WindowHomeActivity.this),details=DesignUi.row(WindowHomeActivity.this),tagsRow=DesignUi.row(WindowHomeActivity.this),actionBar=DesignUi.row(WindowHomeActivity.this);
    final View separator=new View(WindowHomeActivity.this);
    final FrameLayout checkHost=new FrameLayout(WindowHomeActivity.this);
    final View checkRing=new View(WindowHomeActivity.this);
    final ImageView checkMark=new ImageView(WindowHomeActivity.this);
    final EnvironmentWorkspaceStyle.Emblem emblem=new EnvironmentWorkspaceStyle.Emblem(WindowHomeActivity.this,false);
    final TextView name=ReferenceUi.cardTitle(WindowHomeActivity.this,""),badge=ReferenceUi.crisp(workspaceText("",ReferenceUi.STATUS_SIZE,DesignUi.MUTED,true)),network=ReferenceUi.tabular(workspaceText("",ReferenceUi.SECONDARY_SIZE,DesignUi.MUTED,false));
    final Button launchBtn,netBtn;
    JSONObject value;boolean wasChecked;
    final Button more=ReferenceUi.more(WindowHomeActivity.this,()->{ReferenceUi.hapticTick(card);if(value!=null)menu(value.optInt("slot"));});
    final EnvironmentPresentation.Binding binding=new EnvironmentPresentation.Binding();
    EnvironmentRow(){
      root.addView(separator,new LinearLayout.LayoutParams(-1,dp(12)));root.addView(card);card.setPadding(dp(16),dp(16),dp(14),dp(14));
      card.setClickable(true);card.setFocusable(true);
      ReferenceUi.attachPressScale(card,0.985f);
      card.setOnClickListener(v->{ReferenceUi.hapticTick(v);if(value!=null){if(selecting)toggleSelection(value);else openExpected(value,"chat",true);}});
      card.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);if(value!=null)toggleSelection(value);return true;});
      checkHost.setClickable(true);checkHost.setFocusable(true);
      checkHost.setOnClickListener(v->{ReferenceUi.hapticTick(v);if(value!=null)toggleSelection(value);});
      FrameLayout checkCircle=new FrameLayout(WindowHomeActivity.this);
      checkCircle.addView(checkRing,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));
      checkMark.setImageDrawable(new Ui.Icon("check",android.graphics.Color.WHITE));
      checkMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      checkCircle.addView(checkMark,new FrameLayout.LayoutParams(dp(13),dp(13),Gravity.CENTER));
      checkHost.addView(checkCircle,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER_VERTICAL|Gravity.START));
      head.setGravity(Gravity.CENTER_VERTICAL);
      head.addView(checkHost,new LinearLayout.LayoutParams(dp(30),dp(48)));head.addView(emblem,new LinearLayout.LayoutParams(dp(48),dp(48)));
      LinearLayout titles=DesignUi.column(WindowHomeActivity.this);titles.setPadding(dp(13),0,dp(4),0);
      name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
      titles.addView(name);
      tagsRow.setGravity(Gravity.CENTER_VERTICAL);
      LinearLayout.LayoutParams trLp=new LinearLayout.LayoutParams(-1,-2);trLp.topMargin=dp(6);
      titles.addView(tagsRow,trLp);
      head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));head.addView(more,new LinearLayout.LayoutParams(dp(44),dp(44)));card.addView(head);
      details.setGravity(Gravity.CENTER_VERTICAL);
      details.setPadding(dp(12),dp(9),dp(10),dp(9));
      details.setBackground(new ReferenceSurfaces.RecessedBoxDrawable(WindowHomeActivity.this,13f));
      LinearLayout.LayoutParams detLp=new LinearLayout.LayoutParams(-1,-2);detLp.topMargin=dp(12);
      network.setMaxLines(1);network.setEllipsize(TextUtils.TruncateAt.END);network.setPadding(0,0,dp(8),0);
      Ui.Icon globe=new Ui.Icon("globe",ReferenceUi.secondaryInk());globe.setBounds(0,0,dp(13),dp(13));
      network.setCompoundDrawables(globe,null,null,null);network.setCompoundDrawablePadding(dp(6));
      details.addView(network,new LinearLayout.LayoutParams(0,-2,1));
      badge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      badge.setPadding(dp(8),dp(4),dp(8),dp(4));badge.setCompoundDrawablePadding(dp(5));badge.setGravity(Gravity.CENTER);
      details.addView(badge);card.addView(details,detLp);

      actionBar.setGravity(Gravity.CENTER_VERTICAL);
      launchBtn=DesignUi.button(WindowHomeActivity.this,"进入浏览 ↗",false,()->{
        ReferenceUi.hapticClick(card);
        if(value!=null)openExpected(value,"chat",true);
      });
      launchBtn.setAllCaps(false);launchBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);
      launchBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);launchBtn.setSingleLine(true);
      launchBtn.setMinHeight(dp(38));launchBtn.setMinimumHeight(dp(38));
      launchBtn.setPadding(dp(12),dp(6),dp(12),dp(6));
      ReferenceUi.attachPressScale(launchBtn,0.965f);NativeControls.markPrepared(launchBtn);
      actionBar.addView(launchBtn,new LinearLayout.LayoutParams(0,dp(38),1));

      netBtn=DesignUi.button(WindowHomeActivity.this,"配置线路",false,()->{
        ReferenceUi.hapticTick(card);
        if(value!=null)openWindow(value.optInt("slot"),"network");
      });
      netBtn.setAllCaps(false);netBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);
      netBtn.setTypeface(ReferenceUi.TYPE_MEDIUM);netBtn.setSingleLine(true);
      netBtn.setMinHeight(dp(38));netBtn.setMinimumHeight(dp(38));
      netBtn.setPadding(dp(14),dp(6),dp(14),dp(6));
      ReferenceUi.attachPressScale(netBtn,0.965f);NativeControls.markPrepared(netBtn);
      LinearLayout.LayoutParams nbLp=new LinearLayout.LayoutParams(-2,dp(38));nbLp.setMarginStart(dp(8));
      actionBar.addView(netBtn,nbLp);
      LinearLayout.LayoutParams abLp=new LinearLayout.LayoutParams(-1,-2);abLp.topMargin=dp(10);
      card.addView(actionBar,abLp);
    }
    private void addMetaTag(String text,int tone){
      TextView tag=ReferenceUi.microTag(WindowHomeActivity.this,text,tone);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
      if(tagsRow.getChildCount()>0)lp.setMarginStart(dp(5));
      tagsRow.addView(tag,lp);
    }
    void bind(JSONObject row,Set<Integer> running,long now,int defaultSlot){
      int id=row.optInt("slot");
      String homeUrl=BrowserPreferences.home(Profiles.context(WindowHomeActivity.this,id));
      String homeLabel=BrowserHomePresets.label(homeUrl,cachedCustomHomes);
      String stamp=(AppAppearance.dark()?"D|":"L|")+homeLabel+"|"+EnvironmentPresentation.stamp(row,running,now,defaultSlot,selecting,selectedIds.contains(id));
      if(!binding.changed(stamp))return;
      boolean active=EnvironmentPresentation.active(row,running),fresh=EnvironmentPresentation.fresh(row,now),problem=!row.optString("problem").isEmpty();
      boolean isChecked=selectedIds.contains(id);
      card.setBackground(EnvironmentWorkspaceStyle.card(WindowHomeActivity.this,id==defaultSlot,selecting&&isChecked));
      checkHost.setVisibility(selecting?View.VISIBLE:View.GONE);
      emblem.setVisibility(selecting?View.GONE:View.VISIBLE);emblem.bind(id);
      checkRing.setBackground(isChecked
          ?new ReferenceUi.AdaptiveSurface(WindowHomeActivity.this,999,0xff0067d8,0xff3b82f6)
          :new ReferenceUi.AdaptiveSurface(WindowHomeActivity.this,999,0x00000000,0x00000000,0x44111827,0x48ffffff,Math.max(1,Math.round(ReferenceUi.dpF(WindowHomeActivity.this,1.5f)))));
      checkMark.setVisibility(isChecked?View.VISIBLE:View.GONE);
      if(selecting&&isChecked&&!wasChecked)ReferenceUi.popCheck(checkMark);
      wasChecked=selecting&&isChecked;
      checkHost.setSelected(isChecked);
      checkHost.setContentDescription((isChecked?"已选择环境 ":"选择环境 ")+String.format(Locale.ROOT,"%02d",id+1)+" "+row.optString("name"));
      setText(name,row.optString("name"));name.setTextColor(ReferenceUi.inkPrimary());
      String group=row.optString("group");
      tagsRow.removeAllViews();
      if(row.optBoolean("favorite")){
        ImageView star=new ImageView(WindowHomeActivity.this);
        Ui.Icon starIcon=new Ui.Icon("star",ReferenceUi.amberAccent());
        starIcon.solid=true;
        star.setImageDrawable(starIcon);
        star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(dp(12),dp(12));slp.setMarginEnd(dp(5));
        tagsRow.addView(star,slp);
      }
      addMetaTag(String.format(Locale.ROOT,"%02d",id+1),0);
      if(id==defaultSlot)addMetaTag("默认",2);
      addMetaTag(homeLabel,0);
      if(!group.isEmpty())addMetaTag(group,0);
      addMetaTag(row.optBoolean("desktopSite")?"电脑版":"手机版",0);
      if(!row.optString("draft").isEmpty())addMetaTag("草稿",-1);
      int color=problem?ReferenceUi.redInk():active?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
      setText(badge,EnvironmentPresentation.status(row,active,fresh));badge.setTextColor(color);
      badge.setCompoundDrawables(new ReferenceSurfaces.HaloDotDrawable(WindowHomeActivity.this,color),null,null,null);
      badge.setBackground(new ReferenceSurfaces.AdaptiveSurface(WindowHomeActivity.this,10,
          problem?0x18dc2626:active?0x180f7344:0x0e0f172a,
          problem?0x28ff7a82:active?0x2834d38b:0x16ffffff));
      setText(network,networkStatus(row,active,fresh));network.setTextColor(active?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk());
      Ui.Icon globe=new Ui.Icon("globe",active?ReferenceUi.brandBlue():ReferenceUi.secondaryInk());globe.setBounds(0,0,dp(13),dp(13));
      network.setCompoundDrawables(globe,null,null,null);
      more.setVisibility(selecting?View.GONE:View.VISIBLE);more.setContentDescription("更多操作 "+row.optString("name"));
      actionBar.setVisibility(selecting?View.GONE:View.VISIBLE);
      launchBtn.setText(active?"继续浏览 ↗":"进入浏览 ↗");
      boolean primaryCard=id==defaultSlot||active;
      if(primaryCard){
        ReferenceUi.stylePill(launchBtn,true,false);
        launchBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13.5f);
        launchBtn.setMinHeight(dp(40));launchBtn.setMinimumHeight(dp(40));
        launchBtn.setPadding(dp(14),dp(6),dp(14),dp(6));
      }else{
        ReferenceUi.stylePill(launchBtn,false,false);
        launchBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13.5f);
        launchBtn.setMinHeight(dp(40));launchBtn.setMinimumHeight(dp(40));
        launchBtn.setPadding(dp(14),dp(6),dp(14),dp(6));
      }
      ReferenceUi.stylePill(netBtn,false,false);
      netBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);
      netBtn.setMinHeight(dp(40));netBtn.setMinimumHeight(dp(40));
      netBtn.setPadding(dp(14),dp(6),dp(14),dp(6));
      if(launchBtn.getLayoutParams()!=null)launchBtn.getLayoutParams().height=dp(40);
      if(netBtn.getLayoutParams()!=null)netBtn.getLayoutParams().height=dp(40);
      String metaDesc=String.format(Locale.ROOT,"%02d",id+1)+(group.isEmpty()?"":"，"+group)+(id==defaultSlot?"，默认":"")+"，主页 "+homeLabel+(row.optBoolean("desktopSite")?"，电脑版":"，手机版");
      card.setContentDescription((selecting?"选择环境：":"打开环境：")+row.optString("name")+(row.optBoolean("favorite")?"，已收藏":"")+"，"+metaDesc+"，"+network.getText()+"，"+badge.getText());
    }
  }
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
  void updateSelectionBar(JSONArray rows){
    setText(selectionButton,selecting?"完成":"多选");selectionButton.setSelected(selecting);
    if(createButton!=null)createButton.setVisibility(selecting?View.GONE:View.VISIBLE);
    if(navigationBar!=null)navigationBar.setVisibility(selecting||keyboardVisible?View.GONE:View.VISIBLE);
    ReferenceUi.animateSlideVisibility(selectionBar,selecting,14f);
    boolean hasFavorite=false,hasUnfavorite=false;
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(selectedIds.contains(row.optInt("slot"))){if(row.optBoolean("favorite"))hasFavorite=true;else hasUnfavorite=true;}
    }
    setText(selectionCount,"已选 "+selectedIds.size()+" 个");
    setText(visibleSelectionButton,!visibleIds.isEmpty()&&selectedIds.containsAll(visibleIds)?"取消全选":"全选");
    visibleSelectionButton.setEnabled(!visibleIds.isEmpty());
    batchGroupButton.setEnabled(!selectedIds.isEmpty());
    favoriteSelectedButton.setEnabled(hasUnfavorite);unfavoriteSelectedButton.setEnabled(hasFavorite);
    for(Button button:new Button[]{visibleSelectionButton,batchGroupButton,favoriteSelectedButton,unfavoriteSelectedButton})button.setAlpha(button.isEnabled()?1f:.45f);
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
  AlertDialog batchGroup(){
    if(selectedIds.isEmpty())return null;
    // Capture the selection when opening the form; later refreshes cannot widen its scope.
    List<EnvironmentSpec.Identity> selection=new ArrayList<>(selectedEnvironments.values());ProfileCatalog catalog=ProfileCatalog.get(this);
    String common=catalog.item(selection.get(0).slot).optString("group");boolean mixed=false;
    for(EnvironmentSpec.Identity identity:selection)if(!common.equals(catalog.item(identity.slot).optString("group")))mixed=true;
    LinearLayout box=DesignUi.column(this);box.setPadding(dp(20),dp(8),dp(20),dp(12));
    LinearLayout card=ReferenceUi.modalGroup(this);
    EditText group=ReferenceUi.modalInput(card,"目标分组",mixed?"":common,"最多 12 字，留空为未分组");
    group.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    group.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    box.addView(card,new LinearLayout.LayoutParams(-1,-2));
    int hidden=0;for(EnvironmentSpec.Identity identity:selection)if(!visibleIds.contains(identity.slot))hidden++;
    ReferenceUi.modalFooterNote(box,"修改已选 "+selection.size()+" 个环境"+(hidden>0?"（含筛选外 "+hidden+" 个）":"")+"。备注和配置草稿保留。");
    List<String> groups=new ArrayList<>();JSONArray rows=catalog.list();
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);String value=row.optString("group");
      if(row.optBoolean("created")&&!value.isEmpty()&&!groups.contains(value))groups.add(value);
    }
    if(!groups.isEmpty()){
      HorizontalScrollView chipScroll=new HorizontalScrollView(this);chipScroll.setHorizontalScrollBarEnabled(false);
      LinearLayout chips=DesignUi.row(this);chips.setPadding(dp(16),0,dp(16),dp(8));
      int limit=Math.min(groups.size(),5);
      List<Button> chipButtons=new ArrayList<>();
      List<String> chipValues=new ArrayList<>();
      int vInset=dp(6);
      Runnable syncChips=()->{
        String active=group.getText().toString().trim();
        for(int j=0;j<chipButtons.size();j++){
          Button b=chipButtons.get(j);String val=chipValues.get(j);
          boolean on=!val.isEmpty()&&val.equals(active);
          b.setSelected(on);
          b.setTextColor(on?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
          b.setTypeface(on?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
          ReferenceUi.crisp(b);
          ReferenceUi.AdaptiveSurface pill=on
              ?new ReferenceUi.AdaptiveSurface(this,7,0xffeef4ff,0xff1b2638,0x280067d8,0x3d6da4ff)
              :new ReferenceUi.AdaptiveSurface(this,7,0xfff6f7f9,0xff232732,0x12111827,0x18ffffff);
          b.setBackground(new android.graphics.drawable.RippleDrawable(
              android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
              new android.graphics.drawable.InsetDrawable(pill,0,vInset,0,vInset),
              new android.graphics.drawable.InsetDrawable(new ReferenceUi.AdaptiveSurface(this,7,android.graphics.Color.WHITE,android.graphics.Color.WHITE),0,vInset,0,vInset)));
          b.setPadding(dp(13),0,dp(13),0);
        }
      };
      for(int i=0;i<limit;i++){
        final String value=groups.get(i);
        Button chip=ReferenceUi.link(this,value,()->{ReferenceUi.hapticTick(group);group.setText(value);group.setSelection(value.length());});
        chip.setTextSize(ReferenceUi.ACTION_SIZE);chip.setMinHeight(dp(44));chip.setMinimumHeight(dp(44));
        chip.setPadding(dp(13),dp(8),dp(13),dp(8));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);if(i>0)cp.setMarginStart(dp(6));
        chips.addView(chip,cp);chipButtons.add(chip);chipValues.add(value);
      }
      Button clearChip=ReferenceUi.link(this,"清空分组",()->{ReferenceUi.hapticTick(group);group.setText("");});
      clearChip.setTextSize(ReferenceUi.SECONDARY_SIZE);clearChip.setTextColor(ReferenceUi.secondaryInk());
      clearChip.setMinHeight(dp(44));clearChip.setMinimumHeight(dp(44));
      clearChip.setPadding(dp(10),dp(8),dp(10),dp(8));
      LinearLayout.LayoutParams clearP=new LinearLayout.LayoutParams(-2,-2);clearP.setMarginStart(dp(6));
      chips.addView(clearChip,clearP);
      Runnable syncAll=()->{syncChips.run();clearChip.setVisibility(group.getText().toString().trim().isEmpty()?View.GONE:View.VISIBLE);};
      group.addTextChangedListener(new TextWatcher(){
        public void beforeTextChanged(CharSequence s,int a,int c,int f){}
        public void onTextChanged(CharSequence s,int a,int b,int c){syncAll.run();}
        public void afterTextChanged(Editable e){}
      });
      syncAll.run();
      chipScroll.addView(chips);card.addView(chipScroll,new LinearLayout.LayoutParams(-1,-2));
      if(groups.size()>5){
        LinearLayout pickCard=ReferenceUi.modalActionCard(this);
        ReferenceUi.modalRowAction(pickCard,"window","查看全部已有分组（"+groups.size()+"）",false,()->{
          ReferenceUi.Modal picker=new ReferenceUi.Modal(this,"已有分组").asSheet();
          LinearLayout list=ReferenceUi.modalGroup(this);
          String active=group.getText().toString().trim();
          for(String value:groups)ReferenceUi.modalChoice(list,value,"",value.equals(active),()->{group.setText(value);picker.dismiss();});
          picker.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
          picker.show();
        });
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.topMargin=dp(10);
        box.addView(pickCard,pp);
      }
    }
    AlertDialog dialog=AppAppearance.dialog(this).setTitle("批量分组").setView(box)
      .setPositiveButton("保存分组",null).setNegativeButton("取消",null).create();
    dialog.show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      ReferenceUi.hapticConfirm(v);
      int changed=catalog.group(selection,group.getText().toString());
      dialog.dismiss();finishSelectionUpdate(changed,selection.size());
    });
    return dialog;
  }
  void menu(int id){
    ProfileCatalog catalog=ProfileCatalog.get(this);
    JSONObject row=catalog.item(id);
    EnvironmentSpec.Identity shown=selectionIdentity(row);
    if(shown==null)return;
    boolean isFav=row.optBoolean("favorite");
    boolean isDef=id==AppSettings.defaultSlot(this);
    String group=row.optString("group");
    String meta="环境 "+String.format(Locale.ROOT,"%02d",id+1)+(group.isEmpty()?"":" · "+group)+(isDef?" · 默认启动":"");
    ReferenceUi.Modal panel=new ReferenceUi.Modal(this,row.optString("name")).subtitle(meta).asSheet();

    // Group 1: Environment Management
    ReferenceUi.modalSection(panel.body,"环境管理");
    LinearLayout manageGroup=ReferenceUi.modalGroup(this);
    String currentHomeUrl=BrowserPreferences.home(Profiles.context(this,id));
    BrowserHomePresets.Preset currentHomePreset=BrowserHomePresets.match(currentHomeUrl);
    String currentHomeLabel=BrowserHomePresets.label(currentHomeUrl,cachedCustomHomes);
    ReferenceUi.modalSelectorRow(manageGroup,currentHomePreset!=null?currentHomePreset.glyph:"home","默认主页",currentHomeLabel,false,()->{panel.dismiss();BrowserSettingsUi.showForEnvironment(this,shown,this::refresh);});
    ReferenceUi.modalRowAction(manageGroup,"new","编辑环境",false,()->{panel.dismiss();openWindow(id,"edit");});
    ReferenceUi.modalRowAction(manageGroup,"tag","分组与备注",false,()->{panel.dismiss();metadata(row);});
    ReferenceUi.modalRowAction(manageGroup,"star",isFav?"取消收藏":"收藏环境",false,()->{panel.dismiss();saveMenuChoice(catalog,shown,()->catalog.favorite(shown.slot,!isFav));});
    if(!isDef){
      ReferenceUi.modalRowAction(manageGroup,"window","设为默认启动环境",false,()->{panel.dismiss();saveMenuChoice(catalog,shown,()->AppSettings.defaultSlot(this,shown.slot));});
    }
    ReferenceUi.modalRowAction(manageGroup,"grid","选择此环境",false,()->{panel.dismiss();toggleSelection(row);});
    ReferenceUi.modalRowAction(manageGroup,"info","环境详情",false,()->{panel.dismiss();openExpected(row,"overview",true);});
    panel.body.addView(manageGroup,new LinearLayout.LayoutParams(-1,-2));

    // Group 2: Network, Vault & Migration
    ReferenceUi.modalSection(panel.body,"网络、凭据与迁移");
    LinearLayout opsGroup=ReferenceUi.modalGroup(this);
    ReferenceUi.modalRowAction(opsGroup,"globe","网络配置",false,()->{panel.dismiss();openWindow(id,"network");});
    ReferenceUi.modalRowAction(opsGroup,"lock","密码本与 2FA",false,()->{panel.dismiss();EnvironmentVaultUi.showForEnvironment(this,shown.slot);});
    ReferenceUi.modalRowAction(opsGroup,"backup","打包迁移 (.pcenv)",false,()->{
      panel.dismiss();
      startActivity(new Intent(this,EnvironmentConfigBackupActivity.class)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,shown.slot)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,false));
    });
    ReferenceUi.modalRowAction(opsGroup,"clipboard","复制环境配置",false,()->{panel.dismiss();copyEnvironment(row);});
    ReferenceUi.modalRowAction(opsGroup,"shortcut","固定到手机桌面",false,()->{
      panel.dismiss();
      boolean ok=EnvironmentShortcutHelper.pinEnvironmentShortcut(this,shown.slot);
      showProblem(ok?"已向系统桌面请求添加「"+row.optString("name")+"」快捷方式":"当前桌面暂不支持固定快捷方式");
    });
    panel.body.addView(opsGroup,new LinearLayout.LayoutParams(-1,-2));

    // Group 3: Maintenance & Danger Zone (clearly isolated)
    ReferenceUi.modalSection(panel.body,"维护与危险操作");
    LinearLayout dangerGroup=ReferenceUi.modalGroup(this);
    ReferenceUi.modalRowAction(dangerGroup,"refresh","重置登录数据",true,()->{panel.dismiss();resetEnvironment(row);});
    ReferenceUi.modalRowAction(dangerGroup,"trash","删除环境",true,()->{panel.dismiss();deleteEnvironment(row);});
    panel.body.addView(dangerGroup,new LinearLayout.LayoutParams(-1,-2));

    panel.show();
    ReferenceUi.staggerReveal(manageGroup,18,110);
  }
  void saveMenuChoice(ProfileCatalog catalog,EnvironmentSpec.Identity shown,ProfileCatalog.IdentityAction<Boolean> change){
    try{
      if(catalog.withIdentity(shown,change)){refresh();return;}
    }catch(Exception unavailable){}
    showProblem("环境已变化或暂时无法保存，请重新选择");
  }
  void startReset(int id,int generation,String environmentId){startActivity(new Intent(this,EnvironmentResetActivity.class).putExtra("slot",id).putExtra("confirmedGeneration",generation).putExtra("confirmedEnvironmentId",environmentId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
  private View maintenanceImpactView(String dangerTitle,String dangerDetail,String keepTitle,String keepDetail){
    LinearLayout box=DesignUi.column(this);box.setPadding(dp(20),dp(8),dp(20),dp(8));
    box.addView(ReferenceUi.modalImpactPair(this,dangerTitle,dangerDetail,keepTitle,keepDetail),new LinearLayout.LayoutParams(-1,-2));
    ScrollView scroll=new ScrollView(this);NativeControls.prepare(scroll);scroll.addView(box);return scroll;
  }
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
  void copyEnvironment(JSONObject source){
    if(preparing)return;
    ProfileCatalog catalog=ProfileCatalog.get(this);
    EnvironmentSpec.Identity expected=selectionIdentity(source);
    if(expected==null||!expected.equals(selectionIdentity(catalog.item(expected.slot)))){
      showProblem("源环境已变化，请重试");return;
    }
    JSONObject target=firstEmptySlot(catalog.list());
    if(target==null){showProblem("环境已满，请先删除不再使用的环境");return;}
    int destination=target.optInt("slot",-1),generation=target.optInt("generation",-1);

    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"复制环境配置");
    LinearLayout card=ReferenceUi.modalGroup(this);
    String label=source.optString("name");
    if(label.length()>20)label=label.substring(0,20);
    EditText name=ReferenceUi.modalInput(card,"新环境名称",label+" 副本","请输入 1–24 字名称",true);
    name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
    name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,"将复制网络线路、DoH 策略、拦截白名单、书签收藏、浏览器首页/缩放与 Chromium 指纹策略，并自动生成全新独立保护种子（不复制登录 Cookie、密码本与浏览历史）。");
    TextView copyErr=ReferenceUi.modalErrorBanner(dialog.body);
    dialog.buttons("取消",dialog::dismiss,"创建副本",()->{
      String title=name.getText().toString().trim();
      if(title.isEmpty()){ReferenceUi.fieldError(name,copyErr,"请输入 1–24 字的新环境名称。");dialog.resize();return;}
      if(preparing)return;
      ReferenceUi.hapticConfirm(dialog.root);
      preparing=true;
      dialog.dismiss();
      createButton.setEnabled(false);
      preparation.setVisibility(View.VISIBLE);
      new Thread(()->{
        String error="";
        try{
          Profiles.copyConfiguration(Profiles.context(this,expected.slot),destination,generation,expected,title);
        }catch(Exception failure){
          error=failure.getMessage()==null?"复制未完成，请重试":failure.getMessage();
        }
        String issue=error;
        handler.post(()->{
          preparing=false;
          if(isFinishing()||isDestroyed())return;
          createButton.setEnabled(true);
          preparation.setVisibility(View.GONE);
          refresh();
          if(!issue.isEmpty())showProblem(issue);
        });
      },"environment-copy").start();
    });
    dialog.show();
  }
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
  void metadata(JSONObject row){
    EnvironmentSpec.Identity expected=selectionIdentity(row);
    if(expected==null){showProblem("环境已变化，请刷新后重新选择");return;}
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"分组与备注 · "+row.optString("name"));
    LinearLayout card=ReferenceUi.modalGroup(this);
    EditText group=ReferenceUi.modalInput(card,"分组",row.optString("group"),"留空为未分组");
    EditText notes=ReferenceUi.modalInput(card,"备注",row.optString("notes"),"环境用途说明");
    group.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    notes.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
    notes.setSingleLine(false);notes.setMinLines(2);notes.setMaxLines(4);notes.setGravity(Gravity.TOP|Gravity.START);
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    TextView metaErr=ReferenceUi.modalErrorBanner(dialog.body);
    Runnable close=()->{
      boolean dirty=!group.getText().toString().equals(row.optString("group"))||!notes.getText().toString().equals(row.optString("notes"));
      if(!dirty){dialog.dismiss();return;}
      ReferenceUi.Modal confirm=new ReferenceUi.Modal(this,"保留正在填写的内容？").hideClose();
      confirm.body.addView(ReferenceUi.modalWarning(this,"file","当前修改尚未保存","继续编辑可保留本次填写；放弃修改后会退出此表单。"),new LinearLayout.LayoutParams(-1,-2));
      confirm.buttons("放弃修改",()->{confirm.dismiss();dialog.dismiss();},"继续编辑",confirm::dismiss);
      confirm.show();
    };
    dialog.cancel=close;
    dialog.buttons("取消",close,"保存",()->{
      ProfileCatalog catalog=ProfileCatalog.get(this);
      try{
        boolean saved=catalog.withIdentity(expected,()->catalog.details(expected.slot,group.getText().toString(),notes.getText().toString()));
        if(saved){ReferenceUi.hapticConfirm(dialog.root);dialog.dismiss();refresh();return;}
      }catch(Exception unavailable){}
      ReferenceUi.fieldError(notes,metaErr,"环境已变化或暂时无法保存，请重新选择。");
      dialog.resize();
    });
    dialog.show();
  }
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
    new Wizard(next.optInt("slot"),next.optInt("generation",-1)).show();
  }
  static JSONObject firstEmptySlot(JSONArray rows){
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row!=null&&!row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting"))return row;
    }
    return null;
  }
  final class Wizard {
    final int id,generation;final Dialog dialog;
    LinearLayout body,actions;TextView stepCaption,stepError;EditText name,customHomeInput;ReferenceUi.Modal exitPrompt;
    int step,prevStep=-1,sourceType,sourceSlot;String title,group="",homeUrl=BrowserPreferences.DEFAULT_URL;boolean makeDefault,desktop=true,customHomeMode;
    JSONObject selectedNetworkRow;
    EnvironmentSpec.Identity shownNetworkSource;
    Wizard(int id,int generation){
      this.id=id;this.generation=generation;title="环境 "+(id+1);sourceSlot=AppSettings.defaultSlot(WindowHomeActivity.this);
      dialog=new ThemedDialog(WindowHomeActivity.this,AppAppearance.theme()){@Override public void onBackPressed(){Wizard.this.back();}};
      dialog.setCanceledOnTouchOutside(false);
    }
    void show(){
      LinearLayout screen=DesignUi.screen(WindowHomeActivity.this);
      screen.setClipChildren(false);screen.setClipToPadding(false);
      screen.setBackgroundColor(ReferenceUi.canvasBg());
      FrameLayout viewport=new FrameLayout(WindowHomeActivity.this);viewport.setClipChildren(true);viewport.setClipToPadding(true);
      ScrollView scroll=new ScrollView(WindowHomeActivity.this);scroll.setFillViewport(true);scroll.setClipToPadding(false);NativeControls.prepare(scroll);
      body=DesignUi.column(WindowHomeActivity.this);body.setPadding(dp(16),dp(8),dp(16),dp(24));
      scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
      viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));

      FrameLayout head=ReferenceUi.horologyHeader(WindowHomeActivity.this,"创建环境","步骤 1 / 3 · 基本信息",this::back,scroll);
      // Locate the subtitle TextView inside horologyHeader so step caption updates dynamically.
      View rowChild=head.getChildCount()>2?head.getChildAt(2):null;
      if(rowChild instanceof ViewGroup){
        View titlesChild=((ViewGroup)rowChild).getChildAt(((ViewGroup)rowChild).getChildCount()-1);
        if(titlesChild instanceof ViewGroup&&((ViewGroup)titlesChild).getChildCount()>1){
          View subView=((ViewGroup)titlesChild).getChildAt(1);
          if(subView instanceof TextView){stepCaption=(TextView)subView;ReferenceUi.tabular(stepCaption);}
        }
      }
      screen.addView(head,new LinearLayout.LayoutParams(-1,-2));
      screen.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));

      LinearLayout dockHost=DesignUi.column(WindowHomeActivity.this);
      dockHost.setClipChildren(false);dockHost.setClipToPadding(false);
      dockHost.setBackground(EnvironmentWorkspaceStyle.scrollEdge(WindowHomeActivity.this));
      dockHost.setPadding(dp(16),dp(14),dp(16),dp(12));
      actions=DesignUi.row(WindowHomeActivity.this);actions.setClipChildren(false);actions.setClipToPadding(false);
      actions.setPadding(dp(6),dp(6),dp(6),dp(6));
      actions.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(WindowHomeActivity.this,20f));
      dockHost.addView(actions,new LinearLayout.LayoutParams(-1,-2));
      screen.addView(dockHost,new LinearLayout.LayoutParams(-1,-2));

      dialog.setContentView(screen);dialog.show();
      Window w=dialog.getWindow();
      if(w!=null){
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setDimAmount(0f);
        if(Build.VERSION.SDK_INT>=30){
          w.setDecorFitsSystemWindows(false);
          screen.setOnApplyWindowInsetsListener((v,ins)->{
            android.graphics.Insets safe=ins.getInsets(
                android.view.WindowInsets.Type.systemBars()
                    |android.view.WindowInsets.Type.displayCutout()
                    |android.view.WindowInsets.Type.ime());
            v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
            return ins;
          });
          screen.requestApplyInsets();
        }else{
          screen.setFitsSystemWindows(true);
        }
        w.setLayout(-1,-1);
        AppAppearance.window(w);
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ReferenceUi.canvasBg()));
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
      }
      render();
    }
    void back(){if(step>0){step--;render();}else close();}
    void close(){
      boolean dirty=!title.equals("环境 "+(id+1))||!group.isEmpty()||sourceType!=0||makeDefault||!desktop||customHomeMode||!BrowserPreferences.DEFAULT_URL.equals(homeUrl);
      if(!dirty){dialog.dismiss();return;}
      if(exitPrompt!=null&&exitPrompt.isShowing())return;
      exitPrompt=new ReferenceUi.Modal(WindowHomeActivity.this,"放弃创建环境？").hideClose();
      exitPrompt.body.addView(ReferenceUi.modalWarning(WindowHomeActivity.this,"info","未保存的环境配置将被放弃","退出后，本次填写的环境名称、分组与网络来源选择不会保存。"),new LinearLayout.LayoutParams(-1,-2));
      exitPrompt.buttons("继续填写",exitPrompt::dismiss,"放弃创建",()->{exitPrompt.dismiss();dialog.dismiss();});
      exitPrompt.show();
    }
    void render(){
      String[] stepNames={"基本信息","网络来源","确认创建"};
      int dir=prevStep<0||prevStep==step?0:(step>prevStep?1:-1);
      prevStep=step;
      if(stepCaption!=null)stepCaption.setText(getString(R.string.environment_wizard_step,step+1,stepNames.length,stepNames[step]));
      DesignUi.rebuild(body,false,()->{
        LinearLayout rail=ReferenceUi.stepRail(WindowHomeActivity.this,stepNames,step,n->{if(n<step){step=n;render();}});
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.bottomMargin=dp(12);
        body.addView(rail,tp);
        if(step==0)basic();else if(step==1)network();else summary();
      });
      if(dir!=0)ReferenceUi.animateContentReveal(body,dir);
      actions.removeAllViews();
      Button back=DesignUi.button(WindowHomeActivity.this,step==0?"取消创建":"上一步",false,()->{ReferenceUi.hapticTick(actions);this.back();});
      ReferenceUi.stylePill(back,false,false);
      Button next=DesignUi.button(WindowHomeActivity.this,step==2?"创建并打开":"下一步",true,()->{ReferenceUi.hapticClick(actions);this.next();});
      ReferenceUi.stylePill(next,true,false);
      actions.addView(back,new LinearLayout.LayoutParams(0,dp(48),1f));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1.28f);p.setMarginStart(dp(8));actions.addView(next,p);
    }
    void basic(){
      ReferenceUi.modalSection(body,"环境标识");
      LinearLayout form=ReferenceUi.modalGroup(WindowHomeActivity.this);
      name=ReferenceUi.modalInput(form,"环境名称",title,"例如：工作号、研究专用",true);
      name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
      watch(name,()->title=name.getText().toString());
      EditText input=ReferenceUi.modalInput(form,"分组",group,"最多 12 字，留空为未分组");
      input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
      input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
      watch(input,()->group=input.getText().toString().trim());
      body.addView(form,new LinearLayout.LayoutParams(-1,-2));
      stepError=ReferenceUi.modalErrorBanner(body);
      ReferenceUi.modalSection(body,"默认主页");
      LinearLayout presetGrid=BrowserSettingsUi.buildBuiltInGrid(
          WindowHomeActivity.this,
          customHomeMode?"":homeUrl,
          preset->{customHomeMode=false;homeUrl=preset.url;render();});
      body.addView(presetGrid,new LinearLayout.LayoutParams(-1,-2));

      LinearLayout customCard=ReferenceUi.modalGroup(WindowHomeActivity.this);
      LinearLayout.LayoutParams ccLp=new LinearLayout.LayoutParams(-1,-2);ccLp.topMargin=dp(8);
      ReferenceUi.modalChoice(customCard,"自定义主页网址",
          customHomeMode&&!homeUrl.trim().isEmpty()?homeUrl.trim():"输入任意公共 HTTP/HTTPS 网址作为启动页",
          customHomeMode,()->{
            if(!customHomeMode){
              customHomeMode=true;
              if(BrowserHomePresets.isBuiltIn(homeUrl))homeUrl="";
              render();
            }
          });
      if(customHomeMode){
        customHomeInput=ReferenceUi.mono(ReferenceUi.modalInput(customCard,"网址",homeUrl,"例如：https://deepseek.com/"));
        customHomeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
        customHomeInput.setSingleLine(true);
        customHomeInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        customHomeInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});
        watch(customHomeInput,()->homeUrl=customHomeInput.getText().toString().trim());
      }else{
        customHomeInput=null;
      }
      body.addView(customCard,ccLp);

      ReferenceUi.modalSection(body,"网页显示方式");
      LinearLayout modeCard=ReferenceUi.modalGroup(WindowHomeActivity.this);
      ReferenceUi.modalChoice(modeCard,"手机版网站","适合单手阅读与快速回复",!desktop,()->{desktop=false;render();});
      ReferenceUi.modalChoice(modeCard,"电脑版网站","展示电脑版网页，支持双指缩放",desktop,()->{desktop=true;render();});
      body.addView(modeCard,new LinearLayout.LayoutParams(-1,-2));
    }
    void watch(EditText input,Runnable changed){input.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int c,int f){}
      public void onTextChanged(CharSequence s,int a,int b,int c){changed.run();}
      public void afterTextChanged(Editable e){}
    });}
    void network(){
      String[] choices={"使用默认环境的网络设置","使用其他环境的网络设置","自己配置网络"};
      String[] hints={"沿用当前默认环境的线路与代理规则","从已有环境复制已保存的网络配置","创建完成后自行选择或配置线路"};
      ReferenceUi.modalSection(body,"网络配置来源");
      LinearLayout choicesBox=ReferenceUi.modalGroup(WindowHomeActivity.this);
      for(int i=0;i<choices.length;i++){
        final int n=i;
        ReferenceUi.modalChoice(choicesBox,choices[i],hints[i],sourceType==i,()->{sourceType=n;render();});
      }
      body.addView(choicesBox,new LinearLayout.LayoutParams(-1,-2));
      if(sourceType==1){
        JSONArray rows=ProfileCatalog.get(WindowHomeActivity.this).list();
        List<JSONObject> sources=new ArrayList<>();
        int selected=0;
        for(int i=0;i<rows.length();i++){
          JSONObject row=rows.optJSONObject(i);
          EnvironmentSpec.Identity identity=selectionIdentity(row);
          if(identity==null)continue;
          if(identity.slot==sourceSlot)selected=sources.size();
          sources.add(row);
        }
        selectNetworkSource(sources,selected);
        if(!sources.isEmpty()){
          ReferenceUi.modalSection(body,"选择来源环境");
          LinearLayout sourceCard=ReferenceUi.modalGroup(WindowHomeActivity.this);
          for(int i=0;i<sources.size();i++){
            final int pos=i;JSONObject row=sources.get(i);String label=row.optString("name");
            ReferenceUi.modalChoice(sourceCard,label,row.optString("group"),label,true,selected==i,()->{selectNetworkSource(sources,pos);render();});
          }
          body.addView(sourceCard,new LinearLayout.LayoutParams(-1,-2));
        }
      }
      ReferenceUi.modalFooterNote(body,"只复制网络设置，账号需要在新环境单独登录。");
    }
    void selectNetworkSource(List<JSONObject> sources,int position){
      selectedNetworkRow=position>=0&&position<sources.size()?sources.get(position):null;
      sourceSlot=selectedNetworkRow==null?-1:selectedNetworkRow.optInt("slot",-1);
    }
    void summary(){
      ReferenceUi.modalSection(body,"配置核对");
      LinearLayout card=ReferenceUi.modalGroup(WindowHomeActivity.this);
      String slotTag="槽 "+((id+1)<10?"0":"")+(id+1);
      String homeLabel=BrowserHomePresets.label(homeUrl,cachedCustomHomes);
      LinearLayout strip=ReferenceUi.specStrip(WindowHomeActivity.this,new String[][]{{"环境槽位",slotTag},{"默认主页",homeLabel},{"网页显示",BrowserDisplay.label(desktop)}});
      LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
      card.addView(strip,stp);
      ReferenceUi.modalFieldRow(card,"环境名称",title,false);
      ReferenceUi.modalFieldRow(card,"主页地址",BrowserHomePresets.summary(homeUrl,cachedCustomHomes),false);
      if(!group.isEmpty())ReferenceUi.modalFieldRow(card,"分组",group,false);
      JSONObject source=null;
      if(sourceType==0){
        int defaultSlot=AppSettings.defaultSlot(WindowHomeActivity.this);
        if(defaultSlot>=0)source=ProfileCatalog.get(WindowHomeActivity.this).item(defaultSlot);
      }else if(sourceType==1){
        source=selectedNetworkRow;
      }
      shownNetworkSource=selectionIdentity(source);
      ReferenceUi.modalFieldRow(card,"网络来源",sourceType==2?"创建后手动配置":shownNetworkSource==null?"来源环境暂不可用":source.optString("name"),false);
      body.addView(card,new LinearLayout.LayoutParams(-1,-2));
      ReferenceUi.modalSection(body,"启动偏好");
      LinearLayout prefCard=ReferenceUi.modalActionCard(WindowHomeActivity.this);
      Switch selected=ReferenceUi.modalSwitchRow(prefCard,"设为默认环境",makeDefault);
      selected.setOnCheckedChangeListener((b,c)->makeDefault=c);
      body.addView(prefCard,new LinearLayout.LayoutParams(-1,-2));
      ReferenceUi.modalFooterNote(body,sourceType==2?"创建后会打开网络配置页。保存网络方式后，即可打开「"+homeLabel+"」。":"创建后将沿用所选网络打开「"+homeLabel+"」，请单独登录账号。");
    }
    void next(){
      if(step==0){
        if(title.trim().isEmpty()||title.trim().length()>24){ReferenceUi.fieldError(name,stepError,"名称需要 1–24 字，请填写后继续。");return;}
        title=title.trim();
        try{
          if(customHomeMode){
            String raw=homeUrl==null?"":homeUrl.trim();
            if(raw.isEmpty())throw new IllegalArgumentException("请填写自定义主页网址，或选择上方预设网站。");
            homeUrl=BrowserPreferences.normalizeHome(raw);
          }else{
            homeUrl=BrowserPreferences.normalizeHome(homeUrl);
          }
        }catch(IllegalArgumentException invalid){
          ReferenceUi.fieldError(customHomeMode?customHomeInput:null,stepError,invalid.getMessage());
          return;
        }
      }
      if(step<2){step++;render();}else{ReferenceUi.hapticConfirm(actions);create();}
    }
    void create(){
      if(preparing)return;
      boolean clone=sourceType!=2;
      EnvironmentSpec.Identity networkSource=shownNetworkSource;
      if(clone&&(networkSource==null||!networkSource.equals(selectionIdentity(ProfileCatalog.get(WindowHomeActivity.this).item(networkSource.slot))))){
        ReferenceUi.message(WindowHomeActivity.this,"来源环境暂不可用","请重新选择来源环境，或使用自己配置网络。");
        return;
      }
      showProblem("");preparing=true;createButton.setEnabled(false);preparation.setVisibility(View.VISIBLE);
      Context source=clone?Profiles.context(WindowHomeActivity.this,networkSource.slot):Profiles.global(WindowHomeActivity.this);dialog.dismiss();
      final boolean desktopSetting=desktop,setDefault=makeDefault;
      final String proposedTitle=title,proposedGroup=group,proposedHome=homeUrl;
      new Thread(()->{
        EnvironmentSpec.Identity created=null;
        String error="";
        try{
          created=Profiles.create(source,id,generation,networkSource,proposedTitle,proposedGroup,desktopSetting,setDefault,proposedHome);
        }catch(Exception failure){
          error=failure.getMessage()==null?"环境准备失败，请重试":failure.getMessage();
        }
        EnvironmentSpec.Identity result=created;
        String issue=error;
        handler.post(()->{
          preparing=false;
          if(isFinishing()||isDestroyed())return;
          createButton.setEnabled(true);
          preparation.setVisibility(View.GONE);
          refresh();
          if(result==null){showProblem(issue);return;}
          JSONObject current=ProfileCatalog.get(WindowHomeActivity.this).item(result.slot);
          if(!result.equals(selectionIdentity(current))){showProblem("环境已变化，请刷新后重新选择");return;}
          openExpected(current,clone?"chat":"network",clone);
        });
      },"window-create").start();
    }
  }
}
