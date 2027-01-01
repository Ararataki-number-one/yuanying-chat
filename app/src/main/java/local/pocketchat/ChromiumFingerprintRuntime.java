package local.pocketchat;

import android.os.Looper;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumUserAgentMetadata;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Installs native Chromium (Cefrium 0.22.0) UA/Client-Hints, CDP timezone/locale/hardware/touch, Accept-Language, and document-start controls. */
final class ChromiumFingerprintRuntime {
  private static final Pattern SEED = Pattern.compile("[0-9a-f]{64}");
  private static final Pattern VERSION = Pattern.compile("(?:Chrome|Chromium)/([0-9]+(?:\\.[0-9]+){3})");
  private static final Pattern MOBILE_PLATFORM = Pattern.compile("\\(Linux; Android[^)]*\\)");
  private static final Pattern MAJOR = Pattern.compile("[0-9]+");

  static final String TOKEN="__POCKETCHAT_CHROMIUM_FINGERPRINT_CONFIG__";
  // A closed script registration does not make its browser reusable. Keep weak keys only.
  static final WeakHashMap<CefriumBrowser,Boolean> USED=new WeakHashMap<>();
  static final String[] UNSUPPORTED={"worker","serviceWorker","fonts","tls","http2","audioWorklet"};

  static Prepared prepare(CefriumBrowser browser,ChromiumFingerprintSpec spec,String seed,String asset){
    return prepare(browser,null,spec,seed,asset,"","");
  }

  static Prepared prepare(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String asset,String exitCountryCode,String exitGeoTimezone){
    return prepare(browser,profile,spec,seed,asset,exitCountryCode,exitGeoTimezone,Double.NaN,Double.NaN);
  }

  static Prepared prepare(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String asset,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon){
    return prepare(browser,profile,spec,seed,asset,exitCountryCode,exitGeoTimezone,exitLat,exitLon,FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE);
  }

