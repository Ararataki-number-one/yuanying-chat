package local.pocketchat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Base64;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import com.cefrium.CefriumBrowser;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns tab lifecycle, selection, hot-window hibernation, tab persistence, swipe switching,
 * and reliable 3-tier thumbnail capture (CDP Page.captureScreenshot -> Window PixelCopy -> SurfaceView fallback)
 * backed by an environment-isolated disk cache in profile cacheDir.
 */
@SuppressWarnings("deprecation")
final class BrowserTabController {
  private static final int TAB_THUMB_WIDTH=TabThumbnailPolicy.TARGET_WIDTH,TAB_THUMB_HEIGHT=TabThumbnailPolicy.TARGET_HEIGHT;
  private static final int MAX_MEMORY_THUMB_KB=3*1024;
  private static final int MAX_MEMORY_THUMB_COUNT=8;
  private final LruCache<String,Bitmap> memoryThumbCache=new LruCache<String,Bitmap>(MAX_MEMORY_THUMB_KB){
    @Override protected int sizeOf(String key,Bitmap value){
      if(value==null||value.isRecycled())return 1;
      return Math.max(1,value.getAllocationByteCount()/1024);
    }
  };
  private final BrowserActivity a;
  private String lastSavedTabsSignature="";
  private boolean legacyThumbsPurged;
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
    ArrayList<String> ids=new ArrayList<>(a.tabs.size());
    ArrayList<String> titles=new ArrayList<>(a.tabs.size());
    StringBuilder sig=new StringBuilder();
    int selIdx=Math.max(0,a.tabs.indexOf(a.selected));
    sig.append(selIdx).append('|');
    for(BrowserActivity.Tab tab:a.tabs){
      if(tab.url!=null&&BrowserAddressPolicy.allowed(tab.url)){
        String ttl=tab.title==null?"":tab.title;
        urls.add(tab.url);
        ids.add(tab.thumbId);
        titles.add(ttl);
        sig.append(tab.thumbId).append('\t').append(tab.url).append('\t').append(ttl).append('\n');
      }
    }
    String nextSig=sig.toString();
    if(nextSig.equals(lastSavedTabsSignature))return;
    lastSavedTabsSignature=nextSig;
    a.library.saveTabs(a.openedEnvironment,urls,ids,titles,selIdx);
  }

  private static void setContainerAndSurfaceVisibility(View container,int visibility){
    if(container==null)return;
    if(container.getVisibility()!=visibility)container.setVisibility(visibility);
    syncChildSurfaceVisibility(container,visibility);
  }

  private static void syncChildSurfaceVisibility(View view,int visibility){
    if(view instanceof SurfaceView){
      if(view.getVisibility()!=visibility)view.setVisibility(visibility);
      return;
    }
    if(view instanceof ViewGroup){
      ViewGroup group=(ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++){
        syncChildSurfaceVisibility(group.getChildAt(i),visibility);
      }
    }
  }

  void select(BrowserActivity.Tab tab){
    if(a.selected==tab)return;
    a.exitFullscreenMode();a.closeFind();a.setTopBarAutoHidden(false);a.invalidateFingerprintObservation();
    a.lastProgressValue=-1;
    if(a.selected!=null){
      BrowserActivity.Tab leaving=a.selected;
      cancelScheduledThumbCaptures(leaving);
      if(leaving.thumbnailCapturing)leaving.thumbnailEpoch++;
      a.retireFingerprintBinding(leaving);
      if(leaving.web!=null&&!leaving.web.isClosed()){
        a.viewport.onTabDeselected(leaving);
        a.files.cancelFor(leaving.web);a.permissions.onNavigation(leaving.web);
        if(a.surfaceBinder!=null)a.surfaceBinder.pauseTabSurface(leaving,leaving.web);
        try{
          setContainerAndSurfaceVisibility(leaving.web.getSurfaceContainer(),View.GONE);
        }catch(RuntimeException ignored){}
      }
    }
    a.selected=tab;
    if(a.selected!=null)a.selected.lastUsedMono=SystemClock.elapsedRealtime();
    showSelected();a.updateChrome();persistOpenTabs();
  }

  /** Scales a raw webpage bitmap preserving 100% horizontal width and true portrait aspect ratio (RGB_565). */
  static Bitmap downscaleTabThumbnail(Bitmap raw){
    if(raw==null||raw.isRecycled())return null;
    int sw=raw.getWidth(),sh=raw.getHeight();
    if(sw<=2||sh<=2)return null;
    try{
      int[] geom=TabThumbnailPolicy.computeThumbnailGeometry(sw,sh);
      int cropH=geom[0],targetW=geom[1],targetH=geom[2];
      Bitmap out=Bitmap.createBitmap(targetW,targetH,Bitmap.Config.RGB_565);
      Canvas canvas=new Canvas(out);
      Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
      canvas.drawBitmap(raw,new Rect(0,0,sw,cropH),new Rect(0,0,targetW,targetH),paint);
      return out;
    }catch(RuntimeException|OutOfMemoryError ignored){
      return null;
    }
  }

  private static boolean hasMeaningfulBitmap(Bitmap bmp){
    if(bmp==null||bmp.isRecycled())return false;
    int w=bmp.getWidth(),h=bmp.getHeight();
    if(w<8||h<8)return false;
    int cols=6,rows=5;
    int[] samples=new int[cols*rows];
    int idx=0;
    for(int r=0;r<rows;r++){
      int y=Math.min(h-1,Math.max(0,(int)(((r+0.5d)*h)/rows)));
      for(int c=0;c<cols;c++){
        int x=Math.min(w-1,Math.max(0,(int)(((c+0.5d)*w)/cols)));
        samples[idx++]=bmp.getPixel(x,y);
      }
    }
    return TabThumbnailPolicy.hasMeaningfulVisualContent(samples);
  }

  private File thumbCacheDir(){
    File base=Profiles.context(a,Profiles.slot(a)).getCacheDir();
    return new File(base,"tab-thumbs");
  }

  private String memoryThumbKey(EnvironmentSpec.Identity env,String tabId,String url){
    if(env==null||tabId==null||url==null)return "";
    return TabThumbnailPolicy.cacheFileName(env.environmentId,env.generation,tabId,url);
  }

  private Bitmap getMemoryThumb(String key){
    if(key==null||key.isEmpty())return null;
    Bitmap cached=memoryThumbCache.get(key);
    if(cached!=null&&cached.isRecycled()){
      memoryThumbCache.remove(key);
      return null;
    }
    return cached;
  }

  private void putMemoryThumb(String key,Bitmap bmp){
    if(key==null||key.isEmpty()||bmp==null||bmp.isRecycled())return;
    synchronized(memoryThumbCache){
      if(memoryThumbCache.get(key)==null){
        java.util.Map<String,Bitmap> snap=memoryThumbCache.snapshot();
        int excess=snap.size()-(MAX_MEMORY_THUMB_COUNT-1);
        if(excess>0){
          java.util.Iterator<String> it=snap.keySet().iterator();
          while(excess-->0&&it.hasNext())memoryThumbCache.remove(it.next());
        }
      }
      memoryThumbCache.put(key,bmp);
    }
  }

  private void removeMemoryThumb(EnvironmentSpec.Identity env,String tabId,String url){
    String key=memoryThumbKey(env,tabId,url);
    if(!key.isEmpty())memoryThumbCache.remove(key);
  }

  private File thumbCacheFile(EnvironmentSpec.Identity env,String tabId,String url){
    if(env==null)return null;
    String name=TabThumbnailPolicy.cacheFileName(env.environmentId,env.generation,tabId,url);
    if(name.isEmpty())return null;
    return new File(thumbCacheDir(),name);
  }

  private void purgeLegacyDiskThumbnailsOnWorker(){
    File dir=thumbCacheDir();
    if(!dir.isDirectory())return;
    File[] files=dir.listFiles();
    if(files==null)return;
    for(File f:files){
      if(f!=null&&f.isFile()&&TabThumbnailPolicy.isLegacyCacheFile(f.getName())){
        try{f.delete();}catch(RuntimeException ignored){}
      }
    }
  }

  private void ensureLegacyDiskThumbnailsPurged(){
    if(legacyThumbsPurged)return;
    legacyThumbsPurged=true;
    try{
      thumbnailWorker.execute(this::purgeLegacyDiskThumbnailsOnWorker);
    }catch(RejectedExecutionException ignored){}
  }

  private void saveDiskThumbnailAsync(EnvironmentSpec.Identity env,String tabId,String url,Bitmap bmp){
    if(env==null||bmp==null||bmp.isRecycled())return;
    ensureLegacyDiskThumbnailsPurged();
    try{
      thumbnailWorker.execute(()->saveDiskThumbnailOnWorker(env,tabId,url,bmp));
    }catch(RejectedExecutionException ignored){}
  }

  private void saveDiskThumbnailOnWorker(EnvironmentSpec.Identity env,String tabId,String url,Bitmap bmp){
    if(env==null||bmp==null||bmp.isRecycled())return;
    File target=thumbCacheFile(env,tabId,url);
    if(target==null)return;
    try{
      File dir=target.getParentFile();
      if(dir!=null&&!dir.isDirectory())dir.mkdirs();
      File tmp=new File(dir,target.getName()+".tmp");
      try(FileOutputStream out=new FileOutputStream(tmp)){
        if(!bmp.compress(Bitmap.CompressFormat.JPEG,TabThumbnailPolicy.JPEG_QUALITY,out)){
          tmp.delete();
          return;
        }
      }
      if(!tmp.renameTo(target)){
        try(FileOutputStream out=new FileOutputStream(target)){
          bmp.compress(Bitmap.CompressFormat.JPEG,TabThumbnailPolicy.JPEG_QUALITY,out);
        }
        tmp.delete();
      }
      pruneDiskThumbnails(dir);
    }catch(Exception ignored){}
  }

  private static void pruneDiskThumbnails(File dir){
    if(dir==null||!dir.isDirectory())return;
    File[] files=dir.listFiles((d,name)->name!=null&&name.endsWith(".jpg"));
    if(files==null||files.length<=TabThumbnailPolicy.MAX_DISK_FILES)return;
    Arrays.sort(files,Comparator.comparingLong(File::lastModified));
    int excess=files.length-TabThumbnailPolicy.MAX_DISK_FILES;
    for(int i=0;i<excess;i++){
      try{files[i].delete();}catch(RuntimeException ignored){}
    }
  }

  private void deleteDiskThumbnailIfUnused(String tabId,String url){
    String canonical=TabThumbnailPolicy.canonicalCacheUrl(url);
    if(canonical.isEmpty()||a.openedEnvironment==null)return;
    final EnvironmentSpec.Identity env=a.openedEnvironment;
    try{
      thumbnailWorker.execute(()->{
        File f=thumbCacheFile(env,tabId,canonical);
        if(f!=null&&f.isFile())try{f.delete();}catch(RuntimeException ignored){}
      });
    }catch(RejectedExecutionException ignored){}
  }

  /** Cancels pending/in-flight captures and drops any previous-site preview on cross-origin navigation. */
  void invalidateTabThumbnailForNavigation(BrowserActivity.Tab tab){
    if(tab==null)return;
    cancelScheduledThumbCaptures(tab);
    removeMemoryThumb(a.openedEnvironment,tab.thumbId,tab.thumbnailUrl);
    tab.thumbnailEpoch++;
    tab.thumbnail=null;
    tab.thumbnailUrl="";
    tab.thumbnailCapturedAt=0;
  }

  /** Loads an isolated per-environment, per-tab thumbnail (memory LRU first, disk off-main fallback). */
  void loadCachedThumbnailAsync(BrowserActivity.Tab tab,Runnable onLoaded){
    if(a.destroyed||tab==null||!a.tabs.contains(tab)){if(onLoaded!=null)onLoaded.run();return;}
    ensureLegacyDiskThumbnailsPurged();
    if(tab.thumbnail!=null&&!tab.thumbnail.isRecycled()
        &&TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,tab.thumbnailUrl)){
      if(onLoaded!=null)onLoaded.run();
      return;
    }
    final EnvironmentSpec.Identity env=a.openedEnvironment;
    final String tabId=tab.thumbId;
    final String requestedUrl=TabThumbnailPolicy.canonicalCacheUrl(tab.url);
    final long capturedEpoch=tab.thumbnailEpoch;
    if(env==null||requestedUrl.isEmpty()){
      if(onLoaded!=null)onLoaded.run();
      return;
    }
    final String memKey=memoryThumbKey(env,tabId,requestedUrl);
    Bitmap memHit=getMemoryThumb(memKey);
    if(memHit!=null){
      tab.thumbnail=memHit;
      tab.thumbnailUrl=requestedUrl;
      if(onLoaded!=null)onLoaded.run();
      return;
    }
    try{
      thumbnailWorker.execute(()->{
        Bitmap loaded=null;
        try{
          File f=thumbCacheFile(env,tabId,requestedUrl);
          if(f!=null&&f.isFile()&&f.length()>64&&f.length()<1024*1024){
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inPreferredConfig=Bitmap.Config.RGB_565;
            Bitmap decoded=BitmapFactory.decodeFile(f.getAbsolutePath(),opts);
            if(decoded!=null&&!decoded.isRecycled()&&hasMeaningfulBitmap(decoded)){
              loaded=decoded;
              try{f.setLastModified(System.currentTimeMillis());}catch(RuntimeException ignored){}
            }else if(decoded!=null&&!decoded.isRecycled()){
              try{decoded.recycle();}catch(RuntimeException ignored){}
            }
          }
        }catch(RuntimeException|OutOfMemoryError ignored){}
        final Bitmap result=loaded;
        if(result!=null&&!result.isRecycled())putMemoryThumb(memKey,result);
        a.fingerprintMain.post(()->{
          if(!a.destroyed&&a.tabs.contains(tab)&&result!=null&&!result.isRecycled()
              &&tab.thumbnailEpoch==capturedEpoch
              &&TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,requestedUrl)
              &&(tab.thumbnail==null||tab.thumbnail.isRecycled()||!TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,tab.thumbnailUrl))){
            tab.thumbnail=result;
            tab.thumbnailUrl=requestedUrl;
          }
          if(onLoaded!=null&&!a.destroyed)onLoaded.run();
        });
      });
    }catch(RejectedExecutionException closed){
      if(onLoaded!=null)onLoaded.run();
    }
  }

  void cancelScheduledThumbCaptures(BrowserActivity.Tab tab){
    if(tab==null)return;
    if(tab.pendingThumbCapture!=null){a.fingerprintMain.removeCallbacks(tab.pendingThumbCapture);tab.pendingThumbCapture=null;}
    if(tab.pendingThumbSettledCapture!=null){a.fingerprintMain.removeCallbacks(tab.pendingThumbSettledCapture);tab.pendingThumbSettledCapture=null;}
  }

  /** Schedules an initial fast capture + a settled SPA capture (for ChatGPT/Claude/Gemini/Antigravity hydration). */
  void schedulePageSettledCaptures(BrowserActivity.Tab tab){
    if(a.destroyed||tab==null||tab!=a.selected||!a.foreground)return;
    if(tab.scheduledDocument==tab.generation&&java.util.Objects.equals(tab.scheduledUrl,tab.url)
        &&tab.pendingThumbSettledCapture!=null)return;
    cancelScheduledThumbCaptures(tab);
    tab.scheduledDocument=tab.generation;tab.scheduledUrl=tab.url;
    final long document=tab.generation;
    final String expectedUrl=tab.url;
    Runnable fastTask=()->{
      tab.pendingThumbCapture=null;
      if(!a.destroyed&&a.foreground&&a.selected==tab&&!tab.loading&&!tab.failed&&document==tab.generation
          &&TabThumbnailPolicy.acceptsCapturedUrl(tab.url,expectedUrl)
          &&(a.viewport==null||!a.viewport.imeAnimating)){
        captureTabThumbnail(tab,true,null);
      }
    };
    Runnable settledTask=()->{
      tab.pendingThumbSettledCapture=null;
      if(!a.destroyed&&a.foreground&&a.selected==tab&&!tab.loading&&!tab.failed&&document==tab.generation
          &&TabThumbnailPolicy.acceptsCapturedUrl(tab.url,expectedUrl)
          &&(a.viewport==null||!a.viewport.imeAnimating)){
        captureTabThumbnail(tab,true,null);
      }
    };
    tab.pendingThumbCapture=fastTask;
    tab.pendingThumbSettledCapture=settledTask;
    a.fingerprintMain.postDelayed(fastTask,650L);
    a.fingerprintMain.postDelayed(settledTask,2300L);
  }

  /** Debounced refresh when an SPA updates URL/title in-place without triggering a full page load. */
  void scheduleDebouncedAutoCapture(BrowserActivity.Tab tab,long delayMs){
    if(a.destroyed||tab==null||tab!=a.selected||!a.foreground||tab.loading||tab.failed)return;
    if(tab.pendingThumbCapture!=null)a.fingerprintMain.removeCallbacks(tab.pendingThumbCapture);
    final String expectedUrl=tab.url;
    Runnable task=()->{
      tab.pendingThumbCapture=null;
      if(!a.destroyed&&a.foreground&&a.selected==tab&&!tab.loading&&!tab.failed
          &&TabThumbnailPolicy.acceptsCapturedUrl(tab.url,expectedUrl)
          &&(a.viewport==null||!a.viewport.imeAnimating)){
        captureTabThumbnail(tab,true,null);
      }
    };
    tab.pendingThumbCapture=task;
    a.fingerprintMain.postDelayed(task,Math.max(300L,delayMs));
  }

  private boolean isWindowSecure(){
    Window w=a.getWindow();
    if(w==null)return false;
    return (w.getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;
  }

  private static Bitmap decodeAndScaleJpegBytes(byte[] encoded){
    if(encoded==null||encoded.length<32)return null;
    try{
      BitmapFactory.Options bounds=new BitmapFactory.Options();
      bounds.inJustDecodeBounds=true;
      BitmapFactory.decodeByteArray(encoded,0,encoded.length,bounds);
      if(bounds.outWidth<=2||bounds.outHeight<=2)return null;
      BitmapFactory.Options opts=new BitmapFactory.Options();
      opts.inSampleSize=TabThumbnailPolicy.computeDecodeSampleSize(
          bounds.outWidth,bounds.outHeight,TAB_THUMB_WIDTH,TAB_THUMB_HEIGHT);
      opts.inPreferredConfig=Bitmap.Config.RGB_565;
      Bitmap decoded=BitmapFactory.decodeByteArray(encoded,0,encoded.length,opts);
      if(decoded==null||decoded.isRecycled())return null;
      try{
        return downscaleTabThumbnail(decoded);
      }finally{
        if(!decoded.isRecycled())try{decoded.recycle();}catch(RuntimeException ignored){}
      }
    }catch(RuntimeException|OutOfMemoryError ignored){
      return null;
    }
  }

  private void flushThumbWaiters(BrowserActivity.Tab tab){
    if(tab.thumbWaiters.isEmpty())return;
    List<Runnable> callbacks=new ArrayList<>(tab.thumbWaiters);
    tab.thumbWaiters.clear();
    if(a.destroyed)return;
    for(Runnable cb:callbacks){
      if(cb!=null)try{cb.run();}catch(RuntimeException ignored){}
    }
  }

  /**
   * Asynchronously captures and caches a compact visual preview for a live Chromium tab.
   * Uses a 3-tier pipeline so Android 10–16 SurfaceControl devices and FLAG_SECURE windows always work:
   *   1) Chromium native DevTools Page.captureScreenshot (Viz CopyOutputRequest, works under SurfaceControl & Dialogs & FLAG_SECURE)
   *   2) Activity Window PixelCopy on content bounds (composites child SurfaceControl layers without Dialog overlays)
   *   3) CefriumBrowser.captureBitmap legacy SurfaceView fallback
   */
  void captureTabThumbnail(BrowserActivity.Tab tab,boolean force,Runnable onUpdated){
    if(a.destroyed||tab==null||!a.tabs.contains(tab)){if(onUpdated!=null)onUpdated.run();return;}
    CefriumBrowser view=tab.web;
    if(view==null||view.isClosed()){if(onUpdated!=null)onUpdated.run();return;}
    String liveUrl=BrowserActivity.safeUrl(view);
    if(!TabThumbnailPolicy.canCaptureLiveSurface(tab.url,liveUrl,tab.committedPage,tab.failed)){
      if(onUpdated!=null)onUpdated.run();
      return;
    }
    long now=SystemClock.elapsedRealtime();
    if(!force&&tab.thumbnail!=null&&!tab.thumbnail.isRecycled()
        &&TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,tab.thumbnailUrl)
        &&now-tab.thumbnailCapturedAt<TabThumbnailPolicy.MIN_RECAPTURE_INTERVAL_MS){
      if(onUpdated!=null)onUpdated.run();return;
    }
    if(tab.thumbnailCapturing){
      if(onUpdated!=null)tab.thumbWaiters.add(onUpdated);
      return;
    }
    tab.thumbnailCapturing=true;
    if(onUpdated!=null)tab.thumbWaiters.add(onUpdated);
    final String capturedUrl=TabThumbnailPolicy.canonicalCacheUrl(liveUrl);
    final String tabId=tab.thumbId;
    final long capturedEpoch=tab.thumbnailEpoch;
    final long capturedNavGen=tab.generation;
    final EnvironmentSpec.Identity env=a.openedEnvironment;
    final AtomicBoolean finished=new AtomicBoolean(false);
    final Runnable[] safetyRef={null};

    final java.util.function.Consumer<Bitmap> complete=result->{
      if(!finished.compareAndSet(false,true))return;
      a.fingerprintMain.post(()->{
        if(safetyRef[0]!=null)a.fingerprintMain.removeCallbacks(safetyRef[0]);
        tab.thumbnailCapturing=false;
        boolean stillValid=!a.destroyed&&a.tabs.contains(tab)&&tab.web==view
            &&tab.thumbnailEpoch==capturedEpoch&&tab.generation==capturedNavGen
            &&result!=null&&!result.isRecycled()
            &&TabThumbnailPolicy.canCaptureLiveSurface(tab.url,BrowserActivity.safeUrl(view),tab.committedPage,tab.failed)
            &&TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,capturedUrl);
        if(stillValid){
          tab.thumbnail=result;
          tab.thumbnailUrl=capturedUrl;
          tab.thumbnailCapturedAt=SystemClock.elapsedRealtime();
          putMemoryThumb(memoryThumbKey(env,tabId,capturedUrl),result);
          saveDiskThumbnailAsync(env,tabId,capturedUrl,result);
        }
        flushThumbWaiters(tab);
      });
    };

    Runnable safetyReset=()->complete.accept(null);
    safetyRef[0]=safetyReset;
    a.fingerprintMain.postDelayed(safetyReset,TabThumbnailPolicy.OVERALL_TIMEOUT_MS);

    // Tier 3: legacy CefriumBrowser SurfaceView PixelCopy fallback (strictly for the visible active tab)
    final Runnable runTier3=()->{
      if(finished.get()||a.destroyed||view.isClosed()||tab.thumbnailEpoch!=capturedEpoch||tab.generation!=capturedNavGen){
        complete.accept(null);return;
      }
      FrameLayout surfaceContainer=null;
      try{surfaceContainer=view.getSurfaceContainer();}catch(RuntimeException ignored){}
      boolean eligible=TabThumbnailPolicy.canUseSurfaceViewCapture(
          tab==a.selected,tab.committedPage,tab.loading,tab.failed,tab.surfaceResumed)
          &&surfaceContainer!=null&&surfaceContainer.getParent()==a.content&&surfaceContainer.getVisibility()==View.VISIBLE
          &&TabThumbnailPolicy.canCaptureLiveSurface(tab.url,BrowserActivity.safeUrl(view),tab.committedPage,tab.failed);
      if(!eligible){complete.accept(null);return;}
      try{
        view.captureBitmap(raw->{
          if(finished.get()||a.destroyed||raw==null||raw.isRecycled()){
            if(raw!=null&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
            complete.accept(null);
            return;
          }
          try{
            thumbnailWorker.execute(()->{
              Bitmap scaled=null;
              try{
                if(!a.destroyed&&!finished.get()){
                  Bitmap candidate=downscaleTabThumbnail(raw);
                  if(candidate!=null&&hasMeaningfulBitmap(candidate)){
                    scaled=candidate;
                  }else if(candidate!=null&&!candidate.isRecycled()){
                    try{candidate.recycle();}catch(RuntimeException ignored){}
                  }
                }
              }finally{
                if(raw!=scaled&&!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
              }
              complete.accept(scaled);
            });
          }catch(RejectedExecutionException closed){
            if(!raw.isRecycled())try{raw.recycle();}catch(RuntimeException ignored){}
            complete.accept(null);
          }
        });
      }catch(RuntimeException ignored){
        complete.accept(null);
      }
    };

    // Tier 2: Activity Window PixelCopy cropped to a.content (strictly for a settled, committed active tab)
    final Runnable runTier2=()->{
      if(finished.get()||a.destroyed||view.isClosed()||tab.thumbnailEpoch!=capturedEpoch||tab.generation!=capturedNavGen){
        complete.accept(null);return;
      }
      Window window=a.getWindow();
      FrameLayout surfaceContainer=null;
      try{surfaceContainer=view.getSurfaceContainer();}catch(RuntimeException ignored){}
      boolean startStageVisible=a.startStage!=null&&a.startStage.getVisibility()==View.VISIBLE;
      long shownAgeMs=tab.surfaceShownMono>0?Math.max(0L,SystemClock.elapsedRealtime()-tab.surfaceShownMono):0L;
      boolean eligible=TabThumbnailPolicy.canUseWindowPixelCopy(
          tab==a.selected,a.foreground,isWindowSecure(),startStageVisible,
          tab.committedPage,tab.loading,tab.failed,tab.surfaceResumed,shownAgeMs)
          &&window!=null&&a.content!=null&&a.content.getVisibility()==View.VISIBLE
          &&a.content.getWidth()>4&&a.content.getHeight()>4
          &&surfaceContainer!=null&&surfaceContainer.getParent()==a.content&&surfaceContainer.getVisibility()==View.VISIBLE
          &&TabThumbnailPolicy.canCaptureLiveSurface(tab.url,BrowserActivity.safeUrl(view),tab.committedPage,tab.failed);
      if(!eligible){runTier3.run();return;}
      try{
        View decor=window.getDecorView();
        int decorW=decor.getWidth(),decorH=decor.getHeight();
        int[] loc=new int[2];
        a.content.getLocationInWindow(loc);
        int left=Math.max(0,loc[0]);
        int top=Math.max(0,loc[1]);
        int right=Math.min(decorW,loc[0]+a.content.getWidth());
        int bottom=Math.min(decorH,loc[1]+a.content.getHeight());
        int cw=right-left,ch=bottom-top;
        if(cw<=4||ch<=4){runTier3.run();return;}
        int[] geom=TabThumbnailPolicy.computeThumbnailGeometry(cw,ch);
        int cropH=geom[0],outW=geom[1],outH=geom[2];
        Rect srcRect=new Rect(left,top,right,top+Math.min(ch,cropH));
        final Bitmap dest=Bitmap.createBitmap(outW,outH,Bitmap.Config.ARGB_8888);
        PixelCopy.request(window,srcRect,dest,copyResult->{
          if(finished.get()||a.destroyed||copyResult!=PixelCopy.SUCCESS){
            if(!dest.isRecycled())try{dest.recycle();}catch(RuntimeException ignored){}
            runTier3.run();
            return;
          }
          try{
            thumbnailWorker.execute(()->{
              Bitmap compact=null;
              try{
                if(!a.destroyed&&!finished.get()){
                  Bitmap candidate=downscaleTabThumbnail(dest);
                  if(candidate!=null&&hasMeaningfulBitmap(candidate)){
                    compact=candidate;
                  }else if(candidate!=null&&!candidate.isRecycled()){
                    try{candidate.recycle();}catch(RuntimeException ignored){}
                  }
                }
              }finally{
                if(dest!=compact&&!dest.isRecycled())try{dest.recycle();}catch(RuntimeException ignored){}
              }
              if(compact!=null)complete.accept(compact);
              else a.fingerprintMain.post(runTier3);
            });
          }catch(RejectedExecutionException closed){
            if(!dest.isRecycled())try{dest.recycle();}catch(RuntimeException ignored){}
            complete.accept(null);
          }
        },a.fingerprintMain);
      }catch(RuntimeException|OutOfMemoryError ignored){
        runTier3.run();
      }
    };

    // Tier 1: Chromium native CDP Page.captureScreenshot (Viz CopyOutputRequest, bound directly to this tab's WebContents)
    final AtomicBoolean cdpSettled=new AtomicBoolean(false);
    final Runnable cdpTimeout=()->{
      if(cdpSettled.compareAndSet(false,true)&&!finished.get()){
        runTier2.run();
      }
    };
    a.fingerprintMain.postDelayed(cdpTimeout,TabThumbnailPolicy.CDP_TIMEOUT_MS);
    try{
      view.executeDevToolsMethod(TabThumbnailPolicy.CDP_CAPTURE_METHOD,TabThumbnailPolicy.CDP_CAPTURE_PARAMS,(ok,resultJson)->{
        if(!cdpSettled.compareAndSet(false,true))return;
        a.fingerprintMain.removeCallbacks(cdpTimeout);
        if(finished.get()||a.destroyed)return;
        if(!ok||resultJson==null||resultJson.isEmpty()){
          a.fingerprintMain.post(runTier2);
          return;
        }
        try{
          thumbnailWorker.execute(()->{
            Bitmap scaled=null;
            try{
              if(!a.destroyed&&!finished.get()){
                String b64=TabThumbnailPolicy.extractCdpScreenshotBase64(resultJson);
                if(!b64.isEmpty()){
                  byte[] jpeg=Base64.decode(b64,Base64.DEFAULT);
                  Bitmap candidate=decodeAndScaleJpegBytes(jpeg);
                  if(candidate!=null&&hasMeaningfulBitmap(candidate)){
                    scaled=candidate;
                  }else if(candidate!=null&&!candidate.isRecycled()){
                    try{candidate.recycle();}catch(RuntimeException ignored){}
                  }
                }
              }
            }catch(IllegalArgumentException|OutOfMemoryError ignored){}
            if(scaled!=null)complete.accept(scaled);
            else a.fingerprintMain.post(runTier2);
          });
        }catch(RejectedExecutionException closed){
          complete.accept(null);
        }
      });
    }catch(RuntimeException ignored){
      if(cdpSettled.compareAndSet(false,true)){
        a.fingerprintMain.removeCallbacks(cdpTimeout);
        runTier2.run();
      }
    }
  }

  void showSelected(){
    if(a.selected==null||a.runtime==null||!a.runtime.allowed())return;
    if(a.fp==null||!a.fp.readyForSurface()){a.message(a.fp==null?"正在校验独立 Chromium 环境…":a.fp.pendingReason());return;}
    if(!a.selected.fingerprintError.isEmpty()){a.message(a.selected.fingerprintError);return;}
    BrowserActivity.Tab tab=a.selected;
    tab.lastUsedMono=SystemClock.elapsedRealtime();
    boolean createdNow=tab.web==null;
    if(createdNow)a.createSurface(tab);
    CefriumBrowser view=tab.web;if(view==null||view.isClosed())return;
    FrameLayout container=view.getSurfaceContainer();
    for(int i=0;i<a.content.getChildCount();i++){
      View child=a.content.getChildAt(i);
      if(child!=container)setContainerAndSurfaceVisibility(child,View.GONE);
    }
    boolean newlyAttached=container.getParent()!=a.content;
    if(newlyAttached){
      if(container.getParent() instanceof ViewGroup)((ViewGroup)container.getParent()).removeView(container);
      a.content.addView(container,new FrameLayout.LayoutParams(-1,-1));
    }
    boolean becameVisible=newlyAttached||container.getVisibility()!=View.VISIBLE;
    setContainerAndSurfaceVisibility(container,View.VISIBLE);
    container.bringToFront();
    if(becameVisible||tab.surfaceShownMono==0L)tab.surfaceShownMono=SystemClock.elapsedRealtime();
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
    if(tab==null)return;
    // Drop strong reference so NativeAllocationRegistry frees native pixels safely without risking
    // Canvas drawing a recycled bitmap while a sheet transition animates out.
    tab.thumbnailEpoch++;
    tab.thumbnail=null;
    tab.thumbnailUrl="";
    tab.thumbnailCapturedAt=0;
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
      memoryThumbCache.evictAll();
      recycleBackgroundThumbnails();
      CefriumEngine.reapIdleRenderers();
    }
  }

  void retire(BrowserActivity.Tab tab){
    cancelScheduledThumbCaptures(tab);
    tab.thumbWaiters.clear();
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
      tab.web=null;tab.loading=false;tab.canGoBack=false;tab.canGoForward=false;tab.committedPage=false;tab.restoringNavigation=false;tab.desktopMetricsApplied=false;tab.lastDesktopOrigin="";tab.rendererUnresponsive=false;tab.surfaceResumed=false;tab.scrollListenerAttached=false;tab.bindingRetryCount=0;tab.lastSyncedDarkMode=null;tab.lastViewportSignature="";tab.lastZoomHost="";tab.generation++;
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
    if(tab==null)return;
    closeTabs(java.util.Collections.singletonList(tab));
  }

  /** Atomically closes one or more tabs in a single selection/persistence/reap cycle. */
  int closeTabs(java.util.Collection<BrowserActivity.Tab> targets){
    if(targets==null||targets.isEmpty())return 0;
    java.util.Set<BrowserActivity.Tab> targetSet=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    for(BrowserActivity.Tab t:targets)if(t!=null)targetSet.add(t);
    List<BrowserActivity.Tab> toClose=new ArrayList<>();
    for(BrowserActivity.Tab existing:a.tabs){
      if(targetSet.contains(existing))toClose.add(existing);
    }
    if(toClose.isEmpty())return 0;

    boolean removedActive=a.selected!=null&&targetSet.contains(a.selected);
    int activeIdx=a.selected!=null?a.tabs.indexOf(a.selected):0;
    BrowserActivity.Tab activeParent=a.selected!=null?a.selected.openerTab:null;
    List<String[]> closedEntries=new ArrayList<>(toClose.size());
    for(BrowserActivity.Tab tab:toClose){
      closedEntries.add(new String[]{tab.thumbId,tab.url});
      removeMemoryThumb(a.openedEnvironment,tab.thumbId,tab.thumbnailUrl);
      removeMemoryThumb(a.openedEnvironment,tab.thumbId,tab.url);
      recycleTabThumbnail(tab);
      retire(tab);
      a.tabs.remove(tab);
    }
    for(String[] closed:closedEntries)deleteDiskThumbnailIfUnused(closed[0],closed[1]);

    if(a.tabs.isEmpty()){
      a.selected=null;
      newTab(BrowserPreferences.home(a));
    }else if(removedActive){
      a.selected=null;
      if(activeParent!=null&&a.tabs.contains(activeParent))select(activeParent);
      else select(a.tabs.get(Math.min(Math.max(0,activeIdx),a.tabs.size()-1)));
    }
    a.updateChrome();
    persistOpenTabs();
    a.fingerprintMain.removeCallbacks(reapRenderersTask);
    a.fingerprintMain.postDelayed(reapRenderersTask,600L);
    return toClose.size();
  }

  void runBackgroundMaintenance(Context appCtx){
    ensureLegacyDiskThumbnailsPurged();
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
    memoryThumbCache.evictAll();
    for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
      recycleTabThumbnail(tab);
      retire(tab);
    }
  }

  void shutdownWorker(){
    memoryThumbCache.evictAll();
    thumbnailWorker.shutdownNow();
  }
}
