package local.pocketchat;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumChromeClient;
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
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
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
 *       or synced standard proxy. Direct mode is limited to environments without a configured route.</li>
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
  private boolean hasPayload, initialized, paused;
  private long intentTicket, activation;
  private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
  private Runnable setupTimeout;
  private final List<Runnable> captureTimeouts = new ArrayList<>();
  private final Runnable reap = CefriumEngine::reapIdleRenderers;
  private CefriumProfile profile;
  private CefriumBrowser browser;
  private LumaProxyTunnel tunnel;
  private static final class Tab {
    String url, title = "";
    final long id = GENERATIONS.incrementAndGet();
    long used;
    byte[] navigation;
    CefriumBrowser view;
    Tab(String url) { this.url = url; }
  }

  private final List<Tab> tabs = new ArrayList<>();
  private Tab activeTab;
  private static final java.util.concurrent.atomic.AtomicLong GENERATIONS = new java.util.concurrent.atomic.AtomicLong();
  private volatile long loadGeneration;
  private int pageGeneration;
  private boolean committedExit;
  private SyncedBrowserSession.Exit localExit;
  private AlertDialog discardDialog;
  private String payloadToken="";
  private long loadedRevision;
  private static final String COOKIE_VERSIONS="synced-cookie-versions";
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
    return releaseForPcHandoffBlocking(syncUuid, () -> true);
  }

  static String releaseForPcHandoffBlocking(String syncUuid, String node, long epoch) throws IOException {
    PeerAccess.require(node, epoch);
    return releaseForPcHandoffBlocking(syncUuid, () -> PeerAccess.valid(node, epoch));
  }

  private static String releaseForPcHandoffBlocking(String syncUuid, BooleanSupplier authorized) throws IOException {
    SyncedBrowserActivity act = LIVE.get(syncUuid.trim());
    if (act == null) return null;
    long generation = act.loadGeneration;
    CompletableFuture<String> result = new CompletableFuture<>();
    act.main.post(() -> {
      if (act.destroyed || act.isFinishing() || generation != act.loadGeneration || LIVE.get(syncUuid) != act
          || !authorized.getAsBoolean() || result.isDone()) {
        result.complete(null);
        return;
      }
      act.persistStateAndClose(result, authorized);
    });
    try {
      String json = result.get(5, TimeUnit.SECONDS);
      if (json != null) return json;
    } catch (InterruptedException e) { result.cancel(false); Thread.currentThread().interrupt(); }
    catch (Exception failed) { result.cancel(false); }
    throw new IOException("实时 Cookie 采集或保存失败，未交接");
  }

  static void launch(Context host, String syncUuid, boolean mirrorOnly, String initialUrl) {
    launch(host,syncUuid,mirrorOnly,initialUrl,false);
  }

  public static void launch(Context host,String syncUuid,boolean mirrorOnly,String initialUrl,boolean handoff){
    if (host == null || syncUuid == null || syncUuid.trim().isEmpty()) return;
    Intent intent = new Intent(host, SyncedBrowserActivity.class)
        .putExtra(EXTRA_SYNC_UUID, syncUuid.trim()).putExtra("freshHandoff",handoff)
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
    cancelLocalExit();
    if (intent == null) { finish(); return; }
    String targetUuid = intent.getStringExtra(EXTRA_SYNC_UUID);
    if (targetUuid == null || targetUuid.trim().isEmpty()) { finish(); return; }
    long ticket = ++intentTicket;
    if(syncUuid.equals(targetUuid.trim()) && record!=null){
      String uuid=syncUuid;
      STORAGE.execute(()->{
        var latest=SyncedEnvironmentCatalog.get(this).find(uuid);
        main.post(()->{
          if(destroyed||isFinishing()||ticket!=intentTicket)return;
          if(latest==null){finish();return;}
          if(browser!=null && BrowserEpoch.reusable(intent.getBooleanExtra("freshHandoff",false),
              mirrorOnly==intent.getBooleanExtra(EXTRA_MIRROR_ONLY,false),loadedRevision,latest.revision,
              payloadToken,latest.payloadToken,record.preferPcTunnel==latest.preferPcTunnel &&
              record.peerNodeId.equals(latest.peerNodeId))){
            setIntent(intent);
            String next=intent.getStringExtra(EXTRA_OPEN_URL);
            if(next!=null&&BrowserAddressPolicy.allowed(next))appendTab(next);
          } else if(!payloadToken.equals(latest.payloadToken)||intent.getBooleanExtra("freshHandoff",false)){
            openTarget(intent,uuid);
          } else saveBeforeLeaving(()->{if(ticket==intentTicket&&!destroyed&&!isFinishing())openTarget(intent,uuid);});
        });
      });
      return;
    }
    saveBeforeLeaving(() -> {
      if (ticket == intentTicket && !destroyed && !isFinishing()) openTarget(intent, targetUuid.trim());
    });
  }

  private void openTarget(Intent intent, String targetUuid) {
    setIntent(intent);
    if (!syncUuid.isEmpty()) {
      SyncedWorkbenchStore.unregisterLiveTab(syncUuid, loadGeneration);
      LIVE.remove(syncUuid, this);
      teardownSession();
    }
    loadGeneration = GENERATIONS.incrementAndGet();
    pageGeneration++;
    committedExit = false;
    syncUuid = targetUuid.trim();
    mirrorOnly = intent.getBooleanExtra(EXTRA_MIRROR_ONLY, false);
    String explicitUrl = intent.getStringExtra(EXTRA_OPEN_URL);
    boolean handoff = intent.getBooleanExtra("freshHandoff", false);
    LIVE.put(syncUuid, this);

    record = null;
    hasPayload = initialized = false;
    String uuid = syncUuid;
    long generation = loadGeneration;
    STORAGE.execute(() -> {
      try {
        SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(this);
        var opened=catalog.forOpening(uuid);
        var owner=opened.owner;
        JSONObject payload=opened.payload;
        List<String> urls = new ArrayList<>();
        JSONObject saved = payload == null ? null : payload.optJSONObject("tabs");
        JSONArray rows = saved == null ? null : saved.optJSONArray("urls");
        int selected = -1;
        for (int i=0; rows != null && i<rows.length(); i++) {
          String url = rows.optString(i, "");
          if (!BrowserAddressPolicy.allowed(url)) continue;
          if (i == saved.optInt("activeIndex")) selected = urls.size();
          urls.add(url);
        }
        int index = selected;
        String start = resolveStartUrl(explicitUrl, payload, owner);
        List<String[]> headers = new ArrayList<>();
        var versions = getSharedPreferences(COOKIE_VERSIONS, 0);
        var mode = SyncedBrowserSession.plan(handoff, payload != null && owner != null,
            owner == null ? "" : owner.payloadToken, versions.getString(uuid, null));
        // Persist before mutating the profile. A failed handoff must never turn into a merge on retry.
        if (handoff && !versions.edit().putString(uuid, SyncedBrowserSession.REPLACING).commit())
          throw new IOException("无法记录接力状态");
        if (mode != SyncedBrowserSession.Cookies.KEEP) {
          for (var cookie : LumaLinkProtocol.syncCookiesToEntries(payload.optJSONArray("cookies"))) {
            String url = BrowserCookieCodec.targetUrl(cookie), line = BrowserCookieCodec.toSetCookieHeader(cookie);
            if (url.isEmpty() || line.isEmpty()) throw new IOException("Cookie 格式无效");
            headers.add(new String[]{url, line});
          }
        }
        JSONObject net = payload == null ? null : payload.optJSONObject("network");
        JSONObject standard = net == null ? null : net.optJSONObject("standard");
        if ((payload != null && !payload.isNull("network") && net == null)
            || (net != null && !net.isNull("standard") && (standard == null || standard.length() == 0))) {
          main.post(()->{if(generation==loadGeneration&&!destroyed)showBanner("独立代理配置无效，已阻止直连");});
          return;
        }
        boolean stored = payload != null;
        main.post(() -> {
          if (destroyed || isFinishing() || generation != loadGeneration) return;
          record = owner;
          payloadToken=owner==null?"":owner.payloadToken;
          loadedRevision=owner==null?0:owner.revision;
          hasPayload = stored;
          showTarget(start, urls, index, standard, mode, headers);
        });
      } catch (Exception failed) {
        main.post(() -> { if (!destroyed && generation == loadGeneration) showBanner("无法读取同步环境，请重试"); });
      }
    });
  }

  private void showTarget(String startUrl, List<String> urls, int selected, JSONObject standard,
      SyncedBrowserSession.Cookies mode, List<String[]> headers) {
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
    currentUrl = startUrl;
    currentPageTitle = record.name;
    tabs.clear();
    activeTab = null;
    for (int i=0; i<urls.size(); i++) {
      String url = urls.get(i);
      Tab tab = new Tab(url);
      tabs.add(tab);
      if (url.equals(startUrl) && (activeTab == null || i == selected)) activeTab = tab;
    }
    if (activeTab == null) { activeTab = new Tab(startUrl); tabs.add(activeTab); }
    addressInput.setText(startUrl);
    refreshScopedInboxCapsule();
    setupTunnelAndBrowser(startUrl, standard, mode, headers);
  }

  private static String resolveStartUrl(String explicitUrl, JSONObject payload, SyncedEnvironmentCatalog.Record record) {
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

  private void setupTunnelAndBrowser(String startUrl, JSONObject std, SyncedBrowserSession.Cookies mode,
      List<String[]> headers) {
    long generation = loadGeneration;
    String uuid = syncUuid;
    SyncedEnvironmentCatalog.Record record = this.record;
    routePill.setText("正在建立安全线路…");
    io.execute(() -> {
      LumaProxyTunnel createdTunnel = null;
      String badge;
      boolean preferPc = record != null && record.preferPcTunnel;
      LumaLinkStore.TrustedPeer peer = LumaLinkManager.resolvePeerFor(this, record != null ? record.peerNodeId : "");
      try { CefriumEngine.prepare(this); }
      catch (IOException unavailable) {
        main.post(() -> { if (!destroyed && generation == loadGeneration) showBanner("浏览器目录准备失败"); });
        return;
      }

      if (preferPc && peer != null) {
        try {
          LumaLinkNode.ensureStartedBlocking(this);
          android.content.Context app = Profiles.global(this).getApplicationContext();
          createdTunnel = LumaProxyTunnel.startPcTunnel((host, port, session) ->
              LumaLinkNode.openProxyStreamBlocking(app, peer, uuid, host, port, session));
          String geo = record != null ? record.geoSummary() : "";
          badge = "电脑同 IP 隧道 · " + peer.name + (geo.isEmpty() ? "" : " · " + geo);
        } catch (IOException e) {
          createdTunnel = null;
          badge = "电脑隧道暂不可用";
        }
      } else {
        badge = "";
      }

      if (createdTunnel == null && std != null && std.length()>0) {
        try {
          createdTunnel = LumaProxyTunnel.startStandardProxy(std);
          badge = "独立同步代理 · " + std.optString("scheme", "http").toUpperCase(java.util.Locale.ROOT) + " " + std.optString("host", "");
        } catch (IOException ignored) {
          createdTunnel = null;
        }
      }
      if (createdTunnel == null && (preferPc || (std!=null && std.length()>0))) {
        main.post(()->{if(!destroyed && generation==loadGeneration)showBanner("代理线路不可用，已阻止直连，请检查电脑配对或代理设置");});
        return;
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
        initCefriumAndInjectCookies(startUrl, mode, headers);
      });
    });
  }

  private void initCefriumAndInjectCookies(String startUrl, SyncedBrowserSession.Cookies mode,
      List<String[]> headers) {
    long generation = loadGeneration, ticket = intentTicket;
    String uuid = syncUuid, version = payloadToken;
    try {
      CefriumEngine.ensureInitialized(this);
      profile = CefriumProfile.get(SyncedEnvironmentCatalog.profileNameFor(uuid));
      profile.setWebRtcIpHandlingPolicy(CefriumWebRtcIpPolicy.DISABLE_NON_PROXIED_UDP);
      new SyncedBrowserSession.Setup(this::teardownSession) {
        @Override boolean current() {
          return !destroyed && !isFinishing() && generation == loadGeneration && ticket == intentTicket
              && LIVE.get(uuid) == SyncedBrowserActivity.this;
        }
        @Override boolean applyProxy() {
          return tunnel == null
              ? profile.setProxy(CefriumProxyMode.SYSTEM, "")
              : profile.setProxy(CefriumProxyMode.FIXED, tunnel.cefriumProxyRule());
        }
        @Override void clear(Consumer<Integer> done) { profile.getCookieManager().removeAllCookies(done); }
        @Override void set(String url, String line, Consumer<Boolean> done) {
          profile.getCookieManager().setCookie(url, line, done);
        }
        @Override void flush(Runnable done) { profile.getCookieManager().flush(done); }
        @Override void post(Runnable step) { main.post(step); }
        @Override void nextFrame(Runnable step) { webContainer.postOnAnimation(step); }
        @Override void scheduleTimeout(Runnable task) {
          setupTimeout = task;
          main.postDelayed(task, 5000);
        }
        @Override void cancelTimeout(Runnable task) {
          if (setupTimeout == task) setupTimeout = null;
          main.removeCallbacks(task);
        }
        @Override void showFailure(String reason) {
          routePill.setText("线路已关闭");
          showBanner(reason);
        }
        @Override void ready() {
          STORAGE.execute(() -> {
            try {
              var latest = SyncedEnvironmentCatalog.get(SyncedBrowserActivity.this).find(uuid);
              if (latest == null || !version.equals(latest.payloadToken))
                throw new IOException("接力载荷已变更");
              if (mode != SyncedBrowserSession.Cookies.KEEP)
                getSharedPreferences(COOKIE_VERSIONS, 0).edit().putString(uuid, version).apply();
              main.post(() -> { if (current()) finishSetup(startUrl); });
            } catch (Exception unavailable) {
              main.post(() -> { if (current()) failed("环境已变更或不可用，请重新打开"); });
            }
          });
        }
      }.start(mode, headers);
    } catch (Exception | LinkageError err) {
      teardownSession();
      routePill.setText("线路已关闭");
      showBanner("独立 Chromium 启动失败，请重试");
    }
  }

  private void finishSetup(String start) {
    getIntent().removeExtra("freshHandoff");
    initialized = true;
    String uuid = syncUuid;
    boolean handoff = !mirrorOnly;
    STORAGE.execute(() -> SyncedEnvironmentCatalog.get(this).markOpened(uuid, handoff));
    publishTabs();
    attachAndLoadBrowser(start);
  }

  private void attachAndLoadBrowser(String startUrl) {
    if (profile == null) return;
    Tab tab = activeTab;
    if (tab == null) return;
    long generation = loadGeneration;
    tab.used = ++activation;
    boolean fresh = tab.view == null;
    trimHot((paused ? 2 : 3) - (fresh ? 1 : 0));
    if (fresh) {
      tab.view = CefriumBrowser.createWithSurface(this, profile);
      browser = tab.view;
      try {
        browser.setDarkMode(AppAppearance.webDark());
        browser.setBackgroundColor(ReferenceUi.canvasBg());
        browser.setDialogActivity(this);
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
          if (destroyed || owner != tab.view || generation != loadGeneration || tab != activeTab) return;
          progressBar.setProgress(value);
          progressBar.setVisibility(value > 0 && value < 100 ? View.VISIBLE : View.GONE);
        }

        @Override public void onUrlChanged(CefriumBrowser source, String url) {
          main.post(() -> {
            if (destroyed || source != tab.view || generation != loadGeneration || url == null || !tabs.contains(tab)) return;
            tab.url = url;
            schedulePublish();
            if (tab != activeTab) return;
            pageGeneration++;
            if (!url.equals(currentUrl)) resetPageBanner();
            currentUrl = url;
            if (!addressInput.isFocused()) addressInput.setText(url);
          });
        }
        @Override public synchronized void onProgressChanged(CefriumBrowser source, int value) {
          if (destroyed || source != owner || generation != loadGeneration) return;
          latestProgress = value;
          if (!progressQueued) progressQueued = main.post(publishProgress);
        }
        @Override public void onLoadError(CefriumBrowser source, CefriumLoadError error) {
          if (error == null || BrowserStabilityPolicy.isIgnorableLoadError(error.getErrorCode())) return;
          main.post(() -> {
            if (!destroyed && generation == loadGeneration && source == tab.view && tab == activeTab) {
              showBanner(BrowserStabilityPolicy.describeLoadError(error.getErrorCode(), error.getDescription()));
            }
          });
        }
      });
      browser.setChromeClient(new CefriumChromeClient() {
        @Override public void onTitleChanged(CefriumBrowser source, String title) {
          main.post(() -> {
            if (destroyed || source != tab.view || generation != loadGeneration || record == null || !tabs.contains(tab)) return;
            if (title != null && !title.trim().isEmpty()) {
              tab.title = title.trim();
              schedulePublish();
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
    if (!paused) browser.onResume();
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
  private void schedulePublish() {
    if (!publishQueued && !destroyed) publishQueued = main.postDelayed(publishPending, 50);
  }

  private void cancelPublish() {
    if (publishQueued) main.removeCallbacks(publishPending);
    publishQueued = false;
  }

  private void publishTabs() {
    cancelPublish();
    if (record == null || destroyed || activeTab == null) return;
    List<LumaLinkProtocol.SyncedTabItem> rows = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) {
      if (BrowserAddressPolicy.allowed(tab.url))
        rows.add(new LumaLinkProtocol.SyncedTabItem(syncUuid,record.name,tab.title.isEmpty()?record.name:tab.title,
            tab.url, tab == activeTab));
    }
    SyncedWorkbenchStore.registerLiveTabs(syncUuid, loadGeneration, rows);
    tabButton.setText(getString(R.string.link_tab_count, tabs.size()));
    if (!record.peerNodeId.isEmpty()) LinkStream.emit("env","env_updated",record.peerNodeId);
  }

  static final class TabName {
    final long id;
    final String title;
    final boolean active;
    TabName(Tab tab, boolean active) {
      id=tab.id; title=tab.title.isEmpty()?tab.url:tab.title; this.active=active;
    }
  }
  List<TabName> tabNames() {
    List<TabName> names = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) names.add(new TabName(tab, tab == activeTab));
    return names;
  }

  void switchTabById(long id) {
    for (int i=0; i<tabs.size(); i++) if (tabs.get(i).id == id) { switchTab(i); return; }
  }
  void closeTabById(long id) {
    for (int i=0; i<tabs.size(); i++) if (tabs.get(i).id == id) { closeTab(i); return; }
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
    main.removeCallbacks(reap);
    main.postDelayed(reap,600);
  }

  @Override public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    // Once the UI is hidden under memory pressure, keep the selected renderer
    // and retain back/forward history for the other tabs via the normal snapshot path.
    int limit = TabHibernationPolicy.maxHotTabsForTrimLevel(level);
    trimHot(paused && limit < TabHibernationPolicy.MAX_HOT_TABS ? 1 : Math.min(paused ? 2 : 3, limit));
  }

  @Override public void onLowMemory() { super.onLowMemory(); trimHot(1); }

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
    if (!initialized || profile == null || i < 0 || i >= tabs.size()) return;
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
    if (!initialized || i < 0 || i >= tabs.size()) return;
    if (tabs.size() == 1) { persistAndFinish(); return; }
    Tab removed = tabs.remove(i);
    if (removed == activeTab) switchTab(Math.min(i,tabs.size()-1));
    retire(removed, false);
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
    List<String> urls = new ArrayList<>(tabs.size());
    for (Tab tab : tabs) urls.add(tab.url);
    return new SessionSnapshot(syncUuid, loadGeneration, urls, activeIndex());
  }

  private void persistAsync(CookieCapture.Success capture, java.util.function.Consumer<SessionSnapshot.Committed> done) {
    if (publishQueued) publishTabs();
    SessionSnapshot request = snapshot();
    String version=payloadToken;
    STORAGE.execute(() -> {
      SessionSnapshot.Committed result = null;
      try {
        if (request.generation == loadGeneration)
          result = SyncedEnvironmentCatalog.get(this).updateLiveBrowserState(request, capture,version);
      } catch (Exception failure) { /* Null results never acknowledge a handoff. */ }
      SessionSnapshot.Committed committed = result;
      main.post(() -> {
        if (destroyed || !request.owns(syncUuid, loadGeneration) || LIVE.get(syncUuid) != this) return;
        if (committed != null) loadedRevision=committed.revision;
        done.accept(committed);
      });
    });
  }

  private void saveBeforeLeaving(Runnable after) {
    if (committedExit || !hasPayload || tabs.isEmpty()) { after.run(); return; }
    if(!initialized||browser==null){after.run();return;}
    SessionSnapshot now = snapshot();
    exportLiveCookies(capture->{
      if(destroyed||!now.owns(syncUuid,loadGeneration))return;
      if(!(capture instanceof CookieCapture.Success)){
        showBanner("实时 Cookie 采集失败，未切换环境");
        return;
      }
      persistAsync((CookieCapture.Success)capture,result->{
        if(result==null){
          STORAGE.execute(()->{
            var latest=SyncedEnvironmentCatalog.get(this).find(now.syncUuid);
            main.post(()->{
              if(destroyed||!now.owns(syncUuid,loadGeneration))return;
              if(latest!=null&&!payloadToken.equals(latest.payloadToken))after.run();
              else showBanner("标签与 Cookie 保存失败，请重试");
            });
          });
          return;
        }
        SessionSnapshot latest=snapshot();
        if(latest.activeIndex!=now.activeIndex||!latest.tabs.equals(now.tabs))saveBeforeLeaving(after);
        else after.run();
      });
    });
  }

  private static boolean sameDocumentUrl(String first, String second) {
    int a = first.indexOf('#'), b = second.indexOf('#');
    int length = a < 0 ? first.length() : a;
    return length == (b < 0 ? second.length() : b) && first.regionMatches(0, second, 0, length);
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
    java.util.function.BooleanSupplier valid = () -> !destroyed && !paused && source == browser
        && generation == pageGeneration && url.equals(activePage());
    Runnable fail = () -> { if (valid.getAsBoolean()) showBanner(reject); };
    try {
      source.executeDevToolsMethod("Page.getFrameTree", "{}", (ok,raw) -> STORAGE.execute(() -> {
        try {
          if (!ok) throw new IOException();
          JSONObject frame = new JSONObject(raw).getJSONObject("frameTree").getJSONObject("frame");
          if (!sameDocumentUrl(url, frame.getString("url"))) throw new IOException();
          String world = J.obj("frameId",frame.getString("id"),"worldName","PocketChatForm").toString();
          main.post(() -> {
            if (!valid.getAsBoolean()) return;
            try {
              source.executeDevToolsMethod("Page.createIsolatedWorld", world, (created,data) -> STORAGE.execute(() -> {
                try {
                  if (!created) throw new IOException();
                  int contextId = new JSONObject(data).getInt("executionContextId");
                  long stamp = System.currentTimeMillis();
                  TotpGenerator.Result totp = item.totpSecret.isEmpty() ? null : TotpGenerator.generate(item.totpSecret, stamp);
                  String js = LinkEvents.fillScript(url, item, totp == null ? "" : totp.code);
                  String command = J.obj("expression",js,"contextId",contextId,"returnByValue",true,
                      "silent",true,"includeCommandLineAPI",false).toString();
                  main.post(() -> {
                    if (!valid.getAsBoolean()) return;
                    if (totp != null && HotPathPolicy.window(stamp,totp.periodSec) !=
                        HotPathPolicy.window(System.currentTimeMillis(),totp.periodSec)) { fail.run(); return; }
                    try {
                      source.executeDevToolsMethod("Runtime.evaluate", command, (done,value) -> STORAGE.execute(() -> {
                        try {
                          boolean filled = done && new JSONObject(value).getJSONObject("result").optBoolean("value");
                          main.post(() -> { if (valid.getAsBoolean()) showBanner(filled ? "已填入可见字段，请核对后手动提交" : reject); });
                        } catch (Exception invalid) { main.post(fail); }
                      }));
                    } catch (RuntimeException unavailable) { fail.run(); }
                  });
                } catch (Exception invalid) { main.post(fail); }
              }));
            } catch (RuntimeException unavailable) { fail.run(); }
          });
        } catch (Exception invalid) { main.post(fail); }
      }));
    } catch (RuntimeException unavailable) { fail.run(); }
  }

  private void pushBackToPc() {
    if (mirrorOnly) {
      showBanner("镜像只读模式默认不主动覆盖电脑端；如需接力请在首页选择「从电脑接力」。");
      return;
    }
    showBanner("正在提取实时 Cookie 并加密回传至电脑…");
    long generation = loadGeneration;
    long queued = PeerAccess.checkpoint();
    exportLiveCookies(capture -> {
      if (destroyed || generation != loadGeneration) return;
      if (!(capture instanceof CookieCapture.Success)) {
        showBanner("实时 Cookie 采集失败，未回传");
        return;
      }
      persistAsync((CookieCapture.Success) capture, committed -> {
        if (committed == null) { showBanner("实时状态保存失败，未回传"); return; }
        LumaLinkManager.pushCommitted(this, syncUuid, committed, queued, (ok, val, msg) -> {
          if (!destroyed && generation == loadGeneration) showBanner(msg);
        });
      });
    });
  }

  private interface CookieCallback { void onCookies(CookieCapture capture); }

  private void exportLiveCookies(CookieCallback callback) {
    CefriumBrowser source = browser;
    if (source == null) { callback.onCookies(new CookieCapture.Failure()); return; }
    // Both the timeout and the SDK completion run on main.
    Runnable timeout = new Runnable() {
      @Override public void run() {
        if (captureTimeouts.remove(this)) callback.onCookies(new CookieCapture.Failure());
      }
    };
    captureTimeouts.add(timeout);
    main.postDelayed(timeout, 3500);
    try {
      source.executeDevToolsMethod("Network.getAllCookies", "{}", (ok, result) -> main.post(() -> {
        if (!captureTimeouts.remove(timeout)) return;
        main.removeCallbacks(timeout);
        if (destroyed || source != browser) { callback.onCookies(new CookieCapture.Failure()); return; }
        STORAGE.execute(() -> {
          CookieCapture capture = CookieCapture.parse(ok, result);
          main.post(() -> callback.onCookies(source == browser ? capture : new CookieCapture.Failure()));
        });
      }));
    } catch (RuntimeException err) { main.removeCallbacks(timeout); timeout.run(); }
  }

  private void persistStateAndClose(CompletableFuture<String> remote, BooleanSupplier authorized) {
    long intent = intentTicket, generation = loadGeneration, active = activation;
    String uuid = syncUuid, token = payloadToken;
    SessionSnapshot before = snapshot();
    BooleanSupplier current = () -> !destroyed && !isFinishing() && intent == intentTicket
        && generation == loadGeneration && LIVE.get(uuid) == this && authorized.getAsBoolean();
    SyncedBrowserSession.Exit exit = new SyncedBrowserSession.Exit(remote, current) {
      private boolean ownerValid = true;
      @Override void save(CookieCapture.Success capture, Consumer<SessionSnapshot.Committed> saved) {
        persistAsync(capture, saved);
      }
      @Override boolean unchanged() {
        return ownerValid && profile != null && active == activation && before.tabs.equals(snapshot().tabs);
      }
      @Override void flush(Runnable done) {
        profile.getCookieManager().flush(() -> STORAGE.execute(() -> {
          boolean matches = false;
          try {
            var latest = SyncedEnvironmentCatalog.get(SyncedBrowserActivity.this).find(uuid);
            matches = latest != null && token.equals(latest.payloadToken);
          } catch (RuntimeException ignored) {}
          boolean valid = matches;
          main.post(() -> { ownerValid = valid; done.run(); });
        }));
      }
      @Override void close() { closeSession(); }
      @Override void rejected(String reason) { showBanner(reason + "，未交接"); }
      @Override void confirmDiscard(String reason, Runnable discard) {
        main.removeCallbacks(this);
        localExit = null;
        discardDialog = AppAppearance.dialog(SyncedBrowserActivity.this)
            .setTitle("退出当前环境？")
            .setMessage(reason + "。退出将放弃未保存的标签和 Cookie 更改，保留已保存的状态。")
            .setNegativeButton("留在当前页", null)
            .setPositiveButton("放弃并退出", (dialog, which) -> discard.run())
            .setOnDismissListener(dialog -> { if (discardDialog == dialog) discardDialog = null; })
            .show();
      }
    };
    if (remote == null) {
      localExit = exit;
      main.postDelayed(exit, 10000);
    }
    exportLiveCookies(exit::captured);
  }

  private void cancelLocalExit() {
    if (localExit != null) main.removeCallbacks(localExit);
    localExit = null;
    if (discardDialog != null) discardDialog.dismiss();
    discardDialog = null;
  }

  private void closeSession() {
    cancelLocalExit();
    committedExit = true;
    teardownSession();
    finish();
  }

  private void persistAndFinish() {
    if (localExit != null || discardDialog != null || isFinishing()) return;
    if (!initialized || browser == null) { closeSession(); return; }
    persistStateAndClose(null, () -> true);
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
    if (setupTimeout != null) {
      main.removeCallbacks(setupTimeout);
      setupTimeout = null;
    }
    cancelPublish();
    if (browser != null) {
      try { browser.onPause(); } catch (RuntimeException ignored) {}
      browser = null;
    }
    for (Tab tab : tabs) retire(tab, false);
    initialized = false;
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
    paused = false;
    if (inboxCapsule != null) styleInboxCapsule();
    refreshScopedInboxCapsule();
    if (browser != null) {
      try { browser.onResume(); } catch (RuntimeException ignored) {}
    }
  }

  @Override protected void onPause() {
    paused = true;
    trimHot(2);
    if (localExit == null && discardDialog == null) saveBeforeLeaving(() -> {});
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
    cancelLocalExit();
    SyncedWorkbenchStore.removeInboxListener(inboxListener);
    if (!syncUuid.isEmpty()) {
      if (LIVE.remove(syncUuid, this)) SyncedWorkbenchStore.unregisterLiveTab(syncUuid, loadGeneration);
    }
    // Complete any pending handoff as failed. Do not discard queued tunnel
    // cleanup or STORAGE completions by clearing the entire handler.
    while (!captureTimeouts.isEmpty()) {
      Runnable timeout = captureTimeouts.get(captureTimeouts.size() - 1);
      main.removeCallbacks(timeout);
      timeout.run();
    }
    teardownSession();
    record = null;
    activeInboxItem = null;
    io.shutdownNow();
    super.onDestroy();
  }
}
