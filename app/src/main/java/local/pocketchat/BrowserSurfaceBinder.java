package local.pocketchat;

import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumChromeClient;
import com.cefrium.CefriumContextMenu;
import com.cefrium.CefriumFileChooserCallback;
import com.cefrium.CefriumFileChooserParams;
import com.cefrium.CefriumJsDialogType;
import com.cefrium.CefriumLoadError;
import com.cefrium.CefriumNavigationClient;
import com.cefrium.CefriumNavigationRequest;
import com.cefrium.CefriumPermissionRequest;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumRendererTerminationStatus;
import com.cefrium.CefriumResourceInterceptor;
import com.cefrium.CefriumSslError;
import java.util.ArrayList;
import java.util.List;
import org.chromium.cc.mojom.RootScrollOffsetUpdateFrequency;
import org.chromium.components.embedder_support.view.ContentView;
import org.chromium.content_public.browser.GestureListenerManager;
import org.chromium.content_public.browser.GestureStateListener;
import org.chromium.content_public.browser.WebContents;

/**
 * Owns Chromium surface creation, fail-closed resource interception, navigation/chrome client wiring,
 * deferred Google Auth identity transitions, and surface focus/pause/resume lifecycle for BrowserActivity.
 */
@SuppressWarnings("deprecation")
final class BrowserSurfaceBinder {
  private final BrowserActivity a;
  private boolean stagedCookiesChecked;

  BrowserSurfaceBinder(BrowserActivity activity){
    this.a=activity;
  }

  void cancelPendingAuthTransition(BrowserActivity.Tab tab){
    if(tab!=null&&tab.pendingAuthTransition!=null){
      a.fingerprintMain.removeCallbacks(tab.pendingAuthTransition);
      tab.pendingAuthTransition=null;
    }
  }

  /**
   * Executes Google Auth UA/Client-Hints switching asynchronously on the main looper so
   * CefriumBrowser.setUserAgentOverride is never called synchronously inside Chromium's
   * NavigationThrottle (onBeforeNavigate) or navigation-commit callbacks.
   */
  void scheduleDeferredGoogleAuthNavigation(BrowserActivity.Tab tab,CefriumBrowser source,String url,boolean reloadUrl){
    if(a.destroyed||tab==null||source==null||url==null||url.isEmpty())return;
    cancelPendingAuthTransition(tab);
    final long navGen=tab.generation;
    final Runnable task=new Runnable(){
      @Override public void run(){
        if(tab.pendingAuthTransition==this)tab.pendingAuthTransition=null;
        if(a.destroyed||!a.live(tab,source)||tab.generation!=navGen)return;
        if(reloadUrl){
          if(!a.fingerprintTraffic(tab,source)||!BrowserAddressPolicy.allowed(url))return;
          if(!BrowserStabilityPolicy.sameOrigin(tab.url,url)&&a.tabController!=null){
            a.tabController.invalidateTabThumbnailForNavigation(tab);
          }
          tab.url=url;
          tab.committedPage=false;
          tab.lastDesktopOrigin="";
          tab.lastViewportSignature="";
          tab.lastZoomHost="";
          syncGoogleAuthCompat(tab,source,url);
          tab.loading=true;
          tab.failed=false;
          try{source.loadUrl(url);}catch(RuntimeException ignored){}
          if(tab==a.selected)a.updateChrome();
          return;
        }
        tab.lastDesktopOrigin="";
        tab.lastViewportSignature="";
        tab.lastZoomHost="";
        syncGoogleAuthCompat(tab,source,url);
        if(!tab.googleAuthCompatActive)a.syncDesktopViewport(tab,source,true);
      }
    };
    tab.pendingAuthTransition=task;
    a.fingerprintMain.post(task);
  }

