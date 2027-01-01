package local.pocketchat;

import android.content.Intent;
import android.widget.LinearLayout;
import com.cefrium.CefriumBrowser;
import java.util.Objects;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

/** Manages per-environment Chromium fingerprint state, surface binding, page self-test observation, and gated file delivery. */
final class BrowserFingerprintController {
  final BrowserActivity a;
  private final BrowserFingerprintEnvironment environment;
  private Runnable fileTimeout;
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
    environment=new BrowserFingerprintEnvironment(activity);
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
    // Only stopLoading can re-enter the tab controller. Walk the live list
    // until the first stop, then freeze the remaining iteration order.
    BrowserActivity.Tab[] snapshot=null;
    for(int i=0;i<(snapshot==null?a.tabs.size():snapshot.length);i++){
      BrowserActivity.Tab tab=snapshot==null?a.tabs.get(i):snapshot[i];
      CefriumBrowser view=tab.web;
      if(view==null||traffic(tab,view))continue;
      if(snapshot==null)snapshot=a.tabs.toArray(new BrowserActivity.Tab[a.tabs.size()]);
      try{if(!view.isClosed())view.stopLoading();}catch(RuntimeException ignored){}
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
    return error.isEmpty()?"正在校验独立 Chromium 环境…":error;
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
    JSONObject nativeReceipt=tab.fingerprint.fields;
    tab.fingerprintProviderPackage=nativeReceipt.getString("providerPackage");
    tab.fingerprintProviderVersion=nativeReceipt.getString("providerVersion");
    tab.desktop=spec.desktop();
    if(!providerMatches(tab))throw new IllegalStateException("Chromium 内核版本不一致，请重新打开浏览器");
  }

  String currentExitCountryCode(){return environment.currentExitCountryCode();}
  String currentExitTimezone(){return environment.currentExitTimezone();}
  String currentAppLanguage(){return environment.currentAppLanguage();}
  double[] currentExitCoordinates(){return environment.currentExitCoordinates();}

  String effectiveAcceptLanguages(){
    if(spec==null)return "";
    String loc=FingerprintEnvironmentPolicy.resolveEffectiveLocale(spec.localeMode,currentExitCountryCode(),currentAppLanguage());
    return loc.isEmpty()?"":FingerprintEnvironmentPolicy.acceptLanguagesForLocale(loc);
  }

  /** Dynamically updates native CDP timezone/locale/geolocation and Accept-Language when exit IP geolocation resolves. */
  void onExitGeoUpdated(String countryCode,String geoTimezone){
    onExitGeoUpdated(countryCode,geoTimezone,Double.NaN,Double.NaN);
  }

