package local.pocketchat;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.pm.PackageManager;
import android.os.Bundle;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumPermission;
import com.cefrium.CefriumPermissionRequest;
import java.net.URI;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One-time current-site permission grants for embedded Chromium, bound to each document lifetime. */
final class BrowserPermissions {
  static final int FIRST_REQUEST=0x3000,LAST_REQUEST=0x4fff;
  static final AtomicInteger NEXT_REQUEST=new AtomicInteger(FIRST_REQUEST);
  final Activity activity;final Supplier<CefriumBrowser> active;final Consumer<String> status;
  final WeakHashMap<CefriumBrowser,Long> generations=new WeakHashMap<>();
  boolean foreground,closed;Pending pending;

  static final class Pending {
    final CefriumBrowser source;final String url,origin;final long generation;
    final CefriumPermissionRequest request;final List<CefriumPermission> grantedTypes;final String[] permissions;
    ReferenceUi.Modal dialog;int requestCode=-1;String[] runtimePermissions;boolean awaitingRuntime,resultReady,granted,finished;
    Pending(CefriumBrowser source,String url,String origin,long generation,CefriumPermissionRequest request,List<CefriumPermission> grantedTypes,String[] permissions){
      this.source=source;this.url=url;this.origin=origin;this.generation=generation;this.request=request;this.grantedTypes=grantedTypes;this.permissions=permissions;
    }
  }

  final Application.ActivityLifecycleCallbacks lifecycle=new Application.ActivityLifecycleCallbacks(){
    public void onActivityResumed(Activity owner){if(owner==activity)resume();}
    public void onActivityPaused(Activity owner){if(owner==activity){foreground=false;Pending value=pending;if(value!=null&&!value.awaitingRuntime)finish(value,false);}}
    public void onActivityStopped(Activity owner){if(owner==activity)stopped();}
    public void onActivityDestroyed(Activity owner){if(owner==activity)close();}
    public void onActivityCreated(Activity owner,Bundle state){}
    public void onActivityStarted(Activity owner){}
    public void onActivitySaveInstanceState(Activity owner,Bundle state){}
  };

  BrowserPermissions(Activity activity,Supplier<CefriumBrowser> active,Consumer<String> status){
    this.activity=activity;this.active=active;this.status=status;foreground=activity.hasWindowFocus();
    activity.getApplication().registerActivityLifecycleCallbacks(lifecycle);
  }

  void resume(){if(closed)return;foreground=true;Pending value=pending;if(value!=null&&value.resultReady)finish(value,value.granted&&current(value,true));}
  void stopped(){foreground=false;Pending value=pending;if(value!=null)finish(value,false);}

  void request(CefriumBrowser source,CefriumPermissionRequest request){
    if(request==null)return;
    List<CefriumPermission> supported=supported(request.getPermissions());
    if(supported.isEmpty()){deny(request);message("此网页请求的权限暂不支持");return;}
    String requested=request.getOrigin()==null?"":request.getOrigin();
    Pending value=prepare(source,requested,request,supported,androidPermissions(supported));
    if(value==null){deny(request);return;}
    show(value);
  }

  void cancel(CefriumPermissionRequest request){
    Pending value=pending;
    if(value!=null&&value.request==request)finish(value,false);
  }

  Pending prepare(CefriumBrowser source,String requested,CefriumPermissionRequest request,List<CefriumPermission> types,String[] permissions){
    if(closed||!foreground||activity.isFinishing()||activity.isDestroyed()||source==null||source.isClosed()||active.get()!=source)return null;
    String url=safeUrl(source),origin=origin(url);
    if(origin.isEmpty()||!origin.equals(origin(requested))){message("网页权限仅向当前 HTTPS 站点开放");return null;}
    long documentGeneration=generation(source);
    Pending previous=pending;if(previous!=null)finish(previous,false);
    if(pending!=null||closed||!foreground||activity.isFinishing()||activity.isDestroyed()
        ||active.get()!=source||generation(source)!=documentGeneration||!Objects.equals(url,safeUrl(source)))return null;
    Pending value=new Pending(source,url,origin,documentGeneration,request,types,permissions);
    pending=value;
    return value;
  }

  void show(Pending value){
    String names=String.join("、",labels(value.grantedTypes));
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(activity,"允许此网站使用"+names+"？").hideClose();
    dialog.body.addView(ReferenceUi.modalInfo(activity,"lock",value.origin,
        "仅处理当前网页发起的这次请求。网页切换前尚未完成的授权会取消，不保存此网站的长期允许记录。"),
        new android.widget.LinearLayout.LayoutParams(-1,-2));
    dialog.buttons("拒绝",()->finish(value,false),"此次允许",()->allow(value));
    value.dialog=dialog;
    dialog.setOnCancelListener(d->finish(value,false));
    dialog.setOnDismissListener(d->{if(pending==value&&!value.finished&&!value.awaitingRuntime)finish(value,false);});
    try{dialog.show();}catch(RuntimeException unavailable){finish(value,false);}
  }

