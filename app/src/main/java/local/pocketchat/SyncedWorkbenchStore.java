package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted local store & live coordinator for Phase 2 cross-device Workbench interoperability:
 * <ul>
 *   <li>Bento memos/checklists (live-bridged with installed {@code widget-memo} without violating 0-preinstalled rule)</li>
 *   <li>Synced Cloud Drive bookmarks & custom Web Tools</li>
 *   <li>Scoped per-{@code syncUuid} Inbox (strictly NEVER touches Android global clipboard!)</li>
 *   <li>Live {@code SyncedBrowserActivity} active tabs registry for PC {@code Ctrl+K} ({@code tabs.list})</li>
 *   <li>Cached remote PC download queue state for instant Bento widget summary rendering</li>
 * </ul>
 */
final class SyncedWorkbenchStore {
  private SyncedWorkbenchStore() {}

  private static final String WORKBENCH_KEY = "lumalink-workbench-state";
  private static final String PRIMARY_MEMO_ID = "pocketchat-widget-memo";
  private static final Object LOCK = new Object();
  private static final Handler MAIN = new Handler(Looper.getMainLooper());

  private static final ConcurrentHashMap<String, List<LumaLinkProtocol.InboxItem>> SCOPED_INBOX =
      new ConcurrentHashMap<>();
  private static final List<LumaLinkProtocol.InboxItem> CLIPBOARD_INBOX =
      Collections.synchronizedList(new ArrayList<>());
  private static final ConcurrentHashMap<String, List<LumaLinkProtocol.SyncedTabItem>> LIVE_TABS =
      new ConcurrentHashMap<>();
  private static volatile List<LumaLinkProtocol.RemoteDownloadTask> LAST_REMOTE_TASKS = List.of();
  private static volatile long LAST_SYNC_AT_MS = 0L;
  private static volatile String LAST_SYNC_SUMMARY = "";

  interface InboxListener {
    void onInboxUpdated(String scope);
  }

  private static final CopyOnWriteArraySet<InboxListener> INBOX_LISTENERS = new CopyOnWriteArraySet<>();

  static void addInboxListener(InboxListener listener) {
    if (listener != null) INBOX_LISTENERS.add(listener);
  }

  static void removeInboxListener(InboxListener listener) {
    if (listener != null) INBOX_LISTENERS.remove(listener);
  }

  private static void notifyInboxListeners(String scope) {
    MAIN.post(() -> {
      for (InboxListener l : INBOX_LISTENERS) {
        try { l.onInboxUpdated(scope); } catch (RuntimeException ignored) {}
      }
    });
  }

  // ---- Scoped Inbox (Anti-Collision Isolation: scope != "clipboard" NEVER writes system clipboard) ----

  static void deliverIncomingInbox(LumaLinkProtocol.InboxItem item) {
    if (item == null) return;
    if (item.isScopedEnv()) {
      SCOPED_INBOX.compute(item.scope, (k, existing) -> {
        List<LumaLinkProtocol.InboxItem> next = existing == null ? new ArrayList<>() : new ArrayList<>(existing);
        next.removeIf(e -> e.id.equals(item.id));
        next.add(0, item);
        while (next.size() > 20) next.remove(next.size() - 1);
        return next;
      });
    } else {
      // Clipboard radar inbox record ONLY; never silently overwrites Android global ClipboardManager.
      synchronized (CLIPBOARD_INBOX) {
        CLIPBOARD_INBOX.removeIf(e -> e.id.equals(item.id));
        CLIPBOARD_INBOX.add(0, item);
        while (CLIPBOARD_INBOX.size() > 20) CLIPBOARD_INBOX.remove(CLIPBOARD_INBOX.size() - 1);
      }
    }
    notifyInboxListeners(item.scope);
    LumaLinkManager.notifyListeners();
  }

