package local.pocketchat;

import android.graphics.Color;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.net.URI;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Presents Chromium's current node, connection status, and 30-second live latency checks. */
final class ChromiumNetworkUi {
  final BrowserActivity activity;
  final LinearLayout row;
  private final TextView nodeLine,statusLine;
  private final ExecutorService probeWorker=Executors.newSingleThreadExecutor(r->{
    Thread t=new Thread(r,"chromium-net-probe");t.setPriority(Thread.MIN_PRIORITY);return t;
  });
  private ReferenceUi.Modal dialog;
  private TextView details;
  private TextView verification;
  private boolean checking,measuringManual;
  private String explanation="";
  private int renderedColor;

  // Remote internal (:profile1..7) live status cache
  private volatile Object remoteTicket;
  private volatile RemoteSnapshot remoteSnapshot;
  private volatile boolean remotePolling;
  private long lastRemotePollMono;

  // External proxy / VPN / system network live 30s probe cache
  private volatile Object externalTicket;
  private volatile boolean externalMeasuring;
  private volatile int externalDelayMs=-1;
  private volatile long externalMeasuredAt;
  private volatile long externalAttemptedMono=-LatencyRefreshPolicy.INTERVAL;
  private volatile String externalError="";

  private static final class RemoteSnapshot {
    final String entry,exitNode,exitIp,delayKind;
    final int delay;
    final long delayAt,remaining,capturedAt;
    final boolean degraded,measuring,delayCurrent;
    RemoteSnapshot(String entry,String exitNode,String exitIp,int delay,long delayAt,String delayKind,
                   boolean delayCurrent,boolean degraded,boolean measuring,long remaining,long capturedAt){
      this.entry=entry;this.exitNode=exitNode;this.exitIp=exitIp;this.delay=delay;this.delayAt=delayAt;
      this.delayKind=delayKind;this.delayCurrent=delayCurrent;this.degraded=degraded;this.measuring=measuring;
      this.remaining=remaining;this.capturedAt=capturedAt;
    }
  }

