package local.pocketchat;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import org.json.JSONObject;

/** Home live readings and tablet panes. Only the outer panes collapse at the breakpoint. */
final class EnvironmentWorkbench {
  private final WindowHomeActivity home;
  final Button theme;
  final WorkbenchMetrics metrics;
  private ScrollView rail;
  private WorkbenchPanel detail;
  private TextView route,shield,core;
  private Button export;
  private JSONObject inspected;
  private String selectedKey="";

  EnvironmentWorkbench(WindowHomeActivity home,LinearLayout center){
    this.home=home;
    home.root.addView(center,new LinearLayout.LayoutParams(0,-1,1));
    theme=ReferenceUi.iconButton(home,"appearance","切换主题",this::chooseTheme);
    theme.setBackground(DesignUi.glass(home,23));
    GlassMotion.press(theme,true);
    metrics=new WorkbenchMetrics(home);
    layout();
  }

  private void chooseTheme(){
    ReferenceUi.hapticTick(home.root);
    AppAppearance.showPicker(home);
  }

  void layout(){
    boolean wide=ThemedActivity.isTabletWide(home);
    theme.setVisibility(wide?View.GONE:View.VISIBLE);
    if(wide&&rail==null)buildPanes();
    if(rail==null)return;
    rail.setVisibility(wide?View.VISIBLE:View.GONE);
    detail.setVisibility(wide&&inspected!=null?View.VISIBLE:View.GONE);
    int widthDp=home.getResources().getConfiguration().screenWidthDp;
    int width=home.dp(Math.max(218,Math.min(318,widthDp/4+24)));
    if(detail.getLayoutParams().width!=width){
      LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)detail.getLayoutParams();
      lp.width=width;
      detail.setLayoutParams(lp);
    }
  }

  private void buildPanes(){
    rail=new ScrollView(home);
    rail.setVerticalScrollBarEnabled(false);
    rail.setClipToPadding(false);
    rail.setPadding(home.dp(12),home.dp(18),0,home.dp(18));
    LinearLayout nav=DesignUi.column(home);
    nav.setBackground(DesignUi.glass(home,30));
    nav.setPadding(home.dp(7),home.dp(9),home.dp(7),home.dp(9));
    rail.addView(nav,new ScrollView.LayoutParams(-1,-2));
    home.root.addView(rail,0,new LinearLayout.LayoutParams(home.dp(80),-1));
    destination(nav,"window","环境",true,()->home.workspaceScroll.smoothScrollTo(0,0));
    destination(nav,"globe","网络",false,()->{
      if(inspected!=null)home.openExpected(inspected,"network",false);
      else WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.NETWORK);
    });
    destination(nav,"download","下载",false,()->WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.DOWNLOADS));
    destination(nav,"settings","设置",false,()->WorkspaceNavigation.selectPage(home,AppHub.ENVIRONMENTS,AppHub.SETTINGS));
    destination(nav,"appearance","主题",false,this::chooseTheme);
    detail=new WorkbenchPanel(home,"环境检查器");
    shield=detail.reading("shield","指纹防护");
    route=detail.reading("globe","代理线路");
    core=detail.reading("cpu","内核状态");
    detail.action("打开浏览器",true,this::openBrowser);
    detail.action("编辑环境",false,()->{if(inspected!=null)home.openExpected(inspected,"edit",false);});
    export=detail.action("导出环境",false,this::exportBundle);
    home.root.addView(detail,new LinearLayout.LayoutParams(home.dp(240),-1));
  }

  private void destination(LinearLayout nav,String glyph,String label,boolean selected,Runnable click){
    Button button=DesignUi.button(home,label,false,click);
    int tint=selected?ReferenceUi.brandBlue():ReferenceUi.secondaryInk();
    button.setTextSize(11);
    button.setTextColor(tint);
    button.setSelected(selected);
    button.setBackground(Ui.ripple(home,selected?ReferenceUi.BLUE_SOFT:0,20));
    button.setPadding(0,home.dp(9),0,home.dp(9));
    Ui.Icon icon=new Ui.Icon(glyph,tint);
    icon.solid=selected;
    icon.setBounds(0,0,home.dp(21),home.dp(21));
    button.setCompoundDrawables(null,icon,null,null);
    button.setCompoundDrawablePadding(home.dp(3));
    button.setGravity(Gravity.CENTER);
    ReferenceUi.attachPressScale(button,.95f);
    nav.addView(button,new LinearLayout.LayoutParams(-1,-2));
  }

  private void openBrowser(){
    EnvironmentSpec.Identity selected=WindowHomeActivity.selectionIdentity(inspected);
    if(selected==null)return;
    Intent request=EnvironmentOverviewUi.browserOpening(home,selected.slot);
    ProfileCatalog catalog=ProfileCatalog.get(home);
    if(!EnvironmentOverviewUi.matchesBrowserRequest(request,selected)
        ||!EnvironmentWorkspacePolicy.sameIdentity(inspected,catalog.item(selected.slot))){
      home.showProblem("环境已变化，请刷新后重新选择");
      return;
    }
    catalog.opened(selected.slot);
    home.startActivity(request);
  }

  private void exportBundle(){
    if(inspected==null)return;
    int slot=inspected.optInt("slot");
    if(!EnvironmentWorkspacePolicy.sameIdentity(inspected,ProfileCatalog.get(home).item(slot))){
      home.showProblem("环境已变化，请刷新后重新选择");
      return;
    }
    home.startActivity(new Intent(home,EnvironmentConfigBackupActivity.class)
        .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_SLOT,slot)
        .putExtra(EnvironmentConfigBackupActivity.EXTRA_BUNDLE_HAS_COOKIES,false));
  }

  void inspect(JSONObject row){
    selectedKey=EnvironmentPresentation.key(row);
    home.renderCached();
    if(detail!=null)detail.scrollTo(0,0);
  }

  boolean isInspected(JSONObject row){return EnvironmentWorkspacePolicy.sameIdentity(row,inspected);}
  void save(Bundle state){state.putString("inspectedEnvironment",selectedKey);}
  void restore(Bundle state){selectedKey=state.getString("inspectedEnvironment","");}

  void render(List<JSONObject> all,List<JSONObject> shown,EnvironmentHomeSnapshot snapshot,long now){
    inspected=null;
    for(JSONObject row:shown){
      if(selectedKey.equals(EnvironmentPresentation.key(row))){inspected=row;break;}
      if(inspected==null||row.optInt("slot")==snapshot.defaultSlot)inspected=row;
    }
    selectedKey=inspected==null?"":EnvironmentPresentation.key(inspected);
    int active=0,verified=0,protectedEnvironments=0;
    for(JSONObject row:all){
      BrowserActivity browser=owner(row);
      if(browser!=null||EnvironmentWorkspacePolicy.running(row,snapshot.running,now))active++;
      boolean checked=verifiedRoute(browser);
      boolean ready=browser!=null&&browser.selected!=null&&browser.selected.fingerprintReady
          &&browser.fp!=null&&browser.fp.stateReady&&browser.fp.spec!=null
          &&browser.fp.state!=null&&browser.selected.fingerprintPolicy==browser.fp.state;
      if(checked)verified++;
      if(ready&&browser.fp.spec.protectedMode())protectedEnvironments++;
      if(detail!=null&&row==inspected){
        String template=(ready?browser.fp.spec.desktop():row.optBoolean("desktopSite"))?"电脑版":"手机版";
        String protection=ready?(browser.fp.spec.protectedMode()?"防护模式":"兼容模式"):"待网页确认";
        int score=ready?browser.currentInspectorScore():-1;
        WindowHomeActivity.setText(shield,template+" · "+protection+(score<0?"":"\n网页自测 "+score+" / 100"));
        String network=EnvironmentPresentation.network(row,EnvironmentPresentation.active(row,snapshot.running),
            EnvironmentPresentation.fresh(row,now));
        WindowHomeActivity.setText(route,checked?"内置网络 · 已核验":network);
      }
    }
    metrics.update(String.valueOf(active),String.valueOf(verified),String.valueOf(protectedEnvironments));
    if(detail==null)return;
    layout();
    if(inspected==null)return;
    WindowHomeActivity.setText(detail.title,inspected.optString("name"));
    WindowHomeActivity.setText(core,PocketRustCore.statusSummary());
    WindowHomeActivity.setText(export,PocketRustCore.isNativeActive()?"导出 PCENV.v2":"导出 PCENV.v1");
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
