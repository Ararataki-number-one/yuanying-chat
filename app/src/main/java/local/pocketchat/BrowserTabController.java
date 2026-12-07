package local.pocketchat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.cefrium.CefriumBrowser;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Owns tab lifecycle, selection, hot-window hibernation, tab persistence, swipe switching,
 * and asynchronous RGB_565 thumbnail capture/recycling for BrowserActivity.
 */
@SuppressWarnings("deprecation")
final class BrowserTabController {
  private static final int TAB_THUMB_WIDTH=360,TAB_THUMB_HEIGHT=256;
  private final BrowserActivity a;
  private String lastSavedTabsSignature="";
  private final ExecutorService thumbnailWorker=Executors.newSingleThreadExecutor(r->{
    Thread t=new Thread(r,"browser-thumbnail-io");
    t.setDaemon(true);
    t.setPriority(Math.max(Thread.MIN_PRIORITY,Thread.NORM_PRIORITY-2));
    return t;
  });
  private final Runnable reapRenderersTask;
  private final Runnable backgroundTrimTask;

  BrowserTabController(BrowserActivity activity){
    this.a=activity;
    this.reapRenderersTask=()->{
      if(!a.destroyed)CefriumEngine.reapIdleRenderers();
    };
    this.backgroundTrimTask=()->{
      if(a.destroyed||a.foreground)return;
      if(a.files!=null&&(a.files.hasActiveDownload()||a.files.pending!=null))return;
      enforceTabHotWindow(TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS);
      CefriumEngine.reapIdleRenderers();
    };
  }

  BrowserActivity.Tab findTab(CefriumBrowser source){
    if(source==null)return null;
    for(BrowserActivity.Tab tab:a.tabs)if(tab.web==source)return tab;
    return null;
  }

  boolean hasLiveTabSurface(){
    for(BrowserActivity.Tab tab:a.tabs){
      if(tab.web!=null&&!tab.web.isClosed())return true;
    }
    return false;
  }

  void newTab(String input){
    if(a.tabs.size()>=BrowserActivity.MAX_TABS){a.message("最多打开 8 个标签页，请先关闭一个标签页");a.showTabs();return;}
    try{
      BrowserActivity.Tab tab=new BrowserActivity.Tab(BrowserAddressPolicy.normalizeInput(input));
      a.tabs.add(tab);select(tab);persistOpenTabs();
    }catch(IllegalArgumentException invalid){a.message(invalid.getMessage());}
  }

