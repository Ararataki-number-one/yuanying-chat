package local.pocketchat;

import android.app.Application;
import android.content.*;
import android.os.Build;
import org.json.*;

final class Profiles {
  static final int MAX=8;
  static int processSlot(){if(Build.VERSION.SDK_INT<28)return 0;String process=Application.getProcessName();if(process!=null)for(int id=1;id<MAX;id++)if(process.endsWith(":profile"+id))return id;return 0;}
  static int slot(Context c){Context app=c instanceof ProfileContext?c:c.getApplicationContext();return app instanceof ProfileContext?((ProfileContext)app).slot:processSlot();}
  static Context global(Context c){Context app=c.getApplicationContext();while(app instanceof ProfileContext)app=((ProfileContext)app).getBaseContext();return app;}
  static Context context(Context c,int id){Context root=global(c);return root instanceof PocketApplication?((PocketApplication)root).profile(id):new ProfileContext(root,id);}
  static Class<?> activity(int id){return new Class<?>[]{MainActivity.class,ProfileActivity1.class,ProfileActivity2.class,ProfileActivity3.class,ProfileActivity4.class,ProfileActivity5.class,ProfileActivity6.class,ProfileActivity7.class}[id];}
  static int notification(Context c,int original){return original+slot(c)*100;}
  static String display(Context c,int id){return ProfileCatalog.get(c).name(id);}
  static void rename(Context c,int id,String name){String trimmed=name.trim();if(!trimmed.isEmpty()&&trimmed.length()<=24){ProfileCatalog.get(c).rename(id,trimmed);global(c).getSharedPreferences("browser-environment-names",0).edit().putString("name"+id,trimmed).apply();}}
  static void prepare(Context c,int target,boolean copyNetwork)throws Exception{
    prepare(c,target,-1,copyNetwork,null,null,()->null);
  }
  static EnvironmentSpec.Identity create(Context c,int target,int generation,EnvironmentSpec.Identity networkSource,
      String title,String group,boolean desktop,boolean makeDefault)throws Exception{
    return create(c,target,generation,networkSource,title,group,desktop,makeDefault,BrowserPreferences.DEFAULT_URL);
  }
  static EnvironmentSpec.Identity create(Context c,int target,int generation,EnvironmentSpec.Identity networkSource,
      String title,String group,boolean desktop,boolean makeDefault,String homeUrl)throws Exception{
    if(generation<0)throw new java.io.IOException("目标槽位已变化，请重新选择");
    String normalizedHome=BrowserPreferences.normalizeHome(homeUrl);
    ProfileCatalog catalog=ProfileCatalog.get(c);
    return prepare(c,target,generation,networkSource!=null,networkSource,normalizedHome,()->{
      catalog.writeNewPresentation(target,title,group,"",desktop,makeDefault);
      return catalog.identity(target);
    });
  }
  private static <T>T prepare(Context c,int target,int generation,boolean copyNetwork,
      EnvironmentSpec.Identity networkSource,String homeUrl,ProfileCatalog.IdentityAction<T> stagePresentation)throws Exception{
    EnvironmentResetActivity.verifyRoots(c,target);
    Context dest=context(c,target);
    ProfileCatalog catalog=ProfileCatalog.get(c);
    JSONObject row=catalog.item(target);
    if(row.optBoolean("deleting")||row.optBoolean("resetting"))throw new java.io.IOException("这个环境正在维护，请稍候");
    if(generation<0&&row.optBoolean("created"))return null;
    if(networkSource!=null)EnvironmentSpecRuntime.requireIdentity(c,networkSource);
    NetworkCopy copy=copyNetwork?captureNetwork(c):null;
    return catalog.createNew(target,generation,()->{
      // The source snapshot lease is released. The catalog writer now prevents
      // reuse of the source slot while the captured settings are published.
      if(networkSource!=null)EnvironmentSpecRuntime.requireIdentity(c,networkSource);
      FileCheck.requireUnusedBrowser(dest);
      T result=stagePresentation.run();
      SharedPreferences prefs=dest.getSharedPreferences("chat",0);
      SecretStore vault=new SecretStore(dest);
      clearConfiguration(vault);
      SharedPreferences.Editor edit=EnvironmentEngine.stageNew(prefs.edit().clear()).putBoolean("environmentInitialized",true).putBoolean("pageMode",true);
      if(homeUrl!=null&&!homeUrl.isEmpty())edit.putString(BrowserPreferences.KEY_HOME,homeUrl);
      if(copy!=null){
        for(java.util.Map.Entry<String,byte[]> record:copy.records.entrySet())vault.put(record.getKey(),record.getValue());
        edit.putString("networkMode",copy.mode).putString("proxy",copy.proxy).putBoolean("requireExternalVpn",copy.requireVpn)
          .putBoolean("networkConfigured",copy.configured).putString("lastGoodEntry",copy.entry);
      }
      if(!edit.commit())throw new java.io.IOException("新环境配置无法保存");
      ProfileChatPrefs.invalidate(target);
      return result;
    });
  }
  static void clearConfiguration(SecretStore vault)throws Exception{for(String record:new String[]{"network","subscription","subscription-meta","subscription-ui","exit-subscription","exit-subscription-meta","exit-subscription-ui","exit-baseline","pending-network","network-application",EnvironmentSpecRepository.STORE,EnvironmentSpecRepository.RESET,ChromiumFingerprintStore.STORE,EnvironmentVaultStore.SLOT_KEY,"env-vault-backup",EnvironmentBundleManager.PENDING_COOKIES_SLOT,"draft-editor-cookies","draft-editor-seed"})vault.remove(record);NetworkShareSelection.clear(vault.context);try{NetworkDns.savePolicy(vault.context,slot(vault.context),DnsProtectionPolicy.MODE_AUTO,"",true);}catch(Exception ignored){}}
  static final class NetworkCopy {
    final String mode,proxy,entry;final boolean requireVpn,configured;final java.util.Map<String,byte[]> records=new java.util.LinkedHashMap<>();
    NetworkCopy(ProfileChatPrefs prefs){mode=prefs.networkMode;proxy=prefs.proxy;entry=prefs.lastGoodEntry;requireVpn=prefs.requireExternalVpn;configured=prefs.networkConfigured;}
  }
  static final class ConfigurationCopy {
    final EnvironmentSpec source;final NetworkCopy network;final JSONObject preferences,chromiumFingerprint;
    final boolean desktop,restoreTabs;final float pageZoom;
    ConfigurationCopy(EnvironmentSpec source,NetworkCopy network,JSONObject preferences,boolean desktop,JSONObject chromiumFingerprint,float pageZoom,boolean restoreTabs){
      this.source=source;this.network=network;this.preferences=preferences;this.desktop=desktop;
      this.chromiumFingerprint=chromiumFingerprint;this.pageZoom=pageZoom;this.restoreTabs=restoreTabs;
    }
  }
  /** Explicit configuration copy. The creation wizard may still borrow only a
   * network; this separate action copies the template without an implicit display override. */
  static EnvironmentSpec.Identity copyConfiguration(Context source,int target)throws Exception{
    return copyConfiguration(source,target,ProfileCatalog.get(source).identity(slot(source)));
  }
  static EnvironmentSpec.Identity copyConfiguration(Context source,int target,EnvironmentSpec.Identity confirmedSource)throws Exception{
    return copyConfiguration(source,target,-1,confirmedSource,null);
  }
  static EnvironmentSpec.Identity copyConfiguration(Context source,int target,int generation,
      EnvironmentSpec.Identity confirmedSource,String name)throws Exception{
    if(name!=null&&generation<0)throw new java.io.IOException("目标槽位已变化，请重新选择");
    if(target==slot(source))throw new java.io.IOException("请选择另一个环境槽位");
    EnvironmentResetActivity.verifyRoots(source,target);
    ConfigurationCopy copy=EnvironmentSpecRuntime.withIntent(source,()->{
      ProfileCatalog catalog=ProfileCatalog.get(source);EnvironmentSpec.Identity identity=catalog.identity(slot(source));
      if(!identity.equals(confirmedSource))throw new java.io.IOException("源环境已改变，请重新选择要复制的环境");
      EnvironmentSpecRuntime.reconcileNetwork(source,identity,"");
      if(NetworkChanges.pendingStrict(source).length()>0)throw new java.io.IOException("请先应用或取消待应用的网络设置，再复制环境配置");
      NetworkCopy network=captureNetwork(source);EnvironmentSpec spec=new EnvironmentSpecRepository(source).load();
      EnvironmentSpecRuntime.requireIdentity(source,identity);if(!spec.identity.equals(identity))throw new java.io.IOException("源环境身份已变化");
      boolean desktop=catalog.item(identity.slot).optBoolean("desktopSite");
      JSONObject fpSpec=null;
      try{fpSpec=ChromiumFingerprintStore.load(source).spec();}catch(Exception ignored){}
      if(fpSpec==null)fpSpec=J.obj("schema",1,"engine","chromium","display",desktop?"desktop":"mobile");
      return new ConfigurationCopy(spec,network,AppPrefs.values(source),desktop,fpSpec,BrowserPreferences.pageZoom(source),BrowserPreferences.restoreTabs(source));
    });
    Context dest=context(source,target);ProfileCatalog catalog=ProfileCatalog.get(source);
    int first=Math.min(slot(source),target),second=Math.max(slot(source),target);
    synchronized(EnvironmentSpecRepository.GATES[first]){synchronized(EnvironmentSpecRepository.GATES[second]){
    return catalog.createNew(target,generation,()->catalog.withIdentity(copy.source.identity,()->{
      EnvironmentSpec current=new EnvironmentSpecRepository(source).load();EnvironmentSpec.requireRevision(copy.source.desiredRevision,current.desiredRevision);
      FileCheck.requireUnusedBrowser(dest);
      if(name==null){
        catalog.browserDisplay(target,copy.desktop);
      }else{
        JSONObject metadata=catalog.item(confirmedSource.slot);
        catalog.writeNewPresentation(target,name,metadata.optString("group"),metadata.optString("notes"),copy.desktop,false);
      }
      android.content.SharedPreferences prefs=dest.getSharedPreferences("chat",0);SecretStore vault=new SecretStore(dest);
      // Only configuration records are copied/re-encrypted under the destination
      // key. A failed reservation is still uncreated, and can be retried safely.
      clearConfiguration(vault);
      for(java.util.Map.Entry<String,byte[]> record:copy.network.records.entrySet())vault.put(record.getKey(),record.getValue());
      android.content.SharedPreferences.Editor edit=prefs.edit().clear().putString("networkMode",copy.network.mode).putString("proxy",copy.network.proxy).putBoolean("requireExternalVpn",copy.network.requireVpn).putBoolean("networkConfigured",copy.network.configured).putString("lastGoodEntry",copy.network.entry).putBoolean("environmentInitialized",true).putBoolean("pageMode",true);
      for(String key:AppPrefs.KEYS)edit.putBoolean(key,copy.preferences.optBoolean(key));
      EnvironmentEngine.stageNew(edit)
        .putString(BrowserPreferences.KEY_HOME,BrowserPreferences.home(source))
        .putFloat(BrowserPreferences.KEY_PAGE_ZOOM,copy.pageZoom)
        .putBoolean(BrowserPreferences.KEY_RESTORE_TABS,copy.restoreTabs)
        .putBoolean(BrowserPreferences.KEY_AD_BLOCK_ENABLED,BrowserPreferences.adBlockEnabled(source))
        .putString(BrowserPreferences.KEY_AD_BLOCK_WHITELIST,BrowserTrackerBlocker.serializeWhitelist(BrowserPreferences.adBlockWhitelist(source)));
      if(!edit.commit())throw new java.io.IOException("环境配置未能复制");
      try{
        NetworkDns.UserPolicy srcDns=NetworkDns.loadPolicy(source,slot(source));
        NetworkDns.savePolicy(source,target,srcDns.mode,srcDns.customDoh,srcDns.forceRemote);
      }catch(Exception ignored){}
      try{
        org.json.JSONArray srcBm=new BrowserLibrary(source).list("bookmarks");
        if(srcBm!=null&&srcBm.length()>0){
          BrowserLibrary dstLib=new BrowserLibrary(dest);
          for(int bi=srcBm.length()-1;bi>=0;bi--){
            org.json.JSONObject row=srcBm.optJSONObject(bi);
            if(row!=null&&BrowserAddressPolicy.allowedResourceFast(row.optString("url"))){
              dstLib.remember("bookmarks",row.optString("url"),row.optString("title"),BrowserLibrary.limit("bookmarks"));
            }
          }
        }
      }catch(Exception ignored){}
      EnvironmentSpec.Identity next=catalog.identity(target);
      new EnvironmentSpecRepository(dest).initializeCopy(next,BrowserIdentitySpec.legacy(copy.desktop,1).json());
      ChromiumFingerprintStore.initializeCopy(dest,next,copy.chromiumFingerprint);
      return next;
    }));
    }}
  }
  static final class FileCheck {
    static void requireUnusedBrowser(Context dest)throws Exception{for(String name:new String[]{"gecko-browser","gecko-session.json","gecko-session.json.bak","gecko-session.json.new"})if(java.nio.file.Files.exists(new java.io.File(dest.getNoBackupFilesDir(),name).toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))throw new java.io.IOException("目标槽位仍有网页数据，请先完成清理");for(String name:EnvironmentBrowserData.chromiumNames(slot(dest)))if(java.nio.file.Files.exists(new java.io.File(Profiles.global(dest).getApplicationInfo().dataDir,name).toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS))throw new java.io.IOException("目标槽位仍有 Chromium 网页数据，请先完成清理");}
  }
  static NetworkCopy captureNetwork(Context c)throws Exception{
    SecretStore source=new SecretStore(c);
    return NetworkSourceSelection.withActiveSnapshot(source.context,()->{
      NetworkCopy copy=new NetworkCopy(ProfileChatPrefs.read(source.context,slot(source.context)));byte[] saved=source.get("network");JSONObject settings=saved==null?new JSONObject():EnvironmentSpecRepository.strictObject(saved);
      if("internal".equals(copy.mode)&&copy.configured&&settings.length()==0)throw new java.io.IOException("内置网络配置无法读取，原记录保留");
      if(!"internal".equals(copy.mode)||settings.length()==0)return copy;NativeNetwork.validate(settings);
      for(String role:new String[]{NetworkCatalog.ENTRY,NetworkCatalog.EXIT}){
        boolean entry=NetworkCatalog.ENTRY.equals(role);if(!entry&&!NativeNetwork.subscribedExit(settings))continue;String slot=entry?"subscription":"exit-subscription";byte[] bytes=source.get(slot),meta=source.get(slot+"-meta");JSONObject receipt=meta==null?new JSONObject():J.parse(new String(meta,java.nio.charset.StandardCharsets.UTF_8));boolean identified=!settings.optString(entry?"entrySubscriptionId":"exitSubscriptionId").isEmpty();
        if(!NativeNetwork.sourceCacheMatches(settings,role,receipt,bytes)){if(!entry||identified)throw new java.io.IOException("所选订阅缓存无法复制，请先重新保存网络");continue;}
        copy.records.put(slot,bytes);copy.records.put(slot+"-meta",meta);byte[] ui=source.get(slot+"-ui");JSONObject display=ui==null?new JSONObject():J.parse(new String(ui,java.nio.charset.StandardCharsets.UTF_8));boolean validUi=NativeNetwork.sourceCacheMatches(settings,role,display,bytes);
        if(identified){if(!validUi)throw new java.io.IOException("订阅快照正在变化，请重新保存网络后复制");NativeNetwork.validateSnapshotSelection(settings,role,display);}
        if(validUi)copy.records.put(slot+"-ui",ui);
      }
      byte[] baseline=source.get("exit-baseline");if(baseline!=null)copy.records.put("exit-baseline",baseline);copy.records.put("network",settings.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));return copy;
    });
  }
  static void open(MainActivity a,int id){if(!ProfileCatalog.get(a).available(id))return;if(id==slot(a))return;if(Build.VERSION.SDK_INT<28){a.status("独立登录环境需要 Android 9 或更新版本");return;}a.startActivity(new Intent(a,activity(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));}
}
