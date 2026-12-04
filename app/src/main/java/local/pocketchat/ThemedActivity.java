package local.pocketchat;

import android.app.Activity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.KeyEvent;

/** Native windows change colors in place, retaining browser, form and picker state. */
public class ThemedActivity extends Activity {
  /** Non-browser management windows remain portrait; BrowserActivity opts in to adaptive/fullscreen landscape. */
  protected boolean supportsAdaptiveOrientation(){return false;}
  /** Called in place whenever the resolved light/dark theme changes. */
  protected void onAppearanceChanged(){}
  @Override public final void setRequestedOrientation(int orientation){
    super.setRequestedOrientation(supportsAdaptiveOrientation()?orientation:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
  }
  @Override protected void onCreate(Bundle state){AppAppearance.attach(this);super.onCreate(state);AppAppearance.window(getWindow());AppLockManager.applyPrivacyWindowFlag(this);}
  @Override public void setContentView(View view){super.setContentView(view);AppAppearance.apply(view);}
  @Override public void setContentView(View view,ViewGroup.LayoutParams params){super.setContentView(view,params);AppAppearance.apply(view);}
  @Override protected void onResume(){super.onResume();AppAppearance.refresh(this);AppLockManager.enforceOnResume(this);}
  @Override protected void onActivityResult(int requestCode,int resultCode,android.content.Intent data){if(AppLockManager.handleActivityResult(requestCode,resultCode))return;super.onActivityResult(requestCode,resultCode,data);}
  @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);AppAppearance.refresh(this,config);}
  @Override public boolean dispatchKeyEvent(KeyEvent event){if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0&&event.isCtrlPressed()&&event.getKeyCode()==KeyEvent.KEYCODE_K){ActionSearchUi.show(this);return true;}return super.dispatchKeyEvent(event);}
  @Override protected void onDestroy(){AppAppearance.detach(this);super.onDestroy();}
}
