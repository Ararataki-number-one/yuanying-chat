package local.pocketchat;

import android.content.Intent;
import android.widget.LinearLayout;
import com.cefrium.CefriumBrowser;
import java.util.*;
import org.json.*;

/** Manages per-environment Chromium fingerprint state, surface binding, page self-test observation, and gated file delivery. */
final class BrowserFingerprintController {
  final BrowserActivity a;
  final ChromiumFingerprintJobs jobs;
  final String runtimeEpoch=UUID.randomUUID().toString();
  volatile ChromiumFingerprintStore.State state;
  ChromiumFingerprintSpec spec;
  String script,error="",provider="";
  JSONObject receipt=new JSONObject();
  volatile boolean loading,saving,stateReady,revalidating;
  boolean observing,openAfterLoad;
  long loadGeneration,surfaceGeneration,observationGeneration;
  Runnable observationTimeout;
  FileChoice fileChoice;
  Intent fileResult;
  int fileRequest;

  static final class FileChoice {
    final BrowserFiles.Pending pending;
    final BrowserActivity.Tab tab;
    final CefriumBrowser view;
    final ChromiumFingerprintStore.State policy;
    final long surface,navigation;
    final String url,providerPackage,providerVersion;
    FileChoice(BrowserFiles.Pending pending,BrowserActivity.Tab tab){
      this.pending=pending;this.tab=tab;view=tab.web;policy=tab.fingerprintPolicy;surface=tab.surfaceGeneration;
      navigation=tab.generation;url=pending.url;providerPackage=tab.fingerprintProviderPackage;providerVersion=tab.fingerprintProviderVersion;
    }
  }

  BrowserFingerprintController(BrowserActivity activity){
    this.a=activity;
    this.jobs=activity.createFingerprintJobs();
  }

  static boolean samePolicy(ChromiumFingerprintStore.State first,ChromiumFingerprintStore.State second){
    return ChromiumFingerprintJobs.samePolicy(first,second);
  }

  String providerKey(){return CefriumEngine.providerKey();}

  boolean providerMatches(BrowserActivity.Tab tab){
    return tab!=null&&CefriumEngine.PROVIDER_PACKAGE.equals(tab.fingerprintProviderPackage)
        &&CefriumEngine.chromiumVersion().equals(tab.fingerprintProviderVersion);
  }

  boolean traffic(BrowserActivity.Tab tab,CefriumBrowser view){
    return trafficIo(tab,view)&&!view.isClosed();
  }

  /** Thread-safe check callable from Chromium's IO thread (never touches main-thread-only CefriumBrowser methods). */
  boolean trafficIo(BrowserActivity.Tab tab,CefriumBrowser view){
    return !a.destroyed&&stateReady&&!loading&&!saving&&tab!=null&&view!=null&&tab.web==view
        &&tab.fingerprintReady&&tab.fingerprint!=null&&state!=null&&tab.fingerprintPolicy==state
        &&a.runtime!=null&&a.runtime.allowed();
  }

  boolean bindingCurrent(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding binding){
    return tab!=null&&a.foreground&&a.selected==tab&&a.live(tab,view)
        &&!loading&&!saving&&stateReady
        &&state==expectedState&&tab.fingerprintPolicy==expectedState&&tab.fingerprint!=null
        &&binding!=null&&tab.fingerprintBinding==binding
        &&binding.providerPackage.equals(tab.fingerprintProviderPackage)
        &&binding.providerVersion.equals(tab.fingerprintProviderVersion)
        &&binding.runtimeEpoch.equals(runtimeEpoch)
        &&binding.surfaceGeneration==tab.surfaceGeneration
        &&binding.navigationGeneration==tab.generation&&providerMatches(tab);
  }

  boolean current(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding binding){
    return bindingCurrent(tab,view,expectedState,binding)&&tab.fingerprintReady;
  }

