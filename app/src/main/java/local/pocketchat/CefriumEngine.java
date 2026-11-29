package local.pocketchat;

import android.content.Context;
import android.os.Looper;
import com.cefrium.Cefrium;
import com.cefrium.CefriumProfile;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Owns the single embedded Chromium (Cefrium 0.22.0) engine in the main process. */
final class CefriumEngine {
  static final String PROVIDER_PACKAGE = "com.cefrium.embedded";
  private static final Map<EnvironmentSpec.Identity, Set<Runnable>> LIVE_SESSIONS = new HashMap<>();

  private CefriumEngine() {}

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
    ChromiumProfileCleanup.holdEngine(global);
    Cefrium.setComponentUpdatesEnabled(false);
    Cefrium.setNetworkTimeQueriesEnabled(false);
    Cefrium.setDrmPreprovisioningAtStartupEnabled(false);
    if (Cefrium.areComponentUpdatesEnabled()
        || Cefrium.areNetworkTimeQueriesEnabled()
        || Cefrium.isDrmPreprovisioningAtStartupEnabled()) {
      throw new IOException("Chromium 的后台联网阻断设置未生效");
    }
    File dataDir = ChromiumProfileCleanup.dataDirectory(global);
    if (!dataDir.exists() && !dataDir.mkdirs()) {
      throw new IOException("无法创建 Chromium 数据目录");
    }
    Cefrium.setDataDirectory(dataDir);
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

  /** Must be invoked on the main thread in the main process. */
  static boolean deleteLiveProfile(Context context, EnvironmentSpec.Identity older) throws IOException {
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
    ChromiumRuntime active = ChromiumRuntime.owner(older.slot);
    if (active != null) active.close();
    File expected = ChromiumProfileCleanup.profileDirectory(context, older);
    if (!Cefrium.isInitialized()) {
      EnvironmentBrowserData.erase(expected);
      return Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS);
    }
    String name = profileName(older);
    CefriumProfile profile = CefriumProfile.get(name);
    File actual = profile.getDirectory();
    if (actual != null && !Files.isSymbolicLink(expected.toPath())) {
      File canonicalActual = actual.getCanonicalFile();
      if (!expected.getCanonicalFile().equals(canonicalActual)) return false;
    }
    if (!CefriumProfile.delete(name)) {
      if (Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS)) return true;
      return false;
    }
    return Files.notExists(expected.toPath(), LinkOption.NOFOLLOW_LINKS);
  }
}
