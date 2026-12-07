package local.pocketchat;

import android.app.*;import android.content.*;import android.graphics.Color;import android.os.*;import android.view.*;import android.widget.*;
import org.json.*;import java.util.*;import java.util.concurrent.*;

/** Three native tabs over the existing per-window network implementation. */
final class NetworkWorkspaceUi {
  private static final ExecutorService libraryWorker=Executors.newSingleThreadExecutor();
  final Activity a;final FrameLayout host;final Handler main=new Handler(Looper.getMainLooper());final ExecutorService reader=Executors.newSingleThreadExecutor();
  final NetworkCatalogUi catalogUi;final NetworkWindowDialogsUi windowDialogs;
  LinearLayout root,box,tabHost,feedbackHost;Button filterButton;TextView pageSummary;ScrollView scroll;NetworkCatalog catalog;JSONArray windows=new JSONArray();int tab,filter,focus=-1;boolean focusPending,reading,closed,lastDark;long lastRead;String lastRendered="";Runnable afterRead;
  NetworkWorkspaceUi(Activity a,FrameLayout host){this.a=a;this.host=host;this.lastDark=AppAppearance.dark();this.catalogUi=new NetworkCatalogUi(this);this.windowDialogs=new NetworkWindowDialogsUi(this);}
  int dp(int n){return ReferenceUi.dp(a,n);}
  void syncRootAppearance(){
    if(root==null)return;
    lastDark=AppAppearance.dark();
    root.setBackgroundColor(ReferenceUi.BG);
    AppAppearance.apply(root);
  }
  void onAppearanceChanged(){
    if(root==null)return;
    syncRootAppearance();
    if(root.getParent()==host)render();
  }
  void show(int requested){
    tab=Math.max(0,Math.min(2,requested));
    if(root==null)layout();
    else{
      boolean reattached=root.getParent()!=host;
      if(reattached){host.removeAllViews();host.addView(root,new FrameLayout.LayoutParams(-1,-1));}
      if(reattached||lastDark!=AppAppearance.dark())syncRootAppearance();
      render();
    }
    fetch();
  }
  void layout(){
    lastDark=AppAppearance.dark();lastRendered="";root=DesignUi.column(a);root.setBackgroundColor(ReferenceUi.BG);
    root.setClipChildren(false);root.setClipToPadding(false);
    LinearLayout head=DesignUi.row(a);head.setPadding(dp(22),dp(14),dp(18),dp(14));head.setClipChildren(false);head.setClipToPadding(false);
    LinearLayout heading=DesignUi.column(a);
    TextView title=ReferenceUi.displayTitle(a,"网络",false);
    heading.addView(title);
    pageSummary=ReferenceUi.tabular(NetworkWorkspaceStyle.text(a,"正在读取网络信息",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    pageSummary.setPadding(0,dp(4),dp(6),0);pageSummary.setMaxLines(2);pageSummary.setEllipsize(android.text.TextUtils.TruncateAt.END);
    heading.addView(pageSummary);
    head.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
    Button refresh=NetworkWorkspaceStyle.glassAction(a,"refresh","刷新网络状态",()->{lastRead=0;fetch();});
    head.addView(refresh,new LinearLayout.LayoutParams(dp(50),dp(50)));
    Button more=NetworkWorkspaceStyle.glassAction(a,"more","网络更多操作",this::networkMore);
    LinearLayout.LayoutParams menu=new LinearLayout.LayoutParams(dp(50),dp(50));menu.leftMargin=dp(8);head.addView(more,menu);
    root.addView(head,new LinearLayout.LayoutParams(-1,-2));
    tabHost=DesignUi.column(a);tabHost.setPadding(dp(20),0,dp(20),dp(14));root.addView(tabHost);
    filterButton=NetworkWorkspaceStyle.smallAction(a,"",()->{filter=0;focus=-1;scroll.scrollTo(0,0);render();});
    filterButton.setContentDescription("清除网络筛选");filterButton.setVisibility(View.GONE);
    LinearLayout.LayoutParams filtered=new LinearLayout.LayoutParams(-2,-2);filtered.leftMargin=dp(20);filtered.rightMargin=dp(20);filtered.bottomMargin=dp(8);root.addView(filterButton,filtered);
    feedbackHost=DesignUi.column(a);root.addView(feedbackHost,new LinearLayout.LayoutParams(-1,-2));
    FrameLayout viewport=new FrameLayout(a);viewport.setClipChildren(true);viewport.setClipToPadding(true);
    scroll=new ScrollView(a);scroll.setFillViewport(false);scroll.setClipToPadding(false);box=DesignUi.column(a);box.setPadding(dp(20),0,dp(20),dp(18));
    scroll.addView(box);viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    ReferenceUi.attachScrollTopEdge(viewport,scroll);
    root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));host.removeAllViews();host.addView(root,new FrameLayout.LayoutParams(-1,-1));render();
  }
  void setBottomInset(int footerHeight){
    if(box==null||scroll==null)return;
    // Make the dock's safe end part of the measured child. ScrollView's touch
    // interception can reject short content whose range is only outer padding.
    int bottom=dp(18)+Math.max(0,footerHeight);
    if(box.getPaddingBottom()!=bottom)box.setPadding(box.getPaddingLeft(),box.getPaddingTop(),box.getPaddingRight(),bottom);
    if(scroll.getPaddingBottom()!=0)scroll.setPadding(scroll.getPaddingLeft(),scroll.getPaddingTop(),scroll.getPaddingRight(),0);
  }
  void networkMore(){ReferenceUi.Modal d=new ReferenceUi.Modal(a,"网络").asSheet();if(tab==0)ReferenceUi.menuAction(d,"筛选环境",()->{d.dismiss();filters();});ReferenceUi.menuAction(d,"导入网络",()->{d.dismiss();a.startActivity(new Intent(a,NetworkImportActivity.class));});d.show();}
  void select(int next){tab=next;if(a instanceof MainActivity)((MainActivity)a).hub.networkTab=next;filter=0;scroll.scrollTo(0,0);render();}
  /** Runs on the metadata reader. UI callbacks consume this captured identity only. */
  static void readUiMetadata(Context c,JSONArray list){for(int i=0;i<list.length();i++){
    JSONObject item=list.optJSONObject(i),row=item==null?null:item.optJSONObject("row");if(row==null)continue;
    NetworkCatalog.put(item,"pendingNetwork",false);item.remove("pendingConfig");item.remove("pendingAction");
    try{
      Context profile=Profiles.context(c,row.optInt("slot"));EnvironmentSpec.Identity expected=new EnvironmentSpec.Identity(row.optInt("slot"),row.optInt("generation"),row.optString("environmentId"));
      NetworkRegion.read(profile);
      JSONObject metadata=EnvironmentSpecRuntime.withIntent(profile,()->{
        EnvironmentSpecRuntime.requireIdentity(profile,expected);JSONObject pending=NetworkChanges.pendingStrict(profile);
        if(!NetworkChanges.identityMatches(pending,expected.json()))throw new java.io.IOException("Changed environment");
        if(pending.length()>0&&(!("apply".equals(pending.optString("action"))||"external".equals(pending.optString("action")))||pending.optJSONObject("config")==null))throw new java.io.IOException("Invalid saved candidate");
        EnvironmentSpec spec=new EnvironmentSpecRepository(profile).load();if(!spec.identity.equals(expected))throw new java.io.IOException("Changed environment");
        SharedPreferences preferences=profile.getSharedPreferences("chat",0);JSONObject marker=NetworkChanges.intent(pending);
        byte[] activeBytes=new SecretStore(profile).get("network");JSONObject activeConfig=activeBytes==null?new JSONObject():EnvironmentSpecRepository.strictObject(activeBytes);
        try{NetworkShareSelection.migrate(profile,expected,activeConfig,pending.toString(),spec);}catch(Exception unavailable){/* Sharing reports its own typed read failure; editing stays independent. */}
        JSONObject result=J.obj("available",true,"environmentId",expected.environmentId,"generation",expected.generation,"desiredRevision",spec.desiredRevision,"appliedRevision",spec.appliedRevision,"pending",pending,"candidateId",pendingCandidateId(pending,marker),"pendingReady",marker==null||"ready".equals(marker.optString("state")),"mode",preferences.getString("networkMode","external"),"currentConfig",activeConfig,"externalConfig",J.obj("proxy",preferences.getString("proxy",""),"requireExternalVpn",preferences.getBoolean("requireExternalVpn",true)),"baseline",NetworkChanges.hash(profile));
        EnvironmentSpecRuntime.requireIdentity(profile,expected);return result;
      });
      JSONObject pending=metadata.optJSONObject("pending");NetworkCatalog.put(item,"uiMetadata",metadata);NetworkCatalog.put(item,"config",metadata.optJSONObject("currentConfig"));NetworkCatalog.put(item,"pendingNetwork",pending.length()>0);NetworkCatalog.put(item,"pendingAction",pending.optString("action"));NetworkCatalog.put(item,"pendingConfig",pending.optJSONObject("config"));
    }catch(Exception unavailable){NetworkCatalog.put(item,"uiMetadata",J.obj("available",false,"environmentId",row.optString("environmentId"),"generation",row.optLong("generation")));}
  }}
  void fetch(){if(closed||reading||SystemClock.elapsedRealtime()-lastRead<1800)return;reading=true;lastRead=SystemClock.elapsedRealtime();background(()->{NetworkCatalog next=new NetworkCatalog(a);JSONArray list=WindowNetworkState.windows(a);readUiMetadata(a,list);main.post(()->{reading=false;if(closed)return;catalog=next;windows=list;if(root!=null&&root.getParent()==host)render();if(afterRead!=null){Runnable done=afterRead;afterRead=null;done.run();}});});}
  void reload(){lastRead=0;fetch();}
  void close(){closed=true;reader.shutdownNow();main.removeCallbacksAndMessages(null);}
  WindowNetworkState state(JSONObject item){JSONObject row=item.optJSONObject("row"),stored=item.optJSONObject("runtime"),runtime=stored==null?new JSONObject():J.parse(stored.toString());boolean live=item.optBoolean("live");JSONObject metadata=item.optJSONObject("uiMetadata");if(metadata!=null&&metadata.optBoolean("available")&&row.optString("environmentId").equals(metadata.optString("environmentId"))&&row.optLong("generation")==metadata.optLong("generation")){NetworkCatalog.put(runtime,"uiDesiredRevision",metadata.optLong("desiredRevision"));NetworkCatalog.put(runtime,"uiAppliedRevision",metadata.optLong("appliedRevision"));}NetworkCatalog.put(runtime,"uiLive",live);return new WindowNetworkState(a,row,item.optJSONObject("config"),runtime,live,System.currentTimeMillis());}
  void render(){if(box==null)return;if(lastDark!=AppAppearance.dark())syncRootAppearance();StringBuilder key=new StringBuilder((AppAppearance.dark()?"D|":"L|")+tab+"|"+filter+"|"+focus+"|");if(catalog!=null){key.append(catalog.readError()).append(catalog.data.toString());for(int i=0;i<windows.length();i++){JSONObject item=windows.optJSONObject(i);WindowNetworkState s=state(item);key.append(s.name).append(s.state).append(s.connected).append(setupOnly(s,item)).append(s.mainline()).append(windowSubline(s)).append(NativeNetwork.hash(s.config.toString())).append(metadataSummary(item)).append(pendingSummary(item)).append(s.runtime.optLong("appliedRevision"));}}if(key.toString().equals(lastRendered)&&!focusPending)return;lastRendered=key.toString();boolean locate=focusPending;int y=scroll.getScrollY();filterButton.setVisibility(tab==0&&filter!=0?View.VISIBLE:View.GONE);filterButton.setText((filter==1?"已连接":"待连接 / 未配置")+" · 清除筛选");filterButton.setContentDescription((filter==1?"已连接":"待连接或未配置")+"，清除网络筛选");updatePageSummary();tabHost.removeAllViews();tabHost.addView(NetworkWorkspaceStyle.tabs(a,tab,this::select));box.removeAllViews();if(catalog==null){TextView t=NetworkWorkspaceStyle.text(a,"正在读取窗口网络…",ReferenceUi.SECONDARY_SIZE,ReferenceUi.MUTED,false);box.addView(t);return;}if(!catalog.readError().isEmpty()){empty("网络库暂时无法读取",catalog.readError());box.addView(ReferenceUi.link(a,"重新读取",this::reload),new LinearLayout.LayoutParams(-1,dp(48)));if(tab==0)renderWindows();}else if(tab==0)renderWindows();else if(tab==1)renderSubscriptions();else renderExits();scroll.post(()->{if(!locate)scroll.scrollTo(0,y);});}
  void focus(int slot){focus=slot;focusPending=true;filter=0;tab=0;}
  void updatePageSummary(){
    if(pageSummary==null)return;
    if(catalog==null){pageSummary.setText("正在读取网络信息");return;}
    if(!catalog.readError().isEmpty()){pageSummary.setText("网络库暂时不可用");return;}
    if(tab==0){
      int count=0,connected=0;
      for(int i=0;i<windows.length();i++){WindowNetworkState s=state(windows.optJSONObject(i));if(matches(s))count++;if(s.connected)connected++;}
      pageSummary.setText(filter==0?windows.length()+" 个环境 · "+connected+" 个已连接":count+" 个筛选结果 · 共 "+windows.length()+" 个环境");
    }else if(tab==1)pageSummary.setText(catalog.subscriptions(NetworkCatalog.ENTRY).length()+" 个入口订阅");
    else pageSummary.setText(catalog.subscriptions(NetworkCatalog.EXIT).length()+" 个出口订阅 · "+catalog.exits().length()+" 个固定出口");
  }
  void renderWindows(){
    if(catalog!=null&&windows.length()>0&&filter==0){
      int connectedCount=0;
      for(int i=0;i<windows.length();i++)if(state(windows.optJSONObject(i)).connected)connectedCount++;
      int entrySubs=catalog.subscriptions(NetworkCatalog.ENTRY).length();
      int exitNodes=catalog.exits().length()+catalog.subscriptions(NetworkCatalog.EXIT).length();

      LinearLayout hero=DesignUi.column(a);
      hero.setPadding(dp(18),dp(14),dp(18),dp(15));
      hero.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,22f));

