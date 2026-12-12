package local.pocketchat;

import android.content.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Route-scoped DoH measurements and cross-process per-environment DNS protection preferences. */
final class NetworkDns {
  static final String[] SERVERS={
      DnsProtectionPolicy.DOH_CLOUDFLARE,
      DnsProtectionPolicy.DOH_GOOGLE,
      DnsProtectionPolicy.DOH_QUAD9,
      "https://dns.alidns.com/dns-query"
  };
  static final long TTL=86400000L;

  static final class UserPolicy {
    final String mode;
    final String customDoh;
    final boolean forceRemote;
    UserPolicy(String mode,String customDoh,boolean forceRemote){
      this.mode=DnsProtectionPolicy.normalizeMode(mode);
      this.customDoh=DnsProtectionPolicy.sanitizeDohUrl(customDoh);
      this.forceRemote=forceRemote;
    }
  }

  private static File policyFile(Context c,int slot){
    int safeSlot=Math.max(0,Math.min(Profiles.MAX-1,slot));
    return new File(Profiles.global(c).getNoBackupFilesDir(),"env-dns-policy-"+safeSlot+".json");
  }

  static UserPolicy loadPolicy(Context c,int slot){
    if(c==null)return new UserPolicy(DnsProtectionPolicy.MODE_AUTO,"",true);
    try{
      File f=policyFile(c,slot);
      if(f.isFile()&&f.length()>0&&f.length()<8192){
        byte[] raw;
        try(FileInputStream in=new FileInputStream(f)){raw=J.read(in,8192);}
        JSONObject o=J.parse(new String(raw,StandardCharsets.UTF_8));
        return new UserPolicy(
            o.optString("mode",DnsProtectionPolicy.MODE_AUTO),
            o.optString("customDoh",""),
            o.optBoolean("forceRemote",true));
      }
    }catch(Exception ignored){}
    return new UserPolicy(DnsProtectionPolicy.MODE_AUTO,"",true);
  }

  static boolean savePolicy(Context c,int slot,String mode,String customDoh,boolean forceRemote){
    if(c==null)return false;
    try{
      File f=policyFile(c,slot);
      File parent=f.getParentFile();
      if(parent!=null)parent.mkdirs();
      File tmp=new File(parent,f.getName()+".tmp");
      JSONObject o=J.obj(
          "mode",DnsProtectionPolicy.normalizeMode(mode),
          "customDoh",DnsProtectionPolicy.sanitizeDohUrl(customDoh),
          "forceRemote",forceRemote);
      byte[] bytes=o.toString().getBytes(StandardCharsets.UTF_8);
      try(FileOutputStream out=new FileOutputStream(tmp)){
        out.write(bytes);
        out.getFD().sync();
      }
      if(!tmp.renameTo(f)){
        try(FileOutputStream out=new FileOutputStream(f)){
          out.write(bytes);
          out.getFD().sync();
        }
        tmp.delete();
      }
      return true;
    }catch(Exception ignored){
      return false;
    }
  }

  /** Measures real RFC-8484 DoH round-trip latency in ms through an explicit Proxy (or DIRECT when permitted). */
  static int measureDohUrl(String dohUrl,Proxy proxy){
    return measureDohUrl(dohUrl,proxy,null,proxy==null||proxy==Proxy.NO_PROXY);
  }