  static Prepared prepare(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String asset,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon,String appLanguageTag){
    if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Chromium 指纹设置必须在界面线程应用");
    if(browser==null||spec==null||seed==null||!SEED.matcher(seed).matches())throw new IllegalArgumentException("Chromium 指纹身份无效");
    if(USED.containsKey(browser))throw new IllegalStateException("指纹配置改变后必须创建新的网页实例");
    boolean protectionScript=spec.scriptsRequired();
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(spec.deviceProfile,seed,spec.desktop());
    String effectiveTz=FingerprintEnvironmentPolicy.resolveEffectiveTimezone(spec.timezoneMode,exitCountryCode,exitGeoTimezone);
    String effectiveLocaleList=FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode,exitCountryCode,appLanguageTag);
    String effectiveLocale=FingerprintEnvironmentPolicy.primaryLocale(effectiveLocaleList);
    String acceptLang=effectiveLocaleList.isEmpty()?"":FingerprintEnvironmentPolicy.acceptLanguagesForLocale(effectiveLocaleList);
    FingerprintEnvironmentPolicy.GeoPoint geoPt=FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(spec.geolocationMode,exitCountryCode,exitLat,exitLon,seed);
    int cores=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.hardwareMode)
        ?dp.hardwareConcurrency
        :FingerprintEnvironmentPolicy.resolveHardwareConcurrency(spec.hardwareMode,seed,spec.desktop());
    int effectiveMemory=FingerprintEnvironmentPolicy.resolveDeviceMemory(spec.deviceMemoryMode,dp.deviceMemory);
    int[] screenSize=FingerprintEnvironmentPolicy.resolveScreenSize(spec.resolutionMode,dp.screenWidth,dp.screenHeight);
    FingerprintEnvironmentPolicy.WebGlProfile webglProfile=new FingerprintEnvironmentPolicy.WebGlProfile(dp.webglVendor,dp.webglRenderer);
    String version=CefriumEngine.chromiumVersion();
    String ua=dp.buildUserAgent(version);
    String script=protectionScript?script(asset,spec,seed,webglProfile,effectiveTz,effectiveLocale,cdpAcceptLanguage(acceptLang),cores,effectiveMemory,dp,version,ua,geoPt):null;
    CefriumBrowser.ScriptHandler handler=null;
    USED.put(browser,Boolean.TRUE);
    try{
      CefriumUserAgentMetadata meta=nativeMetadata(version)
          .setPlatform(dp.platform)
          .setPlatformVersion(dp.platformVersion)
          .setArchitecture(dp.architecture)
          .setBitness(dp.bitness)
          .setModel(dp.model)
          .setMobile(!dp.desktop)
          .addFormFactor(dp.desktop?"Desktop":"Mobile")
          .build();
      browser.setUserAgentOverride(ua,meta);
      JSONObject metaJson=metadataJson(version,dp.platform,dp.platformVersion,dp.architecture,dp.model,!dp.desktop,64);
      // This is the full Chromium browser. Web content runs inside the isolated Cefrium profile.
      //noinspection SetJavaScriptEnabled
      browser.setJavaScriptEnabled(true);
      browser.setPinchToZoomEnabled(true);
      try{browser.setCookieFilterEnabled(spec.blockThirdPartyCookies);}catch(RuntimeException ignored){}
      boolean acceptApplied=applyNativeEnvironmentOverrides(browser,profile,spec,seed,exitCountryCode,exitGeoTimezone,exitLat,exitLon,appLanguageTag);
      if(script!=null)handler=browser.addDocumentStartJavaScript(script,Collections.singleton("*"));
      JSONObject limits=new JSONObject();
      for(String field:UNSUPPORTED)limits.put(field,"unsupported");
      JSONObject receipt=J.obj(
          "engine","chromium",
          "providerPackage",CefriumEngine.PROVIDER_PACKAGE,
          "providerVersion",version,
          "chromiumVersion",version,
          "sdkVersion",CefriumEngine.sdkVersion(),
          "features",J.obj(
              "documentStart",true,
              "userAgentMetadata",true,
              "webRtcIpHandling",true,
              "embeddedChromium",true,
              "nativeTimezoneCdp",!effectiveTz.isEmpty(),
              "nativeLocaleCdp",!effectiveLocale.isEmpty(),
              "nativeAcceptLanguage",acceptApplied,
              "nativeHardwareCdp",cores>0,
              "thirdPartyCookieFilter",spec.blockThirdPartyCookies,
              "stealthToString",protectionScript),
          "requested",spec.json(),
          "effectiveEnvironment",J.obj(
              "exitCountryCode",exitCountryCode==null?"":exitCountryCode,
              "deviceProfileId",dp.id,
              "deviceProfileLabel",dp.label,
              "deviceModel",dp.model,
              "platformVersion",dp.platformVersion,
              "deviceMemory",effectiveMemory,
              "screenResolution",screenSize[0]+"x"+screenSize[1],
              "doNotTrackMode",spec.doNotTrackMode,
              "timezone",effectiveTz,
              "locale",effectiveLocale,
              "acceptLanguages",acceptLang,
              "hardwareConcurrency",cores,
              "blockThirdPartyCookies",spec.blockThirdPartyCookies,
              "webglMode",spec.webglMode,
              "webglVendor",FingerprintEnvironmentPolicy.WEBGL_REALISTIC.equals(spec.webglMode)?webglProfile.vendor:"",
              "webglRenderer",FingerprintEnvironmentPolicy.WEBGL_REALISTIC.equals(spec.webglMode)?webglProfile.renderer:"",
              "webrtcMode",spec.webrtcMode,
              "geolocationMode",spec.geolocationMode,
              "geolocationCoords",geoPt.shortCoords()),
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
          "desktopIdentityScope",spec.desktop()?"embedded-chromium-desktop-ua-ch-touch0-and-"+BrowserDisplay.DESKTOP_VIEWPORT_WIDTH+"px-viewport":"embedded-chromium-mobile");
      return new Prepared(handler,receipt,ua,false);
    }catch(Exception failure){
      if(handler!=null)try{handler.remove();}catch(RuntimeException ignored){}
      throw new IllegalStateException("Chromium 指纹设置失败，网页继续保持断网",failure);
    }
  }

  /** Applies Chromium-native Accept-Language, CDP timezone, CDP locale, CDP hardwareConcurrency, CDP geolocation, UA-CH device profile, and desktop touch suppression. */
  static boolean applyNativeEnvironmentOverrides(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String exitCountryCode,String exitGeoTimezone){
    return applyNativeEnvironmentOverrides(browser,profile,spec,seed,exitCountryCode,exitGeoTimezone,Double.NaN,Double.NaN);
  }

  static boolean applyNativeEnvironmentOverrides(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon){
    return applyNativeEnvironmentOverrides(browser,profile,spec,seed,exitCountryCode,exitGeoTimezone,exitLat,exitLon,FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE);
  }

  static boolean applyNativeEnvironmentOverrides(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon,String appLanguageTag){
    if(browser==null||browser.isClosed()||spec==null)return false;
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(spec.deviceProfile,seed,spec.desktop());
    String effectiveTz=FingerprintEnvironmentPolicy.resolveEffectiveTimezone(spec.timezoneMode,exitCountryCode,exitGeoTimezone);
    String effectiveLocaleList=FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode,exitCountryCode,appLanguageTag);
    String effectiveLocale=FingerprintEnvironmentPolicy.primaryLocale(effectiveLocaleList);
    String acceptLang=effectiveLocaleList.isEmpty()?"":FingerprintEnvironmentPolicy.acceptLanguagesForLocale(effectiveLocaleList);
    FingerprintEnvironmentPolicy.GeoPoint geoPt=FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(spec.geolocationMode,exitCountryCode,exitLat,exitLon,seed);
    int cores=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.hardwareMode)
        ?dp.hardwareConcurrency
        :FingerprintEnvironmentPolicy.resolveHardwareConcurrency(spec.hardwareMode,seed,spec.desktop());

    boolean acceptOk=false;
    if(profile!=null){
      try{
        String targetAccept=!acceptLang.isEmpty()?acceptLang:Locale.getDefault().toLanguageTag();
        acceptOk=profile.setAcceptLanguages(targetAccept)&&!acceptLang.isEmpty();
      }catch(RuntimeException ignored){}
    }
    try{
      browser.executeDevToolsMethod("Emulation.setTimezoneOverride",J.obj("timezoneId",effectiveTz).toString(),(ok,res)->{});
    }catch(RuntimeException ignored){}
    try{
      browser.executeDevToolsMethod("Emulation.setLocaleOverride",J.obj("locale",effectiveLocale).toString(),(ok,res)->{});
    }catch(RuntimeException ignored){}
    try{
      String version=CefriumEngine.chromiumVersion();
      Brand[] list=greaseBrandList(version);
      JSONObject meta=J.obj(
          "brands",brandJson(list,false),
          "fullVersionList",brandJson(list,true),
          "fullVersion",version,
          "platform",dp.platform,
          "platformVersion",dp.platformVersion,
          "architecture",dp.architecture,
          "model",dp.model,
          "mobile",!dp.desktop,
          "bitness",dp.bitness,
          "wow64",false,
          "formFactors",new JSONArray().put(dp.desktop?"Desktop":"Mobile"));
      JSONObject uaParams=J.obj(
          "userAgent",dp.buildUserAgent(version),
          "platform",dp.jsPlatform(),
          "userAgentMetadata",meta);
      if(!acceptLang.isEmpty())uaParams.put("acceptLanguage",cdpAcceptLanguage(acceptLang));
      browser.executeDevToolsMethod("Emulation.setUserAgentOverride",uaParams.toString(),(ok,res)->{});
    }catch(RuntimeException|JSONException ignored){}
    if(cores>0){
      try{
        browser.executeDevToolsMethod("Emulation.setHardwareConcurrencyOverride",J.obj("hardwareConcurrency",cores).toString(),(ok,res)->{});
      }catch(RuntimeException ignored){}
    }
    if(spec.desktop()){
      try{
        browser.executeDevToolsMethod("Emulation.setTouchEmulationEnabled",J.obj("enabled",false).toString(),(ok,res)->{});
      }catch(RuntimeException ignored){}
    }
    try{
      if(geoPt!=null&&geoPt.hasCoords()){
        browser.executeDevToolsMethod("Emulation.setGeolocationOverride",
            J.obj("latitude",geoPt.latitude,"longitude",geoPt.longitude,"accuracy",geoPt.accuracyMeters).toString(),(ok,res)->{});
      }else if(FingerprintEnvironmentPolicy.GEO_SYSTEM.equals(spec.geolocationMode)){
        browser.executeDevToolsMethod("Emulation.clearGeolocationOverride","{}",(ok,res)->{});
      }
    }catch(RuntimeException ignored){}
    return acceptOk;
  }

  /**
   * Switches a browser surface temporarily to authentic native Android Chrome identity for Google Sign-In / OAuth
   * origins so Desktop emulation (macOS/Windows UA vs Android hardware/plugins/touch) never triggers BotGuard rrk=46.
   */
  static void applyGoogleAuthIdentity(CefriumBrowser browser,ChromiumFingerprintSpec spec,String exitCountryCode){
    applyGoogleAuthIdentity(browser,spec,exitCountryCode,FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE);
  }

  static void applyGoogleAuthIdentity(CefriumBrowser browser,ChromiumFingerprintSpec spec,String exitCountryCode,String appLanguageTag){
    if(browser==null||browser.isClosed())return;
    String version=CefriumEngine.chromiumVersion();
    String ua=GoogleAuthCompatPolicy.nativeAndroidChromeUserAgent(version);
    String effectiveLocaleList=spec==null?"":FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode,exitCountryCode,appLanguageTag);
    String acceptLang=effectiveLocaleList.isEmpty()?"":FingerprintEnvironmentPolicy.acceptLanguagesForLocale(effectiveLocaleList);
    try{
      CefriumUserAgentMetadata meta=nativeMetadata(version)
          .setPlatform("Android")
          .setPlatformVersion("15.0.0")
          .setArchitecture("arm")
          .setBitness("64")
          .setModel("K")
          .setMobile(true)
          .addFormFactor("Mobile")
          .build();
      browser.setUserAgentOverride(ua,meta);
    }catch(RuntimeException ignored){}
    try{browser.setCookieFilterEnabled(false);}catch(RuntimeException ignored){}
    try{
      Brand[] list=greaseBrandList(version);
      JSONObject meta=J.obj(
          "brands",brandJson(list,false),
          "fullVersionList",brandJson(list,true),
          "fullVersion",version,
          "platform","Android",
          "platformVersion","15.0.0",
          "architecture","arm",
          "model","K",
          "mobile",true,
          "bitness","64",
          "wow64",false,
          "formFactors",new JSONArray().put("Mobile"));
      JSONObject uaParams=J.obj("userAgent",ua,"platform","Linux armv8l","userAgentMetadata",meta);
      if(!acceptLang.isEmpty())uaParams.put("acceptLanguage",cdpAcceptLanguage(acceptLang));
      browser.executeDevToolsMethod("Emulation.setUserAgentOverride",uaParams.toString(),(ok,res)->{});
    }catch(RuntimeException|JSONException ignored){}
    try{
      browser.executeDevToolsMethod("Emulation.clearDeviceMetricsOverride","{}",(ok,res)->{
        resetPageScaleFactor(browser);
        applyZoom(browser,BrowserPreferences.ZOOM_DEFAULT);
        nudgeSurfaceComposite(browser);
      });
    }catch(RuntimeException ignored){}
    try{browser.executeDevToolsMethod("Emulation.setTouchEmulationEnabled",J.obj("enabled",false).toString(),(ok,res)->{});}catch(RuntimeException ignored){}
  }

  /** Restores the environment's configured Desktop/Mobile UA, Client Hints, and cookie policy after leaving Google Auth. */
  static void restoreEnvironmentIdentity(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon){
    restoreEnvironmentIdentity(browser,profile,spec,seed,exitCountryCode,exitGeoTimezone,exitLat,exitLon,FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE);
  }

  static void restoreEnvironmentIdentity(CefriumBrowser browser,CefriumProfile profile,ChromiumFingerprintSpec spec,String seed,String exitCountryCode,String exitGeoTimezone,double exitLat,double exitLon,String appLanguageTag){
    if(browser==null||browser.isClosed()||spec==null||seed==null)return;
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(spec.deviceProfile,seed,spec.desktop());
    String version=CefriumEngine.chromiumVersion();
    String ua=dp.buildUserAgent(version);
    try{
      CefriumUserAgentMetadata meta=nativeMetadata(version)
          .setPlatform(dp.platform)
          .setPlatformVersion(dp.platformVersion)
          .setArchitecture(dp.architecture)
          .setBitness(dp.bitness)
          .setModel(dp.model)
          .setMobile(!dp.desktop)
          .addFormFactor(dp.desktop?"Desktop":"Mobile")
          .build();
      browser.setUserAgentOverride(ua,meta);
    }catch(RuntimeException ignored){}
    try{browser.setCookieFilterEnabled(spec.blockThirdPartyCookies);}catch(RuntimeException ignored){}
    applyNativeEnvironmentOverrides(browser,profile,spec,seed,exitCountryCode,exitGeoTimezone,exitLat,exitLon,appLanguageTag);
  }

  /** Strips HTTP ;q= weights so CDP Emulation.setUserAgentOverride populates clean BCP-47 tags in navigator.languages. */
  static String cdpAcceptLanguage(String acceptLang){
    if(acceptLang==null||acceptLang.isEmpty())return "";
    StringBuilder out=new StringBuilder();
    for(String part:acceptLang.split(",")){
      int semi=part.indexOf(';');
      String tag=(semi>=0?part.substring(0,semi):part).trim();
      if(tag.isEmpty())continue;
      if(out.length()>0)out.append(',');
      out.append(tag);
    }
    return out.toString();
  }

  static String desktopUserAgent(String version){
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+version+" Safari/537.36";
  }

  static double zoomFactorToLevel(float zoomFactor){
    return BrowserStabilityPolicy.zoomFactorToCefriumLevel(BrowserPreferences.clampZoom(zoomFactor));
  }

  static double desktopZoomFactor(float surfaceDipWidth,float pageZoom){
    return BrowserStabilityPolicy.desktopZoomFactor(
        surfaceDipWidth,BrowserDisplay.DESKTOP_VIEWPORT_WIDTH,BrowserPreferences.clampZoom(pageZoom));
  }

  static void applyZoom(CefriumBrowser browser,float zoomFactor){
    if(browser==null||browser.isClosed())return;
    try{browser.setZoomLevel(zoomFactorToLevel(zoomFactor));}catch(RuntimeException ignored){}
  }

  static void applyDesktopZoom(CefriumBrowser browser,float surfaceDipWidth,float pageZoom){
    if(browser==null||browser.isClosed())return;
    try{
      browser.setZoomLevel(BrowserStabilityPolicy.zoomFactorToCefriumLevel(desktopZoomFactor(surfaceDipWidth,pageZoom)));
    }catch(RuntimeException ignored){}
  }

  static void setPageScaleFactor(CefriumBrowser browser,double scale){
    if(browser==null||browser.isClosed())return;
    double safe=BrowserStabilityPolicy.sanitizeMobileImeScale(scale);
    if(Double.isNaN(safe))return;
    try{browser.executeDevToolsMethod("Emulation.setPageScaleFactor",J.obj("pageScaleFactor",safe).toString(),(ok,res)->{});}
    catch(RuntimeException ignored){}
  }

  static void resetPageScaleFactor(CefriumBrowser browser){
    if(browser==null||browser.isClosed())return;
    try{browser.executeDevToolsMethod("Emulation.resetPageScaleFactor","{}",(ok,res)->{});}
    catch(RuntimeException ignored){}
  }

  /** Applies native Chromium desktop zoom (without Emulation.setDeviceMetricsOverride scale<1) so OOPIF hit-testing stays 100% intact. */
  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,boolean resetZoom,boolean forceReapply){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,BrowserPreferences.ZOOM_DEFAULT,"","",resetZoom,forceReapply,null);
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,BrowserPreferences.ZOOM_DEFAULT,"","",resetZoom,forceReapply,onReady);
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,"","",resetZoom,forceReapply,onReady);
  }

  /** Triggers native Chromium compositor invalidation + SurfaceContainer repaint after viewport/visibility transitions. */
  static void nudgeSurfaceComposite(CefriumBrowser browser){
    if(browser==null||browser.isClosed())return;
    try{browser.invalidate();}catch(RuntimeException ignored){}
    try{
      android.widget.FrameLayout container=browser.getSurfaceContainer();
      if(container!=null)container.postInvalidateOnAnimation();
    }catch(RuntimeException ignored){}
  }

  /** Fast viewport-only resize (e.g. orientation/IME/origin commit) using native Chromium zoom level. */
  static void updateDesktopViewport(CefriumBrowser browser,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,Runnable onReady){
    updateDesktopViewport(browser,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,"","",onReady);
  }

  static void updateDesktopViewport(CefriumBrowser browser,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,Runnable onReady){
    updateDesktopViewport(browser,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,seed,"",onReady);
  }

  static void updateDesktopViewport(CefriumBrowser browser,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,String deviceProfileId,Runnable onReady){
    updateDesktopViewportWithResult(browser,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,seed,deviceProfileId,onReady==null?null:ok->onReady.run());
  }

  static void updateDesktopViewportWithResult(CefriumBrowser browser,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,String deviceProfileId,java.util.function.Consumer<Boolean> onResult){
    if(browser==null||browser.isClosed()){if(onResult!=null)onResult.accept(false);return;}
    final float effectiveZoom=BrowserPreferences.clampZoom(pageZoom);
    // Avoid CDP Emulation.setDeviceMetricsOverride(scale < 1): Chromium 158 ScreenMetricsEmulator breaks
    // Viz kHitTestAsk / InputTargetClient::FrameSinkIdAt routing into cross-origin OOPIFs on Android
    // (causing all taps to fall onto the parent <IFRAME> element). Native Chromium browser zoom propagates
    // cleanly across the entire FrameTree and keeps OOPIF hit-testing pixel-accurate.
    applyDesktopZoom(browser,surfaceDipWidth,effectiveZoom);
    nudgeSurfaceComposite(browser);
    if(onResult!=null)onResult.accept(true);
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,String acceptLanguage,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentation(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,seed,"",acceptLanguage,resetZoom,forceReapply,onReady);
  }

  static void applyDesktopPresentation(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,String deviceProfileId,String acceptLanguage,boolean resetZoom,boolean forceReapply,Runnable onReady){
    applyDesktopPresentationWithResult(browser,desktop,surfaceDipWidth,surfaceDipHeight,displayDensity,pageZoom,seed,deviceProfileId,acceptLanguage,resetZoom,forceReapply,onReady==null?null:ok->onReady.run());
  }

  static void applyDesktopPresentationWithResult(CefriumBrowser browser,boolean desktop,float surfaceDipWidth,float surfaceDipHeight,float displayDensity,float pageZoom,String seed,String deviceProfileId,String acceptLanguage,boolean resetZoom,boolean forceReapply,java.util.function.Consumer<Boolean> onResult){
    if(browser==null||browser.isClosed()){if(onResult!=null)onResult.accept(false);return;}
    final float effectiveZoom=BrowserPreferences.clampZoom(pageZoom);
    final Runnable applyNativeZoom=()->{
      if(browser.isClosed()){if(onResult!=null)onResult.accept(false);return;}
      if(desktop){
        applyDesktopZoom(browser,surfaceDipWidth,effectiveZoom);
      }else{
        applyZoom(browser,effectiveZoom);
      }
      nudgeSurfaceComposite(browser);
      if(onResult!=null)onResult.accept(true);
    };
    try{
      browser.executeDevToolsMethod("Emulation.clearDeviceMetricsOverride","{}",(ok,res)->applyNativeZoom.run());
    }catch(RuntimeException ignored){
      applyNativeZoom.run();
    }
  }

  static String mobileUserAgent(String version){
    return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"+version+" Mobile Safari/537.36";
  }

  static String version(String ua){
    if(ua==null)throw new IllegalArgumentException("当前 Chromium 未提供真实请求身份");
    Matcher match=VERSION.matcher(ua);
    if(!match.find())throw new IllegalArgumentException("无法识别真实 Chromium 版本");
    return match.group(1);
  }

  static String userAgent(String actual,boolean desktop){
    version(actual);
    return desktop?MOBILE_PLATFORM.matcher(actual).replaceAll("(X11; Linux x86_64)").replace(" Mobile",""):actual;
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed){
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(spec.deviceProfile,seed,spec.desktop());
    FingerprintEnvironmentPolicy.WebGlProfile gl=new FingerprintEnvironmentPolicy.WebGlProfile(dp.webglVendor,dp.webglRenderer);
    int cores=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.hardwareMode)
        ?dp.hardwareConcurrency
        :FingerprintEnvironmentPolicy.resolveHardwareConcurrency(spec.hardwareMode,seed,spec.desktop());
    int mem=FingerprintEnvironmentPolicy.resolveDeviceMemory(spec.deviceMemoryMode,dp.deviceMemory);
    return script(asset,spec,seed,gl,"","",cores,mem);
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed,FingerprintEnvironmentPolicy.WebGlProfile gl,String effectiveTz,String effectiveLocale,int cores,int deviceMemory){
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(spec.deviceProfile,seed,spec.desktop());
    return script(asset,spec,seed,gl,effectiveTz,effectiveLocale,cores,deviceMemory,dp);
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed,FingerprintEnvironmentPolicy.WebGlProfile gl,String effectiveTz,String effectiveLocale,int cores,int deviceMemory,DeviceProfileCatalog.Profile dp){
    String ver=CefriumEngine.chromiumVersion();
    String ua=dp==null?"":dp.buildUserAgent(ver);
    return script(asset,spec,seed,gl,effectiveTz,effectiveLocale,"",cores,deviceMemory,dp,ver,ua);
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed,FingerprintEnvironmentPolicy.WebGlProfile gl,String effectiveTz,String effectiveLocale,String acceptLanguages,int cores,int deviceMemory,DeviceProfileCatalog.Profile dp,String chromiumVersion,String userAgent){
    return script(asset,spec,seed,gl,effectiveTz,effectiveLocale,acceptLanguages,cores,deviceMemory,dp,chromiumVersion,userAgent,null);
  }

  static String script(String asset,ChromiumFingerprintSpec spec,String seed,FingerprintEnvironmentPolicy.WebGlProfile gl,String effectiveTz,String effectiveLocale,String acceptLanguages,int cores,int deviceMemory,DeviceProfileCatalog.Profile dp,String chromiumVersion,String userAgent,FingerprintEnvironmentPolicy.GeoPoint geoPt){
    if(asset==null||asset.length()>262144||asset.indexOf(TOKEN)<0||asset.indexOf(TOKEN)!=asset.lastIndexOf(TOKEN))
      throw new IllegalArgumentException("Chromium 文档开始脚本缺失或无效");
    JSONArray langArr=new JSONArray();
    if(acceptLanguages!=null&&!acceptLanguages.isEmpty()){
      for(String part:acceptLanguages.split(",")){
        String tag=part.trim();
        if(!tag.isEmpty())langArr.put(tag);
      }
    }else if(effectiveLocale!=null&&!effectiveLocale.isEmpty()){
      langArr.put(effectiveLocale);
    }
    int[] resolvedScreen=FingerprintEnvironmentPolicy.resolveScreenSize(
        spec.resolutionMode,dp==null?1920:dp.screenWidth,dp==null?1080:dp.screenHeight);
    Brand[] list=greaseBrandList(chromiumVersion);
    JSONObject cfg=J.obj(
        "schema",1,
        "seed",seed,
        "desktop",spec.desktop(),
        "canvas",spec.canvas,
        "webgl",spec.webgl,
        "webglMode",spec.webglMode,
        "webglVendor",gl==null?"":gl.vendor,
        "webglRenderer",gl==null?"":gl.renderer,
        "webgpuVendor",dp==null?"":dp.webgpuVendor(),
        "webgpuArchitecture",dp==null?"":dp.webgpuArchitecture(),
        "webgpuDescription",dp==null?"":dp.webgpuDescription(),
        "screenWidth",resolvedScreen[0],
        "screenHeight",resolvedScreen[1],
        "dpr",spec.desktop()?((dp!=null&&"macOS".equals(dp.platform))?2:1):0,
        "jsPlatform",dp==null?(spec.desktop()?"Linux x86_64":"Linux armv8l"):dp.jsPlatform(),
        "osPlatform",dp==null?(spec.desktop()?"Linux":"Android"):dp.platform,
        "osPlatformVersion",dp==null?"":dp.platformVersion,
        "architecture",dp==null?(spec.desktop()?"x86":"arm"):dp.architecture,
        "bitness",dp==null?"64":dp.bitness,
        "deviceModel",dp==null?"":dp.model,
        "chromiumVersion",chromiumVersion==null?"":chromiumVersion,
        "uaBrands",brandJson(list,false),
        "uaFullVersionList",brandJson(list,true),
        "userAgent",userAgent==null?"":userAgent,
        "audio",spec.audio,
        "webrtc",spec.webrtc,
        "webrtcMode",spec.webrtcMode,
        "clientRects",spec.clientRects,
        "workers",spec.workers,
        "timezone",effectiveTz==null?"":effectiveTz,
        "locale",effectiveLocale==null?"":effectiveLocale,
        "languages",langArr,
        "hardwareConcurrency",cores,
        "deviceMemory",deviceMemory,
        "doNotTrackMode",spec.doNotTrackMode,
        "geolocationMode",spec.geolocationMode,
        "geoHasCoords",geoPt!=null&&geoPt.hasCoords(),
        "geoLat",geoPt!=null&&geoPt.hasCoords()?geoPt.latitude:0.0,
        "geoLon",geoPt!=null&&geoPt.hasCoords()?geoPt.longitude:0.0,
        "geoAccuracy",geoPt!=null&&geoPt.hasCoords()?geoPt.accuracyMeters:40.0);
    return asset.replace(TOKEN,cfg.toString());
  }

  private static final String[] GREASE_CHARS={" ","(",":","-",".","/",")",";","=","?","_"};
  private static final String[] GREASE_VERSIONS={"8","99","24"};
  private static final int[][] PERMUTATIONS={{0,1,2},{0,2,1},{1,0,2},{1,2,0},{2,0,1},{2,1,0}};

  record Brand(String brand,String majorVersion,String fullVersion) {}

  /** Official Chromium GetUserAgentBrandList eleven-character GREASE table and ShuffleBrandList destination order. */
  static Brand[] greaseBrandList(String fullVersion){
    String full=fullVersion==null?"":fullVersion.trim();
    int major;
    try{
      int dot=full.indexOf('.');
      String first=dot<0?full:full.substring(0,dot);
      if(!MAJOR.matcher(first).matches())throw new NumberFormatException();
      major=Integer.parseInt(first);
      if(dot<0)full=major+".0.0.0";
    }catch(NumberFormatException invalid){
      major=158;
      full="158.0.0.0";
    }
    int i=major%GREASE_CHARS.length;
    String name="Not"+GREASE_CHARS[i]+"A"+GREASE_CHARS[(i+1)%GREASE_CHARS.length]+"Brand";
    String version=GREASE_VERSIONS[major%GREASE_VERSIONS.length];
    int[] order=PERMUTATIONS[major%PERMUTATIONS.length];
    Brand[] out=new Brand[3];
    out[order[0]]=new Brand(name,version,version+".0.0.0");
    out[order[1]]=new Brand("Chromium",String.valueOf(major),full);
    out[order[2]]=new Brand("Google Chrome",String.valueOf(major),full);
    return out;
  }

  private static CefriumUserAgentMetadata.Builder nativeMetadata(String version){
    CefriumUserAgentMetadata.Builder builder=new CefriumUserAgentMetadata.Builder();
    for(Brand b:greaseBrandList(version))builder.addBrand(b.brand(),b.majorVersion());
    return builder.setFullVersion(version);
  }

  private static JSONArray brandJson(Brand[] list,boolean full){
    JSONArray out=new JSONArray();
    for(Brand b:list)out.put(J.obj("brand",b.brand(),"version",full?b.fullVersion():b.majorVersion()));
    return out;
  }

  private static JSONObject metadataJson(String fullVersion,String platform,String platformVersion,String arch,String model,boolean mobile,int bitness){
    JSONArray brands=new JSONArray();
    for(Brand b:greaseBrandList(fullVersion)){
      brands.put(J.obj("brand",b.brand(),"majorVersion",b.majorVersion(),"fullVersion",b.fullVersion()));
    }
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
