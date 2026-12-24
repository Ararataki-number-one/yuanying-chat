package local.pocketchat;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

/** A foreground maintenance process owns deletion after all target writers have exited. */
public final class EnvironmentDeleteActivity extends ThemedActivity {
  boolean working;int slot;TextView label;EnvironmentSpec.Identity confirmed;
  @Override public void onCreate(Bundle state){super.onCreate(state);try{slot=getIntent().getIntExtra("slot",-1);confirmed=new EnvironmentSpec.Identity(slot,getIntent().getIntExtra("confirmedGeneration",-1),getIntent().getStringExtra("confirmedEnvironmentId"));}catch(Exception invalid){finish();return;}LinearLayout root=DesignUi.screen(this);root.setBackgroundColor(ReferenceUi.canvasBg());root.addView(ReferenceUi.horologyHeader(this,"删除环境","独立维护进程 · 清理本环境数据",null,null),new LinearLayout.LayoutParams(-1,-2));LinearLayout body=DesignUi.column(this);body.setPadding(DesignUi.dp(this,16),DesignUi.dp(this,12),DesignUi.dp(this,16),DesignUi.dp(this,20));LinearLayout card=DesignUi.modalProgress(this,"正在清理环境数据…","其他环境、订阅库与已保存下载文件均保持安全。");body.addView(card,new LinearLayout.LayoutParams(-1,-2));label=ReferenceUi.prose(ReferenceUi.workspaceText(this,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.redInk(),false));label.setPadding(DesignUi.dp(this,6),DesignUi.dp(this,12),DesignUi.dp(this,6),0);label.setVisibility(android.view.View.GONE);body.addView(label,new LinearLayout.LayoutParams(-1,-2));root.addView(body,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);run();}
  void run(){
    if(working)return;
    working=true;
    new Thread(()->{
      String failure="";
      boolean expired=false,unreadable=false;
      try{remove(this,confirmed);}
      catch(Expired changed){expired=true;}
      catch(ChromiumProfileCleanup.Deferred pending){failure=pending.getMessage();}
      catch(DownloadLibrary.LegacyHistoryUnreadable damaged){unreadable=true;failure=EnvironmentResetActivity.LEGACY_DOWNLOADS_BLOCKED;}
      catch(Exception unavailable){failure="清理尚未完成，环境已暂停。请重试。";}
      String error=failure;
      boolean obsolete=expired,canRetry=!unreadable;
      runOnUiThread(()->{
        working=false;
        if(isFinishing()||isDestroyed())return;
        if(obsolete){finish();return;}
        if(error.isEmpty()){backToList(true);return;}
        label.setText(error);label.setVisibility(android.view.View.VISIBLE);
        ReferenceUi.Modal dialog=new ReferenceUi.Modal(this,"删除未完成").hideClose();
        dialog.body.addView(ReferenceUi.modalWarning(this,"info","维护尚未完成",error),new LinearLayout.LayoutParams(-1,-2));
        if(canRetry)dialog.buttons("返回列表",()->backToList(false),"重试",()->{dialog.dismiss();run();});
        else dialog.buttons("",()->{},"返回列表",()->backToList(false));
        dialog.show();
      });
    },"environment-delete").start();
  }
  void backToList(boolean reorder){
    int flags=Intent.FLAG_ACTIVITY_NEW_TASK;
    if(reorder)flags|=Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
    startActivity(new Intent(this,WindowHomeActivity.class).addFlags(flags));
    finish();
  }
  @Override public void onBackPressed(){if(!working)super.onBackPressed();}
  static final class Expired extends IOException{}
  // Compatibility for in-process fixtures; production intents carry the identity.
  static void remove(Context c,int slot)throws Exception{
    EnvironmentResetActivity.verifyRoots(c,slot);
    remove(c,ProfileCatalog.get(c).deletionIdentity(slot));
  }
  static void remove(Context c,EnvironmentSpec.Identity expected)throws Exception{
    if(expected==null)throw new Expired();
    EnvironmentResetActivity.verifyRoots(c,expected.slot);
    EnvironmentMaintenanceLease.with(Profiles.global(c).getNoBackupFilesDir(),expected.slot,()->{performRemove(c,expected.slot,expected);return null;});
  }
  static void requireCurrent(ProfileCatalog catalog,EnvironmentSpec.Identity expected)throws Expired{
    try{if(!catalog.deletionIdentity(expected.slot).equals(expected))throw new Expired();}
    catch(IOException changed){throw new Expired();}
  }
  private static void performRemove(Context c,int slot,EnvironmentSpec.Identity expected)throws Exception{
    EnvironmentResetActivity.verifyRoots(c,slot);
    ProfileCatalog catalog=ProfileCatalog.get(c);requireCurrent(catalog,expected);
    Context profile=Profiles.context(c,slot);NetworkCatalog library=new NetworkCatalog(c);library.save();
    // A subscription may be cached only in the environment being removed. Keep
    // the user-owned shared subscription library available to all remaining environments.
    for(String role:new String[]{NetworkCatalog.ENTRY,NetworkCatalog.EXIT})for(int i=0;i<library.subscriptions(role).length();i++){JSONObject sub=library.subscriptions(role).optJSONObject(i);if(sub.optInt("owner",-1)==slot&&sub.optString("cacheSlot").isEmpty()){byte[] bytes=library.cache(sub);if(bytes!=null){NetworkCatalog.RefreshToken token=library.beginRefresh(role,sub.optString("id"));JSONObject current=library.subscription(role,sub.optString("id"));if(!token.url.equals(sub.optString("url"))||token.addressRevision!=sub.optLong("addressRevision")||current.optLong("revision")!=sub.optLong("revision")+1||!current.optString("cacheSlot").isEmpty()){library.failed(token,"订阅已更新，请重试删除环境",System.currentTimeMillis());throw new IOException("订阅缓存正在变化");}library.parsed(token,sub.optJSONArray("nodes"),sub.optJSONArray("nodeDetails"),bytes,sub.optLong("updatedAt"));}}}
    Bundle stopped=c.getContentResolver().call(NetworkBridge.uri(c,slot),"stopForDelete",null,null);if(stopped==null||!stopped.getBoolean("stopped"))throw new IOException();
    String owner=c.getPackageName()+(slot==0?"":":profile"+slot),children=c.getPackageName()+":gecko_env"+slot+"_";
    ActivityManager manager=c.getSystemService(ActivityManager.class);long deadline=SystemClock.elapsedRealtime()+10000;
    do{boolean alive=false;List<ActivityManager.RunningAppProcessInfo> all=manager.getRunningAppProcesses();if(all!=null)for(ActivityManager.RunningAppProcessInfo p:all)if(p.uid==android.os.Process.myUid()&&(p.processName.equals(owner)||p.processName.startsWith(children))){if(p.pid==android.os.Process.myPid())throw new IOException();android.os.Process.killProcess(p.pid);alive=true;}if(!alive)break;if(SystemClock.elapsedRealtime()>deadline)throw new IOException();Thread.sleep(100);}while(true);
    EnvironmentResetActivity.verifyRoots(c,slot);
    requireCurrent(catalog,expected);
    DownloadLibrary.get(c).migrateBeforeRemoval(slot);
    ChromiumProfileCleanup.clearRetired(c,ChromiumProfileCleanup.previous(expected));
    NotificationManager notices=c.getSystemService(NotificationManager.class);for(int id=4101;id<=4105;id++)notices.cancel(Profiles.notification(profile,id));
    File data=new File(Profiles.global(c).getApplicationInfo().dataDir);
    String prefix=slot==0?"":"env"+slot+"_";
    if(slot>0){File files=new File(data,"files/profiles/env"+slot);File[] personal=files.listFiles();if(personal!=null)for(File f:personal)if(!f.getName().equals("saved-downloads"))erase(f);erase(new File(data,"cache/profiles/env"+slot));erase(new File(data,"no_backup/profiles/env"+slot));}
    else{
      EnvironmentBrowserData.clear(profile.getNoBackupFilesDir(),profile.getCacheDir());
      NetworkSourceSelection.withActiveSnapshot(profile,()->{
        EnvironmentBrowserData.clearNetworkShareSnapshots(profile.getNoBackupFilesDir());return null;
      });
      for(String name:new String[]{"gecko-browser.yaml","network-runtime","pocket-tls-config.tmp"})erase(new File(profile.getNoBackupFilesDir(),name));
      SecretStore privateStore=new SecretStore(profile);for(String name:new String[]{"network","network-ui","exit-baseline","exit-region","subscription","subscription-meta","subscription-ui","exit-subscription","exit-subscription-meta","exit-subscription-ui","pending-network","environment-spec","browser-reset","environment-audit","gecko-timezone","gecko-cpu","gecko-tls",ChromiumFingerprintStore.STORE})privateStore.remove(name);
      erase(new File(profile.getNoBackupFilesDir(),"environment-spec.lock"));
      erase(new File(profile.getNoBackupFilesDir(),"gecko-timezone.lock"));
      erase(new File(profile.getNoBackupFilesDir(),"gecko-cpu.lock"));
      erase(new File(profile.getNoBackupFilesDir(),"gecko-tls.lock"));
      erase(new File(profile.getNoBackupFilesDir(),"chromium-fingerprint.lock"));
      erase(new File(profile.getFilesDir(),"network-import.json"));erase(new File(profile.getCacheDir(),"gecko-uploads"));
      File[] previews=profile.getNoBackupFilesDir().listFiles();if(previews!=null)for(File f:previews)if((f.getName().startsWith("subscription-preview-")||f.getName().startsWith("pending-entry-subscription-")||f.getName().startsWith("pending-exit-subscription-")))erase(f);
      File[] temporary=profile.getCacheDir().listFiles();if(temporary!=null)for(File f:temporary)if(f.getName().startsWith("subscription-preview-"))erase(f);
    }
    // System WebView data is private to this process suffix, even if Gecko is selected.
    EnvironmentBrowserData.clearChromium(data,slot);
    File[] prefs=new File(data,"shared_prefs").listFiles();if(prefs!=null)for(File f:prefs){String name=f.getName();if(slot>0&&name.startsWith(prefix)||slot==0&&(name.matches("(chat|download-tasks|network-journal|environment-audit|browser-reading|web-perf|route-quality|traffic-monitor|universal-browser)[.]xml(\\.bak)?"))){String base=name.replaceFirst("[.]xml(\\.bak)?$","");if(!Profiles.global(c).getSharedPreferences(base,0).edit().clear().commit())throw new IOException("环境偏好清理失败");if(f.exists()&&!f.delete())throw new IOException();}}
    EnvironmentResetActivity.removeLoginDatabases(profile);
    if(slot>0){File[] dbs=new File(data,"databases").listFiles();if(dbs!=null)for(File f:dbs)if(f.getName().startsWith(prefix))erase(f);}
    // Saved files in Downloads or the user's chosen folder are user-owned and remain accessible.
    if(!Profiles.global(c).getSharedPreferences("browser-environment-names",0).edit().remove("name"+slot).commit())throw new IOException("环境名称清理失败");
    if(!Profiles.global(c).getSharedPreferences("cache-maintenance",0).edit().remove("temporaryCacheChecked_"+slot).commit())throw new IOException("缓存记录清理失败");
    DownloadLibrary.get(c).removeEnvironmentTasks(slot);catalog.completeDelete(expected);
  }
  static void erase(File f)throws IOException{if(java.nio.file.Files.isSymbolicLink(f.toPath())){if(!f.delete())throw new IOException("无法清理链接："+f.getName());return;}if(!f.exists())return;if(f.isDirectory()){File[] children=f.listFiles();if(children==null)throw new IOException("无法读取目录："+f.getName());for(File child:children)erase(child);}if(!f.delete())throw new IOException("无法清理文件："+f.getName());}
}
