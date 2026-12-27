package local.pocketchat;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/** A read-only view of configured settings and independently confirmed Chromium state. */
final class EnvironmentOverviewInfo {
  static final class Snapshot {
    String ip="", ipLabel="出口 IP", ipValue="尚未核验", ipSource="", ipTime="";
    String region="", regionCode="", regionSource="", regionTime="";
    String provider="", browser="浏览器未打开", language="独立 Chromium 默认", zone="尚未观测", agent="尚未观测";
    String connection="尚未配置网络";
    boolean connected, verified, checking, fingerprintConfigured;
  }

  static String clean(String value){return value==null?"":value.replaceAll("[\\p{Cntrl}]"," ").trim();}
  private static String time(long at){return at<=0?"时间未记录":new SimpleDateFormat("MM-dd HH:mm:ss",Locale.getDefault()).format(new Date(at));}

  private static void populateLocalInternal(Context context,Snapshot value,NativeNetwork network){
    if(network==null)return;
    if(network.starting){
      value.checking=true;
      value.ipValue="检测中…";
      value.connection=network.message==null||network.message.isEmpty()?"正在连接并核验线路…":clean(network.message);
      return;
    }
    if(network.recoveryBlocked){
      value.connection=network.message==null||network.message.isEmpty()?"固定出口核验异常":clean(network.message);
      return;
    }
    if(!network.ready||!network.connectionAdmission().usable()){
      if(network.message!=null&&!network.message.isEmpty()&&!"未连接".equals(network.message)){
        value.connection=clean(network.message);
      }
      return;
    }
    value.connected=true;
    value.connection=network.message==null||network.message.isEmpty()?"内置网络已连接":clean(network.message);
    boolean entryOnly=NativeNetwork.entryOnlyExit(network.settings);
    value.ipLabel=entryOnly?"出口 IP":"固定出口 IP";
    String address=network.exitIp;
    long verifiedAt=network.lastVerified;
    if(address==null||address.isEmpty()||verifiedAt<=0)return;
    value.ip=clean(address);
    value.verified=network.connectionAdmission()==NetworkHealthPolicy.Admission.VERIFIED;
    value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
    String source=Uri.parse(network.exitCheckUrl()).getHost();
    value.ipSource=(entryOnly?"入口出口核验 · ":"固定出口核验 · ")+(source==null?"来源未记录":clean(source));
    value.ipTime=time(verifiedAt);
    populateRegion(context,value,address,network.settings,network.currentEntry);
  }

  private static void populateRegion(Context context,Snapshot value,String address,JSONObject settings){populateRegion(context,value,address,settings,"");}
  private static void populateRegion(Context context,Snapshot value,String address,JSONObject settings,String currentEntry){
    JSONObject region=NetworkRegion.read(context);
    if(address!=null&&!address.isEmpty()&&address.equals(region.optString("ip"))&&System.currentTimeMillis()-region.optLong("at")<NetworkRegion.REGION_TTL){
      value.region=clean(region.optString("region"));
      value.regionCode=clean(region.optString("countryCode"));
      if(value.regionCode.isEmpty())value.regionCode=NetworkCountryHint.code(value.region);
      if(!value.region.isEmpty()){
        value.regionSource=clean(region.optString("regionSource","未记录"));
        value.regionTime=time(region.optLong("at"));
      }
    }
    if(value.region.isEmpty()&&settings!=null){
      boolean entryOnly=NativeNetwork.entryOnlyExit(settings);
      String declared=entryOnly?"":clean(settings.optString("exitRegion"));
      String exitName=entryOnly?(currentEntry==null?"":currentEntry):(NativeNetwork.subscribedExit(settings)?settings.optString("exitNodeName"):settings.optString("exitName"));
      String code=NetworkCountryHint.code(exitName,declared);
      if(!code.isEmpty()){
        value.regionCode=code;
        value.region=NodeRegion.country(code);
        value.regionSource=entryOnly?"入口节点标注":"出口节点标注";
      }else if(!declared.isEmpty()){
        value.region=declared;
        value.regionSource="出口节点标注";
      }
    }
  }

  static Snapshot read(Context host,EnvironmentSpec.Identity identity){
    return read(host,identity,ProfileChatPrefs.read(host,identity.slot));
  }

