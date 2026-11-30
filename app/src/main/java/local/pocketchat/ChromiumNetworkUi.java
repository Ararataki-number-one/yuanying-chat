package local.pocketchat;

import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;
import org.json.JSONObject;

/** Presents Chromium's current route and the results of explicit local checks. */
final class ChromiumNetworkUi {
  final BrowserActivity activity;final TextView row;
  private ReferenceUi.Modal dialog;private TextView details;
  private TextView verification;
  private boolean checking;
  private String explanation="";private int renderedColor;
  ChromiumNetworkUi(BrowserActivity activity){
    this.activity=activity;row=ReferenceUi.tabular(ReferenceUi.workspaceText(activity,"",12,ReferenceUi.MUTED,false));
    row.setMinHeight(activity.dp(34));row.setMinimumHeight(activity.dp(34));
    row.setSingleLine(true);row.setMaxLines(1);row.setEllipsize(TextUtils.TruncateAt.END);
    row.setPadding(activity.dp(8),activity.dp(4),activity.dp(6),activity.dp(4));
    row.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.END);row.setFocusable(true);row.setBackground(Ui.ripple(activity,Color.TRANSPARENT,10));
    row.setOnClickListener(view->show());row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
      @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName(Button.class.getName());}
    });update();
  }
  void update(){
    if(activity.destroyed)return;
    ChromiumRuntime runtime=activity.runtime;ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    boolean owned=ChromiumRuntime.isOwner(runtime)&&!runtime.closed;
    boolean ticketCurrent=owned&&route!=null&&runtime.policy.current(route.ticket),evidenceCurrent=false;
    if(ticketCurrent)try{evidenceCurrent=route.evidenceCurrent();}catch(RuntimeException unavailable){}
    boolean admitted=ticketCurrent&&evidenceCurrent,degraded=false;
    String address="出口 IP 未核验",latency="延迟未测",status=admitted?"已连接":"未连接";
    String routeStatus=runtime==null?"浏览器网络尚未就绪":runtime.status();
    if(!admitted&&routeStatus.startsWith("正在"))status="连接中";
    if(route!=null&&(!owned||ticketCurrent&&!evidenceCurrent)){status="状态待核实";routeStatus="线路状态已变化，等待重新确认";}
    if(admitted&&route.receipt!=null){
      NativeNetwork network=runtime.network;
      if(runtime.internalCurrent(route.receipt)){
        long now=System.currentTimeMillis();String ip=network.exitIp;
        latency=latency(network,now)+(network.measuringLatency?"（测速中）":LatencyRefreshPolicy.countdown(network.latencyRemaining(now)));
        if(!ip.isEmpty())address=ip;
        degraded=network.connectionAdmission()==NetworkHealthPolicy.Admission.DEGRADED_VERIFICATION;
        if(degraded)status="核验待恢复";
        // A renewed or replaced route must not attach an earlier reading to this row.
        if(runtime.route!=route||!runtime.internalCurrent(route.receipt)){admitted=false;address="出口 IP 未核验";latency="延迟未测";status="状态待核实";routeStatus="线路状态已变化，等待重新确认";}
      }else{admitted=false;status="状态待核实";routeStatus="线路状态已变化，等待重新确认";}
    }else if(admitted&&route.remoteInternal!=null){
      if(!route.remoteInternal.exitIp.isEmpty())address=route.remoteInternal.exitIp;
      degraded=route.remoteInternal.degraded;
      if(degraded)status="核验待恢复";
    }
    String summary=address+" · "+latency+" · "+status;
    String compactSummary;
    boolean hasLatency=!"延迟未测".equals(latency)&&!"延迟待复测".equals(latency);
    boolean hasIp=!"出口 IP 未核验".equals(address);
    if(admitted&&hasIp){
      compactSummary=degraded?(address+" · "+status):(hasLatency?(address+" · "+latency):(address+" · "+status));
    }else if(hasIp){
      compactSummary=address+" · "+status;
    }else{
      compactSummary=status;
    }
    SpannableString text=new SpannableString("● "+compactSummary);
    int color=admitted?(degraded?ReferenceUi.ORANGE:ReferenceUi.GREEN):ReferenceUi.MUTED;
    text.setSpan(new ForegroundColorSpan(color),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    if(compactSummary.endsWith(status)){
      text.setSpan(new ForegroundColorSpan(color),text.length()-status.length(),text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    if(renderedColor!=color||!TextUtils.equals(row.getText(),text)){renderedColor=color;row.setText(text);}
    String description="当前环境网络："+summary;if(!TextUtils.equals(row.getContentDescription(),description))row.setContentDescription(description);
    explanation=summary+"\n\n"+routeStatus+"\n\n这里只显示当前 Chromium 环境的线路状态。未取得此线路的 IP 或延迟测量时会明确标为未核验、未测。";
    if(details!=null&&!TextUtils.equals(details.getText(),explanation))details.setText(explanation);
  }
  private static String latency(NativeNetwork network,long now){
    JSONObject reading=network.latencyReading;
    boolean current=WindowNetworkState.matchesLatencyReading(network,reading);
    JSONObject sample=current?reading:network.quality.currentSample(network.currentEntry,now,network.probeRouteKey());
    long measuredAt=sample.optLong("at");
    int delay=sample.optInt("delay",-1);
    if(measuredAt<=0)return "延迟未测";
    boolean fresh=LatencyRefreshPolicy.fresh(measuredAt,now)&&(current||sample.optLong("measurement")>0);
    if(delay<=0)return fresh?"探测未通过":"延迟待复测";
    return LatencyProbePolicy.label(sample.optString("kind","unknown"),delay)+(fresh?"":"（上次）");
  }
  void show(){show(false);}
  void show(boolean checkOnOpen){
    if(activity.destroyed||activity.isFinishing())return;
    if(dialog!=null&&dialog.isShowing()){
      if(checkOnOpen)checkRoute();
      return;
    }
    update();ReferenceUi.Modal opened=new ReferenceUi.Modal(activity,"网络情况").asSheet();dialog=opened;
    details=ReferenceUi.text(activity,explanation,14,ReferenceUi.TEXT,false);ReferenceUi.readable(details);opened.body.addView(details);
    verification=ReferenceUi.text(activity,"",13,ReferenceUi.MUTED,false);
    verification.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    verification.setVisibility(View.GONE);
    opened.body.addView(verification);
    ReferenceUi.menuAction(opened,"核对当前线路",this::checkRoute);
    ReferenceUi.menuAction(opened,"此环境的网络设置",()->{opened.dismiss();activity.openNetworkSettings();});
    opened.setOnDismissListener(ignored->{if(dialog==opened){dialog=null;details=null;verification=null;checking=false;}});
    opened.show();
    if(checkOnOpen)checkRoute();
  }
  private void checkRoute(){
    ReferenceUi.Modal opened=dialog;
    ChromiumRuntime runtime=activity.runtime;
    if(opened==null||runtime==null||checking||activity.destroyed||activity.isFinishing())return;
    Object stamp=runtime.routeStamp();
    ChromiumRuntime.Route route=runtime.route;
    if(stamp==null||route==null||stamp!=route.ticket){
      runtime.refresh();
      showVerification("正在准备当前线路，连接状态以本页显示为准。");
      return;
    }
    if(route.receipt==null&&route.remoteInternal==null){
      showVerification("当前线路配置已核对。尚未观测出口 IP。");
      update();
      return;
    }
    checking=true;
    showVerification("正在核对固定出口…");
    if(runtime.network!=null){
      runtime.network.checkExit((ok,result)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        checking=false;
        if(runtime.current(stamp))showVerification(ok?"固定出口已核验":result);
        else showVerification("当前线路已变化，请重新核对。");
        update();
      });
    }else{
      NetworkBridge.run(activity,runtime.slot,"verify",null,"",activity.openedEnvironment,(ok,result,state)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        checking=false;
        showVerification(ok?"固定出口已核验":result);
        update();
      });
    }
  }
  private void showVerification(String value){
    if(verification==null)return;
    verification.setText(value);
    verification.setVisibility(View.VISIBLE);
  }
  void close(){if(dialog!=null)dialog.dismiss();dialog=null;details=null;verification=null;checking=false;}
}
