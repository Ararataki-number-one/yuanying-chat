package local.pocketchat;

import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import com.cefrium.CefriumBrowser;
import java.util.ArrayList;

/** Manages page zoom, desktop viewport resizing, VSYNC IME animation throttling, and focused-input visibility. */
final class BrowserViewportController {
  private static final String SCROLL_FOCUSED_INPUT_JS=
      "(function(){var e=document.activeElement;if(!e||e===document.body||e===document.documentElement)return;"
      +"var t=(e.tagName||'').toUpperCase();"
      +"if(t==='INPUT'||t==='TEXTAREA'||e.isContentEditable){"
      +"var r=e.getBoundingClientRect();"
      +"var vh=(window.visualViewport&&window.visualViewport.height)||window.innerHeight;"
      +"if(r.bottom>vh-8||r.top<0){try{e.scrollIntoView({block:'center',inline:'nearest'});}catch(_){}}}})();";
  private static final String READ_MOBILE_PRE_IME_SCALE_JS=
      "(function(){try{var s=window.__pocketchatPreImeScale;"
      +"if(typeof s==='number'&&isFinite(s)&&s>=0.25&&s<=4)return String(s);"
      +"var v=window.visualViewport;return String(v&&typeof v.scale==='number'&&isFinite(v.scale)?v.scale:1);"
      +"}catch(_){return '1';}})()";

  private final BrowserActivity activity;
  private final Handler main;
  private Runnable pendingViewportResize;
  private Runnable pendingInputScroll;
  private Runnable pendingImeWatchdog;
  private Runnable pendingImeFallback;
  private Runnable pendingMobileScaleStabilize;
  private Runnable pendingMobileScaleFollowup;
  private boolean deferredDesktopResizeDuringIme;
  private boolean imeScrolledThisOpen;
  private boolean mobileImePinchLocked;
  private double lockedMobileImeScale=Double.NaN;
  boolean keyboardVisible;
  boolean imeAnimating;
  float pageZoom=BrowserPreferences.ZOOM_DEFAULT;

  BrowserViewportController(BrowserActivity activity,Handler main,float zoom){
    this.activity=activity;
    this.main=main;
    this.pageZoom=zoom;
  }

  private static String extractHost(String url){
    if(url==null||url.isEmpty())return "";
    try{
      Uri u=Uri.parse(url);
      String h=u!=null?u.getHost():null;
      return h==null?"":h.trim().toLowerCase(java.util.Locale.ROOT);
    }catch(RuntimeException ignored){
      return "";
    }
  }

  private static String extractOrigin(String url){
    if(url==null||url.isEmpty())return "";
    try{
      Uri u=Uri.parse(url);
      if(u!=null&&u.getScheme()!=null&&u.getHost()!=null){
        return u.getScheme().toLowerCase(java.util.Locale.ROOT)+"://"+u.getHost().toLowerCase(java.util.Locale.ROOT);
      }
    }catch(RuntimeException ignored){}
    return "";
  }

  private static double parseJsDouble(String raw){
    if(raw==null)return Double.NaN;
    String s=raw.trim();
    if(s.length()>=2&&((s.startsWith("\"")&&s.endsWith("\""))||(s.startsWith("'")&&s.endsWith("'")))){
      s=s.substring(1,s.length()-1).trim();
    }
    if(s.isEmpty()||"null".equalsIgnoreCase(s)||"undefined".equalsIgnoreCase(s))return Double.NaN;
    try{return BrowserStabilityPolicy.sanitizeMobileImeScale(Double.parseDouble(s));}
    catch(NumberFormatException ignored){return Double.NaN;}
  }

  private void engageMobileImeZoomLock(BrowserActivity.Tab tab,CefriumBrowser cur){
    if(activity.destroyed||tab==null||cur==null||cur.isClosed()||tab.desktop||tab.googleAuthCompatActive)return;
    if(!mobileImePinchLocked){
      mobileImePinchLocked=true;
      try{cur.setPinchToZoomEnabled(false);}catch(RuntimeException ignored){}
    }
    if(!Double.isNaN(lockedMobileImeScale)){
      applyLockedMobileImeScale(tab,cur);
      return;
    }
    final long navGen=tab.generation;
    try{
      cur.evaluateJavaScript(READ_MOBILE_PRE_IME_SCALE_JS,raw->{
        if(activity.destroyed||activity.selected!=tab||!activity.live(tab,cur)||tab.generation!=navGen||tab.desktop||tab.googleAuthCompatActive)return;
        if(!keyboardVisible&&!imeAnimating)return;
        double parsed=parseJsDouble(raw);
        if(Double.isNaN(parsed))parsed=1.0;
        if(Double.isNaN(lockedMobileImeScale))lockedMobileImeScale=parsed;
        applyLockedMobileImeScale(tab,cur);
      });
    }catch(RuntimeException ignored){}
  }

