package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumChromeClient;
import com.cefrium.CefriumCookieManager;
import com.cefrium.CefriumLoadError;
import com.cefrium.CefriumNavigationClient;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumProxyMode;
import com.cefrium.CefriumWebRtcIpPolicy;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Isolated Chromium 158 browser exclusively for desktop-synced environments ({@code profile-pc-<syncUuid>}).
 *
 * <p>Architectural isolation guarantee:
 * <ul>
 *   <li>Runs in its own {@code taskAffinity="local.pocketchat.pcbrowser"} and NEVER touches local {@code slot 0..7}.</li>
 *   <li>Creates dynamic {@link CefriumProfile#get(String)} profiles named {@code profile-pc-<syncUuid>} (unlimited count).</li>
 *   <li>Routes traffic over {@link LumaProxyTunnel} (Iroh {@code /lumapocket/proxy/1} -> desktop {@code ProxyBridge}
 *       for 100% same exit IP, or automatic fallback to synced encrypted standard proxy / direct).</li>
 * </ul>
 */
@SuppressWarnings("deprecation")
public final class SyncedBrowserActivity extends ThemedActivity {
  static final String EXTRA_SYNC_UUID = "luma.syncUuid";
  static final String EXTRA_MIRROR_ONLY = "luma.mirrorOnly";
  static final String EXTRA_OPEN_URL = "luma.openUrl";

  private static final ConcurrentHashMap<String, SyncedBrowserActivity> LIVE = new ConcurrentHashMap<>();

  private final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "synced-browser-io");
    t.setDaemon(true);
    return t;
  });

  private String syncUuid = "";
  private boolean mirrorOnly;
  private SyncedEnvironmentCatalog.Record record;
  private JSONObject payload;
  private CefriumProfile profile;
  private CefriumBrowser browser;
  private LumaProxyTunnel tunnel;
  private static final class Tab {
    String url, title = "";
    CefriumBrowser view;
    Tab(String url) { this.url = url; }
  }

  private final List<Tab> tabs = new ArrayList<>();
  private Tab activeTab;
  private static final java.util.concurrent.atomic.AtomicLong GENERATIONS = new java.util.concurrent.atomic.AtomicLong();
  private volatile long loadGeneration;
  private int pageGeneration;
  private boolean committedExit;
  private SessionSnapshot savedTabsSnapshot;
  private Button tabButton;
  private String currentUrl = "";
  private String currentPageTitle = "";
  private String routeBadgeText = "正在连接线路…";
  private volatile boolean destroyed;

  private FrameLayout webContainer;
  private TextView titleView;
  private TextView routePill;
  private EditText addressInput;
  private ProgressBar progressBar;
  private TextView statusBanner;
  private LinearLayout inboxCapsule;
  private TextView inboxLabel;
  private final java.util.List<Button> secondaryButtons = new java.util.ArrayList<>();
  private Button pushBtn;
  private Button openInboxBtn;
  private Button closeInboxBtn;
  private LumaLinkProtocol.InboxItem activeInboxItem;
  private final SyncedWorkbenchStore.InboxListener inboxListener = scope -> {
    if (destroyed || syncUuid.isEmpty()) return;
    if (syncUuid.equals(scope)) {
      main.post(this::refreshScopedInboxCapsule);
    }
  };

  static boolean isRunning(String syncUuid) {
    if (syncUuid == null) return false;
    SyncedBrowserActivity act = LIVE.get(syncUuid.trim());
    return act != null && !act.destroyed && !act.isFinishing();
  }

  /** Called by incoming PC {@code env.handoff_acquire} RPC to flush cookies/tabs and close cleanly. */
  static String releaseForPcHandoffBlocking(String syncUuid) throws IOException {
    SyncedBrowserActivity act = LIVE.get(syncUuid.trim());
    if (act == null) return null;
    long generation = act.loadGeneration;
    java.util.concurrent.CompletableFuture<String> result = new java.util.concurrent.CompletableFuture<>();
    act.main.post(() -> {
      if (act.destroyed || act.isFinishing() || generation != act.loadGeneration || LIVE.get(syncUuid) != act) {
        result.complete(null);
        return;
      }
      act.persistStateAndClose(result);
    });
    try {
      String json = result.get(5, TimeUnit.SECONDS);
      if (json != null) return json;
    } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    catch (Exception failed) { result.cancel(false); }
    throw new IOException("实时 Cookie 采集或保存失败，未交接");
  }

  static void launch(Context host, String syncUuid, boolean mirrorOnly, String initialUrl) {
    if (host == null || syncUuid == null || syncUuid.trim().isEmpty()) return;
    Intent intent = new Intent(host, SyncedBrowserActivity.class)
        .putExtra(EXTRA_SYNC_UUID, syncUuid.trim())
        .putExtra(EXTRA_MIRROR_ONLY, mirrorOnly)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    if (initialUrl != null && !initialUrl.trim().isEmpty()) {
      intent.putExtra(EXTRA_OPEN_URL, initialUrl.trim());
    }
    host.startActivity(intent);
  }

  @Override protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    AppLockManager.applyPrivacyWindowFlag(this);
    handleBack(this::handleBackPress);
    buildChrome();
    SyncedWorkbenchStore.addInboxListener(inboxListener);
    loadIntentTarget(getIntent());
  }

  @Override protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    loadIntentTarget(intent);
    if (syncUuid.equals(intent.getStringExtra(EXTRA_SYNC_UUID))) setIntent(intent);
  }

  private int dp(int v) { return DesignUi.dp(this, v); }

  private void buildChrome() {
    LinearLayout root = DesignUi.column(this);
    root.setBackgroundColor(DesignUi.BG);
    root.setFitsSystemWindows(true);

    // Compact top identity + route status header
    LinearLayout header = DesignUi.row(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setPadding(dp(12), dp(8), dp(12), dp(8));

    Button backHome = compactActionButton("返回", false, this::persistAndFinish);
    header.addView(backHome, new LinearLayout.LayoutParams(-2, dp(36)));

    LinearLayout titleCol = DesignUi.column(this);
    titleCol.setPadding(dp(10), 0, dp(8), 0);
    titleView = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "电脑互通浏览器", 15, DesignUi.TEXT, true));
    titleView.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    titleView.setSingleLine(true);
    titleView.setEllipsize(TextUtils.TruncateAt.END);
    titleCol.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

    routePill = ReferenceUi.crisp(ReferenceUi.workspaceText(this, routeBadgeText, 11, ReferenceUi.secondaryInk(), false));
    routePill.setSingleLine(true);
    routePill.setEllipsize(TextUtils.TruncateAt.END);
    titleCol.addView(routePill, new LinearLayout.LayoutParams(-1, -2));
    header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

    Button vaultBtn = compactActionButton("2FA", false, this::openSyncedVault);
    header.addView(vaultBtn, new LinearLayout.LayoutParams(-2, dp(36)));

    pushBtn = compactActionButton("回传", true, this::pushBackToPc);
    LinearLayout.LayoutParams pushLp = new LinearLayout.LayoutParams(-2, dp(36));
    pushLp.leftMargin = dp(6);
    header.addView(pushBtn, pushLp);

    root.addView(header, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout actions = DesignUi.row(this);
    actions.setPadding(dp(10), 0, dp(10), dp(7));
    tabButton = compactActionButton("标签 1", false, () -> DeviceLinkComposeSheets.showTabs(this));
    actions.addView(tabButton, new LinearLayout.LayoutParams(0, dp(36), 1f));
    for (Button button : List.of(compactActionButton("新标签", false, this::newTab),
        compactActionButton("电脑打开", false, this::openOnPc))) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
      lp.leftMargin = dp(6);
      actions.addView(button, lp);
    }
    root.addView(actions, new LinearLayout.LayoutParams(-1,-2));

    View topDivider = new View(this);
    topDivider.setBackgroundColor(ReferenceUi.dividerColor());
    root.addView(topDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

    progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    progressBar.setMax(100);
    progressBar.setVisibility(View.GONE);
    root.addView(progressBar, new LinearLayout.LayoutParams(-1, dp(2)));

    statusBanner = ReferenceUi.prose(ReferenceUi.workspaceText(this, "", 12, ReferenceUi.secondaryInk(), false));
    statusBanner.setPadding(dp(14), dp(6), dp(14), dp(6));
    statusBanner.setVisibility(View.GONE);
    root.addView(statusBanner, new LinearLayout.LayoutParams(-1, -2));

    // Scoped anti-collision PC inbox floating capsule (NEVER writes Android global clipboard!)
    inboxCapsule = DesignUi.row(this);
    inboxCapsule.setGravity(Gravity.CENTER_VERTICAL);
    inboxCapsule.setBaselineAligned(false);
    inboxCapsule.setPadding(dp(12), dp(8), dp(10), dp(8));
    inboxLabel = ReferenceUi.crisp(ReferenceUi.workspaceText(this, "", 13, DesignUi.TEXT, true));
    inboxLabel.setSingleLine(true);
    inboxLabel.setEllipsize(TextUtils.TruncateAt.END);
    inboxCapsule.addView(inboxLabel, new LinearLayout.LayoutParams(0, -2, 1f));

    openInboxBtn = compactActionButton("一键打开", true, this::openActiveInboxItem);
    openInboxBtn.setMinHeight(dp(32));
    LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(-2, -2);
    openLp.leftMargin = dp(8);
    inboxCapsule.addView(openInboxBtn, openLp);

    closeInboxBtn = compactActionButton("×", false, this::dismissActiveInboxItem);
    closeInboxBtn.setContentDescription("关闭来自电脑的消息");
    closeInboxBtn.setPadding(0, 0, 0, 0);
    closeInboxBtn.setMinHeight(dp(32));
    closeInboxBtn.setMinWidth(dp(32));
    LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(-2, -2);
    closeLp.leftMargin = dp(6);
    inboxCapsule.addView(closeInboxBtn, closeLp);

    LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(-1, -2);
    capLp.leftMargin = dp(12);
    capLp.rightMargin = dp(12);
    capLp.topMargin = dp(6);
    capLp.bottomMargin = dp(4);
    inboxCapsule.setVisibility(View.GONE);
    root.addView(inboxCapsule, capLp);

    webContainer = new FrameLayout(this);
    webContainer.setBackgroundColor(DesignUi.BG);
    root.addView(webContainer, new LinearLayout.LayoutParams(-1, 0, 1f));

    View bottomDivider = new View(this);
    bottomDivider.setBackgroundColor(ReferenceUi.dividerColor());
    root.addView(bottomDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

    // Bottom Quark-style floating address + nav bar
    LinearLayout bottomBar = DesignUi.row(this);
    bottomBar.setGravity(Gravity.CENTER_VERTICAL);
    bottomBar.setPadding(dp(10), dp(8), dp(10), dp(10));

    Button navBack = compactActionButton("‹", false, () -> {
      if (browser != null && browser.canGoBack()) { resetPageBanner(); browser.goBack(); }
    });
    bottomBar.addView(navBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

    Button navFwd = compactActionButton("›", false, () -> {
      if (browser != null && browser.canGoForward()) { resetPageBanner(); browser.goForward(); }
    });
    LinearLayout.LayoutParams fwdLp = new LinearLayout.LayoutParams(dp(40), dp(40));
    fwdLp.leftMargin = dp(6);
    bottomBar.addView(navFwd, fwdLp);

    addressInput = new EditText(this);
    addressInput.setSingleLine(true);
    addressInput.setHint("输入网址或搜索…");
    addressInput.setTextSize(14f);
    addressInput.setTextColor(DesignUi.TEXT);
    addressInput.setHintTextColor(ReferenceUi.secondaryInk());
    addressInput.setImeOptions(EditorInfo.IME_ACTION_GO);
    addressInput.setPadding(dp(14), dp(6), dp(14), dp(6));
    addressInput.setBackground(new ReferenceSurfaces.AdaptiveSurface(this, 18, 0xfff2f3f7, 0xff22252e, 0x33000000, 0x55ffffff));
    addressInput.setOnEditorActionListener((v, actionId, ev) -> {
      if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
        navigateUserInput(addressInput.getText().toString());
        return true;
      }
      return false;
    });
    LinearLayout.LayoutParams addrLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
    addrLp.leftMargin = dp(8);
    addrLp.rightMargin = dp(8);
    bottomBar.addView(addressInput, addrLp);

    Button reloadBtn = compactActionButton("刷新", false, () -> {
      if (browser != null) { resetPageBanner(); browser.reload(); }
    });
    bottomBar.addView(reloadBtn, new LinearLayout.LayoutParams(-2, dp(40)));

    root.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));
    setContentView(root);
  }

  private Button compactActionButton(String text, boolean primary, Runnable action) {
    Button btn = DesignUi.button(this, text, primary, action);
    btn.setMinWidth(0);
    btn.setMinimumWidth(0);
    btn.setMinHeight(0);
    btn.setMinimumHeight(0);
    btn.setPadding(dp(12), 0, dp(12), 0);
    btn.setTextSize(13f);
    btn.setAllCaps(false);
    if (primary) {
      int fill = AppAppearance.warm() ? 0xff8c4918 : 0xff0068d9;
      btn.setTextColor(AppAppearance.warm() ? 0xfffffdf9 : 0xffffffff);
      btn.setBackground(new ReferenceSurfaces.AdaptiveSurface(this, 18, fill, fill, 0, 0));
    } else {
      secondaryButtons.add(btn);
      btn.setTextColor(DesignUi.TEXT);
      int lightFill = AppAppearance.warm() ? 0xfff3ece1 : 0xfff2f3f7;
      int lightStroke = AppAppearance.warm() ? 0xff9b8470 : 0xff8a8a94;
      btn.setBackground(new ReferenceSurfaces.AdaptiveSurface(this, 18, lightFill, 0xff2a2a2f, lightStroke, 0xff70707b));
    }
    return btn;
  }

  private void loadIntentTarget(Intent intent) {
    if (intent == null) { finish(); return; }
    String targetUuid = intent.getStringExtra(EXTRA_SYNC_UUID);
    if (targetUuid == null || targetUuid.trim().isEmpty()) { finish(); return; }
    if (syncUuid.equals(targetUuid.trim()) && browser != null) {
      String next = intent.getStringExtra(EXTRA_OPEN_URL);
      if (next != null && BrowserAddressPolicy.allowed(next)) appendTab(next);
      return;
    }
    if (!syncUuid.isEmpty()) {
      if (!saveBeforeLeaving()) return;
      SyncedWorkbenchStore.unregisterLiveTab(syncUuid, loadGeneration);
      LIVE.remove(syncUuid, this);
      teardownSession();
    }
    loadGeneration = GENERATIONS.incrementAndGet();
    pageGeneration++;
    savedTabsSnapshot = null;
    committedExit = false;
    syncUuid = targetUuid.trim();
    mirrorOnly = intent.getBooleanExtra(EXTRA_MIRROR_ONLY, false);
    String explicitUrl = intent.getStringExtra(EXTRA_OPEN_URL);
    LIVE.put(syncUuid, this);

    SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(this);
    record = catalog.find(syncUuid);
    payload = catalog.loadPayload(syncUuid);
    if (record == null) {
      showBanner("未找到该电脑同步环境，请先在「电脑互通」栏同步。");
      return;
    }
    String headerTitle = mirrorOnly ? (record.name + "（镜像只读）") : record.name;
    titleView.setText(headerTitle);
    if (mirrorOnly) {
      showBanner("镜像只读模式：当前电脑端可能也在使用此环境，请注意同 Cookie 撞号风险。");
    } else {
      showBanner("");
    }
    String startUrl = resolveStartUrl(explicitUrl);
    currentUrl = startUrl;
    currentPageTitle = record.name;
    tabs.clear();
    activeTab = null;
    JSONObject savedTabs = payload == null ? null : payload.optJSONObject("tabs");
    JSONArray urls = savedTabs == null ? null : savedTabs.optJSONArray("urls");
    for (int i = 0; urls != null && i < urls.length(); i++) {
      String url = urls.optString(i, "");
      if (!BrowserAddressPolicy.allowed(url)) continue;
      Tab tab = new Tab(url);
      tabs.add(tab);
      if (url.equals(startUrl) && (activeTab == null || i == savedTabs.optInt("activeIndex"))) activeTab = tab;
    }
    if (activeTab == null) { activeTab = new Tab(startUrl); tabs.add(activeTab); }
    publishTabs();
    addressInput.setText(startUrl);
    refreshScopedInboxCapsule();
    setupTunnelAndBrowser(startUrl);
  }

  private String resolveStartUrl(String explicitUrl) {
    if (explicitUrl != null && BrowserAddressPolicy.allowed(explicitUrl)) return explicitUrl;
    if (payload != null) {
      JSONObject tabs = payload.optJSONObject("tabs");
      if (tabs != null) {
        JSONArray urls = tabs.optJSONArray("urls");
        int idx = Math.max(0, tabs.optInt("activeIndex", 0));
        if (urls != null && urls.length() > 0) {
          String u = urls.optString(Math.min(idx, urls.length() - 1), "");
          if (BrowserAddressPolicy.allowed(u)) return u;
        }
      }
      JSONObject id = payload.optJSONObject("identity");
      if (id != null) {
        String h = id.optString("homeUrl", "");
        if (BrowserAddressPolicy.allowed(h)) return h;
      }
    }
    return record != null && BrowserAddressPolicy.allowed(record.homeUrl)
        ? record.homeUrl
        : BrowserAddressPolicy.home();
  }

  private void setupTunnelAndBrowser(String startUrl) {
    long generation = loadGeneration;
    String uuid = syncUuid;
    SyncedEnvironmentCatalog.Record record = this.record;
    JSONObject payload = this.payload;
    routePill.setText("正在建立安全线路…");
    io.execute(() -> {
      LumaProxyTunnel createdTunnel = null;
      String badge;
      boolean preferPc = record != null && record.preferPcTunnel;
      LumaLinkStore.TrustedPeer peer = LumaLinkManager.resolvePeerFor(this, record != null ? record.peerNodeId : "");
      JSONObject net = payload != null ? payload.optJSONObject("network") : null;
      JSONObject std = net != null ? net.optJSONObject("standard") : null;

      if (preferPc && peer != null) {
        try {
          LumaLinkNode.ensureStartedBlocking(this);
          createdTunnel = LumaProxyTunnel.startPcTunnel(this, peer, uuid);
          String geo = record != null ? record.geoSummary() : "";
          badge = "电脑同 IP 隧道 · " + peer.name + (geo.isEmpty() ? "" : " · " + geo);
        } catch (IOException e) {
          createdTunnel = null;
          badge = "电脑隧道暂不可用";
        }
      } else {
        badge = "";
      }

      if (createdTunnel == null && std != null && !std.optString("host", "").isEmpty()) {
        try {
          createdTunnel = LumaProxyTunnel.startStandardProxy(this, std);
          badge = "独立同步代理 · " + std.optString("scheme", "http").toUpperCase(java.util.Locale.ROOT) + " " + std.optString("host", "");
        } catch (IOException ignored) {
          createdTunnel = null;
        }
      }
      if (createdTunnel == null) {
        badge = "随身直连（未配置独立代理）";
      }

      LumaProxyTunnel readyTunnel = createdTunnel;
      String readyBadge = badge;
      main.post(() -> {
        if (destroyed || isFinishing() || generation != loadGeneration) {
          if (readyTunnel != null) readyTunnel.close();
          return;
        }
        if (tunnel != null) tunnel.close();
        tunnel = readyTunnel;
        routeBadgeText = readyBadge;
        routePill.setText(readyBadge);
        initCefriumAndInjectCookies(startUrl);
      });
    });
  }

  private void initCefriumAndInjectCookies(String startUrl) {
    long generation = loadGeneration;
    try {
      CefriumEngine.ensureInitialized(this);
      String profileName = SyncedEnvironmentCatalog.profileNameFor(syncUuid);
      profile = CefriumProfile.get(profileName);
      profile.setWebRtcIpHandlingPolicy(CefriumWebRtcIpPolicy.DISABLE_NON_PROXIED_UDP);
      if (tunnel != null) {
        profile.setProxy(CefriumProxyMode.FIXED, tunnel.cefriumProxyRule());
      } else {
        profile.setProxy(CefriumProxyMode.SYSTEM, "");
      }

      List<BrowserCookieCodec.Entry> syncCookies = payload != null
          ? LumaLinkProtocol.syncCookiesToEntries(payload.optJSONArray("cookies"))
          : List.of();
      if (syncCookies.isEmpty()) {
        attachAndLoadBrowser(startUrl);
        return;
      }
      CefriumCookieManager cm = profile.getCookieManager();
      AtomicInteger remaining = new AtomicInteger(syncCookies.size());
      Runnable finishInject = () -> cm.flush(() -> main.post(() -> {
        if (!destroyed && !isFinishing() && generation == loadGeneration) attachAndLoadBrowser(startUrl);
      }));
      for (BrowserCookieCodec.Entry c : syncCookies) {
        String targetUrl = BrowserCookieCodec.targetUrl(c);
        String header = BrowserCookieCodec.toSetCookieHeader(c);
        if (targetUrl.isEmpty() || header.isEmpty()) {
          if (remaining.decrementAndGet() == 0) finishInject.run();
          continue;
        }
        try {
          cm.setCookie(targetUrl, header, ok -> {
            if (generation != loadGeneration || destroyed) return;
            if (remaining.decrementAndGet() == 0) finishInject.run();
          });
        } catch (RuntimeException err) {
          if (remaining.decrementAndGet() == 0) finishInject.run();
        }
      }
    } catch (Exception | LinkageError err) {
      showBanner("独立 Chromium 启动失败：" + (err.getMessage() == null ? "请重试" : err.getMessage()));
    }
  }

  private void attachAndLoadBrowser(String startUrl) {
    if (profile == null) return;
    Tab tab = activeTab;
    if (tab == null) return;
    long generation = loadGeneration;
    boolean fresh = tab.view == null;
    if (fresh) {
      tab.view = CefriumBrowser.createWithSurface(this, profile);
      browser = tab.view;
      try {
        browser.setDarkMode(AppAppearance.webDark());
        browser.setBackgroundColor(ReferenceUi.canvasBg());
        browser.setDialogActivity(this);
      } catch (RuntimeException ignored) {}
      browser.setNavigationClient(new CefriumNavigationClient() {
        @Override public void onUrlChanged(CefriumBrowser source, String url) {
          main.post(() -> {
            if (destroyed || generation != loadGeneration || url == null || !tabs.contains(tab)) return;
            tab.url = url;
            publishTabs();
            if (tab != activeTab) return;
            pageGeneration++;
            if (!url.equals(currentUrl)) resetPageBanner();
            currentUrl = url;
            if (!addressInput.isFocused()) addressInput.setText(url);
          });
        }
        @Override public void onProgressChanged(CefriumBrowser source, int value) {
          main.post(() -> {
            if (destroyed || generation != loadGeneration || tab != activeTab) return;
            progressBar.setProgress(value);
            progressBar.setVisibility(value > 0 && value < 100 ? View.VISIBLE : View.GONE);
          });
        }
        @Override public void onLoadError(CefriumBrowser source, CefriumLoadError error) {
          if (error == null || BrowserStabilityPolicy.isIgnorableLoadError(error.getErrorCode())) return;
          main.post(() -> {
            if (!destroyed && generation == loadGeneration && tab == activeTab) {
              showBanner(BrowserStabilityPolicy.describeLoadError(error.getErrorCode(), error.getDescription()));
            }
          });
        }
      });
      browser.setChromeClient(new CefriumChromeClient() {
        @Override public void onTitleChanged(CefriumBrowser source, String title) {
          main.post(() -> {
            if (destroyed || generation != loadGeneration || record == null || !tabs.contains(tab)) return;
            if (title != null && !title.trim().isEmpty()) {
              tab.title = title.trim();
              publishTabs();
              if (tab != activeTab) return;
              currentPageTitle = tab.title;
              String pageTitle = record.name + " · " + currentPageTitle;
              titleView.setText(pageTitle);
            }
          });
        }
      });
    }
    browser = tab.view;
    webContainer.removeAllViews();
    FrameLayout surface = browser.getSurfaceContainer();
    if (surface != null) {
      if (surface.getParent() instanceof android.view.ViewGroup) {
        ((android.view.ViewGroup) surface.getParent()).removeView(surface);
      }
      webContainer.addView(surface, new FrameLayout.LayoutParams(-1, -1));
    }
    browser.onResume();
    SyncedEnvironmentCatalog.get(this).markOpened(syncUuid, !mirrorOnly);
    if (fresh) browser.loadUrl(startUrl);
  }

  private void publishTabs() {
    if (record == null || destroyed || activeTab == null) return;
    List<LumaLinkProtocol.SyncedTabItem> rows = new ArrayList<>();
    for (Tab tab : tabs) {
      if (BrowserAddressPolicy.allowed(tab.url))
        rows.add(new LumaLinkProtocol.SyncedTabItem(syncUuid,record.name,tab.title.isEmpty()?record.name:tab.title,
            tab.url, tab == activeTab));
    }
    SyncedWorkbenchStore.registerLiveTabs(syncUuid, loadGeneration, rows);
    tabButton.setText(getString(R.string.link_tab_count, tabs.size()));
    if (!record.peerNodeId.isEmpty()) LinkStream.emit("env","env_updated",record.peerNodeId);
  }

  List<String> tabNames() {
    List<String> names = new ArrayList<>();
    for (Tab tab : tabs) names.add(tab.title.isEmpty() ? tab.url : tab.title);
    return names;
  }

  int activeIndex() { return tabs.indexOf(activeTab); }

  private void newTab() {
    if (browser == null) return;
    appendTab(BrowserAddressPolicy.home());
    addressInput.requestFocus();
    addressInput.selectAll();
  }

  private void appendTab(String url) {
    tabs.add(new Tab(url));
    switchTab(tabs.size()-1);
  }

  void switchTab(int i) {
    if (profile == null || i < 0 || i >= tabs.size()) return;
    if (browser != null) browser.onPause();
    activeTab = tabs.get(i);
    resetPageBanner();
    currentUrl = activeTab.url;
    currentPageTitle = activeTab.title;
    pageGeneration++;
    addressInput.clearFocus();
    addressInput.setText(currentUrl);
    titleView.setText(currentPageTitle.isEmpty() ? record.name : getString(R.string.link_tab_title,record.name,currentPageTitle));
    progressBar.setVisibility(View.GONE);
    attachAndLoadBrowser(currentUrl);
    publishTabs();
  }

  void closeTab(int i) {
    if (i < 0 || i >= tabs.size()) return;
    if (tabs.size() == 1) { persistAndFinish(); return; }
    Tab removed = tabs.remove(i);
    if (removed == activeTab) switchTab(Math.min(i,tabs.size()-1));
    if (removed.view != null) removed.view.close();
    publishTabs();
  }

  private void openOnPc() {
    if (record == null || activePage().isEmpty()) {
      showBanner("网页仍在加载，请稍后重试");
      return;
    }
    long generation = loadGeneration;
    LumaLinkManager.openUrlOnPc(this, record.peerNodeId, syncUuid, currentUrl,
        (ok, value, message) -> { if (!destroyed && generation == loadGeneration) showBanner(message); });
  }

  private SessionSnapshot snapshot() {
    List<String> urls = new ArrayList<>();
    for (Tab tab : tabs) urls.add(tab.url);
    return new SessionSnapshot(syncUuid, loadGeneration, urls, activeIndex());
  }

  private SessionSnapshot.Committed save(SessionSnapshot session, CookieCapture.Success cookies) throws IOException {
    if (!session.owns(syncUuid, loadGeneration) || LIVE.get(syncUuid) != this) throw new IOException();
    SessionSnapshot.Committed result = SyncedEnvironmentCatalog.get(this).updateLiveBrowserState(session, cookies);
    savedTabsSnapshot = session;
    return result;
  }

  private boolean saveBeforeLeaving() {
    if (committedExit || payload == null || tabs.isEmpty()) return true;
    SessionSnapshot now = snapshot();
    if (savedTabsSnapshot != null && savedTabsSnapshot.tabs.equals(now.tabs)
        && savedTabsSnapshot.activeIndex == now.activeIndex) return true;
    try { save(now, null); return true; }
    catch (Exception failure) { showBanner("标签保存失败，请重试"); return false; }
  }

  private void navigateUserInput(String raw) {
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
    resetPageBanner();
    currentUrl = url;
    addressInput.setText(url);
    addressInput.clearFocus();
    if (browser != null) browser.loadUrl(url);
  }

  private void openSyncedVault() {
    DeviceLinkComposeSheets.showSyncedVaultSheet(this, syncUuid);
  }

  private String activePage() {
    if (destroyed || browser == null || browser.isClosed() || !currentUrl.equals(browser.getUrl())) return "";
    return currentUrl;
  }

  boolean canFill(LumaLinkProtocol.SyncVaultEntry item) {
    return !LinkEvents.formOrigin(activePage(), item).isEmpty();
  }

  void fillVisibleFields(LumaLinkProtocol.SyncVaultEntry item) {
    String url = activePage();
    if (LinkEvents.formOrigin(url, item).isEmpty()) { showBanner("当前网页与账号来源不匹配"); return; }
    CefriumBrowser source = browser;
    int generation = pageGeneration;
    String reject = "网页已变化或没有可见的匹配输入框，请确认后重试";
    try {
      source.executeDevToolsMethod("Page.getFrameTree", "{}", (ok,raw) -> main.post(() -> {
        if (destroyed || source != browser || generation != pageGeneration || !url.equals(activePage())) return;
        try {
          if (!ok) { showBanner(reject); return; }
          JSONObject frame = new JSONObject(raw).getJSONObject("frameTree").getJSONObject("frame");
          if (!url.split("#",2)[0].equals(frame.getString("url").split("#",2)[0])) { showBanner(reject); return; }
          // Bind to a top-level, isolated world. Navigation destroys it. Never fall back to the page JS realm.
          JSONObject world = J.obj("frameId",frame.getString("id"),"worldName","PocketChatForm");
          source.executeDevToolsMethod("Page.createIsolatedWorld", world.toString(), (created,data) -> main.post(() -> {
            if (destroyed || source != browser || generation != pageGeneration || !url.equals(activePage())) return;
            try {
              if (!created) { showBanner(reject); return; }
              int contextId = new JSONObject(data).getInt("executionContextId");
              String otp = "";
              if (!item.totpSecret.isEmpty()) {
                TotpGenerator.Result totp = TotpGenerator.generate(item.totpSecret, System.currentTimeMillis());
                if (totp != null) otp = totp.code;
              }
              String js = LinkEvents.fillScript(url, item, otp);
              JSONObject command = J.obj("expression", js, "contextId", contextId,
                  "returnByValue",true, "silent",true, "includeCommandLineAPI",false);
              source.executeDevToolsMethod("Runtime.evaluate", command.toString(), (done,value) -> main.post(() -> {
                if (destroyed || source != browser || generation != pageGeneration) return;
                boolean filled = false;
                try { filled = done && new JSONObject(value).getJSONObject("result").optBoolean("value"); }
                catch (Exception ignored) {}
                showBanner(filled ? "已填入可见字段，请核对后手动提交" : reject);
              }));
            } catch (Exception ignored) { showBanner(reject); }
          }));
        } catch (Exception ignored) { showBanner(reject); }
      }));
    } catch (RuntimeException ignored) { showBanner(reject); }
  }

  private void pushBackToPc() {
    if (mirrorOnly) {
      showBanner("镜像只读模式默认不主动覆盖电脑端；如需接力请在首页选择「从电脑接力」。");
      return;
    }
    showBanner("正在提取实时 Cookie 并加密回传至电脑…");
    long generation = loadGeneration;
    exportLiveCookies(capture -> {
      if (destroyed || generation != loadGeneration) return;
      if (!(capture instanceof CookieCapture.Success)) {
        showBanner("实时 Cookie 采集失败，未回传");
        return;
      }
      try {
        SessionSnapshot.Committed committed = save(snapshot(), (CookieCapture.Success) capture);
        LumaLinkManager.pushCommitted(this, syncUuid, committed, (ok, val, msg) -> {
          if (!destroyed && generation == loadGeneration) showBanner(msg);
        });
      } catch (Exception failure) { showBanner("实时状态保存失败，未回传"); }
    });
  }

  private interface CookieCallback { void onCookies(CookieCapture capture); }

  private void exportLiveCookies(CookieCallback callback) {
    CefriumBrowser source = browser;
    if (source == null) { callback.onCookies(new CookieCapture.Failure()); return; }
    java.util.concurrent.atomic.AtomicBoolean complete = new java.util.concurrent.atomic.AtomicBoolean();
    Runnable timeout = () -> {
      if (complete.compareAndSet(false, true)) callback.onCookies(new CookieCapture.Failure());
    };
    main.postDelayed(timeout, 3500);
    try {
      source.executeDevToolsMethod("Network.getAllCookies", "{}", (ok, result) -> main.post(() -> {
        if (!complete.compareAndSet(false, true)) return;
        main.removeCallbacks(timeout);
        callback.onCookies(CookieCapture.parse(ok && source == browser, result));
      }));
    } catch (RuntimeException err) { main.removeCallbacks(timeout); timeout.run(); }
  }

  private void persistStateAndClose(java.util.concurrent.CompletableFuture<String> done) {
    long generation = loadGeneration;
    exportLiveCookies(capture -> {
      if (destroyed || generation != loadGeneration || (done != null && done.isDone())) {
        if (done != null) done.complete(null);
        return;
      }
      try {
        if (!(capture instanceof CookieCapture.Success)) {
          if (done != null) throw new IOException();
          if (!saveBeforeLeaving()) return;
        } else {
          SessionSnapshot.Committed committed = save(snapshot(), (CookieCapture.Success) capture);
          if (done != null && !done.complete(committed.json)) return;
        }
        committedExit = true;
        finish();
      } catch (Exception failure) {
        if (done != null) done.complete(null);
        showBanner("实时 Cookie 采集或保存失败，未交接");
      }
    });
  }

  private void persistAndFinish() {
    persistStateAndClose(null);
  }

  private void handleBackPress() {
    if (browser != null && browser.canGoBack()) {
      resetPageBanner();
      browser.goBack();
    } else {
      persistAndFinish();
    }
  }

  @Override protected void onAppearanceChanged() {
    super.onAppearanceChanged();
    if (inboxCapsule != null) styleInboxCapsule();
  }

  private void styleInboxCapsule() {
    // Keep literal surface/ink pairs together. tone() maps #1e293b to the primary text role.
    boolean dark = AppAppearance.dark();
    boolean warm = AppAppearance.warm();
    int fill = dark ? 0xff1e2430 : warm ? 0xfff5ece0 : 0xffeaf3ff;
    int stroke = dark ? 0xff80808c : warm ? 0xff89715b : 0xff797984;
    int ink = dark ? 0xfff5f7fa : warm ? 0xff1c1712 : 0xff111827;
    GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(dp(16));
    card.setColor(fill);
    card.setStroke(dp(1), stroke);
    inboxCapsule.setBackground(card);
    inboxLabel.setTextColor(ink);
    int action = warm ? 0xff8c4918 : 0xff0068d9;
    for (Button button : new Button[]{pushBtn, openInboxBtn}) {
      GradientDrawable surface = new GradientDrawable();
      surface.setCornerRadius(dp(18));
      surface.setColor(action);
      button.setBackgroundTintList(null);
      button.setBackground(surface);
      button.setTextColor(0xffffffff);
    }
    for (Button button : secondaryButtons) {
      GradientDrawable surface = new GradientDrawable();
      surface.setCornerRadius(dp(18));
      surface.setStroke(dp(1), stroke);
      surface.setColor(button == closeInboxBtn ? fill : dark ? 0xff2a2a2f : warm ? 0xfff3ece1 : 0xfff2f3f7);
      button.setBackgroundTintList(null);
      button.setBackground(surface);
      button.setTextColor(ink);
    }
  }

  private void refreshScopedInboxCapsule() {
    if (destroyed || syncUuid.isEmpty() || inboxCapsule == null) return;
    LumaLinkProtocol.InboxItem item = SyncedWorkbenchStore.latestForEnv(syncUuid);
    activeInboxItem = item;
    if (item == null) {
      inboxCapsule.setVisibility(View.GONE);
      return;
    }
    styleInboxCapsule();
    String display = item.title.isEmpty() ? item.content : item.title;
    if (display.length() > 38) display = display.substring(0, 38) + "…";
    String labelText = "来自电脑 · " + display;
    inboxLabel.setText(labelText);
    inboxCapsule.setVisibility(View.VISIBLE);
  }

  private void openActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    if (item == null) return;
    if ("url".equals(item.kind) || BrowserAddressPolicy.allowed(item.content)) {
      navigateUserInput(item.content);
    } else {
      showBanner("来自电脑的定向文本：" + item.content);
    }
    dismissActiveInboxItem();
  }

  private void dismissActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    activeInboxItem = null;
    if (inboxCapsule != null) inboxCapsule.setVisibility(View.GONE);
    if (item != null && !syncUuid.isEmpty()) {
      SyncedWorkbenchStore.dismissForEnv(syncUuid, item.id);
    }
  }

  private void resetPageBanner() {
    showBanner(mirrorOnly ? "镜像只读模式默认不主动覆盖电脑端。" : "");
  }

  private void showBanner(String msg) {
    if (msg == null || msg.trim().isEmpty()) {
      statusBanner.setVisibility(View.GONE);
    } else {
      statusBanner.setText(msg.trim());
      statusBanner.setVisibility(View.VISIBLE);
    }
  }

  private void teardownSession() {
    if (browser != null) {
      try { browser.onPause(); } catch (RuntimeException ignored) {}
      browser = null;
    }
    for (Tab tab : tabs) if (tab.view != null) {
      try { tab.view.close(); } catch (RuntimeException ignored) {}
    }
    tabs.clear();
    activeTab = null;
    profile = null;
    if (tunnel != null) {
      tunnel.close();
      tunnel = null;
    }
    webContainer.removeAllViews();
  }

  @Override protected void onResume() {
    super.onResume();
    if (inboxCapsule != null) styleInboxCapsule();
    refreshScopedInboxCapsule();
    if (browser != null) {
      try { browser.onResume(); } catch (RuntimeException ignored) {}
    }
  }

  @Override protected void onPause() {
    saveBeforeLeaving();
    if (browser != null) {
      try { browser.onPause(); } catch (RuntimeException ignored) {}
    }
    if (profile != null) {
      try { profile.getCookieManager().flush(() -> {}); } catch (RuntimeException ignored) {}
    }
    super.onPause();
  }

  @Override protected void onDestroy() {
    destroyed = true;
    SyncedWorkbenchStore.removeInboxListener(inboxListener);
    if (!syncUuid.isEmpty()) {
      if (LIVE.remove(syncUuid, this)) SyncedWorkbenchStore.unregisterLiveTab(syncUuid, loadGeneration);
    }
    teardownSession();
    io.shutdownNow();
    super.onDestroy();
  }
}