  void onExitGeoUpdated(String countryCode,String geoTimezone,double exitLat,double exitLon){
    if(a.destroyed||!stateReady||spec==null||state==null||a.tabs.isEmpty())return;
    boolean autoTz=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.timezoneMode);
    boolean autoLoc=FingerprintEnvironmentPolicy.MODE_AUTO.equals(spec.localeMode);
    boolean autoGeo=FingerprintEnvironmentPolicy.GEO_AUTO.equals(spec.geolocationMode);
    if(!autoTz&&!autoLoc&&!autoGeo)return;
    com.cefrium.CefriumProfile profile=a.runtime==null?null:a.runtime.profile();
    String appLang=currentAppLanguage();
    for(BrowserActivity.Tab tab:a.tabs){
      CefriumBrowser view=tab.web;
      if(view!=null&&!view.isClosed()&&!tab.googleAuthCompatActive){
        ChromiumFingerprintRuntime.applyNativeEnvironmentOverrides(view,profile,spec,state.seed,countryCode,geoTimezone,exitLat,exitLon,appLang);
      }
    }
  }

  FingerprintEnvironmentPolicy.AuditReport auditCurrentEnvironment(){
    return environment.audit(activeSpec(),activeSeed());
  }

  private ChromiumFingerprintSpec activeSpec(){return spec!=null?spec:ChromiumFingerprintSpec.defaults();}
  private String activeSeed(){return state!=null?state.seed:"";}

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
      if(a.destroyed||generation!=loadGeneration)return;
      revalidating=false;
      if(loading||saving)return;
      String nextProvider=providerKey();
      if(samePolicy(state,loaded.state)&&nextProvider.equals(provider)){
        spec=loaded.spec;script=loaded.script;error="";
        if(a.selected!=null)ensureBinding(a.selected);
        drainFileResult();
        openPendingSettings();
        return;
      }
      long workerPolicy=beginReload();
      applyLoaded(loaded,nextProvider,workerPolicy,true);
    },failure->loadFailed(generation,failure));
  }

  void loadState(){
    if(a.destroyed||loading||saving)return;
    revalidating=false;
    loading=true;
    long generation=++loadGeneration;
    long workerPolicy=beginReload();
    jobs.load(script,loaded->{
      if(a.destroyed||generation!=loadGeneration)return;
      String nextProvider=providerKey();
      boolean changed=!samePolicy(state,loaded.state)||!nextProvider.equals(provider);
      applyLoaded(loaded,nextProvider,workerPolicy,changed);
    },failure->loadFailed(generation,failure));
  }

  private long beginReload(){
    stateReady=false;
    long workerPolicy=a.runtime==null?0:a.runtime.beginWorkerPolicy();
    invalidateObservation();
    if(a.selected!=null)retireBinding(a.selected);
    syncTraffic();
    return workerPolicy;
  }

  private void resetSurfaces(boolean desktop){
    if(a.tabs.isEmpty())return;
    // Retiring a surface can re-enter tab management.
    for(BrowserActivity.Tab tab:a.tabs.toArray(new BrowserActivity.Tab[0])){
      a.retire(tab);tab.savedNavigation=null;tab.fingerprintError="";tab.desktop=desktop;
    }
  }

  private void applyLoaded(ChromiumFingerprintJobs.Loaded loaded,String nextProvider,long workerPolicy,boolean changed){
    ChromiumFingerprintStore.State loadedState=loaded.state;
    ChromiumFingerprintSpec loadedSpec=loaded.spec;
    if(changed){
      if(a.files!=null)a.files.cancelActiveDownload();
      resetSurfaces(loadedSpec.desktop());
      state=loadedState;
    }
    spec=loadedSpec;script=loaded.script;provider=nextProvider;
    error="";loading=false;
    if(a.runtime==null||!a.runtime.confirmWorkerPolicy(workerPolicy,loadedState.identity,loadedState.revision,loadedSpec.restrictWorkers())){
      rejectLoad("Chromium 后台 Worker 策略未获内核确认，网页联网已暂停");
      return;
    }
    stateReady=true;
    syncTraffic();a.showSelected();drainFileResult();a.updateChrome();
    openPendingSettings();
  }

  private void openPendingSettings(){
    if(openAfterLoad){openAfterLoad=false;showSettings();}
  }

  private void loadFailed(long generation,Exception failure){
    if(a.destroyed||generation!=loadGeneration)return;
    revalidating=false;loading=false;
    if(!saving)rejectLoad("Chromium 指纹配置未确认："+problem(failure));
  }

  private void rejectLoad(String reason){
    stateReady=false;error=reason;
    syncTraffic();
    cancelFileResult("指纹配置未确认，未向网页交付所选文件");
    a.message(error);
  }

  // Jobs serialize the envelope synchronously before handing work to the executor.
  // The nested native receipt is read-only throughout this path.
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
    JSONObject fields=b==null?new JSONObject():nativeFields(tab.fingerprint.fields);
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
    JSONObject fields=nativeFields(tab.fingerprint.fields);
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
          Runnable launchOnce=new Runnable(){
            private boolean launched;
            @Override public void run(){
              if(launched)return;
              launched=true;
              a.fingerprintMain.removeCallbacks(this);
              startLoad.run();
            }
          };
          a.fingerprintMain.postDelayed(launchOnce,80);
          try{a.applyDesktopPresentation(tab,view,true,false,false,launchOnce);}
          catch(RuntimeException failure){a.fingerprintMain.removeCallbacks(launchOnce);throw failure;}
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
    if(observationTimeout!=null){
      a.fingerprintMain.removeCallbacksAndMessages(observationTimeout);
      observationTimeout=null;
    }
  }

  void beforeNavigation(BrowserActivity.Tab tab){
    retireBinding(tab);
    if(tab==a.selected)invalidateObservation();
    tab.generation++;
  }

  void onFileChooserPending(BrowserFiles.Pending pending,BrowserActivity.Tab tab){
    clearFileChoice();
    fileChoice=new FileChoice(pending,tab);
  }

  boolean fileChoiceCurrent(FileChoice choice){
    return choice!=null&&a.files!=null&&a.files.pending==choice.pending&&a.selected==choice.tab&&a.live(choice.tab,choice.view)
        &&state==choice.policy&&choice.tab.fingerprintPolicy==choice.policy&&choice.surface==choice.tab.surfaceGeneration
        &&choice.navigation==choice.tab.generation&&Objects.equals(choice.url,BrowserActivity.safeUrl(choice.view))
        &&choice.providerPackage.equals(choice.tab.fingerprintProviderPackage)&&choice.providerVersion.equals(choice.tab.fingerprintProviderVersion)
        &&providerMatches(choice.tab);
  }

  private void clearFileChoice(){
    if(fileTimeout!=null){a.fingerprintMain.removeCallbacks(fileTimeout);fileTimeout=null;}
    fileChoice=null;fileResult=null;fileRequest=0;
  }

  void cancelFileResult(String reason){
    FileChoice choice=fileChoice;clearFileChoice();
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
    Intent result=fileResult;int request=fileRequest;clearFileChoice();
    if(a.notice!=null&&"正在确认原网页与指纹配置，确认后交付所选文件…".contentEquals(a.notice.getText()))a.message("");
    a.files.result(request,android.app.Activity.RESULT_OK,result);
  }

  boolean handleFileResult(int request,int result,Intent data){
    if(a.files==null||request<BrowserFiles.FIRST_REQUEST||request>BrowserFiles.LAST_REQUEST)return false;
    if(a.files.pending==null||a.files.pending.request!=request)return a.files.result(request,result,data);
    if(result!=android.app.Activity.RESULT_OK||data==null){clearFileChoice();return a.files.result(request,result,data);}
    if(!fileChoiceCurrent(fileChoice)){cancelFileResult("原网页或指纹配置已改变，未交付所选文件");if(a.files.pending!=null&&a.files.pending.request==request)a.files.result(request,android.app.Activity.RESULT_CANCELED,null);return true;}
    FileChoice choice=fileChoice;
    Intent selectedFile=new Intent(data);fileResult=selectedFile;fileRequest=request;
    a.message("正在确认原网页与指纹配置，确认后交付所选文件…");
    a.fingerprintMain.post(this::drainFileResult);
    if(fileTimeout!=null)a.fingerprintMain.removeCallbacks(fileTimeout);
    fileTimeout=()->{
      if(fileChoice==choice&&fileResult==selectedFile)
        cancelFileResult("网页连接或指纹配置确认超时，未添加附件，请重新选择");
    };
    a.fingerprintMain.postDelayed(fileTimeout,15000);
    return true;
  }

  String currentLanguageLabel(){
    ChromiumFingerprintSpec activeSpec=activeSpec();
    return FingerprintEnvironmentPolicy.formatLocaleModeLabel(activeSpec.localeMode,currentExitCountryCode(),currentAppLanguage());
  }

  void showLanguageSheet(){
    if(state==null||!stateReady){loadState();a.message(error.isEmpty()?"正在读取此环境的网页语言配置…":error);return;}
    ChromiumFingerprintStore.State currentState=state;
    ChromiumFingerprintSpec activeSpec=activeSpec();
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
    boolean hasReport=FingerprintObservation.hasReport(currentReceipt);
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

  void showLiveReportModal(FingerprintLiveReport.Report report,ChromiumFingerprintStore.State currentState){
    if(a.destroyed||a.isFinishing()||a.isDestroyed()||report==null)return;
    String envLabel=currentState!=null?Profiles.display(a,currentState.identity.slot):Profiles.display(a,Profiles.slot(a));
    ChromiumFingerprintUi.showLiveReport(a,envLabel,report,this::observe,()->alignExitAndReload(state!=null?state:currentState));
  }

  FingerprintLiveReport.Report buildLiveReport(JSONObject targetReceipt,String pageUrl){
    return environment.report(activeSpec(),activeSeed(),targetReceipt,pageUrl);
  }

  void save(ChromiumFingerprintStore.State expected,JSONObject desired,boolean rotateSeed){
    if(a.destroyed||expected!=state||!stateReady||loading||saving){a.message("指纹配置已改变或正在读取，请重新打开设置");return;}
    final JSONObject selectedSpec;
    try{
      selectedSpec=ChromiumFingerprintSpec.from(desired).json();
      if(rotateSeed&&!selectedSpec.toString().equals(ChromiumFingerprintSpec.from(expected.spec()).json().toString()))
        throw new IllegalArgumentException("请先保存配置，再单独更换稳定种子");
    }catch(Exception failure){a.message("指纹配置未保存："+problem(failure));return;}
    ++loadGeneration;revalidating=false;saving=true;
    final long workerPolicy=a.runtime==null?0:a.runtime.beginWorkerPolicy();
    invalidateObservation();
    if(a.files!=null)a.files.cancelActiveDownload();
    if(a.selected!=null)retireBinding(a.selected);
    syncTraffic();
    jobs.save(expected,selectedSpec,rotateSeed,saved->{
      if(a.destroyed)return;
      saving=false;stateReady=false;
      resetSurfaces(saved.spec.desktop());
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
    if(observing)return;
    observing=true;
    tab.observedScore=-1;
    BrowserFingerprintProbe probe=new BrowserFingerprintProbe(this,tab,view,currentState,b,currentUrl,++observationGeneration);
    observationTimeout=probe;
    probe.start();
  }

  static JSONObject parseObservation(String raw)throws JSONException{
    return FingerprintObservation.parse(raw);
  }

  void finishObservation(BrowserActivity.Tab tab,CefriumBrowser view,ChromiumFingerprintStore.State expectedState,ChromiumFingerprintStore.Binding b,String url,long operation,JSONObject result,String err){
    if(operation!=observationGeneration)return;
    if(!current(tab,view,expectedState,b)||tab.loading||!Objects.equals(url,BrowserActivity.safeUrl(view))){
      invalidateObservation();
      return;
    }
    invalidateObservation();long completedGeneration=observationGeneration;
    BrowserFingerprintProbe.record(this,tab,view,expectedState,b,url,completedGeneration,result,err);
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
    clearFileChoice();
    script=null;state=null;spec=null;receipt=new JSONObject();
    if(jobs!=null)jobs.close();
  }
}
