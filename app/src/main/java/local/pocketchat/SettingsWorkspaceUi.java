package local.pocketchat;

import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** The settings page owns its Glasmio dock, search and scroll insets inside AppHub. */
final class SettingsWorkspaceUi {
  private final MainActivity activity;
  private final FrameLayout host;
  private final SettingsComposeScreen screen;
  LinearLayout root,feedbackHost;

  SettingsWorkspaceUi(MainActivity activity,FrameLayout host){
    this.activity=activity;
    this.host=host;
    screen=new SettingsComposeScreen(activity);
  }

  void show(){
    if(root==null){
      root=DesignUi.column(activity);
      feedbackHost=DesignUi.column(activity);
      root.addView(feedbackHost,new LinearLayout.LayoutParams(-1,-2));
      root.addView(screen.view(),new LinearLayout.LayoutParams(-1,0,1));
    }
    if(root.getParent()!=host){
      host.removeAllViews();
      host.addView(root,new FrameLayout.LayoutParams(-1,-1));
    }
    screen.refresh();
  }

  void onAppearanceChanged(){/* PocketThemeState notifies the attached composition. */}
  void setBottomInset(int height){/* PocketGlasmioScaffold applies the safe area. */}
}
