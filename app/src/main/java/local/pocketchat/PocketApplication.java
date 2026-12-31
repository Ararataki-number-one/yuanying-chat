package local.pocketchat;

import android.app.Application;
import android.content.Context;

public class PocketApplication extends Application {
  final Context[] profiles=new Context[Profiles.MAX];
  @Override protected void attachBaseContext(Context base){super.attachBaseContext(base);}
  private boolean uiProcess;
  @Override public void onCreate(){
    super.onCreate();
    uiProcess=android.os.Process.myUid()==getApplicationInfo().uid
        &&AppearanceColors.ownsUi(getPackageName(),Application.getProcessName());
    if(!uiProcess)return;
    UiPerfStats.enableDebugTrace(this);
    AppAppearance.install(this);
    AppVisibility.install(this);
    if(CefriumSetupProvider.isMainProcess(this))RollCallManager.scheduleOnStartupAsync(this);
  }
  synchronized Context profile(int id){if(profiles[id]==null)profiles[id]=new ProfileContext(this,id);return profiles[id];}
  // Android and AndroidX initializers require an Application here. Browser callers
  // retain the isolated ProfileContext supplied by each activity/service.
  @Override public Context getApplicationContext(){return this;}
  @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);if(uiProcess)AppAppearance.refresh(this);}
  @Override public void onTrimMemory(int level){
    super.onTrimMemory(level);
    if(BrowserStabilityPolicy.shouldReapRenderersOnAppTrim(level))reapIdleRenderersIfMain();
  }
  @Override public void onLowMemory(){
    super.onLowMemory();
    reapIdleRenderersIfMain();
  }
  private void reapIdleRenderersIfMain(){
    if(!CefriumSetupProvider.isMainProcess(this))return;
    if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){
      CefriumEngine.reapIdleRenderers();
    }else{
      new android.os.Handler(android.os.Looper.getMainLooper()).post(CefriumEngine::reapIdleRenderers);
    }
  }
}
