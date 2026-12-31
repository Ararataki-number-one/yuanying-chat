package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.cefrium.Cefrium;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumProfile;
import com.cefrium.CefriumResourceInterceptor;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Owns the single embedded Chromium (Cefrium 0.22.0) engine in the main process. */
final class CefriumEngine {
  static final String PROVIDER_PACKAGE = "com.cefrium.embedded";
  private static final Map<EnvironmentSpec.Identity, Set<Runnable>> LIVE_SESSIONS = new HashMap<>();
  private static boolean prewarmScheduled;

  private CefriumEngine() {}

  private static final Object PREPARATION = new Object();
  private static volatile File prepared;
  private static final java.util.concurrent.ExecutorService PREWARM =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  static void prepare(Context context) throws IOException {
    HotPathPolicy.requireWorker(Looper.getMainLooper().getThread());
    synchronized (PREPARATION) {
      if (prepared != null) return;
      Context app = Profiles.global(context);
      if (!CefriumSetupProvider.isMainProcess(app)) throw new IOException("Chromium 进程不匹配");
      ChromiumProfileCleanup.holdEngine(app);
      File dir = ChromiumProfileCleanup.dataDirectory(app);
      if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建 Chromium 数据目录");
      prepared = ChromiumProfileCleanup.dataDirectory(app);
    }
  }

  /** Pre-warms Chromium 158 on an idle UI frame after cold start settles so opening a browser tab feels instant. */
  static void prewarmOnIdle(Context context) {
    if (context == null || Looper.myLooper() != Looper.getMainLooper()) return;
    if (prewarmScheduled || Cefrium.isInitialized()) return;
    final Context global = Profiles.global(context);
    if (!CefriumSetupProvider.isMainProcess(global)) return;
    prewarmScheduled = true;
    new Handler(Looper.getMainLooper()).postDelayed(() -> {
      if (Cefrium.isInitialized()) return;
      android.app.ActivityManager memory = global.getSystemService(android.app.ActivityManager.class);
      if (memory == null || memory.isLowRamDevice() || AppVisibility.snapshot().getInt("actualActivityStartedCount") == 0) {
        prewarmScheduled = false;
        return;
      }
      Looper.myQueue().addIdleHandler(() -> {
        PREWARM.execute(() -> {
          try { prepare(global); } catch (IOException unavailable) { return; }
          new Handler(Looper.getMainLooper()).post(() -> {
            try { if (!Cefrium.isInitialized() && AppVisibility.snapshot().getInt("actualActivityStartedCount") > 0) ensureInitialized(global); }
            catch (Exception | LinkageError ignored) {}
          });
        });
        return false;
      });
    }, 3000L);
  }

  static String profileName(EnvironmentSpec.Identity identity) {
    if (identity == null || identity.environmentId == null || identity.environmentId.isEmpty() || identity.generation < 0) {
      throw new IllegalArgumentException("无效的 Chromium 环境身份");
    }
    return "env-" + identity.environmentId + "-" + identity.generation;
  }

  static String chromiumVersion() {
    try {
      String version = Cefrium.getChromiumVersion();
      if (version != null && !version.trim().isEmpty()) return version.trim();
    } catch (RuntimeException | LinkageError ignored) {}
    return Cefrium.CHROMIUM_VERSION != null ? Cefrium.CHROMIUM_VERSION : "158.0.8127.18";
  }

  static String sdkVersion() {
    try {
      String version = Cefrium.getVersion();
      if (version != null && !version.trim().isEmpty()) return version.trim();
    } catch (RuntimeException | LinkageError ignored) {}
    return Cefrium.VERSION != null ? Cefrium.VERSION : "0.22.0";
  }

  static String providerVersion() {
    return "Chromium " + chromiumVersion() + " (Cefrium " + sdkVersion() + ")";
  }

  static String providerKey() {
    return PROVIDER_PACKAGE + "/" + chromiumVersion();
  }