  // Chromium state stays on the main thread. The polling worker owns the storage snapshot.
  static Snapshot read(Context host,EnvironmentSpec.Identity identity,ProfileChatPrefs configuredPrefs){
    Snapshot value=new Snapshot();
    value.provider=clean(BrowserActivity.providerVersion());
    Context context=Profiles.context(host,identity.slot);
    value.connection=configuredRoute(configuredPrefs);

    ChromiumRuntime runtime=ChromiumRuntime.owner(identity.slot);
    if(runtime==null||runtime.closed||!(runtime.activity instanceof BrowserActivity)){
      if(identity.slot>0&&!CefriumSetupProvider.isMainProcess(host)){
        android.os.Bundle remote=ChromiumRuntime.querySlotStatus(host,identity.slot);
        if(remote!=null&&remote.getBoolean("open")
            &&identity.environmentId.equals(remote.getString("environmentId",""))
            &&identity.generation==remote.getInt("generation",-1)){
          value.fingerprintConfigured=remote.getBoolean("fingerprintReady");
          if(value.fingerprintConfigured)
            value.browser=(remote.getBoolean("desktop")?"电脑版 ("+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px)":"手机版")+" · 独立 Chromium";
          String remoteAgent=clean(remote.getString("userAgent",""));
          if(!remoteAgent.isEmpty())value.agent=remoteAgent;
          String remoteStatus=clean(remote.getString("status",""));
          if(!remoteStatus.isEmpty())value.connection=remoteStatus;
          value.connected=remote.getBoolean("connected");
          String remoteIp=clean(remote.getString("exitIp",""));
          long remoteAt=remote.getLong("verifiedAt",0L);
          if(value.connected&&!remoteIp.isEmpty()&&remoteAt>0){
            value.ipLabel=remote.getBoolean("entryOnly",false)?"出口 IP":"固定出口 IP";value.ip=remoteIp;
            value.verified=!remote.getBoolean("degraded");
            value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
            value.ipTime=time(remoteAt);
            value.region=clean(remote.getString("exitRegion",""));
            value.regionCode=clean(remote.getString("exitCountryCode",""));
          }
        }
      }
      if(!value.connected&&"internal".equals(configuredPrefs.networkMode)&&identity.slot==Profiles.processSlot()){
        populateLocalInternal(context,value,NativeNetwork.peek());
      }else if(value.connected&&value.region.isEmpty()&&!value.ip.isEmpty()){
        NativeNetwork localNet=identity.slot==Profiles.processSlot()?NativeNetwork.peek():null;
        populateRegion(context,value,value.ip,localNet==null?null:localNet.settings);
      }
      return value;
    }
    BrowserActivity browser=(BrowserActivity)runtime.activity;
    if(browser.destroyed||!identity.equals(browser.openedEnvironment))return value;

    BrowserFingerprintController fp=browser.fp;
    ChromiumFingerprintSpec spec=fp==null?null:fp.spec;
    value.fingerprintConfigured=fp!=null&&spec!=null&&fp.stateReady&&fp.state!=null
        &&identity.equals(fp.state.identity);
    if(value.fingerprintConfigured)
      value.browser=(spec.desktop()?"电脑版 ("+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px)":"手机版")+" · 独立 Chromium";
    if(browser.selected!=null&&browser.selected.fingerprintReady){
      String actualAgent=clean(browser.activeUserAgent());
      if(!actualAgent.isEmpty())value.agent=actualAgent;
    }

    value.connection=clean(runtime.status());
    ChromiumRuntime.Route route=runtime.route;
    if(route==null||!identity.equals(route.identity)||!runtime.policy.current(route.ticket)){
      if("internal".equals(configuredPrefs.networkMode)&&identity.slot==Profiles.processSlot()){
        populateLocalInternal(context,value,NativeNetwork.peek());
      }
      return value;
    }
    try{value.connected=route.evidenceCurrent();}
    catch(RuntimeException unavailable){value.connection="线路状态待核实";}
    if(!value.connected)return value;
    if(route.receipt==null){
      if(route.remoteInternal!=null){
        String remoteIp=clean(route.remoteInternal.exitIp);
        if(!remoteIp.isEmpty()&&route.remoteInternal.verifiedAt>0){
          value.ipLabel=route.remoteInternal.entryOnly?"出口 IP":"固定出口 IP";value.ip=remoteIp;
          value.verified=!route.remoteInternal.degraded;
          value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
          value.ipTime=time(route.remoteInternal.verifiedAt);
          value.region=clean(route.remoteInternal.exitRegion);
          value.regionCode=clean(route.remoteInternal.exitCountryCode);
        }
      }
      return value;
    }

    NativeNetwork network=runtime.network;
    String address=network.exitIp;
    long verifiedAt=network.lastVerified;
    if(runtime.route!=route||!runtime.internalCurrent(route.receipt)){
      value.connected=false;
      value.connection="线路状态待核实";
      return value;
    }
    boolean entryOnly=NativeNetwork.entryOnlyExit(network.settings);
    value.ipLabel=entryOnly?"出口 IP":"固定出口 IP";
    if(address.isEmpty()||verifiedAt<=0)return value;
    value.ip=clean(address);
    value.verified=network.connectionAdmission()==NetworkHealthPolicy.Admission.VERIFIED;
    value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
    String source=Uri.parse(network.exitCheckUrl()).getHost();
    value.ipSource=(entryOnly?"入口出口核验 · ":"固定出口核验 · ")+(source==null?"来源未记录":clean(source));
    value.ipTime=time(verifiedAt);
    populateRegion(context,value,address,network.settings,network.currentEntry);
    return value;
  }

  private static String configuredRoute(ProfileChatPrefs prefs){
    try{
      if(!prefs.networkConfigured)return "尚未配置网络";
      String mode=prefs.networkMode;
      String proxy=prefs.proxy;
      boolean requireVpn=prefs.requireExternalVpn;
      if("internal".equals(mode))return "内置网络（已配置，线路尚未核验）";
      if(!"external".equals(mode)||!proxy.isEmpty()&&!ChromiumRuntime.validProxy(proxy))return "网络配置无效";
      if(!proxy.isEmpty())return "应用专用代理（已配置，线路尚未核验）";
      return (requireVpn?"手机 VPN":"手机网络")+"（已配置，线路尚未核验）";
    }catch(RuntimeException unavailable){return "网络配置无法读取";}
  }

  static String text(Snapshot value){
    StringBuilder out=new StringBuilder(value.ipLabel+"："+value.ipValue);
    if(!value.ip.isEmpty())out.append("\n来源：").append(value.ipSource).append("\n核验时间：").append(value.ipTime);
    out.append("\n出口地区：").append(value.region.isEmpty()?"未取得":"上次 IP 定位 "+value.region);
    if(!value.region.isEmpty())out.append("\n地区来源：").append(value.regionSource).append("\n地区观测时间：").append(value.regionTime);
    return out.append("\n\n内置 Chromium 引擎：").append(value.provider)
      .append("\n浏览器模板：").append(value.browser).append("\n请求语言：").append(value.language)
      .append("\n网页时区：").append(value.zone).append("\n请求 User Agent：").append(value.agent)
      .append("\n\n连接状态：").append(value.connection).toString();
  }
}
