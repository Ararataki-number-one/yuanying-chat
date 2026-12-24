package local.pocketchat;

import android.content.Intent;
import android.os.Bundle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONObject;

/** Snapshot-derived inspector and counters. Only verified live browser evidence counts. */
final class EnvironmentWorkbench {
  private final WindowHomeActivity home;
  JSONObject inspected,recent;
  final Set<Integer> activeSlots=new HashSet<>();
  private String selectedKey="";
  int activeCount,verifiedCount,shieldCount,total;
  boolean verified,desktop,fingerprintReady,protectedMode;
  int score;
  String exitIp="";

  EnvironmentWorkbench(WindowHomeActivity home){this.home=home;}

  void openBrowser(JSONObject expected){
    EnvironmentSpec.Identity selected=WindowHomeActivity.selectionIdentity(expected);
    if(selected==null)return;
    Intent request=EnvironmentOverviewUi.browserOpening(home,selected.slot);
    ProfileCatalog catalog=ProfileCatalog.get(home);
    if(!EnvironmentOverviewUi.matchesBrowserRequest(request,selected)
        ||!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(selected.slot))){
      home.showProblem("环境已变化，请刷新后重新选择");
      return;
    }
    catalog.opened(selected.slot);
    home.startActivity(request);
  }

  void exportBundle(JSONObject expected){
    EnvironmentSpec.Identity key=WindowHomeActivity.selectionIdentity(expected);
    if(key==null)return;
    int slot=expected.optInt("slot");
    if(!EnvironmentWorkspacePolicy.sameIdentity(expected,ProfileCatalog.get(home).item(slot))){
      home.showProblem("环境已变化，请刷新后重新选择");
      return;
    }
    home.startActivity(EnvironmentConfigBackupActivity.exportIntent(home,key,false));
  }

  void inspect(JSONObject row){
    selectedKey=EnvironmentPresentation.key(row);
    home.renderCached();
  }

  void save(Bundle state){state.putString("inspectedEnvironment",selectedKey);}
  void restore(Bundle state){selectedKey=state.getString("inspectedEnvironment","");}

  String liveStateFingerprint(EnvironmentHomeSnapshot snapshot,long now){
    if(snapshot==null||snapshot.rows==null)return "";
    StringBuilder sb=null;
    for(int i=0;i<snapshot.rows.length();i++){
      JSONObject row=snapshot.rows.optJSONObject(i);
      if(row==null||!EnvironmentWorkspacePolicy.eligible(row))continue;
      BrowserActivity browser=owner(row);
      boolean running=browser!=null||EnvironmentWorkspacePolicy.running(row,snapshot.running,now);
      if(!running&&browser==null)continue;
      if(sb==null)sb=new StringBuilder(64);
      sb.append(row.optInt("slot")).append(':');
      if(browser!=null){
        boolean checked=verifiedRoute(browser);
        boolean ready=browser.selected!=null&&browser.selected.fingerprintReady
            &&browser.fp!=null&&browser.fp.stateReady&&browser.fp.spec!=null
            &&browser.fp.state!=null&&browser.selected.fingerprintPolicy==browser.fp.state;
        sb.append(checked?'1':'0').append(ready?'1':'0');
        if(ready){
          sb.append(browser.fp.spec.desktop()?'1':'0')
              .append(browser.fp.spec.protectedMode()?'1':'0')
              .append(browser.currentInspectorScore());
        }
        if(checked&&browser.networkUi!=null)sb.append('#').append(browser.networkUi.currentExitIp());
      }else{
        sb.append('p');
      }
      sb.append(';');
    }
    return sb==null?"":sb.toString();
  }

  void render(List<JSONObject> all,List<JSONObject> shown,EnvironmentHomeSnapshot snapshot,long now){
    inspected=null;
    recent=null;
    activeSlots.clear();
    for(JSONObject row:shown){
      if(selectedKey.equals(EnvironmentPresentation.key(row))){inspected=row;break;}
      if(inspected==null||row.optInt("slot")==snapshot.defaultSlot)inspected=row;
    }
    selectedKey=inspected==null?"":EnvironmentPresentation.key(inspected);
    int verifiedRoutes=0,protectedEnvironments=0;
    for(JSONObject row:all){
      BrowserActivity browser=owner(row);
      boolean running=browser!=null||EnvironmentWorkspacePolicy.running(row,snapshot.running,now);
      if(running)activeSlots.add(row.optInt("slot"));
      if((running||row.optLong("opened")>0)&&(recent==null||row.optLong("opened")>recent.optLong("opened")))recent=row;
      boolean checked=verifiedRoute(browser);
      boolean ready=browser!=null&&browser.selected!=null&&browser.selected.fingerprintReady
          &&browser.fp!=null&&browser.fp.stateReady&&browser.fp.spec!=null
          &&browser.fp.state!=null&&browser.selected.fingerprintPolicy==browser.fp.state;
      if(checked)verifiedRoutes++;
      if(ready&&browser.fp.spec.protectedMode())protectedEnvironments++;
      if(row==inspected){
        desktop=ready?browser.fp.spec.desktop():row.optBoolean("desktopSite");
        fingerprintReady=ready;
        protectedMode=ready&&browser.fp.spec.protectedMode();
        score=ready?browser.currentInspectorScore():-1;
        verified=checked;
        exitIp=checked&&browser.networkUi!=null?browser.networkUi.currentExitIp():"";
      }
    }
    activeCount=activeSlots.size();
    verifiedCount=verifiedRoutes;
    shieldCount=protectedEnvironments;
    total=all.size();
  }

  // Browser sessions live in the home process. Read their current evidence only.
  // A heartbeat or a configured proxy alone is insufficient to claim verification.
  private static BrowserActivity owner(JSONObject row){
    EnvironmentSpec.Identity id=WindowHomeActivity.selectionIdentity(row);
    if(id==null)return null;
    ChromiumRuntime runtime=ChromiumRuntime.owner(id.slot);
    if(runtime==null||runtime.closed||!(runtime.activity instanceof BrowserActivity))return null;
    BrowserActivity browser=(BrowserActivity)runtime.activity;
    return !browser.destroyed&&!browser.isFinishing()&&id.equals(browser.openedEnvironment)?browser:null;
  }

  private static boolean verifiedRoute(BrowserActivity browser){
    if(browser==null||browser.runtime==null)return false;
    ChromiumRuntime runtime=browser.runtime;
    ChromiumRuntime.Route route=runtime.route;
    if(route==null||!browser.openedEnvironment.equals(route.identity)||!runtime.policy.current(route.ticket)
        ||!route.cachedEvidenceValid)return false;
    if(route.remoteInternal!=null)return browser.networkUi!=null&&browser.networkUi.remoteRouteVerified(route);
    return route.receipt!=null&&runtime.network!=null&&runtime.internalCurrent(route.receipt)
        &&runtime.network.connectionAdmission()==NetworkHealthPolicy.Admission.VERIFIED;
  }
}