  static LumaLinkProtocol.InboxItem latestForEnv(String syncUuid) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return null;
    List<LumaLinkProtocol.InboxItem> list = SCOPED_INBOX.get(syncUuid.trim());
    return (list == null || list.isEmpty()) ? null : list.get(0);
  }

  static void dismissForEnv(String syncUuid, String itemId) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return;
    String key = syncUuid.trim();
    SCOPED_INBOX.computeIfPresent(key, (k, existing) -> {
      List<LumaLinkProtocol.InboxItem> next = new ArrayList<>(existing);
      if (itemId == null || itemId.isEmpty()) next.clear();
      else next.removeIf(e -> e.id.equals(itemId));
      return next.isEmpty() ? null : next;
    });
    notifyInboxListeners(key);
  }

  static LumaLinkProtocol.InboxItem latestClipboardInbox() {
    synchronized (CLIPBOARD_INBOX) {
      return CLIPBOARD_INBOX.isEmpty() ? null : CLIPBOARD_INBOX.get(0);
    }
  }

  static void dismissClipboardInbox(String itemId) {
    synchronized (CLIPBOARD_INBOX) {
      if (itemId == null || itemId.isEmpty()) CLIPBOARD_INBOX.clear();
      else CLIPBOARD_INBOX.removeIf(e -> e.id.equals(itemId));
    }
    notifyInboxListeners(LumaLinkProtocol.SCOPE_CLIPBOARD);
  }

  // ---- Live SyncedBrowserActivity Tabs Registry (tabs.list for PC Ctrl+K) ----

  private static final Map<String, Long> OWNERS = new java.util.HashMap<>();

  static synchronized void registerLiveTabs(String syncUuid, long generation, List<LumaLinkProtocol.SyncedTabItem> tabs) {
    if (OWNERS.getOrDefault(syncUuid, -1L) > generation) return;
    OWNERS.put(syncUuid, generation);
    LIVE_TABS.put(syncUuid, List.copyOf(tabs));
  }

  static synchronized void unregisterLiveTab(String syncUuid, long generation) {
    if (OWNERS.remove(syncUuid, generation)) LIVE_TABS.remove(syncUuid);
  }

  static List<LumaLinkProtocol.SyncedTabItem> listAllSyncedTabs(Context context) {
    Map<String, LumaLinkProtocol.SyncedTabItem> merged = new LinkedHashMap<>();
    // Live active SyncedBrowserActivity tabs take priority.
    for (List<LumaLinkProtocol.SyncedTabItem> tabs : LIVE_TABS.values()) {
      for (int i = 0; i < tabs.size(); i++) {
        LumaLinkProtocol.SyncedTabItem live = tabs.get(i);
        merged.put(live.syncUuid + "\0" + i, live);
      }
    }
    // Fallback to persisted open tabs from SyncedEnvironmentCatalog for non-live synced environments.
    try {
      SyncedEnvironmentCatalog catalog = SyncedEnvironmentCatalog.get(context);
      for (SyncedEnvironmentCatalog.Record rec : catalog.list()) {
        if (LIVE_TABS.containsKey(rec.syncUuid)) continue;
        JSONObject payload = catalog.loadPayload(rec.syncUuid);
        if (payload == null) continue;
        JSONObject tabs = payload.optJSONObject("tabs");
        JSONArray urls = tabs != null ? tabs.optJSONArray("urls") : null;
        int activeIdx = tabs != null ? Math.max(0, tabs.optInt("activeIndex", 0)) : 0;
        if (urls != null) {
          for (int i = 0; i < urls.length(); i++) {
            String u = urls.optString(i, "").trim();
            if (u.isEmpty()) continue;
            String key = rec.syncUuid + "\0" + i;
            if (!merged.containsKey(key)) {
              merged.put(key, new LumaLinkProtocol.SyncedTabItem(
                  rec.syncUuid, rec.name, rec.name, u, i == activeIdx));
            }
          }
        }
      }
    } catch (Exception ignored) {}
    return new ArrayList<>(merged.values());
  }

  static JSONArray listAllSyncedTabsJson(Context context) {
    JSONArray arr = new JSONArray();
    for (LumaLinkProtocol.SyncedTabItem t : listAllSyncedTabs(context)) {
      arr.put(t.toJson());
    }
    return arr;
  }

  // ---- Remote Download Queue Cache ----

  static void updateRemoteTasksCache(List<LumaLinkProtocol.RemoteDownloadTask> tasks) {
    LAST_REMOTE_TASKS = tasks == null ? List.of() : List.copyOf(tasks);
    LumaLinkManager.notifyListeners();
  }

  static List<LumaLinkProtocol.RemoteDownloadTask> cachedRemoteTasks() {
    return LAST_REMOTE_TASKS;
  }

  static long lastSyncAtMs() {
    return LAST_SYNC_AT_MS;
  }

  static String lastSyncSummary() {
    return LAST_SYNC_SUMMARY;
  }

  // ---- Workbench Persistence (Memos + Cloud Bookmarks + Web Tools) ----

  static final class Snapshot {
    String projectionSha="";
    final List<LumaLinkProtocol.SyncMemo> memos;
    final List<LumaLinkProtocol.SyncCloudBookmark> cloudBookmarks;
    final List<LumaLinkProtocol.SyncWebTool> webTools;

    Snapshot(List<LumaLinkProtocol.SyncMemo> memos,
        List<LumaLinkProtocol.SyncCloudBookmark> cloudBookmarks,
        List<LumaLinkProtocol.SyncWebTool> webTools) {
      this.memos = memos;
      this.cloudBookmarks = cloudBookmarks;
      this.webTools = webTools;
    }
  }

  /** Reads combined local state (persisted sync store + live installed widget-memo & custom web_tool plugins). */
  static Snapshot loadLocalSnapshot(Context context) {
    try { return loadChecked(context); }
    catch (IOException failure) { return new Snapshot(List.of(), List.of(), List.of()); }
  }

  static Snapshot loadChecked(Context context) throws IOException {
    synchronized (LOCK) {
      Context global = Profiles.global(context);
      Snapshot stored = readStoredLocked(global);
      Map<String, LumaLinkProtocol.SyncMemo> memoMap = new LinkedHashMap<>();
      for (LumaLinkProtocol.SyncMemo m : stored.memos) memoMap.put(m.id, m);

      Map<String, LumaLinkProtocol.SyncWebTool> toolMap = new LinkedHashMap<>();
      for (LumaLinkProtocol.SyncWebTool t : stored.webTools) toolMap.put(t.id, t);

      // Bridge live widget-memo & custom web_tool / widget_note from PluginManager without installing anything.
      try {
        PluginManager pm = PluginManager.get(global);
        for (PluginStore.InstalledPlugin inst : pm.installedForSync()) {
          String kind = inst.manifest.kind;
          if (PluginManifest.KIND_WIDGET_MEMO.equals(kind)) {
            if(stored.projectionSha.equals(Sha256.hash(inst.record.widgetDataJson)))continue;
            List<LumaLinkProtocol.SyncMemoItem> items = parseWidgetMemoItems(inst.record.widgetDataJson);
            LumaLinkProtocol.SyncMemo prev = memoMap.get(PRIMARY_MEMO_ID);
            long ts = prev != null ? Math.max(prev.updatedAtMs, inst.record.installedAt) : System.currentTimeMillis();
            if (prev == null || !sameMemoItems(prev.items, items)) {
              ts = Math.max(ts, System.currentTimeMillis());
            }
            memoMap.put(PRIMARY_MEMO_ID, new LumaLinkProtocol.SyncMemo(
                PRIMARY_MEMO_ID,
                inst.displayTitle(false),
                prev != null ? prev.content : "",
                items,
                ts,
                false));
          } else if (PluginManifest.KIND_WEB_TOOL.equals(kind) && !inst.manifest.entryUrl.isEmpty()) {
            String tid = inst.manifest.id;
            LumaLinkProtocol.SyncWebTool prev = toolMap.get(tid);
            long ts = prev != null ? Math.max(prev.updatedAtMs, inst.record.installedAt) : Math.max(1L, inst.record.installedAt);
            toolMap.put(tid, new LumaLinkProtocol.SyncWebTool(
                tid,
                inst.displayTitle(false),
                inst.manifest.entryUrl,
                inst.manifest.description,
                inst.effectiveAccentHex(),
                inst.effectiveIconSymbol(),
                ts,
                false));
          }
        }
      } catch (Exception failed) { throw new IOException("工作台组件无法读取", failed); }

      return new Snapshot(
          new ArrayList<>(memoMap.values()),
          new ArrayList<>(stored.cloudBookmarks),
          new ArrayList<>(toolMap.values()));
    }
  }

  static List<LumaLinkProtocol.SyncCloudBookmark> listActiveCloudBookmarks(Context context) {
    Snapshot snap = loadLocalSnapshot(context);
    List<LumaLinkProtocol.SyncCloudBookmark> out = new ArrayList<>();
    for (LumaLinkProtocol.SyncCloudBookmark b : snap.cloudBookmarks) {
      if (!b.deleted) out.add(b);
    }
    return out;
  }

  static List<LumaLinkProtocol.SyncMemo> listActiveMemos(Context context) {
    Snapshot snap = loadLocalSnapshot(context);
    List<LumaLinkProtocol.SyncMemo> out = new ArrayList<>();
    for (LumaLinkProtocol.SyncMemo m : snap.memos) {
      if (!m.deleted) out.add(m);
    }
    return out;
  }

  static List<LumaLinkProtocol.SyncWebTool> listActiveWebTools(Context context) {
    Snapshot snap = loadLocalSnapshot(context);
    List<LumaLinkProtocol.SyncWebTool> out = new ArrayList<>();
    for (LumaLinkProtocol.SyncWebTool t : snap.webTools) {
      if (!t.deleted) out.add(t);
    }
    return out;
  }

  /** Merges incoming remote workbench payload into encrypted local store and live widget-memo (if installed). */
  static void validateMerge(Context app, JSONObject board) throws IOException {
    Snapshot current = loadChecked(app);
    var merged = LumaLinkProtocol.mergeWorkbench(current.memos, LumaLinkProtocol.parseSyncMemos(board.optJSONArray("memos")),
        current.cloudBookmarks, LumaLinkProtocol.parseSyncCloudBookmarks(board.optJSONArray("cloudBookmarks")),
        current.webTools, LumaLinkProtocol.parseSyncWebTools(board.optJSONArray("webTools")));
    BundleLimits.checkRaw(LumaLinkProtocol.buildWorkbenchSyncParams(merged.memos, merged.cloudBookmarks, merged.webTools).toString());
    applyMergedMemosToInstalledWidget(Profiles.global(app), merged.memos, true);
  }

  static LumaLinkProtocol.WorkbenchMergeResult mergeFromRemote(
      Context context,
      List<LumaLinkProtocol.SyncMemo> incomingMemos,
      List<LumaLinkProtocol.SyncCloudBookmark> incomingBookmarks,
      List<LumaLinkProtocol.SyncWebTool> incomingTools) throws IOException {
    final LumaLinkProtocol.WorkbenchMergeResult merged;
    synchronized (LOCK) {
      Context global = Profiles.global(context);
      Snapshot local = loadChecked(global);
      merged = LumaLinkProtocol.mergeWorkbench(
          local.memos, incomingMemos,
          local.cloudBookmarks, incomingBookmarks,
          local.webTools, incomingTools);

      saveStoredLocked(global, new Snapshot(merged.memos, merged.cloudBookmarks, merged.webTools));
      LinkSnapshots.boardChanged();
      CloudSyncManager.changed(global);


      LAST_SYNC_AT_MS = System.currentTimeMillis();
      int activeMemos = 0, activeBm = 0, activeTools = 0;
      for (LumaLinkProtocol.SyncMemo m : merged.memos) if (!m.deleted) activeMemos++;
      for (LumaLinkProtocol.SyncCloudBookmark b : merged.cloudBookmarks) if (!b.deleted) activeBm++;
      for (LumaLinkProtocol.SyncWebTool t : merged.webTools) if (!t.deleted) activeTools++;
      LAST_SYNC_SUMMARY = "便签 " + activeMemos + " · 网盘收藏 " + activeBm + " · 工具 " + activeTools;
    }
    LumaLinkManager.notifyListeners();
    return merged;
  }

  private static String applyMergedMemosToInstalledWidget(Context global, List<LumaLinkProtocol.SyncMemo> memos, boolean preview) throws IOException {
    try {
      PluginManager pm = PluginManager.get(global);
      PluginStore.InstalledPlugin memoWidget = pm.installedForSync().stream().filter(it->PluginManifest.ID_WIDGET_MEMO.equals(it.manifest.id)).findFirst().orElse(null);
      if (memoWidget == null) return null; // Strictly preserve 0-preinstalled Workspace!
      // Combine active checklist items from primary memo + desktop memos into widget-memo display.
      Map<String, LumaLinkProtocol.SyncMemoItem> union = new LinkedHashMap<>();
      for (LumaLinkProtocol.SyncMemo m : memos) {
        if (m.deleted) continue;
        for (LumaLinkProtocol.SyncMemoItem it : m.items) {
          union.put(it.id, it);
        }
        if (m.items.isEmpty() && !m.content.trim().isEmpty()) {
          String lineText = (m.title.isEmpty() ? "" : (m.title + "：")) + m.content.trim().split("\\R")[0];
          union.put("memo-" + m.id, new LumaLinkProtocol.SyncMemoItem("memo-" + m.id, lineText, false));
        }
      }
      {
        JSONArray arr = new JSONArray();
        for (LumaLinkProtocol.SyncMemoItem it : union.values()) {
          arr.put(it.toJson());
        }
        String data = J.obj("items", arr).toString();
        if (data.length() > 65536) throw new IOException("便签容量不足");
        return data;
      }
    } catch (Exception failure) { throw new IOException("同步便签失败", failure); }
  }

  private static List<LumaLinkProtocol.SyncMemoItem> parseWidgetMemoItems(String json) {
    List<LumaLinkProtocol.SyncMemoItem> out = new ArrayList<>();
    if (json == null || json.trim().isEmpty()) return out;
    try {
      JSONObject root = new JSONObject(json);
      JSONArray arr = root.optJSONArray("items");
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          LumaLinkProtocol.SyncMemoItem it = LumaLinkProtocol.SyncMemoItem.fromJson(arr.optJSONObject(i));
          if (it != null) out.add(it);
        }
      }
    } catch (Exception ignored) {}
    return out;
  }

  private static boolean sameMemoItems(List<LumaLinkProtocol.SyncMemoItem> a, List<LumaLinkProtocol.SyncMemoItem> b) {
    if (a.size() != b.size()) return false;
    for (int i = 0; i < a.size(); i++) {
      LumaLinkProtocol.SyncMemoItem x = a.get(i);
      LumaLinkProtocol.SyncMemoItem y = b.get(i);
      if (!x.id.equals(y.id) || !x.text.equals(y.text) || x.done != y.done) return false;
    }
    return true;
  }

  private static Snapshot readStoredLocked(Context global) throws IOException {
    byte[] raw = null;
    try {
      raw = new SecretStore(global).get(WORKBENCH_KEY);
      if (raw == null || raw.length == 0) {
        return new Snapshot(List.of(), List.of(), List.of());
      }
      JSONObject obj = new JSONObject(new String(raw, StandardCharsets.UTF_8));
      boolean migrated=false;
      JSONArray rows=obj.optJSONArray("memos");
      for(int i=0;rows!=null&&i<rows.length();i++)migrated|=MemoOps.migrate(rows.getJSONObject(i).optJSONArray("items"));
      RestorePlan.validateBoard(obj);
      if(migrated)persistBoard(global,obj);
      MemoOps.recover(obj, value->persistBoard(global,value), data->project(global,data));
      Snapshot restored=new Snapshot(
          LumaLinkProtocol.parseSyncMemos(obj.optJSONArray("memos")),
          LumaLinkProtocol.parseSyncCloudBookmarks(obj.optJSONArray("cloudBookmarks")),
          LumaLinkProtocol.parseSyncWebTools(obj.optJSONArray("webTools")));
      restored.projectionSha=obj.optString("projectionSha","");
      return restored;
    } catch (Exception failure) {
      throw new IOException("工作台读取失败", failure);
    } finally {
      if (raw != null) Arrays.fill(raw, (byte) 0);
    }
  }

  private static void saveStoredLocked(Context global, Snapshot snap) throws IOException {
    JSONObject obj = LumaLinkProtocol.buildWorkbenchSyncParams(snap.memos, snap.cloudBookmarks, snap.webTools);
    String target=applyMergedMemosToInstalledWidget(global,snap.memos,true);
    try {
      if(target==null)persistBoard(global,obj);
      else MemoOps.prepare(obj,target,value->persistBoard(global,value),data->project(global,data));
    } catch(Exception failure){throw new IOException("工作台投影未完成，请重试",failure);}
  }

  private static void project(Context global,String data)throws IOException {
    PluginManager manager=PluginManager.get(global);
    for(var item:manager.installedForSync())if(PluginManifest.ID_WIDGET_MEMO.equals(item.manifest.id)){
      if(!data.equals(item.record.widgetDataJson))manager.updateSyncedMemo(data);
      return;
    }
  }

  static void editMemo(Context global,PluginStore store,String id,String before,String after)throws IOException{
    synchronized(LOCK){
      readStoredLocked(global);
      var current=store.getInstalled(id);
      if(current==null||!store.updateWidgetData(id,MemoOps.patch(before,after,current.record.widgetDataJson)))
        throw new IOException("待办组件已变更");
    }
  }

  private static void persistBoard(Context global,JSONObject obj)throws IOException{
    byte[] raw = obj.toString().getBytes(StandardCharsets.UTF_8);
    try {
      new SecretStore(global).put(WORKBENCH_KEY, raw);
    } catch (Exception e) {
      throw new IOException("无法保存跨端工作台同步数据", e);
    } finally {
      Arrays.fill(raw, (byte) 0);
    }
  }
}
