package local.pocketchat;

import android.content.Context;
import android.net.Network;
import android.os.SystemClock;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Lookups use this environment's guarded route. Names never substitute for exit geolocation. */
final class NetworkRegion {
  /** Subscription hints enrich display labels only. Never use them as verified geolocation. */
  static String nodeLabel(String name) {
    if (name == null || name.isEmpty()) return "";
    JSONObject hint = PocketRustCore.classifyRegion(name, "");
    return NodeRegion.label(name, hint == null ? "" : hint.optString("code"));
  }

  static final ExecutorService snapshots=Executors.newSingleThreadExecutor();
  static final ExecutorService lookups=Executors.newCachedThreadPool(r->{Thread t=new Thread(r,"exit-geoip");t.setDaemon(true);t.setPriority(Thread.MIN_PRIORITY);return t;});
  static final FileSnapshotCache<JSONObject> cache=new FileSnapshotCache<>(snapshots,JSONObject::new);
  static final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
  static final java.util.Map<Context,RegionPaths[]> paths=new java.util.IdentityHashMap<>();
  static final ConcurrentHashMap<String,Long> attempted=new ConcurrentHashMap<>();
  static final long REGION_TTL=7L*86400000L;
  static final long RETRY_COOLDOWN=60000L;
  static final class RegionPaths {volatile File region,latency;boolean queued;final Object resolving=new Object();}
  static final class GeoInfo {
    final String ip,countryCode,region,city,timezone,source;
    final double latitude,longitude;
    GeoInfo(String ip,String countryCode,String region,String city,String timezone,String source){
      this(ip,countryCode,region,city,timezone,source,Double.NaN,Double.NaN);
    }
    GeoInfo(String ip,String countryCode,String region,String city,String timezone,String source,double latitude,double longitude){
      this.ip=ip;this.countryCode=countryCode;this.region=region;this.city=city;
      this.timezone=timezone==null?"":timezone;this.source=source;
      this.latitude=latitude;this.longitude=longitude;
    }
    boolean hasCoordinates(){
      return !Double.isNaN(latitude)&&!Double.isNaN(longitude)&&Math.abs(latitude)<=90.0&&Math.abs(longitude)<=180.0;
    }
  }
  static RegionPaths paths(Context c){Context root=Profiles.global(c);int slot=Profiles.slot(c);synchronized(paths){RegionPaths[] entries=paths.computeIfAbsent(root,key->new RegionPaths[Profiles.MAX]);if(entries[slot]==null)entries[slot]=new RegionPaths();return entries[slot];}}