  static synchronized boolean ensureInitialized(Context context) throws IOException {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("Chromium 内核必须在界面线程初始化");
    }
    Context global = Profiles.global(context);
    if (!CefriumSetupProvider.isMainProcess(global)) {
      throw new IOException("独立 Chromium 内核只能在主进程启动");
    }
    if (!CefriumSetupProvider.isReady()) {
      Cefrium.setupProcess(global);
    }
    if (Cefrium.isInitialized()) return true;
    File dataDir = prepared;
    if (dataDir == null) throw new IOException("Chromium 目录尚未就绪");
    Cefrium.setComponentUpdatesEnabled(false);
    Cefrium.setNetworkTimeQueriesEnabled(false);
    Cefrium.setDrmPreprovisioningAtStartupEnabled(false);
    if (Cefrium.areComponentUpdatesEnabled()
        || Cefrium.areNetworkTimeQueriesEnabled()
        || Cefrium.isDrmPreprovisioningAtStartupEnabled()) {
      throw new IOException("Chromium 的后台联网阻断设置未生效");
    }
    Cefrium.setDataDirectory(dataDir);
    // Run Chromium Viz/Skia GPU rasterization in its dedicated :privileged_process0 (matching Android Chrome)
    // to isolate EGL/Vulkan tile memory from App HWUI and prevent missing compositor tiles on fixed modals.
    Cefrium.setGpuProcessEnabled(true);
    Cefrium.setLibraryPrefetchEnabled(true);
    if (!Cefrium.initialize(global.getApplicationContext())) {
      throw new IOException("独立 Chromium 内核初始化失败");
    }
    return true;
  }

  static CefriumProfile profile(Context context, EnvironmentSpec.Identity identity) throws IOException {
    ensureInitialized(context);
    return CefriumProfile.get(profileName(identity));
  }

  static Runnable trackSession(EnvironmentSpec.Identity identity, Runnable closeBrowser) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("Chromium 会话追踪必须在界面线程调用");
    }
    LIVE_SESSIONS.computeIfAbsent(identity, unused -> new LinkedHashSet<>()).add(closeBrowser);
    return () -> {
      Set<Runnable> open = LIVE_SESSIONS.get(identity);
      if (open != null) {
        open.remove(closeBrowser);
        if (open.isEmpty()) LIVE_SESSIONS.remove(identity);
      }
    };
  }

  static final class DeleteOutcome {
    final boolean ok;
    final boolean deferredOnDisk;
    DeleteOutcome(boolean ok, boolean deferredOnDisk) {
      this.ok = ok;
      this.deferredOnDisk = deferredOnDisk;
    }
  }

  /** Enforces single-active-environment mode: closes every open browser session on other slots. */
  static void enforceSingleActiveSlot(int activeSlot) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("Chromium 单环境互斥必须在界面线程执行");
    }
    List<EnvironmentSpec.Identity> others = new ArrayList<>();
    for (EnvironmentSpec.Identity id : LIVE_SESSIONS.keySet()) {
      if (id != null && id.slot != activeSlot) others.add(id);
    }
    for (EnvironmentSpec.Identity id : others) {
      Set<Runnable> open = LIVE_SESSIONS.remove(id);
      if (open != null) {
        for (Runnable stop : new ArrayList<>(open)) {
          try { stop.run(); } catch (RuntimeException ignored) {}
        }
      }
    }
    ChromiumRuntime.stopOtherSlots(activeSlot);
    reapIdleRenderers();
  }

  /** Reclaims zero-frame idle Chromium renderer processes to reduce RAM pressure and GC jank. */
  private static boolean reapPosted;

  static void reapIdleRenderers() {
    if (Looper.myLooper() != Looper.getMainLooper() || reapPosted || !Cefrium.isInitialized()) return;
    // Activities and Application receive the same trim. Let surfaces detach first.
    reapPosted = true;
    new Handler(Looper.getMainLooper()).post(CefriumEngine::reapAfterDetach);
  }

  private static void reapAfterDetach() {
    reapPosted = false;
    try {
      if (Cefrium.isInitialized() && CefriumBrowser.zeroFrameRenderProcessCount() > 0) {
        CefriumBrowser.reapUnusedRenderers();
      }
    } catch (RuntimeException | LinkageError ignored) {}
  }

  /** Closes all live browser activities associated with a slot. Must run on the main thread. */
  static void closeSlotSessions(int slot) {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("Chromium 会话关闭必须在界面线程调用");
    }
    List<EnvironmentSpec.Identity> matching = new ArrayList<>();
    for (EnvironmentSpec.Identity id : LIVE_SESSIONS.keySet()) {
      if (id != null && id.slot == slot) matching.add(id);
    }
    for (EnvironmentSpec.Identity id : matching) {
      Set<Runnable> open = LIVE_SESSIONS.remove(id);
      if (open != null) {
        for (Runnable stop : new ArrayList<>(open)) {
          try { stop.run(); } catch (RuntimeException ignored) {}
        }
      }
    }
  }

  static boolean isPendingDeleteScheduled(File dataDir, String name) {
    if (dataDir == null || name == null || name.isEmpty()) return false;
    File pending = new File(dataDir, "pending-delete");
    if (!pending.isFile() || Files.isSymbolicLink(pending.toPath())) return false;
    try {
      for (String line : Files.readAllLines(pending.toPath(), StandardCharsets.UTF_8)) {
        if (name.equals(line.trim())) return true;
      }
    } catch (IOException ignored) {}
    return false;
  }

  /**
   * Deletes or schedules deletion for a retired Cefrium profile from a background/Binder thread.
   * Never blocks the main thread while waiting for asynchronous Chromium cookie/storage clears.
   */
  static DeleteOutcome deleteLiveProfileAsync(Context context, EnvironmentSpec.Identity older) throws IOException {
    if (Looper.myLooper() == Looper.getMainLooper()) {
      return deleteLiveProfileOnMain(context, older);
    }
    Handler main = new Handler(Looper.getMainLooper());
    AtomicReference<DeleteOutcome> outcomeRef = new AtomicReference<>(new DeleteOutcome(false, false));
    AtomicReference<CefriumProfile> wipeProfileRef = new AtomicReference<>();
    AtomicReference<IOException> errorRef = new AtomicReference<>();
    CountDownLatch stage1 = new CountDownLatch(1);
    main.post(() -> {
      try {
        DeleteOutcome outcome = deleteLiveProfileOnMain(context, older);
        outcomeRef.set(outcome);
        if (outcome.ok && outcome.deferredOnDisk && Cefrium.isInitialized()) {
          wipeProfileRef.set(CefriumProfile.get(profileName(older)));
        }
      } catch (IOException e) {
        errorRef.set(e);
      } catch (RuntimeException ignored) {
      } finally {
        stage1.countDown();
      }
    });
    try {
      stage1.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new DeleteOutcome(false, false);
    }
    if (errorRef.get() != null) throw errorRef.get();
    DeleteOutcome outcome = outcomeRef.get();
    CefriumProfile toWipe = wipeProfileRef.get();
    if (outcome.ok && outcome.deferredOnDisk && toWipe != null) {
      wipeLiveProfileData(main, toWipe);
      File dataDir = ChromiumProfileCleanup.dataDirectory(context);
      String name = profileName(older);
      if (!isPendingDeleteScheduled(dataDir, name)) {
        return new DeleteOutcome(false, false);
      }
    }
    return outcome;
  }

  private static void wipeLiveProfileData(Handler main, CefriumProfile profile) {
    CountDownLatch cookiesDone = new CountDownLatch(1);
    CountDownLatch sitesDone = new CountDownLatch(1);
    main.post(() -> {
      try {
        profile.getCookieManager().removeAllCookies(ignored -> {
          try {
            profile.getCookieManager().flush(cookiesDone::countDown);
          } catch (RuntimeException e) {
            cookiesDone.countDown();
          }
        });
      } catch (RuntimeException e) {
        cookiesDone.countDown();
      }
      try {
        profile.listSiteData(sites -> {
          if (sites == null || sites.isEmpty()) {
            sitesDone.countDown();
            return;
          }
          CountDownLatch perSite = new CountDownLatch(sites.size());
          for (CefriumProfile.SiteData item : sites) {
            if (item == null || item.site == null || item.site.isEmpty()) {
              perSite.countDown();
              continue;
            }
            try {
              profile.clearSiteData(item.site, perSite::countDown);
            } catch (RuntimeException e) {
              perSite.countDown();
            }
          }
          new Thread(() -> {
            try { perSite.await(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            sitesDone.countDown();
          }, "cefrium-site-wipe").start();
        });
      } catch (RuntimeException e) {
        sitesDone.countDown();
      }
    });
    try { cookiesDone.await(4, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    try { sitesDone.await(4, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
  }

  /** Must be invoked on the main thread in the main process. */
  static DeleteOutcome deleteLiveProfileOnMain(Context context, EnvironmentSpec.Identity older) throws IOException {
    if (Looper.myLooper() != Looper.getMainLooper()) {
      throw new IllegalStateException("Chromium 环境资料删除必须在界面线程执行");
    }
    ChromiumProfileCleanup.requireRetired(context, older);
    Set<Runnable> open = LIVE_SESSIONS.remove(older);
    if (open != null) {
      for (Runnable stop : new ArrayList<>(open)) {
        try { stop.run(); } catch (RuntimeException ignored) {}
      }
    }
    closeSlotSessions(older.slot);
    ChromiumRuntime active = ChromiumRuntime.owner(older.slot);
    if (active != null) active.close();
    File expected = ChromiumProfileCleanup.profileDirectory(context, older);
    if (!Cefrium.isInitialized()) {
      EnvironmentBrowserData.erase(expected);
      return new DeleteOutcome(Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS), false);
    }
    String name = profileName(older);
    CefriumProfile profile = CefriumProfile.get(name);
    File actual = profile.getDirectory();
    if (actual != null && !Files.isSymbolicLink(expected.toPath())) {
      File canonicalActual = actual.getCanonicalFile();
      if (!expected.getCanonicalFile().equals(canonicalActual)) return new DeleteOutcome(false, false);
    }
    try {
      profile.setResourceInterceptor(new CefriumResourceInterceptor() {
        @Override public boolean shouldBlockRequest(CefriumBrowser.ResourceRequest request) {
          return true;
        }
      });
    } catch (RuntimeException ignored) {}
    if (CefriumProfile.delete(name) || Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS)) {
      return new DeleteOutcome(Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS), false);
    }
    File dataDir = ChromiumProfileCleanup.dataDirectory(context);
    if (isPendingDeleteScheduled(dataDir, name)) {
      return new DeleteOutcome(true, true);
    }
    return new DeleteOutcome(false, false);
  }
}
