package local.pocketchat;

import android.app.Activity;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;

/** Recycled source nodes. Selection remains detached until the explicit confirmation. */
final class ExitNodePickerUi {
  interface PickCallback {void selected(NetworkCatalog catalog,String nodeKey,String nodeName);}
  final Activity a;
  final JSONObject source;
  final String role,id,url;
  final long addressRevision;
  final PickCallback callback;
  final List<String> names;
  final ReferenceUi.Modal dialog;
  final Map<String,JSONObject> byName=new HashMap<>();
  String selectedKey,selectedName;
  TextView error;
  boolean checking;
  NodeAdapter adapter;

  ExitNodePickerUi(Activity a,JSONObject source,String selectedKey,PickCallback callback){
    this(a,source,selectedKey,"",callback);
  }
  ExitNodePickerUi(Activity a,JSONObject source,String selectedKey,String selectedName,PickCallback callback){
    this.a=a;this.source=NetworkCatalog.copy(source);this.callback=callback;this.selectedName=selectedName;
    this.selectedKey=selectedKey==null?"":selectedKey;
    role=source.optString("role",NetworkCatalog.EXIT);id=source.optString("id");
    url=source.optString("url");addressRevision=source.optLong("addressRevision");
    names=NetworkSourceSelection.names(source);JSONArray details=this.source.optJSONArray("nodeDetails");if(details!=null)for(int i=0;i<details.length();i++){JSONObject node=details.optJSONObject(i);if(node!=null)byName.put(node.optString("name"),node);}
    dialog=new ReferenceUi.Modal(a,callback==null?NetworkWorkspaceUi.roleName(role)+"节点":"选择固定出口节点");
  }
  int dp(int n){return ReferenceUi.dp(a,n);}
  int rowHeight(){return dp(Math.max(58,18+Math.round(32*a.getResources().getConfiguration().fontScale)));}
  ReferenceUi.Modal show(){
    dialog.note(source.optString("name")+" · "+names.size()+" 个节点");
    if(callback!=null)dialog.note("选择一个 SOCKS5 节点作为固定出口。其他协议暂不支持作为出口，入口仍可使用它们。");
    else if(source.optBoolean("stale"))dialog.note("这是上次成功读取的节点，当前订阅地址尚未更新成功。");
    ListView list=new ListView(a) {
      @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked()==MotionEvent.ACTION_DOWN && getParent()!=null) {
          getParent().requestDisallowInterceptTouchEvent(canScrollVertically(1) || canScrollVertically(-1));
        }
        return super.dispatchTouchEvent(event);
      }
    };
    list.setDivider(null);list.setNestedScrollingEnabled(true);
    adapter=new NodeAdapter();list.setAdapter(adapter);
    Rect frame=new Rect();a.getWindow().getDecorView().getWindowVisibleDisplayFrame(frame);
    int height=frame.height()>0?frame.height():a.getResources().getDisplayMetrics().heightPixels;
    int max=Math.max(dp(112),(int)(height*.82)-dp(callback==null?210:300));
    dialog.body.addView(list,new LinearLayout.LayoutParams(-1,Math.min(max,Math.max(dp(56),names.size()*rowHeight()))));
    if(names.isEmpty())dialog.note("尚未读取到节点，请更新订阅。");
    error=ReferenceUi.text(a,"",12,ReferenceUi.RED,false);error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);dialog.body.addView(error);
    dialog.buttons(callback==null?"关闭":"取消",dialog::dismiss,callback==null?"":"确定",this::confirm);dialog.show();return dialog;
  }
  void confirm(){
    if(callback==null||checking)return;String key=selectedKey,name=selectedName;checking=true;dialog.primary().setEnabled(false);dialog.primary().setText("正在检查…");
    NetworkWorkspaceUi.<Runnable>readSource(a,task->{
      NetworkCatalog catalog=NetworkWorkspaceUi.openCatalog(a,task);
      JSONObject current=catalog.subscription(role,id);
      if(current==null||!url.equals(current.optString("url"))||addressRevision!=current.optLong("addressRevision")||!NetworkWorkspaceUi.hasCurrentCacheMetadata(current))
        throw new SubscriptionTask.Failure("[read] 订阅已修改或暂不可用，请关闭后重新选择当前订阅。");
      JSONObject node=NetworkSourceSelection.node(current,key,name);
      if(!NetworkSourceSelection.socks5(node))throw new SubscriptionTask.Failure("[read] 请选择一个有效的 SOCKS5 出口节点。");
      String chosen=node.optString("name");
      return ()->callback.selected(catalog,key,chosen);
    },(selected,message)->{
      checking=false;
      if(a.isDestroyed()||a.isFinishing()||!dialog.isShowing())return;
      if(!message.isEmpty()){error.setText(message);dialog.primary().setEnabled(true);dialog.primary().setText("确定");dialog.resize();return;}
      dialog.dismiss();selected.run();
    });
  }
  final class NodeAdapter extends BaseAdapter {
    public int getCount(){return names.size();}
    public String getItem(int position){return names.get(position);}
    public long getItemId(int position){return position;}
    public View getView(int position,View recycled,ViewGroup parent){
      LinearLayout row;
      FrameLayout radioHost;View radioRing,radioDot;
      if(recycled instanceof LinearLayout&&((LinearLayout)recycled).getChildCount()==3&&((LinearLayout)recycled).getChildAt(0) instanceof FrameLayout){
        row=(LinearLayout)recycled;
        radioHost=(FrameLayout)row.getChildAt(0);
        radioRing=radioHost.getChildAt(0);
        radioDot=radioHost.getChildAt(1);
      }else{
        row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(7),dp(10),dp(7));row.setMinimumHeight(rowHeight());
        radioHost=new FrameLayout(a);radioHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        radioRing=new View(a);radioHost.addView(radioRing,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        radioDot=new View(a);radioHost.addView(radioDot,new FrameLayout.LayoutParams(dp(10),dp(10),Gravity.CENTER));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(dp(22),dp(22));rp.setMarginEnd(dp(10));
        row.addView(radioHost,rp);
        LinearLayout labels=DesignUi.column(a);TextView name=ReferenceUi.workspaceText(a,"",14,ReferenceUi.inkPrimary(),true);name.setTypeface(ReferenceUi.TYPE_SEMIBOLD);ReferenceUi.single(name);labels.addView(name);labels.addView(ReferenceUi.workspaceText(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));row.addView(ReferenceUi.more(a,()->{}),new LinearLayout.LayoutParams(dp(44),dp(44)));
        ReferenceUi.attachPressScale(row,0.985f);
      }
      String name=getItem(position);View more=row.getChildAt(2);more.setVisibility(callback==null?View.VISIBLE:View.GONE);more.setOnClickListener(v->{ReferenceUi.hapticTick(v);NetworkShareUi.nodeMenu(a,source,name);});JSONObject node=byName.get(name);String key=node==null?"":node.optString("configFingerprint");
      boolean supported=NetworkSourceSelection.socks5(node)&&!key.isEmpty();
      boolean chosen=callback!=null&&!key.isEmpty()&&key.equals(selectedKey)&&name.equals(selectedName);
      radioHost.setVisibility(callback==null?View.GONE:View.VISIBLE);
      radioRing.setBackground(chosen
          ?new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0xff0067d8,0xff6da4ff,Math.max(2,Math.round(ReferenceUi.dpF(a,2f))))
          :new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0x3c111827,0x44ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.5f)))));
      radioDot.setBackground(new ReferenceUi.AdaptiveSurface(a,999,0xff0067d8,0xff6da4ff));
      radioDot.setVisibility(chosen?View.VISIBLE:View.GONE);
      LinearLayout labels=(LinearLayout)row.getChildAt(1);
      TextView titleView=(TextView)labels.getChildAt(0);
      titleView.setText(NetworkWorkspaceUi.nodeName(name));
      titleView.setTextColor(chosen?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
      NetworkCountryIcon.bind(titleView,NetworkCountryHint.code(name),"node",16);
      String type=node==null?"协议未识别":node.optString("type");
      TextView subView=(TextView)labels.getChildAt(1);
      subView.setText(callback!=null&&!supported?a.getString(R.string.network_exit_unsupported,type):type);
      subView.setTextColor(ReferenceUi.secondaryInk());
      row.setBackground(new ReferenceUi.AdaptiveSurface(a,12,
          chosen?0xfff5f9ff:0xffffffff,chosen?0xff1a263b:0xff1b1e26,
          chosen?0xff8fb4ff:0x18111827,chosen?0xff4675b8:0x1effffff));
      row.setSelected(chosen);row.setAlpha(callback!=null&&!supported?.55f:1f);row.setFocusable(callback!=null);
      row.setContentDescription(NetworkWorkspaceUi.nodeName(name)+"，"+type+(callback!=null&&!supported?"，暂不能作为固定出口":chosen?"，已选择":""));
      row.setOnClickListener(callback==null?null:v->{
        if(checking)return;
        if(!supported){ReferenceUi.hapticReject(v);error.setText(R.string.network_exit_socks_only);dialog.resize();return;}
        ReferenceUi.hapticTick(v);
        selectedKey=key;selectedName=name;error.setText("");notifyDataSetChanged();
      });return row;
    }
  }
}