  static void resolvePaths(Context c,RegionPaths entry){synchronized(entry.resolving){if(entry.region!=null)return;File base=Profiles.global(c).getNoBackupFilesDir();int slot=Profiles.slot(c);if(slot>0)base=new File(base,"profiles/env"+slot);entry.latency=new File(base,"route-latency.sealed");entry.region=new File(base,"exit-region.sealed");}}
  static File path(Context c,String name){RegionPaths entry=paths(c);File known="exit-region".equals(name)?entry.region:entry.latency;if(known!=null)return known;if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()){resolvePaths(c,entry);return "exit-region".equals(name)?entry.region:entry.latency;}synchronized(entry){if(!entry.queued){entry.queued=true;snapshots.execute(()->{try{resolvePaths(c,entry);}finally{synchronized(entry){entry.queued=false;}}});}}return null;}
  static JSONObject snapshot(Context c,String name){File file=path(c,name);if(file==null)return new JSONObject();SecretStore vault=new SecretStore(c);return cache.read(file,android.os.Looper.myLooper()==android.os.Looper.getMainLooper(),()->{byte[] raw=vault.get(name);return raw==null?new JSONObject():J.parse(new String(raw,StandardCharsets.UTF_8));},()->{});}
  static boolean ready(Context c,String name){RegionPaths entry=paths(c);File file="exit-region".equals(name)?entry.region:entry.latency;return file!=null&&cache.ready(file);}
  static JSONObject read(Context c){return snapshot(c,"exit-region");}
  static String region(Context c,String ip){if(ip==null||ip.isEmpty())return "";JSONObject value=read(c);return ip.equals(value.optString("ip"))&&System.currentTimeMillis()-value.optLong("at")<REGION_TTL?value.optString("region"):"";}
  static String countryCode(Context c,String ip){
    if(ip==null||ip.isEmpty())return "";
    JSONObject value=read(c);
    if(!ip.equals(value.optString("ip"))||System.currentTimeMillis()-value.optLong("at")>=REGION_TTL)return "";
    String code=value.optString("countryCode","").trim().toUpperCase(Locale.ROOT);
    if(code.length()==2&&!NetworkCountryHint.country(code).isEmpty())return code;
    return NetworkCountryHint.code(value.optString("region",""));
  }
  static String timezone(Context c,String ip){
    if(ip==null||ip.isEmpty())return "";
    JSONObject value=read(c);
    if(!ip.equals(value.optString("ip"))||System.currentTimeMillis()-value.optLong("at")>=REGION_TTL)return "";
    String tz=value.optString("timezone","").trim();
    return FingerprintEnvironmentPolicy.isValidIanaTimezone(tz)?tz:"";
  }
  static double[] coordinates(Context c,String ip){
    if(ip==null||ip.isEmpty())return null;
    JSONObject value=read(c);
    if(!ip.equals(value.optString("ip"))||System.currentTimeMillis()-value.optLong("at")>=REGION_TTL)return null;
    if(!value.has("latitude")||!value.has("longitude"))return null;
    double lat=value.optDouble("latitude",Double.NaN),lon=value.optDouble("longitude",Double.NaN);
    if(Double.isNaN(lat)||Double.isNaN(lon)||Math.abs(lat)>90.0||Math.abs(lon)>180.0)return null;
    return new double[]{lat,lon};
  }
  static String shortCountry(String code,String region){
    String iso=code==null?"":code.trim().toUpperCase(Locale.ROOT);
    if("HK".equals(iso))return "香港";
    if("TW".equals(iso))return "台湾";
    if("MO".equals(iso))return "澳门";
    if("CN".equals(iso))return "中国";
    String fromCode=iso.isEmpty()?"":NetworkCountryHint.country(iso);
    if(!fromCode.isEmpty())return fromCode;
    if(region==null)return "";
    String clean=region.trim();
    if(clean.startsWith("中国香港"))return "香港";
    if(clean.startsWith("中国台湾"))return "台湾";
    if(clean.startsWith("中国澳门"))return "澳门";
    if(clean.startsWith("中国大陆"))return "中国";
    int sep=clean.indexOf(" · ");
    return sep>0?clean.substring(0,sep).trim():clean;
  }
  static void lookupAsync(Context c,String expectedIp,Proxy proxy,Runnable onUpdated){
    if(c==null||expectedIp==null||!NativeNetwork.validExitIp(expectedIp)||proxy==null)return;
    final Context profile=Profiles.context(c,Profiles.slot(c));
    if(!countryCode(profile,expectedIp).isEmpty())return;
    final String key=Profiles.slot(profile)+"|"+expectedIp;
    long nowMono=SystemClock.elapsedRealtime();
    Long prev=attempted.get(key);
    if(prev!=null&&nowMono-prev<RETRY_COOLDOWN)return;
    if(prev==null?attempted.putIfAbsent(key,nowMono)!=null:!attempted.replace(key,prev,nowMono))return;
    lookups.execute(()->{
      try{
        GeoInfo info=fetchGeo(null,proxy,expectedIp);
        if(info==null||info.countryCode.isEmpty())return;
        JSONObject record=J.obj("ip",info.ip,"countryCode",info.countryCode,"region",info.region,"city",info.city,"timezone",info.timezone,"regionSource",info.source,"at",System.currentTimeMillis());
        if(info.hasCoordinates()){record.put("latitude",info.latitude);record.put("longitude",info.longitude);}
        new SecretStore(profile).put("exit-region",record.toString().getBytes(StandardCharsets.UTF_8));
        File file=path(profile,"exit-region");
        if(file!=null)cache.publish(file,record);
        if(onUpdated!=null)main.post(onUpdated);
      }catch(Exception ignored){}
    });
  }
  static GeoInfo lookupExternal(Network network,Proxy proxy){
    try{return fetchGeo(network,proxy,null);}catch(Exception ignored){return null;}
  }
  private static GeoInfo fetchGeo(Network network,Proxy proxy,String expectedIp){
    String[][] endpoints={{"https://ipwho.is/","ipwho.is"},{"https://api.ip.sb/geoip","api.ip.sb"}};
    for(String[] ep:endpoints){
      HttpURLConnection conn=null;
      try{
        URL url=new URL(ep[0]);
        Proxy use=proxy==null?Proxy.NO_PROXY:proxy;
        URLConnection raw=network!=null?network.openConnection(url,use):url.openConnection(use);
        if(!(raw instanceof HttpURLConnection))continue;
        conn=(HttpURLConnection)raw;
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(6000);
        conn.setInstanceFollowRedirects(false);
        conn.setUseCaches(false);
        conn.setRequestProperty("Accept","application/json");
        conn.setRequestProperty("User-Agent","PocketChat/2.2");
        if(conn.getResponseCode()!=200)continue;
        String body;
        try(InputStream in=conn.getInputStream()){body=J.text(in,16384);}
        JSONObject j=new JSONObject(body);
        if(j.has("success")&&!j.optBoolean("success",true))continue;
        String ip=j.optString("ip","").trim();
        if(!NativeNetwork.validExitIp(ip))continue;
        if(expectedIp!=null&&!expectedIp.equals(ip))continue;
        String code=j.optString("country_code","").trim().toUpperCase(Locale.ROOT);
        if(code.length()!=2)code=j.optString("countryCode","").trim().toUpperCase(Locale.ROOT);
        if(code.length()!=2)continue;
        String country=NodeRegion.country(code);
        if(country.isEmpty())country=j.optString("country","").trim();
        String city=j.optString("city","").trim();
        String tz="";
        JSONObject tzObj=j.optJSONObject("timezone");
        if(tzObj!=null)tz=tzObj.optString("id","").trim();
        if(tz.isEmpty())tz=j.optString("timezone","").trim();
        if(!FingerprintEnvironmentPolicy.isValidIanaTimezone(tz))tz="";
        if(country.isEmpty())continue;
        double lat=j.optDouble("latitude",Double.NaN);
        double lon=j.optDouble("longitude",Double.NaN);
        if(Double.isNaN(lat)||Double.isNaN(lon)||Math.abs(lat)>90.0||Math.abs(lon)>180.0){lat=Double.NaN;lon=Double.NaN;}
        return new GeoInfo(ip,code,country,city,tz,ep[1],lat,lon);
      }catch(Exception ignored){}
      finally{if(conn!=null)conn.disconnect();}
    }
    return null;
  }
}