  private void applyLockedMobileImeScale(BrowserActivity.Tab tab,CefriumBrowser cur){
    if(activity.destroyed||tab==null||cur==null||cur.isClosed()||tab.desktop||tab.googleAuthCompatActive)return;
    final double target=BrowserStabilityPolicy.sanitizeMobileImeScale(lockedMobileImeScale);
    if(Double.isNaN(target))return;
    ChromiumFingerprintRuntime.setPageScaleFactor(cur,target);
    if(pendingMobileScaleStabilize!=null)main.removeCallbacks(pendingMobileScaleStabilize);
    pendingMobileScaleStabilize=()->{
      pendingMobileScaleStabilize=null;
      if(!activity.destroyed&&activity.selected==tab&&activity.live(tab,cur)&&BrowserStabilityPolicy.shouldLockMobileImeScale(tab.desktop,tab.googleAuthCompatActive,keyboardVisible,lockedMobileImeScale)){
        ChromiumFingerprintRuntime.setPageScaleFactor(cur,lockedMobileImeScale);
      }
    };
    main.postDelayed(pendingMobileScaleStabilize,140L);
    if(pendingMobileScaleFollowup!=null)main.removeCallbacks(pendingMobileScaleFollowup);
    pendingMobileScaleFollowup=()->{
      pendingMobileScaleFollowup=null;
      if(!activity.destroyed&&activity.selected==tab&&activity.live(tab,cur)&&BrowserStabilityPolicy.shouldLockMobileImeScale(tab.desktop,tab.googleAuthCompatActive,keyboardVisible,lockedMobileImeScale)){
        ChromiumFingerprintRuntime.setPageScaleFactor(cur,lockedMobileImeScale);
      }
    };
    main.postDelayed(pendingMobileScaleFollowup,340L);
  }

  private void releaseMobileImeZoomLock(CefriumBrowser cur){
    if(pendingMobileScaleStabilize!=null){main.removeCallbacks(pendingMobileScaleStabilize);pendingMobileScaleStabilize=null;}
    if(pendingMobileScaleFollowup!=null){main.removeCallbacks(pendingMobileScaleFollowup);pendingMobileScaleFollowup=null;}
    lockedMobileImeScale=Double.NaN;
    if(mobileImePinchLocked){
      mobileImePinchLocked=false;
      if(cur!=null&&!cur.isClosed()){
        try{cur.setPinchToZoomEnabled(true);}catch(RuntimeException ignored){}
      }
    }
  }

  void onTabDeselected(BrowserActivity.Tab leaving){
    if(leaving!=null&&leaving.web!=null&&!leaving.web.isClosed()){
      releaseMobileImeZoomLock(leaving.web);
    }else{
      releaseMobileImeZoomLock(null);
    }
  }

  void onContentLayoutChanged(int w,int h){
    if(w<=0||h<=0||activity.destroyed||activity.selected==null)return;
    BrowserActivity.Tab tab=activity.selected;
    CefriumBrowser cur=tab.web;
    if(cur==null||cur.isClosed())return;
    if(w==tab.lastDesktopW&&h==tab.lastDesktopH)return;
    boolean widthChanged=w!=tab.lastDesktopW;
    boolean heightShrunk=tab.lastDesktopH>0&&h<tab.lastDesktopH-activity.dp(80);
    if(imeAnimating&&tab.desktop){
      // Avoid blasting CDP Emulation.setDeviceMetricsOverride mid-IME-slide; apply once on animation end.
      deferredDesktopResizeDuringIme=true;
      return;
    }
    tab.lastDesktopW=w;tab.lastDesktopH=h;
    if(!tab.desktop&&keyboardVisible&&!tab.googleAuthCompatActive){
      engageMobileImeZoomLock(tab,cur);
    }
    // Desktop zoom depends solely on surface width; skip redundant setZoomLevel/invalidate on
    // height-only top-bar hide/show transitions when the keyboard is not active.
    if(!widthChanged&&!keyboardVisible&&!heightShrunk&&(!tab.desktop||tab.desktopMetricsApplied)){
      return;
    }
    scheduleViewportResize(tab,cur,w,h,keyboardVisible||heightShrunk,false);
  }

