package local.pocketchat;

final class BrowserMenuController {
  private final BrowserActivity host;
  private Runnable zoomDialog;

  BrowserMenuController(BrowserActivity host) { this.host = host; }

  void showZoomSheet(){
    final Runnable[] created={null};
    created[0]=BrowserSheetsUi.showZoomSheet(host,zoomDialog,()->{if(zoomDialog==created[0])zoomDialog=null;});
    zoomDialog=created[0];
  }

  String currentAdBlockMenuLabel(){
    if(!host.adBlockEnabled)return "广告与追踪拦截 · 已关闭";
    String site=host.selected==null?"":BrowserTrackerBlocker.normalizeSiteHost(host.selected.url);
    if(!site.isEmpty()&&BrowserTrackerBlocker.isWhitelisted(site,host.adBlockWhitelist)){
      return "广告与追踪拦截 · 此站已放行";
    }
    int blocked=host.selected==null?0:host.selected.blockedCount.get();
    return blocked>0?"广告与追踪拦截 · 已拦截 "+blocked+" 项":"广告与追踪拦截 · 已开启";
  }

  boolean dismissZoom(){
    if(zoomDialog==null)return false;
    zoomDialog.run();
    return true;
  }

  void destroy(){
    if(zoomDialog!=null){try{zoomDialog.run();}catch(RuntimeException ignored){}zoomDialog=null;}
  }
}
