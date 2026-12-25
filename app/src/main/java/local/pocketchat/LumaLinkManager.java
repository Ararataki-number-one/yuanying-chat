package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Main-app orchestrator for LumaBrowse × PocketChat Device Link (Phase 1).
 * Bridges background Iroh RPC operations with Compose UI refreshes safely on the main thread.
 */
final class LumaLinkManager {
  private LumaLinkManager() {}

  interface ResultCallback<T> {
    void onResult(boolean ok, T value, String message);
  }

  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final ExecutorService WORKER = Executors.newCachedThreadPool(r -> {
    Thread t = new Thread(r, "lumalink-worker");
    t.setDaemon(true);
    return t;
  });
  private static final CopyOnWriteArraySet<Runnable> LISTENERS = new CopyOnWriteArraySet<>();

  static void addListener(Runnable listener) {
    if (listener != null) LISTENERS.add(listener);
  }

  static void removeListener(Runnable listener) {
    if (listener != null) LISTENERS.remove(listener);
  }

  static void notifyListeners() {
    MAIN.post(() -> {
      for (Runnable r : LISTENERS) {
        try { r.run(); } catch (RuntimeException ignored) {}
      }
    });
  }

  /** Lazily starts the local Iroh endpoint if at least one PC peer is already paired (or requested explicitly). */
  static void ensureNodeStartedAsync(Context context, ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      try {
        String nodeId = LumaLinkNode.ensureStartedBlocking(app);
        notifyListeners();
        deliver(callback, true, nodeId, "");
      } catch (Exception e) {
        deliver(callback, false, "", e.getMessage() == null ? "节点启动失败" : e.getMessage());
      }
    });
  }

  static void startIfPaired(Context context) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      if (!LumaLinkStore.listTrustedPeers(app).isEmpty() && !LumaLinkNode.isStarted()) {
        try {
          LumaLinkNode.ensureStartedBlocking(app);
          notifyListeners();
        } catch (Exception ignored) {}
      }
    });
  }

  static void pairWithUri(Context context, String rawUri, ResultCallback<LumaLinkStore.TrustedPeer> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      try {
        LumaLinkStore.TrustedPeer peer = LumaLinkNode.pairWithUriBlocking(app, rawUri);
        notifyListeners();
        // Trigger immediate initial env.list + vault.sync in the background after pairing succeeds.
        try { syncPeerBlocking(app, peer); } catch (Exception ignored) {}
        notifyListeners();
        deliver(callback, true, peer, "已成功连接「" + peer.name + "」");
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, null, e.getMessage() == null ? "配对失败，请核对链接或网络" : e.getMessage());
      }
    });
  }

  static void syncAllPeers(Context context, ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      List<LumaLinkStore.TrustedPeer> peers = LumaLinkStore.listTrustedPeers(app);
      if (peers.isEmpty()) {
        deliver(callback, false, "", "尚未配对电脑");
        return;
      }
      int syncedEnvs = 0;
      int onlinePeers = 0;
      String lastError = "";
      for (LumaLinkStore.TrustedPeer peer : peers) {
        try {
          syncedEnvs += syncPeerBlocking(app, peer);
          onlinePeers++;
        } catch (Exception e) {
          lastError = e.getMessage() == null ? "电脑离线" : e.getMessage();
        }
      }
      notifyListeners();
      if (onlinePeers > 0) {
        deliver(callback, true, "", "同步完成 · 已更新 " + syncedEnvs + " 个电脑环境");
      } else {
        deliver(callback, false, "", lastError.isEmpty() ? "电脑当前离线，已展示本地加密缓存" : lastError);
      }
    });
  }

  static void syncVaultNow(Context context, ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      List<LumaLinkStore.TrustedPeer> peers = LumaLinkStore.listTrustedPeers(app);
      if (peers.isEmpty()) {
        deliver(callback, false, "", "尚未配对电脑");
        return;
      }
      LumaLinkStore.TrustedPeer peer = peers.get(0);
      try {
        LumaLinkProtocol.VaultMergeResult res = syncVaultWithPeerBlocking(app, peer);
        notifyListeners();
        String msg = "账号/2FA 同步完成（共 " + SyncedVaultStore.activeCount(app) + " 条"
            + (res.conflictCopyCount > 0 ? "，已保留 " + res.conflictCopyCount + " 个冲突副本" : "") + "）";
        deliver(callback, true, msg, msg);
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, "", e.getMessage() == null ? "同步失败，请确认电脑在线" : e.getMessage());
      }
    });
  }

  /** Executes {@code env.handoff_acquire} on the paired PC (closing PC tab + grabbing live CDP cookies), then updates local catalog. */
  static void acquireHandoffFromPc(Context context, String syncUuid, ResultCallback<SyncedEnvironmentCatalog.Record> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
      SyncedEnvironmentCatalog.Record rec = catalog.find(syncUuid);
      if (rec == null) {
        deliver(callback, false, null, "未找到对应电脑环境");
        return;
      }
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, rec.peerNodeId);
      if (peer == null) {
        deliver(callback, false, rec, "未绑定电脑，将使用本地加密缓存打开");
        return;
      }
      try {
        JSONObject resp = LumaLinkNode.rpcCallBlocking(
            app, peer, LumaLinkProtocol.METHOD_ENV_HANDOFF_ACQUIRE, J.obj("syncUuid", syncUuid));
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "电脑端接力失败") : "电脑端接力失败");
        }
        JSONObject result = resp.optJSONObject("result");
        JSONObject payload = LumaLinkProtocol.extractEnvPayload(result);
        if (payload != null) {
          catalog.upsertPayload(payload, peer.nodeId, false);
        }
        catalog.markOpened(syncUuid, true);
        SyncedEnvironmentCatalog.Record updated = catalog.find(syncUuid);
        notifyListeners();
        deliver(callback, true, updated, "已从电脑接力最新会话与标签");
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, rec, e.getMessage() == null ? "接力失败" : e.getMessage());
      }
    });
  }

  /** Pulls latest full payload for a single environment without closing the PC window (mirror/read-only open). */
  static void pullSingleEnv(Context context, String syncUuid, ResultCallback<SyncedEnvironmentCatalog.Record> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
      SyncedEnvironmentCatalog.Record rec = catalog.find(syncUuid);
      if (rec == null) {
        deliver(callback, false, null, "未找到对应电脑环境");
        return;
      }
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, rec.peerNodeId);
      if (peer == null) {
        deliver(callback, true, rec, "");
        return;
      }
      try {
        JSONObject resp = LumaLinkNode.rpcCallBlocking(
            app, peer, LumaLinkProtocol.METHOD_ENV_PULL, J.obj("syncUuid", syncUuid));
        if (resp.optBoolean("ok", false)) {
          JSONObject result = resp.optJSONObject("result");
          JSONObject payload = LumaLinkProtocol.extractEnvPayload(result);
          if (payload != null) {
            catalog.upsertPayload(payload, peer.nodeId, rec.pcRunning);
          }
        }
        SyncedEnvironmentCatalog.Record updated = catalog.find(syncUuid);
        notifyListeners();
        deliver(callback, true, updated, "");
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, rec, e.getMessage() == null ? "拉取最新数据失败，使用本地缓存" : e.getMessage());
      }
    });
  }

  /** Pushes updated cookies & tabs back to PC via {@code env.push} while guaranteeing {@code fingerprints.desktop} is untouched. */
  static void pushEnvToPc(Context context, String syncUuid, boolean handoff, ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(() -> {
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
      SyncedEnvironmentCatalog.Record rec = catalog.find(syncUuid);
      JSONObject payload = catalog.loadPayload(syncUuid);
      if (rec == null || payload == null) {
        deliver(callback, false, "", "暂无可回传的环境数据");
        return;
      }
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, rec.peerNodeId);
      if (peer == null) {
        deliver(callback, false, "", "尚未配对目标电脑");
        return;
      }
      try {
        JSONObject resp = LumaLinkNode.rpcCallBlocking(
            app, peer, LumaLinkProtocol.METHOD_ENV_PUSH,
            J.obj("syncUuid", syncUuid, "handoff", handoff, "payload", payload));
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "回传失败") : "回传失败");
        }
        notifyListeners();
        deliver(callback, true, "", "已加密回传最新 Cookie 与标签到「" + peer.name + "」");
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, "", e.getMessage() == null ? "电脑离线，更改已保存在本机" : e.getMessage());
      }
    });
  }

  static void unpairPeer(Context context, String nodeId) {
    LumaLinkStore.removeTrustedPeer(Profiles.global(context), nodeId);
    notifyListeners();
  }

  static LumaLinkStore.TrustedPeer resolvePeerFor(Context context, String preferredNodeId) {
    if (preferredNodeId != null && !preferredNodeId.trim().isEmpty()) {
      LumaLinkStore.TrustedPeer exact = LumaLinkStore.findPeer(context, preferredNodeId);
      if (exact != null) return exact;
    }
    List<LumaLinkStore.TrustedPeer> all = LumaLinkStore.listTrustedPeers(context);
    return all.isEmpty() ? null : all.get(0);
  }

  private static int syncPeerBlocking(Context app, LumaLinkStore.TrustedPeer peer) throws IOException {
    // 1. Probe device.info
    LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_DEVICE_INFO, new JSONObject());
    // 2. Fetch env.list
    JSONObject listResp = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_ENV_LIST, new JSONObject());
    if (!listResp.optBoolean("ok", false)) {
      JSONObject err = listResp.optJSONObject("error");
      throw new IOException(err != null ? err.optString("message", "读取电脑环境列表失败") : "读取电脑环境列表失败");
    }
    JSONObject result = listResp.optJSONObject("result");
    JSONArray envs = result != null ? result.optJSONArray("environments") : null;
    SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
    int synced = 0;
    if (envs != null) {
      for (int i = 0; i < envs.length(); i++) {
        JSONObject summary = envs.optJSONObject(i);
        if (summary == null) continue;
        String uuid = summary.optString("syncUuid", "").trim();
        if (uuid.isEmpty()) continue;
        SyncedEnvironmentCatalog.Record existing = catalog.find(uuid);
        long remoteRev = summary.optLong("revision", 0L);
        boolean running = summary.optBoolean("running", false);
        catalog.upsertSummaryFromPc(peer.nodeId, summary);
        // Pull full payload if new or remote revision advanced.
        if (existing == null || catalog.loadPayload(uuid) == null || remoteRev > existing.revision) {
          try {
            JSONObject pullResp = LumaLinkNode.rpcCallBlocking(
                app, peer, LumaLinkProtocol.METHOD_ENV_PULL, J.obj("syncUuid", uuid));
            if (pullResp.optBoolean("ok", false)) {
              JSONObject pullRes = pullResp.optJSONObject("result");
              JSONObject payload = LumaLinkProtocol.extractEnvPayload(pullRes);
              if (payload != null) {
                catalog.upsertPayload(payload, peer.nodeId, running);
              }
            }
          } catch (Exception ignored) {}
        }
        synced++;
      }
    }
    // 3. Best-effort vault.sync
    try { syncVaultWithPeerBlocking(app, peer); } catch (Exception ignored) {}
    return synced;
  }

  private static LumaLinkProtocol.VaultMergeResult syncVaultWithPeerBlocking(
      Context app, LumaLinkStore.TrustedPeer peer) throws IOException {
    List<LumaLinkProtocol.SyncVaultEntry> localAll = SyncedVaultStore.loadAllIncludingTombstones(app);
    JSONObject resp = LumaLinkNode.rpcCallBlocking(
        app, peer, LumaLinkProtocol.METHOD_VAULT_SYNC,
        J.obj("items", SyncedVaultStore.toJsonArray(localAll)));
    if (!resp.optBoolean("ok", false)) {
      JSONObject err = resp.optJSONObject("error");
      throw new IOException(err != null ? err.optString("message", "账号库同步失败") : "账号库同步失败");
    }
    JSONObject resObj = resp.optJSONObject("result");
    List<LumaLinkProtocol.SyncVaultEntry> remoteEntries =
        SyncedVaultStore.fromJsonArray(LumaLinkProtocol.extractVaultItems(resObj));
    return SyncedVaultStore.mergeFromRemote(app, remoteEntries);
  }

  private static <T> void deliver(ResultCallback<T> cb, boolean ok, T value, String msg) {
    if (cb == null) return;
    MAIN.post(() -> cb.onResult(ok, value, msg == null ? "" : msg));
  }
}