  void onKeyboardVisibilityChanged(boolean visible){
    boolean opened=visible&&!keyboardVisible;
    if(!visible)imeScrolledThisOpen=false;
    keyboardVisible=visible;
    activity.keyboardVisible=visible;
    activity.updateBrowserBar();
    if(!visible){
      if(pendingImeFallback!=null){main.removeCallbacks(pendingImeFallback);pendingImeFallback=null;}
      releaseMobileImeZoomLock(activity.selected!=null?activity.selected.web:null);
    }else if(activity.selected!=null&&activity.selected.web!=null&&!activity.selected.web.isClosed()&&!activity.selected.desktop){
      engageMobileImeZoomLock(activity.selected,activity.selected.web);
    }
    if(opened&&!imeAnimating&&activity.selected!=null&&activity.selected.web!=null&&!activity.selected.web.isClosed()){
      final BrowserActivity.Tab tab=activity.selected;
      final CefriumBrowser cur=tab.web;
      scheduleInputScrollNudge(tab,cur,90);
      if(pendingImeFallback!=null)main.removeCallbacks(pendingImeFallback);
      pendingImeFallback=()->{
        pendingImeFallback=null;
        if(!activity.destroyed&&activity.selected==tab&&activity.live(tab,cur)&&keyboardVisible&&!imeAnimating&&!imeScrolledThisOpen){
          syncCurrentViewportAfterIme(tab,cur,true);
        }
      };
      main.postDelayed(pendingImeFallback,240);
    }
  }

  void onImeAnimationStart(){
    imeAnimating=true;
    deferredDesktopResizeDuringIme=false;
    if(activity.selected!=null&&activity.selected.web!=null&&!activity.selected.web.isClosed()&&!activity.selected.desktop&&!keyboardVisible){
      engageMobileImeZoomLock(activity.selected,activity.selected.web);
    }
    if(pendingImeWatchdog!=null)main.removeCallbacks(pendingImeWatchdog);
    pendingImeWatchdog=()->{
      pendingImeWatchdog=null;
      if(imeAnimating&&!activity.destroyed){
        onImeAnimationEnd(keyboardVisible);
      }
    };
    main.postDelayed(pendingImeWatchdog,340);
  }

  void onImeAnimationEnd(boolean visible){
    if(pendingImeWatchdog!=null){main.removeCallbacks(pendingImeWatchdog);pendingImeWatchdog=null;}
    if(pendingImeFallback!=null){main.removeCallbacks(pendingImeFallback);pendingImeFallback=null;}
    boolean hadDeferredDesktop=deferredDesktopResizeDuringIme;
    deferredDesktopResizeDuringIme=false;
    imeAnimating=false;
    if(!visible)imeScrolledThisOpen=false;
    keyboardVisible=visible;
    activity.keyboardVisible=visible;
    activity.updateBrowserBar();
    if(!activity.destroyed&&activity.selected!=null&&activity.selected.web!=null&&!activity.selected.web.isClosed()){
      final BrowserActivity.Tab tab=activity.selected;
      final CefriumBrowser cur=tab.web;
      if(!visible){
        releaseMobileImeZoomLock(cur);
      }else if(!tab.desktop){
        engageMobileImeZoomLock(tab,cur);
      }
      syncCurrentViewportAfterIme(tab,cur,visible,hadDeferredDesktop);
      if(visible&&!tab.desktop)scheduleInputScrollNudge(tab,cur,60);
    }else if(!visible){
      releaseMobileImeZoomLock(null);
    }
  }

  private void syncCurrentViewportAfterIme(BrowserActivity.Tab tab,CefriumBrowser cur,boolean scrollInput){
    syncCurrentViewportAfterIme(tab,cur,scrollInput,false);
  }

