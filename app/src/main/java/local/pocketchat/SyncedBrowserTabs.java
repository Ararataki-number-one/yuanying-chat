package local.pocketchat;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumChromeClient;
import com.cefrium.CefriumLoadError;
import com.cefrium.CefriumNavigationClient;
import java.util.ArrayList;
import java.util.List;
import local.pocketchat.SyncedBrowserActivity.Tab;

/** Owns tab identity, Chromium surfaces, bounded history snapshots and live publication. */
final class SyncedBrowserTabs {
  private final SyncedBrowserActivity host;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final Runnable reap = CefriumEngine::reapIdleRenderers;
  private final Runnable idleTrim = this::trimIdleTabs;
  private final List<Tab> tabs = new ArrayList<>();
  private Tab activeTab;
  CefriumBrowser browser;
  long activation;
  int pageGeneration;
  String currentUrl = "";

  SyncedBrowserTabs(SyncedBrowserActivity host) { this.host = host; }
  boolean isEmpty() { return tabs.isEmpty(); }

  void attachAndLoadBrowser(String startUrl) {
    if (host.profile == null) return;
    Tab tab = activeTab;
    if (tab == null) return;
    long generation = host.loadGeneration;
    tab.used = ++activation;
    boolean fresh = tab.view == null;
    trimHot(SyncedBrowserSession.hotTabLimit(0, host.paused) - (fresh ? 1 : 0));
    if (fresh) {
      tab.view = CefriumBrowser.createWithSurface(host, host.profile);
      browser = tab.view;
      try {
        browser.setDarkMode(AppAppearance.webDark());
        browser.setBackgroundColor(ReferenceUi.canvasBg());
        browser.setDialogActivity(host);
      } catch (RuntimeException ignored) {}
      CefriumBrowser owner = browser;
      browser.setNavigationClient(new CefriumNavigationClient() {
        private int latestProgress;
        private boolean progressQueued;
        private final Runnable publishProgress = this::showProgress;

        private void showProgress() {
          int value;
          synchronized (this) {
            progressQueued = false;
            value = latestProgress;
          }
          if (host.destroyed || owner != tab.view || generation != host.loadGeneration || tab != activeTab) return;
          host.chrome.progressBar.setProgress(value);
          host.chrome.progressBar.setVisibility(value > 0 && value < 100 ? View.VISIBLE : View.GONE);
        }

        @Override public void onUrlChanged(CefriumBrowser source, String url) {
          if (host.destroyed) return;
          main.post(() -> {
            if (host.destroyed || source != tab.view || generation != host.loadGeneration || url == null || !tabs.contains(tab)) return;
            tab.url = url;
            schedulePublish();
            if (tab != activeTab) return;
            pageGeneration++;
            if (!url.equals(currentUrl)) host.resetPageBanner();
            currentUrl = url;
            if (!host.chrome.addressInput.isFocused()) host.chrome.addressInput.setText(url);
          });
        }
        @Override public synchronized void onProgressChanged(CefriumBrowser source, int value) {
          if (host.destroyed || source != owner || generation != host.loadGeneration) return;
          latestProgress = value;
          if (!progressQueued) progressQueued = main.post(publishProgress);
        }
        @Override public void onLoadError(CefriumBrowser source, CefriumLoadError error) {
          if (error == null || BrowserStabilityPolicy.isIgnorableLoadError(error.getErrorCode())) return;
          if (host.destroyed) return;
          main.post(() -> {
            if (!host.destroyed && generation == host.loadGeneration && source == tab.view && tab == activeTab) {
              host.showBanner(BrowserStabilityPolicy.describeLoadError(error.getErrorCode(), error.getDescription()));
            }
          });
        }
      });
      browser.setChromeClient(new CefriumChromeClient() {
        @Override public void onTitleChanged(CefriumBrowser source, String title) {
          if (host.destroyed) return;
          main.post(() -> {
            if (host.destroyed || source != tab.view || generation != host.loadGeneration || host.record == null || !tabs.contains(tab)) return;
            if (title != null && !title.trim().isEmpty()) {
              tab.title = title.trim();
              schedulePublish();
              if (tab != activeTab) return;
              host.chrome.titleView.setText(host.getString(R.string.link_tab_title, host.record.name, tab.title));
            }
          });
        }
      });
    }
    browser = tab.view;
    host.chrome.webContainer.removeAllViews();
    FrameLayout surface = browser.getSurfaceContainer();
    if (surface != null) {
      if (surface.getParent() instanceof android.view.ViewGroup) {
        ((android.view.ViewGroup) surface.getParent()).removeView(surface);
      }
      host.chrome.webContainer.addView(surface, new FrameLayout.LayoutParams(-1, -1));
    }
    if (!host.paused) browser.onResume();
    if (fresh) {
      byte[] state = tab.navigation;
      tab.navigation = null;
      if (state != null) {
        try { browser.restoreNavigationState(state); return; } catch (RuntimeException ignored) {}
      }
      browser.loadUrl(startUrl);
    }
  }