  /** Fail-closed RFC-8484 DoH latency probe bound strictly to the environment's proxy or VPN network. */
  static int measureDohUrl(String dohUrl,Proxy proxy,android.net.Network vpnNet,boolean allowDirect){
    String safe=DnsProtectionPolicy.sanitizeDohUrl(dohUrl);
    if(safe.isEmpty())return -1;
    boolean hasProxy=proxy!=null&&proxy!=Proxy.NO_PROXY;
    if(!hasProxy&&vpnNet==null&&!allowDirect)return -1;
    HttpURLConnection c=null;
    try{
      URL u=new URL(safe+"?dns="+Base64.getUrlEncoder().withoutPadding().encodeToString(query()));
      URLConnection raw=hasProxy
          ?(vpnNet!=null?vpnNet.openConnection(u,proxy):u.openConnection(proxy))
          :(vpnNet!=null?vpnNet.openConnection(u):u.openConnection(Proxy.NO_PROXY));
      if(!(raw instanceof HttpURLConnection))return -1;
      c=(HttpURLConnection)raw;
      c.setConnectTimeout(4000);
      c.setReadTimeout(4000);
      c.setUseCaches(false);
      c.setInstanceFollowRedirects(false);
      c.setRequestProperty("Accept","application/dns-message");
      long began=android.os.SystemClock.elapsedRealtime();
      if(c.getResponseCode()!=200)return -1;
      byte[] answer;
      try(InputStream in=c.getInputStream()){answer=J.read(in,4096);}
      if(!valid(answer))return -1;
      return (int)Math.max(1L,android.os.SystemClock.elapsedRealtime()-began);
    }catch(Exception ignored){
      return -1;
    }finally{
      if(c!=null)try{c.disconnect();}catch(RuntimeException ignored){}
    }
  }
  final SharedPreferences prefs;JSONObject samples;String scope,selected;
  NetworkDns(Context c){prefs=c.getSharedPreferences("network-dns",0);scope=prefs.getString("scope","");selected=prefs.getString("selected",SERVERS[0]);samples=J.parse(prefs.getString("samples","{}"));}
  synchronized void configure(String value){if(value.equals(scope))return;scope=value;selected=SERVERS[0];samples=new JSONObject();save();}
  synchronized String next(long now){for(String server:SERVERS){JSONObject s=samples.optJSONObject(server);if(s==null||now-s.optLong("at")>=TTL||now<s.optLong("at")-60000)return server;}return "";}
  synchronized void record(String server,int delay,long now){if(!Arrays.asList(SERVERS).contains(server))return;NetworkCatalog.put(samples,server,J.obj("ms",delay,"at",now));if(next(now).isEmpty()){String best="";int time=Integer.MAX_VALUE;for(String name:SERVERS){JSONObject s=samples.optJSONObject(name);int d=s.optInt("ms",-1);if(d>0&&d<time){best=name;time=d;}}if(!best.isEmpty())selected=best;}save();}
  synchronized String primary(long now){JSONObject s=samples.optJSONObject(selected);return s!=null&&s.optInt("ms")>0&&now-s.optLong("at")<TTL&&now>=s.optLong("at")-60000?selected:SERVERS[0];}
  synchronized String backup(long now){for(String server:SERVERS)if(!server.equals(primary(now)))return server;return SERVERS[1];}
  void save(){prefs.edit().putString("scope",scope).putString("selected",selected).putString("samples",samples.toString()).apply();}
  static byte[] query(){try{ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);out.writeShort(0x5043);out.writeShort(0x0100);out.writeShort(1);out.writeShort(0);out.writeShort(0);out.writeShort(0);for(String label:new String[]{"chatgpt","com"}){byte[] raw=label.getBytes(StandardCharsets.US_ASCII);out.writeByte(raw.length);out.write(raw);}out.writeByte(0);out.writeShort(1);out.writeShort(1);return bytes.toByteArray();}catch(IOException impossible){throw new IllegalStateException(impossible);}}
  static boolean valid(byte[] response){byte[] q=query();if(response.length<q.length+12||response[0]!=q[0]||response[1]!=q[1]||(response[2]&0x80)==0||(response[3]&0x0f)!=0||(response[2]&2)!=0||response[4]!=0||response[5]!=1||((response[6]&255)<<8|(response[7]&255))==0)return false;for(int i=12;i<q.length;i++)if(response[i]!=q[i])return false;
    int pos=q.length,count=((response[6]&255)<<8)|(response[7]&255);
    for(int record=0;record<Math.min(count,64);record++){
      while(pos<response.length){int length=response[pos++]&255;if(length==0)break;if((length&0xc0)==0xc0){if(pos>=response.length)return false;int pointer=((length&63)<<8)|(response[pos++]&255);if(pointer>=response.length)return false;break;}if(length>63||pos+length>=response.length)return false;pos+=length;}
      if(pos+10>response.length)return false;int type=((response[pos]&255)<<8)|(response[pos+1]&255),cls=((response[pos+2]&255)<<8)|(response[pos+3]&255),length=((response[pos+8]&255)<<8)|(response[pos+9]&255);pos+=10;if(pos+length>response.length)return false;if(type==1&&cls==1&&length==4)return true;pos+=length;
    }return false;}
  static int measure(NativeNetwork n,String server)throws Exception{
    n.maintenanceCheck();String epoch=n.token;
    String target=server+"?dns="+Base64.getUrlEncoder().withoutPadding().encodeToString(query());
    HttpURLConnection c=n.openProbeConnection(target,n.proxyPort);n.track(c);boolean reusable=false;
    try{c.setConnectTimeout(2000);c.setReadTimeout(2000);c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setRequestProperty("Accept","application/dns-message");long began=android.os.SystemClock.elapsedRealtime();if(c.getResponseCode()!=200)return -1;byte[] answer;try(InputStream in=c.getInputStream()){answer=J.read(in,4096);}reusable=true;n.maintenanceCheck();if(!epoch.equals(n.token)||!valid(answer))return -1;return (int)Math.max(1,android.os.SystemClock.elapsedRealtime()-began);}finally{n.untrack(c);if(!reusable)c.disconnect();}
  }
}
