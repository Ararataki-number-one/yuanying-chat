package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import local.pocketchat.LumaLinkManager.ResultCallback;
import local.pocketchat.CloudSyncClient.Config;

final class CloudSyncManager {
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  // Snapshot mutation and config publication must stay ordered. Sealed reads are atomic
  // and can return the last committed settings while an upload is waiting on the network.
  private static final ExecutorService WORKER = serial("cloud-snapshots");
  private static final ExecutorService SETTINGS = serial("cloud-settings");

  private static ExecutorService serial(String name) {
    ThreadPoolExecutor pool = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), r -> new Thread(r, name));
    pool.allowCoreThreadTimeOut(true);
    return pool;
  }

  private static void enqueue(ExecutorService pool, Runnable task, Runnable busy) {
    try {
      pool.execute(task);
    } catch (RejectedExecutionException full) {
      MAIN.post(busy);
    }
  }

  static class TestResult {
    final CloudSyncClient.Manifest manifest;
    TestResult(CloudSyncClient.Manifest manifest) { this.manifest = manifest; }
  }

  static final class SyncOutcome extends TestResult {
    final String summary;
    SyncOutcome(CloudSyncClient.Manifest manifest, String summary) {
      super(manifest);
      this.summary = summary;
    }
  }

  private static <T> void submit(Callable<T> job, ResultCallback<T> callback) {
    submit(WORKER, job, callback);
  }

  private static <T> void submit(ExecutorService pool, Callable<T> job, ResultCallback<T> callback) {
    enqueue(pool, () -> {
      try {
        T result = job.call();
        MAIN.post(() -> callback.onResult(true, result, ""));
      } catch (Exception ignored) {
        // Transport errors can contain URLs, account names or response bodies.
        MAIN.post(() -> callback.onResult(false, null, "操作失败，请检查 HTTPS 地址、权限、独立口令与快照完整性"));
      }
    }, () -> callback.onResult(false, null, "云同步繁忙，请稍后重试"));
  }

  static void readSettings(Context context, ResultCallback<CloudSyncStore> callback) {
    Context app = Profiles.global(context);
    submit(SETTINGS, () -> CloudSyncStore.load(app), callback);
  }

  static void testConnection(Context context, Config config, ResultCallback<TestResult> callback) {
    Context app = Profiles.global(context);
    submit(() -> {
      TestResult result = new TestResult(new CloudSyncClient(config).testConnection());
      CloudSyncStore old = CloudSyncStore.load(app);
      boolean same = old != null && old.config.provider.equals(config.provider)
          && old.config.endpointUrl.equals(config.endpointUrl) && old.config.basePath.equals(config.basePath)
          && old.config.bucket.equals(config.bucket) && old.config.username.equals(config.username);
      new CloudSyncStore(config, same ? old.lastSyncAtMs : 0, same ? old.lastDirection : "",
          same ? old.lastSummary : "").save(app);
      LumaLinkManager.notifyListeners();
      return result;
    }, callback);
  }

  private static SyncOutcome record(Context app, Config config, CloudSyncClient.Manifest manifest,
      String direction, int count) throws Exception {
    String summary = ("upload".equals(direction) ? "已加密上传" : "已拉取合并") + " · " + count + " 个环境";
    new CloudSyncStore(config, System.currentTimeMillis(), direction, summary).save(app);
    LumaLinkManager.notifyListeners();
    return new SyncOutcome(manifest, summary);
  }

  private static final java.util.concurrent.atomic.AtomicLong GENERATION = new java.util.concurrent.atomic.AtomicLong();
  private static final ThreadLocal<Boolean> RESTORING = new ThreadLocal<>();
  private static final Object DEBOUNCE = new Object();

  static synchronized void changed(Context context) {
    if (Boolean.TRUE.equals(RESTORING.get())) return;
    Context app = Profiles.global(context).getApplicationContext();
    long stamp = GENERATION.incrementAndGet();
    app.getSharedPreferences("cloud-changes", 0).edit().putBoolean("dirty", true).apply();
    MAIN.removeCallbacksAndMessages(DEBOUNCE);
    MAIN.postDelayed(() -> enqueue(WORKER, () -> {
      if (GENERATION.get() != stamp) return;
      CloudSyncStore state = null;
      try {
        state = CloudSyncStore.load(app);
        if (state != null && state.config.autoSyncEnabled && state.config.endpointUrl.startsWith("https://"))
          upload(app, state.config);
        synchronized (CloudSyncManager.class) {
          if (GENERATION.get() == stamp) app.getSharedPreferences("cloud-changes", 0).edit().remove("dirty").apply();
        }
      } catch (Exception unavailable) {
        if (state == null) return;
        try {
          new CloudSyncStore(state.config, state.lastSyncAtMs, state.lastDirection,
              "自动同步暂未成功，将在下次变更或回到前台重试").save(app);
          LumaLinkManager.notifyListeners();
        } catch (Exception ignored) {}
      }
    }, () -> { if (GENERATION.get() == stamp) retryDirty(app); }), DEBOUNCE, 15_000L);
  }

  static void retryDirty(Context context) {
    if (context.getSharedPreferences("cloud-changes", 0).getBoolean("dirty", false)) changed(context);
  }

  static void uploadSnapshotNow(Context context, Config config, ResultCallback<SyncOutcome> callback) {
    Context app = Profiles.global(context);
    submit(() -> upload(app, config), callback);
  }

  private static SyncOutcome upload(Context app, Config config) throws Exception {
    CloudSyncClient client = new CloudSyncClient(config);
    JSONArray envs = new JSONArray();
    for (JSONObject env : SyncedEnvironmentCatalog.get(app).loadAllPayloads()) envs.put(env);
    SyncedWorkbenchStore.Snapshot board = SyncedWorkbenchStore.loadLocalSnapshot(app);
    JSONObject bundle = J.obj("schema", LumaLinkProtocol.SCHEMA_BUNDLE_V2,
        "exportedAtMs", System.currentTimeMillis(), "environments", envs,
        "vault", SyncedVaultStore.toJsonArray(SyncedVaultStore.loadAllIncludingTombstones(app)),
        "workbench", LumaLinkProtocol.buildWorkbenchSyncParams(board.memos, board.cloudBookmarks, board.webTools));
    return record(app, config, client.uploadSnapshot(bundle, "PocketChat Android"), "upload", envs.length());
  }

  static void pullAndMergeSnapshotNow(Context context, Config config, ResultCallback<SyncOutcome> callback) {
    Context app = Profiles.global(context);
    submit(() -> {
      CloudSyncClient client = new CloudSyncClient(config);
      JSONObject bundle = client.downloadAndVerifySnapshot();
      JSONArray rows = bundle.getJSONArray("environments");
      List<JSONObject> envs = new ArrayList<>();
      List<LumaLinkProtocol.SyncVaultEntry> vault = new ArrayList<>();
      collectVault(bundle, vault);
      for (int i = 0; i < rows.length(); i++) {
        JSONObject raw = rows.getJSONObject(i);
        collectVault(raw, vault);
        envs.add(LumaLinkProtocol.normalizeSyncedEnvPayload(raw));
      }
      JSONObject board = bundle.has("workbench") ? bundle.getJSONObject("workbench") : null;
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
      RESTORING.set(true);
      try {
        if (!vault.isEmpty()) SyncedVaultStore.mergeFromRemote(app, vault);
        for (JSONObject env : envs) catalog.mergeCloudPayload(env);
        if (board != null) {
          SyncedWorkbenchStore.mergeFromRemote(app,
              LumaLinkProtocol.parseSyncMemos(board.optJSONArray("memos")),
              LumaLinkProtocol.parseSyncCloudBookmarks(board.optJSONArray("cloudBookmarks")),
              LumaLinkProtocol.parseSyncWebTools(board.optJSONArray("webTools")));
        }
      } finally { RESTORING.remove(); }
      return record(app, config, client.lastManifest, "pull", envs.size());
    }, callback);
  }

  private static void collectVault(JSONObject source, List<LumaLinkProtocol.SyncVaultEntry> target)
      throws JSONException, IOException {
    if (!source.has("vault")) return;
    JSONArray rows = source.getJSONArray("vault");
    List<LumaLinkProtocol.SyncVaultEntry> items = SyncedVaultStore.fromJsonArray(rows);
    if (items.size() != rows.length()) throw new IOException("Invalid vault");
    target.addAll(items);
  }
}