  void syncGoogleAuthCompat(BrowserActivity.Tab tab,CefriumBrowser view,String url){
    if(a.destroyed||tab==null||view==null||view.isClosed()||a.fp==null||a.fp.spec==null||a.fp.state==null)return;
    boolean want=GoogleAuthCompatPolicy.isGoogleAuthUrl(url);
    if(want==tab.googleAuthCompatActive)return;
    tab.googleAuthCompatActive=want;
    tab.lastViewportSignature="";
    tab.lastZoomHost="";
    if(want){
      tab.desktopMetricsApplied=false;
      tab.lastDesktopOrigin="";
      ChromiumFingerprintRuntime.applyGoogleAuthIdentity(view,a.fp.spec,a.fp.currentExitCountryCode(),a.fp.currentAppLanguage());
    }else{
      double[] coords=a.fp.currentExitCoordinates();
      ChromiumFingerprintRuntime.restoreEnvironmentIdentity(
          view,a.runtime==null?null:a.runtime.profile(),a.fp.spec,a.fp.state.seed,
          a.fp.currentExitCountryCode(),a.fp.currentExitTimezone(),
          coords!=null?coords[0]:Double.NaN,coords!=null?coords[1]:Double.NaN,a.fp.currentAppLanguage());
      if(tab.desktop)a.applyDesktopPresentation(tab,view,true,false,false,null);
    }
  }

  private static View findFocusableSurfaceChild(ViewGroup group){
    for(int i=group.getChildCount()-1;i>=0;i--){
      View child=group.getChildAt(i);
      if(child==null||child.getVisibility()!=View.VISIBLE)continue;
      if(child.isFocusable())return child;
      if(child instanceof ViewGroup){
        View nested=findFocusableSurfaceChild((ViewGroup)child);
        if(nested!=null)return nested;
      }
    }
    return null;
  }

  void focusWebSurface(CefriumBrowser view){
    if(a.destroyed||view==null||view.isClosed())return;
    if(a.findBar!=null&&a.findBar.getVisibility()==View.VISIBLE)return;
    try{
      if(a.findText!=null&&a.findText.hasFocus())a.findText.clearFocus();
      FrameLayout container=view.getSurfaceContainer();
      if(container!=null){
        View target=findFocusableSurfaceChild(container);
        if(target!=null){
          if(!target.hasFocus())target.requestFocus();
        }else if(container.isFocusable()&&!container.hasFocus()){
          container.requestFocus();
        }
      }
      view.setFocus(true);
    }catch(RuntimeException ignored){}
  }

  private static ContentView findContentView(View view){
    if(view instanceof ContentView)return (ContentView)view;
    if(view instanceof ViewGroup){
      ViewGroup group=(ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++){
        ContentView hit=findContentView(group.getChildAt(i));
        if(hit!=null)return hit;
      }
    }
    return null;
  }

  /**
   * Attaches a low-overhead Chromium GestureStateListener (ON_SCROLL_END only, zero per-frame IPC)
   * so top-bar auto-hide works on Android 15+ InputOnViz without resizing Chromium mid-scroll or
   * bouncing on inner-scroll AI chat pages whose root scrollOffsetY stays 0.
   */
  void attachScrollObserver(BrowserActivity.Tab tab,CefriumBrowser view){
    if(a.destroyed||tab==null||view==null||view.isClosed()||tab.scrollListenerAttached)return;
    try{
      ContentView contentView=findContentView(view.getSurfaceContainer());
      if(contentView==null)return;
      WebContents wc=contentView.getWebContents();
      if(wc==null)return;
      GestureListenerManager glm=GestureListenerManager.fromWebContents(wc);
      if(glm==null)return;
      final GestureStateListener listener=new GestureStateListener(){
        private int startScrollY=-1;
        private boolean rootScrolledAway=false;
        private long lastToggleMono=0L;

        @Override public void onScrollStarted(int scrollOffsetY,int scrollExtentY,boolean isDirectionUp){
          startScrollY=scrollOffsetY;
          if(scrollOffsetY>a.dp(24))rootScrolledAway=true;
          if(a.live(tab,view)&&tab==a.selected)a.chrome.onPageScrollStarted();
        }

        @Override public void onScrollOffsetOrExtentChanged(int scrollOffsetY,int scrollExtentY){
          if(scrollOffsetY>a.dp(24))rootScrolledAway=true;
        }

        @Override public void onScrollEnded(int scrollOffsetY,int scrollExtentY){
          if(!a.live(tab,view)||tab!=a.selected){
            a.chrome.onPageScrollEnded();
            return;
          }
          if(scrollOffsetY>a.dp(24))rootScrolledAway=true;
          // Only auto-reveal at top when the root document genuinely scrolled away earlier;
          // inner-scroll chat apps (ChatGPT/Claude/Gemini) keep root scrollOffsetY == 0.
          if(a.autoHideTopBarEnabled&&!a.fullscreenMode&&rootScrolledAway&&scrollOffsetY<=a.dp(10)){
            rootScrolledAway=false;
            startScrollY=scrollOffsetY;
            a.chrome.onPageScrollEnded();
            if(a.isTopBarAutoHidden()){
              lastToggleMono=SystemClock.elapsedRealtime();
              a.setTopBarAutoHidden(false);
            }
            return;
          }
          if(a.chrome.onPageScrollEnded()){
            startScrollY=scrollOffsetY;
            return;
          }
          if(!a.autoHideTopBarEnabled||a.fullscreenMode){
            startScrollY=scrollOffsetY;
            return;
          }
          if(startScrollY>=0){
            int totalDy=scrollOffsetY-startScrollY;
            long now=SystemClock.elapsedRealtime();
            if(totalDy>=a.dp(92)&&scrollOffsetY>a.dp(48)&&!a.isTopBarAutoHidden()&&now-lastToggleMono>=850L){
              lastToggleMono=now;
              a.setTopBarAutoHidden(true);
            }else if(totalDy<=-a.dp(84)&&a.isTopBarAutoHidden()&&now-lastToggleMono>=850L){
              lastToggleMono=now;
              a.setTopBarAutoHidden(false);
            }
          }
          startScrollY=scrollOffsetY;
        }
      };
      glm.addListener(listener,RootScrollOffsetUpdateFrequency.ON_SCROLL_END);
      tab.scrollListenerAttached=true;
    }catch(Throwable ignored){}
  }

