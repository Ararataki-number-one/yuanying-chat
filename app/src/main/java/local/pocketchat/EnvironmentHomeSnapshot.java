package local.pocketchat;

import android.app.ActivityManager;
import android.content.Context;
import java.util.*;
import org.json.*;

/** One worker-owned catalog/process read; search and rendering consume its immutable snapshot. */
final class EnvironmentHomeSnapshot {
  final EnvironmentSearchIndex search;
  final JSONArray rows;
  final Set<Integer> running;
  final int defaultSlot;
  final boolean stars;
  final List<BrowserHomePresets.CustomSite> customHomes;
  final String fingerprint;

  EnvironmentHomeSnapshot(JSONArray rows,Set<Integer> running,int defaultSlot,boolean stars){
    this(rows,running,defaultSlot,stars,Collections.emptyList());
  }

  EnvironmentHomeSnapshot(JSONArray rows,Set<Integer> running,int defaultSlot,boolean stars,List<BrowserHomePresets.CustomSite> customHomes){
    this.stars=stars;
    this.rows=rows;
    search=new EnvironmentSearchIndex(rows);
    this.running=Collections.unmodifiableSet(new HashSet<>(running));
    this.defaultSlot=defaultSlot;
    this.customHomes=customHomes==null?Collections.emptyList():Collections.unmodifiableList(new ArrayList<>(customHomes));
    this.fingerprint=buildFingerprint(rows,this.running,defaultSlot,stars,this.customHomes);
  }

  private static String buildFingerprint(JSONArray rows,Set<Integer> running,int defaultSlot,boolean stars,List<BrowserHomePresets.CustomSite> customHomes){
    StringBuilder sb=new StringBuilder(256);
    sb.append(defaultSlot).append('|').append(stars?'1':'0').append('|');
    if(!running.isEmpty()){
      int[] pids=new int[running.size()];
      int idx=0;
      for(Integer pid:running)pids[idx++]=pid==null?0:pid;
      Arrays.sort(pids);
      for(int i=0;i<pids.length;i++){if(i>0)sb.append(',');sb.append(pids[i]);}
    }
    sb.append('|').append(rows==null?"":rows.toString()).append('|');
    for(BrowserHomePresets.CustomSite site:customHomes){
      if(site!=null)sb.append(site.name).append('\u0001').append(site.url).append('\u0002');
    }
    return sb.toString();
  }

  static EnvironmentHomeSnapshot read(Context context){
    JSONArray rows=ProfileCatalog.get(context).list();Set<Integer> running=new HashSet<>();
    try{ActivityManager manager=context.getSystemService(ActivityManager.class);List<ActivityManager.RunningAppProcessInfo> processes=manager==null?null:manager.getRunningAppProcesses();if(processes!=null)for(ActivityManager.RunningAppProcessInfo process:processes)running.add(process.pid);}catch(RuntimeException unavailable){}
    return new EnvironmentHomeSnapshot(rows,running,AppSettings.defaultSlot(context),AppSettings.bool(context,"starBackground",false),BrowserPreferences.customHomeSites(context));
  }
}