  void syncTraffic(){
    for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!traffic(tab,view)){
        try{if(!view.isClosed())view.stopLoading();}catch(RuntimeException ignored){}
      }
    }
  }

  static String problem(Exception err){
    String value=err.getMessage();
    return value==null||value.trim().isEmpty()?"配置或内核能力未确认":value.replace('\n',' ').replace('\r',' ').substring(0,Math.min(220,value.length()));
  }

  boolean readyForSurface(){
    return stateReady&&!loading&&!saving&&state!=null&&spec!=null&&script!=null;
  }

  String pendingReason(){
    return error.isEmpty()?"正在确认此环境的独立 Chromium 配置…":error;
  }

  void prepareSurface(BrowserActivity.Tab tab,CefriumBrowser view,boolean adoptedPopup)throws Exception{
    ChromiumFingerprintStore.State policy=state;
    tab.fingerprintPolicy=policy;
    tab.surfaceGeneration=++surfaceGeneration;
    tab.fingerprintReady=adoptedPopup;
    tab.fingerprintStarted=adoptedPopup;
    String exitCc=currentExitCountryCode();
    String exitTz=currentExitTimezone();
    double[] exitCoords=currentExitCoordinates();
    double exitLat=exitCoords!=null?exitCoords[0]:Double.NaN;
    double exitLon=exitCoords!=null?exitCoords[1]:Double.NaN;
    tab.fingerprint=ChromiumFingerprintRuntime.prepare(view,a.runtime==null?null:a.runtime.profile(),spec,policy.seed,script,exitCc,exitTz,exitLat,exitLon,currentAppLanguage());
    JSONObject nativeReceipt=tab.fingerprint.receipt();
    tab.fingerprintProviderPackage=nativeReceipt.getString("providerPackage");
    tab.fingerprintProviderVersion=nativeReceipt.getString("providerVersion");
    tab.desktop=spec.desktop();
    if(!providerMatches(tab))throw new IllegalStateException("Chromium 内核版本不一致，请重新打开浏览器");
  }

  String currentExitCountryCode(){
    String cc=a.networkUi!=null?a.networkUi.exitCountryCode():"";
    if(!cc.isEmpty())return cc;
    if(a.runtime!=null&&a.runtime.route!=null){
      ChromiumRuntime.Route route=a.runtime.route;
      if(route.receipt!=null&&a.runtime.network!=null){
        String ip=a.runtime.network.exitIp;
        cc=NetworkRegion.countryCode(a.runtime.context,ip);
        if(cc.isEmpty()&&a.runtime.network.settings!=null){
          cc=NetworkCountryHint.code(a.runtime.network.settings.optString("exitRegion",""));
        }
      }else if(route.remoteInternal!=null){
        cc=route.remoteInternal.exitCountryCode;
      }
    }
    return cc==null?"":cc.trim().toUpperCase(Locale.ROOT);
  }

  String currentExitTimezone(){
    String tz=a.networkUi!=null?a.networkUi.exitTimezone():"";
    if(!tz.isEmpty())return tz;
    if(a.runtime!=null&&a.runtime.route!=null&&a.runtime.route.receipt!=null&&a.runtime.network!=null){
      return NetworkRegion.timezone(a.runtime.context,a.runtime.network.exitIp);
    }
    return "";
  }

  String currentAppLanguage(){
    return AppLanguage.currentUiLanguage(a);
  }

  String effectiveAcceptLanguages(){
    if(spec==null)return "";
    String loc=FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode,currentExitCountryCode(),currentAppLanguage());
    return loc.isEmpty()?"":FingerprintEnvironmentPolicy.acceptLanguagesForLocale(loc);
  }

  double[] currentExitCoordinates(){
    if(a.networkUi!=null){
      double lat=a.networkUi.exitLatitude(),lon=a.networkUi.exitLongitude();
      if(!Double.isNaN(lat)&&!Double.isNaN(lon))return new double[]{lat,lon};
    }
    if(a.runtime!=null&&a.runtime.route!=null&&a.runtime.route.receipt!=null&&a.runtime.network!=null){
      return NetworkRegion.coordinates(a.runtime.context,a.runtime.network.exitIp);
    }
    return null;
  }

  /** Dynamically updates native CDP timezone/locale/geolocation and Accept-Language when exit IP geolocation resolves. */
  void onExitGeoUpdated(String countryCode,String geoTimezone){
    onExitGeoUpdated(countryCode,geoTimezone,Double.NaN,Double.NaN);
  }

  void onExitGeoUpdated(String countryCode,String geoTimezone,double exitLat,double exitLon){
    if(a.destroyed||!stateReady||spec==null||state==null)return;
    boolean autoTz=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.timezoneMode);
    boolean autoLoc=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.localeMode);
    boolean autoGeo=FingerprintEnvironmentPolicy.GEO_AUTO.equals(spec.geolocationMode);
    if(!autoTz&&!autoLoc&&!autoGeo)return;
    com.cefrium.CefriumProfile profile=a.runtime==null?null:a.runtime.profile();
    String appLang=currentAppLanguage();
    for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()&&!tab.googleAuthCompatActive){
        ChromiumFingerprintRuntime.applyNativeEnvironmentOverrides(view,profile,spec,state.seed,countryCode,geoTimezone,exitLat,exitLon,appLang);
      }
    }
  }

  FingerprintEnvironmentPolicy.AuditReport auditCurrentEnvironment(){
    ChromiumFingerprintSpec activeSpec=spec!=null?spec:ChromiumFingerprintSpec.defaults();
    String seed=state!=null?state.seed:"";
    String exitCc=currentExitCountryCode();
    String exitTz=currentExitTimezone();
    String effTz=FingerprintEnvironmentPolicy.resolveEffectiveTimezone(activeSpec.timezoneMode,exitCc,exitTz);
    String effLocList=FingerprintEnvironmentPolicy.resolveEffectiveLocale(activeSpec.localeMode,exitCc,currentAppLanguage());
    String effLoc=FingerprintEnvironmentPolicy.primaryLocale(effLocList);
    boolean intentionalLocale=FingerprintEnvironmentPolicy.MODE_APP.equals(activeSpec.localeMode)
        ||FingerprintEnvironmentPolicy.isCustomLocaleMode(activeSpec.localeMode);
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(activeSpec.deviceProfile,seed,activeSpec.desktop());
    int cores=FingerprintEnvironmentPolicy.MODE_AUTO.equals(activeSpec.hardwareMode)
        ?dp.hardwareConcurrency
        :FingerprintEnvironmentPolicy.resolveHardwareConcurrency(activeSpec.hardwareMode,seed,activeSpec.desktop());
    return FingerprintEnvironmentPolicy.auditConsistency(
        exitCc,exitTz,effTz,TimeZone.getDefault().getID(),
        effLoc,Locale.getDefault().toLanguageTag(),
        activeSpec.desktop(),activeSpec.canvas,activeSpec.webglMode,activeSpec.audio,
        activeSpec.webrtcMode,activeSpec.clientRects,cores,intentionalLocale);
  }

  void clearTabOnRetire(BrowserActivity.Tab tab){
    retireBinding(tab);
    if(tab==a.selected)invalidateObservation();
    tab.fingerprintReady=false;tab.fingerprintValidating=false;tab.fingerprintStarted=false;
    if(fileChoice!=null&&fileChoice.tab==tab)cancelFileResult(null);
  }

  /**
   * Non-disruptive resume check: keeps all live tabs, SSE streams, and WebSockets running without calling
   * stopLoading() or blocking IO traffic unless the persisted fingerprint policy or engine version actually changed.
   */
  void revalidateOnResume(){
    if(a.destroyed||loading||saving||revalidating)return;
    if(!readyForSurface()){loadState();return;}
    revalidating=true;
    long generation=++loadGeneration;
    jobs.load(script,loaded->{
      revalidating=false;
      if(a.destroyed||generation!=loadGeneration||loading||saving)return;
      ChromiumFingerprintStore.State loadedState=loaded.state;
      ChromiumFingerprintSpec loadedSpec=loaded.spec;
      String nextProvider=providerKey();
      boolean changed=!samePolicy(state,loadedState)||!nextProvider.equals(provider);
      if(!changed){
        spec=loadedSpec;script=loaded.script;error="";
        if(a.selected!=null)ensureBinding(a.selected);
        drainFileResult();
        if(openAfterLoad){openAfterLoad=false;showSettings();}
        return;
      }
      // Stored policy actually changed while backgrounded: transition cleanly and rebuild tabs.
      stateReady=false;
      invalidateObservation();
      if(a.selected!=null)retireBinding(a.selected);
      syncTraffic();
      final long workerPolicy=a.runtime==null?0:a.runtime.beginWorkerPolicy();
      if(a.files!=null)a.files.cancelActiveDownload();
      for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
        a.retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=loadedSpec.desktop();
      }
      state=loadedState;spec=loadedSpec;script=loaded.script;provider=nextProvider;error="";
      if(a.runtime==null||!a.runtime.confirmWorkerPolicy(workerPolicy,loadedState.identity,loadedState.revision,loadedSpec.restrictWorkers())){
        stateReady=false;
        error="Chromium 后台 Worker 策略未获内核确认，网页联网已暂停";
        syncTraffic();
        cancelFileResult("指纹配置未确认，未向网页交付所选文件");
        a.message(error);return;
      }
      stateReady=true;
      syncTraffic();a.showSelected();drainFileResult();a.updateChrome();
      if(openAfterLoad){openAfterLoad=false;showSettings();}
    },failure->{
      revalidating=false;
      if(a.destroyed||generation!=loadGeneration||loading||saving)return;
      stateReady=false;
      error="Chromium 指纹配置未确认："+problem(failure);
      syncTraffic();
      cancelFileResult("指纹配置未确认，未向网页交付所选文件");
      a.message(error);
    });
  }

  void loadState(){
    if(a.destroyed||loading||saving)return;
    revalidating=false;
    loading=true;stateReady=false;long generation=++loadGeneration;
    final long workerPolicy=a.runtime==null?0:a.runtime.beginWorkerPolicy();
    invalidateObservation();
    if(a.selected!=null)retireBinding(a.selected);
    syncTraffic();
    jobs.load(script,loaded->{
      if(a.destroyed||generation!=loadGeneration)return;
      ChromiumFingerprintStore.State loadedState=loaded.state;
      ChromiumFingerprintSpec loadedSpec=loaded.spec;
      String nextProvider=providerKey();
      boolean changed=!samePolicy(state,loadedState)||!nextProvider.equals(provider);
      boolean rebuild=changed&&state!=null;
      if(changed){
        if(a.files!=null)a.files.cancelActiveDownload();
        for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
          a.retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=loadedSpec.desktop();
        }
        state=loadedState;
      }
      spec=loadedSpec;script=loaded.script;provider=nextProvider;
      error="";loading=false;
      if(a.runtime==null||!a.runtime.confirmWorkerPolicy(workerPolicy,loadedState.identity,loadedState.revision,loadedSpec.restrictWorkers())){
        stateReady=false;
        error="Chromium 后台 Worker 策略未获内核确认，网页联网已暂停";
        syncTraffic();
        cancelFileResult("指纹配置未确认，未向网页交付所选文件");
        a.message(error);return;
      }
      stateReady=true;
      syncTraffic();a.showSelected();drainFileResult();a.updateChrome();
      if(openAfterLoad){openAfterLoad=false;showSettings();}
    },failure->{
      if(a.destroyed||generation!=loadGeneration)return;
      loading=false;stateReady=false;
      error="Chromium 指纹配置未确认："+problem(failure);
      syncTraffic();
      cancelFileResult("指纹配置未确认，未向网页交付所选文件");
      a.message(error);
    });
  }

  JSONObject nativeFields(JSONObject nativeReceipt){
    JSONObject workerNetwork=a.runtime==null?new JSONObject():a.runtime.workerPolicyReceipt();
    boolean workerReadback=workerNetwork.optBoolean("confirmed")&&workerNetwork.optBoolean("nativeReadbackObserved")&&workerNetwork.optBoolean("nativeSettingMatches");
    return J.obj("nativeSetup",J.obj("state","native-readback","value",nativeReceipt),
      "documentStart",J.obj("state",nativeReceipt.optBoolean("documentStartRegistered")?"requested":"saved","registered",nativeReceipt.optBoolean("documentStartRegistered"),"scope","document-start-frames"),
      "workerNetwork",J.obj("state",workerReadback?"native-readback":"requested","value",workerNetwork,"workerCoverageVerified",false),
      "workers",J.obj("state","unsupported","detail","Blob Worker 已自动补注指纹，同源 Worker 复用原生 Chromium 策略；Service Worker、系统字体、AudioWorklet 与 TLS/HTTP2 协议栈以原生边界为准"));
  }

  ChromiumFingerprintStore.Binding binding(BrowserActivity.Tab tab){
    return new ChromiumFingerprintStore.Binding(tab.fingerprintProviderPackage,tab.fingerprintProviderVersion,runtimeEpoch,tab.surfaceGeneration,tab.generation);
  }

  void retireBinding(BrowserActivity.Tab tab){
    ChromiumFingerprintStore.Binding b=tab.fingerprintBinding;
    ChromiumFingerprintStore.State policy=tab.fingerprintPolicy;
    tab.fingerprintBinding=null;tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=false;
    if(tab==a.selected)receipt=new JSONObject();
    if(b==null||policy==null)return;
    try{jobs.retire(policy,b,failure->{});}catch(java.util.concurrent.RejectedExecutionException ignored){}
  }

  void validateSurface(BrowserActivity.Tab tab,CefriumBrowser view){
    ChromiumFingerprintStore.State currentState=state;
    if(!a.live(tab,view)||tab.fingerprint==null||tab.fingerprintReady||tab.fingerprintValidating||currentState==null||tab.fingerprintPolicy!=currentState||!stateReady||loading||saving)return;
    if(!providerMatches(tab)){failSurface(tab,view,new IllegalStateException("Chromium 组件已变化，请重新打开浏览器"));return;}
    tab.fingerprintValidating=true;
    ChromiumFingerprintStore.Binding b=a.selected==tab&&a.foreground?binding(tab):null;
    if(b!=null){retireBinding(tab);tab.fingerprintBinding=b;tab.fingerprintBindingPending=true;}
    JSONObject fields=nativeFields(tab.fingerprint.receipt());
    jobs.validate(currentState,b,fields,savedReceipt->{
      if(!a.live(tab,view)||tab.fingerprintPolicy!=currentState)return;
      tab.fingerprintValidating=false;
      if(state!=currentState||loading||saving||!stateReady)return;
      if(!providerMatches(tab)){failSurface(tab,view,new IllegalStateException("Chromium 组件已变化，旧确认已作废"));return;}
      tab.fingerprintReady=true;
      if(b!=null&&current(tab,view,currentState,b)){
        tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=true;receipt=savedReceipt;
      }
      syncTraffic();startSurface(tab,view);ensureBinding(tab);drainFileResult();
    },failure->{
      if(!a.live(tab,view)||tab.fingerprintPolicy!=currentState)return;
      tab.fingerprintValidating=false;failSurface(tab,view,failure);
      stateReady=false;syncTraffic();loadState();
    });
  }

  void ensureBinding(BrowserActivity.Tab tab){
    CefriumBrowser view=tab.web;ChromiumFingerprintStore.State currentState=state;
    if(a.selected!=tab||!a.foreground||!traffic(tab,view)||!providerMatches(tab)||tab.fingerprintBindingPending||tab.fingerprintBindingReady)return;
    ChromiumFingerprintStore.Binding b=binding(tab);
    tab.fingerprintBinding=b;tab.fingerprintBindingPending=true;
    JSONObject fields=nativeFields(tab.fingerprint.receipt());
    jobs.activate(currentState,b,fields,savedReceipt->{
      if(!current(tab,view,currentState,b))return;
      tab.bindingRetryCount=0;
      tab.fingerprintBindingPending=false;tab.fingerprintBindingReady=true;receipt=savedReceipt;
      drainFileResult();
    },failure->{
      if(!current(tab,view,currentState,b))return;
      tab.fingerprintBindingPending=false;
      if(tab.fingerprintBinding==b)tab.fingerprintBinding=null;
      // Retry once if storage revision moved underneath or disk write failed transiently,
      // preventing file-chooser delivery and self-test from wedging indefinitely without looping.
      if(tab.bindingRetryCount<1&&!a.destroyed&&a.selected==tab&&a.foreground&&!loading&&!saving){
        tab.bindingRetryCount++;
        revalidateOnResume();
      }else if(!a.destroyed&&a.selected==tab){
        cancelFileResult("指纹状态写入未完成，未向网页交付所选文件");
      }
    });
  }

  void startSurface(BrowserActivity.Tab tab,CefriumBrowser view){
    if(!traffic(tab,view)||tab.fingerprintStarted&&tab.fingerprintNavigation==null)return;
    try{
      if(!a.beginPageNavigation(tab,view)||!traffic(tab,view))return;
      final long navGeneration=tab.generation;
      tab.fingerprintStarted=true;tab.loading=true;
      final String pending=tab.fingerprintNavigation;
      tab.fingerprintNavigation=null;
      final byte[] restored=pending!=null?null:tab.savedNavigation;
      tab.savedNavigation=null;
      final Runnable startLoad=()->{
        if(!a.live(tab,view)||tab.generation!=navGeneration||!traffic(tab,view))return;
        try{
          if(pending!=null){view.loadUrl(pending);return;}
          if(restored!=null&&restored.length>0){
            try{
              view.restoreNavigationState(restored);
              tab.restoringNavigation=true;
              return;
            }catch(RuntimeException ignored){}
          }
          view.loadUrl(tab.url);
        }catch(RuntimeException failure){failSurface(tab,view,failure);}
      };
      final Runnable launchAfterCookies=()->{
        if(!a.live(tab,view)||tab.generation!=navGeneration||!traffic(tab,view))return;
        if(tab.desktop&&!tab.desktopMetricsApplied&&!tab.googleAuthCompatActive){
          final boolean[] launched={false};
          final Runnable launchOnce=()->{if(!launched[0]){launched[0]=true;startLoad.run();}};
          a.applyDesktopPresentation(tab,view,true,false,false,launchOnce);
          a.fingerprintMain.postDelayed(launchOnce,80);
        }else{
          startLoad.run();
        }
      };
      BrowserCookieUi.ensureStagedCookiesImported(a,launchAfterCookies);
    }catch(RuntimeException failure){failSurface(tab,view,failure);}
  }

  void failSurface(BrowserActivity.Tab tab,CefriumBrowser view,Exception failure){
    if(tab.web!=view)return;
    String reason="独立 Chromium 配置未能应用，网页保持暂停："+problem(failure);
    a.retire(tab);tab.savedNavigation=null;tab.failed=true;tab.fingerprintError=reason;error=reason;
    if(a.selected==tab)a.message(reason);
  }

  void invalidateObservation(){
    observationGeneration++;observing=false;
    if(observationTimeout!=null){a.fingerprintMain.removeCallbacks(observationTimeout);observationTimeout=null;}
  }

  void beforeNavigation(BrowserActivity.Tab tab){
    retireBinding(tab);
    if(tab==a.selected)invalidateObservation();
    tab.generation++;
  }

  void onFileChooserPending(BrowserFiles.Pending pending,BrowserActivity.Tab tab){
    fileChoice=new FileChoice(pending,tab);
  }

  boolean fileChoiceCurrent(FileChoice choice){
    return choice!=null&&a.files!=null&&a.files.pending==choice.pending&&a.selected==choice.tab&&a.live(choice.tab,choice.view)
        &&state==choice.policy&&choice.tab.fingerprintPolicy==choice.policy&&choice.surface==choice.tab.surfaceGeneration
        &&choice.navigation==choice.tab.generation&&Objects.equals(choice.url,BrowserActivity.safeUrl(choice.view))
        &&choice.providerPackage.equals(choice.tab.fingerprintProviderPackage)&&choice.providerVersion.equals(choice.tab.fingerprintProviderVersion)
        &&providerMatches(choice.tab);
  }

  void cancelFileResult(String reason){
    FileChoice choice=fileChoice;fileChoice=null;fileResult=null;fileRequest=0;
    if(choice!=null&&a.files!=null&&a.files.pending==choice.pending){
      a.files.cancelFor(choice.view);
      if(reason!=null&&a.files.pending==null&&fileChoice==null)a.message(reason);
    }
  }

  void drainFileResult(){
    if(fileResult==null)return;
    FileChoice choice=fileChoice;
    if(!fileChoiceCurrent(choice)){cancelFileResult("原网页或指纹配置已改变，未交付所选文件");return;}
    if(!a.foreground||loading||saving||!traffic(choice.tab,choice.view)||!choice.tab.fingerprintBindingReady)return;
    Intent result=fileResult;int request=fileRequest;fileChoice=null;fileResult=null;fileRequest=0;
    if(a.notice!=null&&"正在确认原网页与指纹配置，确认后交付所选文件…".contentEquals(a.notice.getText()))a.message("");
    a.files.result(request,android.app.Activity.RESULT_OK,result);
  }

  boolean handleFileResult(int request,int result,Intent data){
    if(a.files==null||request<BrowserFiles.FIRST_REQUEST||request>BrowserFiles.LAST_REQUEST)return false;
    if(a.files.pending==null||a.files.pending.request!=request)return a.files.result(request,result,data);
    if(result!=android.app.Activity.RESULT_OK||data==null){fileChoice=null;fileResult=null;fileRequest=0;return a.files.result(request,result,data);}
    if(!fileChoiceCurrent(fileChoice)){cancelFileResult("原网页或指纹配置已改变，未交付所选文件");if(a.files.pending!=null&&a.files.pending.request==request)a.files.result(request,android.app.Activity.RESULT_CANCELED,null);return true;}
    FileChoice choice=fileChoice;
    Intent selectedFile=new Intent(data);fileResult=selectedFile;fileRequest=request;
    a.message("正在确认原网页与指纹配置，确认后交付所选文件…");
    a.fingerprintMain.post(this::drainFileResult);
    a.fingerprintMain.postDelayed(()->{
      if(fileChoice==choice&&fileResult==selectedFile)
        cancelFileResult("网页连接或指纹配置确认超时，未添加附件，请重新选择");
    },15000);
    return true;
  }

  String currentLanguageLabel(){
    ChromiumFingerprintSpec activeSpec=spec!=null?spec:ChromiumFingerprintSpec.defaults();
    return FingerprintEnvironmentPolicy.formatLocaleModeLabel(activeSpec.localeMode,currentExitCountryCode(),currentAppLanguage());
  }

  void showLanguageSheet(){
    if(state==null||!stateReady){loadState();a.message(error.isEmpty()?"正在读取此环境的网页语言配置…":error);return;}
    ChromiumFingerprintStore.State currentState=state;
    ChromiumFingerprintSpec activeSpec=spec!=null?spec:ChromiumFingerprintSpec.defaults();
    String envName=Profiles.display(a,currentState.identity.slot);
    BrowserLanguageUi.show(a,envName,activeSpec.localeMode,currentExitCountryCode(),currentAppLanguage(),nextLocaleMode->{
      JSONObject updated=currentState.spec();
      try{
        updated.put("localeMode",nextLocaleMode);
        ChromiumFingerprintSpec.from(updated);
      }catch(Exception invalid){a.message("网页语言设置无效："+problem(invalid));return;}
      save(currentState,updated,false);
    });
  }

  void showSettings(){
    if(state==null||!stateReady){openAfterLoad=true;loadState();a.message(error.isEmpty()?"正在读取此环境的 Chromium 指纹配置…":error);return;}
    ChromiumFingerprintStore.State currentState=state;JSONObject currentReceipt=receipt;
    FingerprintEnvironmentPolicy.AuditReport audit=auditCurrentEnvironment();
    boolean hasReport=buildLiveReport(currentReceipt,BrowserActivity.safeUrl(a.web()))!=null;
    ChromiumFingerprintUi.show(a,currentState,currentReceipt,observing,audit,hasReport,new ChromiumFingerprintUi.Callback(){
      public void save(JSONObject desired,boolean rotateSeed){BrowserFingerprintController.this.save(currentState,desired,rotateSeed);}
      public void observe(){BrowserFingerprintController.this.observe();}
      public void viewLastReport(){
        FingerprintLiveReport.Report r=buildLiveReport(receipt,BrowserActivity.safeUrl(a.web()));
        if(r!=null)showLiveReportModal(r,state!=null?state:currentState);
        else observe();
      }
      public void openLanguageSheet(){BrowserFingerprintController.this.showLanguageSheet();}
    });
  }

  private void alignExitAndReload(ChromiumFingerprintStore.State currentState){
    if(currentState==null)return;
    JSONObject aligned=currentState.spec();
    try{
      aligned.put("timezoneMode",FingerprintEnvironmentPolicy.MODE_AUTO);
      aligned.put("localeMode",FingerprintEnvironmentPolicy.MODE_AUTO);
      aligned.put("hardwareMode",FingerprintEnvironmentPolicy.MODE_AUTO);
      ChromiumFingerprintSpec.from(aligned);
    }catch(Exception invalid){return;}
    save(currentState,aligned,false);
  }

  private void showLiveReportModal(FingerprintLiveReport.Report report,ChromiumFingerprintStore.State currentState){
    if(a.destroyed||a.isFinishing()||a.isDestroyed()||report==null)return;
    String envLabel=currentState!=null?Profiles.display(a,currentState.identity.slot):Profiles.display(a,Profiles.slot(a));
    ChromiumFingerprintUi.showLiveReport(a,envLabel,report,this::observe,()->alignExitAndReload(state!=null?state:currentState));
  }

  FingerprintLiveReport.Report buildLiveReport(JSONObject targetReceipt,String pageUrl){
    if(targetReceipt==null)return null;
    JSONObject fields=targetReceipt.optJSONObject("fields");
    if(fields==null)fields=targetReceipt;
    JSONObject selfTest=fields.optJSONObject("pageSelfTest");
    JSONObject selfVal=selfTest==null?null:selfTest.optJSONObject("value");
    if(selfVal==null)return null;
    JSONObject env=selfVal.optJSONObject("environment");
    if(env==null)return null;
    if(env.optString("userAgent","").isEmpty()&&env.optString("timezone","").isEmpty())return null;
    JSONObject obsFields=selfVal.optJSONObject("fields");

    FingerprintLiveReport.Snapshot snap=new FingerprintLiveReport.Snapshot();
    snap.pageUrl=pageUrl==null?"":pageUrl;
    snap.userAgent=env.optString("userAgent","");
    snap.platform=env.optString("platform","");
    snap.uaChAvailable=env.optBoolean("uaChAvailable",false);
    snap.uaChPlatform=env.optString("uaChPlatform","");
    snap.uaChPlatformVersion=env.optString("uaChPlatformVersion","");
    snap.uaChModel=env.optString("uaChModel","");
    snap.uaChArchitecture=env.optString("uaChArchitecture","");
    snap.uaChBitness=env.optString("uaChBitness","");
    snap.uaChBrands=env.optString("uaChBrands","");
    snap.uaChMobile=env.optBoolean("uaChMobile",false);
    snap.timezone=env.optString("timezone","");
    int rawOffset=env.optInt("tzOffsetMinutes",-99999);
    snap.tzOffsetMinutes=(rawOffset>-900&&rawOffset<900)?rawOffset:Integer.MIN_VALUE;
    snap.intlLocale=env.optString("intlLocale","");
    snap.intlCalendar=env.optString("intlCalendar","");
    snap.language=env.optString("locale","");
    snap.languages=env.optString("languages","");
    snap.webglContextAvailable=env.optBoolean("webglContextAvailable",false);
    snap.webglVendor=env.optString("webglVendor","");
    snap.webglRenderer=env.optString("webglRenderer","");
    snap.webglMaxTextureSize=env.optInt("webglMaxTextureSize",0);
    snap.hardwareConcurrency=env.optInt("hardwareConcurrency",0);
    snap.deviceMemory=env.optDouble("deviceMemory",0);
    snap.maxTouchPoints=env.optInt("maxTouchPoints",0);
    snap.devicePixelRatio=env.optDouble("devicePixelRatio",0);
    snap.pointerFine=env.optBoolean("pointerFine",false);
    snap.hoverHover=env.optBoolean("hoverHover",false);
    snap.pointerCoarse=env.optBoolean("pointerCoarse",false);
    snap.screenWidth=env.optInt("screenWidth",0);
    snap.screenHeight=env.optInt("screenHeight",0);
    snap.availHeight=env.optInt("availHeight",0);
    snap.colorDepth=env.optInt("colorDepth",0);
    snap.screenOrientation=env.optString("screenOrientation","");
    snap.webgpuAvailable=env.optBoolean("webgpuAvailable",false);
    snap.webgpuChecked=env.optBoolean("webgpuChecked",false);
    snap.webgpuVendor=env.optString("webgpuVendor","");
    snap.webgpuDescription=env.optString("webgpuDescription","");
    snap.batteryDesktopClean=env.optBoolean("batteryDesktopClean",false);
    snap.batteryChecked=env.optBoolean("batteryChecked",false);
    snap.rangeClientRectsOk=env.optBoolean("rangeClientRectsOk",false);
    snap.measureTextOk=env.optBoolean("measureTextOk",false);
    snap.iframeGuardChecked=env.optBoolean("iframeGuardChecked",false);
    snap.iframeGuardOk=env.optBoolean("iframeGuardOk",false);
    snap.iframeSample=env.optString("iframeSample","");
    snap.workerGuardChecked=env.optBoolean("workerGuardChecked",false);
    snap.workerGuardOk=env.optBoolean("workerGuardOk",false);
    snap.workerGuardStatus=env.optString("workerGuardStatus","");
    snap.workerSample=env.optString("workerSample","");
    snap.webrtcMode=env.optString("webrtcMode","");
    snap.webrtcBlocked=env.optBoolean("webrtcBlocked",false);
    snap.webrtcIceProbed=env.optBoolean("webrtcIceProbed",false);
    snap.webrtcIceStatus=env.optString("webrtcIceStatus","");
    snap.webrtcIceIps=env.optString("webrtcIceIps","");
    snap.webrtcIceMdnsCount=env.optInt("webrtcIceMdnsCount",0);
    snap.geolocationChecked=env.optBoolean("geolocationChecked",false);
    snap.geolocationMode=env.optString("geolocationMode","");
    snap.geolocationState=env.optString("geolocationState","");
    snap.geolocationLat=env.has("geolocationLat")?env.optDouble("geolocationLat",Double.NaN):Double.NaN;
    snap.geolocationLon=env.has("geolocationLon")?env.optDouble("geolocationLon",Double.NaN):Double.NaN;
    snap.toStringStealthOk=env.optBoolean("toStringStealthOk",false);
    snap.toStringSample=env.optString("toStringSample","");
    snap.webdriver=env.optBoolean("webdriver",false);
    snap.viewportDiag=env.optString("viewportDiag","");
    snap.hitTestDiag=env.optString("hitTestDiag","");
    if(obsFields!=null){
      JSONObject c=obsFields.optJSONObject("canvas");if(c!=null)snap.canvasState=c.optString("state","");
      JSONObject oc=obsFields.optJSONObject("offscreenCanvas");if(oc!=null)snap.offscreenCanvasState=oc.optString("state","");
      JSONObject au=obsFields.optJSONObject("audio");if(au!=null)snap.audioState=au.optString("state","");
      JSONObject cr=obsFields.optJSONObject("clientRects");if(cr!=null)snap.clientRectsState=cr.optString("state","");
    }

    ChromiumFingerprintSpec activeSpec=spec!=null?spec:ChromiumFingerprintSpec.defaults();
    String seed=state!=null?state.seed:"";
    String exitCc=currentExitCountryCode();
    String exitTz=currentExitTimezone();
    DeviceProfileCatalog.Profile dp=DeviceProfileCatalog.resolve(activeSpec.deviceProfile,seed,activeSpec.desktop());
    int expectedCores=FingerprintEnvironmentPolicy.MODE_AUTO.equals(activeSpec.hardwareMode)
        ?dp.hardwareConcurrency
        :FingerprintEnvironmentPolicy.resolveHardwareConcurrency(activeSpec.hardwareMode,seed,activeSpec.desktop());

    FingerprintLiveReport.Expected exp=new FingerprintLiveReport.Expected();
    exp.exitCountryCode=exitCc;
    exp.exitGeoTimezone=exitTz;
    exp.desktop=activeSpec.desktop();
    exp.deviceProfileLabel=dp.label;
    exp.expectedPlatform=dp.platform;
    exp.expectedModel=dp.model;
    exp.expectedTimezone=FingerprintEnvironmentPolicy.resolveEffectiveTimezone(activeSpec.timezoneMode,exitCc,exitTz);
    String resolvedLocList=FingerprintEnvironmentPolicy.resolveEffectiveLocale(activeSpec.localeMode,exitCc,currentAppLanguage());
    exp.expectedLocale=FingerprintEnvironmentPolicy.primaryLocale(resolvedLocList);
    exp.expectedLocaleList=resolvedLocList;
    exp.appLocaleMode=FingerprintEnvironmentPolicy.MODE_APP.equals(activeSpec.localeMode);
    exp.customLocaleOverride=FingerprintEnvironmentPolicy.isCustomLocaleMode(activeSpec.localeMode);
    exp.expectedCores=expectedCores;
    exp.expectedDeviceMemory=FingerprintEnvironmentPolicy.resolveDeviceMemory(activeSpec.deviceMemoryMode,dp.deviceMemory);
    exp.webglMode=activeSpec.webglMode;
    exp.expectedWebglVendor=dp.webglVendor;
    exp.expectedWebglRenderer=dp.webglRenderer;
    int[] expScreen=activeSpec.desktop()
        ?FingerprintEnvironmentPolicy.resolveScreenSize(activeSpec.resolutionMode,dp.screenWidth,dp.screenHeight)
        :new int[]{dp.screenWidth,dp.screenHeight};
    exp.expectedScreenWidth=expScreen[0];
    exp.expectedScreenHeight=expScreen[1];
    exp.expectedWebgpuVendor=dp.webgpuVendor();
    exp.webrtcMode=activeSpec.webrtcMode;
    exp.geolocationMode=activeSpec.geolocationMode;
    double[] exitCoords=currentExitCoordinates();
    exp.exitLat=exitCoords!=null?exitCoords[0]:Double.NaN;
    exp.exitLon=exitCoords!=null?exitCoords[1]:Double.NaN;
    FingerprintEnvironmentPolicy.GeoPoint expGeo=FingerprintEnvironmentPolicy.resolveEffectiveGeolocation(
        activeSpec.geolocationMode,exitCc,exp.exitLat,exp.exitLon,seed);
    if(expGeo.hasCoords()){exp.expectedGeoLat=expGeo.latitude;exp.expectedGeoLon=expGeo.longitude;}
    exp.blockThirdPartyCookies=activeSpec.blockThirdPartyCookies;
    exp.canvasEnabled=activeSpec.canvas;
    exp.audioEnabled=activeSpec.audio;
    exp.clientRectsEnabled=activeSpec.clientRects;

    exp.rustAudit=PortableFingerprint.audit(activeSpec,dp,exp,snap);
    return FingerprintLiveReport.evaluate(snap,exp);
  }

  void save(ChromiumFingerprintStore.State expected,JSONObject desired,boolean rotateSeed){
    if(a.destroyed||expected!=state||!stateReady||loading||saving){a.message("指纹配置已改变或正在读取，请重新打开设置");return;}
    final JSONObject selectedSpec;
    try{
      selectedSpec=ChromiumFingerprintSpec.from(desired).json();
      if(rotateSeed&&!selectedSpec.toString().equals(ChromiumFingerprintSpec.from(expected.spec()).json().toString()))
        throw new IllegalArgumentException("请先保存配置，再单独更换稳定种子");
    }catch(Exception failure){a.message("指纹配置未保存："+problem(failure));return;}
    saving=true;
    final long workerPolicy=a.runtime==null?0:a.runtime.beginWorkerPolicy();
    invalidateObservation();
    if(a.files!=null)a.files.cancelActiveDownload();
    if(a.selected!=null)retireBinding(a.selected);
    syncTraffic();
    jobs.save(expected,selectedSpec,rotateSeed,saved->{
      if(a.destroyed)return;
      saving=false;stateReady=false;
      for(BrowserActivity.Tab tab:new ArrayList<>(a.tabs)){
        a.retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=saved.spec.desktop();
      }
      state=saved.state;spec=saved.spec;error="";
      if(a.runtime==null||!a.runtime.confirmWorkerPolicy(workerPolicy,saved.state.identity,saved.state.revision,saved.spec.restrictWorkers())){
        error="Chromium 后台 Worker 策略未获内核确认，网页联网已暂停";
        syncTraffic();a.message(error);return;
      }
      stateReady=true;
      a.showSelected();a.updateChrome();a.message("此环境的独立 Chromium 配置已保存，正在按新配置重新加载当前页");
    },failure->{
      if(a.destroyed)return;
      saving=false;stateReady=false;
      error="指纹配置保存未确认："+problem(failure);
      syncTraffic();
      ReferenceUi.Modal alert=new ReferenceUi.Modal(a,"指纹配置未确认");
      alert.body.addView(ReferenceUi.modalBanner(a,"shield","保存结果未获确认",error+"\n将重新读取实际保存结果；不会回退为未配置的浏览器。",false),new LinearLayout.LayoutParams(-1,-2));
      alert.buttons("",()->{},"知道了",alert::dismiss);alert.show();
      loadState();
    });
  }

  void requestDesktop(boolean desktop){
    ChromiumFingerprintStore.State currentState=state;
    if(currentState==null||loading||saving){a.message("请先等待指纹配置读取完成");return;}
    JSONObject desired=currentState.spec();try{desired.put("display",desktop?"desktop":"mobile");}catch(JSONException invalid){return;}
    ReferenceUi.Modal confirm=new ReferenceUi.Modal(a,desktop?"切换此环境为电脑版网站？":"切换此环境为手机版网站？").hideClose();
    confirm.body.addView(ReferenceUi.modalWarning(a,"browser","将重新加载此环境全部标签页","将统一此环境所有标签页的 UA 与 UA-CH 身份，并重新加载全部网页。未提交的网页输入可能丢失。"),new LinearLayout.LayoutParams(-1,-2));
    confirm.buttons("取消",confirm::dismiss,"保存并重新加载",()->{confirm.dismiss();save(currentState,desired,false);});
    confirm.show();
  }

  void observe(){
    BrowserActivity.Tab tab=a.selected;CefriumBrowser view=a.web();ChromiumFingerprintStore.State currentState=state;
    ChromiumFingerprintStore.Binding b=tab==null?null:tab.fingerprintBinding;
    String currentUrl=BrowserActivity.safeUrl(view);
    if(tab==null||view==null||currentState==null||!current(tab,view,currentState,b)||!tab.fingerprintBindingReady||tab.loading||!traffic(tab,view)||!BrowserAddressPolicy.allowed(currentUrl)){
      a.message("请等待当前前台网页、线路与指纹原生确认完成后再自测");return;
    }
    if(observing)return;String url=currentUrl;long operation=++observationGeneration;observing=true;
    tab.observedScore=-1;
    observationTimeout=()->finishObservation(tab,view,currentState,b,url,operation,null,"当前网页自测未响应");
    a.fingerprintMain.postDelayed(observationTimeout,9500);
    String kickoffJs="(()=>{const p=globalThis.__pocketchatStartLiveProbes;return typeof p==='function'?String(p()):'sync';})()";
    String observeJs="JSON.stringify((()=>{const f=globalThis.__pocketchatChromiumFingerprintObserve;if(typeof f!=='function')throw new Error('Document-start self-test unavailable');return f();})())";
    Runnable runObserve=()->{
      if(operation!=observationGeneration||!observationCurrent(tab,view,currentState,b,url,operation))return;
      try{
        view.evaluateJavaScript(observeJs,raw->{
          JSONObject result=null;String err=null;
          try{result=parseObservation(raw);}catch(Exception invalid){err="当前网页未提供有效的文档自测确认";}
          finishObservation(tab,view,currentState,b,url,operation,result,err);
        });
      }catch(RuntimeException unavailable){finishObservation(tab,view,currentState,b,url,operation,null,"当前网页已不可用");}
    };
    try{
      view.evaluateJavaScript(kickoffJs,started->{
        boolean waitAsync=started!=null&&started.contains("async");
        a.fingerprintMain.postDelayed(runObserve,waitAsync?1250L:120L);
      });
    }catch(RuntimeException unavailable){finishObservation(tab,view,currentState,b,url,operation,null,"当前网页已不可用");}
  }

  static JSONObject parseObservation(String raw)throws JSONException{
    if(raw==null||raw.length()>32768)throw new JSONException("Self-test response size");
    JSONTokener outer=new JSONTokener(raw);Object decoded=outer.nextValue();
    JSONObject value;
    if(decoded instanceof String){
      if(outer.nextClean()!=0)throw new JSONException("Self-test response trailing");
      JSONTokener inner=new JSONTokener((String)decoded);Object parsed=inner.nextValue();
      if(!(parsed instanceof JSONObject)||inner.nextClean()!=0)throw new JSONException("Self-test JSON differs");
      value=(JSONObject)parsed;
    }else if(decoded instanceof JSONObject&&outer.nextClean()==0){
      value=(JSONObject)decoded;
    }else throw new JSONException("Self-test response missing");
    if(!Integer.valueOf(1).equals(value.opt("schema"))||!"document-start-frames".equals(value.optString("scope"))||!Boolean.FALSE.equals(value.opt("fingerprintProtectionVerified")))throw new JSONException("Self-test scope differs");
    JSONObject fields=value.getJSONObject("fields"),safe=new JSONObject();
    for(String name:new String[]{"canvas","webgl","audio","webrtc"}){JSONObject field=fields.getJSONObject(name);String status=field.getString("state");if(!Arrays.asList("page-observed","unsupported","failed","not-requested").contains(status))throw new JSONException("Self-test field state differs");safe.put(name,J.obj("state",status));}
    for(String name:new String[]{"stealth","offscreenCanvas","clientRects"}){
      JSONObject field=fields.optJSONObject(name);
      if(field!=null){
        String status=field.optString("state","");
        if(Arrays.asList("page-observed","unsupported","failed","not-requested").contains(status))safe.put(name,J.obj("state",status));
      }
    }
    JSONObject observed=J.obj("schema",1,"scope","document-start-frames","fingerprintProtectionVerified",false,"fields",safe);
    JSONObject env=value.optJSONObject("environment");
    if(env!=null){
      JSONObject safeEnv=new JSONObject();
      safeEnv.put("userAgent",trimStr(env,"userAgent",320));
      safeEnv.put("platform",trimStr(env,"platform",80));
      safeEnv.put("uaChAvailable",env.optBoolean("uaChAvailable",false));
      safeEnv.put("uaChPlatform",trimStr(env,"uaChPlatform",64));
      safeEnv.put("uaChPlatformVersion",trimStr(env,"uaChPlatformVersion",48));
      safeEnv.put("uaChModel",trimStr(env,"uaChModel",64));
      safeEnv.put("uaChArchitecture",trimStr(env,"uaChArchitecture",32));
      safeEnv.put("uaChBitness",trimStr(env,"uaChBitness",16));
      safeEnv.put("uaChBrands",trimStr(env,"uaChBrands",160));
      safeEnv.put("uaChMobile",env.optBoolean("uaChMobile",false));
      safeEnv.put("timezone",trimStr(env,"timezone",80));
      safeEnv.put("tzOffsetMinutes",env.optInt("tzOffsetMinutes",-99999));
      safeEnv.put("intlLocale",trimStr(env,"intlLocale",48));
      safeEnv.put("intlCalendar",trimStr(env,"intlCalendar",48));
      safeEnv.put("locale",trimStr(env,"locale",48));
      safeEnv.put("languages",trimStr(env,"languages",160));
      safeEnv.put("webglContextAvailable",env.optBoolean("webglContextAvailable",false));
      safeEnv.put("webglVendor",trimStr(env,"webglVendor",160));
      safeEnv.put("webglRenderer",trimStr(env,"webglRenderer",220));
      safeEnv.put("webglMaxTextureSize",env.optInt("webglMaxTextureSize",0));
      safeEnv.put("hardwareConcurrency",env.optInt("hardwareConcurrency",0));
      safeEnv.put("deviceMemory",env.optDouble("deviceMemory",0));
      safeEnv.put("maxTouchPoints",env.optInt("maxTouchPoints",0));
      safeEnv.put("devicePixelRatio",env.optDouble("devicePixelRatio",0));
      safeEnv.put("pointerFine",env.optBoolean("pointerFine",false));
      safeEnv.put("hoverHover",env.optBoolean("hoverHover",false));
      safeEnv.put("pointerCoarse",env.optBoolean("pointerCoarse",false));
      safeEnv.put("screenWidth",env.optInt("screenWidth",0));
      safeEnv.put("screenHeight",env.optInt("screenHeight",0));
      safeEnv.put("availHeight",env.optInt("availHeight",0));
      safeEnv.put("colorDepth",env.optInt("colorDepth",0));
      safeEnv.put("screenOrientation",trimStr(env,"screenOrientation",32));
      safeEnv.put("webgpuAvailable",env.optBoolean("webgpuAvailable",false));
      safeEnv.put("webgpuChecked",env.optBoolean("webgpuChecked",false));
      safeEnv.put("webgpuVendor",trimStr(env,"webgpuVendor",64));
      safeEnv.put("webgpuDescription",trimStr(env,"webgpuDescription",180));
      safeEnv.put("batteryDesktopClean",env.optBoolean("batteryDesktopClean",false));
      safeEnv.put("batteryChecked",env.optBoolean("batteryChecked",false));
      safeEnv.put("rangeClientRectsOk",env.optBoolean("rangeClientRectsOk",false));
      safeEnv.put("measureTextOk",env.optBoolean("measureTextOk",false));
      safeEnv.put("iframeGuardChecked",env.optBoolean("iframeGuardChecked",false));
      safeEnv.put("iframeGuardOk",env.optBoolean("iframeGuardOk",false));
      safeEnv.put("iframeSample",trimStr(env,"iframeSample",160));
      safeEnv.put("workerGuardChecked",env.optBoolean("workerGuardChecked",false));
      safeEnv.put("workerGuardOk",env.optBoolean("workerGuardOk",false));
      safeEnv.put("workerGuardStatus",trimStr(env,"workerGuardStatus",32));
      safeEnv.put("workerSample",trimStr(env,"workerSample",160));
      safeEnv.put("webglMode",trimStr(env,"webglMode",24));
      safeEnv.put("webrtcMode",trimStr(env,"webrtcMode",24));
      safeEnv.put("webrtcBlocked",env.optBoolean("webrtcBlocked",false));
      safeEnv.put("webrtcIceProbed",env.optBoolean("webrtcIceProbed",false));
      safeEnv.put("webrtcIceStatus",trimStr(env,"webrtcIceStatus",32));
      safeEnv.put("webrtcIceIps",trimStr(env,"webrtcIceIps",200));
      safeEnv.put("webrtcIceMdnsCount",env.optInt("webrtcIceMdnsCount",0));
      safeEnv.put("geolocationChecked",env.optBoolean("geolocationChecked",false));
      safeEnv.put("geolocationMode",trimStr(env,"geolocationMode",48));
      safeEnv.put("geolocationState",trimStr(env,"geolocationState",32));
      if(env.has("geolocationLat")&&!env.isNull("geolocationLat"))safeEnv.put("geolocationLat",env.optDouble("geolocationLat",Double.NaN));
      if(env.has("geolocationLon")&&!env.isNull("geolocationLon"))safeEnv.put("geolocationLon",env.optDouble("geolocationLon",Double.NaN));
      safeEnv.put("toStringStealthOk",env.optBoolean("toStringStealthOk",false));
      safeEnv.put("toStringSample",trimStr(env,"toStringSample",120));
      safeEnv.put("webdriver",env.optBoolean("webdriver",false));
      safeEnv.put("viewportDiag",trimStr(env,"viewportDiag",200));
      safeEnv.put("hitTestDiag",trimStr(env,"hitTestDiag",240));
      observed.put("environment",safeEnv);
    }
    if(value.has("workerCreation")){
      JSONObject worker=value.getJSONObject("workerCreation");
      String mode=worker.getString("mode"),status=worker.getString("state");
      if(!"page-frame-new-workers-only".equals(worker.optString("scope"))||!Arrays.asList("allow","restrict").contains(mode)
          ||!Arrays.asList("page-observed","requested","unsupported","failed","not-requested").contains(status)
          ||!Boolean.FALSE.equals(worker.opt("existingExecutionControlled")))throw new JSONException("Worker observation scope differs");
      JSONObject current=J.obj("scope","page-frame-new-workers-only","mode",mode,"state",status,"existingExecutionControlled",false,"workerCoverageVerified",false);
      for(String name:new String[]{"dedicatedAvailable","sharedAvailable","dedicatedCreationDenied","sharedCreationDenied","serviceRegistrationAvailable","serviceRegistrationGuardInstalled","serviceRegistrationDenied"}){
        Object flag=worker.get(name);if(!(flag instanceof Boolean))throw new JSONException("Worker observation flag differs");current.put(name,flag);
      }
      boolean dedicated=worker.getBoolean("dedicatedAvailable"),shared=worker.getBoolean("sharedAvailable"),service=worker.getBoolean("serviceRegistrationAvailable");
      boolean dedicatedDenied=worker.getBoolean("dedicatedCreationDenied"),sharedDenied=worker.getBoolean("sharedCreationDenied"),guard=worker.getBoolean("serviceRegistrationGuardInstalled"),serviceDenied=worker.getBoolean("serviceRegistrationDenied");
      if(dedicatedDenied&&!dedicated||sharedDenied&&!shared||guard&&!service||serviceDenied&&(!service||!guard))throw new JSONException("Worker observation availability differs");
      if("allow".equals(mode)){
        if(!"not-requested".equals(status)||dedicatedDenied||sharedDenied||guard||serviceDenied)throw new JSONException("Unrestricted Worker observation differs");
      }else{
        if("not-requested".equals(status)||"unsupported".equals(status)&&(dedicated||shared||service))throw new JSONException("Restricted Worker observation differs");
        if("page-observed".equals(status)&&(!(dedicated||shared||service)||dedicated&&!dedicatedDenied||shared&&!sharedDenied||service&&(!guard||!serviceDenied)))throw new JSONException("Worker restriction has not been observed");
        if("requested".equals(status)&&(!service||!guard||serviceDenied||dedicated&&!dedicatedDenied||shared&&!sharedDenied))throw new JSONException("Worker observation is not waiting on a registration promise");
      }
      observed.put("workerCreation",current);
    }
    return observed;
  }

  private static String trimStr(JSONObject obj,String key,int max){
    String val=obj.optString(key,"");
    if(val==null)return "";
    return val.length()>max?val.substring(0,max):val;
  }

  void finishObservation(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding b,String url,long operation,JSONObject result,String err){
    if(operation!=observationGeneration||!current(tab,view,expectedState,b)||tab.loading||!Objects.equals(url,BrowserActivity.safeUrl(view)))return;
    invalidateObservation();long completedGeneration=observationGeneration;
    boolean failed=err!=null;
    if(result!=null){
      JSONObject observed=result.optJSONObject("fields");
      for(String name:new String[]{"canvas","webgl","audio","webrtc"})
        if(observed.optJSONObject(name).optString("state").equals("failed"))failed=true;
      JSONObject worker=result.optJSONObject("workerCreation");
      if(spec.restrictWorkers()&&(worker==null||!"restrict".equals(worker.optString("mode"))||"failed".equals(worker.optString("state"))))failed=true;
    }
    JSONObject fields=nativeFields(tab.fingerprint.receipt());
    try{
      fields.put("pageSelfTest",J.obj("state",failed?"failed":"page-observed","value",result==null?J.obj("error",err):result));
      JSONObject worker=result==null?null:result.optJSONObject("workerCreation");
      if(worker!=null)fields.put("workerCreation",J.obj("state","not-requested".equals(worker.optString("state"))?"saved":worker.optString("state"),"value",worker));
    }catch(JSONException impossible){return;}
    final boolean pause=failed&&(spec.protectedMode()||spec.restrictWorkers());
    if(pause&&!pauseObservation(tab,view,expectedState,b,url,completedGeneration))return;
    jobs.record(expectedState,b,fields,savedReceipt->{
      if(!observationCurrent(tab,view,expectedState,b,url,completedGeneration))return;
      receipt=savedReceipt;
      a.message(pause?tab.fingerprintError:err==null
          ?"当前网页自测已完成，可查看实时指纹检测报告"
          :"网页自测失败："+err);
      if(!pause&&err==null&&a.foreground&&!a.destroyed){
        FingerprintLiveReport.Report report=buildLiveReport(savedReceipt,url);
        a.recordInspectorScore(tab,report);
        if(report!=null)showLiveReportModal(report,expectedState);
      }
    },failure->{
      if(!observationCurrent(tab,view,expectedState,b,url,completedGeneration))return;
      a.message((pause?tab.fingerprintError+"\n":"")+"自测结果未保存："+problem(failure));
    });
  }

  boolean observationCurrent(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding b,String url,long operation){
    return operation==observationGeneration&&bindingCurrent(tab,view,expectedState,b)&&Objects.equals(url,BrowserActivity.safeUrl(view));
  }

  boolean pauseObservation(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding b,String url,long operation){
    if(!observationCurrent(tab,view,expectedState,b,url,operation))return false;
    tab.fingerprintReady=false;
    tab.fingerprintError="当前网页的指纹自测失败，已暂停此页联网。刷新可重新应用配置。";
    syncTraffic();
    if(!observationCurrent(tab,view,expectedState,b,url,operation))return false;
    try{view.stopLoading();}catch(RuntimeException ignored){}
    if(!observationCurrent(tab,view,expectedState,b,url,operation))return false;
    a.files.cancelFor(view);
    if(!observationCurrent(tab,view,expectedState,b,url,operation))return false;
    a.files.cancelActiveDownload();
    return observationCurrent(tab,view,expectedState,b,url,operation);
  }

  void onDestroy(){
    stateReady=false;
    invalidateObservation();
    if(jobs!=null)jobs.close();
  }
}
