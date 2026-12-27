package local.pocketchat;

import com.cefrium.CefriumBrowser;
import local.pocketchat.BrowserActivity.Tab;

final class BrowserDownloadBridge implements BrowserFiles.DownloadLifecycle {
  private final BrowserActivity host;

  BrowserDownloadBridge(BrowserActivity host) { this.host = host; }

  @Override public void onDownloadStarted(CefriumBrowser source){
    Tab tab=host.findTab(source);
    if(tab!=null&&tab.openerTab!=null&&!tab.committedPage){
      tab.closeAfterDownload=true;
      if(host.selected==tab&&host.tabs.contains(tab.openerTab))host.select(tab.openerTab);
    }
  }
  @Override public void onDownloadFinished(CefriumBrowser source){
    Tab tab=host.findTab(source);
    if(tab!=null&&(tab.closeAfterDownload||tab.openerTab!=null&&!tab.committedPage)){
      host.closeTab(tab);
    }
  }
}