  private void syncCurrentViewportAfterIme(BrowserActivity.Tab tab,CefriumBrowser cur,boolean scrollInput,boolean forceResize){
    int cw=activity.content!=null?activity.content.getWidth():0;
    int ch=activity.content!=null?activity.content.getHeight():0;
    if(cw>0&&ch>0&&(forceResize||cw!=tab.lastDesktopW||ch!=tab.lastDesktopH)){
      tab.lastDesktopW=cw;tab.lastDesktopH=ch;
      scheduleViewportResize(tab,cur,cw,ch,scrollInput,true);
    }else if(scrollInput){
      scrollFocusedInputIntoView(cur);
    }
  }

  void scheduleInputScrollNudge(BrowserActivity.Tab tab,CefriumBrowser cur,long delayMs){
    if(pendingInputScroll!=null)main.removeCallbacks(pendingInputScroll);
    pendingInputScroll=()->{
      pendingInputScroll=null;
      if(!activity.destroyed&&activity.selected==tab&&activity.live(tab,cur)&&keyboardVisible){
        imeScrolledThisOpen=true;
        scrollFocusedInputIntoView(cur);
      }
    };
    main.postDelayed(pendingInputScroll,delayMs);
  }

  void scheduleViewportResize(BrowserActivity.Tab tab,CefriumBrowser cur,int pxW,int pxH,boolean scrollInput,boolean immediate){
    if(pendingViewportResize!=null)main.removeCallbacks(pendingViewportResize);
    pendingViewportResize=()->{
      pendingViewportResize=null;
      if(activity.destroyed||activity.selected!=tab||!activity.live(tab,cur))return;
      if(imeAnimating&&tab.desktop&&!immediate){
        deferredDesktopResizeDuringIme=true;
        return;
      }
      float density=activity.getResources().getDisplayMetrics().density;
      if(density<=0f)density=1f;
      if(tab.desktop&&!tab.googleAuthCompatActive){
        String seed=tab.fingerprintPolicy!=null?tab.fingerprintPolicy.seed:"";
        String profileId=activeDeviceProfileId();
        String sig=BrowserStabilityPolicy.viewportSignature(true,pxW,pxH,profileId,tab.lastDesktopOrigin);
        if(!immediate&&sig.equals(tab.lastViewportSignature)){
          if(scrollInput&&!imeAnimating)scheduleInputScrollNudge(tab,cur,30);
          return;
        }
        tab.lastViewportSignature=sig;
        ChromiumFingerprintRuntime.updateDesktopViewportWithResult(cur,pxW/density,pxH/density,density,pageZoom,seed,profileId,applied->{
          if(!applied&&!activity.destroyed&&activity.live(tab,cur)){
            tab.desktopMetricsApplied=false;
            tab.lastViewportSignature="";
          }
          if(scrollInput&&!imeAnimating&&!activity.destroyed&&activity.selected==tab&&activity.live(tab,cur)){
            scheduleInputScrollNudge(tab,cur,30);
          }
        });
      }else if(scrollInput&&!imeAnimating){
        scheduleInputScrollNudge(tab,cur,30);
      }
    };
    if(immediate){
      main.post(pendingViewportResize);
    }else{
      main.postDelayed(pendingViewportResize,BrowserStabilityPolicy.VIEWPORT_RESIZE_DEBOUNCE_MS);
    }
  }

  void scrollFocusedInputIntoView(CefriumBrowser view){
    if(activity.destroyed||view==null||view.isClosed())return;
    try{view.evaluateJavaScriptInFocusedFrame(SCROLL_FOCUSED_INPUT_JS);}catch(RuntimeException ignored){}
  }

  void syncDesktopViewport(BrowserActivity.Tab tab,CefriumBrowser view){
    syncDesktopViewport(tab,view,tab!=null&&tab.committedPage);
  }

