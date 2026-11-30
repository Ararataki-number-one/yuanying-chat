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
    String region="", regionSource="", regionTime="";
    String provider="", browser="浏览器未打开", language="独立 Chromium 默认", zone="尚未观测", agent="尚未观测";
    String connection="尚未配置网络";
    boolean connected, verified;
  }

  static String clean(String value){return value==null?"":value.replaceAll("[\\p{Cntrl}]"," ").trim();}
  private static String time(long at){return at<=0?"时间未记录":new SimpleDateFormat("MM-dd HH:mm:ss",Locale.getDefault()).format(new Date(at));}

  static Snapshot read(Context host,EnvironmentSpec.Identity identity){
    Snapshot value=new Snapshot();
    value.provider=clean(BrowserActivity.providerVersion());
    Context context=Profiles.context(host,identity.slot);
    value.connection=configuredRoute(ProfileChatPrefs.read(host,identity.slot));

    ChromiumRuntime runtime=ChromiumRuntime.owner(identity.slot);
    if(runtime==null||runtime.closed||!(runtime.activity instanceof BrowserActivity)){
      if(identity.slot>0&&!CefriumSetupProvider.isMainProcess(host)){
        android.os.Bundle remote=ChromiumRuntime.querySlotStatus(host,identity.slot);
        if(remote!=null&&remote.getBoolean("open")
            &&identity.environmentId.equals(remote.getString("environmentId",""))
            &&identity.generation==remote.getInt("generation",-1)){
          if(remote.getBoolean("fingerprintReady"))
            value.browser=(remote.getBoolean("desktop")?"电脑版 ("+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px)":"手机版")+" · 独立 Chromium";
          String remoteAgent=clean(remote.getString("userAgent",""));
          if(!remoteAgent.isEmpty())value.agent=remoteAgent;
          String remoteStatus=clean(remote.getString("status",""));
          if(!remoteStatus.isEmpty())value.connection=remoteStatus;
          value.connected=remote.getBoolean("connected");
          String remoteIp=clean(remote.getString("exitIp",""));
          long remoteAt=remote.getLong("verifiedAt",0L);
          if(value.connected&&!remoteIp.isEmpty()&&remoteAt>0){
            value.ipLabel="固定出口 IP";value.ip=remoteIp;
            value.verified=!remote.getBoolean("degraded");
            value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
            value.ipTime=time(remoteAt);
          }
        }
      }
      return value;
    }
    BrowserActivity browser=(BrowserActivity)runtime.activity;
    if(browser.destroyed||!identity.equals(browser.openedEnvironment))return value;

    ChromiumFingerprintSpec spec=browser.fingerprintSpec;
    if(spec!=null&&browser.fingerprintStateReady&&browser.fingerprintState!=null
        &&identity.equals(browser.fingerprintState.identity))
      value.browser=(spec.desktop()?"电脑版 ("+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px)":"手机版")+" · 独立 Chromium";
    if(browser.selected!=null&&browser.selected.fingerprintReady){
      String actualAgent=clean(browser.activeUserAgent());
      if(!actualAgent.isEmpty())value.agent=actualAgent;
    }

    value.connection=clean(runtime.status());
    ChromiumRuntime.Route route=runtime.route;
    if(route==null||!identity.equals(route.identity)||!runtime.policy.current(route.ticket))return value;
    try{value.connected=route.evidenceCurrent();}
    catch(RuntimeException unavailable){value.connection="线路状态待核实";}
    if(!value.connected||route.receipt==null)return value;

    NativeNetwork network=runtime.network;
    String address=network.exitIp;
    long verifiedAt=network.lastVerified;
    if(runtime.route!=route||!runtime.internalCurrent(route.receipt)){
      value.connected=false;
      value.connection="线路状态待核实";
      return value;
    }
    value.ipLabel="固定出口 IP";
    if(address.isEmpty()||verifiedAt<=0)return value;
    value.ip=clean(address);
    value.verified=network.connectionAdmission()==NetworkHealthPolicy.Admission.VERIFIED;
    value.ipValue=(value.verified?"":"上次核实 ")+value.ip;
    String source=Uri.parse(network.exitCheckUrl()).getHost();
    value.ipSource="固定出口核验 · "+(source==null?"来源未记录":clean(source));
    value.ipTime=time(verifiedAt);
    JSONObject region=NetworkRegion.read(context);
    if(address.equals(region.optString("ip"))&&System.currentTimeMillis()-region.optLong("at")<7*86400000L){
      value.region=clean(region.optString("region"));
      if(!value.region.isEmpty()){
        value.regionSource=clean(region.optString("regionSource","未记录"));
        value.regionTime=time(region.optLong("at"));
      }
    }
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
