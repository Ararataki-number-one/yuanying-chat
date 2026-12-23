package local.pocketchat;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** One settings presentation for the independent activity and the workspace hub. */
final class SettingsWorkspaceUi {
  final Activity activity;
  final FrameLayout host;
  LinearLayout root,box,feedbackHost;
  ScrollView scroll;
  int bottomInset;

  SettingsWorkspaceUi(Activity activity,FrameLayout host){this.activity=activity;this.host=host;}
  int dp(int value){return ReferenceUi.dp(activity,value);}

  void show(){
    if(root==null)layout();
    if(root.getParent()!=host){
      if(root.getParent() instanceof ViewGroup)((ViewGroup)root.getParent()).removeView(root);
      host.removeAllViews();host.addView(root,new FrameLayout.LayoutParams(-1,-1));
    }
    refresh();
  }

  private void layout(){
    root=DesignUi.column(activity);root.setBackgroundColor(ReferenceUi.BG);
    root.setClipChildren(false);root.setClipToPadding(false);
    LinearLayout heading=DesignUi.row(activity);heading.setPadding(dp(22),dp(14),dp(18),dp(14));
    heading.setClipChildren(false);heading.setClipToPadding(false);
    LinearLayout copy=DesignUi.column(activity);
    TextView title=ReferenceUi.displayTitle(activity,"设置",false);
    title.setContentDescription("应用设置");
    copy.addView(title);
    TextView subtitle=ReferenceUi.workspaceText(activity,"启动、外观与应用偏好",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    subtitle.setPadding(0,dp(4),dp(6),0);copy.addView(subtitle);
    heading.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    Button search=ReferenceUi.iconButton(activity,"search","搜索设置与操作",()->{ReferenceUi.hapticTick(root);ActionSearchUi.show(activity);});
    search.setBackground(DesignUi.glass(activity,25));GlassMotion.press(search,true);ReferenceUi.attachPressScale(search,0.92f);
    heading.addView(search,new LinearLayout.LayoutParams(dp(50),dp(50)));
    root.addView(heading,new LinearLayout.LayoutParams(-1,-2));
    feedbackHost=DesignUi.column(activity);root.addView(feedbackHost,new LinearLayout.LayoutParams(-1,-2));
    // Keep the header's glass shadows free while the whole scrolling subtree
    // remains clipped below the heading and any current feedback notice.
    FrameLayout viewport=new FrameLayout(activity);viewport.setClipChildren(true);viewport.setClipToPadding(true);
    scroll=new ScrollView(activity);scroll.setFillViewport(true);scroll.setClipToPadding(false);
    box=DesignUi.column(activity);box.setPadding(dp(20),dp(4),dp(20),dp(20));
    scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
    viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    ReferenceUi.attachScrollTopEdge(viewport,scroll);
    root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
  }

  void onAppearanceChanged(){
    if(root==null)return;
    root.setBackgroundColor(ReferenceUi.BG);
    AppAppearance.apply(root);
    // Existing controls, including palette samples, are updated in place.
  }

  void refresh(){
    if(box==null)return;
    DesignUi.rebuild(box,true,()->DesignSettingsUi.render(activity,box,this::refresh));
    setBottomInset(bottomInset);
    // A hub page can be detached while the app theme changes elsewhere.
    root.setBackgroundColor(ReferenceUi.BG);
    AppAppearance.apply(root);
  }

  void setBottomInset(int height){
    bottomInset=Math.max(0,height);if(box==null)return;
    // The scrolling child owns its safe end so even a short final group can
    // be dragged completely above the floating navigation.
    int bottom=dp(20)+bottomInset;
    if(box.getPaddingBottom()!=bottom)box.setPadding(dp(20),dp(4),dp(20),bottom);
    if(scroll.getPaddingBottom()!=0)scroll.setPadding(scroll.getPaddingLeft(),scroll.getPaddingTop(),scroll.getPaddingRight(),0);
  }
}