  void syncDesktopViewport(BrowserActivity.Tab tab,CefriumBrowser view,boolean documentCommitted){
    if(activity.destroyed||tab==null||view==null||view.isClosed())return;
    if(tab.googleAuthCompatActive)return;
    String origin=extractOrigin(tab.url);
    String host=extractHost(tab.url);
    boolean zoomNeeded=BrowserStabilityPolicy.shouldApplyPageZoom(tab.lastAppliedZoom,pageZoom,tab.lastZoomHost,host);
    if(!tab.desktop){
      if(zoomNeeded){
        tab.lastAppliedZoom=pageZoom;
        if(documentCommitted&&!host.isEmpty())tab.lastZoomHost=host;
        ChromiumFingerprintRuntime.applyZoom(view,pageZoom);
      }
      return;
    }
    int w=activity.content!=null&&activity.content.getWidth()>0?activity.content.getWidth():activity.getResources().getDisplayMetrics().widthPixels;
    int h=activity.content!=null&&activity.content.getHeight()>0?activity.content.getHeight():(int)(activity.getResources().getDisplayMetrics().heightPixels*0.80f);
    boolean dimsChanged=w!=tab.lastDesktopW||h!=tab.lastDesktopH;
    boolean firstCommittedOrigin=documentCommitted&&tab.lastDesktopOrigin.isEmpty()&&!origin.isEmpty();
    boolean originChanged=!origin.isEmpty()&&!origin.equals(tab.lastDesktopOrigin);
    String profileId=activeDeviceProfileId();
    String nextSig=BrowserStabilityPolicy.viewportSignature(true,w,h,profileId,origin.isEmpty()?tab.lastDesktopOrigin:origin);
    boolean sigChanged=!nextSig.equals(tab.lastViewportSignature);
    if(BrowserStabilityPolicy.shouldSyncDesktopMetrics(tab.desktopMetricsApplied,dimsChanged,originChanged,sigChanged,documentCommitted,origin,tab.lastDesktopOrigin)){
      tab.lastDesktopW=w;tab.lastDesktopH=h;tab.desktopMetricsApplied=true;tab.lastAppliedZoom=pageZoom;
      if(documentCommitted&&!origin.isEmpty())tab.lastDesktopOrigin=origin;
      if(documentCommitted&&!host.isEmpty())tab.lastZoomHost=host;
      tab.lastViewportSignature=nextSig;
      float density=activity.getResources().getDisplayMetrics().density;
      if(density<=0f)density=1f;
      String seed=tab.fingerprintPolicy!=null?tab.fingerprintPolicy.seed:"";
      if(firstCommittedOrigin){
        String acceptLang=activity.fp!=null?activity.fp.effectiveAcceptLanguages():"";
        ChromiumFingerprintRuntime.applyDesktopPresentationWithResult(view,true,w/density,h/density,density,pageZoom,seed,profileId,acceptLang,false,true,applied->{
          if(!applied&&!activity.destroyed&&activity.live(tab,view)){
            tab.desktopMetricsApplied=false;
            tab.lastDesktopOrigin="";
            tab.lastViewportSignature="";
          }
        });
      }else{
        ChromiumFingerprintRuntime.updateDesktopViewportWithResult(view,w/density,h/density,density,pageZoom,seed,profileId,applied->{
          if(!applied&&!activity.destroyed&&activity.live(tab,view)){
            tab.desktopMetricsApplied=false;
            tab.lastViewportSignature="";
          }
        });
      }
    }else if(zoomNeeded){
      tab.lastAppliedZoom=pageZoom;
      if(documentCommitted&&!host.isEmpty())tab.lastZoomHost=host;
      float density=activity.getResources().getDisplayMetrics().density;
      if(density<=0f)density=1f;
      ChromiumFingerprintRuntime.applyDesktopZoom(view,w/density,pageZoom);
    }
  }

