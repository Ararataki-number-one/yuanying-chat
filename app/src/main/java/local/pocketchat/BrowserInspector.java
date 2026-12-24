package local.pocketchat;

import android.view.View;
import android.widget.LinearLayout;

/** A sibling of the Chromium stage. Changing visibility only updates workspace constraints. */
final class BrowserInspector {
  private final BrowserActivity browser;
  private final LinearLayout workspace;
  private View panel;
  private String routeSummary="等待线路状态";
  private boolean healthy;
  boolean open;

  BrowserInspector(BrowserActivity browser,LinearLayout workspace){
    this.browser=browser;
    this.workspace=workspace;
    layout();
  }

  boolean visible(){return panel!=null&&panel.getVisibility()==View.VISIBLE;}
  void setOpen(boolean value){open=value;layout();}

  void layout(){
    boolean available=ThemedActivity.isTabletWide(browser)&&!browser.fullscreenMode;
    browser.chrome.inspectorAvailable(available,open);
    if(!open||!available){
      if(panel!=null)panel.setVisibility(View.GONE);
      return;
    }
    int width=browser.dp(Math.max(244,Math.min(320,browser.getResources().getConfiguration().screenWidthDp/3)));
    if(panel==null){
      panel=browser.chrome.inspector();
      workspace.addView(panel,new LinearLayout.LayoutParams(width,-1));
    }else if(panel.getLayoutParams().width!=width){
      LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)panel.getLayoutParams();
      params.width=width;
      panel.setLayoutParams(params);
    }
    panel.setVisibility(View.VISIBLE);
    refresh();
  }

  void network(String status,String country,String latency,boolean healthy){
    routeSummary=status+(country.isEmpty()?"":" · "+country)+(latency.isEmpty()?"":" · "+latency);
    this.healthy=healthy;
    refresh();
  }

  void refresh(){
    if(!visible())return;
    BrowserActivity.Tab tab=browser.selected;
    String page=tab==null?"—":String.valueOf(tab.blockedCount.get());
    String rust=PocketRustCore.isNativeActive()?"Rust 累计 "+BrowserTrackerBlocker.rustHitCount():"Java 回退";
    browser.chrome.inspectorReading(routeSummary,healthy,browser.currentInspectorScore(),
        browser.fp!=null&&browser.fp.observing,(browser.adBlockEnabled?"当前标签 "+page:"已关闭")+" · "+rust);
  }
}
