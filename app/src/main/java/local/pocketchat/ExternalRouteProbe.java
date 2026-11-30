package local.pocketchat;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URI;
import java.net.URL;
import java.util.Map;

final class ExternalRouteProbe {
  private static final int TIMEOUT_MS=3500;

  static final class Unavailable extends IOException {
    Unavailable(String message){super(message);}
  }

  static final class Reading {
    final int delayMs;final boolean tcpOnly;final String label;
    Reading(int delayMs,boolean tcpOnly,String label){this.delayMs=delayMs;this.tcpOnly=tcpOnly;this.label=label;}
  }

  static String measure(Context context,EnvironmentSpec.Identity identity)throws Exception {
    return measureReading(context,identity).label;
  }

  static Reading measureReading(Context context,EnvironmentSpec.Identity identity)throws Exception {
    ProfileChatPrefs prefs=ProfileChatPrefs.read(context,identity.slot);
    String proxyText=prefs.proxy;
    boolean requiresVpn=BrowserNetworkGuard.needsVpn(false,proxyText,prefs.requireExternalVpn);
    if(!"external".equals(prefs.networkMode)||!prefs.networkConfigured
        ||proxyText.isEmpty()&&!requiresVpn&&!prefs.hasProxy){
      throw new Unavailable("请先在环境网络中确认此窗口的网络方式");
    }
    if(!proxyText.isEmpty()&&!ChromiumRuntime.validProxy(proxyText))throw new Unavailable("代理地址无效");
    URI proxy=proxyText.isEmpty()?null:new URI(proxyText);
    ConnectivityManager connectivity=context.getSystemService(ConnectivityManager.class);
    Network network=connectivity==null?null:connectivity.getActiveNetwork();
    NetworkCapabilities capabilities=network==null?null:connectivity.getNetworkCapabilities(network);
    if(capabilities==null||!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)){
      throw new Unavailable("当前没有可用网络");
    }
    checkCurrent(context,identity,prefs,connectivity,network,requiresVpn);
    boolean tcpOnly=proxy!=null&&!"http".equals(proxy.getScheme());
    long start=SystemClock.elapsedRealtime();
    if(tcpOnly){
      // HTTPS and SOCKS proxy tunnelling is provided by the browser engine. Report only
      // the measured reachability of the configured proxy endpoint here.
      try(Socket socket=network.getSocketFactory().createSocket()){
        socket.connect(new InetSocketAddress(network.getByName(proxy.getHost()),proxy.getPort()),TIMEOUT_MS);
      }
    }else{
      Proxy selected=proxy==null?Proxy.NO_PROXY:new Proxy(Proxy.Type.HTTP,
          InetSocketAddress.createUnresolved(proxy.getHost(),proxy.getPort()));
      HttpURLConnection connection=(HttpURLConnection)network.openConnection(new URL(NativeNetwork.PROBE),selected);
      try{
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setUseCaches(false);
        int code=connection.getResponseCode();
        if(code!=204)throw new Unavailable("测速服务未返回预期响应（HTTP "+code+"）");
      }finally{connection.disconnect();}
    }
    int elapsed=(int)Math.max(1,SystemClock.elapsedRealtime()-start);
    checkCurrent(context,identity,prefs,connectivity,network,requiresVpn);
    return new Reading(elapsed,tcpOnly,(tcpOnly?"代理服务器 TCP 连接耗时 ":"当前线路响应 ")+elapsed+" ms");
  }

  private static void checkCurrent(Context context,EnvironmentSpec.Identity identity,ProfileChatPrefs baseline,
      ConnectivityManager connectivity,Network network,boolean requiresVpn)throws Exception{
    EnvironmentSpecRuntime.requireIdentity(context,identity);
    ProfileChatPrefs current=ProfileChatPrefs.read(context,identity.slot);
    if(!java.util.Objects.equals(baseline.networkMode,current.networkMode)
        ||baseline.networkConfigured!=current.networkConfigured
        ||!java.util.Objects.equals(baseline.proxy,current.proxy)
        ||baseline.requireExternalVpn!=current.requireExternalVpn){
      throw new Unavailable("测速期间网络设置已改变，请重新测速");
    }
    if(!network.equals(connectivity.getActiveNetwork()))throw new Unavailable("系统网络已切换，请重新测速");
    if(requiresVpn&&!BrowserNetworkGuard.vpnDefaultRouteIssue(context).isEmpty()){
      throw new Unavailable("VPN 路由覆盖尚未确认，未使用其他线路测速");
    }
  }
}