  void applyDesktopPresentation(BrowserActivity.Tab tab,CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply,Runnable onReady){
    float density=activity.getResources().getDisplayMetrics().density;
    if(density<=0f)density=1f;
    View container=view!=null&&!view.isClosed()?view.getSurfaceContainer():null;
    int pxW=container!=null&&container.getWidth()>0?container.getWidth():(activity.content!=null&&activity.content.getWidth()>0?activity.content.getWidth():activity.getResources().getDisplayMetrics().widthPixels);
    int pxH=container!=null&&container.getHeight()>0?container.getHeight():(activity.content!=null&&activity.content.getHeight()>0?activity.content.getHeight():(int)(activity.getResources().getDisplayMetrics().heightPixels*0.80f));
    String profileId=activeDeviceProfileId();
    if(tab!=null){
      tab.lastAppliedZoom=pageZoom;
      if(desktop&&pxW>0&&pxH>0){
        tab.lastDesktopW=pxW;
        tab.lastDesktopH=pxH;
        tab.desktopMetricsApplied=true;
        if(tab.committedPage&&tab.lastDesktopOrigin.isEmpty()&&tab.url!=null){
          try{Uri u=Uri.parse(tab.url);if(u!=null&&u.getHost()!=null)tab.lastDesktopOrigin=u.getScheme()+"://"+u.getHost();}catch(RuntimeException ignored){}
        }
        tab.lastViewportSignature=BrowserStabilityPolicy.viewportSignature(true,pxW,pxH,profileId,tab.lastDesktopOrigin);
      }else if(!desktop){
        tab.desktopMetricsApplied=false;
        tab.lastDesktopOrigin="";
        tab.lastViewportSignature=BrowserStabilityPolicy.viewportSignature(false,pxW,pxH,profileId,"");
      }
    }
    String seed=activity.fp!=null&&activity.fp.state!=null?activity.fp.state.seed:"";
    String acceptLang=activity.fp!=null?activity.fp.effectiveAcceptLanguages():"";
    ChromiumFingerprintRuntime.applyDesktopPresentationWithResult(view,desktop,pxW/density,pxH/density,density,pageZoom,seed,profileId,acceptLang,resetZoom,forceReapply,applied->{
      if(desktop&&!applied&&tab!=null&&!activity.destroyed&&activity.live(tab,view)){
        tab.desktopMetricsApplied=false;
        tab.lastViewportSignature="";
      }
      if(onReady!=null)onReady.run();
    });
  }

  private String activeDeviceProfileId(){
    try{
      if(activity.fp!=null&&activity.fp.state!=null){
        return activity.fp.state.spec().optString("deviceProfile","");
      }
    }catch(RuntimeException ignored){}
    return "";
  }

  void applyDesktopPresentation(CefriumBrowser view,boolean desktop,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(null,view,desktop,resetZoom,forceReapply,onReady);
  }

  int zoomPercent(){return Math.round(BrowserPreferences.clampZoom(pageZoom)*100f);}

  void setPageZoom(float next){
    float clamped=BrowserPreferences.clampZoom(next);
    pageZoom=clamped;
    BrowserPreferences.savePageZoom(activity,clamped);
    float density=activity.getResources().getDisplayMetrics().density;
    if(density<=0f)density=1f;
    int pxW=activity.content!=null&&activity.content.getWidth()>0?activity.content.getWidth():activity.getResources().getDisplayMetrics().widthPixels;
    for(BrowserActivity.Tab tab:new ArrayList<>(activity.tabs)){
      tab.lastAppliedZoom=clamped;
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()){
        tab.lastZoomHost=extractHost(tab.url);
        if(tab.desktop&&!tab.googleAuthCompatActive){
          ChromiumFingerprintRuntime.applyDesktopZoom(view,pxW/density,clamped);
        }else{
          ChromiumFingerprintRuntime.applyZoom(view,clamped);
        }
      }else{
        tab.lastZoomHost="";
      }
    }
  }

  void onOrientationChanged(){
    if(activity.destroyed)return;
    if(pendingViewportResize!=null){main.removeCallbacks(pendingViewportResize);pendingViewportResize=null;}
    for(BrowserActivity.Tab tab:new ArrayList<>(activity.tabs)){
      tab.lastDesktopW=0;
      tab.lastDesktopH=0;
      tab.lastViewportSignature="";
    }
    main.postDelayed(()->{
      if(activity.destroyed||activity.selected==null||activity.content==null)return;
      int w=activity.content.getWidth(),h=activity.content.getHeight();
      if(w>0&&h>0)onContentLayoutChanged(w,h);
    },60L);
  }

  void clearPending(){
    if(pendingViewportResize!=null){main.removeCallbacks(pendingViewportResize);pendingViewportResize=null;}
    if(pendingInputScroll!=null){main.removeCallbacks(pendingInputScroll);pendingInputScroll=null;}
    if(pendingImeWatchdog!=null){main.removeCallbacks(pendingImeWatchdog);pendingImeWatchdog=null;}
    if(pendingImeFallback!=null){main.removeCallbacks(pendingImeFallback);pendingImeFallback=null;}
    if(pendingMobileScaleStabilize!=null){main.removeCallbacks(pendingMobileScaleStabilize);pendingMobileScaleStabilize=null;}
    if(pendingMobileScaleFollowup!=null){main.removeCallbacks(pendingMobileScaleFollowup);pendingMobileScaleFollowup=null;}
    lockedMobileImeScale=Double.NaN;
    mobileImePinchLocked=false;
  }
}
