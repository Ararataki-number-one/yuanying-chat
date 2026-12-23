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
  LinearLayout environmentList,maintenanceRows,emptyRows,filterRow;
  HorizontalScrollView filterScroll;
  String activeFilter="",filterStamp="";
  private static final String FILTER_FAVORITE="__favorite__";
  private Runnable clearNoticeTask;
  GlassBackdrop backdrop;
  ScrollView workspaceScroll;
  LinearLayout workspaceContent,workspaceFooter,navigationBar;
  EnvironmentWorkbench workbench;
  Object renderPositionToken;
  final Map<String,EnvironmentRowView> rowViews=new LinkedHashMap<>();
  List<BrowserHomePresets.CustomSite> cachedCustomHomes=Collections.emptyList();
  final Runnable update=new Runnable(){public void run(){if(!workspaceVisible)return;if(snapshotQueue!=null)snapshotQueue.request();handler.postDelayed(this,3000);}};
  void requestSnapshot(){if(snapshotQueue!=null)snapshotQueue.request();}
  void renderCached(){if(workspaceVisible&&snapshot!=null)renderSnapshot(snapshot);}


  boolean keyboardVisible;
  int dp(int n){return DesignUi.dp(this,n);}
  void showProblem(String message){showNotice(message,true);}
  void showNotice(String message,boolean error){
    if(clearNoticeTask!=null){handler.removeCallbacks(clearNoticeTask);clearNoticeTask=null;}
    snapshotReadIssue=error&&SNAPSHOT_READ_PROBLEM.equals(message);
    if(message==null||message.isEmpty()){
      problem.setText("");
      problem.setVisibility(View.GONE);
      return;
    }
    problem.setText(message);
    problem.setTextColor(error?ReferenceUi.redInk():ReferenceUi.greenInk());
    problem.setPadding(dp(14),dp(10),dp(14),dp(10));
    problem.setBackground(new ReferenceSurfaces.AdaptiveSurface(this,12,
        error?0x16dc2626:0x160f7344,error?0x26ff7a82:0x2634d38b,
        error?0x26dc2626:0x260f7344,error?0x38ff7a82:0x3834d38b));
    problem.setVisibility(View.VISIBLE);
    if(!error){
      final String shown=message;
      clearNoticeTask=()->{
        clearNoticeTask=null;
        if(!isDestroyed()&&problem!=null&&shown.contentEquals(problem.getText()))showNotice("",false);
      };
      handler.postDelayed(clearNoticeTask,3200L);
    }
  }

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    root=DesignUi.screen(this);
    root.setClipChildren(false);root.setClipToPadding(false);
    root.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout center=DesignUi.column(this);
    center.setClipChildren(false);center.setClipToPadding(false);
    workbench=new EnvironmentWorkbench(this,center);
    boolean largeText=getResources().getConfiguration().fontScale>=1.4f;
    LinearLayout heading=DesignUi.row(this);heading.setClipChildren(false);heading.setClipToPadding(false);heading.setPadding(dp(22),dp(14),dp(18),dp(14));
    LinearLayout headingCopy=DesignUi.column(this);
    TextView title=ReferenceUi.displayTitle(this,"环境",false);title.setContentDescription("环境管理");
    headingCopy.addView(title);
    count=ReferenceUi.tabular(workspaceText("",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));count.setPadding(0,dp(4),dp(6),0);headingCopy.addView(count);
    heading.addView(headingCopy,new LinearLayout.LayoutParams(0,-2,1));
    heading.addView(workbench.theme,new LinearLayout.LayoutParams(dp(46),dp(46)));
    selectionButton=ReferenceUi.link(this,"多选",()->{ReferenceUi.hapticTick(selectionButton);setSelecting(!selecting);});selectionButton.setTextSize(ReferenceUi.ACTION_SIZE);ReferenceUi.readable(selectionButton);
    LinearLayout.LayoutParams selectionAction=new LinearLayout.LayoutParams(DesignUi.actionWidth(selectionButton,54),dp(50));selectionAction.rightMargin=dp(7);heading.addView(selectionButton,selectionAction);
    createButton=ReferenceUi.iconButton(this,"plus","新建环境",()->{ReferenceUi.hapticClick(createButton);createWindow();});
    createButton.setBackground(DesignUi.glass(this,25));GlassMotion.press(createButton,true);ReferenceUi.attachPressScale(createButton,0.92f);
    heading.addView(createButton,new LinearLayout.LayoutParams(dp(50),dp(50)));
    center.addView(heading,new LinearLayout.LayoutParams(-1,-2));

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
    center.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
    ReferenceUi.add(box,workbench.metrics);
    preparation=DesignUi.progress(this,"正在创建环境…","完成后会打开新环境，请稍候。");
    preparation.setVisibility(View.GONE);DesignUi.addCard(box,preparation);
    problem=ReferenceUi.prose(workspaceText("",ReferenceUi.SECONDARY_SIZE,ReferenceUi.redInk(),false));problem.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);problem.setVisibility(View.GONE);
    LinearLayout.LayoutParams probLp=new LinearLayout.LayoutParams(-1,-2);probLp.bottomMargin=dp(8);
    box.addView(problem,probLp);
    filterScroll=new HorizontalScrollView(this);filterScroll.setHorizontalScrollBarEnabled(false);filterScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    filterRow=DesignUi.row(this);filterRow.setPadding(0,0,0,dp(10));
    filterScroll.addView(filterRow,new HorizontalScrollView.LayoutParams(-2,-2));
    filterScroll.setVisibility(View.GONE);
    box.addView(filterScroll,new LinearLayout.LayoutParams(-1,-2));
    cards=DesignUi.column(this);box.addView(cards);
    maintenanceRows=DesignUi.column(this);cards.addView(maintenanceRows);
    environmentList=new WorkspaceGrid(this,10,9);cards.addView(environmentList,new LinearLayout.LayoutParams(-1,-2));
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
    ReferenceUi.insets(this,root,keyboard->{keyboardVisible=keyboard;syncDock();updateWorkspaceInsets();});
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
    syncDock();
    refresh();
  }
  void syncDock(){
    if(navigationBar!=null)navigationBar.setVisibility(keyboardVisible||selecting||isTabletWide(this)?View.GONE:View.VISIBLE);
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
    workbench.save(state);
    state.putBoolean("selecting",selecting);
    state.putIntArray("selectedIds",selectedIds.stream().mapToInt(Integer::intValue).toArray());
    state.putIntArray("selectedGenerations",selectedEnvironments.values().stream().mapToInt(id->id.generation).toArray());
    state.putStringArray("selectedEnvironmentIds",selectedEnvironments.values().stream().map(id->id.environmentId).toArray(String[]::new));
  }
  @Override protected void onResume(){super.onResume();workspaceVisible=true;if(backdrop!=null)backdrop.setGlassActive(true);renderCached();if(snapshotQueue!=null)snapshotQueue.visible(true);handler.removeCallbacks(update);handler.postDelayed(update,3000);CefriumEngine.prewarmOnIdle(this);}
  @Override protected void onPause(){workspaceVisible=false;if(backdrop!=null)backdrop.setGlassActive(false);handler.removeCallbacks(update);if(snapshotQueue!=null)snapshotQueue.visible(false);super.onPause();}
  @Override protected void onDestroy(){workspaceVisible=false;handler.removeCallbacksAndMessages(null);if(snapshotQueue!=null)snapshotQueue.close();snapshotWorker.shutdown();super.onDestroy();}
  @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);refresh();}
  @Override protected void onAppearanceChanged(){renderCached();}
  @Override public void onConfigurationChanged(android.content.res.Configuration config){
    super.onConfigurationChanged(config);
    if(workbench!=null){workbench.layout();syncDock();renderCached();}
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
    renderFilterBar(ordered);
    List<JSONObject> displayed=new ArrayList<>(ordered.size());
    for(JSONObject row:ordered){
      if(activeFilter.isEmpty()
          ||(FILTER_FAVORITE.equals(activeFilter)&&row.optBoolean("favorite"))
          ||(!FILTER_FAVORITE.equals(activeFilter)&&activeFilter.equals(row.optString("group")))){
        displayed.add(row);
      }
    }
    if(displayed.isEmpty()&&!activeFilter.isEmpty()){
      activeFilter="";
      renderFilterBar(ordered);
      displayed.addAll(ordered);
    }
    workbench.render(ordered,displayed,value,now);
    visibleIds.clear();Set<String> retained=new HashSet<>();int index=0;
    for(JSONObject row:displayed){
      String key=EnvironmentPresentation.key(row);retained.add(key);EnvironmentRowView holder=rowViews.get(key);
      if(holder==null){holder=new EnvironmentRowView(this);rowViews.put(key,holder);structure=true;}
      holder.value=row;visibleIds.add(row.optInt("slot"));holder.bind(row,running,now,value.defaultSlot);
      if(index>=environmentList.getChildCount()||environmentList.getChildAt(index)!=holder.root){
        if(holder.root.getParent()==environmentList)environmentList.removeView(holder.root);
        environmentList.addView(holder.root,index,new LinearLayout.LayoutParams(-1,-2));structure=true;
      }
      index++;
    }
    for(Iterator<Map.Entry<String,EnvironmentRowView>> it=rowViews.entrySet().iterator();it.hasNext();){
      Map.Entry<String,EnvironmentRowView> entry=it.next();if(!retained.contains(entry.getKey())){
        environmentList.removeView(entry.getValue().root);it.remove();structure=true;
      }
    }
    environmentList.setVisibility(visibleIds.isEmpty()?View.GONE:View.VISIBLE);
    int maintenance=0;for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row.optBoolean("resetting")||row.optBoolean("deleting"))maintenance++;}
    String summaryText=ordered.isEmpty()&&maintenance>0?maintenance+" 个环境待完成维护"
        :!activeFilter.isEmpty()?displayed.size()+" 个筛选结果 · 共 "+ordered.size()+" 个环境"
        :ordered.size()+" / "+Profiles.MAX+" 个环境";
    setText(count,summaryText);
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
  private void renderFilterBar(List<JSONObject> ordered){
    if(filterScroll==null||filterRow==null)return;
    boolean hasFav=false;
    List<String> groups=new ArrayList<>();
    for(JSONObject row:ordered){
      if(row.optBoolean("favorite"))hasFav=true;
      String g=row.optString("group").trim();
      if(!g.isEmpty()&&!groups.contains(g))groups.add(g);
    }
    if(FILTER_FAVORITE.equals(activeFilter)&&!hasFav)activeFilter="";
    else if(!activeFilter.isEmpty()&&!FILTER_FAVORITE.equals(activeFilter)&&!groups.contains(activeFilter))activeFilter="";
    boolean show=ordered.size()>=2&&(hasFav||!groups.isEmpty());
    StringBuilder sb=new StringBuilder(AppAppearance.paletteId()+"|"+show+"|"+activeFilter+"|"+hasFav+"|");
    for(String g:groups)sb.append(g).append(';');
    String nextStamp=sb.toString();
    if(nextStamp.equals(filterStamp))return;
    filterStamp=nextStamp;
    filterScroll.setVisibility(show?View.VISIBLE:View.GONE);
    filterRow.removeAllViews();
    if(!show)return;
    List<String[]> items=new ArrayList<>();
    items.add(new String[]{"","全部"});
    if(hasFav)items.add(new String[]{FILTER_FAVORITE,"★ 收藏"});
    for(String g:groups)items.add(new String[]{g,g});
    int padH=dp(13),padV=dp(6),gap=dp(7);
    for(int i=0;i<items.size();i++){
      final String key=items.get(i)[0];
      final String label=items.get(i)[1];
      boolean on=key.equals(activeFilter);
      Button chip=new Button(this);
      chip.setAllCaps(false);
      chip.setText(label);
      chip.setTextSize(12.5f);
      chip.setTypeface(on?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      chip.setTextColor(on?ReferenceUi.primaryOnSolid():ReferenceUi.inkPrimary());
      chip.setMinHeight(dp(34));chip.setMinimumHeight(dp(34));
      chip.setMinWidth(0);chip.setMinimumWidth(0);
      chip.setPadding(padH,padV,padH,padV);
      chip.setSingleLine(true);
      ReferenceUi.crisp(chip);
      ReferenceSurfaces.AdaptiveSurface face=on
          ?new ReferenceSurfaces.AdaptiveSurface(this,17,0xff16171a,0xfff6f7f9)
          :new ReferenceSurfaces.AdaptiveSurface(this,17,0xffffffff,0xff1b1e26,0x16111827,0x1cffffff);
      chip.setBackground(new android.graphics.drawable.RippleDrawable(
          android.content.res.ColorStateList.valueOf(on?ReferenceUi.tone(0x24ffffff,0x1c111827):ReferenceUi.tone(0x140067d8,0x2482b3ff)),
          face,new ReferenceSurfaces.AdaptiveSurface(this,17,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
      chip.setSelected(on);
      chip.setContentDescription("按环境筛选："+label+(on?"，当前已选":""));
      ReferenceUi.attachPressScale(chip,0.94f);
      chip.setOnClickListener(v->{
        ReferenceUi.hapticTick(v);
        if(key.equals(activeFilter))return;
        activeFilter=key;
        renderCached();
      });
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
      if(i>0)lp.setMarginStart(gap);
      filterRow.addView(chip,lp);
    }
  }
  static void setText(TextView view,String text){if(!android.text.TextUtils.equals(view.getText(),text))view.setText(text);}
  void renderMaintenance(JSONArray rows){
    JSONArray signature=new JSONArray();for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row.optBoolean("deleting")||row.optBoolean("resetting"))signature.put(new JSONArray().put(EnvironmentPresentation.key(row)).put(row.optString("name")).put(row.optBoolean("deleting")).put(row.optBoolean("resetting")));}
    if(signature.toString().equals(maintenanceSignature))return;maintenanceSignature=signature.toString();maintenanceRows.removeAllViews();
    for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);int id=row.optInt("slot");if(row.optBoolean("deleting"))DesignUi.action(maintenanceRows,"继续清理 · "+row.optString("name"),false,()->{try{startDelete(new EnvironmentSpec.Identity(id,row.optInt("generation"),row.getString("environmentId")));}catch(Exception invalid){showProblem("删除环境已变化，请刷新列表");}});else if(row.optBoolean("resetting"))DesignUi.action(maintenanceRows,"继续重置登录 · "+row.optString("name"),false,()->startReset(id,row.optInt("generation")-1,row.optString("environmentId")));}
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
    syncDock();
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
  ReferenceUi.Modal batchGroup(){return EnvironmentDialogsUi.showBatchGroup(this);}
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

    // High-frequency 3-tile dock right at top for 1-tap access
    LinearLayout quickDock=DesignUi.row(this);
    quickDock.setClipChildren(false);quickDock.setClipToPadding(false);
    int tileGap=dp(8);
    LinearLayout netTile=ReferenceUi.quickActionTile(this,"globe","网络配置",false,()->{panel.dismiss();openWindow(id,"network");});
    LinearLayout editTile=ReferenceUi.quickActionTile(this,"new","编辑环境",false,()->{panel.dismiss();openWindow(id,"edit");});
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
      startActivity(new Intent(this,EnvironmentConfigBackupActivity.class)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,shown.slot)
          .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,false));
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
