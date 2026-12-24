package local.pocketchat;

import android.os.Bundle;

public class ExtensionsActivity extends ThemedActivity {
  private ExtensionsComposeScreen screen;

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    screen=new ExtensionsComposeScreen(this);
    setContentView(screen.view());
  }

  @Override protected void onResume(){
    super.onResume();
    screen.refresh();
  }
}
