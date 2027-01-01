package local.pocketchat;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import com.cefrium.CefriumBrowser;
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

  final Handler main = new Handler(Looper.getMainLooper());
  private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "synced-browser-io");
    t.setDaemon(true);
    return t;
  });

  String syncUuid = "";
  private boolean mirrorOnly;
  SyncedEnvironmentCatalog.Record record;
  private boolean hasPayload;
  boolean initialized, paused;
  private long intentTicket;
  static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
  private Runnable setupTimeout, setupFrame;
  private final List<Runnable> captureTimeouts = new ArrayList<>();
  CefriumProfile profile;
  private LumaProxyTunnel tunnel;
  final SyncedBrowserChrome chrome = new SyncedBrowserChrome(this);
  final SyncedBrowserTabs tabs = new SyncedBrowserTabs(this);
  static final class Tab {
    String url, title = "";
    final long id = GENERATIONS.incrementAndGet();
    long used;
    byte[] navigation;
    CefriumBrowser view;
    Tab(String url) { this.url = url; }
  }

  private static final java.util.concurrent.atomic.AtomicLong GENERATIONS = new java.util.concurrent.atomic.AtomicLong();
  volatile long loadGeneration;
  private boolean committedExit;
  private SyncedBrowserSession.Exit localExit;
  private AlertDialog discardDialog;
  private String payloadToken="";
  private long loadedRevision;
  volatile boolean destroyed;
  private final Runnable refreshInbox = chrome::refreshScopedInboxCapsule;
  private final SyncedWorkbenchStore.InboxListener inboxListener = scope -> {
    if (destroyed || syncUuid.isEmpty()) return;
    if (syncUuid.equals(scope)) {
      main.removeCallbacks(refreshInbox);
      main.post(refreshInbox);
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
    chrome.buildChrome();
    SyncedWorkbenchStore.addInboxListener(inboxListener);
    loadIntentTarget(getIntent());
  }

  @Override protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    loadIntentTarget(intent);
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
          if(tabs.browser!=null && BrowserEpoch.reusable(intent.getBooleanExtra("freshHandoff",false),
              mirrorOnly==intent.getBooleanExtra(EXTRA_MIRROR_ONLY,false),loadedRevision,latest.revision,
              payloadToken,latest.payloadToken,record.preferPcTunnel==latest.preferPcTunnel &&
              record.peerNodeId.equals(latest.peerNodeId))){
            setIntent(intent);
            String next=intent.getStringExtra(EXTRA_OPEN_URL);
            if(next!=null&&BrowserAddressPolicy.allowed(next))tabs.appendTab(next);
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
    chrome.clearInbox();
    loadGeneration = GENERATIONS.incrementAndGet();
    tabs.pageGeneration++;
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
        SyncedBrowserTarget target = new SyncedBrowserTarget(this, uuid, explicitUrl, handoff, payload, owner);
        boolean stored = payload != null;
        main.post(() -> {
          if (destroyed || isFinishing() || generation != loadGeneration) return;
          record = owner;
          payloadToken=owner==null?"":owner.payloadToken;
          loadedRevision=owner==null?0:owner.revision;
          hasPayload = stored;
          showTarget(target.start, target.urls, target.selected, target.standard, target.mode, target.headers);
        });
      } catch (SyncedBrowserTarget.InvalidRoute invalid) {
        main.post(() -> { if (!destroyed && generation == loadGeneration) showBanner("独立代理配置无效，已阻止直连"); });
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
    chrome.titleView.setText(headerTitle);
    if (mirrorOnly) {
      showBanner("镜像只读模式：当前电脑端可能也在使用此环境，请注意同 Cookie 撞号风险。");
    } else {
      showBanner("");
    }
    tabs.restore(startUrl, urls, selected);
    chrome.addressInput.setText(startUrl);
    chrome.refreshScopedInboxCapsule();
    setupTunnelAndBrowser(startUrl, standard, mode, headers);
  }

  private void setupTunnelAndBrowser(String startUrl, JSONObject std, SyncedBrowserSession.Cookies mode,
      List<String[]> headers) {
    long generation = loadGeneration;
    String uuid = syncUuid;
    SyncedEnvironmentCatalog.Record record = this.record;
    chrome.routePill.setText("正在建立安全线路…");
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
        chrome.routePill.setText(readyBadge);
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
        @Override void nextFrame(Runnable step) {
          setupFrame = () -> {
            setupFrame = null;
            if (current()) step.run();
          };
          chrome.webContainer.postOnAnimation(setupFrame);
        }
        @Override void scheduleTimeout(Runnable task) {
          setupTimeout = task;
          main.postDelayed(task, 5000);
        }
        @Override void cancelTimeout(Runnable task) {
          if (setupTimeout == task) setupTimeout = null;
          main.removeCallbacks(task);
        }
        @Override void showFailure(String reason) {
          chrome.routePill.setText("线路已关闭");
          showBanner(reason);
        }
        @Override void ready() {
          STORAGE.execute(() -> {
            try {
              var latest = SyncedEnvironmentCatalog.get(SyncedBrowserActivity.this).find(uuid);
              if (latest == null || !version.equals(latest.payloadToken))
                throw new IOException("接力载荷已变更");
              if (mode != SyncedBrowserSession.Cookies.KEEP)
                getSharedPreferences(SyncedBrowserTarget.COOKIE_VERSIONS, 0).edit().putString(uuid, version).apply();
              main.post(() -> { if (current()) finishSetup(startUrl); });
            } catch (Exception unavailable) {
              main.post(() -> { if (current()) failed("环境已变更或不可用，请重新打开"); });
            }
          });
        }
      }.start(mode, headers);
    } catch (Exception | LinkageError err) {
      teardownSession();
      chrome.routePill.setText("线路已关闭");
      showBanner("独立 Chromium 启动失败，请重试");
    }
  }

  private void finishSetup(String start) {
    getIntent().removeExtra("freshHandoff");
    initialized = true;
    String uuid = syncUuid;
    boolean handoff = !mirrorOnly;
    STORAGE.execute(() -> SyncedEnvironmentCatalog.get(this).markOpened(uuid, handoff));
    tabs.publishTabs();
    tabs.attachAndLoadBrowser(start);
  }

  static final class TabName {
    final long id;
    final String title;
    final boolean active;
    TabName(Tab tab, boolean active) {
      id=tab.id; title=tab.title.isEmpty()?tab.url:tab.title; this.active=active;
    }
  }
  List<TabName> tabNames() { return tabs.tabNames(); }
  void switchTabById(long id) { tabs.switchTabById(id); }
  void closeTabById(long id) { tabs.closeTabById(id); }
  int activeIndex() { return tabs.activeIndex(); }
  void switchTab(int i) { tabs.switchTab(i); }
  void closeTab(int i) { tabs.closeTab(i); }

  @Override public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    tabs.trimForPressure(SyncedBrowserSession.hotTabLimit(level, paused));
  }

  @Override public void onLowMemory() { super.onLowMemory(); tabs.trimForPressure(1); }

  void openOnPc() {
    if (record == null || tabs.activePage().isEmpty()) {
      showBanner("网页仍在加载，请稍后重试");
      return;
    }
    long generation = loadGeneration;
    LumaLinkManager.openUrlOnPc(this, record.peerNodeId, syncUuid, tabs.currentUrl,
        (ok, value, message) -> { if (!destroyed && generation == loadGeneration) showBanner(message); });
  }

  private void persistAsync(CookieCapture.Success capture, Consumer<SessionSnapshot.Committed> done) {
    tabs.flushPublish();
    SessionSnapshot request = tabs.snapshot();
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
    if(!initialized||tabs.browser==null){after.run();return;}
    SessionSnapshot now = tabs.snapshot();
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
        SessionSnapshot latest=tabs.snapshot();
        if(latest.activeIndex!=now.activeIndex||!latest.tabs.equals(now.tabs))saveBeforeLeaving(after);
        else after.run();
      });
    });
  }

  void openSyncedVault() {
    DeviceLinkComposeSheets.showSyncedVaultSheet(this, syncUuid);
  }

  boolean canFill(LumaLinkProtocol.SyncVaultEntry item) {
    return !LinkEvents.formOrigin(tabs.activePage(), item).isEmpty();
  }

  void fillVisibleFields(LumaLinkProtocol.SyncVaultEntry item) {
    SyncedBrowserFill.fill(this, item);
  }

  void pushBackToPc() {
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
    CefriumBrowser source = tabs.browser;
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
        if (destroyed || source != tabs.browser) { callback.onCookies(new CookieCapture.Failure()); return; }
        STORAGE.execute(() -> {
          CookieCapture capture = CookieCapture.parse(ok, result);
          main.post(() -> callback.onCookies(source == tabs.browser ? capture : new CookieCapture.Failure()));
        });
      }));
    } catch (RuntimeException err) { main.removeCallbacks(timeout); timeout.run(); }
  }

  private void persistStateAndClose(CompletableFuture<String> remote, BooleanSupplier authorized) {
    long intent = intentTicket, generation = loadGeneration, active = tabs.activation;
    String uuid = syncUuid, token = payloadToken;
    SessionSnapshot before = tabs.snapshot();
    BooleanSupplier current = () -> !destroyed && !isFinishing() && intent == intentTicket
        && generation == loadGeneration && LIVE.get(uuid) == this && authorized.getAsBoolean();
    SyncedBrowserSession.Exit exit = new SyncedBrowserSession.Exit(remote, current) {
      private boolean ownerValid = true;
      @Override void save(CookieCapture.Success capture, Consumer<SessionSnapshot.Committed> saved) {
        persistAsync(capture, saved);
      }
      @Override boolean unchanged() {
        return ownerValid && profile != null && active == tabs.activation && before.tabs.equals(tabs.snapshot().tabs);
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

  void persistAndFinish() {
    if (localExit != null || discardDialog != null || isFinishing()) return;
    if (!initialized || tabs.browser == null) { closeSession(); return; }
    persistStateAndClose(null, () -> true);
  }

  private void handleBackPress() {
    if (tabs.browser != null && tabs.browser.canGoBack()) {
      resetPageBanner();
      tabs.browser.goBack();
    } else {
      persistAndFinish();
    }
  }

  @Override protected void onAppearanceChanged() {
    super.onAppearanceChanged();
    chrome.styleInboxCapsule();
  }

  void resetPageBanner() {
    showBanner(mirrorOnly ? "镜像只读模式默认不主动覆盖电脑端。" : "");
  }

  void showBanner(String msg) { chrome.showBanner(msg); }

  private void teardownSession() {
    if (setupFrame != null) {
      chrome.webContainer.removeCallbacks(setupFrame);
      setupFrame = null;
    }
    if (setupTimeout != null) {
      main.removeCallbacks(setupTimeout);
      setupTimeout = null;
    }
    tabs.clear();
    initialized = false;
    profile = null;
    if (tunnel != null) {
      tunnel.close();
      tunnel = null;
    }
  }

  @Override protected void onResume() {
    super.onResume();
    paused = false;
    tabs.cancelIdleTrim();
    chrome.styleInboxCapsule();
    chrome.refreshScopedInboxCapsule();
    if (tabs.browser != null) {
      try { tabs.browser.onResume(); } catch (RuntimeException ignored) {}
    }
  }

  @Override protected void onPause() {
    paused = true;
    tabs.scheduleIdleTrim();
    if (localExit == null && discardDialog == null) saveBeforeLeaving(() -> {});
    if (tabs.browser != null) {
      try { tabs.browser.onPause(); } catch (RuntimeException ignored) {}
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
    // Fail pending captures before teardown. Keep queued tunnel disposal and storage completions.
    while (!captureTimeouts.isEmpty()) {
      Runnable timeout = captureTimeouts.get(captureTimeouts.size() - 1);
      main.removeCallbacks(timeout);
      timeout.run();
    }
    teardownSession();
    record = null;
    main.removeCallbacks(refreshInbox);
    chrome.clearInbox();
    io.shutdownNow();
    super.onDestroy();
  }
}
