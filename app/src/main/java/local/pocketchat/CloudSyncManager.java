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

  private static <T> void submit(Config config, Callable<T> job, ResultCallback<T> callback) {
    submit(WORKER, job, callback, config);
  }

  private static <T> void submit(ExecutorService pool, Callable<T> job, ResultCallback<T> callback, Config owned) {
    enqueue(pool, () -> {
      try {
        T result = job.call();
        MAIN.post(() -> callback.onResult(true, result, ""));
      } catch (SyncedPayloadSlots.Incomplete | RestorePlan.RetryRequired | CloudSyncClient.Conflict | BundleLimits.TooLarge failure) {
        MAIN.post(() -> callback.onResult(false, null, failure.getMessage()));
      } catch (Exception ignored) {
        // Transport errors can contain URLs, account names or response bodies.
        MAIN.post(() -> callback.onResult(false, null, "操作失败，请检查 HTTPS 地址、权限、独立口令与快照完整性"));
      } finally { if (owned != null) owned.close(); }
    }, () -> {
      if (owned != null) owned.close();
      callback.onResult(false, null, "云同步繁忙，请稍后重试");
    });
  }

  static void readSettings(Context context, ResultCallback<CloudSyncStore> callback) {
    Context app = Profiles.global(context);
    submit(SETTINGS, () -> CloudSyncStore.load(app), callback, null);
  }

  static void testConnection(Context context, Config config, ResultCallback<TestResult> callback) {
    Context app = Profiles.global(context);
    submit(config, () -> {
      TestResult result = new TestResult(new CloudSyncClient(config).testConnection());
      CloudSyncStore old = CloudSyncStore.load(app);
      if (old != null) old.config.close();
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
    String summary = ("upload".equals(direction) ? "已加密上传" : "fallback".equals(direction) ? "当前快照校验失败，已恢复上一份备份" : "已拉取合并") + " · " + count + " 个环境";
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
        if (state == null || !state.config.autoSyncEnabled || !state.config.endpointUrl.startsWith("https://")) return;
        String base=bases(app).getString(binding(state.config),"");
        if("conflict".equals(base)||base.startsWith("repair/"))return;
        upload(app, state.config);
        synchronized (CloudSyncManager.class) {
          if (GENERATION.get() == stamp) app.getSharedPreferences("cloud-changes", 0).edit().remove("dirty").apply();
        }
      } catch (Exception unavailable) {
        if (state == null) return;
        try {
          new CloudSyncStore(state.config, state.lastSyncAtMs, state.lastDirection,
              unavailable instanceof CloudSyncClient.Conflict || unavailable instanceof SyncedPayloadSlots.Incomplete ? unavailable.getMessage() : "自动同步暂未成功，将在下次变更或回到前台重试").save(app);
          LumaLinkManager.notifyListeners();
        } catch (Exception ignored) {}
      } finally { if (state != null) state.config.close(); }
    }, () -> { if (GENERATION.get() == stamp) retryDirty(app); }), DEBOUNCE, 15_000L);
  }

  static void retryDirty(Context context) {
    if (context.getSharedPreferences("cloud-changes", 0).getBoolean("dirty", false)) changed(context);
  }

  static void uploadSnapshotNow(Context context, Config config, ResultCallback<SyncOutcome> callback) {
    Context app = Profiles.global(context);
    submit(config, () -> upload(app, config), callback);
  }

  private static String binding(Config config){
    return Sha256.hash(J.arr(config.provider, config.endpointUrl, config.basePath, config.bucket,
          config.username, config.accessKeyId, config.region).toString());
  }
  private static android.content.SharedPreferences bases(Context app){
    return Profiles.global(app).getSharedPreferences("cloud-merge-bases",0);
  }
  private static void saveBase(Context app,Config config,String base)throws IOException{
    if(!bases(app).edit().putString(binding(config),base).commit())throw new IOException("无法记录云端同步版本");
  }

  private static SyncOutcome upload(Context app, Config config) throws Exception {
    if (pending(new SecretStore(app)) != null) throw new RestorePlan.RetryRequired("pending", 0);
    CloudSyncClient client = new CloudSyncClient(config);
    String base=bases(app).getString(binding(config),"");
    if("conflict".equals(base))throw new CloudSyncClient.Conflict();
    client.requireBase(base);
    JSONArray envs = new JSONArray();
    for (JSONObject env : SyncedEnvironmentCatalog.get(app).loadAllPayloads()) envs.put(env);
    SyncedWorkbenchStore.Snapshot board = SyncedWorkbenchStore.loadChecked(app);
    JSONObject bundle = J.obj("schema", LumaLinkProtocol.SCHEMA_BUNDLE_V2,
        "exportedAtMs", System.currentTimeMillis(), "environments", envs,
        "vault", SyncedVaultStore.toJsonArray(SyncedVaultStore.loadAllIncludingTombstones(app)),
        "workbench", LumaLinkProtocol.buildWorkbenchSyncParams(board.memos, board.cloudBookmarks, board.webTools));
    try {
      var info=client.uploadSnapshot(bundle,"PocketChat Android",LumaLinkNode.localNodeIdOrEmpty());
      saveBase(app,config,CloudSyncClient.version(info));
      return record(app,config,info,"upload",envs.length());
    } catch(CloudSyncClient.Conflict conflict){
      saveBase(app,config,"conflict");
      throw conflict;
    }
  }

  private static final String JOURNAL = "cloud-restore-journal", STAGE = "cloud-restore-stage";

  private static JSONObject pending(SecretStore store) throws Exception {
    try (SensitiveBytes value = new SensitiveBytes(store.get(JOURNAL))) {
      if (value.bytes == null) return null;
      JSONObject cursor = new JSONObject(new String(value.bytes, java.nio.charset.StandardCharsets.UTF_8));
      return "Committed".equals(cursor.getString("status")) ? null : cursor;
    }
  }

  private static void persist(SecretStore store, String key, JSONObject value) throws Exception {
    try (SensitiveBytes data = new SensitiveBytes(value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))) {
      store.put(key, data.bytes);
    }
  }

  static void pullAndMergeSnapshotNow(Context context, Config config, ResultCallback<SyncOutcome> callback) {
    Context app = Profiles.global(context);
    submit(config, () -> {
      SecretStore store = new SecretStore(app);
      JSONObject cursor = pending(store);
      String binding = binding(config);
      JSONObject bundle;
      CloudSyncClient.Manifest manifest;
      boolean fallback;
      String id;
      if (cursor == null) {
        CloudSyncClient client = new CloudSyncClient(config);
        bundle = client.downloadAndVerifySnapshot();
        manifest = client.lastManifest;
        fallback = client.recoveredPrevious;
        id = UUID.randomUUID().toString();
      } else {
        id = cursor.getString("restoreId");
        try (SensitiveBytes data = new SensitiveBytes(store.get(STAGE))) {
          JSONObject staged = new JSONObject(new String(data.bytes, java.nio.charset.StandardCharsets.UTF_8));
          if (!binding.equals(staged.getString("binding")) || !id.equals(staged.getString("restoreId")))
            throw new RestorePlan.RetryRequired("请使用原云端配置", cursor.getInt("next"));
          bundle = staged.getJSONObject("bundle");
          fallback = staged.getBoolean("fallback");
          manifest = CloudSyncClient.Manifest.decode(staged.getString("manifest").getBytes(java.nio.charset.StandardCharsets.UTF_8));
          if (fallback) manifest = manifest.previous;
        }
      }
      RestorePlan plan = new RestorePlan(id, bundle);
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
      // Validate all local inputs before the first mutation. Each commit rechecks current revisions.
      for (JSONObject env : plan.environments) {
        JSONObject old = catalog.verifiedLocal(env.getString("syncUuid"));
        if (old != null && RestorePlan.shouldApply(old, env))
          BundleLimits.checkRaw(LumaLinkProtocol.preserveDesktopFingerprint(old, env).toString());
      }
      var mergedVault = LumaLinkProtocol.mergeVaultEntries(SyncedVaultStore.loadAllIncludingTombstones(app), plan.vault);
      BundleLimits.checkRaw(SyncedVaultStore.toJsonArray(mergedVault.merged).toString());
      if (plan.board != null) SyncedWorkbenchStore.validateMerge(app, plan.board);
      if (cursor == null) {
        persist(store, STAGE, J.obj("restoreId", id, "binding", binding, "bundle", bundle, "fallback", fallback,
            "manifest", new String(manifest.encode(), java.nio.charset.StandardCharsets.UTF_8)));
        cursor = plan.cursor(0, "Prepared");
        persist(store, JOURNAL, cursor);
      }
      RESTORING.set(true);
      try {
        plan.commit(cursor.getInt("next"), value -> persist(store, JOURNAL, value), new RestorePlan.Target() {
          public void vault(List<LumaLinkProtocol.SyncVaultEntry> entries) throws Exception {
            SyncedVaultStore.mergeFromRemote(app, entries);
          }
          public void environment(JSONObject env) throws Exception { catalog.mergeCloudPayload(env); }
          public void workbench(JSONObject board) throws Exception {
            SyncedWorkbenchStore.mergeFromRemote(app,
                LumaLinkProtocol.parseSyncMemos(board.optJSONArray("memos")),
                LumaLinkProtocol.parseSyncCloudBookmarks(board.optJSONArray("cloudBookmarks")),
                LumaLinkProtocol.parseSyncWebTools(board.optJSONArray("webTools")));
          }
        });
      } finally { RESTORING.remove(); }
      saveBase(app,config,CloudSyncClient.restoreBase(manifest,fallback));
      try { store.remove(STAGE); } catch (Exception ignored) { /* Committed journal supersedes stale stage. */ }
      return record(app, config, manifest, fallback ? "fallback" : "pull", plan.environments.size());
    }, callback);
  }
}