  ChromiumNetworkUi(BrowserActivity activity){
    this.activity=activity;
    row=DesignUi.column(activity);
    row.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(activity.dp(40));
    row.setPadding(activity.dp(8),activity.dp(2),activity.dp(4),activity.dp(2));
    row.setFocusable(true);
    row.setClickable(true);
    row.setBackground(Ui.ripple(activity,Color.TRANSPARENT,10));
    row.setOnClickListener(view->show());
    row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
      @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(host,info);
        info.setClassName(Button.class.getName());
      }
    });

    nodeLine=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"",12,ReferenceUi.inkPrimary(),true));
    nodeLine.setTypeface(ReferenceUi.TYPE_MEDIUM);
    nodeLine.setSingleLine(true);nodeLine.setMaxLines(1);nodeLine.setEllipsize(TextUtils.TruncateAt.END);
    nodeLine.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    nodeLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(nodeLine,new LinearLayout.LayoutParams(-1,-2));

    statusLine=ReferenceUi.tabular(ReferenceUi.workspaceText(activity,"",11,ReferenceUi.MUTED,false));
    statusLine.setSingleLine(true);statusLine.setMaxLines(1);statusLine.setEllipsize(TextUtils.TruncateAt.END);
    statusLine.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    statusLine.setPadding(0,activity.dp(1),0,0);
    statusLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(statusLine,new LinearLayout.LayoutParams(-1,-2));
    update();
  }

  void update(){
    if(activity.destroyed)return;
    ChromiumRuntime runtime=activity.runtime;
    ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    boolean owned=ChromiumRuntime.isOwner(runtime)&&!runtime.closed;
    boolean ticketCurrent=owned&&route!=null&&runtime.policy.current(route.ticket),evidenceCurrent=false;
    if(ticketCurrent)try{evidenceCurrent=route.evidenceCurrent();}catch(RuntimeException unavailable){}
    boolean admitted=ticketCurrent&&evidenceCurrent,degraded=false;
    long now=System.currentTimeMillis();

    String nodeLabel="",address="出口 IP 未核验",latencyShort="",latencyFull="延迟未测",countdownShort="",countdownFull="";
    String status=admitted?"已连接":"未连接";
    String routeStatus=runtime==null?"浏览器网络尚未就绪":runtime.status();
    if(!admitted&&routeStatus.startsWith("正在"))status="连接中";
    if(route!=null&&(!owned||ticketCurrent&&!evidenceCurrent)){
      status="状态待核实";routeStatus="线路状态已变化，等待重新确认";
    }

    if(admitted&&route.receipt!=null){
      NativeNetwork network=runtime.network;
      if(runtime.internalCurrent(route.receipt)){
        if(activity.foreground)network.refreshLatency(true);
        String ip=network.exitIp;
        if(!ip.isEmpty())address=ip;
        String entryName=NativeNetwork.display(network.currentEntry==null?"":network.currentEntry);
        String exitName=exitDisplayName(network.settings);
        nodeLabel=formatInternalNode(entryName,exitName,ip);
        boolean measuring=network.measuringLatency||network.latencyRefreshQueued;
        long rem=network.latencyRemaining(now);
        String rawLat=latency(network,now);
        latencyFull=rawLat+(measuring?"（测速中）":LatencyRefreshPolicy.countdown(rem));
        if(measuring){
          latencyShort="测速中";
        }else{
          latencyShort=compactLatency(rawLat);
          if(rem>0)countdownShort=LatencyRefreshPolicy.shortCountdown(rem);
        }
        degraded=network.connectionAdmission()==NetworkHealthPolicy.Admission.DEGRADED_VERIFICATION;
        if(degraded)status="核验待恢复";
        if(runtime.route!=route||!runtime.internalCurrent(route.receipt)){
          admitted=false;nodeLabel="";address="出口 IP 未核验";latencyFull="延迟未测";latencyShort="";countdownShort="";
          status="状态待核实";routeStatus="线路状态已变化，等待重新确认";
        }
      }else{
        admitted=false;status="状态待核实";routeStatus="线路状态已变化，等待重新确认";
      }
    }else if(admitted&&route.remoteInternal!=null){
      if(remoteTicket!=route.ticket){
        remoteTicket=route.ticket;remoteSnapshot=null;lastRemotePollMono=0;
      }
      if(activity.foreground)scheduleRemotePoll(runtime,route);
      RemoteSnapshot snap=remoteSnapshot;
      String entry=snap!=null&&!snap.entry.isEmpty()?snap.entry:route.remoteInternal.entry;
      String exitIp=snap!=null&&!snap.exitIp.isEmpty()?snap.exitIp:route.remoteInternal.exitIp;
      String exitNode=snap!=null?snap.exitNode:"";
      if(!exitIp.isEmpty())address=exitIp;
      nodeLabel=formatInternalNode(NativeNetwork.display(entry==null?"":entry),exitNode,exitIp);
      degraded=snap!=null?snap.degraded:route.remoteInternal.degraded;
      if(degraded)status="核验待恢复";
      if(snap!=null){
        long elapsed=Math.max(0,now-snap.capturedAt);
        long rem=Math.max(0,snap.remaining-elapsed);
        String rawLat=formatRemoteLatency(snap,now);
        latencyFull=rawLat+(snap.measuring?"（测速中）":LatencyRefreshPolicy.countdown(rem));
        if(snap.measuring){
          latencyShort="测速中";
        }else{
          latencyShort=compactLatency(rawLat);
          if(rem>0)countdownShort=LatencyRefreshPolicy.shortCountdown(rem);
        }
      }else{
        latencyShort="测速中";latencyFull="测速中";
      }
    }else if(admitted&&route!=null){
      // External proxy or phone VPN / system network
      nodeLabel=formatExternalNode(route);
      if(externalTicket!=route.ticket){
        externalTicket=route.ticket;externalDelayMs=-1;externalMeasuredAt=0;externalError="";
        externalAttemptedMono=-LatencyRefreshPolicy.INTERVAL;
      }
      boolean autoChecks=AppPrefs.enabled(activity,"automaticLatencyChecks");
      if(activity.foreground&&autoChecks)scheduleExternalProbe(runtime,route,false);
      long rem=externalRemaining(now);
      if(externalMeasuring){
        latencyShort="测速中";latencyFull="测速中";
      }else if(externalMeasuredAt>0){
        if(externalDelayMs>0){
          boolean fresh=LatencyRefreshPolicy.fresh(externalMeasuredAt,now);
          latencyShort=externalDelayMs+"ms";
          latencyFull=externalDelayMs+" ms"+(fresh?"":"（上次）")+LatencyRefreshPolicy.countdown(rem);
        }else{
          latencyShort="探测未通过";
          latencyFull=(externalError.isEmpty()?"探测未通过":externalError)+LatencyRefreshPolicy.countdown(rem);
        }
        if(rem>0&&autoChecks)countdownShort=LatencyRefreshPolicy.shortCountdown(rem);
      }else if(autoChecks){
        latencyShort="测速中";latencyFull="测速中";
      }
    }else if(route!=null){
      nodeLabel=route.hasInternal()?"内置网络":formatExternalNode(route);
    }

    if(nodeLabel.isEmpty()){
      nodeLabel=admitted?address:"网络待连接";
    }

    int color=admitted?(degraded?ReferenceUi.ORANGE:ReferenceUi.GREEN):ReferenceUi.MUTED;
    if(!TextUtils.equals(nodeLine.getText(),nodeLabel)){
      nodeLine.setText(nodeLabel);
    }
    nodeLine.setTextColor(ReferenceUi.inkPrimary());

    StringBuilder bottom=new StringBuilder("● ").append(status);
    if(admitted&&!latencyShort.isEmpty()){
      bottom.append(" · ").append(latencyShort);
      if(!countdownShort.isEmpty()&&!"测速中".equals(latencyShort)){
        bottom.append(" · ").append(countdownShort);
      }
    }
    SpannableString statusSpan=new SpannableString(bottom.toString());
    statusSpan.setSpan(new ForegroundColorSpan(color),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    int statusStart=2,statusEnd=2+status.length();
    statusSpan.setSpan(new ForegroundColorSpan(color),statusStart,statusEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    if(renderedColor!=color||!TextUtils.equals(statusLine.getText(),statusSpan)){
      renderedColor=color;
      statusLine.setText(statusSpan);
    }

    String fullSummary=(nodeLabel.isEmpty()?"":nodeLabel+" · ")+latencyFull+" · "+status;
    String description="当前环境网络："+fullSummary;
    if(!TextUtils.equals(row.getContentDescription(),description))row.setContentDescription(description);
    StringBuilder detailText=new StringBuilder();
    detailText.append("连接节点：").append(nodeLabel);
    if(!"出口 IP 未核验".equals(address)&&!nodeLabel.contains(address)){
      detailText.append("\n出口 IP：").append(address);
    }
    detailText.append("\n状态与延迟：").append(status).append(" · ").append(latencyFull);
    detailText.append("\n\n").append(routeStatus);
    detailText.append("\n\n每 30 秒自动检测一次当前线路延迟；未取得 IP 或延迟测量时会明确标为未核验、未测。");
    explanation=detailText.toString();
    if(details!=null&&!TextUtils.equals(details.getText(),explanation))details.setText(explanation);
  }

  private void scheduleRemotePoll(ChromiumRuntime runtime,ChromiumRuntime.Route route){
    if(remotePolling||activity.destroyed)return;
    long mono=SystemClock.elapsedRealtime();
    RemoteSnapshot snap=remoteSnapshot;
    long interval=snap==null||snap.measuring?1500L:2500L;
    if(lastRemotePollMono>0&&mono-lastRemotePollMono<interval)return;
    lastRemotePollMono=mono;
    remotePolling=true;
    final Object ticket=route.ticket;
    final int slot=runtime.slot;
    probeWorker.execute(()->{
      RemoteSnapshot next=null;
      try{
        Bundle args=new Bundle();args.putBoolean("refresh",true);
        Bundle reply=Profiles.global(activity).getContentResolver()
            .call(NetworkBridge.uri(activity,slot),"chromiumInternalStatus",null,args);
        if(reply!=null&&reply.getBoolean("ok")){
          next=new RemoteSnapshot(
              reply.getString("entry",""),
              reply.getString("exitNode",""),
              reply.getString("exitIp",""),
              reply.getInt("delay",-1),
              reply.getLong("delayAt",0L),
              reply.getString("delayKind","unknown"),
              reply.getBoolean("delayCurrent",false),
              reply.getBoolean("degraded",false),
              reply.getBoolean("measuring",false),
              reply.getLong("remaining",0L),
              System.currentTimeMillis());
        }
      }catch(RuntimeException ignored){}
      final RemoteSnapshot result=next;
      activity.fingerprintMain.post(()->{
        remotePolling=false;
        if(activity.destroyed)return;
        if(result!=null&&remoteTicket==ticket)remoteSnapshot=result;
        update();
      });
    });
  }

  private void scheduleExternalProbe(ChromiumRuntime runtime,ChromiumRuntime.Route route,boolean force){
    if(externalMeasuring||activity.destroyed||activity.openedEnvironment==null)return;
    long now=System.currentTimeMillis(),mono=SystemClock.elapsedRealtime();
    if(!force){
      if(LatencyRefreshPolicy.fresh(externalMeasuredAt,now))return;
      if(mono>=externalAttemptedMono&&mono-externalAttemptedMono<LatencyRefreshPolicy.INTERVAL)return;
    }
    externalAttemptedMono=mono;
    externalMeasuring=true;
    final Object ticket=route.ticket;
    final EnvironmentSpec.Identity id=activity.openedEnvironment;
    probeWorker.execute(()->{
      int delay=-1;String err="";
      try{
        ExternalRouteProbe.Reading r=ExternalRouteProbe.measureReading(activity,id);
        delay=r.delayMs;
      }catch(Exception failure){
        if(failure instanceof ExternalRouteProbe.Unavailable&&failure.getMessage()!=null&&!failure.getMessage().isEmpty()){
          err=failure.getMessage();
        }else if(failure instanceof java.net.SocketTimeoutException){
          err="探测超时";
        }else{
          err="探测未通过";
        }
      }
      final int measuredDelay=delay;
      final String measuredError=err;
      final long at=System.currentTimeMillis();
      activity.fingerprintMain.post(()->{
        externalMeasuring=false;
        if(activity.destroyed)return;
        if(externalTicket==ticket){
          externalDelayMs=measuredDelay;
          externalMeasuredAt=at;
          externalError=measuredError;
        }
        if(measuringManual){
          measuringManual=false;
          showVerification(measuredDelay>0?"当前线路延迟 "+measuredDelay+" ms":(measuredError.isEmpty()?"探测未通过":measuredError));
        }
        update();
      });
    });
  }

  private long externalRemaining(long now){
    long left=LatencyRefreshPolicy.remaining(externalMeasuredAt,now);
    long mono=SystemClock.elapsedRealtime();
    if(externalAttemptedMono>0&&mono>=externalAttemptedMono){
      left=Math.max(left,Math.max(0,LatencyRefreshPolicy.INTERVAL-(mono-externalAttemptedMono)));
    }
    return left;
  }

  private static String exitDisplayName(JSONObject settings){
    if(settings==null)return "";
    String name=NativeNetwork.subscribedExit(settings)?settings.optString("exitNodeName"):settings.optString("exitName");
    if(name.startsWith("Exit|"))name=name.substring(5);
    return name==null?"":name.trim();
  }

  private static String formatInternalNode(String entryName,String exitName,String exitIp){
    String primary=!entryName.isEmpty()?entryName:(!exitName.isEmpty()?exitName:"");
    if(!primary.isEmpty()&&!exitIp.isEmpty()&&!primary.equals(exitIp)){
      return primary+" · "+exitIp;
    }
    if(!primary.isEmpty())return primary;
    if(!exitIp.isEmpty())return exitIp;
    return "内置网络";
  }

  private static String formatExternalNode(ChromiumRuntime.Route route){
    if(route.proxyAddress!=null&&!route.proxyAddress.isEmpty()){
      try{
        URI uri=new URI(route.proxyAddress);
        String host=uri.getHost();
        int port=uri.getPort();
        if(host!=null&&!host.isEmpty())return port>0?(host+":"+port):host;
      }catch(Exception ignored){}
      return "应用代理";
    }
    return route.vpn!=null?"手机 VPN":"手机网络";
  }

  private static String compactLatency(String raw){
    if(raw==null||raw.isEmpty()||"延迟未测".equals(raw))return "延迟未测";
    return raw.replace("首次 ","").replace("复测 ","").replace(" ms","ms");
  }

  private static String formatRemoteLatency(RemoteSnapshot snap,long now){
    if(snap.delayAt<=0)return "延迟未测";
    boolean fresh=LatencyRefreshPolicy.fresh(snap.delayAt,now)&&snap.delayCurrent;
    if(snap.delay<=0)return fresh?"探测未通过":"延迟待复测";
    return LatencyProbePolicy.label(snap.delayKind,snap.delay)+(fresh?"":"（上次）");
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
    update();
    ReferenceUi.Modal opened=new ReferenceUi.Modal(activity,"网络情况").asSheet();
    dialog=opened;
    details=ReferenceUi.text(activity,explanation,14,ReferenceUi.TEXT,false);
    ReferenceUi.readable(details);
    opened.body.addView(details);
    verification=ReferenceUi.text(activity,"",13,ReferenceUi.MUTED,false);
    verification.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    verification.setVisibility(View.GONE);
    opened.body.addView(verification);
    ReferenceUi.menuAction(opened,"立即测速",this::measureNow);
    ReferenceUi.menuAction(opened,"核对当前线路",this::checkRoute);
    ReferenceUi.menuAction(opened,"此环境的网络设置",()->{opened.dismiss();activity.openNetworkSettings();});
    opened.setOnDismissListener(ignored->{
      if(dialog==opened){dialog=null;details=null;verification=null;checking=false;measuringManual=false;}
    });
    opened.show();
    if(checkOnOpen)checkRoute();
  }

  private void measureNow(){
    ReferenceUi.Modal opened=dialog;
    ChromiumRuntime runtime=activity.runtime;
    if(opened==null||runtime==null||measuringManual||activity.destroyed||activity.isFinishing())return;
    Object stamp=runtime.routeStamp();
    ChromiumRuntime.Route route=runtime.route;
    if(stamp==null||route==null||stamp!=route.ticket){
      showVerification("当前线路尚未就绪，请稍候重试。");
      return;
    }
    measuringManual=true;
    showVerification("正在测量当前线路延迟…");
    if(route.receipt!=null&&runtime.network!=null){
      runtime.network.measureLatency((ok,msg)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        measuringManual=false;
        showVerification(msg==null||msg.isEmpty()?(ok?"测速完成":"探测未通过"):msg);
        update();
      });
    }else if(route.remoteInternal!=null){
      NetworkBridge.run(activity,runtime.slot,"measure",null,"",activity.openedEnvironment,(ok,result,state)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        measuringManual=false;
        lastRemotePollMono=0;
        showVerification(result==null||result.isEmpty()?(ok?"测速完成":"探测未通过"):result);
        update();
      });
    }else{
      scheduleExternalProbe(runtime,route,true);
    }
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
      showVerification("当前线路配置已核对。点击“立即测速”可实时探测延迟。");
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

  void close(){
    if(dialog!=null)dialog.dismiss();
    dialog=null;details=null;verification=null;checking=false;measuringManual=false;
    probeWorker.shutdownNow();
  }
}