  void switchTabBy(int delta,boolean showHud){
    if(a.destroyed||a.tabs.isEmpty())return;
    if(a.tabs.size()==1){
      if(a.address!=null&&ReferenceUi.animationsEnabled()){
        float bump=-Math.signum(delta==0?1:delta)*ReferenceUi.dpF(a,9f);
        android.animation.ObjectAnimator anim=android.animation.ObjectAnimator.ofFloat(a.address,View.TRANSLATION_X,0f,bump,-bump*0.32f,0f);
        anim.setDuration(220);anim.setInterpolator(ReferenceUi.DAMPED);anim.start();
      }
      ReferenceUi.hapticTick(a.address!=null?a.address:a.root);
      if(showHud)a.showGestureHud("当前仅 1 个标签页 · 上滑地址栏新建",delta);
      else a.showGestureHud("当前仅 1 个标签页 · 上滑地址栏新建",delta);
      return;
    }
    int idx=a.tabs.indexOf(a.selected);
    if(idx<0)idx=0;
    int next=(idx+delta+a.tabs.size())%a.tabs.size();
    BrowserActivity.Tab target=a.tabs.get(next);
    select(target);
    if(a.address!=null&&ReferenceUi.animationsEnabled()){
      a.address.animate().cancel();
      float nudge=delta<0?-a.dp(8):a.dp(8);
      a.address.setTranslationX(nudge);
      a.address.animate().translationX(0f).setDuration(210).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
    if(showHud){
      String host=BrowserTrackerBlocker.normalizeSiteHost(target.url);
      String lbl=!host.isEmpty()?host:(target.title!=null&&!target.title.isEmpty()?target.title:"新标签页");
      String text=delta<0?("← "+(next+1)+"/"+a.tabs.size()+" · "+lbl):((next+1)+"/"+a.tabs.size()+" · "+lbl+" →");
      a.showGestureHud(text,delta);
    }
  }

  void persistOpenTabs(){
    if(a.destroyed||a.library==null||a.openedEnvironment==null)return;
    if(!BrowserPreferences.restoreTabs(a)){
      if(!lastSavedTabsSignature.isEmpty()){lastSavedTabsSignature="";a.library.clearSavedTabs();}
      return;
    }
    ArrayList<String> urls=new ArrayList<>(a.tabs.size());
    StringBuilder sig=new StringBuilder();
    int selIdx=Math.max(0,a.tabs.indexOf(a.selected));
    sig.append(selIdx).append('|');
    for(BrowserActivity.Tab tab:a.tabs){
      if(tab.url!=null&&BrowserAddressPolicy.allowed(tab.url)){
        urls.add(tab.url);
        sig.append(tab.url).append('\n');
      }
    }
    String nextSig=sig.toString();
    if(nextSig.equals(lastSavedTabsSignature))return;
    lastSavedTabsSignature=nextSig;
    a.library.saveTabs(a.openedEnvironment,urls,selIdx);
  }

  void select(BrowserActivity.Tab tab){
    if(a.selected==tab)return;
    a.exitFullscreenMode();a.closeFind();a.invalidateFingerprintObservation();
    a.lastProgressValue=-1;
    if(a.selected!=null){
      BrowserActivity.Tab leaving=a.selected;
      if(leaving.pendingThumbCapture!=null){a.fingerprintMain.removeCallbacks(leaving.pendingThumbCapture);leaving.pendingThumbCapture=null;}
      a.retireFingerprintBinding(leaving);
      if(leaving.web!=null&&!leaving.web.isClosed()){
        a.viewport.onTabDeselected(leaving);
        a.files.cancelFor(leaving.web);a.permissions.onNavigation(leaving.web);
        if(a.surfaceBinder!=null)a.surfaceBinder.pauseTabSurface(leaving,leaving.web);
        try{
          FrameLayout prevContainer=leaving.web.getSurfaceContainer();
          if(prevContainer!=null&&prevContainer.getVisibility()!=View.GONE)prevContainer.setVisibility(View.GONE);
        }catch(RuntimeException ignored){}
      }
    }
    a.selected=tab;
    if(a.selected!=null)a.selected.lastUsedMono=SystemClock.elapsedRealtime();
    showSelected();a.updateChrome();persistOpenTabs();
  }

  /** Crops the upper viewport of a raw webpage bitmap and downscales into a compact RGB_565 thumbnail (~180 KB). */
  static Bitmap downscaleTabThumbnail(Bitmap raw){
    if(raw==null||raw.isRecycled())return null;
    int sw=raw.getWidth(),sh=raw.getHeight();
    if(sw<=2||sh<=2)return null;
    try{
      int targetW=Math.min(TAB_THUMB_WIDTH,sw);
      int targetH=Math.max(1,(int)Math.round(targetW*(TAB_THUMB_HEIGHT/(double)TAB_THUMB_WIDTH)));
      int cropH=Math.min(sh,Math.max(1,(int)Math.round(sw*(targetH/(double)targetW))));
      Bitmap out=Bitmap.createBitmap(targetW,targetH,Bitmap.Config.RGB_565);
      Canvas canvas=new Canvas(out);
      Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
      canvas.drawBitmap(raw,new Rect(0,0,sw,cropH),new Rect(0,0,targetW,targetH),paint);
      return out;
    }catch(RuntimeException|OutOfMemoryError ignored){
      return null;
    }
  }

  /** Asynchronously captures and caches a compact visual preview for a live Chromium tab. */
  void captureTabThumbnail(BrowserActivity.Tab tab,boolean force,Runnable onUpdated){
    if(a.destroyed||tab==null||!a.tabs.contains(tab)){if(onUpdated!=null)onUpdated.run();return;}
    CefriumBrowser view=tab.web;
    if(view==null||view.isClosed()){if(onUpdated!=null)onUpdated.run();return;}
    long now=SystemClock.elapsedRealtime();
    if(!force&&tab.thumbnail!=null&&!tab.thumbnail.isRecycled()&&now-tab.thumbnailCapturedAt<1800L){
      if(onUpdated!=null)onUpdated.run();return;
    }
    if(tab.thumbnailCapturing){if(onUpdated!=null)onUpdated.run();return;}
    tab.thumbnailCapturing=true;
    final long navGen=tab.generation;
    final Runnable safetyReset=()->{
      if(tab.thumbnailCapturing)tab.thumbnailCapturing=false;
    };
    a.fingerprintMain.postDelayed(safetyReset,2500L);
    try{
      view.captureBitmap(raw->{
        if(a.destroyed||raw==null||raw.isRecycled()){
          if(raw!=null&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
          a.fingerprintMain.post(()->{
            a.fingerprintMain.removeCallbacks(safetyReset);
            tab.thumbnailCapturing=false;
            if(onUpdated!=null&&!a.destroyed)onUpdated.run();
          });
          return;
        }
        try{
          thumbnailWorker.execute(()->{
            Bitmap scaled=null;
            try{
              if(!a.destroyed)scaled=downscaleTabThumbnail(raw);
            }finally{
              if(raw!=scaled&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
            }
            final Bitmap result=scaled;
            a.fingerprintMain.post(()->{
              a.fingerprintMain.removeCallbacks(safetyReset);
              tab.thumbnailCapturing=false;
              if(!a.destroyed&&a.tabs.contains(tab)&&tab.web==view&&tab.generation==navGen&&result!=null&&!result.isRecycled()){
                Bitmap old=tab.thumbnail;
                tab.thumbnail=result;
                tab.thumbnailCapturedAt=SystemClock.elapsedRealtime();
                if(old!=null&&old!=result&&!old.isRecycled())try{old.recycle();}catch(RuntimeException ignored){}
              }else if(result!=null&&!result.isRecycled()){
                try{result.recycle();}catch(RuntimeException ignored){}
              }
              if(onUpdated!=null&&!a.destroyed)onUpdated.run();
            });
          });
        }catch(RejectedExecutionException closed){
          if(!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
          a.fingerprintMain.post(()->{
            a.fingerprintMain.removeCallbacks(safetyReset);
            tab.thumbnailCapturing=false;
          });
        }
      });
    }catch(RuntimeException ignored){
      a.fingerprintMain.removeCallbacks(safetyReset);
      tab.thumbnailCapturing=false;
      if(onUpdated!=null)onUpdated.run();
    }
  }

  void showSelected(){
    if(a.selected==null||a.runtime==null||!a.runtime.allowed())return;
    if(a.fp==null||!a.fp.readyForSurface()){a.message(a.fp==null?"正在确认此环境的独立 Chromium 配置…":a.fp.pendingReason());return;}
    if(!a.selected.fingerprintError.isEmpty()){a.message(a.selected.fingerprintError);return;}
    BrowserActivity.Tab tab=a.selected;
    tab.lastUsedMono=SystemClock.elapsedRealtime();
    boolean createdNow=tab.web==null;
    if(createdNow)a.createSurface(tab);
    CefriumBrowser view=tab.web;if(view==null||view.isClosed())return;
    FrameLayout container=view.getSurfaceContainer();
    for(int i=0;i<a.content.getChildCount();i++){
      View child=a.content.getChildAt(i);
      if(child!=container&&child.getVisibility()!=View.GONE)child.setVisibility(View.GONE);
    }
    boolean newlyAttached=container.getParent()!=a.content;
    if(newlyAttached){
      if(container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      a.content.addView(container,new FrameLayout.LayoutParams(-1,-1));
    }
    if(container.getVisibility()!=View.VISIBLE)container.setVisibility(View.VISIBLE);
    container.bringToFront();
    if(a.surfaceBinder!=null){
      if(a.foreground){
        a.surfaceBinder.resumeTabSurface(tab,view);
      }else{
        a.surfaceBinder.pauseTabSurface(tab,view,createdNow);
      }
    }
    if(!createdNow&&!tab.googleAuthCompatActive){
      a.syncDesktopViewport(tab,view);
    }
    if(tab.fingerprintReady){a.ensureFingerprintBinding(tab);a.startFingerprintSurface(tab,view);}
    else a.validateFingerprintSurface(tab,view);
    if(createdNow||newlyAttached)enforceTabHotWindow(TabHibernationPolicy.MAX_HOT_TABS);
  }

  /** Hibernates excess cold background tabs beyond the hot LRU window, preserving saved navigation & thumbnails. */
  void enforceTabHotWindow(int maxHotTabs){
    if(a.destroyed||a.tabs.size()<=maxHotTabs)return;
    List<TabHibernationPolicy.Entry> entries=new ArrayList<>(a.tabs.size());
    for(int i=0;i<a.tabs.size();i++){
      BrowserActivity.Tab t=a.tabs.get(i);
      boolean live=t.web!=null&&!t.web.isClosed();
      boolean busy=live&&a.files!=null&&(a.files.isDownloadingFrom(t.web)||(a.files.pending!=null&&a.files.pending.owner==t.web));
      entries.add(new TabHibernationPolicy.Entry(i,t==a.selected,live,busy,t.lastUsedMono));
    }
    List<Integer> victims=TabHibernationPolicy.selectForHibernation(entries,maxHotTabs);
    if(victims.isEmpty())return;
    for(int idx:victims){
      if(idx>=0&&idx<a.tabs.size())retire(a.tabs.get(idx));
    }
    a.fingerprintMain.removeCallbacks(reapRenderersTask);
    a.fingerprintMain.postDelayed(reapRenderersTask,600L);
  }

  void recycleTabThumbnail(BrowserActivity.Tab tab){
    if(tab==null||tab.thumbnail==null)return;
    Bitmap bmp=tab.thumbnail;
    tab.thumbnail=null;
    tab.thumbnailCapturedAt=0;
    if(!bmp.isRecycled())try{bmp.recycle();}catch(RuntimeException ignored){}
  }

  void recycleBackgroundThumbnails(){
    for(BrowserActivity.Tab tab:a.tabs){
      if(tab!=a.selected)recycleTabThumbnail(tab);
    }
  }

  void onTrimMemory(int level){
    if(a.destroyed)return;
    int budget=TabHibernationPolicy.maxHotTabsForTrimLevel(level);
    if(budget<TabHibernationPolicy.MAX_HOT_TABS){
      enforceTabHotWindow(budget);
    }
    if(TabHibernationPolicy.shouldRecycleBackgroundThumbnails(level)){
      recycleBackgroundThumbnails();
      CefriumEngine.reapIdleRenderers();
    }
  }

  void retire(BrowserActivity.Tab tab){
    if(tab.pendingThumbCapture!=null){a.fingerprintMain.removeCallbacks(tab.pendingThumbCapture);tab.pendingThumbCapture=null;}
    if(a.surfaceBinder!=null)a.surfaceBinder.cancelPendingAuthTransition(tab);
    if(a.fp!=null)a.fp.clearTabOnRetire(tab);
    ChromiumFingerprintRuntime.Prepared prepared=tab.fingerprint;tab.fingerprint=null;tab.fingerprintPolicy=null;
    CefriumBrowser view=tab.web;ChromiumRouteLease.Handle lease=tab.routeLease;tab.routeLease=null;
    if(view==null){
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      if(lease!=null)lease.close();
      return;
    }
    try{
      boolean canSerialize=!tab.loading&&!tab.failed&&tab.committedPage&&(tab.canGoBack||tab.canGoForward)&&BrowserAddressPolicy.allowed(BrowserActivity.safeUrl(view));
      tab.web=null;tab.loading=false;tab.canGoBack=false;tab.canGoForward=false;tab.committedPage=false;tab.restoringNavigation=false;tab.desktopMetricsApplied=false;tab.lastDesktopOrigin="";tab.rendererUnresponsive=false;tab.surfaceResumed=false;tab.bindingRetryCount=0;tab.lastSyncedDarkMode=null;tab.lastViewportSignature="";tab.lastZoomHost="";tab.generation++;
      a.files.unbind(view);a.permissions.onNavigation(view);
      if(!view.isClosed()){
        if(canSerialize){
          byte[] nav=null;
          try{nav=view.serializeNavigationState();}catch(RuntimeException gone){nav=null;}
          tab.savedNavigation=nav!=null&&nav.length>0?nav:null;
        }else{
          tab.savedNavigation=null;
        }
        try{view.stopLoading();view.setFocus(false);view.onPause();}catch(RuntimeException gone){}
      }
      if(prepared!=null)try{prepared.close();}catch(RuntimeException ignored){}
      try{
        FrameLayout container=view.getSurfaceContainer();
        if(container!=null&&container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      }catch(RuntimeException ignored){}
      try{view.setDialogActivity(null);}catch(RuntimeException ignored){}
      try{if(!view.isClosed())view.close();}catch(RuntimeException gone){}
    }finally{if(lease!=null)lease.close();}
  }

  void closeTab(BrowserActivity.Tab tab){
    if(!a.tabs.contains(tab))return;
    int index=a.tabs.indexOf(tab);boolean active=tab==a.selected;BrowserActivity.Tab parent=tab.openerTab;
    recycleTabThumbnail(tab);
    retire(tab);a.tabs.remove(tab);
    if(active){
      a.selected=null;
      if(a.tabs.isEmpty())newTab(BrowserPreferences.home(a));
      else if(parent!=null&&a.tabs.contains(parent))select(parent);
      else select(a.tabs.get(Math.min(index,a.tabs.size()-1)));
    }
    a.updateChrome();
    persistOpenTabs();
    a.fingerprintMain.removeCallbacks(reapRenderersTask);
    a.fingerprintMain.postDelayed(reapRenderersTask,600L);
  }

  void runBackgroundMaintenance(Context appCtx){
    try{
      thumbnailWorker.execute(()->{try{AppPrefs.maintainCache(appCtx);}catch(RuntimeException ignored){}});
    }catch(RuntimeException ignored){}
  }

  void cancelBackgroundTrim(){
    a.fingerprintMain.removeCallbacks(backgroundTrimTask);
  }

  void scheduleBackgroundTrim(){
    CefriumEngine.reapIdleRenderers();
    a.fingerprintMain.removeCallbacks(backgroundTrimTask);
    a.fingerprintMain.postDelayed(backgroundTrimTask,BrowserStabilityPolicy.BACKGROUND_HIBERNATION_DELAY_MS);
  }

  void retireAllTabs(){
    for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
      recycleTabThumbnail(tab);
      retire(tab);
    }
  }

  void shutdownWorker(){
    thumbnailWorker.shutdownNow();
  }
}
