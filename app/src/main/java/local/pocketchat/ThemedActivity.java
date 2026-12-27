package local.pocketchat;

import androidx.activity.ComponentActivity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.KeyEvent;

/** Native windows change colors in place, retaining browser, form and picker state. */
public class ThemedActivity extends ComponentActivity {
  /** The browser owns its fullscreen and per-window orientation settings. */
  protected boolean supportsAdaptiveOrientation(){return false;}
  static boolean isTabletWide(Context context){
    Configuration c=context.getResources().getConfiguration();
    return BrowserOrientationPolicy.isTabletWide(c.smallestScreenWidthDp,c.screenWidthDp);
  }
  private int managementOrientation(Configuration config){
    // ProfileActivity1..7 inherit MainActivity's network workspace. Their portrait
    // manifest default is overridden on tablets just like the primary slot.
    return BrowserOrientationPolicy.managementOrientation(config.smallestScreenWidthDp,getClass(),
        WindowHomeActivity.class,AppSettingsActivity.class,DownloadCenterActivity.class,
        NetworkImportActivity.class,EnvironmentConfigBackupActivity.class,AppUpdateActivity.class,MainActivity.class);
  }
  private void enforceOrientation(Configuration config){
    if(supportsAdaptiveOrientation())return;
    int desired=managementOrientation(config);
    if(getRequestedOrientation()!=desired)super.setRequestedOrientation(desired);
  }
  protected void onAppearanceChanged(){}
  @Override public final void setRequestedOrientation(int orientation){
    super.setRequestedOrientation(supportsAdaptiveOrientation()?orientation:managementOrientation(getResources().getConfiguration()));
  }
  @Override protected void onCreate(Bundle state){
    AppAppearance.attach(this);super.onCreate(state);
    enforceOrientation(getResources().getConfiguration());
    AppAppearance.window(getWindow());AppLockManager.applyPrivacyWindowFlag(this);
  }
  @Override public void setContentView(View view){
    super.setContentView(view);
    if(!(view instanceof androidx.compose.ui.platform.ComposeView))AppAppearance.apply(view);
  }
  @Override public void setContentView(View view,ViewGroup.LayoutParams params){
    super.setContentView(view,params);
    if(!(view instanceof androidx.compose.ui.platform.ComposeView))AppAppearance.apply(view);
  }
  @Override protected void onResume(){super.onResume();AppAppearance.refresh(this);AppLockManager.enforceOnResume(this);}
  @Override protected void onActivityResult(int requestCode,int resultCode,android.content.Intent data){if(AppLockManager.handleActivityResult(requestCode,resultCode))return;super.onActivityResult(requestCode,resultCode,data);}
  @Override protected void onPause(){
    AppLockManager.cancelCheck(this);
    super.onPause();
  }
  @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
    return AppLockManager.checking(this)||super.dispatchTouchEvent(event);
  }
  @Override public void onConfigurationChanged(Configuration config){
    super.onConfigurationChanged(config);
    enforceOrientation(config);
    AppAppearance.refresh(this,config);
    AppAppearance.resizeSheets(this);
  }
  protected final void handleBack(Runnable action){
    getOnBackPressedDispatcher().addCallback(this,new androidx.activity.OnBackPressedCallback(true){
      @Override public void handleOnBackPressed(){action.run();}
    });
  }

  // AndroidX Core marks its override restricted. The platform dispatch chain must still
  // receive every unhandled key (including IME and Cefrium hardware key events).
  @android.annotation.SuppressLint("RestrictedApi")
  @Override public boolean dispatchKeyEvent(KeyEvent event){
    if(AppLockManager.checking(this))return true;
    if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0&&event.isCtrlPressed()
        &&event.getKeyCode()==KeyEvent.KEYCODE_K){
      if(AppLockManager.canPresentSheet(this))ActionSearchUi.show(this);
      return true;
    }
    return super.dispatchKeyEvent(event);
  }
  @Override protected void onDestroy(){AppAppearance.detach(this);super.onDestroy();}
}
