package local.pocketchat;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A companion to the web surface. Opening or collapsing it only changes layout constraints. */
final class BrowserInspector {
  private final BrowserActivity browser;
  private final LinearLayout workspace;
  private final Button toggle;
  private WorkbenchPanel panel;
  private TextView fingerprint,connection,blocked;
  private Button check;
  private String routeSummary="等待线路状态";
  private boolean healthy;
  boolean open;

  BrowserInspector(BrowserActivity browser,LinearLayout workspace){
    this.browser=browser;
    this.workspace=workspace;
    toggle=ReferenceUi.iconButton(browser,"activity","展开实时检查器",()->setOpen(!open));
    toggle.setBackground(DesignUi.glass(browser,20));
    GlassMotion.press(toggle,true);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(browser.dp(44),browser.dp(40));
    lp.setMarginStart(browser.dp(8));
    browser.topBar.addView(toggle,lp);
    layout();
  }

  private void build(){
    panel=new WorkbenchPanel(browser);
    panel.setPadding(browser.dp(12),browser.dp(12),browser.dp(12),browser.dp(12));
    fingerprint=panel.reading("shield","当前网页指纹自测");
    connection=panel.reading("globe","节点地区与延迟");
    blocked=panel.reading("cpu","广告与跟踪拦截");
    check=panel.action("检测当前网页",true,()->{
      if(browser.fp==null)return;
      browser.fp.observe();
      refresh();
    });
    panel.action("切换环境",false,()->EnvironmentSwitcherUi.show(browser));
    panel.action("查看线路",false,()->browser.networkUi.show());
    workspace.addView(panel,new LinearLayout.LayoutParams(browser.dp(264),-1));
  }

  boolean visible(){return panel!=null&&panel.getVisibility()==View.VISIBLE;}

  void setOpen(boolean value){
    open=value;
    layout();
  }

  void layout(){
    boolean available=ThemedActivity.isTabletWide(browser)&&!browser.fullscreenMode;
    toggle.setVisibility(available?View.VISIBLE:View.GONE);
    if(toggle.isSelected()!=open){
      toggle.setSelected(open);
      String label=open?"收起实时检查器":"展开实时检查器";
      toggle.setContentDescription(label);
      toggle.setTooltipText(label);
    }
    if(!open||!available){
      if(panel!=null)panel.setVisibility(View.GONE);
      return;
    }
    if(panel==null)build();
    int width=browser.dp(Math.max(244,Math.min(320,browser.getResources().getConfiguration().screenWidthDp/3)));
    if(panel.getLayoutParams().width!=width){
      LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)panel.getLayoutParams();
      lp.width=width;
      panel.setLayoutParams(lp);
    }
    panel.setVisibility(View.VISIBLE);
    refresh();
  }

  /** Called by the existing route monitor. There is no additional polling or address storage. */
  void network(String status,String country,String latency,boolean healthy){
    String summary=status;
    if(!country.isEmpty())summary+=" · "+country;
    if(!latency.isEmpty())summary+=" · "+latency;
    routeSummary=summary;
    this.healthy=healthy;
    refresh();
  }

  void refresh(){
    if(!visible())return;
    WindowHomeActivity.setText(panel.title,browser.environmentName.getText().toString());
    WindowHomeActivity.setText(connection,routeSummary);
    int color=healthy?ReferenceUi.greenInk():ReferenceUi.secondaryInk();
    if(connection.getCurrentTextColor()!=color)connection.setTextColor(color);
    BrowserActivity.Tab tab=browser.selected;
    int score=browser.currentInspectorScore();
    boolean pending=browser.fp!=null&&browser.fp.observing;
    WindowHomeActivity.setText(fingerprint,pending?"正在检测…":score>=0?score+" / 100":"尚未检测");
    if(check.isEnabled()==pending)check.setEnabled(!pending);
    String page=tab==null?"—":String.valueOf(tab.blockedCount.get());
    String rust=PocketRustCore.isNativeActive()?"Rust 累计 "+BrowserTrackerBlocker.rustHitCount():"Java 回退";
    WindowHomeActivity.setText(blocked,(browser.adBlockEnabled?"当前标签 "+page:"已关闭")+" · "+rust);
  }
}