  void allow(Pending value){
    if(!current(value,true)){finish(value,false);return;}
    ArrayList<String> missing=new ArrayList<>();
    for(String permission:value.permissions)
      if(activity.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)missing.add(permission);
    if(missing.isEmpty()){finish(value,true);return;}
    int code=BrowserStabilityPolicy.nextRequestCode(NEXT_REQUEST.getAndIncrement(),FIRST_REQUEST,LAST_REQUEST);
    value.awaitingRuntime=true;value.requestCode=code;value.runtimePermissions=missing.toArray(new String[0]);
    ReferenceUi.Modal dialog=value.dialog;value.dialog=null;
    if(dialog!=null)try{dialog.dismiss();}catch(RuntimeException ignored){}
    try{activity.requestPermissions(value.runtimePermissions.clone(),code);}
    catch(RuntimeException unavailable){message("系统权限窗口无法打开，请在系统设置中检查权限");finish(value,false);}
  }

  boolean result(int requestCode,String[] permissions,int[] results){
    if(requestCode<FIRST_REQUEST||requestCode>LAST_REQUEST)return false;
    Pending value=pending;if(value==null||value.requestCode!=requestCode||!value.awaitingRuntime)return true;
    boolean granted=permissions!=null&&results!=null&&permissions.length==results.length&&permissions.length>0&&permissions.length==value.runtimePermissions.length;
    HashSet<String> seen=new HashSet<>();
    if(granted)for(int i=0;i<permissions.length;i++)
      if(!seen.add(permissions[i])||!Arrays.asList(value.runtimePermissions).contains(permissions[i])||results[i]!=PackageManager.PERMISSION_GRANTED)granted=false;
    for(String permission:value.permissions)
      if(activity.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)granted=false;
    value.resultReady=true;value.granted=granted;
    if(!current(value,false)||!granted){if(!granted)message("系统权限未允许，网页请求已拒绝");finish(value,false);}
    else if(foreground)finish(value,true);
    return true;
  }

  void onNavigation(CefriumBrowser source){
    if(source==null)return;
    generations.put(source,generation(source)+1);
    Pending value=pending;if(value!=null&&value.source==source)finish(value,false);
  }

  long generation(CefriumBrowser source){Long value=generations.get(source);return value==null?0:value;}

  boolean current(Pending value,boolean requireForeground){
    return !closed&&!value.finished&&pending==value&&(!requireForeground||foreground)&&!activity.isFinishing()&&!activity.isDestroyed()
      &&active.get()==value.source&&!value.source.isClosed()&&generation(value.source)==value.generation
      &&Objects.equals(value.url,safeUrl(value.source))&&value.origin.equals(origin(safeUrl(value.source)));
  }

  void finish(Pending value,boolean grant){
    if(value.finished)return;
    boolean permitted=grant&&current(value,true);
    value.finished=true;if(pending==value)pending=null;
    ReferenceUi.Modal dialog=value.dialog;value.dialog=null;
    if(dialog!=null)try{dialog.dismiss();}catch(RuntimeException ignored){}
    try{if(permitted)value.request.grant();else value.request.deny();}catch(RuntimeException ignored){}
  }

  void close(){
    if(closed)return;closed=true;foreground=false;
    Pending value=pending;if(value!=null)finish(value,false);
    generations.clear();activity.getApplication().unregisterActivityLifecycleCallbacks(lifecycle);
  }

  void message(String text){if(!closed)status.accept(text);}
  static void deny(CefriumPermissionRequest request){try{request.deny();}catch(RuntimeException ignored){}}
  private static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}

  static String origin(String address){
    if(!BrowserAddressPolicy.allowed(address))return "";
    try{URI uri=new URI(BrowserAddressPolicy.normalizeInput(address));if(!"https".equals(uri.getScheme()))return "";return "https://"+uri.getRawAuthority().toLowerCase(Locale.ROOT).replaceFirst(":443$","");}
    catch(Exception invalid){return "";}
  }

  static List<CefriumPermission> supported(Set<CefriumPermission> requested){
    ArrayList<CefriumPermission> out=new ArrayList<>();
    if(requested!=null)for(CefriumPermission perm:requested){
      if(perm==CefriumPermission.CAMERA||perm==CefriumPermission.MICROPHONE||perm==CefriumPermission.GEOLOCATION)out.add(perm);
    }
    return out;
  }

  static String[] androidPermissions(List<CefriumPermission> types){
    LinkedHashSet<String> out=new LinkedHashSet<>();
    for(CefriumPermission perm:types){
      if(perm==CefriumPermission.CAMERA)out.add(Manifest.permission.CAMERA);
      else if(perm==CefriumPermission.MICROPHONE)out.add(Manifest.permission.RECORD_AUDIO);
      else if(perm==CefriumPermission.GEOLOCATION)out.add(Manifest.permission.ACCESS_COARSE_LOCATION);
    }
    return out.toArray(new String[0]);
  }

  static List<String> labels(List<CefriumPermission> types){
    ArrayList<String> out=new ArrayList<>();
    for(CefriumPermission perm:types){
      if(perm==CefriumPermission.CAMERA)out.add("摄像头");
      else if(perm==CefriumPermission.MICROPHONE)out.add("麦克风");
      else if(perm==CefriumPermission.GEOLOCATION)out.add("大致位置");
    }
    return out;
  }
}
