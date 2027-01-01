package local.pocketchat;

import android.view.View;
import android.widget.FrameLayout;

final class BrowserToolbarUi {
  private BrowserToolbarUi() {}

  /** Native progress and Compose controls share a fixed slot outside Chromium. */
  @android.annotation.SuppressLint("ViewConstructor")
  static final class NavigationBar extends FrameLayout {
    NavigationBar(BrowserActivity activity){
      super(activity);
      addView(activity.chrome.footer(),new FrameLayout.LayoutParams(-1,activity.dp(46)));
      setClipChildren(false);setClipToPadding(false);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
  }
}