  private final Runnable publishPending = this::publishTabs;
  private boolean publishQueued;
  void flushPublish() { if (publishQueued) publishTabs(); }

  private void schedulePublish() {
    if (!publishQueued && !host.destroyed) publishQueued = main.postDelayed(publishPending, 50);
  }

  private void cancelPublish() {
    if (publishQueued) main.removeCallbacks(publishPending);
    publishQueued = false;
  }

  void publishTabs() {
    cancelPublish();
    if (host.record == null || host.destroyed || activeTab == null) return;
    List<LumaLinkProtocol.SyncedTabItem> rows = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) {
      if (BrowserAddressPolicy.allowed(tab.url))
        rows.add(new LumaLinkProtocol.SyncedTabItem(host.syncUuid,host.record.name,tab.title.isEmpty()?host.record.name:tab.title,
            tab.url, tab == activeTab));
    }
    SyncedWorkbenchStore.registerLiveTabs(host.syncUuid, host.loadGeneration, rows);
    host.chrome.tabButton.setText(host.getString(R.string.link_tab_count, tabs.size()));
    if (!host.record.peerNodeId.isEmpty()) LinkStream.emit("env","env_updated",host.record.peerNodeId);
  }

  List<SyncedBrowserActivity.TabName> tabNames() {
    List<SyncedBrowserActivity.TabName> names = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) names.add(new SyncedBrowserActivity.TabName(tab, tab == activeTab));
    return names;
  }

  void switchTabById(long id) {
    for (int i=0; i<tabs.size(); i++) if (tabs.get(i).id == id) { switchTab(i); return; }
  }
  void closeTabById(long id) {
    for (int i=0; i<tabs.size(); i++) if (tabs.get(i).id == id) { closeTab(i); return; }
  }

  void scheduleIdleTrim() {
    cancelIdleTrim();
    trimHot(TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS);
    main.postDelayed(idleTrim, BrowserStabilityPolicy.BACKGROUND_HIBERNATION_DELAY_MS);
  }

  void cancelIdleTrim() { main.removeCallbacks(idleTrim); }

  private void trimIdleTabs() {
    if (host.paused && !host.destroyed) trimForPressure(1);
  }

  private void trimHot(int limit) {
    if (tabs.size() <= limit) return;
    int live = 0;
    for (int i = 0; i < tabs.size() && live <= limit; i++) {
      if (tabs.get(i).view != null) live++;
    }
    if (live <= limit) return;
    List<TabHibernationPolicy.Entry> entries = new ArrayList<>(live);
    for (int i=0; i<tabs.size(); i++) {
      Tab tab = tabs.get(i);
      if (tab.view != null) entries.add(new TabHibernationPolicy.Entry(i, tab==activeTab, true, false, tab.used));
    }
    for (int i : TabHibernationPolicy.selectForHibernation(entries, limit)) retire(tabs.get(i), true);
  }

  private void retire(Tab tab, boolean save) {
    CefriumBrowser view = tab.view;
    tab.view = null;
    if (!save) tab.navigation = null;
    if (view == null) return;
    if (save && BrowserAddressPolicy.allowed(tab.url)) {
      try {
        byte[] data = view.serializeNavigationState();
        if (data != null && data.length > 0 && data.length <= 256 * 1024) tab.navigation = data;
      } catch (RuntimeException ignored) {}
    }
    try { view.onPause(); } catch (RuntimeException ignored) {}
    try { view.setDialogActivity(null); } catch (RuntimeException ignored) {}
    try {
      FrameLayout surface = view.getSurfaceContainer();
      if (surface != null && surface.getParent() instanceof android.view.ViewGroup)
        ((android.view.ViewGroup)surface.getParent()).removeView(surface);
    } catch (RuntimeException ignored) {}
    try { view.close(); } catch (RuntimeException ignored) {}
    if (save) scheduleReap();
  }

  int activeIndex() { return tabs.indexOf(activeTab); }

  void newTab() {
    if (browser == null) return;
    appendTab(BrowserAddressPolicy.home());
    host.chrome.addressInput.requestFocus();
    host.chrome.addressInput.selectAll();
  }

  void appendTab(String url) {
    tabs.add(new Tab(url));
    switchTab(tabs.size()-1);
  }

  void switchTab(int i) {
    if (!host.initialized || host.profile == null || i < 0 || i >= tabs.size()) return;
    if (browser != null) browser.onPause();
    activeTab = tabs.get(i);
    host.resetPageBanner();
    currentUrl = activeTab.url;
    String pageTitleText = activeTab.title;
    pageGeneration++;
    host.chrome.addressInput.clearFocus();
    host.chrome.addressInput.setText(currentUrl);
    host.chrome.titleView.setText(pageTitleText.isEmpty() ? host.record.name : host.getString(R.string.link_tab_title,host.record.name,pageTitleText));
    host.chrome.progressBar.setVisibility(View.GONE);
    attachAndLoadBrowser(currentUrl);
    publishTabs();
  }

  void closeTab(int i) {
    if (!host.initialized || i < 0 || i >= tabs.size()) return;
    if (tabs.size() == 1) { host.persistAndFinish(); return; }
    Tab removed = tabs.remove(i);
    if (removed == activeTab) switchTab(Math.min(i,tabs.size()-1));
    retire(removed, false);
    scheduleReap();
    publishTabs();
  }

  SessionSnapshot snapshot() {
    List<String> urls = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) urls.add(tab.url);
    return new SessionSnapshot(host.syncUuid, host.loadGeneration, urls, activeIndex());
  }

  void navigateUserInput(String raw) {
    String trimmed = raw == null ? "" : raw.trim();
    if (trimmed.isEmpty()) return;
    String url;
    try {
      url = BrowserAddressPolicy.normalizeInput(trimmed);
      if (!BrowserAddressPolicy.allowed(url)) url = QrScanPolicy.searchUrl(trimmed);
    } catch (IllegalArgumentException bad) {
      url = QrScanPolicy.searchUrl(trimmed);
    }
    pageGeneration++;
    host.resetPageBanner();
    currentUrl = url;
    host.chrome.addressInput.setText(url);
    host.chrome.addressInput.clearFocus();
    if (browser != null) browser.loadUrl(url);
  }

  String activePage() {
    if (host.destroyed || browser == null || browser.isClosed() || !currentUrl.equals(browser.getUrl())) return "";
    return currentUrl;
  }

  void restore(String startUrl, List<String> urls, int selected) {
    currentUrl = startUrl;
    tabs.clear();
    activeTab = null;
    for (int i=0; i<urls.size(); i++) {
      String url = urls.get(i);
      Tab tab = new Tab(url);
      tabs.add(tab);
      if (url.equals(startUrl) && (activeTab == null || i == selected)) activeTab = tab;
    }
    if (activeTab == null) { activeTab = new Tab(startUrl); tabs.add(activeTab); }
  }

  private void scheduleReap() {
    main.removeCallbacks(reap);
    main.postDelayed(reap, 600);
  }

  void trimForPressure(int limit) {
    if (host.destroyed) return;
    if (limit == 1) cancelIdleTrim();
    trimHot(limit);
    main.removeCallbacks(reap);
    CefriumEngine.reapIdleRenderers();
  }

  void clear() {
    browser = null;
    for (Tab tab : tabs) retire(tab, false);
    // Only tab callbacks use this handler. Tunnel disposal and handoff completions run separately.
    main.removeCallbacksAndMessages(null);
    publishQueued = false;
    tabs.clear();
    activeTab = null;
    host.chrome.webContainer.removeAllViews();
    CefriumEngine.reapIdleRenderers();
  }
}
