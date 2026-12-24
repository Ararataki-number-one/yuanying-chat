package local.pocketchat;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Recycled choices with color-coded latency badges, latency sorting, and one-tap batch speed-test. */
final class EntryPickerUi {
  final Activity a;
  final ReferenceUi.Modal dialog;
  final NetworkDraft draft;
  final List<String> nodes;
  final List<String> displayed=new ArrayList<>();
  final Runnable changed;
  final LinkedHashSet<String> pool;
  final JSONObject source;
  final Map<String,String> offeredKeys=new LinkedHashMap<>();
  final Map<String,JSONObject> latencies=new LinkedHashMap<>();
  final Map<String,Integer> originalIndex=new HashMap<>();
  String mode,entry;
  TextView result,error;
  Button shuffle,sortBtn,scanBtn;
  GridView grid;
  NodeAdapter adapter;
  boolean checking,scanning,sortByLatency;

  EntryPickerUi(Activity a,NetworkDraft draft,List<String> nodes,Runnable changed){this(a,draft,nodes,new NetworkCatalog(a),changed);}
  EntryPickerUi(Activity a,NetworkDraft draft,List<String> nodes,NetworkCatalog catalog,Runnable changed){
    JSONObject selected=catalog.subscription(NetworkCatalog.ENTRY,draft.subscriptionId);
    source=selected==null?new JSONObject():NetworkCatalog.copy(selected);
    for(int i=0;i<nodes.size();i++){
      String name=nodes.get(i);
      offeredKeys.put(name,NetworkSourceSelection.fingerprint(source,name));
      originalIndex.put(name,i);
    }
    this.a=a;this.draft=draft;this.nodes=nodes;this.changed=changed;
    displayed.addAll(nodes);
    pool=new LinkedHashSet<>(draft.pool);pool.retainAll(nodes);
    mode=draft.mode;entry=draft.entry;
    if(!nodes.contains(entry)||NetworkOptimizationPolicy.pooled(mode)&&!pool.contains(entry))entry="";
    dialog=new ReferenceUi.Modal(a,"选择入口");
  }
  int dp(int n){return ReferenceUi.dp(a,n);}
  ReferenceUi.Modal show(){
    dialog.buttons("取消",dialog::dismiss,"确定",this::confirm);
    render();
    dialog.show();
    loadLatencies(false,false);
    return dialog;
  }
  void loadLatencies(boolean autoSort){loadLatencies(autoSort,false);}
  void loadLatencies(boolean autoSort,boolean autoPickFastest){
    String subHash=NativeNetwork.hash(source.optString("url"));
    NetworkWorkspaceUi.libraryWork(()->{
      JSONObject snap=RouteQuality.readForSlot(a,draft.slot,subHash);
      a.runOnUiThread(()->{
        if(a.isDestroyed()||!dialog.isShowing())return;
        latencies.clear();
        if(snap!=null){
          Iterator<String> it=snap.keys();
          while(it.hasNext()){
            String k=it.next();
            JSONObject v=snap.optJSONObject(k);
            if(v!=null)latencies.put(k,v);
          }
        }
        if(autoSort&&!latencies.isEmpty())sortByLatency=true;
        String pickedFastest="";
        int pickedDelay=-1;
        if(autoPickFastest&&!latencies.isEmpty()){
          Map<String,int[]> sampleMap=new HashMap<>(latencies.size()*2);
          for(Map.Entry<String,JSONObject> e:latencies.entrySet()){
            JSONObject s=e.getValue();
            if(s!=null)sampleMap.put(e.getKey(),new int[]{s.optInt("samples"),s.optInt("delay",-1)});
          }
          List<String> scope=NetworkOptimizationPolicy.pooled(mode)&&!pool.isEmpty()?new ArrayList<>(pool):nodes;
          pickedFastest=EntryLatencyPolicy.pickFastestHealthy(scope,sampleMap);
          if(pickedFastest.isEmpty()&&scope!=nodes)pickedFastest=EntryLatencyPolicy.pickFastestHealthy(nodes,sampleMap);
          pickedDelay=EntryLatencyPolicy.delayOf(sampleMap,pickedFastest);
          if(!pickedFastest.isEmpty()&&nodes.contains(pickedFastest)){
            if(NetworkOptimizationPolicy.pooled(mode))pool.add(pickedFastest);
            entry=pickedFastest;
            updateResult();
          }
        }
        rebuildDisplayOrder();
        updateToolbarState();
        if(adapter!=null)adapter.notifyDataSetChanged();
        if(autoPickFastest&&!pickedFastest.isEmpty()){
          if(grid!=null)grid.setSelection(0);
          if(error!=null){
            error.setTextColor(ReferenceUi.greenInk());
            String label = NetworkRegion.nodeLabel(NativeNetwork.display(pickedFastest));
            error.setText(pickedDelay > 0 ? a.getString(R.string.entry_fastest_latency, label, pickedDelay)
                : a.getString(R.string.entry_fastest, label));
            dialog.resize();
          }
        }
      });
    });
  }
  void rebuildDisplayOrder(){
    displayed.clear();
    displayed.addAll(nodes);
    if(!sortByLatency)return;
    displayed.sort((left,right)->{
      int rl=latencyRank(left),rr=latencyRank(right);
      if(rl!=rr)return Integer.compare(rl,rr);
      if(rl==0){
        int dl=latencyDelay(left),dr=latencyDelay(right);
        if(dl!=dr)return Integer.compare(dl,dr);
      }
      return Integer.compare(originalIndex.getOrDefault(left,0),originalIndex.getOrDefault(right,0));
    });
  }
  private int latencyRank(String node){
    JSONObject s=latencies.get(node);
    if(s==null||s.optInt("samples")<=0)return 1;
    return s.optInt("delay",-1)>0?0:2;
  }
  private int latencyDelay(String node){
    JSONObject s=latencies.get(node);
    return s==null?-1:s.optInt("delay",-1);
  }
  private void updateToolbarState(){
    if(sortBtn!=null){
      sortBtn.setText(sortByLatency?"排序：按延迟 ↑":"排序：默认顺序");
      sortBtn.setTextColor(sortByLatency?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
      sortBtn.setBackground(ReferenceUi.surface(a,
          sortByLatency?ReferenceUi.tone(0xffedf4ff,0xff1b2b44):ReferenceUi.tone(0xfff5f6f8,0xff1f2430),
          12,
          sortByLatency?ReferenceUi.tone(0xff99bdff,0xff3a639c):ReferenceUi.tone(0xffe1e5ec,0xff313847)));
    }
    if(scanBtn!=null){
      scanBtn.setEnabled(!checking&&!scanning);
      scanBtn.setText(scanning?"测速优选中…":"测速并选最快");
      scanBtn.setTextColor(scanning?ReferenceUi.secondaryInk():ReferenceUi.brandBlue());
    }
  }
  private void triggerBatchScan(){
    if(checking||scanning)return;
    scanning=true;
    updateToolbarState();
    if(error!=null){
      error.setTextColor(ReferenceUi.secondaryInk());
      error.setText("正在批量测速全部入口并定位最低延迟节点…");
      dialog.resize();
    }
    NetworkBridge.run(a,draft.slot,"rescanAndSelectFastest",null,null,null,(ok,msg,snapshot)->{
      if(a.isDestroyed()||!dialog.isShowing())return;
      scanning=false;
      updateToolbarState();
      if(error!=null){
        error.setTextColor(ok?ReferenceUi.greenInk():ReferenceUi.amberInk());
        error.setText(msg!=null&&!msg.isEmpty()?msg:(ok?"测速完成 · 已按延迟升序排列":"请先连接此窗口，再一键批量测速"));
        dialog.resize();
      }
      if(ok)loadLatencies(true,true);
    });
  }
  private Button makeToolbarPill(String label,Runnable action){
    Button b=new Button(a);
    b.setAllCaps(false);
    b.setText(label);
    b.setTextSize(12.5f);
    b.setTypeface(ReferenceUi.TYPE_MEDIUM);
    b.setSingleLine(true);
    b.setEllipsize(TextUtils.TruncateAt.END);
    b.setGravity(Gravity.CENTER);
    b.setMinHeight(dp(36));
    b.setMinimumHeight(dp(36));
    b.setPadding(dp(12),dp(6),dp(12),dp(6));
    b.setBackground(new android.graphics.drawable.RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new ReferenceUi.AdaptiveSurface(a,12,0xfff5f6f8,0xff1f2430,0x18111827,0x20ffffff),
        new ReferenceUi.AdaptiveSurface(a,12,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
    b.setTextColor(ReferenceUi.inkPrimary());
    ReferenceUi.attachPressScale(b,0.94f);
    b.setOnClickListener(v->{ReferenceUi.hapticTick(v);action.run();});
    return b;
  }
  void render(){
    dialog.body.removeAllViews();
    boolean random=mode.equals("random");
    dialog.body.addView(ReferenceUi.tabs(a,new String[]{"自动随机","手动指定","自动优选"},random?0:mode.equals("manual")?1:2,n->{
      if(checking)return;
      mode=n==0?"random":n==1?"manual":"latency";
      if(NetworkOptimizationPolicy.pooled(mode)&&!pool.contains(entry))entry="";
      render();
    }));
    dialog.note(mode.equals("latency")?(draft.entryOnly()?"勾选允许使用的入口，连接后空闲时优选。":"勾选允许使用的入口，连接后空闲时优选。固定出口不变。"):random?"勾选入口，地区来自名称":"指定入口，地区来自名称");

    LinearLayout tools=DesignUi.row(a);
    tools.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams toolsLp=new LinearLayout.LayoutParams(-1,-2);
    toolsLp.bottomMargin=dp(8);
    sortBtn=makeToolbarPill("排序：默认顺序",()->{
      if(checking)return;
      sortByLatency=!sortByLatency;
      rebuildDisplayOrder();
      updateToolbarState();
      if(adapter!=null)adapter.notifyDataSetChanged();
    });
    scanBtn=makeToolbarPill("测速并选最快",this::triggerBatchScan);
    tools.addView(sortBtn,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams scanLp=new LinearLayout.LayoutParams(-2,-2);
    scanLp.setMarginStart(dp(8));
    tools.addView(scanBtn,scanLp);
    dialog.body.addView(tools,toolsLp);
    updateToolbarState();

    int columns=a.getResources().getConfiguration().screenWidthDp>=560&&a.getResources().getConfiguration().fontScale<=1.2f?2:1;
    grid=new GridView(a) {
      @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN && getParent()!=null) {
          getParent().requestDisallowInterceptTouchEvent(canScrollVertically(1) || canScrollVertically(-1));
        }
        return super.dispatchTouchEvent(event);
      }
    };
    grid.setNumColumns(columns);
    grid.setHorizontalSpacing(dp(8));
    grid.setVerticalSpacing(dp(8));
    grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
    grid.setNestedScrollingEnabled(true);
    rebuildDisplayOrder();
    adapter=new NodeAdapter();
    grid.setAdapter(adapter);
    Rect visible=new Rect();
    a.getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
    int height=visible.height()>0?visible.height():a.getResources().getDisplayMetrics().heightPixels;
    int cap=Math.max(dp(112),(int)(height*.82)-dp(random?365:275));
    int rows=(displayed.size()+columns-1)/columns;
    dialog.body.addView(grid,new LinearLayout.LayoutParams(-1,Math.min(rows*dp(58),cap)));
    if(random){
      LinearLayout box=ReferenceUi.card(a);
      box.setPadding(dp(12),dp(8),dp(12),dp(8));
      box.setBackground(ReferenceUi.surface(a,ReferenceUi.tone(0xfff5f9ff,0xff172233),14,ReferenceUi.tone(0xffd4e3ff,0xff2d4466)));
      result=ReferenceUi.text(a,"",15,ReferenceUi.inkPrimary(),true);
      result.setMaxLines(3);result.setEllipsize(TextUtils.TruncateAt.END);
      if(a.getResources().getConfiguration().fontScale>=1.4f)box.addView(ReferenceUi.text(a,"当前入口",12,ReferenceUi.secondaryInk(),false));
      box.addView(result);
      shuffle=ReferenceUi.link(a,"重新随机",()->{if(checking)return;entry=EntrySelection.random(pool,new Random());updateResult();adapter.notifyDataSetChanged();});
      box.addView(shuffle,new LinearLayout.LayoutParams(-1,dp(48)));
      dialog.body.addView(box,a.getResources().getConfiguration().fontScale>=1.4f?3:dialog.body.getChildCount());
      updateResult();
    }
    error=ReferenceUi.text(a,"",12,ReferenceUi.redInk(),false);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    dialog.body.addView(error);
    dialog.resize();
  }
  void updateResult(){
    if(result!=null&&mode.equals("random")){
      String value=entry.isEmpty()?a.getString(R.string.entry_not_selected):NativeNetwork.display(entry);
      String description=a.getString(R.string.entry_current,value);
      result.setText(a.getResources().getConfiguration().fontScale>=1.4f?value:description);
      result.setContentDescription(description);
      shuffle.setEnabled(!pool.isEmpty());
    }
  }
  void confirm(){
    if(checking)return;
    if(mode.equals("latency")?pool.isEmpty():!nodes.contains(entry)||mode.equals("random")&&!pool.contains(entry)){
      error.setTextColor(ReferenceUi.redInk());
      error.setText(mode.equals("latency")?"请至少勾选一个入口":mode.equals("random")?"勾选入口后，点击重新随机":"请选择一个入口");
      dialog.resize();return;
    }
    String selectedMode=mode,selectedEntry=entry,id=source.optString("id");
    LinkedHashSet<String> selectedPool=new LinkedHashSet<>(pool);
    Map<String,String> expectedKeys=new LinkedHashMap<>(offeredKeys);
    checking=true;dialog.primary().setEnabled(false);dialog.primary().setText("正在检查…");
    updateToolbarState();
    NetworkWorkspaceUi.readSource(a,task->{
      NetworkCatalog catalog=NetworkWorkspaceUi.openCatalog(a,task);
      JSONObject fresh=catalog.subscription(NetworkCatalog.ENTRY,id);
      if(fresh==null||!source.optString("url").equals(fresh.optString("url"))||source.optLong("addressRevision")!=fresh.optLong("addressRevision")||!NetworkWorkspaceUi.hasCurrentCacheMetadata(fresh))
        throw new SubscriptionTask.Failure("[read] 入口订阅已变化，请重新打开选择入口。");
      List<String> selected=new ArrayList<>(NetworkOptimizationPolicy.pooled(selectedMode)?selectedPool:Collections.singletonList(selectedEntry));
      if(!selectedEntry.isEmpty()&&!selected.contains(selectedEntry))selected.add(selectedEntry);
      Set<String> currentNames=new HashSet<>(NetworkSourceSelection.names(fresh));
      for(String name:selected){
        String old=expectedKeys.getOrDefault(name,"");
        if(!currentNames.contains(name)||!old.isEmpty()&&!old.equals(NetworkSourceSelection.fingerprint(fresh,name)))
          throw new SubscriptionTask.Failure("[read] 入口节点已更新，请重新打开选择入口。");
      }
      return catalog;
    },(catalog,message)->{
      checking=false;
      if(a.isDestroyed()||a.isFinishing()||!dialog.isShowing())return;
      updateToolbarState();
      if(!message.isEmpty()){error.setTextColor(ReferenceUi.redInk());error.setText(message);dialog.primary().setEnabled(true);dialog.primary().setText("确定");dialog.resize();return;}
      draft.mode=selectedMode;
      for(String previous:new ArrayList<>(draft.pool))draft.allowEntry(previous,false,catalog);
      for(String allowed:selectedPool)draft.allowEntry(allowed,true,catalog);
      draft.chooseEntry(selectedEntry,catalog);draft.normalize(catalog);dialog.dismiss();changed.run();
    });
  }
  private void bindLatencyBadge(TextView badge,String node){
    JSONObject s=latencies.get(node);
    int samples=s==null?0:s.optInt("samples");
    int delay=s==null?-1:s.optInt("delay",-1);
    int tone=EntryLatencyPolicy.badgeTone(samples,delay);
    int ink,bgL,bgD;
    if(tone==EntryLatencyPolicy.TONE_GREEN){ink=ReferenceUi.greenInk();bgL=0x1815804e;bgD=0x2834d38b;}
    else if(tone==EntryLatencyPolicy.TONE_AMBER){ink=ReferenceUi.amberInk();bgL=0x1ad97706;bgD=0x28ff9248;}
    else if(tone==EntryLatencyPolicy.TONE_RED){ink=ReferenceUi.redInk();bgL=0x18c41c24;bgD=0x28ff7a82;}
    else{ink=ReferenceUi.secondaryInk();bgL=0x0e111827;bgD=0x16ffffff;}
    badge.setText(EntryLatencyPolicy.badgeText(samples,delay));
    badge.setTextColor(ink);
    badge.setBackground(new ReferenceUi.AdaptiveSurface(a,6,bgL,bgD));
  }
  final class NodeAdapter extends BaseAdapter {
    public int getCount(){return displayed.size();}
    public String getItem(int position){return displayed.get(position);}
    public long getItemId(int position){return position;}
    public View getView(int position,View recycled,ViewGroup parent){
      boolean random=NetworkOptimizationPolicy.pooled(mode);
      LinearLayout row;
      FrameLayout indicator;
      View ring;
      ImageView mark;
      TextView nameView;
      TextView badge;
      if(recycled instanceof LinearLayout&&((LinearLayout)recycled).getChildCount()==3){
        row=(LinearLayout)recycled;
        indicator=(FrameLayout)row.getChildAt(0);
        ring=indicator.getChildAt(0);
        mark=(ImageView)indicator.getChildAt(1);
        nameView=(TextView)row.getChildAt(1);
        badge=(TextView)row.getChildAt(2);
      }else{
        row=DesignUi.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(11),dp(6),dp(10),dp(6));
        row.setMinimumHeight(dp(48));
        indicator=new FrameLayout(a);
        indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        ring=new View(a);
        indicator.addView(ring,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        mark=new ImageView(a);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        indicator.addView(mark,new FrameLayout.LayoutParams(dp(12),dp(12),Gravity.CENTER));
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(22),dp(22));
        ip.setMarginEnd(dp(10));
        row.addView(indicator,ip);
        nameView=ReferenceUi.workspaceText(a,"",14,ReferenceUi.inkPrimary(),false);
        nameView.setTypeface(ReferenceUi.TYPE_MEDIUM);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(nameView,new LinearLayout.LayoutParams(0,-2,1));
        badge=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"未测",11,ReferenceUi.secondaryInk(),true));
        ReferenceUi.tabular(badge);
        badge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        badge.setPadding(dp(6),dp(2),dp(6),dp(2));
        ReferenceUi.single(badge);
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);
        bp.setMarginStart(dp(6));
        row.addView(badge,bp);
        ReferenceUi.attachPressScale(row,0.985f);
      }
      String node=getItem(position);
      boolean selected=random?pool.contains(node):node.equals(entry);
      String label=NetworkRegion.nodeLabel(NativeNetwork.display(node));
      nameView.setText(label);
      nameView.setTextColor(selected?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
      nameView.setTypeface(selected?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      if(random){
        ring.setBackground(selected
            ?new ReferenceUi.AdaptiveSurface(a,999,0xff0067d8,0xff2474e5)
            :new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0x3c111827,0x44ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.5f)))));
        mark.setImageDrawable(new Ui.Icon("check",android.graphics.Color.WHITE));
        mark.setVisibility(selected?View.VISIBLE:View.GONE);
      }else{
        ring.setBackground(selected
            ?new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0xff0067d8,0xff6da4ff,Math.max(2,Math.round(ReferenceUi.dpF(a,2f))))
            :new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0x3c111827,0x44ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.5f)))));
        mark.setImageDrawable(new ReferenceUi.AdaptiveSurface(a,999,0xff0067d8,0xff6da4ff));
        mark.setVisibility(selected?View.VISIBLE:View.GONE);
      }
      NetworkCountryIcon.bind(nameView,NetworkCountryHint.code(node),"node",16);
      bindLatencyBadge(badge,node);
      row.setBackground(new ReferenceUi.AdaptiveSurface(a,12,
          selected?0xfff5f9ff:0xffffffff,selected?0xff1a263b:0xff1b1e26,
          selected?0xff8fb4ff:0x18111827,selected?0xff4675b8:0x1effffff));
      row.setContentDescription(label+"，延迟 "+badge.getText()+"，地区来自节点名称"+(selected?"，已选择":""));
      row.setOnClickListener(v->{
        if(checking)return;
        ReferenceUi.hapticTick(v);
        if(random){
          if(pool.contains(node))pool.remove(node);else pool.add(node);
          if(!pool.contains(entry))entry="";
          updateResult();
        }else{
          entry=node;
        }
        notifyDataSetChanged();
      });
      return row;
    }
  }
}
