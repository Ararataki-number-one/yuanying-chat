package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Owns per-window network dialogs, diagnostics, route editors, mode pickers,
 * and filter sheets for NetworkWorkspaceUi.
 */
final class NetworkWindowDialogsUi {
  private final NetworkWorkspaceUi ui;
  private final Activity a;

  NetworkWindowDialogsUi(NetworkWorkspaceUi ui){
    this.ui=ui;
    this.a=ui.a;
  }

  private int dp(int n){return ui.dp(n);}

  void filters(){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"筛选环境").asSheet();
    String[] choices={"全部环境","已连接","待连接 / 未配置"};
    for(int i=0;i<choices.length;i++){
      final int n=i;
      choice(d,choices[i],"",ui.filter==i,()->{ui.filter=n;ui.focus=-1;d.dismiss();ui.scroll.scrollTo(0,0);ui.render();});
    }
    d.show();
  }

  void more(JSONObject item){
    WindowNetworkState s=ui.state(item);ReferenceUi.Modal d=new ReferenceUi.Modal(a,s.name).asSheet();
    List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
    labels.add("测速");actions.add(()->operate(s,"measure"));
    labels.add("DNS 防泄漏与 DoH 检测");actions.add(()->DnsLeakUi.showForWindow(a,s));
    if(s.internal){
      labels.add("一键测速并切最快入口");actions.add(()->operate(s,"rescanAndSelectFastest"));
      labels.add("一键批量测速（仅测速）");actions.add(()->operate(s,"rescan"));
    }
    labels.add("分享整条线路");actions.add(()->NetworkShareUi.route(a,s));
    labels.add("窗口详情");actions.add(()->details(item));
    labels.add("重新连接");actions.add(()->operate(s,"reconnect"));
    labels.add("网络方式");actions.add(()->networkMode(s));
    labels.add("打开会话");actions.add(()->ui.openChat(s.slot));
    for(int i=0;i<labels.size();i++){final int n=i;ReferenceUi.menuAction(d,labels.get(i),()->{d.dismiss();actions.get(n).run();});}
    d.show();
  }

  void details(JSONObject item){
    WindowNetworkState s=ui.state(item);ReferenceUi.Modal d=new ReferenceUi.Modal(a,"窗口详情 · "+s.name);JSONObject running=NetworkWorkspaceUi.runningConfiguration(s);
    boolean runningEntryOnly=running!=null&&NetworkRoutePolicy.isEntryOnlyExit(running.optString("exitSource"));
    if(running!=null&&"internal".equals(running.optString("mode"))){
      LinearLayout kvCard=modalSectionGroup(d,"net.kv");
      LinearLayout topo=ReferenceUi.routeTopologyStrip(a,NetworkWorkspaceUi.displayEntry(running),running.optString("subscriptionName","入口订阅"),runningEntryOnly?"出站方式":"固定出口",runningEntryOnly?"入口直出":NetworkWorkspaceUi.displayExit(running),s.ip.isEmpty()?(s.region.isEmpty()?"待核验":s.region):s.ip,s.connected?ReferenceUi.greenInk():ReferenceUi.amberAccent());
      LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.setMargins(dp(12),dp(12),dp(12),dp(4));
      kvCard.addView(topo,tp);
    }
    field(d,"网络状态",s.state);field(d,"运行线路",ui.windowSubline(s));field(d,"出口地区",s.region.isEmpty()?"未标注":s.region);field(d,"出口 IP",s.ip.isEmpty()?"未核验":s.ip);field(d,s.internal?"完整线路延迟":"连接响应",s.latency);
    if(running!=null&&"internal".equals(running.optString("mode"))){JSONObject site=s.runtime.optJSONObject("website");field(d,"ChatGPT 网站响应",site!=null&&running.optString("entry").equals(site.optString("entry"))?WebsiteProbe.line(site,System.currentTimeMillis()):"网站响应未测");field(d,"运行入口订阅",running.optString("subscriptionName","待确认"));field(d,"运行入口选择",NetworkWorkspaceUi.entryModeLabel(running.optString("entryMode")));field(d,"运行入口",NetworkWorkspaceUi.displayEntry(running));field(d,runningEntryOnly?"出站方式":"运行固定出口",runningEntryOnly?"仅入口直出（无固定出口）":NetworkWorkspaceUi.displayExit(running));field(d,"出口核验",running.optBoolean("verified")?ui.updated(s.runtime.optLong("verifiedAt")):"核验未完成");}
    field(d,"配置版本",NetworkWorkspaceUi.metadataSummary(item));
    if(item.optBoolean("pendingNetwork")){
      field(d,"待应用配置",NetworkWorkspaceUi.pendingSummary(item));
      ReferenceUi.modalFooterNote(d.body,"这份设置已保存，等待安全时机应用；上方显示当前运行线路。");
    }
    if(!s.runtime.optString("issue").isEmpty()){
      LinearLayout warn=ReferenceUi.modalBanner(a,"info","线路提醒",s.runtime.optString("issue"),false);
      LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.topMargin=dp(10);d.body.addView(warn,wp);
    }
    ReferenceUi.modalSection(d.body,"诊断与管理");
    LinearLayout actions=ReferenceUi.modalGroup(a);
    if(s.internal){
      ReferenceUi.modalRowAction(actions,"network","一键测速并切最快入口",false,()->{d.dismiss();operate(s,"rescanAndSelectFastest");});
      ReferenceUi.modalRowAction(actions,"network","批量测速全部入口（仅测速）",false,()->{d.dismiss();operate(s,"rescan");});
    }
    ReferenceUi.modalRowAction(actions,"search","查看耗时诊断",false,()->{d.dismiss();diagnostics(item);});
    d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    TextView cancelError=null;
    if(item.optBoolean("pendingNetwork")){
      final boolean[] cancelling={false};final Button[] cancel={null};
      TextView err=ReferenceUi.workspaceText(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.redInk(),false);err.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);err.setPadding(dp(16),dp(8),dp(16),0);err.setVisibility(View.GONE);
      cancelError=err;
      LinearLayout dangerCard=ReferenceUi.modalActionCard(a);
      cancel[0]=ReferenceUi.modalRowAction(dangerCard,"close","取消待应用设置",true,()->{if(cancelling[0])return;cancelling[0]=true;cancel[0].setEnabled(false);cancel[0].setText("正在取消…");NetworkBridge.run(a,s.slot,"cancelPending",J.obj("guardCandidateId",NetworkWorkspaceUi.metadata(item).optString("candidateId")),null,NetworkWorkspaceUi.identity(s),(ok,message,snapshot)->{if(!ui.active())return;cancelling[0]=false;ui.reload();if(!d.isShowing())return;err.setVisibility(View.VISIBLE);boolean current=ui.diagnosticWindowCurrent(s);err.setText(current?message==null||message.isEmpty()?"结果待确认，请刷新网络状态。":message:"环境已变化，请重新打开网络设置。");err.setTextColor(current&&ok?ReferenceUi.MUTED:ReferenceUi.redInk());cancel[0].setEnabled(current&&!ok);cancel[0].setText(current&&ok?"已取消待应用设置":current?"取消待应用设置":"环境已变化");d.resize();});});
      LinearLayout.LayoutParams dpCard=new LinearLayout.LayoutParams(-1,-2);dpCard.topMargin=dp(10);
      d.body.addView(dangerCard,dpCard);
    }
    if(cancelError!=null)d.body.addView(cancelError,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"编辑网络",()->{d.dismiss();edit(item);});d.show();
  }

  void diagnostics(JSONObject item){
    WindowNetworkState window=ui.state(item);String[] text={NetworkDiagnosticsText.windowDiagnostics(a,window)};
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"耗时诊断 · "+window.name);
    LinearLayout card=ReferenceUi.modalGroup(a);card.setPadding(dp(14),dp(14),dp(14),dp(14));
    LinearLayout phaseHost=DesignUi.column(a);
    card.addView(phaseHost,new LinearLayout.LayoutParams(-1,-2));
    TextView content=ReferenceUi.workspaceText(a,text[0],12,ReferenceUi.TEXT,false);
    ReferenceUi.mono(content);content.setTextIsSelectable(true);
    content.setPadding(dp(2),0,dp(2),0);
    LinearLayout.LayoutParams rawLp=new LinearLayout.LayoutParams(-1,-2);
    card.addView(content,rawLp);
    Runnable syncDiag=()->{
      phaseHost.removeAllViews();
      LinearLayout phases=ui.diagnosticWindowCurrent(window)?diagnosticPhases(window):null;
      if(phases!=null){
        phaseHost.addView(phases,new LinearLayout.LayoutParams(-1,-2));
        rawLp.topMargin=dp(12);
      }else{
        rawLp.topMargin=0;
      }
      content.setLayoutParams(rawLp);
      content.setText(text[0]);
    };
    syncDiag.run();
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("返回",()->{d.dismiss();details(item);},"复制诊断",()->{
      ReferenceUi.hapticConfirm(d.root);
      ClipboardManager clipboard=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
      if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("窗口耗时诊断",ui.diagnosticWindowCurrent(window)?text[0]:"环境已变化，诊断不可用"));d.primary().setText("已复制");}
    });d.show();d.primary().setEnabled(false);
    NetworkDiagnosticsText.windowDiagnosticsAsync(a,window,value->{
      if(!ui.active()||!d.isShowing())return;
      text[0]=ui.diagnosticWindowCurrent(window)?value:"环境已变化，诊断不可用";syncDiag.run();d.primary().setEnabled(true);d.resize();
    });
  }

  private LinearLayout diagnosticPhases(WindowNetworkState window){
    JSONObject running=NetworkWorkspaceUi.runningConfiguration(window),sample=window.runtime;
    long measured=sample.optLong("delayAt");
    if(!window.internal||!window.connected||running==null||measured<=0
        ||window.now<measured-60000||window.now-measured>=LatencyRefreshPolicy.INTERVAL
        ||!window.entry.equals(sample.optString("delayEntry"))
        ||!running.optString("exitId").equals(sample.optString("exitId"))
        ||!running.optString("subscriptionId").equals(sample.optString("subscriptionId")))return null;
    LatencyProbePolicy.Trace trace=NativeNetwork.probeTrace(sample.optJSONObject("delayProbe"),sample.optInt("delay",-1));
    if(trace==null)return null;
    List<String[]> phases=new ArrayList<>();
    String[] keys={"chainMs","tlsMs","responseWaitMs"},labels={"代理建链","TLS 握手","响应等待"};
    for(int i=0;i<keys.length;i++){
      long duration=LatencyProbePolicy.integer(trace.phases.get(keys[i]));
      if(duration>=0)phases.add(new String[]{labels[i],duration+" ms"});
    }
    return phases.size()<2?null:ReferenceUi.specStrip(a,phases.toArray(new String[0][]));
  }

  LinearLayout modalSectionGroup(ReferenceUi.Modal d,String tag){
    int count=d.body.getChildCount();
    if(count>0){
      View last=d.body.getChildAt(count-1);
      if(last instanceof LinearLayout&&tag.equals(last.getTag()))return (LinearLayout)last;
    }
    LinearLayout group=ReferenceUi.modalGroup(a);group.setTag(tag);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
    if(count>0)p.topMargin=dp(8);
    d.body.addView(group,p);return group;
  }

  void field(ReferenceUi.Modal d,String name,String value){ReferenceUi.modalFieldRow(modalSectionGroup(d,"net.kv"),name,value,true);}
  void choice(ReferenceUi.Modal d,String name,String detail,boolean selected,Runnable run){countryChoice(d,name,detail,"",null,selected,run);}

  void countryChoice(ReferenceUi.Modal d,String name,String detail,String country,String glyph,boolean selected,Runnable run){
    LinearLayout group=modalSectionGroup(d,"net.choice");
    if(group.getChildCount()>0)group.addView(ReferenceUi.modalDivider(a,16));
    LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(16),dp(12),dp(16),dp(12));row.setMinimumHeight(dp(56));
    row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),new android.graphics.drawable.ColorDrawable(Color.WHITE)));
    LinearLayout labels=DesignUi.column(a);
    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,name,15,ReferenceUi.inkPrimary(),selected));
    title.setTypeface(selected?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);title.setMaxLines(3);
    if(glyph!=null)NetworkCountryIcon.bind(title,country,glyph);
    labels.addView(title);
    String summary=NetworkWorkspaceStyle.countrySummary(detail,country);
    if(!summary.isEmpty()){
      TextView explanation=ReferenceUi.workspaceText(a,summary,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
      explanation.setFontFeatureSettings("tnum");explanation.setPadding(0,dp(3),0,0);labels.addView(explanation);
    }
    row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
    ImageView check=new ImageView(a);check.setImageDrawable(new Ui.Icon("check",ReferenceUi.brandBlue()));
    check.setVisibility(selected?View.VISIBLE:View.INVISIBLE);
    check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(18),dp(18));cp.setMarginStart(dp(10));
    row.addView(check,cp);
    row.setClickable(true);row.setFocusable(true);row.setSelected(selected);
    ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{ReferenceUi.hapticTick(v);check.setVisibility(View.VISIBLE);ReferenceUi.popCheck(check);run.run();});
    row.setContentDescription(name+(summary.isEmpty()?"":"，"+summary)+(selected?"，已选择":""));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }

  void routeRow(ReferenceUi.Modal d,String key,String value,String country,String glyph,Runnable select){
    LinearLayout group=modalSectionGroup(d,"net.route");
    if(group.getChildCount()>0)group.addView(ReferenceUi.modalDivider(a,16));
    LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(64));row.setPadding(dp(16),dp(12),dp(14),dp(12));
    row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),new android.graphics.drawable.ColorDrawable(Color.WHITE)));
    LinearLayout labels=DesignUi.column(a);
    String region=NetworkCountryHint.country(country);
    labels.addView(ReferenceUi.workspaceText(a,key+(region.isEmpty()?"":" · "+region),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,value,15,ReferenceUi.inkPrimary(),true));
    title.setTypeface(ReferenceUi.TYPE_SEMIBOLD);title.setMaxLines(3);title.setPadding(0,dp(4),0,0);
    NetworkCountryIcon.bind(title,country,glyph);labels.addView(title);
    row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
    ImageView arrow=new ImageView(a);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(14),dp(14));ap.setMarginStart(dp(8));
    row.addView(arrow,ap);
    row.setClickable(true);row.setFocusable(true);ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{ReferenceUi.hapticTick(v);select.run();});
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }

  boolean editorReady(JSONObject item){
    JSONObject meta=NetworkWorkspaceUi.metadata(item),row=item==null?null:item.optJSONObject("row");
    boolean identity=row!=null&&!row.optString("environmentId").isEmpty()&&row.optString("environmentId").equals(meta.optString("environmentId"))&&row.optLong("generation")==meta.optLong("generation",-1);
    if(identity&&meta.optBoolean("available")&&meta.optBoolean("pendingReady",true)&&!meta.optString("baseline").isEmpty()&&ui.diagnosticWindowCurrent(ui.state(item)))return true;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"网络设置暂不可编辑");
    d.body.addView(ReferenceUi.modalBanner(a,"info","配置暂不可编辑",identity&&meta.optBoolean("available")?"上次保存尚待恢复，请刷新状态后再试。":"配置暂时无法读取或环境已变化，请刷新状态后再试。",false),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"刷新状态",()->{d.dismiss();if(row!=null)refreshEditor(ui.state(item));else ui.reload();});d.show();return false;
  }

  void refreshEditor(WindowNetworkState expected){
    ui.afterRead=()->{if(!ui.active()||!ui.diagnosticWindowCurrent(expected))return;JSONObject fresh=ui.windowItem(expected.slot);if(fresh!=null)edit(fresh);};
    ui.reload();
  }

  void editorResult(ReferenceUi.Modal d,TextView feedback,WindowNetworkState expected,boolean ok,String message,JSONObject snapshot,Runnable failed){
    if(!ui.active()||!d.isShowing())return;JSONObject result=NetworkWorkspaceUi.operationResult(expected,snapshot);boolean current=ui.diagnosticWindowCurrent(expected),identityMismatch=snapshot!=null&&snapshot.optJSONObject("operationResult")!=null&&result==null;
    feedback.setText(current&&!identityMismatch?NetworkWorkspaceUi.operationText(result,message):"环境已变化，请重新打开网络设置。");feedback.setVisibility(View.VISIBLE);boolean saved=result!=null&&"saved".equals(result.optString("saveState"));feedback.setTextColor(current&&!identityMismatch&&result!=null&&(saved||"uncertain".equals(result.optString("saveState")))?("applied".equals(result.optString("applicationState"))&&saved?ReferenceUi.greenInk():ReferenceUi.amberInk()):ReferenceUi.redInk());
    if(current&&!identityMismatch&&result!=null&&"failed".equals(result.optString("saveState"))){failed.run();}
    else if(current&&!identityMismatch&&result!=null&&result.optBoolean("retryAvailable"))d.buttons("关闭",d::dismiss,"重试",()->{
      d.primary().setEnabled(false);feedback.setText("正在重新应用…");
      NetworkBridge.run(a,expected.slot,"retryApplication",J.obj("guardCandidateId",result.optString("candidateId")),null,NetworkWorkspaceUi.identity(expected),applicationDecision(expected),(again,text,state)->{if(!ui.active())return;ui.reload();editorResult(d,feedback,expected,again,text,state,failed);});
    });
    else d.buttons("关闭",d::dismiss,current&&!identityMismatch?"继续编辑":"",()->{d.dismiss();refreshEditor(expected);});
    d.resize();
  }

  NetworkBridge.Decision applicationDecision(WindowNetworkState expected){
    return (choice,select)->{
      if(!ui.active()||!ui.diagnosticWindowCurrent(expected))return;
      ReferenceUi.Modal decision=new ReferenceUi.Modal(a,"选择应用时间");
      decision.body.addView(ReferenceUi.modalWarning(a,"info","当前有进行中的任务","当前正在回复或处理文件，或任务状态暂未确认。立即切换可能中断当前任务。"),new LinearLayout.LayoutParams(-1,-2));
      decision.buttons("立即切换，可能中断当前任务",()->{decision.dismiss();select.accept(NetworkApplyCoordinator.IMMEDIATE);},"任务结束后自动应用",()->{decision.dismiss();select.accept(NetworkApplyCoordinator.DEFER);});decision.show();
    };
  }

  NetworkWorkspaceUi.EditorSession edit(JSONObject item){
    if(ui.catalog==null||!editorReady(item))return null;
    JSONObject meta=NetworkWorkspaceUi.metadata(item),queued=meta.optJSONObject("pending");
    String action=queued.optString("action");
    if("external".equals(action)||action.isEmpty()&&!"internal".equals(meta.optString("mode"))){
      JSONObject ext="external".equals(action)?queued.optJSONObject("config"):meta.optJSONObject("externalConfig");
      external(item,!ext.optString("proxy").isEmpty());
      return null;
    }
    return editInternal(item);
  }

  NetworkWorkspaceUi.EditorSession editInternal(JSONObject item){
    if(ui.catalog==null||!editorReady(item))return null;WindowNetworkState state=ui.state(item);JSONObject pending=NetworkWorkspaceUi.metadata(item).optJSONObject("pending");
    NetworkDraft draft=new NetworkDraft(state.slot,"apply".equals(pending.optString("action"))?pending.optJSONObject("config"):state.config,ui.catalog);
    if(!"apply".equals(pending.optString("action"))&&state.connected&&NetworkOptimizationPolicy.pooled(draft.mode)){
      JSONObject source=ui.catalog.subscription(NetworkCatalog.ENTRY,draft.subscriptionId);String key=NetworkSourceSelection.fingerprint(source,state.entry);
      // A runtime name alone cannot adopt a replacement node with different credentials.
      if(!key.isEmpty()&&draft.entryPoolKeys.contains(key))draft.chooseEntry(state.entry,ui.catalog);
    }
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"编辑网络").subtitle(state.name).asSheet();final Runnable[] render={null};final boolean[] saving={false},preparing={false};
    NetworkWorkspaceUi.EditorSession editor=new NetworkWorkspaceUi.EditorSession(d,draft,()->render[0].run());
    TextView error=ReferenceUi.prose(ReferenceUi.workspaceText(a,"",ReferenceUi.ACTION_SIZE,ReferenceUi.redInk(),false));
    error.setTypeface(ReferenceUi.TYPE_MEDIUM);error.setPadding(dp(18),dp(9),dp(14),dp(9));
    error.setBackground(new ReferenceUi.AccentBannerDrawable(a,-1));error.setVisibility(View.GONE);error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LinearLayout.LayoutParams errLp=new LinearLayout.LayoutParams(-1,-2);errLp.topMargin=dp(8);
    TextView context=ReferenceUi.prose(ReferenceUi.workspaceText(a,NetworkWorkspaceUi.editingContext(item,"apply".equals(pending.optString("action"))),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));context.setPadding(0,0,0,dp(10));
    render[0]=()->{
      draft.normalize(ui.catalog);d.body.removeAllViews();d.body.addView(context);JSONObject source=ui.catalog.subscription(NetworkCatalog.ENTRY,draft.subscriptionId),manual=ui.catalog.exit(draft.exitId),exitSource=ui.catalog.subscription(NetworkCatalog.EXIT,draft.exitSubscriptionId);
      boolean entryOnly=draft.entryOnly();
      String entryNodeDisp=draft.entry.isEmpty()?("latency".equals(draft.mode)?"自动优选":"待选择"):NetworkWorkspaceUi.nodeName(draft.entry);
      String sourceDisp=source==null?"待选订阅":source.optString("name");
      String exitNodeDisp=entryOnly?"入口直出":!draft.exitSubscriptionId.isEmpty()?(draft.exitNodeName.isEmpty()?"待选节点":NetworkWorkspaceUi.nodeName(draft.exitNodeName)):(manual==null?"待选出口":manual.optString("name"));
      String exitMetaDisp=entryOnly?"无固定出口（单跳）":!draft.exitSubscriptionId.isEmpty()?(exitSource==null?"订阅已删":exitSource.optString("name")):(manual==null?"固定出口":(manual.optString("verifiedIp").isEmpty()?"SOCKS5":manual.optString("verifiedIp")));
      boolean routeReady=source!=null&&(entryOnly||(!draft.exitSubscriptionId.isEmpty()&&exitSource!=null&&!draft.exitNodeName.isEmpty())||manual!=null);
      LinearLayout topoPreview=ReferenceUi.routeTopologyStrip(a,entryNodeDisp,sourceDisp,entryOnly?"出站方式":"固定出口",exitNodeDisp,exitMetaDisp,routeReady?ReferenceUi.brandAccent():ReferenceUi.amberAccent());
      topoPreview.setBackground(new ReferenceUi.CardSurfaceDrawable(a,16f));
      LinearLayout.LayoutParams topoLp=new LinearLayout.LayoutParams(-1,-2);topoLp.bottomMargin=dp(10);
      d.body.addView(topoPreview,topoLp);
      routeRow(d,"入口订阅",source==null?"请选择订阅":source.optString("name"),NetworkWorkspaceUi.sourceCountry(source),"source",()->{if(!saving[0]&&!preparing[0])selectSubscription(draft,render[0]);});
      String entrance=NetworkWorkspaceUi.entryModeLabel(draft.mode)+(draft.entry.isEmpty()?("latency".equals(draft.mode)?" · 连接后优选":" · 待选择"):" · "+NetworkWorkspaceUi.nodeName(draft.entry));
      routeRow(d,"入口选择",entrance,NetworkCountryHint.code(draft.entry),"node",()->{if(!saving[0]&&!preparing[0])selectEntry(draft,render[0]);});
      String exit=entryOnly?"不使用固定出口（仅用入口直出）":!draft.exitSubscriptionId.isEmpty()?(exitSource==null?"出口订阅已删除":exitSource.optString("name")+" · "+(draft.exitNodeName.isEmpty()?"请选择节点":NetworkWorkspaceUi.nodeName(draft.exitNodeName))):(manual==null?"请选择固定出口":manual.optString("name"));
      String country=entryOnly?"":!draft.exitSubscriptionId.isEmpty()?NetworkCountryHint.code(draft.exitNodeName):manual==null?"":NetworkCountryHint.code(manual.optString("name"),manual.optString("region"));
      routeRow(d,"固定出口（可选）",exit,country,entryOnly?"globe":"node",()->{if(!saving[0]&&!preparing[0])selectExit(draft,render[0]);});d.body.addView(error,errLp);d.resize();
    };
    d.buttons("取消",d::dismiss,"保存并应用",()->{
      if(saving[0]||preparing[0])return;final JSONObject candidate;
      try{candidate=draft.candidate(ui.catalog);}catch(Exception invalid){error.setText(invalid.getMessage());error.setTextColor(ReferenceUi.redInk());error.setVisibility(View.VISIBLE);ReferenceUi.hapticReject(d.root);d.resize();return;}
      saving[0]=true;editor.completed=false;editor.operationResult=null;d.primary().setEnabled(false);d.primary().setText("正在保存…");((Button)d.footer.getChildAt(0)).setText("收起");
      for(int i=0;i<d.body.getChildCount();i++)d.body.getChildAt(i).setEnabled(false);
      error.setText("正在保存并应用，收起后操作仍会继续…");error.setTextColor(ReferenceUi.MUTED);error.setVisibility(View.VISIBLE);d.resize();
      NetworkBridge.run(a,draft.slot,"apply",candidate,NetworkWorkspaceUi.metadata(item).optString("baseline"),NetworkWorkspaceUi.identity(state),applicationDecision(state),(ok,message,snapshot)->{
        if(!ui.active())return;saving[0]=false;JSONObject receipt=NetworkWorkspaceUi.operationResult(state,snapshot);editor.operationResult=receipt==null?null:J.parse(receipt.toString());editor.completed=true;ui.reload();context.setText("本次保存结果");
        editorResult(d,error,state,ok,message,snapshot,()->{context.setText(NetworkWorkspaceUi.editingContext(item,"apply".equals(pending.optString("action"))));d.primary().setEnabled(true);d.primary().setText("保存并应用");((Button)d.footer.getChildAt(0)).setText("取消");for(int i=0;i<d.body.getChildCount();i++)d.body.getChildAt(i).setEnabled(true);});
      });
    });render[0].run();d.show();prepareLegacySources(d,draft,error,preparing,render[0]);return editor;
  }

  void prepareLegacySources(ReferenceUi.Modal dialog,NetworkDraft draft,TextView error,boolean[] preparing,Runnable render){
    List<JSONObject> sources=new ArrayList<>();JSONObject entrance=ui.catalog.subscription(NetworkCatalog.ENTRY,draft.subscriptionId),exit=ui.catalog.subscription(NetworkCatalog.EXIT,draft.exitSubscriptionId);
    for(JSONObject source:new JSONObject[]{entrance,exit})if(source!=null&&!source.optBoolean("stale")&&ui.catalogUi.sourceNeedsRead(source)&&NetworkCatalogUi.hasCurrentCacheMetadata(source))sources.add(source);
    if(sources.isEmpty())return;preparing[0]=true;dialog.primary().setEnabled(false);dialog.primary().setText("正在读取…");error.setTextColor(ReferenceUi.MUTED);error.setText("正在准备已保存的节点，当前连接不受影响…");error.setVisibility(View.VISIBLE);dialog.resize();
    final int[] index={0};final Runnable[] next={null};next[0]=()->{
      if(!ui.active()||!dialog.isShowing())return;
      if(index[0]>=sources.size()){preparing[0]=false;draft.normalize(ui.catalog);error.setText("");error.setVisibility(View.GONE);error.setTextColor(ReferenceUi.redInk());dialog.primary().setEnabled(true);dialog.primary().setText("保存并应用");render.run();return;}
      JSONObject source=sources.get(index[0]++);ui.catalogUi.loadPool(source.optString("role",NetworkCatalog.ENTRY),source,false,null,false,(ok,message)->{
        if(!ui.active()||!dialog.isShowing())return;
        if(ok){draft.normalize(ui.catalog);next[0].run();}
        else{preparing[0]=false;error.setText(message);error.setTextColor(ReferenceUi.redInk());error.setVisibility(View.VISIBLE);dialog.primary().setEnabled(true);dialog.primary().setText("保存并应用");render.run();}
      });
    };next[0].run();
  }

  ReferenceUi.Modal selectSubscription(NetworkDraft draft,Runnable changed){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"选择入口订阅");JSONArray all=ui.catalog.subscriptions(NetworkCatalog.ENTRY);
    for(int i=0;i<all.length();i++){
      JSONObject source=all.optJSONObject(i);String id=source.optString("id");
      countryChoice(d,source.optString("name"),ui.catalogUi.sourceSummary(source,NetworkCatalog.ENTRY),NetworkWorkspaceUi.sourceCountry(source),"source",id.equals(draft.subscriptionId),()->{
        d.dismiss();Runnable choose=()->{
          JSONObject current=ui.catalog.subscription(NetworkCatalog.ENTRY,id);if(current==null)return;
          boolean different=!current.optString("id").equals(draft.subscriptionId);draft.subscription(current.optString("id"),ui.catalog);
          if(different){for(String name:NetworkSourceSelection.names(current))draft.allowEntry(name,true,ui.catalog);if("random".equals(draft.mode))draft.randomize(new Random());}
          draft.normalize(ui.catalog);changed.run();
        };
        if(ui.catalogUi.sourceNeedsRead(source))ui.loadPool(NetworkCatalog.ENTRY,source,false,choose);else choose.run();
      });
    }
    if(all.length()==0){
      d.body.addView(ReferenceUi.modalEmpty(a,"source","暂无入口订阅","添加入口订阅后，可以自动优选或指定入口节点。"),new LinearLayout.LayoutParams(-1,-2));
      d.buttons("取消",d::dismiss,"添加新订阅",()->{d.dismiss();ui.subscriptionForm(NetworkCatalog.ENTRY,null,()->selectSubscription(draft,changed));});
    }else{
      d.asSheet();
      LinearLayout addCard=ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(addCard,"plus","添加新订阅",false,()->{d.dismiss();ui.subscriptionForm(NetworkCatalog.ENTRY,null,()->selectSubscription(draft,changed));});
      LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=dp(10);
      d.body.addView(addCard,ap);
    }
    d.show();return d;
  }

  ReferenceUi.Modal selectExit(NetworkDraft draft,Runnable changed){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"选择固定出口").asSheet();JSONArray sources=ui.catalog.subscriptions(NetworkCatalog.EXIT),manual=ui.catalog.exits();
    ReferenceUi.modalSection(d.body,"出站模式");
    countryChoice(d,"不使用固定出口（仅用入口）","单跳模式 · 直接经所选入口节点出站","","globe",draft.entryOnly(),()->{draft.clearExit();d.dismiss();changed.run();});
    if(sources.length()>0)ReferenceUi.modalSection(d.body,"出口订阅");
    for(int i=0;i<sources.length();i++){
      JSONObject source=sources.optJSONObject(i);String id=source.optString("id");
      countryChoice(d,source.optString("name"),ui.catalogUi.sourceSummary(source,NetworkCatalog.EXIT),NetworkWorkspaceUi.sourceCountry(source),"source",!draft.entryOnly()&&id.equals(draft.exitSubscriptionId),()->{
        d.dismiss();Runnable choose=()->{JSONObject current=ui.catalog.subscription(NetworkCatalog.EXIT,id);if(current!=null)selectExitNode(draft,current,changed);};
        if(ui.catalogUi.sourceNeedsRead(source))ui.loadPool(NetworkCatalog.EXIT,source,false,choose);else choose.run();
      });
    }
    if(manual.length()>0)ReferenceUi.modalSection(d.body,"手动出口");
    for(int i=0;i<manual.length();i++){
      JSONObject e=manual.optJSONObject(i);String ip=e.optString("verifiedIp");
      countryChoice(d,e.optString("name"),ip.isEmpty()?"SOCKS5 · IP 待核验":ip,NetworkCountryHint.code(e.optString("name"),e.optString("region")),"node",!draft.entryOnly()&&e.optString("id").equals(draft.exitId),()->{draft.manualExit(e.optString("id"),ui.catalog);d.dismiss();changed.run();});
    }
    if(sources.length()==0&&manual.length()==0){
      ReferenceUi.modalFooterNote(d.body,"当前未添加固定出口，可直接保持“不使用固定出口（仅用入口）”；如需固定出口 IP，可添加出口订阅或手动 SOCKS5 出口。");
    }
    LinearLayout addCard=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(addCard,"plus","添加新出口",false,()->{d.dismiss();ui.catalogUi.addExitSource(()->selectExit(draft,changed));});
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=dp(10);
    d.body.addView(addCard,ap);
    d.show();return d;
  }

  ReferenceUi.Modal selectExitNode(NetworkDraft draft,JSONObject source,Runnable changed){
    return new ExitNodePickerUi(a,source,source.optString("id").equals(draft.exitSubscriptionId)?draft.exitNodeKey:"",source.optString("id").equals(draft.exitSubscriptionId)?draft.exitNodeName:"",(current,key,name)->{
      ui.catalog=current;draft.exitSubscription(source.optString("id"),ui.catalog);draft.exitNode(key,name,ui.catalog);changed.run();
    }).show();
  }

  ReferenceUi.Modal selectEntry(NetworkDraft draft,Runnable changed){
    JSONObject sub=ui.catalog.subscription(NetworkCatalog.ENTRY,draft.subscriptionId);if(sub==null)return ReferenceUi.message(a,"选择入口","请先选择入口订阅。");
    if(ui.catalogUi.sourceNeedsRead(sub)){ui.loadPool(NetworkCatalog.ENTRY,sub,false,()->{draft.subscription(sub.optString("id"),ui.catalog);draft.normalize(ui.catalog);changed.run();selectEntry(draft,changed);});return null;}
    draft.normalize(ui.catalog);return new EntryPickerUi(a,draft,NetworkSourceSelection.names(sub),ui.catalog,changed).show();
  }

  void operate(WindowNetworkState expected,String action){
    boolean internal=expected.internal,entryOnly=NativeNetwork.entryOnlyExit(expected.config);
    String title=action.equals("rescanAndSelectFastest")?"测速并切最快入口":action.equals("rescan")?"批量测速入口":action.equals("measure")?(internal?(entryOnly?"入口线路测速":"完整线路测速"):"连接响应测速"):action.equals("verify")?"核验出口":"重新连接";
    String progress=action.equals("rescanAndSelectFastest")?"正在批量测速全部入口并切换至最低延迟节点…":action.equals("rescan")?"正在探测当前允许池中的全部入口节点，并优选最稳线路…":action.equals("measure")?(internal?(entryOnly?"正在测量当前入口线路延迟…":"正在测量入口与固定出口的完整线路…"):"正在测量当前连接的响应…"):"正在检查此窗口网络…";
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,title);d.body.addView(DesignUi.modalProgress(a,progress,""));d.buttons("收起",d::dismiss,"",()->{});d.show();
    NetworkBridge.run(a,expected.slot,action,null,null,NetworkWorkspaceUi.identity(expected),(ok,message,snapshot)->{if(!ui.active())return;ui.reload();if(d.isShowing()){boolean current=ui.diagnosticWindowCurrent(expected);d.body.removeAllViews();d.body.addView(ReferenceUi.modalBanner(a,current&&ok?"check":"info",current&&ok?"已完成":"检查结果",current?message:"环境已变化，请重新打开网络设置。",current&&ok),new LinearLayout.LayoutParams(-1,-2));d.buttons("关闭",d::dismiss,"",()->{});d.resize();}});
  }

  void networkMode(WindowNetworkState expected){
    JSONObject item=ui.windowItem(expected.slot);if(!ui.diagnosticWindowCurrent(expected)||!editorReady(item))return;
    JSONObject meta=NetworkWorkspaceUi.metadata(item),ext=meta.optJSONObject("externalConfig");
    boolean configured=!"未配置".equals(expected.state);
    boolean isInternal=configured&&expected.internal;
    boolean isProxy=configured&&!expected.internal&&ext!=null&&!ext.optString("proxy").isEmpty();
    boolean isPhone=configured&&!expected.internal&&!isProxy;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"网络方式").subtitle(expected.name).asSheet();
    choice(d,"内置订阅线路","仅用入口订阅，或入口 + 固定出口双跳",isInternal,()->{d.dismiss();editInternal(item);});
    choice(d,"手机网络 / 手机 VPN","沿用手机当前网络或系统 VPN",isPhone,()->{d.dismiss();external(item,false);});
    choice(d,"应用专用代理","仅为此环境指定 HTTP / SOCKS 代理",isProxy,()->{d.dismiss();external(item,true);});
    d.show();
  }

  void external(JSONObject item,boolean proxy){
    if(!editorReady(item))return;WindowNetworkState expected=ui.state(item);int slot=expected.slot;JSONObject meta=NetworkWorkspaceUi.metadata(item),queued=meta.optJSONObject("pending");boolean pending="external".equals(queued.optString("action"));JSONObject draft=pending?queued.optJSONObject("config"):meta.optJSONObject("externalConfig");
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,proxy?"应用专用代理":"手机网络 / VPN").subtitle(expected.name).asSheet();
    TextView context=ReferenceUi.workspaceText(a,NetworkWorkspaceUi.editingContext(item,pending),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);context.setPadding(0,0,0,dp(12));d.body.addView(context);
    LinearLayout card=proxy?ReferenceUi.modalGroup(a):ReferenceUi.modalActionCard(a);
    EditText address=proxy?ReferenceUi.mono(ReferenceUi.modalInput(card,"代理地址",draft.optString("proxy"),"http://主机:端口 或 socks://主机:端口",true)):null;
    if(address!=null){address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setImeOptions(EditorInfo.IME_ACTION_DONE);}
    CompoundButton vpn=proxy?ReferenceControls.newSwitch(a):ReferenceUi.modalSwitchRow(card,"手机 VPN 断开时暂停联网",draft.optBoolean("requireExternalVpn",true));
    if(proxy)vpn.setChecked(draft.optBoolean("requireExternalVpn",true));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    if(proxy){
      ReferenceUi.modalFooterNote(d.body,"格式：http://主机:端口 或 socks://主机:端口\n代理不可用时暂停联网，不自动切换手机直连。");
    }else{
      ReferenceUi.modalFooterNote(d.body,"开启后，未连接手机 VPN 就会暂停此环境的所有网页请求；关闭后使用手机当前网络。");
    }
    TextView error=ReferenceUi.modalErrorBanner(d.body);String baseline=meta.optString("baseline");final boolean[] saving={false};
    d.buttons("取消",d::dismiss,"保存并应用",()->{
      if(saving[0])return;String value=proxy?address.getText().toString().trim():"";if(proxy&&!MainActivity.validProxy(value)){ReferenceUi.fieldError(address,error,"请填写有效的 HTTP / SOCKS 代理地址。");d.resize();return;}
      saving[0]=true;d.primary().setEnabled(false);d.primary().setText("正在保存…");((Button)d.footer.getChildAt(0)).setText("收起");if(address!=null)address.setEnabled(false);vpn.setEnabled(false);error.setText("正在保存并应用，收起后操作仍会继续…");error.setTextColor(ReferenceUi.MUTED);error.setVisibility(View.VISIBLE);d.resize();
      NetworkBridge.run(a,slot,"external",J.obj("proxy",value,"requireExternalVpn",vpn.isChecked()),baseline,NetworkWorkspaceUi.identity(expected),applicationDecision(expected),(ok,message,snapshot)->{
        if(!ui.active())return;saving[0]=false;ui.reload();context.setText("本次保存结果");editorResult(d,error,expected,ok,message,snapshot,()->{context.setText(NetworkWorkspaceUi.editingContext(item,pending));d.primary().setEnabled(true);d.primary().setText("保存并应用");((Button)d.footer.getChildAt(0)).setText("取消");if(address!=null)address.setEnabled(true);vpn.setEnabled(true);});
      });
    });d.show();
  }
}
