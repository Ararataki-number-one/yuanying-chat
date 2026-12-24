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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** Presents Chromium's current node, connection status, and 30-second live latency checks. */
final class ChromiumNetworkUi {
  final BrowserActivity activity;
  final LinearLayout row;
  private final TextView nodeLine,statusLine;
  private final ExecutorService probeWorker=Executors.newSingleThreadExecutor(r->{
    Thread t=new Thread(r,"chromium-net-probe");t.setPriority(Thread.MIN_PRIORITY);return t;
  });
  private ChromiumNetworkSheet dialog;
  private boolean checking,measuringManual,rescanningManual,quickSwitching;
  private boolean needsFastTick;
  private String explanation="";
  private int renderedColor;
  private String trackedEntryForFails="";
  private long lastCountedDelayAt;
  private int consecutiveFails;
  private long congestionSnoozedAtMono;
  private String congestionSnoozedKey="";
  private long lastRemotePoolFetchMono;
  private volatile JSONObject cachedRemotePool;
  private EntryCongestionPolicy.Suggestion activeSuggestion;

  // Remote internal (:profile1..7) live status cache
  private volatile Object remoteTicket;
  private volatile RemoteSnapshot remoteSnapshot;
  private volatile boolean remotePolling;
  private long lastRemotePollMono;

  // External proxy / VPN / system network live 30s probe & exit geo cache
  private volatile Object externalTicket;
  private volatile boolean externalMeasuring;
  private volatile int externalDelayMs=-1;
  private volatile long externalMeasuredAt;
  private volatile long externalAttemptedMono=-LatencyRefreshPolicy.INTERVAL;
  private volatile String externalError="";
  private volatile Object externalGeoTicket;
  private volatile boolean externalGeoFetching;
  private volatile long externalGeoAttemptedMono=-60000L;
  private volatile String externalExitIp="",externalCountryCode="",externalRegion="",externalTimezone="";
  private volatile double externalLat=Double.NaN,externalLon=Double.NaN;
  private String observedExitCountryCode="",observedExitTimezone="";
  private double observedExitLat=Double.NaN,observedExitLon=Double.NaN;

  String currentExitCountryCode(){
    if(!observedExitCountryCode.isEmpty())return observedExitCountryCode;
    if(!externalCountryCode.isEmpty())return externalCountryCode;
    RemoteSnapshot snap=remoteSnapshot;
    return snap!=null&&snap.exitCountryCode!=null?snap.exitCountryCode:"";
  }

  String currentExitIp(){
    ChromiumRuntime rt=activity.runtime;
    if(rt!=null&&rt.network!=null&&rt.network.exitIp!=null&&!rt.network.exitIp.trim().isEmpty()){
      return rt.network.exitIp.trim();
    }
    RemoteSnapshot snap=remoteSnapshot;
    if(snap!=null&&snap.exitIp!=null&&!snap.exitIp.trim().isEmpty())return snap.exitIp.trim();
    return externalExitIp==null?"":externalExitIp.trim();
  }

  private static final class RemoteSnapshot {
    final String entry,exitNode,exitIp,exitRegion,exitCountryCode,delayKind;
    final int delay;
    final long delayAt,remaining,capturedAt;
    final boolean degraded,measuring,delayCurrent,entryOnly;
    RemoteSnapshot(String entry,String exitNode,String exitIp,String exitRegion,String exitCountryCode,int delay,long delayAt,String delayKind,
                   boolean delayCurrent,boolean degraded,boolean measuring,long remaining,long capturedAt,boolean entryOnly){
      this.entry=entry;this.exitNode=exitNode;this.exitIp=exitIp;this.exitRegion=exitRegion;this.exitCountryCode=exitCountryCode;
      this.delay=delay;this.delayAt=delayAt;
      this.delayKind=delayKind;this.delayCurrent=delayCurrent;this.degraded=degraded;this.measuring=measuring;
      this.remaining=remaining;this.capturedAt=capturedAt;this.entryOnly=entryOnly;
    }
  }

  private boolean isCurrentInternalEntryOnly(ChromiumRuntime runtime){
    if(runtime==null||runtime.route==null)return false;
    if(runtime.route.receipt!=null&&runtime.network!=null)return NativeNetwork.entryOnlyExit(runtime.network.settings);
    if(runtime.route.remoteInternal!=null){
      RemoteSnapshot snap=remoteSnapshot;
      return snap!=null?snap.entryOnly:runtime.route.remoteInternal.entryOnly;
    }
    return false;
  }