      LinearLayout topRow=DesignUi.row(a);topRow.setGravity(Gravity.CENTER_VERTICAL);
      TextView eyebrow=ReferenceUi.crisp(NetworkWorkspaceStyle.text(a,"独立线路调度中心",12,ReferenceUi.secondaryInk(),true));
      eyebrow.setTypeface(ReferenceUi.TYPE_SEMIBOLD);eyebrow.setLetterSpacing(0.015f);
      topRow.addView(eyebrow,new LinearLayout.LayoutParams(0,-2,1));

      int stColor=connectedCount>0?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
      TextView statusChip=ReferenceUi.tabular(ReferenceUi.crisp(NetworkWorkspaceStyle.text(a,connectedCount>0?(connectedCount+" 线路在线"):"待配置连接",11,stColor,true)));
      statusChip.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      statusChip.setGravity(Gravity.CENTER_VERTICAL);
      statusChip.setPadding(dp(9),dp(4),dp(9),dp(4));
      statusChip.setCompoundDrawables(new ReferenceSurfaces.HaloDotDrawable(a,stColor),null,null,null);
      statusChip.setCompoundDrawablePadding(dp(5));
      statusChip.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,999,
          connectedCount>0?0x160f7344:0x0e0f172a,connectedCount>0?0x2634d38b:0x16ffffff));
      topRow.addView(statusChip,new LinearLayout.LayoutParams(-2,-2));
      hero.addView(topRow,new LinearLayout.LayoutParams(-1,-2));

      LinearLayout metrics=ReferenceUi.specStrip(a,new String[][]{
          {"在线环境",connectedCount+" / "+windows.length()},
          {"入口订阅",entrySubs+" 个"},
          {"出口资源",exitNodes+" 项"}
      });
      LinearLayout.LayoutParams mLp=new LinearLayout.LayoutParams(-1,-2);mLp.topMargin=dp(11);
      hero.addView(metrics,mLp);

      LinearLayout.LayoutParams ovLp=new LinearLayout.LayoutParams(-1,-2);ovLp.bottomMargin=dp(12);
      box.addView(hero,ovLp);
    }
    LinearLayout group=DesignUi.column(a);int count=0;
    for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i);WindowNetworkState s=state(item);if(!matches(s))continue;
      TextView name=NetworkWorkspaceStyle.text(a,s.name,ReferenceUi.CARD_TITLE_SIZE,ReferenceUi.TEXT,true);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
      String connectionLabel=s.connected?"已连接":item.optBoolean("pendingNetwork")?"等待应用":"未运行".equals(s.state)?"未连接":s.state;
      TextView status=NetworkWorkspaceStyle.status(a,connectionLabel,s.color());status.setContentDescription("网络状态："+connectionLabel);
      LinearLayout details=DesignUi.column(a);
      boolean setup=setupOnly(s,item);
      if(setup){
        TextView hint=NetworkWorkspaceStyle.text(a,"选择连接方式",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);details.addView(hint);
      }else{
        TextView line=ReferenceUi.tabular(NetworkWorkspaceStyle.text(a,compactWindowLine(s),ReferenceUi.SECONDARY_SIZE,s.connected?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk(),false));line.setContentDescription(s.mainline());details.addView(line);
        TextView routeLabel=NetworkWorkspaceStyle.text(a,windowSubline(s),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);routeLabel.setPadding(0,dp(3),0,0);details.addView(routeLabel);
      }
      LinearLayout actions=DesignUi.row(a);actions.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
      Button edit=NetworkWorkspaceStyle.rowAction(a,setup?"配置":"编辑",()->edit(item));edit.setContentDescription("编辑网络 · "+s.name);
      actions.addView(edit,new LinearLayout.LayoutParams(DesignUi.actionWidth(edit,64),-2));
      Button more=ReferenceUi.more(a,()->{ReferenceUi.hapticTick(actions);more(item);});ReferenceUi.attachPressScale(more,0.90f);more.setContentDescription(s.name+"的更多网络操作");
      actions.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
      LinearLayout row=setup?new SetupRow(name,status,details,actions,s.slot):new WindowRow(name,status,details,actions);
      JSONObject running=runningConfiguration(s);
      if(running!=null&&"internal".equals(running.optString("mode")))runningRoute(row,running);
      if(item.optBoolean("pendingNetwork")){
        TextView pending=NetworkWorkspaceStyle.text(a,"等待应用 · "+pendingSummary(item),ReferenceUi.SECONDARY_SIZE,ReferenceUi.amberInk(),false);
        pending.setText(pendingPresentation(item));pending.setContentDescription("等待应用 · "+pendingSummary(item));
        pending.setPadding(dp(10),dp(8),dp(10),dp(8));
        pending.setBackground(new ReferenceUi.AdaptiveSurface(a,12,0x14d97706,0x24ff9248));
        LinearLayout.LayoutParams saved=new LinearLayout.LayoutParams(-1,-2);saved.topMargin=dp(8);row.addView(pending,saved);
      }
      row.setBackground(NetworkWorkspaceStyle.card(a,windows.length()>1&&s.slot==focus));
      ReferenceUi.attachPressScale(row,0.985f);
      row.setOnClickListener(v->{ReferenceUi.hapticTick(v);details(item);});row.setFocusable(true);
      String description=s.name+"，"+connectionLabel+"，"+s.mainline()+"，"+windowSubline(s);
      if(running!=null&&"internal".equals(running.optString("mode")))description+="，入口："+displayEntry(running)+"，固定出口："+displayExit(running)+"，目的地：ChatGPT";
      if(item.optBoolean("pendingNetwork"))description+="，等待应用："+pendingSummary(item);
      row.setContentDescription(description+"，查看窗口详情");
      LinearLayout.LayoutParams card=new LinearLayout.LayoutParams(-1,-2);if(count>0)card.topMargin=dp(10);group.addView(row,card);count++;
      if(s.slot==focus){
        if(focusPending){focusPending=false;row.post(()->scroll.smoothScrollTo(0,group.getTop()+row.getTop()));}
      }
    }
    if(count==0)empty("没有匹配的窗口",filter==0?"创建环境后会在这里显示网络。":"调整筛选即可查看其他窗口。");
    else{
      box.addView(group,new LinearLayout.LayoutParams(-1,-2));
      if(filter==0){
        LinearLayout importCard=DesignUi.row(a);
        importCard.setGravity(Gravity.CENTER_VERTICAL);
        importCard.setPadding(dp(16),dp(14),dp(14),dp(14));
        importCard.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
            new ReferenceSurfaces.DashedGlassDrawable(a,20f),
            new ReferenceSurfaces.AdaptiveSurface(a,20,Color.WHITE,Color.WHITE)));
        ImageView netIcon=new ImageView(a);
        netIcon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(a,"globe",42,false,false));
        netIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        importCard.addView(netIcon,new LinearLayout.LayoutParams(dp(42),dp(42)));
        LinearLayout copy=DesignUi.column(a);copy.setPadding(dp(12),0,dp(8),0);
        TextView h=ReferenceUi.crisp(NetworkWorkspaceStyle.text(a,"导入订阅或代理节点",15,ReferenceUi.inkPrimary(),true));
        h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);copy.addView(h);
        TextView sub=NetworkWorkspaceStyle.text(a,"支持 Clash 订阅与 SOCKS5 / HTTP 固定出口",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
        sub.setPadding(0,dp(3),0,0);copy.addView(sub);
        importCard.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        ImageView chev=new ImageView(a);chev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        importCard.addView(chev,new LinearLayout.LayoutParams(dp(14),dp(14)));
        importCard.setClickable(true);importCard.setFocusable(true);
        importCard.setContentDescription("导入订阅或代理节点");
        ReferenceUi.attachPressScale(importCard,0.985f);
        importCard.setOnClickListener(v->{ReferenceUi.hapticClick(v);a.startActivity(new Intent(a,NetworkImportActivity.class));});
        LinearLayout.LayoutParams icLp=new LinearLayout.LayoutParams(-1,-2);icLp.topMargin=dp(12);
        box.addView(importCard,icLp);
      }
    }
  }
  /** Only replace empty placeholders; observations and pending work keep their full detail. */
  static boolean setupOnly(WindowNetworkState state,JSONObject item){
    JSONObject meta=metadata(item);
    return "未配置".equals(state.state)&&!state.connected&&state.ip.isEmpty()&&state.region.isEmpty()
      &&"延迟未测".equals(state.latency)&&runningConfiguration(state)==null&&!item.optBoolean("pendingNetwork")
      &&meta.optBoolean("available")&&!state.environmentId.isEmpty()&&state.environmentId.equals(meta.optString("environmentId"))
      &&state.environmentGeneration==meta.optLong("generation",-1);
  }
  static String compactWindowLine(WindowNetworkState state){
    String address=state.ip.isEmpty()?"IP 待核验":state.connected?state.ip:"上次 "+state.ip;
    String latency="延迟未测".equals(state.latency)?"未测速":state.latency;
    return (state.region.isEmpty()?"":state.region+" · ")+address+" · "+latency;
  }
  void runningRoute(LinearLayout row,JSONObject running){
    LinearLayout route=DesignUi.column(a);route.setPadding(0,dp(8),0,dp(2));
    View divider=new View(a);divider.setBackgroundColor(AppAppearance.color(DesignUi.LINE));
    LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)/2));rule.bottomMargin=dp(7);route.addView(divider,rule);
    String[] labels={"入口","固定出口","目的地"},values={displayEntry(running),displayExit(running),"ChatGPT"};
    String[] countries={NetworkCountryHint.code(running.optString("entry")),exitCountry(running),""};
    for(int i=0;i<labels.length;i++){
      LinearLayout stage=DesignUi.row(a);stage.setGravity(Gravity.TOP);stage.setMinimumHeight(dp(26));
      View marker=NetworkWorkspaceStyle.routeMark(a,i,i==labels.length-1);stage.addView(marker,new LinearLayout.LayoutParams(dp(20),-1));
      TextView label=NetworkWorkspaceStyle.text(a,labels[i],11,ReferenceUi.MUTED,false);label.setSingleLine(true);
      label.setPadding(0,dp(2),0,dp(4));
      int labelWidth=Math.max(dp(58),(int)Math.ceil(label.getPaint().measureText(labels[i]))+dp(8));stage.addView(label,new LinearLayout.LayoutParams(labelWidth,-2));
      TextView value=NetworkWorkspaceStyle.text(a,NetworkCountryIcon.labeled(values[i],countries[i]),ReferenceUi.SECONDARY_SIZE,ReferenceUi.TEXT,false);
      NetworkCountryIcon.bind(value,countries[i],i==labels.length-1?"globe":"node");
      value.setPadding(0,dp(1),0,dp(4));stage.addView(value,new LinearLayout.LayoutParams(0,-2,1));route.addView(stage);
    }
    LinearLayout.LayoutParams steps=new LinearLayout.LayoutParams(-1,-2);steps.topMargin=dp(4);row.addView(route,steps);
  }
  /** Empty configurations need one readable identity row, not a full telemetry card. */
  final class SetupRow extends LinearLayout {
    final LinearLayout identity,actions;final TextView name;Boolean stacked;
    SetupRow(TextView name,TextView status,LinearLayout details,LinearLayout actions,int slot){
      super(a);this.name=name;this.actions=actions;setGravity(Gravity.CENTER_VERTICAL);
      setPadding(dp(16),dp(14),dp(8),dp(14));
      identity=DesignUi.row(a);identity.setGravity(Gravity.CENTER_VERTICAL);
      EnvironmentWorkspaceStyle.Emblem emblem=new EnvironmentWorkspaceStyle.Emblem(a,false);emblem.bind(slot);
      identity.addView(emblem,new LinearLayout.LayoutParams(dp(44),dp(44)));
      LinearLayout copy=DesignUi.column(a);copy.addView(name,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout meta=DesignUi.row(a);meta.setGravity(Gravity.CENTER_VERTICAL);meta.addView(status,new LinearLayout.LayoutParams(-2,-2));
      TextView separator=NetworkWorkspaceStyle.text(a,"·",11,ReferenceUi.MUTED,false);separator.setPadding(dp(5),0,dp(5),0);separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);meta.addView(separator);
      for(int i=0;i<details.getChildCount();i++)if(details.getChildAt(i) instanceof TextView)((TextView)details.getChildAt(i)).setTextSize(ReferenceUi.SECONDARY_SIZE);
      meta.addView(details,new LinearLayout.LayoutParams(0,-2,1));
      LinearLayout.LayoutParams metadata=new LinearLayout.LayoutParams(-1,-2);metadata.topMargin=dp(4);copy.addView(meta,metadata);
      LinearLayout.LayoutParams label=new LinearLayout.LayoutParams(0,-2,1);label.leftMargin=dp(12);identity.addView(copy,label);
      addView(identity,new LinearLayout.LayoutParams(0,-2,1));addView(actions,new LinearLayout.LayoutParams(-2,-2));
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int available=MeasureSpec.getMode(widthSpec)==MeasureSpec.UNSPECIFIED?Integer.MAX_VALUE:MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
      boolean narrow=available<=dp(304)||getResources().getConfiguration().fontScale>=1.35f;
      if(stacked==null||stacked!=narrow){
        stacked=narrow;setOrientation(narrow?VERTICAL:HORIZONTAL);
        identity.setLayoutParams(new LinearLayout.LayoutParams(narrow?-1:0,-2,narrow?0:1));name.setMaxLines(narrow?3:2);
        LinearLayout.LayoutParams buttons=new LinearLayout.LayoutParams(-2,-2);buttons.gravity=Gravity.END;
        if(narrow)buttons.topMargin=dp(3);else buttons.leftMargin=dp(4);actions.setLayoutParams(buttons);
      }
      super.onMeasure(widthSpec,heightSpec);
    }
  }
  /** Compact at normal widths; full-width details and separate actions at large font sizes. */
  final class WindowRow extends LinearLayout {
    final LinearLayout head,body,details,actions;final TextView name,status;
    Boolean stackedActions,stackedHeading;
    WindowRow(TextView name,TextView status,LinearLayout details,LinearLayout actions){
      super(a);this.name=name;this.status=status;this.details=details;this.actions=actions;
      setOrientation(VERTICAL);setPadding(dp(16),dp(13),dp(12),dp(12));
      head=DesignUi.row(a);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(-2,-2);badge.leftMargin=dp(8);head.addView(status,badge);addView(head);
      body=DesignUi.row(a);body.setGravity(Gravity.CENTER_VERTICAL);body.addView(details,new LinearLayout.LayoutParams(0,-2,1));body.addView(actions,new LinearLayout.LayoutParams(-2,-2));
      LinearLayout.LayoutParams content=new LinearLayout.LayoutParams(-1,-2);content.topMargin=dp(4);addView(body,content);
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int available=MeasureSpec.getMode(widthSpec)==MeasureSpec.UNSPECIFIED?Integer.MAX_VALUE:MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
      float fontScale=getResources().getConfiguration().fontScale;
      boolean stackActions=available<=dp(304)||fontScale>=1.35f,stackHeading=available<dp(250)||fontScale>=1.4f;
      if(stackedActions==null||stackedActions!=stackActions){
        stackedActions=stackActions;body.setOrientation(stackActions?VERTICAL:HORIZONTAL);
        details.setLayoutParams(new LinearLayout.LayoutParams(stackActions?-1:0,-2,stackActions?0:1));
        LinearLayout.LayoutParams buttons=new LinearLayout.LayoutParams(-2,-2);buttons.gravity=stackActions?Gravity.END:Gravity.TOP;
        if(stackActions)buttons.topMargin=dp(3);else buttons.leftMargin=dp(8);actions.setLayoutParams(buttons);
      }
      if(stackedHeading==null||stackedHeading!=stackHeading){
        stackedHeading=stackHeading;head.setOrientation(stackHeading?VERTICAL:HORIZONTAL);head.setGravity(stackHeading?Gravity.START:Gravity.CENTER_VERTICAL);
        name.setMaxLines(stackHeading?3:2);name.setLayoutParams(new LinearLayout.LayoutParams(stackHeading?-1:0,-2,stackHeading?0:1));
        LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(-2,-2);if(stackHeading)badge.topMargin=dp(5);else badge.leftMargin=dp(8);status.setLayoutParams(badge);
      }
      super.onMeasure(widthSpec,heightSpec);
    }
  }
  String windowSubline(WindowNetworkState state){
    JSONObject running=runningConfiguration(state);if(running==null)return "未运行".equals(state.state)?"当前没有运行线路":"运行线路待确认";
    if(!"internal".equals(running.optString("mode")))return "运行线路 · "+externalName(running);
    return "运行线路 · "+entryModeLabel(running.optString("entryMode"))+(running.optBoolean("verified")?" · 出口已核验":" · 出口核验未完成");
  }
  static String entryModeLabel(String mode){return NetworkOptimizationPolicy.label(mode);}
  static JSONObject runningConfiguration(WindowNetworkState state){JSONObject value=state.runtime.optJSONObject("runningConfiguration");long at=state.runtime.optLong("at");return state.runtime.optBoolean("uiLive")&&at>0&&state.now>=at-60000&&state.now-at<45000&&value!=null&&!state.environmentId.isEmpty()&&state.environmentId.equals(value.optString("environmentId"))&&state.environmentGeneration==value.optLong("generation",-1)&&!value.optString("mode").isEmpty()&&!value.optString("configurationFingerprint").isEmpty()?value:null;}
  static String displayEntry(JSONObject config){String entry=config.optString("entry");return entry.isEmpty()?"入口待确认":nodeName(entry);}
  static String displayExit(JSONObject config){String exit=config.optString("exitName");if("subscription".equals(config.optString("exitSource")))exit=config.optString("exitNodeName",exit);if(exit.isEmpty())exit=config.optString("exitHost");return exit.isEmpty()?"固定出口待确认":nodeName(exit);}
  static String externalName(JSONObject config){Object proxy=config.opt("proxy");return Boolean.TRUE.equals(proxy)||proxy instanceof String&&!((String)proxy).isEmpty()?"应用专用代理":"手机网络 / VPN";}
  static JSONObject metadata(JSONObject item){JSONObject value=item==null?null:item.optJSONObject("uiMetadata");return value==null?new JSONObject():value;}
  static String version(long value){return value>0?"v"+value:"待确认";}
  static String metadataSummary(JSONObject item){JSONObject meta=metadata(item);if(!meta.optBoolean("available"))return "配置版本暂时无法读取";return "已保存 "+version(meta.optLong("desiredRevision"))+" · 网页配置已确认 "+version(meta.optLong("appliedRevision"));}
  static String pendingCandidateId(JSONObject pending,JSONObject marker){return marker==null?pending.length()==0?"":"legacy:"+NativeNetwork.hash(pending.toString()):marker.optString("id");}
  static String pendingSummary(JSONObject item){JSONObject config=item.optJSONObject("pendingConfig");if(!metadata(item).optBoolean("pendingReady",true))return "保存状态待恢复";if(config==null)return "配置待确认";return "external".equals(item.optString("pendingAction"))?externalName(config):entryModeLabel(config.optString("entryMode"))+" · "+displayEntry(config)+" → "+displayExit(config);}
  CharSequence pendingPresentation(JSONObject item){
    JSONObject config=item.optJSONObject("pendingConfig");
    if(!metadata(item).optBoolean("pendingReady",true)||config==null||"external".equals(item.optString("pendingAction")))return "等待应用 · "+pendingSummary(item);
    android.text.SpannableStringBuilder text=new android.text.SpannableStringBuilder("等待应用 · "+entryModeLabel(config.optString("entryMode"))+" · ");
    NetworkCountryIcon.append(text,a,displayEntry(config),NetworkCountryHint.code(config.optString("entry")));text.append(" → ");
    NetworkCountryIcon.append(text,a,displayExit(config),exitCountry(config));return text;
  }
  static String exitCountry(JSONObject config){
    String name="subscription".equals(config.optString("exitSource"))?config.optString("exitNodeName",config.optString("exitName")):config.optString("exitName");
    return NetworkCountryHint.code(name,config.optString("exitRegion"));
  }
  static String sourceCountry(JSONObject source){
    return source==null||source.optBoolean("stale")?"":NetworkCountryHint.commonCode(NetworkSourceSelection.names(source));
  }
  JSONObject windowItem(int slot){for(int i=0;i<windows.length();i++){JSONObject item=windows.optJSONObject(i);if(item!=null&&item.optJSONObject("row").optInt("slot",-1)==slot)return item;}return null;}
  boolean matches(WindowNetworkState s){return filter==0||filter==1&&s.connected||filter==2&&!s.connected;}
  void filters(){windowDialogs.filters();}
  void empty(String title,String detail){NetworkWorkspaceStyle.empty(box,title,detail);}
  void renderSubscriptions(){catalogUi.renderSubscriptions();}
  void renderExits(){catalogUi.renderExits();}
  static String roleName(String role){return NetworkCatalog.EXIT.equals(role)?"出口":"入口";}
  static String nodeName(String name){return name.startsWith("Entry|")?name.substring(6):name.startsWith("Exit|")?name.substring(5):name;}
  static boolean hasCurrentCacheMetadata(JSONObject source){return NetworkCatalogUi.hasCurrentCacheMetadata(source);}
  boolean references(JSONObject config,String role,String id){
    if(config==null)return false;String field=NetworkCatalog.EXIT.equals(role)?"exitSubscriptionId":"entrySubscriptionId";
    if(NetworkCatalog.EXIT.equals(role)&&!"subscription".equals(config.optString("exitSource")))return false;
    String ref=config.optString(field);if(ref.isEmpty()&&NetworkCatalog.ENTRY.equals(role))ref=NativeNetwork.hash(config.optString("subscriptionUrl"));
    JSONObject source=catalog.subscription(role,ref);return source!=null&&id.equals(source.optString("id"));
  }
  boolean manualReference(JSONObject config,String id){
    if(config==null||"subscription".equals(config.optString("exitSource")))return false;
    JSONObject row=catalog.exit(config.optString("exitLibraryId",NetworkCatalog.exitId(config)));return row!=null&&id.equals(row.optString("id"));
  }
  int uses(String id){return referenceCount(null,id);}
  int sourceUses(String role,String id){return referenceCount(role,id);}
  int referenceCount(String role,String id){
    int n=0;for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i),config=item.optJSONObject("config"),pending=item.optJSONObject("pendingConfig");
      if(role==null?(manualReference(config,id)||manualReference(pending,id)):(references(config,role,id)||references(pending,role,id)))n++;
    }return n;
  }
  String updated(long at){if(at<=0)return "未记录";Calendar now=Calendar.getInstance(),date=Calendar.getInstance();date.setTimeInMillis(at);boolean today=now.get(Calendar.YEAR)==date.get(Calendar.YEAR)&&now.get(Calendar.DAY_OF_YEAR)==date.get(Calendar.DAY_OF_YEAR);return new java.text.SimpleDateFormat(today?"'今天' HH:mm":"MM-dd HH:mm",Locale.getDefault()).format(new Date(at));}
  void more(JSONObject item){windowDialogs.more(item);}
  void openChat(int slot){if(a instanceof MainActivity&&slot==Profiles.slot(a)){((MainActivity)a).hub.select(AppHub.CHAT);return;}a.startActivity(EnvironmentOverviewUi.opening(a,slot));}
  void details(JSONObject item){windowDialogs.details(item);}
  void diagnostics(JSONObject item){windowDialogs.diagnostics(item);}
  boolean diagnosticWindowCurrent(WindowNetworkState window){
    for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i),row=item==null?null:item.optJSONObject("row");
      if(row!=null&&row.optInt("slot",-1)==window.slot)return !window.environmentId.isEmpty()
        &&window.environmentId.equals(row.optString("environmentId"))&&window.environmentGeneration==row.optLong("generation")
        &&row.optBoolean("created")&&!row.optBoolean("deleting")&&!row.optBoolean("resetting");
    }return false;
  }
  static final class EditorSession {final ReferenceUi.Modal dialog;final NetworkDraft draft;final Runnable refresh;JSONObject operationResult;boolean completed;EditorSession(ReferenceUi.Modal dialog,NetworkDraft draft,Runnable refresh){this.dialog=dialog;this.draft=draft;this.refresh=refresh;}}
  static String editingContext(JSONObject item,boolean pending){return (pending?"正在编辑待应用配置":"正在编辑当前已保存配置")+"\n"+metadataSummary(item)+(!pending&&item.optBoolean("pendingNetwork")?"\n另有待应用配置，保存后将替换它。":"");}
  static EnvironmentSpec.Identity identity(WindowNetworkState expected){return new EnvironmentSpec.Identity(expected.slot,(int)expected.environmentGeneration,expected.environmentId);}
  static JSONObject operationResult(WindowNetworkState expected,JSONObject snapshot){JSONObject result=snapshot==null?null:snapshot.optJSONObject("operationResult");return result!=null&&!expected.environmentId.isEmpty()&&expected.environmentId.equals(result.optString("environmentId"))&&expected.environmentGeneration==result.optLong("generation",-1)?result:null;}
  static String operationText(JSONObject result,String message){
    if(result==null)return "操作结果待确认"+(message==null||message.isEmpty()?"":"\n"+message);
    String save=result.optString("saveState"),application=result.optString("applicationState"),scope=result.optString("scope"),title;
    if("uncertain".equals(save))title="保存结果待确认";
    else if("failed".equals(save))title="未能保存";
    else if("superseded".equals(save)||"superseded".equals(application))title="已由较新的设置替换";
    else if("cancelled".equals(application))title="待应用设置已取消";
    else if("pending".equals(application))title="等待应用";
    else if("applying".equals(application))title="连接中";
    else if("applied".equals(application))title="session".equals(scope)||"core".equals(scope)||"chromium-route".equals(scope)?"已应用":"等待应用";
    else if("failed".equals(application))title="verified".equals(result.optString("rollbackState"))?"应用失败，仍使用原线路":"stopped".equals(result.optString("rollbackState"))?"应用失败，当前未连接":"应用失败，线路状态待确认";
    else if("saved-unconfirmed".equals(application))title="已保存 · 核验未完成";
    else title="saved".equals(save)?"已保存 · 应用状态待确认":"操作结果待确认";
    String versions="已保存 "+version(result.optLong("savedRevision"))+" · 已应用 "+version(result.optLong("appliedRevision"));String detail=result.optString("message");if(detail.isEmpty())detail=message==null?"":message;
    return title+(detail.isEmpty()||detail.equals(title)?"":"\n"+detail);
  }
  EditorSession edit(JSONObject item){return windowDialogs.edit(item);}
  EditorSession editInternal(JSONObject item){return windowDialogs.editInternal(item);}
  ReferenceUi.Modal selectSubscription(NetworkDraft draft,Runnable changed){return windowDialogs.selectSubscription(draft,changed);}
  ReferenceUi.Modal selectExit(NetworkDraft draft,Runnable changed){return windowDialogs.selectExit(draft,changed);}
  ReferenceUi.Modal selectExitNode(NetworkDraft draft,JSONObject source,Runnable changed){return windowDialogs.selectExitNode(draft,source,changed);}
  ReferenceUi.Modal selectEntry(NetworkDraft draft,Runnable changed){return windowDialogs.selectEntry(draft,changed);}

  // Kept for existing entrance callers. Role and publication token bind every async result.
  void loadPool(JSONObject subscription,boolean update,Runnable next){loadPool(NetworkCatalog.ENTRY,subscription,update,next);}
  void loadPool(String role,JSONObject subscription,boolean update,Runnable next){loadPool(role,subscription,update,next,true);}
  interface PoolCompletion{void done(boolean ok,String message);}
  void loadPool(String role,JSONObject subscription,boolean update,Runnable next,boolean present){loadPool(role,subscription,update,next,present,null);}
  void loadPool(String role,JSONObject subscription,boolean update,Runnable next,boolean present,PoolCompletion completion){catalogUi.loadPool(role,subscription,update,next,present,completion);}
  boolean active(){return !closed&&!a.isDestroyed()&&!a.isFinishing();}
  void background(Runnable task){if(closed)return;try{reader.execute(task);}catch(RejectedExecutionException finished){/* Metadata reader has closed. */}}
  static void libraryWork(Runnable task){libraryWorker.execute(task);}
  void sourceBackground(Runnable task){libraryWork(task);}

  void subscriptionForm(Runnable next){subscriptionForm(NetworkCatalog.ENTRY,null,next);}
  void subscriptionForm(String role,JSONObject existing,Runnable next){catalogUi.subscriptionForm(role,existing,next);}
  void exitForm(Runnable next){exitForm(null,next);}
  void exitForm(JSONObject existing,Runnable next){catalogUi.exitForm(existing,next);}
  void subscriptionDetail(JSONObject selected){catalogUi.subscriptionDetail(selected);}
  void exitDetail(JSONObject selected){catalogUi.exitDetail(selected);}
  void operate(int slot,String action){JSONObject item=windowItem(slot);if(item==null){reload();return;}operate(state(item),action);}
  void operate(WindowNetworkState expected,String action){windowDialogs.operate(expected,action);}
  void networkMode(int slot){if(catalog==null){afterRead=()->networkMode(slot);reload();return;}JSONObject item=windowItem(slot);if(item==null){reload();return;}networkMode(state(item));}
  void networkMode(WindowNetworkState expected){windowDialogs.networkMode(expected);}
  void external(int slot,boolean proxy){external(windowItem(slot),proxy);}
  void external(JSONObject item,boolean proxy){windowDialogs.external(item,proxy);}
}
