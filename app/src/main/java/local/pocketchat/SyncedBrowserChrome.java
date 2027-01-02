package local.pocketchat;

import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** Glasmio iOS liquid-glass chrome and scoped inbox coordinator for the isolated PC session. */
final class SyncedBrowserChrome {
  private final SyncedBrowserActivity host;
  FrameLayout webContainer;
  private SyncedBrowserChromeCompose compose;
  private LumaLinkProtocol.InboxItem activeInboxItem;

  SyncedBrowserChrome(SyncedBrowserActivity host) { this.host = host; }

  void buildChrome() {
    compose = new SyncedBrowserChromeCompose(host, this::openActiveInboxItem, this::dismissActiveInboxItem);

    LinearLayout root = DesignUi.column(host);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    root.setFitsSystemWindows(true);

    root.addView(compose.headerView(), new LinearLayout.LayoutParams(-1, -2));

    webContainer = new FrameLayout(host);
    webContainer.setBackgroundColor(ReferenceUi.canvasBg());
    root.addView(webContainer, new LinearLayout.LayoutParams(-1, 0, 1f));

    root.addView(compose.footerView(), new LinearLayout.LayoutParams(-1, -2));
    host.setContentView(root);
  }

  void setTitle(String title) {
    if (compose != null) compose.setTitle(title);
  }

  void setRoute(String route) {
    if (compose != null) compose.setRoute(route);
  }

  void setUrl(String url, boolean force) {
    if (compose != null) compose.setUrl(url, force);
  }

  void focusAddress() {
    if (compose != null) compose.focusAddress();
  }

  void setProgress(int value) {
    if (compose != null) compose.setProgress(value);
  }

  void setTabCount(int count) {
    if (compose != null) compose.setTabCount(count);
  }

  void syncAppearance() {
    if (webContainer != null) webContainer.setBackgroundColor(ReferenceUi.canvasBg());
    if (compose != null) compose.syncAppearance();
  }

  void clearInbox() {
    activeInboxItem = null;
    if (compose != null) compose.setInboxLabel("");
  }

  void refreshScopedInboxCapsule() {
    if (host.destroyed || host.syncUuid.isEmpty() || compose == null) return;
    LumaLinkProtocol.InboxItem item = SyncedWorkbenchStore.latestForEnv(host.syncUuid);
    activeInboxItem = item;
    if (item == null) {
      compose.setInboxLabel("");
      return;
    }
    String display = item.title.isEmpty() ? item.content : item.title;
    if (display.length() > 38) display = display.substring(0, 38) + "…";
    compose.setInboxLabel("来自电脑 · " + display);
  }

  private void openActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    if (item == null) return;
    if ("url".equals(item.kind) || BrowserAddressPolicy.allowed(item.content)) {
      host.tabs.navigateUserInput(item.content);
    } else {
      showBanner("来自电脑的定向文本：" + item.content);
    }
    dismissActiveInboxItem();
  }

  private void dismissActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    clearInbox();
    if (item != null && !host.syncUuid.isEmpty()) {
      SyncedWorkbenchStore.dismissForEnv(host.syncUuid, item.id);
    }
  }

  void showBanner(String msg) {
    if (compose != null) compose.setBanner(msg);
  }
}
