package local.pocketchat;

import com.cefrium.CefriumBrowser;
import local.pocketchat.BrowserActivity.Tab;

final class BrowserDownloadBridge implements BrowserFiles.DownloadLifecycle {
  private final BrowserActivity host;

  BrowserDownloadBridge(BrowserActivity host) { this.host = host; }

  @Override public void onDownloadStarted(CefriumBrowser source,int id){
    Tab tab=host.findTab(source);
    if(tab!=null&&tab.openerTab!=null&&!tab.committedPage){
      tab.pendingDownload.start(id,tab.generation);
      if(host.selected==tab&&host.tabs.contains(tab.openerTab))host.select(tab.openerTab);
    }
  }
  @Override public void onDownloadFinished(CefriumBrowser source,int id){
    Tab tab=host.findTab(source);
    if(tab!=null&&tab.pendingDownload.finish(id,tab.generation)){
      host.closeTab(tab);
    }
  }
}