  void resumeTabSurface(BrowserActivity.Tab tab,CefriumBrowser view){
    if(a.destroyed||tab==null||view==null||view.isClosed())return;
    try{
      if(BrowserStabilityPolicy.shouldResumeSurface(tab.surfaceResumed,true)){
        tab.surfaceResumed=true;
        view.onResume();
      }
      attachScrollObserver(tab,view);
      focusWebSurface(view);
      ChromiumFingerprintRuntime.nudgeSurfaceComposite(view);
    }catch(RuntimeException ignored){}
  }

  void pauseTabSurface(BrowserActivity.Tab tab,CefriumBrowser view){pauseTabSurface(tab,view,false);}

  void pauseTabSurface(BrowserActivity.Tab tab,CefriumBrowser view,boolean force){
    if(tab==null||view==null||view.isClosed())return;
    try{
      view.setFocus(false);
      if(force||BrowserStabilityPolicy.shouldPauseSurface(tab.surfaceResumed,false)){
        tab.surfaceResumed=false;
        view.onPause();
      }
    }catch(RuntimeException ignored){}
  }

  void restoreWebSurfaceFocus(){
    if(a.destroyed||!a.foreground||a.selected==null)return;
    if(a.findBar!=null&&a.findBar.getVisibility()==View.VISIBLE)return;
    focusWebSurface(a.selected.web);
  }

  void createSurface(BrowserActivity.Tab tab){
    CefriumProfile profile=a.runtime==null?null:a.runtime.profile();
    if(a.fp==null||!a.fp.readyForSurface()||profile==null)return;
    if(!stagedCookiesChecked){
      stagedCookiesChecked=true;
      BrowserCookieUi.consumeStagedBundleCookies(a);
    }
    ChromiumRouteLease.Handle lease=ChromiumRouteLease.acquireSurface(a,Profiles.slot(a));
    if(lease==null){a.runtime.surfaceDeferred();a.message("正在应用环境线路，完成后再打开网页");return;}
    CefriumBrowser view;
    try{
      view=CefriumBrowser.createWithSurface(a,profile);
    }catch(RuntimeException|LinkageError failure){
      lease.close();
      a.message("独立 Chromium 引擎启动失败："+failure.getMessage());
      return;
    }
    wireSurface(tab,view,lease,false);
  }

