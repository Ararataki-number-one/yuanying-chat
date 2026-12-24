package local.pocketchat;

import android.app.Activity;
import android.content.Intent;

/** Management pages share the singleTask home window. Browsers keep their own tasks. */
final class WorkspaceNavigation {
  // Compact conversation controls retain their original identities.
  static final int NONE=-1,ENVIRONMENTS=0,NETWORK=1,DOWNLOADS=2,READING=3;
  static void select(Activity a,int current,int target){
    if(target<ENVIRONMENTS||target>READING||target==current)return;
    if(target!=READING){
      selectPage(a,NONE,target==NETWORK?AppHub.NETWORK:target==DOWNLOADS?AppHub.DOWNLOADS:AppHub.ENVIRONMENTS);
      return;
    }
    int slot=AppSettings.recentSlot(a);
    if(slot<0&&a instanceof WindowHomeActivity home){home.showProblem("请先创建或选择一个环境");return;}
    Intent intent=slot<0?new Intent(a,WindowHomeActivity.class):new Intent(a,Profiles.activity(slot)).putExtra("openWindowAction","reading");
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    a.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    ReferenceUi.applyTabCrossfade(a);
    if(!(a instanceof WindowHomeActivity))a.finish();
  }
  /** Workspace navigation uses AppHub page IDs, never compact indices. */
  static void selectPage(Activity a,int current,int target){
    if(target<AppHub.CHAT||target>AppHub.EXTENSIONS||target==current)return;
    if(a instanceof WindowHomeActivity home){home.selectTab(target);return;}
    if(a instanceof MainActivity owner&&owner.hub!=null){owner.hub.select(target);return;}
    Intent intent=new Intent(a,WindowHomeActivity.class);
    if(target==AppHub.CHAT){
      int slot=AppSettings.recentSlot(a);
      if(slot>=0)intent=EnvironmentOverviewUi.browserOpening(a,slot);
    }else{
      intent.putExtra(WindowHomeActivity.EXTRA_HUB_TAB,target);
      if(target==AppHub.NETWORK&&a instanceof BrowserActivity)
        intent.putExtra(WindowHomeActivity.EXTRA_NETWORK_SLOT,((BrowserActivity)a).profileSlot());
    }
    a.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    ReferenceUi.applyTabCrossfade(a);
    if(a instanceof DownloadCenterActivity||a instanceof AppSettingsActivity||a instanceof ExtensionsActivity)a.finish();
  }
}
