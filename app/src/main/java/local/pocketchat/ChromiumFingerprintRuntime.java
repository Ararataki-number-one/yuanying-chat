package local.pocketchat;

import android.os.Looper;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumUserAgentMetadata;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Installs native Chromium (Cefrium 0.22.0) UA/Client-Hints, desktop viewport, and document-start controls. */
final class ChromiumFingerprintRuntime {
  static final String TOKEN="__POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__";
  static final WeakHashMap<CefriumBrowser,Boolean> USED=new WeakHashMap<>();
  static final String[] UNSUPPORTED={"worker","serviceWorker","offscreenCanvas","timezone","hardware","fonts","language","tls","http2","audioGetChannelData","audioWorklet","webglReadPixels"};

  static Prepared prepare(CefriumBrowser browser,ChromiumFingerprintSpec spec,String seed,String asset){
    if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Chromium 指纹设置必须在界面线程应用");
    if(browser==null||spec==null||seed==null||!seed.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Chromium 指纹身份无效");
    if(USED.containsKey(browser))throw new IllegalStateException("指纹配置改变后必须创建新的网页实例");
    boolean protectionScript=spec.scriptsRequired();
    String script=protectionScript?script(asset,spec,seed):null;
    String version=CefriumEngine.chromiumVersion();
    String major=version.split("\\.")[0];
    String ua=spec.desktop()?desktopUserAgent(version):mobileUserAgent(version);
    CefriumBrowser.ScriptHandler handler=null;
    USED.put(browser,Boolean.TRUE);
    try{
      JSONObject metaJson;
      if(spec.desktop()){
        CefriumUserAgentMetadata meta=new CefriumUserAgentMetadata.Builder()
            .addBrand("Chromium",major)
            .addBrand("Not;A=Brand","24")
            .setFullVersion(version)
            .setPlatform("Linux")
            .setPlatformVersion("6.6.0")
            .setArchitecture("x86")
            .setBitness("64")
            .setModel("")
            .setMobile(false)
            .addFormFactor("Desktop")
            .build();
        browser.setUserAgentOverride(ua,meta);
        metaJson=metadataJson(major,version,"Linux","6.6.0","x86","",false,64);
      }else{
        CefriumUserAgentMetadata mobileMeta=new CefriumUserAgentMetadata.Builder()
            .addBrand("Chromium",major)
            .addBrand("Not;A=Brand","24")
            .setFullVersion(version)
            .setPlatform("Android")
            .setPlatformVersion("10.0.0")
            .setArchitecture("arm")
            .setBitness("64")
            .setModel("K")
            .setMobile(true)
            .addFormFactor("Mobile")
            .build();
        browser.setUserAgentOverride(ua,mobileMeta);
        metaJson=metadataJson(major,version,"Android","10.0.0","arm","K",true,64);
      }
      browser.setJavaScriptEnabled(true);
      browser.setPinchToZoomEnabled(true);
      if(script!=null)handler=browser.addDocumentStartJavaScript(script,Collections.singleton("*"));
      JSONObject limits=new JSONObject();
      for(String field:UNSUPPORTED)limits.put(field,"unsupported");
      JSONObject receipt=J.obj(
          "engine","chromium",
          "providerPackage",CefriumEngine.PROVIDER_PACKAGE,
          "providerVersion",version,
          "chromiumVersion",version,
          "sdkVersion",CefriumEngine.sdkVersion(),
          "features",J.obj("documentStart",true,"userAgentMetadata",true,"webRtcIpHandling",true,"embeddedChromium",true),
          "requested",spec.json(),
          "nativeUserAgent",ua,
          "nativeRequested",metaJson,
          "nativeReadback",metaJson,
          "documentStartRegistered",protectionScript&&handler!=null,
          "workerCreationPolicy",J.obj("mode",spec.workers,"scope","page-frame-and-network-interceptor","state",spec.restrictWorkers()?"requested":"not-requested","existingWorkerExecutionControlled",false),
          "scope","document-start-frames",
          "unsupported",limits,
          "fingerprintProtectionVerified",false,
          "workerCoverageVerified",false,
          "pageObserved",false,
          "desktopIdentityScope",spec.desktop()?"embedded-chromium-desktop-ua-ch-and-"+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px-viewport":"embedded-chromium-mobile");
      return new Prepared(handler,receipt,ua,false);
    }catch(Exception failure){
      if(handler!=null)try{handler.remove();}catch(RuntimeException ignored){}
      throw new IllegalStateException("Chromium 指纹设置失败，网页继续保持断网",failure);
    }
  }

  static String desktopUserAgent(String version){
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+version+" Safari/537.36";
  }

  static double zoomFactorToLevel(float zoomFactor){
    return Math.log(BrowserPreferences.clampZoom(zoomFactor))/Math.log(1.2);
  }

  static void applyZoom(CefriumBrowser browser,float zoomFactor){
    if(browser==null||browser.isClosed())return;
    try{browser.setZoomLevel(zoomFactorToLevel(zoomFactor));}catch(RuntimeException ignored){}
  }

  /** Applies native Chromium desktop viewport (CDP Emulation.setDeviceMetricsOverride) + Linux x86_64 UA/platform + page zoom. */
  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,boolean resetZoom,boolean forceReapply){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,BrowserPreferences.ZOOM_DEFAULT,resetZoom,forceReapply,null);
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,BrowserPreferences.ZOOM_DEFAULT,resetZoom,forceReapply,onReady);
  }

  private static JSONObject desktopMetrics(float surfaceDipWidth,float surfaceDipHeight,float displayDensity){
    float dipW=surfaceDipWidth>120f?surfaceDipWidth:390f;
    float dipH=surfaceDipHeight>120f?surfaceDipHeight:640f;
    int targetW=Math.max(BrowserDisplay.DESKTOP_VIEWPORT_WIDTH,Math.round(dipW));
    double scale=Math.min(1.0,dipW/(double)targetW);
    int targetH=Math.max(200,(int)Math.round(dipH/scale));
    float dpr=displayDensity>0f?displayDensity:1f;
    return J.obj(
        "width",targetW,
        "height",targetH,
        "deviceScaleFactor",dpr,
        "mobile",false,
        "scale",scale,
        "screenWidth",1920,
        "screenHeight",1080);
  }

  /** Fast viewport-only resize (e.g. IME open/close) without clearing metrics or re-applying UA. */
  static void updateDesktopViewport(CefriumBrowser browser,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,Runnable onReady){
    if(browser==null||browser.isClosed()){if(onReady!=null)onReady.run();return;}
    final float effectiveZoom=BrowserPreferences.clampZoom(pageZoom);
    final JSONObject metrics;
    try{metrics=desktopMetrics(surfaceDipWidth,surfaceDipHeight,displayDensity);}
    catch(RuntimeException ignored){if(onReady!=null)onReady.run();return;}
    try{
      browser.executeDevToolsMethod("Emulation.setDeviceMetricsOverride",metrics.toString(),(ok,res)->{
        if(Math.abs(effectiveZoom-1.0f)>0.001f)applyZoom(browser,effectiveZoom);
        if(onReady!=null)onReady.run();
      });
    }catch(RuntimeException ignored){
      if(onReady!=null)onReady.run();
    }
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,boolean resetZoom,boolean forceReapply,Runnable onReady){
    if(browser==null||browser.isClosed()){if(onReady!=null)onReady.run();return;}
    final float effectiveZoom=BrowserPreferences.clampZoom(pageZoom);
    if(!desktop){
      try{
        browser.executeDevToolsMethod("Emulation.clearDeviceMetricsOverride","{}",(ok,res)->{
          applyZoom(browser,effectiveZoom);
          if(onReady!=null)onReady.run();
        });
      }catch(RuntimeException ignored){
        applyZoom(browser,effectiveZoom);
        if(onReady!=null)onReady.run();
      }
      return;
    }
    final JSONObject metrics;
    try{
      metrics=desktopMetrics(surfaceDipWidth,surfaceDipHeight,displayDensity);
    }catch(RuntimeException ignored){
      if(onReady!=null)onReady.run();
      return;
    }
    final Runnable applyUaAndZoom=()->{
      if(browser.isClosed()){if(onReady!=null)onReady.run();return;}
      boolean dispatched=false;
      try{
        String version=CefriumEngine.chromiumVersion();
        String major=version.split("\\.")[0];
        JSONArray brands=new JSONArray();
        brands.put(J.obj("brand","Chromium","version",major));
        brands.put(J.obj("brand","Not;A=Brand","version","24"));
        JSONArray fullBrands=new JSONArray();
        fullBrands.put(J.obj("brand","Chromium","version",version));
        fullBrands.put(J.obj("brand","Not;A=Brand","version","24.0.0.0"));
        JSONArray formFactors=new JSONArray().put("Desktop");
        JSONObject meta=J.obj(
            "brands",brands,
            "fullVersionList",fullBrands,
            "fullVersion",version,
            "platform","Linux",
            "platformVersion","6.6.0",
            "architecture","x86",
            "model","",
            "mobile",false,
            "bitness","64",
            "wow64",false,
            "formFactors",formFactors);
        JSONObject params=J.obj(
            "userAgent",desktopUserAgent(version),
            "platform","Linux x86_64",
            "userAgentMetadata",meta);
        browser.executeDevToolsMethod("Emulation.setUserAgentOverride",params.toString(),(ok,res)->{
          applyZoom(browser,effectiveZoom);
          if(onReady!=null)onReady.run();
        });
        dispatched=true;
      }catch(RuntimeException ignored){}
      if(!dispatched){
        applyZoom(browser,effectiveZoom);
        if(onReady!=null)onReady.run();
      }
    };
    final Runnable applyMetrics=()->{
      if(browser.isClosed()){if(onReady!=null)onReady.run();return;}
      try{
        browser.executeDevToolsMethod("Emulation.setDeviceMetricsOverride",metrics.toString(),(ok,res)->applyUaAndZoom.run());
      }catch(RuntimeException ignored){
        applyUaAndZoom.run();
      }
    };
    if(forceReapply){
      try{
        browser.executeDevToolsMethod("Emulation.clearDeviceMetricsOverride","{}",(ok,res)->applyMetrics.run());
      }catch(RuntimeException ignored){
        applyMetrics.run();
      }
    }else{
      applyMetrics.run();
    }
  }

  static String mobileUserAgent(String version){
    return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+version+" Mobile Safari/537.36";
  }

  static String version(String ua){
    if(ua==null)throw new IllegalArgumentException("当前 Chromium 未提供真实请求身份");
    Matcher match=Pattern.compile("(?:Chrome|Chromium)/([0-9]+(?:\\.[0-9]+){3})").matcher(ua);
    if(!match.find())throw new IllegalArgumentException("无法识别真实 Chromium 版本");
    return match.group(1);
  }

  static String userAgent(String actual,boolean desktop){
    version(actual);
    return desktop?actual.replaceAll("\\(Linux; Android[^)]*\\)","(X11; Linux x86_64)").replace(" Mobile",""):actual;
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed){
    if(asset==null||asset.length()>131072||asset.indexOf(TOKEN)<0||asset.indexOf(TOKEN)!=asset.lastIndexOf(TOKEN))
      throw new IllegalArgumentException("Chromium 文档开始脚本缺失或无效");
    return asset.replace(TOKEN,J.obj("schema",1,"seed",seed,"canvas",spec.canvas,"webgl",spec.webgl,"audio",spec.audio,"webrtc",spec.webrtc,"workers",spec.workers).toString());
  }

  private static JSONObject metadataJson(String major,String fullVersion,String platform,String platformVersion,String arch,String model,boolean mobile,int bitness){
    JSONArray brands=new JSONArray();
    brands.put(J.obj("brand","Chromium","majorVersion",major,"fullVersion",fullVersion));
    brands.put(J.obj("brand","Not;A=Brand","majorVersion","24","fullVersion","24.0.0.0"));
    return J.obj("brands",brands,"fullVersion",fullVersion,"platform",platform,"platformVersion",platformVersion,"architecture",arch,"model",model,"mobile",mobile,"bitness",bitness,"wow64",false);
  }

  static final class Prepared implements AutoCloseable {
    CefriumBrowser.ScriptHandler handler;
    final JSONObject fields;
    final String userAgent;
    final boolean desktopViewportAfterLoad;
    Prepared(CefriumBrowser.ScriptHandler handler,JSONObject receipt,String userAgent,boolean desktopViewportAfterLoad){
      this.handler=handler;fields=receipt;this.userAgent=userAgent;this.desktopViewportAfterLoad=desktopViewportAfterLoad;
    }
    JSONObject receipt(){return J.parse(fields.toString());}
    @Override public void close(){
      if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Chromium 指纹清理必须在界面线程执行");
      CefriumBrowser.ScriptHandler current=handler;handler=null;
      if(current!=null)try{current.remove();}catch(RuntimeException ignored){}
    }
  }
}