  boolean remoteRouteVerified(ChromiumRuntime.Route route){
    if(route.remoteInternal==null||route.remoteInternal.verifiedAt<=0)return false;
    RemoteSnapshot latest=remoteTicket==route.ticket?remoteSnapshot:null;
    return latest==null?!route.remoteInternal.degraded:!latest.degraded;
  }

  ChromiumNetworkUi(BrowserActivity activity){
    this.activity=activity;
    row=DesignUi.column(activity);
    row.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(activity.dp(40));
    row.setPadding(activity.dp(8),activity.dp(3),activity.dp(4),activity.dp(3));
    row.setFocusable(true);
    row.setClickable(true);
    row.setBackground(Ui.ripple(activity,Color.TRANSPARENT,12));
    ReferenceUi.attachPressScale(row,0.97f);
    row.setOnClickListener(view->{ReferenceUi.hapticTick(view);show();});
    row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
      @Override public void onInitializeAccessibilityNodeInfo(View host,AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(host,info);
        info.setClassName(Button.class.getName());
      }
    });

    nodeLine=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"",12,ReferenceUi.inkPrimary(),true)));
    nodeLine.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,12.5f);
    nodeLine.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    nodeLine.setSingleLine(true);nodeLine.setMaxLines(1);nodeLine.setEllipsize(TextUtils.TruncateAt.END);
    nodeLine.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    nodeLine.setIncludeFontPadding(false);
    nodeLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(nodeLine,new LinearLayout.LayoutParams(-1,-2));

    statusLine=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"",11,ReferenceUi.secondaryInk(),false)));
    statusLine.setTypeface(ReferenceUi.TYPE_MEDIUM);
    statusLine.setSingleLine(true);statusLine.setMaxLines(1);statusLine.setEllipsize(TextUtils.TruncateAt.END);
    statusLine.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
    statusLine.setIncludeFontPadding(false);
    statusLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams statusLp=new LinearLayout.LayoutParams(-1,-2);
    statusLp.topMargin=activity.dp(2);
    row.addView(statusLine,statusLp);
    update();
  }

  void update(){
    if(activity.destroyed)return;
    ChromiumRuntime runtime=activity.runtime;
    ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    boolean owned=ChromiumRuntime.isOwner(runtime)&&!runtime.closed;
    boolean ticketCurrent=owned&&route!=null&&runtime.policy.current(route.ticket),evidenceCurrent=false;
    if(ticketCurrent)try{evidenceCurrent=route.evidenceCurrentFast();}catch(RuntimeException unavailable){}
    boolean admitted=ticketCurrent&&evidenceCurrent,degraded=false;
    long now=System.currentTimeMillis();

    String nodeLabel="",address="出口 IP 未核验",entryForDetail="",exitCountryForDetail="",latencyShort="",latencyFull="延迟未测",countdownShort="";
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
        String ip=network.exitIp==null?"":network.exitIp.trim();
        if(!ip.isEmpty())address=ip;
        entryForDetail=NativeNetwork.display(network.currentEntry==null?"":network.currentEntry);
        String exitName=exitDisplayName(network.settings);
        String exitCode=NetworkRegion.countryCode(runtime.context,ip);
        String exitRegion=NetworkRegion.region(runtime.context,ip);
        String exitTz=NetworkRegion.timezone(runtime.context,ip);
        if(exitCode.isEmpty()&&!ip.isEmpty()&&network.proxyPort>0){
          NetworkRegion.lookupAsync(runtime.context,ip,new java.net.Proxy(java.net.Proxy.Type.HTTP,new java.net.InetSocketAddress("127.0.0.1",network.proxyPort)),this::update);
        }
        if(exitCode.isEmpty()&&network.settings!=null){
          boolean entryOnly=NativeNetwork.entryOnlyExit(network.settings);
          String declared=entryOnly?"":network.settings.optString("exitRegion","");
          String hint=entryOnly?NetworkCountryHint.code(network.currentEntry):NetworkCountryHint.code(exitName,declared);
          if(!hint.isEmpty()){exitCode=hint;if(exitRegion.isEmpty())exitRegion=NodeRegion.country(hint);}
          else if(exitRegion.isEmpty()){exitRegion=declared.trim();}
        }
        notifyExitGeoIfChanged(exitCode,exitTz);
        exitCountryForDetail=formatCountryOnly(exitCode,exitRegion);
        nodeLabel=formatExitAddress(exitCode,exitRegion,ip,"内置网络");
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
          clearCongestion();
        }else{
          evaluateLocalCongestion(network,now);
        }
      }else{
        admitted=false;status="状态待核实";routeStatus="线路状态已变化，等待重新确认";
        clearCongestion();
      }
    }else if(admitted&&route.remoteInternal!=null){
      if(remoteTicket!=route.ticket){
        remoteTicket=route.ticket;remoteSnapshot=null;lastRemotePollMono=0;
      }
      if(activity.foreground)scheduleRemotePoll(runtime,route);
      RemoteSnapshot snap=remoteSnapshot;
      String entry=snap!=null&&!snap.entry.isEmpty()?snap.entry:route.remoteInternal.entry;
      entryForDetail=NativeNetwork.display(entry==null?"":entry);
      String exitIp=snap!=null&&!snap.exitIp.isEmpty()?snap.exitIp:route.remoteInternal.exitIp;
      String exitRegion=snap!=null&&!snap.exitRegion.isEmpty()?snap.exitRegion:route.remoteInternal.exitRegion;
      String exitCode=snap!=null&&!snap.exitCountryCode.isEmpty()?snap.exitCountryCode:route.remoteInternal.exitCountryCode;
      if(exitCode.isEmpty()){
        boolean remoteEntryOnly=snap!=null?snap.entryOnly:route.remoteInternal.entryOnly;
        if(remoteEntryOnly&&entry!=null&&!entry.isEmpty())exitCode=NetworkCountryHint.code(entry);
        else if(snap!=null&&!snap.exitNode.isEmpty())exitCode=NetworkCountryHint.code(snap.exitNode,exitRegion);
      }
      notifyExitGeoIfChanged(exitCode,"");
      if(!exitIp.isEmpty())address=exitIp;
      exitCountryForDetail=formatCountryOnly(exitCode,exitRegion);
      nodeLabel=formatExitAddress(exitCode,exitRegion,exitIp,"内置网络");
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
        evaluateRemoteCongestion(runtime,snap,now);
      }else{
        latencyShort="测速中";latencyFull="测速中";
      }
    }else if(admitted&&route!=null){
      clearCongestion();
      // External proxy or phone VPN / system network
      if(externalTicket!=route.ticket){
        externalTicket=route.ticket;externalDelayMs=-1;externalMeasuredAt=0;externalError="";
        externalAttemptedMono=-LatencyRefreshPolicy.INTERVAL;
      }
      if(externalGeoTicket!=route.ticket){
        externalGeoTicket=route.ticket;externalExitIp="";externalCountryCode="";externalRegion="";externalTimezone="";externalLat=Double.NaN;externalLon=Double.NaN;externalGeoAttemptedMono=-60000L;
      }
      if(activity.foreground)scheduleExternalGeo(route);
      if(!externalCountryCode.isEmpty())notifyExitGeoIfChanged(externalCountryCode,externalTimezone,externalLat,externalLon);
      if(!externalExitIp.isEmpty())address=externalExitIp;
      exitCountryForDetail=formatCountryOnly(externalCountryCode,externalRegion);
      nodeLabel=formatExitAddress(externalCountryCode,externalRegion,externalExitIp,formatExternalNode(route));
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
      clearCongestion();
    }else{
      clearCongestion();
    }

    if(activity.inspector!=null)activity.inspector.network(status,
        admitted?exitCountryForDetail:"",admitted?latencyShort:"",admitted&&!degraded);
    if(nodeLabel.isEmpty()){
      nodeLabel=admitted?address:"网络待连接";
    }

    int color=admitted?(degraded?ReferenceUi.amberInk():ReferenceUi.greenInk()):ReferenceUi.secondaryInk();
    if(!TextUtils.equals(nodeLine.getText(),nodeLabel)){
      nodeLine.setText(nodeLabel);
    }
    int ink=ReferenceUi.inkPrimary();
    if(nodeLine.getCurrentTextColor()!=ink)nodeLine.setTextColor(ink);

    StringBuilder bottom=new StringBuilder("● ").append(status);
    if(admitted&&!latencyShort.isEmpty()){
      bottom.append(" · ").append(latencyShort);
    }
    String bottomText=bottom.toString();
    int secInk=ReferenceUi.secondaryInk();
    if(statusLine.getCurrentTextColor()!=secInk)statusLine.setTextColor(secInk);
    if(renderedColor!=color||!TextUtils.equals(statusLine.getText(),bottomText)){
      SpannableString statusSpan=new SpannableString(bottomText);
      statusSpan.setSpan(new ForegroundColorSpan(color),0,1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      int statusStart=2,statusEnd=2+status.length();
      statusSpan.setSpan(new ForegroundColorSpan(color),statusStart,statusEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
      renderedColor=color;
      statusLine.setCompoundDrawables(null,null,null,null);
      statusLine.setText(statusSpan);
    }

    if(dialog!=null){
      StringBuilder detailText=new StringBuilder();
      detailText.append("出口信息：").append(nodeLabel);
      if(!"出口 IP 未核验".equals(address)&&!nodeLabel.contains(address)){
        detailText.append("\n出口 IP：").append(address);
      }
      if(!exitCountryForDetail.isEmpty()&&!nodeLabel.contains(exitCountryForDetail)){
        detailText.append("\n出口地区：").append(exitCountryForDetail);
      }
      if(!entryForDetail.isEmpty()){
        detailText.append(isCurrentInternalEntryOnly(runtime)?"\n入口节点（直出）：":"\n中转入口：").append(entryForDetail);
      }
      detailText.append("\n状态与延迟：").append(status).append(" · ").append(latencyFull);
      detailText.append("\n\n").append(routeStatus);
      detailText.append("\n\n每 30 秒自动检测一次当前线路延迟；未取得 IP 或延迟测量时会明确标为未核验、未测。");
      explanation=detailText.toString();
      dialog.setDetails(explanation);
    }
    boolean sheetOpen=dialog!=null;
    needsFastTick="连接中".equals(status)||"测速中".equals(latencyShort)
        ||sheetOpen||checking||measuringManual||rescanningManual;
    String fullSummary=(nodeLabel.isEmpty()?"":nodeLabel+" · ")+status+(latencyShort.isEmpty()?"":" · "+latencyShort);
    boolean direct=route!=null&&!route.hasInternal()&&route.vpn==null&&TextUtils.isEmpty(route.proxyAddress);
    String compactNode=direct?"直连":exitCountryForDetail.isEmpty()?nodeLabel:exitCountryForDetail;
    activity.chrome.network(!admitted?("未连接".equals(status)?"断网":status):compactNode
        +(latencyShort.isEmpty()?"":" · "+latencyShort),admitted&&!degraded);
    String description="当前环境网络："+fullSummary;
    if(!TextUtils.equals(row.getContentDescription(),description))row.setContentDescription(description);
  }

  /** Uses 1s cadence only while connecting/probing/sheet is open, relaxing to 5s during steady browsing to cut main-thread wakeups. */
  long suggestedTickDelayMs(){
    return needsFastTick?1000L:5000L;
  }

  String exitCountryCode(){return observedExitCountryCode;}
  String exitTimezone(){return observedExitTimezone;}
  double exitLatitude(){return observedExitLat;}
  double exitLongitude(){return observedExitLon;}

  private void notifyExitGeoIfChanged(String countryCode,String timezone){
    notifyExitGeoIfChanged(countryCode,timezone,Double.NaN,Double.NaN);
  }

  private void notifyExitGeoIfChanged(String countryCode,String timezone,double lat,double lon){
    String cc=countryCode==null?"":countryCode.trim().toUpperCase(java.util.Locale.ROOT);
    String tz=timezone==null?"":timezone.trim();
    boolean sameCoords=(Double.isNaN(lat)&&Double.isNaN(observedExitLat))||(!Double.isNaN(lat)&&!Double.isNaN(observedExitLat)&&Math.abs(lat-observedExitLat)<0.001&&Math.abs(lon-observedExitLon)<0.001);
    if(cc.equals(observedExitCountryCode)&&tz.equals(observedExitTimezone)&&sameCoords)return;
    observedExitCountryCode=cc;
    observedExitTimezone=tz;
    if(!Double.isNaN(lat)&&!Double.isNaN(lon)){observedExitLat=lat;observedExitLon=lon;}
    if(activity.fp!=null&&!activity.destroyed){
      activity.fp.onExitGeoUpdated(cc,tz,observedExitLat,observedExitLon);
    }
  }

  private void trackProbeHealth(String entry,long measuredAt,int delay,boolean fresh){
    if(entry==null)entry="";
    if(!entry.equals(trackedEntryForFails)){
      trackedEntryForFails=entry;
      lastCountedDelayAt=0;
      consecutiveFails=0;
    }
    if(measuredAt<=0||measuredAt==lastCountedDelayAt)return;
    lastCountedDelayAt=measuredAt;
    if(fresh&&delay<=0)consecutiveFails++;
    else if(delay>0)consecutiveFails=0;
  }

  private void evaluateLocalCongestion(NativeNetwork network,long now){
    String entry=network.currentEntry==null?"":network.currentEntry;
    JSONObject reading=network.latencyReading;
    boolean current=WindowNetworkState.matchesLatencyReading(network,reading);
    JSONObject sample=current?reading:network.quality.currentSample(entry,now,network.probeRouteKey());
    long measuredAt=sample.optLong("at");
    int delay=sample.optInt("delay",-1);
    boolean fresh=measuredAt>0&&LatencyRefreshPolicy.fresh(measuredAt,now)&&(current||sample.optLong("measurement")>0);
    trackProbeHealth(entry,measuredAt,delay,fresh);
    if(!fresh||(delay>0&&delay<EntryCongestionPolicy.HIGH_LATENCY_MS)){
      clearCongestion();
      return;
    }
    applyPoolCongestionCheck(entry,delay,delay<=0,network.entryPoolSnapshot());
  }

  private boolean runProbe(Runnable task){
    if(activity.destroyed||probeWorker.isShutdown())return false;
    try{probeWorker.execute(task);return true;}
    catch(java.util.concurrent.RejectedExecutionException ignored){return false;}
  }

  private void evaluateRemoteCongestion(ChromiumRuntime runtime,RemoteSnapshot snap,long now){
    String entry=snap.entry==null?"":snap.entry;
    boolean fresh=snap.delayAt>0&&LatencyRefreshPolicy.fresh(snap.delayAt,now)&&snap.delayCurrent;
    trackProbeHealth(entry,snap.delayAt,snap.delay,fresh);
    if(!fresh||(snap.delay>0&&snap.delay<EntryCongestionPolicy.HIGH_LATENCY_MS)){
      clearCongestion();
      return;
    }
    JSONObject pool=cachedRemotePool;
    long mono=SystemClock.elapsedRealtime();
    if(pool==null||mono-lastRemotePoolFetchMono>=10000L){
      lastRemotePoolFetchMono=mono;
      final int targetSlot=runtime.slot;
      runProbe(()->{
        JSONObject fetched=null;
        try{
          Bundle res=Profiles.global(activity).getContentResolver().call(NetworkBridge.uri(activity,targetSlot),"entryPool",null,null);
          if(res!=null)fetched=J.parse(res.getString("json","{}"));
        }catch(RuntimeException ignored){}
        if(fetched!=null){
          cachedRemotePool=fetched;
          activity.runOnUiThread(this::update);
        }
      });
    }
    if(pool!=null)applyPoolCongestionCheck(entry,snap.delay,snap.delay<=0,pool);
  }

  private void applyPoolCongestionCheck(String entry,int delay,boolean freshFail,JSONObject poolSnap){
    if(poolSnap==null||activity.fullscreenMode||(activity.files!=null&&activity.files.hasActiveDownload())){
      clearCongestion();
      return;
    }
    JSONArray arr=poolSnap.optJSONArray("entries");
    JSONObject lat=poolSnap.optJSONObject("latencies");
    if(arr==null||arr.length()<2||lat==null){clearCongestion();return;}
    List<String> allowed=new ArrayList<>(arr.length());
    java.util.Map<String,int[]> map=new java.util.HashMap<>();
    for(int i=0;i<arr.length();i++){
      String name=arr.optString(i);
      if(!name.isEmpty()){
        allowed.add(name);
        JSONObject s=lat.optJSONObject(name);
        if(s!=null)map.put(name,new int[]{s.optInt("samples",0),s.optInt("delay",-1)});
      }
    }
    EntryCongestionPolicy.Suggestion next=EntryCongestionPolicy.evaluate(entry,delay,freshFail,consecutiveFails,allowed,map);
    if(next==null){clearCongestion();return;}
    String key=next.currentEntry+"->"+next.targetEntry;
    if(EntryCongestionPolicy.isSnoozed(congestionSnoozedAtMono,SystemClock.elapsedRealtime(),congestionSnoozedKey,key)){
      clearCongestion();
      return;
    }
    activeSuggestion=next;
    renderCongestionBar();
  }

  private void clearCongestion(){
    activeSuggestion=null;
    if(!quickSwitching&&activity.congestionBar!=null&&activity.congestionBar.getVisibility()!=View.GONE){
      activity.congestionBar.setVisibility(View.GONE);
    }
  }

  void snoozeCongestion(){
    if(activeSuggestion!=null){
      congestionSnoozedKey=activeSuggestion.currentEntry+"->"+activeSuggestion.targetEntry;
      congestionSnoozedAtMono=SystemClock.elapsedRealtime();
    }
    activeSuggestion=null;
    if(activity.congestionBar!=null)activity.congestionBar.setVisibility(View.GONE);
  }

  void renderCongestionBar(){
    if(activity.congestionBar==null||activity.congestionText==null||activity.congestionSwitchBtn==null)return;
    EntryCongestionPolicy.Suggestion s=activeSuggestion;
    if(s==null||activity.fullscreenMode){
      if(!quickSwitching)activity.congestionBar.setVisibility(View.GONE);
      return;
    }
    String targetLabel=NetworkRegion.nodeLabel(NativeNetwork.display(s.targetEntry));
    String flag=NetworkCountryHint.flag(NetworkCountryHint.code(s.targetEntry));
    String shown=(flag.isEmpty()?"":flag+" ")+targetLabel;
    String msg=s.reason+" · 推荐热切至 "+shown+" ("+s.targetDelayMs+"ms)";
    if(!TextUtils.equals(activity.congestionText.getText(),msg))activity.congestionText.setText(msg);
    activity.congestionSwitchBtn.setEnabled(!quickSwitching);
    activity.congestionSwitchBtn.setText(quickSwitching?"切换中…":"一键切换");
    activity.congestionSwitchBtn.setOnClickListener(v->hotSwitchToSuggested(s));
    if(activity.congestionBar.getVisibility()!=View.VISIBLE)activity.congestionBar.setVisibility(View.VISIBLE);
  }

  private void hotSwitchToSuggested(EntryCongestionPolicy.Suggestion suggestion){
    if(quickSwitching||suggestion==null||activity.destroyed)return;
    ChromiumRuntime runtime=activity.runtime;
    ChromiumRuntime.Route route=runtime==null?null:runtime.route;
    if(runtime==null||route==null||!route.hasInternal())return;
    if(activity.files!=null&&activity.files.hasActiveDownload()){
      ReferenceUi.hapticReject(activity.congestionBar);
      activity.message("当前有文件正在下载，完成后即可切换入口");
      return;
    }
    ReferenceUi.hapticTick(activity.congestionSwitchBtn);
    quickSwitching=true;
    renderCongestionBar();
    String targetLabel=NetworkRegion.nodeLabel(NativeNetwork.display(suggestion.targetEntry));
    NativeNetwork.Callback done=(ok,msg)->{
      if(activity.destroyed)return;
      quickSwitching=false;
      if(ok){
        ReferenceUi.hapticConfirm(activity.root);
        activeSuggestion=null;
        consecutiveFails=0;
        if(activity.congestionBar!=null)activity.congestionBar.setVisibility(View.GONE);
        activity.message("已热切至更快入口："+targetLabel+(isCurrentInternalEntryOnly(runtime)?"（出口已核验）":"（固定出口已核验）"));
      }else{
        ReferenceUi.hapticReject(activity.root);
        snoozeCongestion();
        activity.message(msg==null||msg.isEmpty()?"入口热切未通过，已保留原线路":msg);
      }
      lastRemotePollMono=0;
      cachedRemotePool=null;
      update();
    };
    if(route.receipt!=null&&runtime.network!=null){
      runtime.network.selectInteractive(suggestion.targetEntry,done);
    }else{
      NetworkBridge.run(activity,runtime.slot,"selectEntry",J.obj("entry",suggestion.targetEntry),"",activity.openedEnvironment,(ok,msg,snap)->done.done(ok,msg));
    }
  }

  private void scheduleExternalGeo(ChromiumRuntime.Route route){
    if(externalGeoFetching||activity.destroyed||!externalCountryCode.isEmpty())return;
    long mono=SystemClock.elapsedRealtime();
    if(mono-externalGeoAttemptedMono<60000L)return;
    externalGeoAttemptedMono=mono;
    externalGeoFetching=true;
    final Object ticket=route.ticket;
    final android.net.Network net=route.vpn;
    final java.net.Proxy proxy=route.javaProxy();
    if(!runProbe(()->{
      NetworkRegion.GeoInfo info=NetworkRegion.lookupExternal(net,proxy);
      activity.fingerprintMain.post(()->{
        externalGeoFetching=false;
        if(activity.destroyed)return;
        if(info!=null&&externalGeoTicket==ticket){
          externalExitIp=info.ip;
          externalCountryCode=info.countryCode;
          externalRegion=info.region;
          externalTimezone=info.timezone;
          externalLat=info.latitude;
          externalLon=info.longitude;
          update();
        }
      });
    }))externalGeoFetching=false;
  }

  private void scheduleRemotePoll(ChromiumRuntime runtime,ChromiumRuntime.Route route){
    if(remotePolling||activity.destroyed)return;
    long mono=SystemClock.elapsedRealtime();
    RemoteSnapshot snap=remoteSnapshot;
    long rem=snap==null?0L:Math.max(0L,snap.remaining-Math.max(0L,System.currentTimeMillis()-snap.capturedAt));
    long interval=snap==null||snap.measuring||snap.exitCountryCode.isEmpty()||rem<=2500L?1500L:5000L;
    if(lastRemotePollMono>0&&mono-lastRemotePollMono<interval)return;
    lastRemotePollMono=mono;
    remotePolling=true;
    final Object ticket=route.ticket;
    final int slot=runtime.slot;
    if(!runProbe(()->{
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
              reply.getString("exitRegion",""),
              reply.getString("exitCountryCode",""),
              reply.getInt("delay",-1),
              reply.getLong("delayAt",0L),
              reply.getString("delayKind","unknown"),
              reply.getBoolean("delayCurrent",false),
              reply.getBoolean("degraded",false),
              reply.getBoolean("measuring",false),
              reply.getLong("remaining",0L),
              System.currentTimeMillis(),
              reply.getBoolean("entryOnly",false));
        }
      }catch(RuntimeException ignored){}
      final RemoteSnapshot result=next;
      activity.fingerprintMain.post(()->{
        remotePolling=false;
        if(activity.destroyed)return;
        if(result!=null&&remoteTicket==ticket)remoteSnapshot=result;
        update();
      });
    }))remotePolling=false;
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
    if(!runProbe(()->{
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
    }))externalMeasuring=false;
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
    if(settings==null||NativeNetwork.entryOnlyExit(settings))return "";
    String name=NativeNetwork.subscribedExit(settings)?settings.optString("exitNodeName"):settings.optString("exitName");
    if(name.startsWith("Exit|"))name=name.substring(5);
    return name==null?"":name.trim();
  }

  private static String formatCountryOnly(String countryCode,String region){
    String code=countryCode==null?"":countryCode.trim().toUpperCase(java.util.Locale.ROOT);
    if(code.isEmpty()&&region!=null&&!region.isEmpty())code=NetworkCountryHint.code(region);
    String flag=code.isEmpty()?"":NetworkCountryHint.flag(code);
    String name=NetworkRegion.shortCountry(code,region);
    if(!flag.isEmpty()&&!name.isEmpty())return flag+" "+name;
    if(!name.isEmpty())return name;
    return flag;
  }

  private static String formatExitAddress(String countryCode,String region,String exitIp,String fallback){
    String ip=exitIp==null?"":exitIp.trim();
    String country=formatCountryOnly(countryCode,region);
    if(!country.isEmpty()&&!ip.isEmpty())return country+" · "+ip;
    if(!ip.isEmpty())return ip;
    if(!country.isEmpty())return country;
    return fallback==null||fallback.isEmpty()?"内置网络":fallback;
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
    if(dialog==null){
      dialog=new ChromiumNetworkSheet(this);
      update();
      dialog.show();
    }
    if(checkOnOpen)checkRoute();
  }

  void dismissed(ChromiumNetworkSheet opened){
    if(dialog==opened){dialog=null;checking=false;measuringManual=false;rescanningManual=false;}
  }

  void switched(){lastRemotePollMono=0;update();}

  void rescanEntriesNow(boolean autoSelectFastest){
    ChromiumNetworkSheet opened=dialog;
    ChromiumRuntime runtime=activity.runtime;
    if(opened==null||runtime==null||rescanningManual||activity.destroyed||activity.isFinishing())return;
    ChromiumRuntime.Route route=runtime.route;
    if(route==null||!route.hasInternal()){showVerification("当前线路未使用内置订阅入口。");return;}
    if(autoSelectFastest&&activity.files!=null&&activity.files.hasActiveDownload()){
      ReferenceUi.hapticReject(row);
      showVerification("当前有文件正在下载，完成后即可自动切换入口。");
      return;
    }
    rescanningManual=true;
    showVerification(autoSelectFastest?"正在批量测速并切至最低延迟入口…":"正在批量探测允许池中的全部入口节点…");
    NativeNetwork.Callback done=(ok,msg)->{
      if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
      rescanningManual=false;
      lastRemotePollMono=0;
      if(autoSelectFastest&&ok)ReferenceUi.hapticConfirm(row);
      showVerification(msg==null||msg.isEmpty()?(ok?"测速完成":"批量测速未完成"):msg);
      update();
    };
    if(route.receipt!=null&&runtime.network!=null){
      if(autoSelectFastest)runtime.network.rescanAndSelectFastestInteractive(done);
      else runtime.network.rescanInteractive(done);
    }else if(route.remoteInternal!=null){
      NetworkBridge.run(activity,runtime.slot,autoSelectFastest?"rescanAndSelectFastest":"rescanEntries",null,"",activity.openedEnvironment,(ok,result,state)->done.done(ok,result));
    }else{
      rescanningManual=false;
    }
  }

  void measureNow(){
    ChromiumNetworkSheet opened=dialog;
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

  void checkRoute(){
    ChromiumNetworkSheet opened=dialog;
    ChromiumRuntime runtime=activity.runtime;
    if(opened==null||runtime==null||checking||activity.destroyed||activity.isFinishing())return;
    Object stamp=runtime.routeStamp();
    ChromiumRuntime.Route route=runtime.route;
    if(stamp==null||route==null||stamp!=route.ticket){
      runtime.refresh(true);
      showVerification("正在准备当前线路，连接状态以本页显示为准。");
      return;
    }
    if(route.receipt==null&&route.remoteInternal==null){
      showVerification("当前线路配置已核对。点击“立即测速”可实时探测延迟。");
      update();
      return;
    }
    checking=true;
    final boolean entryOnly=isCurrentInternalEntryOnly(runtime);
    showVerification(entryOnly?"正在核对出口…":"正在核对固定出口…");
    if(runtime.network!=null){
      runtime.network.checkExit((ok,result)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        checking=false;
        if(runtime.current(stamp))showVerification(ok?(entryOnly?"出口已核验":"固定出口已核验"):result);
        else showVerification("当前线路已变化，请重新核对。");
        update();
      });
    }else{
      NetworkBridge.run(activity,runtime.slot,"verify",null,"",activity.openedEnvironment,(ok,result,state)->{
        if(dialog!=opened||activity.runtime!=runtime||activity.destroyed)return;
        checking=false;
        showVerification(ok?(entryOnly?"出口已核验":"固定出口已核验"):result);
        update();
      });
    }
  }

  private void showVerification(String value){
    if(dialog!=null)dialog.setVerification(value==null?"":value);
  }

  void close(){
    if(dialog!=null)dialog.close();
    probeWorker.shutdownNow();
  }
}
