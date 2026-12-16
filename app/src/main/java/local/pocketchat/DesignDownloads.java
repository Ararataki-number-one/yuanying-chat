package local.pocketchat;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.text.DateFormat;
import java.util.*;

/** Shared download presentation keeps live rows in place while progress changes. */
final class DesignDownloads {
  /** The embedded workspace and the cross-window Activity share one page header. */
  static LinearLayout header(Activity a){return header(a,null);}
  static LinearLayout header(Activity a,Runnable onToggleSearch){
    LinearLayout heading=DesignUi.row(a);heading.setPadding(DesignUi.dp(a,22),DesignUi.dp(a,14),DesignUi.dp(a,18),DesignUi.dp(a,14));heading.setClipChildren(false);heading.setClipToPadding(false);
    LinearLayout copy=DesignUi.column(a);
    TextView title=ReferenceUi.displayTitle(a,"下载",false);title.setContentDescription("下载中心");
    copy.addView(title);
    TextView subtitle=DownloadWorkspaceStyle.text(a,"文件与下载任务",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);subtitle.setPadding(0,DesignUi.dp(a,4),DesignUi.dp(a,6),0);copy.addView(subtitle);
    heading.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    if(onToggleSearch!=null){
      Button searchBtn=ReferenceUi.iconButton(a,"search","搜索与筛选下载",()->{ReferenceUi.hapticTick(heading);onToggleSearch.run();});
      searchBtn.setBackground(DesignUi.glass(a,25));GlassMotion.press(searchBtn,true);ReferenceUi.attachPressScale(searchBtn,0.92f);
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(DesignUi.dp(a,50),DesignUi.dp(a,50));sp.setMarginEnd(DesignUi.dp(a,8));
      heading.addView(searchBtn,sp);
    }
    Button folder=ReferenceUi.iconButton(a,"folder","保存位置",()->{ReferenceUi.hapticTick(heading);folder(a);});folder.setBackground(DesignUi.glass(a,25));GlassMotion.press(folder,true);ReferenceUi.attachPressScale(folder,0.92f);
    heading.addView(folder,new LinearLayout.LayoutParams(DesignUi.dp(a,50),DesignUi.dp(a,50)));
    return heading;
  }
  static JSONArray rows(Context c){return DownloadDisplaySnapshot.read(c);}
  static JSONArray ordered(JSONArray files,JSONArray tasks){
    return DownloadListPolicy.ordered(files,tasks);
  }
  static String key(JSONObject row){return DownloadListPolicy.key(row);}
  static boolean busy(String state){return DownloadListPolicy.busy(state);}
  static boolean matches(JSONObject row,int filter){return DownloadListPolicy.matches(row,filter);}
  static String timeLabel(JSONObject row){long time=row.optLong("time");if(time<=0)return "时间未记录";return ("saved".equals(row.optString("state"))?"保存于 ":"开始于 ")+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,Locale.getDefault()).format(new Date(time));}
  static String updateKey(Context context){Bundle b=AppUpdates.call(context,"status",null);return b.getString("state","")+":"+b.getLong("packageStoredBytes")+":"+b.getBoolean("packageDeleteRetry");}
  static void updatePackage(Activity a,LinearLayout box){updatePackage(a,box,AppUpdates.call(a,"status",null));}
  static void updatePackage(Activity a,LinearLayout box,Bundle update){
    long bytes=update.getLong("packageStoredBytes");
    if(bytes<=0&&!update.getBoolean("packageDeleteRetry"))return;
    LinearLayout row=DesignUi.row(a);TextView label=DownloadWorkspaceStyle.text(a,"更新安装包 · "+DownloadTasks.amount(bytes),ReferenceUi.SECONDARY_SIZE,DesignUi.MUTED,false);
    row.addView(label,new LinearLayout.LayoutParams(0,-2,1));Button manage=DesignUi.button(a,"管理",false,()->AppUpdates.open(a));manage.setTextSize(ReferenceUi.ACTION_SIZE);DownloadWorkspaceStyle.readable(manage);manage.setContentDescription("管理更新安装包");
    row.addView(manage,new LinearLayout.LayoutParams(DesignUi.dp(a,64),DesignUi.dp(a,44)));box.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
  static void open(Activity a,JSONObject r,SavedFileActions actions){if("saved".equals(r.optString("state"))){actions.show(r);return;}int slot=r.optInt("slot");a.startActivity(new Intent(a,Profiles.activity(slot)).putExtra("openDownload",r.optString("id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
  static void render(Activity a,LinearLayout box,int filter,java.util.function.IntConsumer choose,SavedFileActions actions){new Controller(a,box,filter,choose,actions);}

  /** One controller per visible workspace; byte changes never replace its scroll view. */
  static final class Controller {
    final Activity a;final LinearLayout box,packages,list,empty;final java.util.function.IntConsumer choose;final SavedFileActions actions;
    final Map<String,Row> views=new LinkedHashMap<>();int filter=-1;String packageKey="";LinearLayout tabs;
    DownloadQuery query;final android.content.SharedPreferences preferences;final EditText search;
    final Button scopeButton,kindButton,sortButton,collectButton,basketButton;final DownloadCollection collection;final DownloadCollectionSession.State collectionSession;
    final HorizontalScrollView scopeChipScroll;final LinearLayout scopeChipRow;String scopeChipStamp="",scopeChipStructStamp="";final List<Button> scopeChips=new ArrayList<>();final List<String> scopeChipKeys=new ArrayList<>();
    final Button toolsButton;final LinearLayout toolsPanel,searchRow,sectionRow;final TextView toolSummary,sectionLabel;boolean toolsExpanded,searchExpanded;
    final Map<String,String> scopes=new LinkedHashMap<>();boolean collecting;String collectionNotice="",emptyDiscoveryKey="";
    final Handler discoveryHandler=new Handler(Looper.getMainLooper());final Runnable discovery=()->refresh(this.requestedFilter);
    final DownloadRefreshUi refreshUi;Map<Integer,String> preparedNames;Map<String,String> preparedTimes,preparedOwners;int requestedFilter;
    final LinearLayout paging;final TextView pageLabel;final Button previous,next,latest;
    final Map<Integer,String> anchors=new HashMap<>();final Map<String,Integer> scrollStates=new HashMap<>();
    DownloadDisplayCache.Page prepared;SavedDownloadMetadata.Watch metadata;boolean attached=true,visible=true;long epoch;
    final DownloadReadGate reads=new DownloadReadGate();final DownloadDisplayCache.Scope requestScope=new DownloadDisplayCache.Scope();
    String anchor="",viewed="";boolean navigating;final ContentObserver changes;
    final android.view.ViewTreeObserver.OnScrollChangedListener scrolled=this::rememberViewed;
    void rememberViewed(){ScrollView scroll=scroll();if(scroll==null)return;int y=scroll.getScrollY();for(int i=0;i<list.getChildCount();i++){View card=list.getChildAt(i);if(list.getTop()+card.getTop()+card.getHeight()>y){Object key=card.getTag();if(key instanceof String)viewed=(String)key;break;}}}
    ScrollView scroll(){return box.getParent() instanceof ScrollView?(ScrollView)box.getParent():null;}
    String stateKey(){return requestedFilter+":"+query.key()+":"+anchor;}
    void saveScroll(){ScrollView scroll=scroll();if(scroll!=null)scrollStates.put(stateKey(),scroll.getScrollY());}
    void page(String selected){saveScroll();anchor=selected;viewed="";anchors.put(requestedFilter,anchor);navigating=true;epoch++;requestScope.invalidate();refresh(requestedFilter);}
    void setVisible(boolean value){
      boolean returning=value&&!visible;
      visible=value;
      if(!value){
        saveScroll();epoch++;requestScope.invalidate();
        if(metadata!=null){metadata.close();metadata=null;}
      }else if(attached){
        if(metadata==null)metadata=SavedDownloadMetadata.watch(a);
        // Another process can stop between publishing a file and notifying this view.
        if(returning)DownloadLibraryChanges.revision.incrementAndGet();
        refresh(requestedFilter);
      }
    }
    void close(){if(!attached)return;discoveryHandler.removeCallbacksAndMessages(null);attached=false;setVisible(false);box.getViewTreeObserver().removeOnScrollChangedListener(scrolled);try{a.getContentResolver().unregisterContentObserver(changes);}catch(RuntimeException ignored){}}

    Controller(Activity a,LinearLayout box,int filter,java.util.function.IntConsumer choose,SavedFileActions actions){
      this.a=a;this.box=box;this.choose=choose;this.actions=actions;
      collectionSession=DownloadCollectionSession.get(a);collection=collectionSession.files;collecting=collectionSession.collecting;
      preferences=Profiles.global(a).getSharedPreferences("download-discovery",0);
      query=new DownloadQuery(preferences.getString("query",""),preferences.getString("owner",""),preferences.getInt("kind",0),preferences.getInt("sort",0));
      box.setClipChildren(false);box.setClipToPadding(false);
      tabs=DownloadWorkspaceStyle.tabs(a,filter,choose);box.addView(tabs);
      searchRow=DesignUi.row(a);LinearLayout searchBox=DesignUi.column(a);searchRow.setPadding(0,DesignUi.dp(a,8),0,0);
      searchRow.setClipChildren(false);searchRow.setClipToPadding(false);
      search=DesignUi.searchInput(searchBox,"搜索文件或环境");search.setContentDescription("搜索全部下载记录");search.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(200)});search.setText(query.text);DownloadWorkspaceStyle.search(search);
      searchRow.addView(searchBox,new LinearLayout.LayoutParams(0,-2,1));
      toolsButton=ReferenceUi.iconButton(a,"filter","展开下载工具",()->{ReferenceUi.hapticTick(box);setToolsExpanded(!toolsExpanded);});toolsButton.setBackground(DesignUi.glass(a,24));GlassMotion.press(toolsButton,true);ReferenceUi.attachPressScale(toolsButton,0.92f);
      LinearLayout.LayoutParams toolButtonParams=new LinearLayout.LayoutParams(DesignUi.dp(a,48),DesignUi.dp(a,48));toolButtonParams.leftMargin=DesignUi.dp(a,8);searchRow.addView(toolsButton,toolButtonParams);
      searchExpanded=!query.text.isEmpty()||query.kind!=0||query.sort!=0;
      searchRow.setVisibility(searchExpanded?View.VISIBLE:View.GONE);
      box.addView(searchRow);
      scopeChipScroll=new HorizontalScrollView(a);scopeChipScroll.setHorizontalScrollBarEnabled(false);scopeChipScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
      scopeChipRow=DesignUi.row(a);scopeChipRow.setPadding(DesignUi.dp(a,2),DesignUi.dp(a,8),DesignUi.dp(a,2),DesignUi.dp(a,2));
      scopeChipScroll.addView(scopeChipRow,new HorizontalScrollView.LayoutParams(-2,-2));
      scopeChipScroll.setVisibility(View.GONE);
      box.addView(scopeChipScroll,new LinearLayout.LayoutParams(-1,-2));
      toolSummary=DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);toolSummary.setMaxLines(2);toolSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);toolSummary.setPadding(DesignUi.dp(a,4),DesignUi.dp(a,4),DesignUi.dp(a,4),DesignUi.dp(a,4));toolSummary.setVisibility(View.GONE);box.addView(toolSummary);
      toolsPanel=DesignUi.column(a);toolsPanel.setPadding(DesignUi.dp(a,12),DesignUi.dp(a,10),DesignUi.dp(a,12),DesignUi.dp(a,10));toolsPanel.setBackground(DownloadWorkspaceStyle.card(a));
      LinearLayout discoveryTools=DesignUi.row(a);if(a.getResources().getConfiguration().fontScale>=1.4f||a.getResources().getConfiguration().screenWidthDp<360)discoveryTools.setOrientation(LinearLayout.VERTICAL);
      scopeButton=DesignUi.button(a,"全部环境",false,this::chooseScope);kindButton=DesignUi.button(a,DownloadQuery.KINDS[query.kind],false,this::chooseKind);sortButton=DesignUi.button(a,DownloadQuery.SORTS[query.sort],false,this::chooseSort);
      int controlIndex=0;for(Button button:new Button[]{scopeButton,kindButton,sortButton}){ReferenceUi.stylePill(button,false,false);button.setTextSize(13f);button.setMinHeight(DesignUi.dp(a,40));button.setMinimumHeight(DesignUi.dp(a,40));button.setPadding(DesignUi.dp(a,12),DesignUi.dp(a,6),DesignUi.dp(a,10),DesignUi.dp(a,6));Ui.Icon chev=new Ui.Icon("chevron",ReferenceUi.chevronInk());chev.setBounds(0,0,DesignUi.dp(a,13),DesignUi.dp(a,13));button.setCompoundDrawablesRelative(null,null,chev,null);button.setCompoundDrawablePadding(DesignUi.dp(a,4));LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(discoveryTools.getOrientation()==LinearLayout.VERTICAL?-1:0,-2,discoveryTools.getOrientation()==LinearLayout.VERTICAL?0:1);if(controlIndex++>0&&discoveryTools.getOrientation()!=LinearLayout.VERTICAL)params.leftMargin=DesignUi.dp(a,8);discoveryTools.addView(button,params);}toolsPanel.addView(discoveryTools);
      toolsExpanded=query.kind!=0||query.sort!=0;toolsPanel.setVisibility(toolsExpanded?View.VISIBLE:View.GONE);LinearLayout.LayoutParams toolsParams=new LinearLayout.LayoutParams(-1,-2);toolsParams.topMargin=DesignUi.dp(a,8);box.addView(toolsPanel,toolsParams);
      sectionRow=DesignUi.row(a);sectionRow.setGravity(Gravity.CENTER_VERTICAL);sectionRow.setPadding(DesignUi.dp(a,4),DesignUi.dp(a,8),0,0);boolean stackCollection=discoveryTools.getOrientation()==LinearLayout.VERTICAL;
      sectionLabel=ReferenceUi.tabular(DownloadWorkspaceStyle.text(a,"全部文件",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));sectionLabel.setMaxLines(1);sectionLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);sectionRow.addView(sectionLabel,new LinearLayout.LayoutParams(0,-2,1));
      LinearLayout collectionTools=DesignUi.row(a);if(stackCollection)collectionTools.setOrientation(LinearLayout.VERTICAL);
      collectButton=ReferenceUi.link(a,"收集文件",()->{ReferenceUi.hapticTick(box);collecting=!collecting;syncCollection();});collectButton.setTextSize(ReferenceUi.ACTION_SIZE);DownloadWorkspaceStyle.readable(collectButton);collectionTools.addView(collectButton);
      basketButton=ReferenceUi.link(a,"收集篮 · 0",()->{ReferenceUi.hapticTick(box);showCollection();});basketButton.setTextSize(ReferenceUi.ACTION_SIZE);DownloadWorkspaceStyle.readable(basketButton);ReferenceUi.tabular(basketButton);LinearLayout.LayoutParams basketParams=new LinearLayout.LayoutParams(-2,-2);basketParams.leftMargin=DesignUi.dp(a,10);collectionTools.addView(basketButton,basketParams);sectionRow.addView(collectionTools);sectionRow.setVisibility(View.GONE);box.addView(sectionRow);
      packages=DesignUi.column(a);box.addView(packages);list=DesignUi.column(a);box.addView(list);empty=DesignUi.column(a);box.addView(empty);
      paging=DesignUi.row(a);paging.setGravity(Gravity.CENTER_VERTICAL);paging.setPadding(0,DesignUi.dp(a,12),0,0);
      previous=DesignUi.button(a,"上一页",false,()->{if(prepared!=null&&!prepared.window.previous.isEmpty())page(prepared.window.previous);});next=DesignUi.button(a,"下一页",false,()->{if(prepared!=null&&!prepared.window.next.isEmpty())page(prepared.window.next);});pageLabel=ReferenceUi.tabular(DownloadWorkspaceStyle.text(a,"正在读取下载记录…",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));pageLabel.setGravity(Gravity.CENTER);latest=DesignUi.button(a,"返回最新",false,()->page(""));
      for(Button button:new Button[]{previous,next,latest}){ReferenceUi.stylePill(button,false,false);button.setTextSize(13f);button.setMinHeight(DesignUi.dp(a,40));button.setMinimumHeight(DesignUi.dp(a,40));button.setPadding(DesignUi.dp(a,14),DesignUi.dp(a,6),DesignUi.dp(a,14),DesignUi.dp(a,6));}
      paging.addView(previous);paging.addView(pageLabel,new LinearLayout.LayoutParams(0,-2,1));paging.addView(next);box.addView(paging);LinearLayout.LayoutParams latestLp=new LinearLayout.LayoutParams(-1,-2);latestLp.topMargin=DesignUi.dp(a,8);box.addView(latest,latestLp);
      paging.setVisibility(View.GONE);latest.setVisibility(View.GONE);
      refreshUi=new DownloadRefreshUi(a,box,()->refresh(requestedFilter));
      changes=new ContentObserver(new Handler(Looper.getMainLooper())){@Override public void onChange(boolean self){DownloadLibraryChanges.revision.incrementAndGet();if(attached&&visible)refresh(requestedFilter);}};
      a.getContentResolver().registerContentObserver(DownloadLibraryChanges.uri(a),false,changes);
      // Another process may have changed the library while no workspace was attached.
      DownloadLibraryChanges.revision.incrementAndGet();
      box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){close();}});
      box.getViewTreeObserver().addOnScrollChangedListener(scrolled);
      metadata=SavedDownloadMetadata.watch(a);this.filter=filter;requestedFilter=filter;
      search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence text,int start,int count,int after){}public void afterTextChanged(android.text.Editable value){}public void onTextChanged(CharSequence text,int start,int before,int count){changeQuery(query.text(text.toString()),true);}});
      setToolsExpanded(toolsExpanded);syncCollection();refresh(filter);
    }
    void changeQuery(DownloadQuery next,boolean debounce){
      if(next.key().equals(query.key()))return;saveScroll();query=next;anchor="";viewed="";anchors.clear();navigating=true;epoch++;requestScope.invalidate();emptyDiscoveryKey="";empty.removeAllViews();
      preferences.edit().putString("query",query.text).putString("owner",query.owner).putInt("kind",query.kind).putInt("sort",query.sort).apply();discoveryLabels();
      discoveryHandler.removeCallbacks(discovery);if(debounce)discoveryHandler.postDelayed(discovery,220);else refresh(requestedFilter);
    }
    void toggleSearch(){
      setSearchExpanded(!searchExpanded,true);
    }
    void setSearchExpanded(boolean expanded,boolean focusInput){
      searchExpanded=expanded;
      ReferenceUi.animateSlideVisibility(searchRow,expanded,-6f);
      if(!expanded&&toolsExpanded)setToolsExpanded(false);
      if(expanded&&focusInput){
        search.requestFocus();
        search.post(()->{
          try{
            android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if(imm!=null)imm.showSoftInput(search,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
          }catch(RuntimeException ignored){}
        });
      }else if(!expanded){
        search.clearFocus();
        try{
          android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
          if(imm!=null&&search.getWindowToken()!=null)imm.hideSoftInputFromWindow(search.getWindowToken(),0);
        }catch(RuntimeException ignored){}
      }
    }
    void setToolsExpanded(boolean expanded){toolsExpanded=expanded;if(expanded&&!searchExpanded)setSearchExpanded(true,false);ReferenceUi.animateSlideVisibility(toolsPanel,expanded,-6f);toolsButton.setContentDescription(expanded?"收起下载工具":"展开下载工具");toolsButton.setTooltipText(expanded?"收起下载工具":"展开下载工具");discoveryLabels();}
    void discoveryLabels(){
      Row.text(scopeButton,scopes.getOrDefault(query.owner,query.owner.isEmpty()?"全部环境":"原环境文件"));Row.text(kindButton,DownloadQuery.KINDS[query.kind]);Row.text(sortButton,DownloadQuery.SORTS[query.sort]);if(latest!=null)Row.text(latest,query.sort<2?"返回最新":"回到开头");
      syncScopeChips();
      boolean showScopeInTools=scopeChipScroll.getVisibility()!=View.VISIBLE;
      Row.visible(scopeButton,showScopeInTools);
      if(kindButton.getLayoutParams() instanceof LinearLayout.LayoutParams){
        LinearLayout.LayoutParams kp=(LinearLayout.LayoutParams)kindButton.getLayoutParams();
        int wantMargin=showScopeInTools&&((LinearLayout)kindButton.getParent()).getOrientation()!=LinearLayout.VERTICAL?DesignUi.dp(a,8):0;
        if(kp.leftMargin!=wantMargin){kp.leftMargin=wantMargin;kindButton.setLayoutParams(kp);}
      }
      List<String> selected=new ArrayList<>();if(!query.owner.isEmpty()&&showScopeInTools)selected.add(scopeButton.getText().toString());if(query.kind!=0)selected.add(DownloadQuery.KINDS[query.kind]);if(query.sort!=0)selected.add(DownloadQuery.SORTS[query.sort]);
      Row.text(toolSummary,String.join(" · ",selected));Row.visible(toolSummary,!toolsExpanded&&!selected.isEmpty());
      boolean toolsActive=toolsExpanded||!selected.isEmpty();
      toolsButton.setSelected(toolsActive);
      toolsButton.setBackground(toolsActive
          ?new ReferenceUi.AdaptiveSurface(a,24,0xffeef4ff,0xff1b2638,0x380067d8,0x526da4ff)
          :DesignUi.glass(a,24));
      toolsButton.invalidate();
    }
    void syncScopeChips(){
      List<Map.Entry<String,String>> chips=new ArrayList<>();
      for(Map.Entry<String,String> entry:scopes.entrySet()){
        String k=entry.getKey();
        if("unknown".equals(k)&&!"unknown".equals(query.owner))continue;
        chips.add(entry);
      }
      boolean show=chips.size()>1;
      Row.visible(scopeChipScroll,show);
      if(!show)return;
      StringBuilder structSb=new StringBuilder(AppAppearance.dark()?"D|":"L|");
      for(Map.Entry<String,String> entry:chips)structSb.append(entry.getKey()).append('=').append(entry.getValue()).append(';');
      String structStamp=structSb.toString();
      String stamp=structStamp+query.owner;
      if(stamp.equals(scopeChipStamp))return;
      boolean rebuild=!structStamp.equals(scopeChipStructStamp)||scopeChips.size()!=chips.size();
      scopeChipStamp=stamp;
      scopeChipStructStamp=structStamp;
      int padH=DesignUi.dp(a,12),padV=DesignUi.dp(a,6),gap=DesignUi.dp(a,7);
      if(rebuild){
        scopeChipRow.removeAllViews();
        scopeChips.clear();
        scopeChipKeys.clear();
        for(int i=0;i<chips.size();i++){
          final String key=chips.get(i).getKey();
          String label="historical".equals(key)?"历史环境":chips.get(i).getValue();
          Button chip=new Button(a);
          chip.setAllCaps(false);
          chip.setText(label);
          chip.setTextSize(12.5f);
          chip.setMinHeight(DesignUi.dp(a,34));
          chip.setMinimumHeight(DesignUi.dp(a,34));
          chip.setMinWidth(0);chip.setMinimumWidth(0);
          chip.setPadding(padH,padV,padH,padV);
          chip.setSingleLine(true);
          ReferenceUi.crisp(chip);
          ReferenceUi.attachPressScale(chip,0.94f);
          chip.setOnClickListener(v->{ReferenceUi.hapticTick(v);changeQuery(query.owner(key),false);});
          LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
          if(i>0)lp.setMarginStart(gap);
          scopeChipRow.addView(chip,lp);
          scopeChips.add(chip);
          scopeChipKeys.add(key);
        }
      }
      for(int i=0;i<scopeChips.size();i++){
        Button chip=scopeChips.get(i);
        String key=scopeChipKeys.get(i);
        String label=chip.getText().toString();
        boolean wasActive=chip.isSelected();
        boolean active=key.equals(query.owner);
        chip.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
        chip.setTextColor(active?ReferenceUi.primaryOnSolid():ReferenceUi.inkPrimary());
        ReferenceUi.AdaptiveSurface face=active
            ?new ReferenceUi.AdaptiveSurface(a,17,0xff16171a,0xfff6f7f9)
            :new ReferenceUi.AdaptiveSurface(a,17,0xffffffff,0xff171a21,0x16111827,0x1cffffff);
        chip.setBackground(new RippleDrawable(
            ColorStateList.valueOf(active?ReferenceUi.tone(0x24ffffff,0x1c111827):ReferenceUi.tone(0x140067d8,0x2482b3ff)),
            face,new ReferenceUi.AdaptiveSurface(a,17,Color.WHITE,Color.WHITE)));
        chip.setSelected(active);
        chip.setContentDescription("按环境筛选："+label+(active?"（当前选中）":""));
        if(!rebuild&&active&&!wasActive&&ReferenceUi.animationsEnabled()){
          chip.animate().cancel();
          chip.setScaleX(0.94f);chip.setScaleY(0.94f);
          chip.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
        }
      }
    }
    void chooseScope(){
      List<String> keys=new ArrayList<>(scopes.keySet());if(keys.isEmpty())keys.add("");
      ReferenceUi.Modal d=new ReferenceUi.Modal(a,"文件所属环境").asSheet();
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<keys.size();i++){
        final String key=keys.get(i);String name=scopes.getOrDefault(key,"全部环境");
        ReferenceUi.modalChoice(group,name,"",key.isEmpty()?"window":name,!key.isEmpty(),key.equals(query.owner),()->{d.dismiss();changeQuery(query.owner(key),false);});
      }
      d.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      d.show();
    }
    void chooseKind(){
      ReferenceUi.Modal d=new ReferenceUi.Modal(a,"文件类型").asSheet();
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<DownloadQuery.KINDS.length;i++){
        final int idx=i;
        ReferenceUi.modalChoice(group,DownloadQuery.KINDS[i],"",query.kind==i,()->{d.dismiss();changeQuery(query.kind(idx),false);});
      }
      d.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      d.show();
    }
    void chooseSort(){
      ReferenceUi.Modal d=new ReferenceUi.Modal(a,"文件排序").asSheet();
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<DownloadQuery.SORTS.length;i++){
        final int idx=i;
        ReferenceUi.modalChoice(group,DownloadQuery.SORTS[i],"",query.sort==i,()->{d.dismiss();changeQuery(query.sort(idx),false);});
      }
      d.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      d.show();
    }
    void toggleCollection(JSONObject row){if(actions.busy){syncCollection();return;}collectionNotice="";if(!collection.toggle(row))SavedFileActions.problem(a,"最多收集 "+DownloadCollection.LIMIT+" 个已完成文件；同一文件不能重复加入");syncCollection();}
    void syncCollection(){collectionSession.collecting=collecting;Row.text(collectButton,collecting?"完成选择":"收集文件");Row.text(basketButton,"收集篮 · "+collection.size());Row.visible(basketButton,collecting||collection.size()>0);if(collectButton.isEnabled()==actions.busy)collectButton.setEnabled(!actions.busy);if(basketButton.isEnabled()==actions.busy)basketButton.setEnabled(!actions.busy);for(Row row:views.values())row.selection(collecting,collection.size()>0&&collection.containsKey(row.collectionKey()),!actions.busy,this);}
    void decorateDiscoveryPage(JSONArray rows){syncCollection();if(rows.length()==0&&query.restricted()){String key=requestedFilter+":"+query.key();if(!key.equals(emptyDiscoveryKey)){emptyDiscoveryKey=key;empty.removeAllViews();DownloadWorkspaceStyle.empty(empty,"没有匹配的文件","试试其他关键词，或清除环境与类型筛选。","清除搜索与筛选",()->{changeQuery(DownloadQuery.all(),false);search.setText("");choose.accept(0);});}}else emptyDiscoveryKey="";}
    void showCollection(){
      JSONArray selected=collection.snapshot();
      ReferenceUi.Modal d=new ReferenceUi.Modal(a,"文件收集篮").asSheet();
      LinearLayout cap=ReferenceUi.capacityBar(a,"收集篮容量",selected.length(),DownloadCollection.LIMIT);
      LinearLayout.LayoutParams capLp=new LinearLayout.LayoutParams(-1,-2);capLp.bottomMargin=DesignUi.dp(a,10);
      d.body.addView(cap,capLp);
      if(selected.length()==0){
        TextView summary=ReferenceUi.prose(ReferenceUi.workspaceText(a,
            "点击“收集文件”，可跨页、跨筛选选择已保存文件，一次分享。",
            ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
        summary.setPadding(DesignUi.dp(a,4),0,DesignUi.dp(a,4),DesignUi.dp(a,12));
        d.body.addView(summary,new LinearLayout.LayoutParams(-1,-2));
      }
      if(!collectionNotice.isEmpty()){
        LinearLayout notice=ReferenceUi.modalBanner(a,"info","",collectionNotice,true);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.bottomMargin=DesignUi.dp(a,10);
        d.body.addView(notice,np);
      }
      if(selected.length()>0){
        LinearLayout filesCard=ReferenceUi.modalGroup(a);
        for(int i=0;i<selected.length();i++){
          if(i>0)filesCard.addView(ReferenceUi.modalDivider(a,56));
          JSONObject value=selected.optJSONObject(i);String fileName=DownloadMetadataValues.name(value);
          LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
          row.setPadding(DesignUi.dp(a,16),DesignUi.dp(a,11),DesignUi.dp(a,12),DesignUi.dp(a,11));
          ImageView glyph=new ImageView(a);glyph.setImageDrawable(new ReferenceUi.IconTileDrawable(a,DownloadWorkspaceStyle.savedGlyph(fileName),28,false,false));
          glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
          LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(DesignUi.dp(a,28),DesignUi.dp(a,28));gp.setMarginEnd(DesignUi.dp(a,12));
          row.addView(glyph,gp);
          LinearLayout copy=DesignUi.column(a);
          TextView label=ReferenceUi.crisp(ReferenceUi.workspaceText(a,fileName,ReferenceUi.BODY_SIZE,ReferenceUi.inkPrimary(),false));
          label.setTypeface(ReferenceUi.TYPE_MEDIUM);label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
          copy.addView(label,new LinearLayout.LayoutParams(-1,-2));
          int dotIdx=fileName==null?-1:fileName.lastIndexOf('.');
          if(dotIdx>0&&dotIdx<fileName.length()-1){
            String ext=fileName.substring(dotIdx+1).toUpperCase(java.util.Locale.ROOT);
            if(ext.length()<=6&&ext.matches("[A-Z0-9]+")){
              TextView extTag=ReferenceUi.microTag(a,ext,0);
              LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-2,-2);ep.topMargin=DesignUi.dp(a,4);
              copy.addView(extTag,ep);
            }
          }
          row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
          Button remove=ReferenceUi.link(a,"移除",()->{ReferenceUi.hapticTick(filesCard);collection.toggle(value);syncCollection();d.dismiss();showCollection();});
          remove.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13.5f);remove.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.crisp(remove);
          remove.setTextColor(ReferenceUi.redInk());remove.setPadding(DesignUi.dp(a,10),0,DesignUi.dp(a,10),0);
          row.addView(remove,new LinearLayout.LayoutParams(-2,DesignUi.dp(a,40)));
          filesCard.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        d.body.addView(filesCard,new LinearLayout.LayoutParams(-1,-2));
      }
      LinearLayout toolsCard=ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(toolsCard,"plus","加入本页已完成文件",false,()->{
        int added=0,skipped=0;
        for(Row row:views.values())if(DownloadCollection.eligible(row.value)&&!collection.contains(row.value)){if(collection.toggle(row.value))added++;else skipped++;}
        collectionNotice="本次加入 "+added+" 个文件"+(skipped>0?"；"+skipped+" 个未加入（最多 "+DownloadCollection.LIMIT+" 个，同一文件不重复加入）":"");
        collecting=true;syncCollection();d.dismiss();showCollection();
      });
      LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=DesignUi.dp(a,10);
      d.body.addView(toolsCard,tp);
      if(selected.length()>0){
        LinearLayout dangerCard=ReferenceUi.modalActionCard(a);
        ReferenceUi.modalRowAction(dangerCard,"trash","清空收集篮",true,()->{collection.clear();collectionNotice="";syncCollection();d.dismiss();});
        LinearLayout.LayoutParams dpL=new LinearLayout.LayoutParams(-1,-2);dpL.topMargin=DesignUi.dp(a,10);
        d.body.addView(dangerCard,dpL);
        ReferenceUi.modalFooterNote(d.body,"搜索或翻页保留选择；分享前核对文件可读性。");
      }
      d.buttons("继续选择",()->{collecting=true;syncCollection();d.dismiss();},"分享 "+selected.length()+" 个文件",()->{
        ReferenceUi.hapticConfirm(d.root);d.dismiss();DownloadCollectionShare.share(a,actions,selected,this::syncCollection);syncCollection();
      });
      d.primary().setEnabled(selected.length()>0&&!actions.busy);
      d.show();
    }
    void saveState(Bundle state){state.putString("downloadCollection",collection.snapshot().toString());state.putBoolean("downloadCollecting",collecting);state.putBoolean("downloadToolsExpanded",toolsExpanded);state.putBoolean("downloadSearchExpanded",searchExpanded);}
    void restoreState(Bundle state){if(state==null)return;try{collection.restore(new JSONArray(state.getString("downloadCollection","[]")));}catch(JSONException invalid){collection.clear();}collecting=state.getBoolean("downloadCollecting");setSearchExpanded(state.getBoolean("downloadSearchExpanded",searchExpanded),false);setToolsExpanded(state.getBoolean("downloadToolsExpanded",toolsExpanded));syncCollection();}
    void refresh(int selected){
      if(!attached||!visible)return;
      if(selected!=requestedFilter){saveScroll();anchors.put(requestedFilter,anchor);requestedFilter=selected;anchor=anchors.getOrDefault(selected,"");viewed="";navigating=true;epoch++;requestScope.invalidate();}
      if(!reads.begin(epoch,DownloadLibraryChanges.revision.get()))return;final long request=epoch;final int chosen=requestedFilter;final String selectedAnchor=anchor;
      DownloadDisplayCache.request(a,chosen,selectedAnchor,viewed,query,requestScope,page->{
        reads.complete();if(!attached||!visible)return;
        if(request==epoch&&chosen==requestedFilter&&page.currentFormat()){
          prepared=page;if(!scopes.equals(page.scopes)){scopes.clear();scopes.putAll(page.scopes);}discoveryLabels();preparedNames=page.names;preparedTimes=page.times;preparedOwners=page.environmentLabels;
          try{apply(page.window.rows,chosen,System.currentTimeMillis());decorateDiscoveryPage(page.window.rows);}finally{preparedNames=null;preparedTimes=null;preparedOwners=null;}
          if(page.window.rows.length()>0){anchor=key(page.window.rows.optJSONObject(0));anchors.put(chosen,anchor);if(viewed.isEmpty())viewed=anchor;}
          String key=page.update.getString("state","")+":"+page.update.getLong("packageStoredBytes")+":"+page.update.getBoolean("packageDeleteRetry");
          if(!key.equals(packageKey)){packages.removeAllViews();updatePackage(a,packages,page.update);packageKey=key;}
          if(previous.isEnabled()==page.window.previous.isEmpty())previous.setEnabled(!page.window.previous.isEmpty());if(next.isEnabled()==page.window.next.isEmpty())next.setEnabled(!page.window.next.isEmpty());Row.text(pageLabel,page.window.total==0?"0 条记录":(page.window.start+1)+"–"+(page.window.start+page.window.rows.length())+" / "+page.window.total);Row.visible(latest,page.window.newer);refreshUi.clear();
          Row.visible(paging,!page.window.previous.isEmpty()||!page.window.next.isEmpty());
          boolean hasSection=page.window.total>0||collecting||collection.size()>0;
          Row.visible(sectionRow,hasSection);
          Row.text(sectionLabel,new String[]{"全部文件","进行中的任务","已完成的文件","失败的任务"}[chosen]+" · "+page.window.total);
          Row.visible(collectButton,hasSection);
          if(navigating){ScrollView scroll=scroll();int restore=scrollStates.getOrDefault(stateKey(),0);if(scroll!=null)scroll.post(()->scroll.scrollTo(0,restore));navigating=false;}
        }
        if(reads.replay(epoch))refresh(requestedFilter);
      },error->{reads.complete();if(!attached||!visible)return;if(request==epoch&&!(error instanceof java.util.concurrent.CancellationException))refreshUi.failed();if(reads.replay(epoch))refresh(requestedFilter);});
    }
    void apply(JSONArray data,int selected,long now){
      boolean changedFilter=selected!=filter;if(changedFilter){filter=selected;box.removeView(tabs);tabs=DownloadWorkspaceStyle.tabs(a,filter,choose);box.addView(tabs,0);}
      ScrollView scroll=box.getParent() instanceof ScrollView?(ScrollView)box.getParent():null;int oldY=scroll==null?0:scroll.getScrollY();
      View anchor=null;int anchorTop=0;if(oldY>0&&!changedFilter){for(int i=0;i<list.getChildCount();i++){View card=list.getChildAt(i);int top=list.getTop()+card.getTop();if(top+card.getHeight()>oldY){anchor=card;anchorTop=top-oldY;break;}}}
      Set<String> visible=new HashSet<>();int index=0;boolean structure=changedFilter,rebound=false;Map<String,String> environmentLabels=preparedOwners;DownloadRowBinding.Frame frame=new DownloadRowBinding.Frame(ReferenceUi.redInk(),ReferenceUi.brandBlue(),ReferenceUi.greenInk());
      for(int i=0;i<data.length()&&i<DownloadPageWindow.LIMIT;i++){
        JSONObject value=data.optJSONObject(i);if(value==null||!matches(value,filter))continue;String key=key(value);if(!visible.add(key))continue;
        Row row=views.get(key);if(row==null){row=new Row(a,actions);row.card.setTag(key);views.put(key,row);}String environment=environmentLabels==null?DownloadOwnerLabels.UNKNOWN:environmentLabels.getOrDefault(key,DownloadOwnerLabels.UNKNOWN);
        row.value=value;if(preparedTimes!=null)row.binding.preparedTime(value,preparedTimes.get(key));DownloadRowBinding.Stamp next=row.binding.next(value,now,environment,frame);if(next!=null){row.bind(value,now,environment);row.binding.applied(next);rebound=true;}
        if(index>=list.getChildCount()||list.getChildAt(index)!=row.card){structure=true;if(row.card.getParent()==list)list.removeView(row.card);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=DesignUi.dp(a,10);list.addView(row.card,index,p);}index++;
      }
      for(Iterator<Map.Entry<String,Row>> it=views.entrySet().iterator();it.hasNext();){Map.Entry<String,Row> entry=it.next();if(!visible.contains(entry.getKey())){list.removeView(entry.getValue().card);it.remove();structure=true;}}
      if(index==0){if(empty.getChildCount()==0||changedFilter){empty.removeAllViews();String[] titles={"还没有下载文件","没有进行中的下载","还没有已完成的下载","没有失败的下载"};String[] details={"在会话中保存文件后，可在这里打开、分享或整理。","开始下载后，这里会显示实际进度。","文件保存完成后会自动出现在这里。","下载失败时，这里会显示原因和可用操作。"};DownloadWorkspaceStyle.empty(empty,titles[filter],details[filter],"查看全部下载",filter==0?null:()->choose.accept(0));}}else if(empty.getChildCount()>0)empty.removeAllViews();
      if(scroll!=null&&(structure||rebound)){View kept=anchor;int offset=anchorTop;scroll.post(()->{if(changedFilter)scroll.scrollTo(0,0);else if(kept!=null&&kept.getParent()==list)scroll.scrollTo(0,list.getTop()+kept.getTop()-offset);else scroll.scrollTo(0,oldY);});}
    }
  }
  static final class Row {
    final Activity a;final LinearLayout card;final ImageView icon,checkMark;final FrameLayout checkHost;final View checkRing;final TextView name,status,stateLabel,time,progressText,reason,stale,location,arrow;final Button openBtn,menu;final ProgressBar progress;boolean selectionKnown,selectionVisible,selectionChecked,selectionEnabled;Controller selectionOwner;JSONObject value,selectionKeyRow;String appearance="",selectionLabel="",selectedKey="";
    final DownloadRowBinding binding=new DownloadRowBinding();
    Row(Activity a,SavedFileActions actions){
      this.a=a;card=DesignUi.card(a);card.setPadding(DesignUi.dp(a,16),DesignUi.dp(a,12),DesignUi.dp(a,12),DesignUi.dp(a,12));card.setBackground(DownloadWorkspaceStyle.card(a));
      LinearLayout top=DesignUi.row(a);top.setGravity(Gravity.CENTER_VERTICAL);
      checkHost=new FrameLayout(a);checkHost.setVisibility(View.GONE);
      FrameLayout checkCircle=new FrameLayout(a);
      checkRing=new View(a);
      checkCircle.addView(checkRing,new FrameLayout.LayoutParams(DesignUi.dp(a,22),DesignUi.dp(a,22),Gravity.CENTER));
      checkMark=new ImageView(a);checkMark.setImageDrawable(new Ui.Icon("check",android.graphics.Color.WHITE));
      checkMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      checkCircle.addView(checkMark,new FrameLayout.LayoutParams(DesignUi.dp(a,13),DesignUi.dp(a,13),Gravity.CENTER));
      checkHost.addView(checkCircle,new FrameLayout.LayoutParams(DesignUi.dp(a,22),DesignUi.dp(a,22),Gravity.CENTER_VERTICAL|Gravity.START));
      checkHost.setClickable(true);checkHost.setFocusable(true);
      checkHost.setOnClickListener(v->{if(selectionOwner!=null&&selectionEnabled){ReferenceUi.hapticTick(v);selectionOwner.toggleCollection(value);}});
      top.addView(checkHost,new LinearLayout.LayoutParams(DesignUi.dp(a,34),DesignUi.dp(a,40)));
      icon=DesignUi.icon(a,"download",DesignUi.GREEN,40);icon.setPadding(DesignUi.dp(a,9),DesignUi.dp(a,9),DesignUi.dp(a,9),DesignUi.dp(a,9));icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);top.addView(icon);
      LinearLayout labels=DesignUi.column(a);labels.setPadding(DesignUi.dp(a,12),0,DesignUi.dp(a,4),0);
      name=DownloadWorkspaceStyle.text(a,"",ReferenceUi.CARD_TITLE_SIZE,ReferenceUi.inkPrimary(),true);name.setTypeface(ReferenceUi.TYPE_SEMIBOLD);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(name);
      status=ReferenceUi.tabular(DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));status.setMaxLines(2);status.setEllipsize(android.text.TextUtils.TruncateAt.END);status.setPadding(0,DesignUi.dp(a,4),0,0);labels.addView(status);top.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
      openBtn=new Button(a);openBtn.setAllCaps(false);openBtn.setText("打开");openBtn.setTextSize(12.5f);openBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.crisp(openBtn);openBtn.setTextColor(ReferenceUi.brandBlue());
      openBtn.setMinWidth(0);openBtn.setMinimumWidth(0);openBtn.setMinHeight(DesignUi.dp(a,34));openBtn.setMinimumHeight(DesignUi.dp(a,34));
      openBtn.setPadding(DesignUi.dp(a,12),DesignUi.dp(a,4),DesignUi.dp(a,12),DesignUi.dp(a,4));
      openBtn.setBackground(new ReferenceUi.AdaptiveSurface(a,17,0x140067d8,0x266da4ff));
      ReferenceUi.attachPressScale(openBtn,0.93f);
      openBtn.setOnClickListener(v->{if(value!=null){ReferenceUi.hapticTick(v);SavedFileActions.open(a,value);}});
      LinearLayout.LayoutParams openLp=new LinearLayout.LayoutParams(-2,-2);openLp.setMarginEnd(DesignUi.dp(a,2));
      top.addView(openBtn,openLp);
      menu=ReferenceUi.more(a,()->{ReferenceUi.hapticTick(card);actions.show(value);});ReferenceUi.attachPressScale(menu,0.90f);top.addView(menu,new LinearLayout.LayoutParams(DesignUi.dp(a,44),DesignUi.dp(a,44)));
      arrow=DownloadWorkspaceStyle.text(a,"",22,ReferenceUi.chevronInk(),false);Ui.Icon disclosure=new Ui.Icon("chevron-right",ReferenceUi.chevronInk());disclosure.setBounds(0,0,DesignUi.dp(a,16),DesignUi.dp(a,16));arrow.setCompoundDrawables(disclosure,null,null,null);arrow.setGravity(Gravity.CENTER);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);top.addView(arrow,new LinearLayout.LayoutParams(DesignUi.dp(a,44),DesignUi.dp(a,44)));card.addView(top);
      LinearLayout date=DesignUi.row(a);date.setGravity(Gravity.CENTER_VERTICAL);date.setPadding(0,DesignUi.dp(a,6),DesignUi.dp(a,4),0);
      time=ReferenceUi.tabular(DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));time.setMaxLines(2);date.addView(time,new LinearLayout.LayoutParams(0,-2,1));
      stateLabel=ReferenceUi.crisp(DownloadWorkspaceStyle.text(a,"",ReferenceUi.STATUS_SIZE,ReferenceUi.secondaryInk(),true));stateLabel.setTypeface(ReferenceUi.TYPE_SEMIBOLD);stateLabel.setMaxLines(1);stateLabel.setPadding(DesignUi.dp(a,8),DesignUi.dp(a,3),DesignUi.dp(a,8),DesignUi.dp(a,3));LinearLayout.LayoutParams stateParams=new LinearLayout.LayoutParams(-2,-2);stateParams.leftMargin=DesignUi.dp(a,8);date.addView(stateLabel,stateParams);card.addView(date);
      progress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);ReferenceUi.styleProgressBar(progress,ReferenceUi.brandAccent());LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,DesignUi.dp(a,4));pp.topMargin=DesignUi.dp(a,10);card.addView(progress,pp);
      progressText=ReferenceUi.tabular(DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));progressText.setPadding(0,DesignUi.dp(a,6),0,0);card.addView(progressText);
      reason=DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.redInk(),false);reason.setPadding(0,DesignUi.dp(a,5),0,0);reason.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(reason);
      stale=DownloadWorkspaceStyle.text(a,"记录待刷新，点按核对任务",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);stale.setPadding(0,DesignUi.dp(a,5),0,0);card.addView(stale);
      location=DownloadWorkspaceStyle.text(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);location.setMaxLines(3);location.setPadding(0,DesignUi.dp(a,8),0,0);
      card.setClickable(true);card.setFocusable(true);ReferenceUi.attachPressScale(card,0.985f);
      card.setOnClickListener(v->{ReferenceUi.hapticTick(v);if(selectionOwner!=null&&selectionOwner.collecting&&DownloadCollection.eligible(value))selectionOwner.toggleCollection(value);else open(a,value,actions);});
    }
    String collectionKey(){if(value!=selectionKeyRow){selectionKeyRow=value;selectedKey=value==null?"":DownloadCollection.key(value);}return selectedKey;}
    void selection(boolean mode,boolean checked,boolean enabled,Controller owner){
      selectionOwner=owner;boolean shown=mode&&DownloadCollection.eligible(value);
      boolean wasChecked=selectionKnown&&selectionChecked;
      if(!selectionKnown||selectionVisible!=shown){selectionVisible=shown;checkHost.setVisibility(shown?View.VISIBLE:View.GONE);icon.setVisibility(shown?View.GONE:View.VISIBLE);visible(openBtn,value!=null&&"saved".equals(value.optString("state"))&&!shown);}
      if(!selectionKnown||selectionChecked!=checked){
        selectionChecked=checked;
        checkRing.setBackground(checked
            ?new ReferenceUi.AdaptiveSurface(a,999,ReferenceUi.ACTIVE_CHIP_LIGHT,ReferenceUi.ACTIVE_CHIP_DARK)
            :new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0x44111827,0x48ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.5f)))));
        checkMark.setVisibility(checked?View.VISIBLE:View.GONE);
        if(shown&&checked&&!wasChecked)ReferenceUi.popCheck(checkMark);
        checkHost.setSelected(checked);
      }
      if(!selectionKnown||selectionEnabled!=enabled){selectionEnabled=enabled;checkHost.setEnabled(enabled);checkHost.setAlpha(enabled?1f:.45f);}
      String label=value==null?"":DownloadMetadataValues.name(value);if(!selectionKnown||!selectionLabel.equals(label)){selectionLabel=label;checkHost.setContentDescription("收集文件 "+label);}
      selectionKnown=true;
    }
    void bind(JSONObject row,long now,String environmentName){
      value=row;String state=row.optString("state");boolean saved="saved".equals(state);
      int color="failed".equals(state)?ReferenceUi.redInk():saved?DownloadWorkspaceStyle.savedColor(DownloadMetadataValues.name(row)):"paused".equals(state)?ReferenceUi.secondaryInk():ReferenceUi.greenInk();
      String glyph=saved?DownloadWorkspaceStyle.savedGlyph(DownloadMetadataValues.name(row)):"paused".equals(state)?"pause":"failed".equals(state)?"info":"download";
      int stateColor=saved?ReferenceUi.greenInk():color;
      String next=(AppAppearance.dark()?"D:":"L:")+glyph+":"+color+":"+stateColor;
      if(!next.equals(appearance)){
        appearance=next;
        int tintAlpha=AppAppearance.dark()?0x24000000:0x12000000;
        icon.setImageDrawable(new Ui.Icon(glyph,color));
        icon.setBackground(DesignUi.surface(a,(color&0xffffff)|tintAlpha,12,android.graphics.Color.TRANSPARENT));
        arrow.setTextColor(color);
        stateLabel.setTextColor(stateColor);
        stateLabel.setBackground(DesignUi.surface(a,(stateColor&0xffffff)|tintAlpha,10,android.graphics.Color.TRANSPARENT));
      }
      String fileName=DownloadMetadataValues.name(row);
      text(name,fileName);text(status,environmentName+(saved?" · "+DownloadTasks.amount(DownloadMetadataValues.bytes(row)):""));text(stateLabel,DownloadTasks.label(state));text(time,binding.time(row,()->timeLabel(row)));
      visible(stateLabel,!saved);
      String openDesc="打开 "+fileName;if(!android.text.TextUtils.equals(openBtn.getContentDescription(),openDesc))openBtn.setContentDescription(openDesc);
      String description="管理 "+fileName;if(!android.text.TextUtils.equals(menu.getContentDescription(),description))menu.setContentDescription(description);
      visible(openBtn,saved&&!selectionVisible);visible(menu,saved);visible(arrow,!saved);
      boolean failed="failed".equals(state),hasReceived=row.optLong("received")>0;
      visible(progress,!saved&&(!failed||(hasReceived&&row.optLong("total",-1)>0)));visible(progressText,!saved&&(!failed||hasReceived));visible(reason,!saved&&!row.optString("reason").isEmpty());visible(stale,!saved&&busy(state)&&row.optLong("updated")>0&&now-row.optLong("updated")>15000);visible(location,false);
      long total=row.optLong("total",-1),received=row.optLong("received");boolean indefinite=total<=0&&busy(state);if(progress.isIndeterminate()!=indefinite)progress.setIndeterminate(indefinite);int percent=total>0?(int)Math.min(100,received*100/total):0;if(progress.getProgress()!=percent)progress.setProgress(percent);text(progressText,DownloadTasks.progress(row));text(reason,row.optString("reason"));
    }
    static void text(TextView view,String value){if(!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
    static void visible(View view,boolean value){int visibility=value?View.VISIBLE:View.GONE;if(view.getVisibility()!=visibility)view.setVisibility(visibility);}
  }
  static ReferenceUi.Modal folder(Activity a){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"保存位置").asSheet();
    LinearLayout card=ReferenceUi.modalGroup(a);card.setPadding(DesignUi.dp(a,14),DesignUi.dp(a,12),DesignUi.dp(a,14),DesignUi.dp(a,12));
    boolean scoped=Build.VERSION.SDK_INT>=29;
    String path=scoped?"Download/元婴期浏览器/窗口_编号/":"各环境的应用内文件目录";
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(DesignUi.dp(a,2),0,DesignUi.dp(a,2),DesignUi.dp(a,8));
    TextView cap=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"默认保存路径",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    cap.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(cap,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(ReferenceUi.microTag(a,scoped?"共享下载":"应用目录",0),new LinearLayout.LayoutParams(-2,-2));
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(DesignUi.dp(a,12),DesignUi.dp(a,10),DesignUi.dp(a,12),DesignUi.dp(a,10));
    TextView pathView=ReferenceUi.tabular(ReferenceUi.workspaceText(a,path,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),false));
    pathView.setTypeface(ReferenceUi.TYPE_MEDIUM);pathView.setTextIsSelectable(true);
    well.addView(pathView,new LinearLayout.LayoutParams(-1,-2));
    card.addView(well,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"文件菜单的“详细信息”显示实际保存位置，可复制。共享下载目录不可用时，文件保存在应用内。");
    d.show();
    return d;
  }
}