  boolean wireSurface(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumRouteLease.Handle lease,boolean adoptedPopup){
    if(a.fp==null||!a.fp.readyForSurface()){
      lease.close();
      return false;
    }
    tab.web=view;tab.routeLease=lease;a.createdSurface=true;
    tab.canGoBack=false;tab.canGoForward=false;
    tab.lastDesktopW=0;
    tab.lastDesktopH=0;
    tab.lastDesktopOrigin="";
    tab.lastViewportSignature="";
    tab.lastZoomHost="";
    try{
      boolean dark=AppAppearance.webDark();
      view.setDarkMode(dark);
      view.setBackgroundColor(ReferenceUi.canvasBg());
      tab.lastSyncedDarkMode=dark;
      view.setMediaPlaybackRequiresUserGesture(true);
      view.setPullToRefreshEnabled(a.pullToRefreshEnabled);
      view.setDialogActivity(a);
      a.files.bind(view);
      a.fp.prepareSurface(tab,view,adoptedPopup);
      boolean googleAuth=GoogleAuthCompatPolicy.isGoogleAuthUrl(tab.url);
      tab.googleAuthCompatActive=googleAuth;
      if(googleAuth){
        ChromiumFingerprintRuntime.applyGoogleAuthIdentity(view,a.fp.spec,a.fp.currentExitCountryCode(),a.fp.currentAppLanguage());
      }else{
        a.applyDesktopPresentation(tab,view,tab.desktop,true,false,null);
      }
      attachScrollObserver(tab,view);
    }catch(Exception failure){a.failFingerprintSurface(tab,view,failure);return false;}

    view.setResourceInterceptor(new CefriumResourceInterceptor(){
      @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request){
        try{
          if(request==null||!a.fingerprintTrafficIo(tab,view))return true;
          String target=request.url;
          if(target==null)return true;
          if("about:blank".equals(target)||target.startsWith("data:"))return false;
          if(target.startsWith("blob:")){
            String doc=(request.documentUrl!=null&&!request.documentUrl.isEmpty())?request.documentUrl
                :(request.topLevelUrl!=null&&!request.topLevelUrl.isEmpty()?request.topLevelUrl:tab.url);
            return BrowserFiles.downloadAddress(doc,target)==null;
          }
          if(target.regionMatches(true,0,"wss://",0,6))target="https://"+target.substring(6);
          else if(target.regionMatches(true,0,"ws://",0,5))target="http://"+target.substring(5);
          if(!BrowserAddressPolicy.allowedResourceFast(target))return true;
          if(a.adBlockEnabled){
            String pageUrl=(request.topLevelUrl!=null&&!request.topLevelUrl.isEmpty())?request.topLevelUrl
                :(request.documentUrl!=null&&!request.documentUrl.isEmpty()?request.documentUrl:tab.url);
            if(!GoogleAuthCompatPolicy.isGoogleAuthUrl(pageUrl)&&!GoogleAuthCompatPolicy.isGoogleAuthUrl(target)
                &&BrowserTrackerBlocker.shouldBlock(true,target,pageUrl,request.isMainFrame,a.adBlockWhitelist)){
              tab.blockedCount.incrementAndGet();
              return true;
            }
          }
          return false;
        }catch(Throwable t){return true;}
      }
    });

