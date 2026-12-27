package local.pocketchat;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.os.Build;
import android.text.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Fast navigation reorders the owned activity; it never reloads or replaces its document. */
final class EnvironmentSwitcherUi {
  static Set<Integer> live(Activity activity){
    Set<Integer> ids=new HashSet<>();try{ActivityManager manager=activity.getSystemService(ActivityManager.class);List<ActivityManager.RunningAppProcessInfo> rows=manager==null?null:manager.getRunningAppProcesses();if(rows!=null)for(ActivityManager.RunningAppProcessInfo row:rows)ids.add(row.pid);}catch(RuntimeException unavailable){}return ids;
  }
  static void show(Activity activity){
    if(activity.isFinishing()||activity.isDestroyed())return;
    BrowserLibraryComposeSheets.switcher(activity);
  }

  // The environment-workspace host suite exercises opening legacy API 26 catalogs.
  static boolean open(Activity activity,JSONObject expected,String action,boolean overview){
    Intent target=prepare(activity,expected,action,overview);
    if(target==null)return false;
    activity.startActivity(target);
    return true;
  }

  @SuppressWarnings("ObsoleteSdkInt")
  static Intent prepare(Activity activity,JSONObject expected,String action,boolean overview){
    if(activity.isFinishing()||activity.isDestroyed()||!EnvironmentWorkspacePolicy.eligible(expected))return null;
    int slot=expected.optInt("slot",-1);if(slot<0||slot>=Profiles.MAX||slot>0&&Build.VERSION.SDK_INT<28)return null;
    ProfileCatalog catalog=ProfileCatalog.get(activity);if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return null;
    // A toolbar/tab jump only focuses the window. Explicit row actions open the route editor.
    boolean networkPage="networkPage".equals(action);
    // The receiving profile process reads its own engine binding.
    Intent target=overview&&"chat".equals(action)?EnvironmentOverviewUi.opening(activity,slot):overview&&"overview".equals(action)?EnvironmentOverviewUi.detailsOpening(activity,slot):new Intent(activity,Profiles.activity(slot)).putExtra("openWindowAction",networkPage?"network":action)
      .putExtra("openNetworkEditor","network".equals(action))
      .putExtra("returnToEnvironmentList","edit".equals(action)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    // The catalog row may have changed while preparing the overview intent.
    if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return null;
    catalog.opened(slot);return target;
  }
}
