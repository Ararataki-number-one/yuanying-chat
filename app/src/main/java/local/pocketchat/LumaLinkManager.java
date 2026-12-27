package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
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
  private static final ExecutorService RPC = workers("lumalink-rpc", 6, 48);
  private static final ExecutorService TRANSFERS = workers("lumalink-transfer", 2, 12);

  private static ExecutorService workers(String name, int size, int capacity) {
    ThreadPoolExecutor pool = new ThreadPoolExecutor(size, size, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(capacity), r -> {
          Thread t = new Thread(r, name);
          t.setDaemon(true);
          return t;
        });
    pool.allowCoreThreadTimeOut(true);
    return pool;
  }

  private static void submit(ExecutorService pool, ResultCallback<?> callback, Runnable task) {
    LinkOperations.submit(pool,task,()->deliver(callback,false,null,"互联任务较多，请稍后重试"));
  }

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
    submit(RPC, callback, () -> {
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
    submit(RPC, null, () -> {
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
    submit(RPC, callback, () -> {
      try {
        LumaLinkStore.TrustedPeer peer = LumaLinkNode.pairWithUriBlocking(app, rawUri);
        MAIN.post(() -> LumaLinkKeepAliveService.reconcile(app));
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
    submit(RPC, callback, () -> {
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
    submit(RPC, callback, () -> {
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
    submit(RPC, callback, () -> {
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
        if(payload==null||!syncUuid.equals(payload.optString("syncUuid")))throw new IOException("接力载荷缺失或环境不匹配");
        catalog.upsertPayload(payload,peer.nodeId,false);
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
    submit(RPC, callback, () -> {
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
    push(context, syncUuid, handoff, null, callback);
  }

  static void pushCommitted(Context context, String uuid, SessionSnapshot.Committed saved, ResultCallback<String> callback) {
    push(context, uuid, false, saved, callback);
  }

  private static void push(Context context, String syncUuid, boolean handoff, SessionSnapshot.Committed saved,
      ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, callback, () -> {
      try {
        SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(app);
        SyncedEnvironmentCatalog.Record rec = catalog.find(syncUuid);
        JSONObject payload = saved == null ? catalog.loadPayload(syncUuid) : new JSONObject(saved.json);
        if (rec == null || payload == null || !syncUuid.equals(payload.optString("syncUuid"))
            || (saved != null && (!saved.peer.equals(rec.peerNodeId) || saved.revision != payload.optLong("revision")))) {
          deliver(callback, false, "", "暂无可回传的环境数据");
          return;
        }
        LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, rec.peerNodeId);
        if (peer == null) {
          deliver(callback, false, "", "尚未配对目标电脑");
          return;
        }
        JSONObject resp = LumaLinkNode.rpcCallBlocking(
            app, peer, LumaLinkProtocol.METHOD_ENV_PUSH,
            J.obj("syncUuid", syncUuid, "handoff", handoff, "payload", payload));
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "回传失败") : "回传失败");
        }
        notifyListeners();
        deliver(callback, true, "", (saved == null ? "已回传本地缓存到「" : "已回传实时 Cookie 与标签到「") + peer.name + "」");
      } catch (Exception e) {
        notifyListeners();
        deliver(callback, false, "", e.getMessage() == null ? "电脑离线，更改已保存在本机" : e.getMessage());
      }
    });
  }

  private static final ExecutorService MUTATIONS = Executors.newSingleThreadExecutor();
  static void mutate(Runnable change, Runnable complete) {
    MUTATIONS.execute(() -> {
      try { change.run(); MAIN.post(complete); }
      catch (RuntimeException unavailable) { notifyListeners(); }
    });
  }

  static void unpairPeer(Context context, String nodeId) {
    Context app = context.getApplicationContext();
    LumaLinkStore.revokePending(nodeId);
    LumaLinkNode.revokePeer(nodeId);
    LinkStream.forget(nodeId);
    long epoch=PeerAccess.epoch(nodeId);
    MUTATIONS.execute(()->removePeer(app,nodeId,epoch));
  }

  private static void removePeer(Context context,String nodeId,long epoch) {
    WINDOWS.remove(nodeId);
    if(!LumaLinkStore.retryRemoval(context,nodeId,epoch))MAIN.post(()->{
      android.widget.Toast.makeText(context,"设备已禁用，解除配对保存失败，正在重试",android.widget.Toast.LENGTH_LONG).show();
      MAIN.postDelayed(()->MUTATIONS.execute(()->{
        if(!LumaLinkStore.retryRemoval(context,nodeId,epoch))
          MAIN.post(()->android.widget.Toast.makeText(context,"设备保持禁用，请重新扫码以重试旧配对清理",android.widget.Toast.LENGTH_LONG).show());
      }),2000);
    });
    SyncedWorkbenchStore.updateRemoteTasksCache(List.of());
    MAIN.post(() -> LumaLinkKeepAliveService.reconcile(context.getApplicationContext()));
    notifyListeners();
  }

  static LumaLinkStore.TrustedPeer resolvePeerFor(Context context, String preferredNodeId) {
    if (preferredNodeId != null && !preferredNodeId.trim().isEmpty()) {
      // An explicitly bound environment or ticket cannot migrate to another computer on unpair.
      return LumaLinkStore.findPeer(context, preferredNodeId);
    }
    List<LumaLinkStore.TrustedPeer> all = LumaLinkStore.listTrustedPeers(context);
    return all.isEmpty() ? null : all.get(0);
  }

  private static int syncPeerBlocking(Context app, LumaLinkStore.TrustedPeer peer) throws IOException {
    // 1. Probe device.info
    LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_DEVICE_INFO, new JSONObject());
    int synced = syncEnvironments(app, peer);
    try { syncVaultWithPeerBlocking(app, peer); } catch (Exception ignored) {}
    return synced;
  }

  static void refreshEnvironments(Context app, LumaLinkStore.TrustedPeer peer, Runnable done) {
    submit(RPC, (ok, value, message) -> done.run(), () -> {
      try {
        if (LumaLinkStore.isTrusted(app, peer.nodeId)) syncEnvironments(app, peer);
      } catch (Exception ignored) {}
      finally { notifyListeners(); MAIN.post(done); }
    });
  }

  private static int syncEnvironments(Context app, LumaLinkStore.TrustedPeer peer) throws IOException {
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
        if (BrowserEpoch.needsPull(existing==null?-1:existing.remoteRevision, remoteRev,
            existing!=null && existing.peerNodeId.equals(peer.nodeId) && catalog.loadPayload(uuid)!=null)) {
          try {
            JSONObject pullResp=LumaLinkNode.rpcCallBlocking(app,peer,LumaLinkProtocol.METHOD_ENV_PULL,J.obj("syncUuid",uuid));
            if(!pullResp.optBoolean("ok"))continue;
            JSONObject payload=LumaLinkProtocol.extractEnvPayload(pullResp.optJSONObject("result"));
            if(payload==null||!uuid.equals(payload.optString("syncUuid"))||payload.optLong("revision",0)<remoteRev)continue;
            catalog.upsertPayload(payload,peer.nodeId,running);
          } catch(Exception failed){continue;}
        }
        synced++;
      }
    }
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

  // ---- Phase 2: Remote Download, Bidirectional Blob Transfer, Workbench Sync & Scoped Inbox ----

  interface ProgressCallback {
    void onProgress(long downloadedBytes, long totalBytes);
  }

  /** Submits a video (yt-dlp) or cloud-drive (17 providers) remote download job to the paired Windows PC. */
  static void submitRemoteDownload(
      Context context,
      String kind,
      String rawText,
      String syncUuid,
      String quality,
      boolean autoPullBack,
      ResultCallback<JSONObject> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, callback, () -> {
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, "");
      if (peer == null) {
        deliver(callback, false, null, "尚未配对电脑 LumaBrowse");
        return;
      }
      try {
        JSONObject params = LumaLinkProtocol.buildDownloadSubmitParams(kind, rawText, syncUuid, quality, autoPullBack);
        JSONObject resp = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_DOWNLOAD_SUBMIT, params);
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "电脑端提交代下失败") : "电脑端提交代下失败");
        }
        JSONObject res = resp.optJSONObject("result");
        String title = res != null ? res.optString("title", "").trim() : "";
        notifyListeners();
        deliver(callback, true, res,
            title.isEmpty() ? "已提交至电脑「" + peer.name + "」高速代下队列" : "已入队电脑代下：" + title);
      } catch (Exception e) {
        deliver(callback, false, null, e.getMessage() == null ? "提交远程代下失败，请确认电脑在线" : e.getMessage());
      }
    });
  }

  /** Queries live PC transfer queue status & completed blob pull-back tickets via {@code download.status}. */
  static void fetchRemoteDownloadStatus(
      Context context,
      String taskId,
      int limit,
      ResultCallback<List<LumaLinkProtocol.RemoteDownloadTask>> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, (ok,ignored,msg)->deliver(callback,false,SyncedWorkbenchStore.cachedRemoteTasks(),msg), () -> {
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, "");
      if (peer == null) {
        deliver(callback, false, List.of(), "尚未配对电脑 LumaBrowse");
        return;
      }
      try {
        JSONObject resp = LumaLinkNode.rpcCallBlocking(
            app, peer, LumaLinkProtocol.METHOD_DOWNLOAD_STATUS,
            LumaLinkProtocol.buildDownloadStatusParams(taskId, limit));
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "读取电脑传输队列失败") : "读取电脑传输队列失败");
        }
        List<LumaLinkProtocol.RemoteDownloadTask> tasks =
            LumaLinkProtocol.parseRemoteDownloadTasks(resp.optJSONObject("result"));
        LumaLinkStore.TrustedPeer primary = resolvePeerFor(app, "");
        if (primary == null || !primary.nodeId.equals(peer.nodeId)) throw new IOException("电脑已切换");
        SyncedWorkbenchStore.updateRemoteTasksCache(tasks);
        deliver(callback, true, tasks, "");
      } catch (Exception e) {
        deliver(callback, false, SyncedWorkbenchStore.cachedRemoteTasks(),
            e.getMessage() == null ? "电脑离线，展示最近缓存状态" : e.getMessage());
      }
    });
  }

  /** Pulls a completed remote file via {@code /lumapocket/blob/1} (with .part resume + SHA-256 verification) into Downloads. */
  static void pullRemoteBlobToDownloads(
      Context context,
      String peerNodeId,
      String ticketId,
      String fileName,
      String expectedSha256,
      String mime,
      String sourceLabel,
      ProgressCallback progressCallback,
      ResultCallback<JSONObject> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    long epoch=PeerAccess.epoch(peerNodeId);
    submit(TRANSFERS, callback, () -> {
      LumaLinkStore.TrustedPeer peer = PeerAccess.valid(peerNodeId,epoch) ? LumaLinkStore.findPeer(app,peerNodeId) : null;
      if (peer == null || peer.epoch!=epoch) {
        deliver(callback, false, null, "尚未配对目标电脑");
        return;
      }
      try {
        JSONObject saved = LumaLinkNode.pullBlobToDownloadsBlocking(
            app,
            peer,
            ticketId,
            fileName == null ? "" : fileName,
            expectedSha256 == null ? "" : expectedSha256,
            mime == null ? "application/octet-stream" : mime,
            sourceLabel == null ? "来自电脑 · 工作台" : sourceLabel,
            (done, total) -> {
              if (progressCallback != null) MAIN.post(() -> progressCallback.onProgress(done, total));
            });
        notifyListeners();
        String savedName = saved != null ? saved.optString("name", fileName) : fileName;
        deliver(callback, true, saved, "已通过 SHA-256 校验并保存至下载中心：" + savedName);
      } catch (Exception e) {
        deliver(callback, false, null, e.getMessage() == null ? "拉回文件失败" : e.getMessage());
      }
    });
  }

  /** Issues a 30-min scoped {@code BlobTicket} for a downloaded file and offers it to PC via {@code file.offer}. */
  static void sendDownloadedFileToPc(
      Context context,
      String preferredPeerNodeId, long epoch,
      JSONObject downloadRow,
      String targetScope,
      ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(TRANSFERS, callback, () -> {
      LumaLinkStore.TrustedPeer peer = PeerAccess.valid(preferredPeerNodeId,epoch) ? LumaLinkStore.findPeer(app,preferredPeerNodeId) : null;
      if (peer == null || peer.epoch!=epoch) {
        deliver(callback, false, "", "尚未配对电脑 LumaBrowse");
        return;
      }
      if (downloadRow == null) {
        deliver(callback, false, "", "无效的下载文件记录");
        return;
      }
      String uriStr = downloadRow.optString("uri", "").trim();
      String fileName = DownloadMetadataValues.name(downloadRow);
      String mime = DownloadMetadataValues.mime(downloadRow);
      if (uriStr.isEmpty()) {
        deliver(callback, false, "", "找不到本地文件 URI");
        return;
      }
      try {
        LumaLinkNode.ensureStartedBlocking(app);
        // Compute exact byte size and SHA-256 off main thread.
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        long totalBytes = 0L;
        try (java.io.InputStream in = app.getContentResolver().openInputStream(android.net.Uri.parse(uriStr))) {
          if (in == null) throw new IOException("无法读取该本地文件");
          byte[] buf = new byte[LumaLinkProtocol.BLOB_STREAM_CHUNK_BYTES];
          int n;
          while ((n = in.read(buf)) > 0) {
            md.update(buf, 0, n);
            totalBytes += n;
          }
        }
        byte[] digest = md.digest();
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) sb.append(String.format(java.util.Locale.ROOT, "%02x", b));
        String sha256 = sb.toString();

        if(!LumaLinkStore.isTrusted(app,peer.nodeId))throw new IOException("配对已失效");
        BlobTicketRegistry.Ticket ticket;
        synchronized(PeerAccess.class){
          PeerAccess.require(peer.nodeId,epoch);
          ticket = BlobTicketRegistry.shared().issue(
            fileName, totalBytes, sha256, mime, peer.nodeId, uriStr);
        }
        LumaLinkProtocol.FileOffer offer = new LumaLinkProtocol.FileOffer(
            ticket.ticketId, ticket.fileName, ticket.sizeBytes, ticket.sha256, ticket.mime,
            (targetScope == null || targetScope.trim().isEmpty()) ? LumaLinkProtocol.SCOPE_WORKBENCH : targetScope.trim());
        JSONObject resp;
        try { resp=LumaLinkNode.rpcCallBlocking(app,peer,LumaLinkProtocol.METHOD_FILE_OFFER,offer.toJson()); }
        catch(Exception failed){BlobTicketRegistry.shared().revoke(ticket.ticketId);throw failed;}
        if (!resp.optBoolean("ok", false)) {
          BlobTicketRegistry.shared().revoke(ticket.ticketId);
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "电脑端拒收文件") : "电脑端拒收文件");
        }
        notifyListeners();
        deliver(callback, true, ticket.ticketId,
            "已发往电脑「" + peer.name + "」：" + ticket.fileName + "（" + PluginManifest.formatBytes(totalBytes) + "）");
      } catch (Exception e) {
        deliver(callback, false, "", e.getMessage() == null ? "发送到电脑失败，请确认电脑在线" : e.getMessage());
      }
    });
  }

  /** Synchronizes Bento memos/checklists, cloud bookmarks, and custom web tools bidirectionally via {@code workbench.sync}. */
  static void syncWorkbenchNow(Context context, ResultCallback<LumaLinkProtocol.WorkbenchMergeResult> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, callback, () -> {
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, "");
      if (peer == null) {
        deliver(callback, false, null, "尚未配对电脑 LumaBrowse");
        return;
      }
      try {
        SyncedWorkbenchStore.Snapshot local = SyncedWorkbenchStore.loadLocalSnapshot(app);
        JSONObject params = LumaLinkProtocol.buildWorkbenchSyncParams(
            local.memos, local.cloudBookmarks, local.webTools);
        JSONObject resp = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_WORKBENCH_SYNC, params);
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "工作台同步失败") : "工作台同步失败");
        }
        JSONObject resObj = resp.optJSONObject("result");
        if (resObj == null) throw new IOException("工作台同步返回为空");
        LumaLinkProtocol.WorkbenchMergeResult merged = SyncedWorkbenchStore.mergeFromRemote(
            app,
            LumaLinkProtocol.parseSyncMemos(resObj.optJSONArray("memos")),
            LumaLinkProtocol.parseSyncCloudBookmarks(resObj.optJSONArray("cloudBookmarks")),
            LumaLinkProtocol.parseSyncWebTools(resObj.optJSONArray("webTools")));
        String msg = "工作台同步完成：" + SyncedWorkbenchStore.lastSyncSummary();
        deliver(callback, true, merged, msg);
      } catch (Exception e) {
        deliver(callback, false, null, e.getMessage() == null ? "工作台同步失败，请确认电脑在线" : e.getMessage());
      }
    });
  }

  /** Sends a scoped URL / text item to PC via {@code inbox.send}. */
  static void sendInboxToPc(
      Context context,
      String scope,
      String kind,
      String content,
      String title,
      ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, callback, () -> {
      LumaLinkStore.TrustedPeer peer = resolvePeerFor(app, "");
      if (peer == null) {
        deliver(callback, false, "", "尚未配对电脑 LumaBrowse");
        return;
      }
      try {
        LumaLinkProtocol.InboxItem item = new LumaLinkProtocol.InboxItem(
            java.util.UUID.randomUUID().toString(), scope, kind, content, title, System.currentTimeMillis());
        JSONObject resp = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_INBOX_SEND, item.toJson());
        if (!resp.optBoolean("ok", false)) {
          JSONObject err = resp.optJSONObject("error");
          throw new IOException(err != null ? err.optString("message", "发送失败") : "发送失败");
        }
        deliver(callback, true, item.id, "已安全投送至电脑「" + peer.name + "」");
      } catch (Exception e) {
        deliver(callback, false, "", e.getMessage() == null ? "发送失败，请确认电脑在线" : e.getMessage());
      }
    });
  }

  private static final java.util.Map<String, LumaLinkProtocol.PcControlResult> WINDOWS =
      new java.util.concurrent.ConcurrentHashMap<>();

  static LumaLinkProtocol.PcControlResult cachedWindows(String nodeId) {
    return WINDOWS.get(nodeId);
  }

  static void fetchPcControlStatus(Context context, ResultCallback<LumaLinkProtocol.PcControlResult> callback) {
    sendPcControlAction(context, "status", 0, "", "", "grid", callback);
  }

  static void sendPcControlAction(Context context, String action, long profileId, String syncUuid,
      String proxy, String layout, ResultCallback<LumaLinkProtocol.PcControlResult> callback) {
    desktopRequest(context, LumaLinkProtocol.METHOD_PC_CONTROL,
        LumaLinkProtocol.buildPcControlParams(action, profileId, syncUuid, proxy, layout),
        (node, result) -> {
          LumaLinkProtocol.PcControlResult windows = new LumaLinkProtocol.PcControlResult(result);
          if (windows.updatesWindows(action)) WINDOWS.put(node, windows);
          return windows;
        }, callback);
  }

  static void openUrlOnPc(Context context, String node, String uuid, String url, ResultCallback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    submit(RPC, callback, () -> {
      JSONObject request = LinkEvents.openUrl(uuid, url);
      LumaLinkStore.TrustedPeer peer = LumaLinkStore.findPeer(app, node);
      if (request == null || peer == null) {
        deliver(callback, false, "", "请打开网页并确认此环境已配对");
        return;
      }
      try {
        JSONObject response = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_PC_CONTROL, request);
        boolean fallback = LinkEvents.unsupported(response);
        if (fallback && LumaLinkStore.isTrusted(app, node)) {
          LumaLinkProtocol.InboxItem item = new LumaLinkProtocol.InboxItem(
              java.util.UUID.randomUUID().toString(), uuid, "url", url, "来自手机", System.currentTimeMillis());
          response = LumaLinkNode.rpcCallBlocking(app, peer, LumaLinkProtocol.METHOD_INBOX_SEND, item.toJson());
        }
        if (!response.optBoolean("ok")) throw new IOException();
        deliver(callback, true, "", fallback ? "已发到旧版电脑的对应环境收件箱" : "已在电脑对应环境打开");
      } catch (Exception ignored) { deliver(callback, false, "", "电脑未能打开，请检查连接或网址"); }
    });
  }

  static void requestControlSummary(Context context, JSONObject request, ResultCallback<LumaLinkProtocol.ControlSummary> callback) {
    desktopRequest(context, LumaLinkProtocol.METHOD_PC_CONTROL, request,
        (node, result) -> new LumaLinkProtocol.ControlSummary(request, result), callback);
  }

  static void fetchApolloCompanionInfo(Context context, ResultCallback<LumaLinkProtocol.ApolloCompanionInfo> callback) {
    desktopRequest(context, LumaLinkProtocol.METHOD_APOLLO_INFO, LumaLinkProtocol.buildApolloInfoParams(),
        (node, result) -> new LumaLinkProtocol.ApolloCompanionInfo(result), callback);
  }

  private static <T> void desktopRequest(Context context, String method, JSONObject params,
      java.util.function.BiFunction<String, JSONObject, T> decode, ResultCallback<T> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    long epoch = LinkSnapshots.peerEpoch();
    String requested = LinkSnapshots.primaryId();
    submit(RPC, callback, () -> {
      LumaLinkStore.TrustedPeer target = resolvePeerFor(app, requested);
      try {
        if (target == null || epoch != LinkSnapshots.peerEpoch()) throw new IOException();
        JSONObject response = LumaLinkNode.rpcCallBlocking(app, target, method, params);
        if (epoch != LinkSnapshots.peerEpoch() || !LumaLinkStore.isTrusted(app, target.nodeId)) throw new IOException();
        JSONObject result = response.optJSONObject("result");
        if (!response.optBoolean("ok", false) || result == null) throw new IOException();
        deliver(callback, true, decode.apply(target.nodeId, result), "");
      } catch (Exception ignored) {
        if (target != null && method.equals(LumaLinkProtocol.METHOD_PC_CONTROL)
            && "status".equals(params.optString("action"))) WINDOWS.remove(target.nodeId);
        deliver(callback, false, null, "请求失败，请检查电脑连接和 LumaBrowse 版本");
      }
      notifyListeners();
    });
  }

  private static <T> void deliver(ResultCallback<T> cb, boolean ok, T value, String msg) {
    if (cb == null) return;
    MAIN.post(() -> cb.onResult(ok, value, msg == null ? "" : msg));
  }
}