    view.setNavigationClient(new CefriumNavigationClient(){
      @Override public boolean onBeforeNavigate(CefriumBrowser source,CefriumNavigationRequest request){
        if(!a.live(tab,source)||request==null)return true;
        String url=request.getUrl();
        if("about:blank".equals(url)&&request.isForMainFrame()){
          return !a.fingerprintTraffic(tab,source);
        }
        if(url!=null&&url.startsWith("blob:")){
          return BrowserFiles.downloadAddress(BrowserActivity.safeUrl(source),url)==null||!a.fingerprintTraffic(tab,source);
        }
        if(BrowserAddressPolicy.allowed(url)){
          if(!a.fingerprintTraffic(tab,source))return true;
          if(request.isForMainFrame()){
            a.files.cancelFor(source);
            GoogleAuthCompatPolicy.NavigationTransition transition=
                GoogleAuthCompatPolicy.planBeforeNavigateTransition(
                    tab.googleAuthCompatActive,url,request.getMethod(),true);
            if(transition==GoogleAuthCompatPolicy.NavigationTransition.DEFER_RELOAD_GET){
              scheduleDeferredGoogleAuthNavigation(tab,source,url,true);
              return true;
            }
            if(transition==GoogleAuthCompatPolicy.NavigationTransition.DEFER_IN_PLACE){
              scheduleDeferredGoogleAuthNavigation(tab,source,url,false);
            }else if(!tab.googleAuthCompatActive){
              a.syncDesktopViewport(tab,source);
            }
          }
          return false;
        }
        if(request.isForMainFrame()&&request.hasGesture()&&url!=null)a.external(url);
        return true;
      }
      @Override public void onUrlChanged(CefriumBrowser source,String url){
        if(!a.live(tab,source)||!BrowserAddressPolicy.allowed(url))return;
        boolean urlChanged=!url.equals(tab.url);
        if(urlChanged){
          boolean crossOrigin=!BrowserStabilityPolicy.sameOrigin(tab.url,url);
          tab.url=url;
          if(crossOrigin){
            tab.committedPage=false;
            if(a.tabController!=null)a.tabController.invalidateTabThumbnailForNavigation(tab);
            a.beforeFingerprintNavigation(tab);
            a.ensureFingerprintBinding(tab);
          }
        }
        if(tab==a.selected){
          a.updateChrome();
          if(urlChanged&&a.foreground&&!tab.loading&&!tab.failed&&a.tabController!=null
              &&!a.chrome.isRecentlyInteracting(2500L)){
            a.tabController.scheduleDebouncedAutoCapture(tab,1600L);
          }
        }
      }
      @Override public void onLoadStart(CefriumBrowser source,String url){
        if(!a.beginPageNavigation(tab,source))return;
        tab.loading=true;tab.failed=false;tab.rendererUnresponsive=false;tab.blockedCount.set(0);
        if(BrowserAddressPolicy.allowed(url)){
          boolean crossOrigin=!BrowserStabilityPolicy.sameOrigin(tab.url,url);
          if(!url.equals(tab.url))tab.title="";
          tab.url=url;
          if(crossOrigin){
            tab.committedPage=false;
            tab.lastViewportSignature="";
            tab.lastZoomHost="";
            if(a.tabController!=null)a.tabController.invalidateTabThumbnailForNavigation(tab);
          }
        }
        if(!a.fingerprintTraffic(tab,source)||!BrowserAddressPolicy.allowed(url)&&!"about:blank".equals(url)){
          try{source.stopLoading();}catch(RuntimeException ignored){}
          tab.loading=false;tab.failed=true;
          if(tab==a.selected){a.message("网页地址、线路或指纹配置未确认，已暂停加载");a.updateChrome();}
          return;
        }
        a.ensureFingerprintBinding(tab);
        attachScrollObserver(tab,source);
        a.syncDesktopViewport(tab,source,false);
        if(tab==a.selected){a.message("");a.updateChrome();}
      }
      @Override public void onDocumentAvailable(CefriumBrowser source){
        if(!a.live(tab,source))return;
        attachScrollObserver(tab,source);
        String curUrl=BrowserActivity.safeUrl(source);
        if(BrowserAddressPolicy.allowed(curUrl)){
          if(!curUrl.equals(tab.url)){
            if(!BrowserStabilityPolicy.sameOrigin(tab.url,curUrl)&&a.tabController!=null){
              a.tabController.invalidateTabThumbnailForNavigation(tab);
            }
            tab.url=curUrl;
          }
          tab.pendingDownload.cancel();tab.committedPage=true;
        }
        if(GoogleAuthCompatPolicy.isGoogleAuthUrl(curUrl)!=tab.googleAuthCompatActive){
          scheduleDeferredGoogleAuthNavigation(tab,source,curUrl,false);
        }else if(!tab.googleAuthCompatActive){
          a.syncDesktopViewport(tab,source,true);
        }
        if(tab==a.selected&&a.foreground&&a.hasWindowFocus())focusWebSurface(source);
      }
      @Override public void onLoadingStateChanged(CefriumBrowser source,boolean isLoading,boolean canGoBack,boolean canGoForward){
        if(!a.live(tab,source))return;
        tab.loading=isLoading;tab.canGoBack=canGoBack;tab.canGoForward=canGoForward;
        if(!isLoading)a.finishedPage(tab,source,BrowserActivity.safeUrl(source));
        else if(tab==a.selected)a.updateChrome();
      }
      @Override public void onProgressChanged(CefriumBrowser source,int value){
        if(a.live(tab,source)&&tab==a.selected){
          if(!BrowserStabilityPolicy.shouldAcceptProgressUpdate(tab.loading,value))return;
          if(value!=a.lastProgressValue){
            a.lastProgressValue=value;
            a.setLoadingProgress(value);
          }
          if(value>=85&&a.foreground&&a.tabController!=null&&!a.chrome.isRecentlyInteracting(2500L)
              &&(tab.thumbnail==null||tab.thumbnail.isRecycled()||!TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,tab.thumbnailUrl))
              &&TabThumbnailPolicy.canCaptureLiveSurface(tab.url,BrowserActivity.safeUrl(source),tab.committedPage,tab.failed)){
            a.tabController.captureTabThumbnail(tab,false,null);
          }
        }
      }
      @Override public void onLoadError(CefriumBrowser source,CefriumLoadError error){
        if(!a.live(tab,source)||error==null||BrowserStabilityPolicy.isIgnorableLoadError(error.getErrorCode()))return;
        tab.loading=false;tab.failed=true;
        if(BrowserStabilityPolicy.isProxyRouteError(error.getErrorCode())&&a.runtime!=null){
          a.runtime.onProxyErrorReported();
        }
        if(tab==a.selected){a.message(BrowserStabilityPolicy.describeLoadError(error.getErrorCode(),error.getDescription()));a.updateChrome();}
      }
      @Override public void onSslError(CefriumBrowser source,CefriumSslError error,CefriumBrowser.SslErrorCallback callback){
        if(callback!=null)callback.cancel();
        if(a.live(tab,source)){tab.failed=true;if(tab==a.selected)a.message("网站证书无法验证，已停止连接");}
      }
      @Override public void onRenderProcessTerminated(CefriumBrowser source,CefriumRendererTerminationStatus status,int exitCode){
        if(!a.live(tab,source))return;
        boolean wasSelected=(tab==a.selected);
        boolean oom=status==CefriumRendererTerminationStatus.OOM;
        a.retire(tab);
        tab.savedNavigation=null;
        if(oom){
          a.enforceTabHotWindow(BrowserStabilityPolicy.maxHotTabsAfterCrash(true));
          if(a.tabController!=null)a.tabController.recycleBackgroundThumbnails();
          CefriumEngine.reapIdleRenderers();
        }
        if(!wasSelected){
          tab.failed=false;
          return;
        }
        long now=SystemClock.elapsedRealtime();
        long elapsed=tab.lastCrashRecoveryMono>0?now-tab.lastCrashRecoveryMono:-1L;
        if(a.foreground&&BrowserStabilityPolicy.shouldAutoRecoverCrash(tab.crashRecoveryCount,elapsed)){
          tab.crashRecoveryCount=BrowserStabilityPolicy.nextCrashRecoveryCount(tab.crashRecoveryCount,elapsed);
          tab.lastCrashRecoveryMono=now;
          tab.failed=false;
          a.content.removeAllViews();
          a.updateChrome();
          a.fingerprintMain.postDelayed(()->{
            if(!a.destroyed&&a.foreground&&a.selected==tab&&a.tabs.contains(tab)&&tab.web==null){
              a.showSelected();
              a.showGestureHud(oom?"内存已整理，页面已自动恢复":"页面渲染已自动恢复");
            }
          },BrowserStabilityPolicy.crashRecoveryDelayMs(oom));
        }else{
          tab.failed=true;
          a.content.removeAllViews();
          a.message(oom?"设备可用内存不足导致页面中断，点击此处重新加载":"网页渲染多次异常，点击此处重新加载");
          a.updateChrome();
        }
      }
      @Override public void onRenderProcessUnresponsive(CefriumBrowser source){
        if(!a.live(tab,source))return;
        boolean showNotice=BrowserStabilityPolicy.shouldFlagUnresponsive(tab==a.selected,a.foreground,tab.rendererUnresponsive);
        tab.rendererUnresponsive=true;
        if(showNotice){
          a.message("页面暂时无响应，点击此处重新加载");
          a.updateChrome();
        }
      }
      @Override public void onRenderProcessResponsive(CefriumBrowser source){
        if(!a.live(tab,source)||!tab.rendererUnresponsive)return;
        tab.rendererUnresponsive=false;
        if(tab==a.selected&&a.notice!=null&&"页面暂时无响应，点击此处重新加载".contentEquals(a.notice.getText())){
          a.message("");
        }
      }
      @Override public void onHttpAuthRequest(CefriumBrowser source,String host,String realm,int port,boolean isProxy,CefriumBrowser.HttpAuthCallback callback){
        if(callback!=null)try{callback.cancel();}catch(RuntimeException ignored){}
      }
      @Override public void onSelectClientCertificate(CefriumBrowser source,boolean isProxy,String host,int port,List<String> certs,com.cefrium.CefriumClientCertificateCallback callback){
        if(callback!=null)try{callback.cancel();}catch(RuntimeException ignored){}
      }
    });

    view.setChromeClient(new CefriumChromeClient(){
      @Override public void onTitleChanged(CefriumBrowser source,String title){
        if(a.live(tab,source)){
          String nextTitle=BrowserLibrary.title(title,tab.url);
          boolean titleChanged=!nextTitle.equals(tab.title);
          tab.title=nextTitle;
          if(!tab.loading&&!tab.failed&&BrowserAddressPolicy.allowed(tab.url))a.library.remember("history",tab.url,tab.title,200);
          if(tab==a.selected&&titleChanged){
            a.updateChrome();
            if(a.foreground&&!tab.loading&&!tab.failed&&a.tabController!=null
                &&!a.chrome.isRecentlyInteracting(2500L)
                &&(tab.thumbnail==null||tab.thumbnail.isRecycled()||!TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url,tab.thumbnailUrl))){
              a.tabController.scheduleDebouncedAutoCapture(tab,1600L);
            }
          }
        }
      }
      @Override public void onFullscreenChanged(CefriumBrowser source,boolean fullscreen){
        if(!a.live(tab,source)||tab!=a.selected)return;
        a.fullscreenMode=fullscreen;
        a.applyImmersiveSystemBars(fullscreen);
        a.applyRequestedOrientation();
        a.updateBrowserBar();
      }
      @Override public void onFindResult(CefriumBrowser source,int activeMatchOrdinal,int totalMatches){
        if(!a.live(tab,source)||tab!=a.selected)return;
        if(totalMatches>0&&activeMatchOrdinal<=0&&!a.findAutoFocused){
          String q=a.findText==null?"":a.findText.getText().toString();
          if(!q.isEmpty()&&q.equals(a.lastFindQuery)){
            a.findAutoFocused=true;
            try{source.find(q,true,false,true);}catch(RuntimeException ignored){}
          }
        }
        a.findCount.setText(totalMatches==0?"0/0":Math.max(1,activeMatchOrdinal)+"/"+totalMatches);
      }
      @Override public boolean onShowFileChooser(CefriumBrowser source,CefriumFileChooserParams params,CefriumFileChooserCallback callback){
        if(!a.live(tab,source)||a.selected!=tab||!a.foreground||!a.fingerprintTraffic(tab,source)){
          if(callback!=null)callback.cancel();
          a.message("请等待原网页、线路与指纹配置确认完成后再选择文件");return true;
        }
        if(a.fp!=null)a.fp.cancelFileResult(null);
        boolean handled=a.files.choose(source,params,callback);
        if(a.files.pending!=null&&a.files.pending.owner==source&&a.fp!=null)a.fp.onFileChooserPending(a.files.pending,tab);
        return handled;
      }
      @Override public boolean onContextMenu(CefriumBrowser source,CefriumContextMenu menu){
        if(!a.live(tab,source)||menu==null)return false;
        String target=menu.getLinkUrl();
        if(target!=null&&BrowserAddressPolicy.allowed(target)){
          menu.cancel();a.linkMenu(target);return true;
        }
        return false;
      }
      @Override public void onPermissionRequest(CefriumBrowser source,CefriumPermissionRequest request){
        if(a.live(tab,source)&&tab==a.selected&&a.fingerprintTraffic(tab,source))a.permissions.request(source,request);
        else if(request!=null)request.deny();
      }
      @Override public void onPermissionRequestCanceled(CefriumBrowser source,CefriumPermissionRequest request){
        a.permissions.cancel(request);
      }
      @Override public boolean onJsDialog(CefriumBrowser source,CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
        if(!a.live(tab,source)||tab!=a.selected||!a.foreground||callback==null){if(callback!=null)callback.continueDialog(false,"");return true;}
        BrowserSheetsUi.showJsDialog(a,type,text,defaultPrompt,callback);
        return true;
      }
      @Override public boolean onBeforeUnloadDialog(CefriumBrowser source,String text,boolean isReload,CefriumBrowser.JsDialogCallback callback){
        if(!a.live(tab,source)||tab!=a.selected||!a.foreground||callback==null){if(callback!=null)callback.continueDialog(true,"");return true;}
        ReferenceUi.Modal d=new ReferenceUi.Modal(a,isReload?"重新加载此页面？":"离开此页面？").hideClose();
        d.note(text==null||text.isEmpty()?"页面上有尚未保存的更改，继续可能丢失输入。":text);
        final boolean[] answered={false};
        d.setOnDismissListener(ignored->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}});
        d.buttons("留下",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}d.dismiss();},
            isReload?"重新加载":"离开",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,"");}d.dismiss();});
        d.show();
        return true;
      }
      @Override public boolean onCreateWindow(CefriumBrowser opener,CefriumBrowser popup,String targetUrl,boolean userGesture){
        if(popup==null||!userGesture||!a.foreground||!a.live(tab,opener)||tab!=a.selected||!tab.fingerprintReady||!a.fingerprintTraffic(tab,opener))return false;
        if(a.tabs.size()>=BrowserActivity.MAX_TABS){a.message("最多打开 8 个标签页，请先关闭一个标签页");return false;}
        boolean blank=targetUrl==null||targetUrl.isEmpty()||"about:blank".equals(targetUrl);
        if(!blank&&!BrowserAddressPolicy.allowed(targetUrl))return false;
        ChromiumRouteLease.Handle popupLease=ChromiumRouteLease.acquireSurface(a,Profiles.slot(a));
        if(popupLease==null)return false;
        BrowserActivity.Tab popupTab=new BrowserActivity.Tab(blank?"about:blank":BrowserAddressPolicy.normalizeInput(targetUrl));
        popupTab.openerTab=tab;
        if(!wireSurface(popupTab,popup,popupLease,true))return false;
        a.tabs.add(popupTab);
        a.select(popupTab);
        return true;
      }
      @Override public void onCloseWindow(CefriumBrowser opener,CefriumBrowser popup){
        if(a.destroyed||popup==null)return;
        BrowserActivity.Tab targetTab=null;
        for(BrowserActivity.Tab candidate:new ArrayList<>(a.tabs))if(candidate.web==popup){targetTab=candidate;break;}
        if(targetTab==null)return;
        BrowserActivity.Tab parent=targetTab.openerTab;
        if(a.files!=null&&a.files.isDownloadingFrom(popup)){
          targetTab.pendingDownload.start(a.files.downloadingId(),targetTab.generation);
          if(parent!=null&&a.tabs.contains(parent))a.select(parent);
          return;
        }
        a.closeTab(targetTab);
        if(parent!=null&&a.tabs.contains(parent)&&a.selected!=parent)a.select(parent);
      }
    });

    view.setPopupHandler((target,userGesture)->{
      if(!userGesture||!a.foreground||!a.live(tab,view)||tab!=a.selected||!a.fingerprintTraffic(tab,view))return true;
      if(target!=null&&BrowserAddressPolicy.allowed(target)&&a.tabs.size()<BrowserActivity.MAX_TABS){
        a.newTab(target);
        return true;
      }
      // Return false to keep Chromium's same-browser fallback (including native downloads).
      return BrowserFiles.downloadAddress(BrowserActivity.safeUrl(view),target)==null;
    });

    if(!adoptedPopup)a.validateFingerprintSurface(tab,view);
    return true;
  }
}
