package local.pocketchat;

/** Keep the controller entry point independent of the modal implementation. */
final class BrowserTabsUi {
  private BrowserTabsUi() {}
  static void show(BrowserActivity a) {
    if (a != null && !a.destroyed && !a.isFinishing()) BrowserTabsComposeSheet.show(a);
  }
}
