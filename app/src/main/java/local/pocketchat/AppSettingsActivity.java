package local.pocketchat;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/** App-wide preferences remain independent of any running browser. */
public class AppSettingsActivity extends ThemedActivity {
  private SettingsComposeScreen screen;

  static void openFrom(MainActivity owner){
    Intent intent=new Intent(owner,AppSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    EnvironmentSpec.Identity key=BrowserSettingsUi.workspaceIdentity(owner);
    if(key!=null)intent.putExtra("settingsSlot",key.slot).putExtra("settingsGeneration",key.generation)
        .putExtra("settingsEnvironment",key.environmentId);
    owner.startActivity(intent);
  }

  /** A reused slot must never inherit the previous environment's settings route. */
  EnvironmentSpec.Identity workspaceIdentity(){
    Intent intent=getIntent();
    if(!intent.hasExtra("settingsSlot"))return BrowserSettingsUi.workspaceIdentity(this);
    try{
      int slot=intent.getIntExtra("settingsSlot",-1);
      EnvironmentSpec.Identity key=ProfileCatalog.get(this).identity(slot);
      if(key.generation==intent.getIntExtra("settingsGeneration",-1)
          &&key.environmentId.equals(intent.getStringExtra("settingsEnvironment")))return key;
    }catch(Exception unavailable){return null;}
    return null;
  }

  @Override protected void onNewIntent(Intent intent){
    super.onNewIntent(intent);
    setIntent(intent);
  }

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    screen=new SettingsComposeScreen(this);
    setContentView(screen.view());
  }

  @Override protected void onResume(){
    super.onResume();
    AppUpdates.schedule(this);
    screen.refresh();
  }
}
