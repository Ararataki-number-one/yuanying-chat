package local.pocketchat;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Staged payload and write-ahead cursor. Replay always uses the same IDs and timestamps. */
final class RestorePlan {
  interface Journal { void save(JSONObject cursor) throws Exception; }
  interface Target {
    void vault(List<LumaLinkProtocol.SyncVaultEntry> vault) throws Exception;
    void environment(JSONObject payload) throws Exception;
    void workbench(JSONObject board) throws Exception;
  }
  static final class RetryRequired extends IOException {
    RetryRequired(String phase, int done) {
      super("恢复中断（" + phase + "，已完成 " + done + " 步），请重新拉取以继续");
    }
  }
  final String restoreId;
  final List<JSONObject> environments = new ArrayList<>();
  final List<LumaLinkProtocol.SyncVaultEntry> vault = new ArrayList<>();
  final JSONObject board;
  private final Set<String> ids = new HashSet<>();

  RestorePlan(String id, JSONObject bundle) throws Exception {
    restoreId = id;
    BundleLimits.checkRaw(bundle.toString());
    if (!LumaLinkProtocol.SCHEMA_BUNDLE_V2.equals(bundle.opt("schema"))) throw invalid();
    JSONArray rows = bundle.getJSONArray("environments");
    collectVault(bundle);
    for (int i = 0; i < rows.length(); i++) {
      JSONObject row = rows.getJSONObject(i);
      if (row.has("schema") && !LumaLinkProtocol.SCHEMA_ENV_V2.equals(row.opt("schema"))) throw invalid();
      if (!(row.opt("syncUuid") instanceof String) || !ids.add(row.getString("syncUuid").trim())) throw invalid();
      for (String field : List.of("revision", "updatedAtMs")) {
        Object n = row.opt(field);
        if (row.has(field) && (!(n instanceof Integer || n instanceof Long) || row.getLong(field) < 0)) throw invalid();
      }
      for (String field : List.of("identity","fingerprints","network","tabs"))
        if (row.has(field) && !row.isNull(field)) row.getJSONObject(field);
      for (String field : List.of("cookies","bookmarks"))
        if (row.has(field)) row.getJSONArray(field);
      collectVault(row);
      JSONObject normalized = LumaLinkProtocol.normalizeSyncedEnvPayload(row);
      if (!row.has("updatedAtMs")) normalized.put("updatedAtMs", bundle.optLong("exportedAtMs", 0));
      if (row.has("cookies") && row.getJSONArray("cookies").length() != normalized.getJSONArray("cookies").length())
        throw invalid();
      environments.add(normalized);
    }
    board = bundle.isNull("workbench") ? null : bundle.getJSONObject("workbench");
    if (board != null) validateBoard(board);
  }

  static boolean shouldApply(JSONObject local, JSONObject incoming) {
    return local == null || incoming.optLong("revision") > local.optLong("revision")
        || (incoming.optLong("revision") == local.optLong("revision")
            && incoming.optLong("updatedAtMs") > local.optLong("updatedAtMs"));
  }

  private static IOException invalid() { return new IOException("Invalid restore data"); }
  private static JSONArray items(JSONObject obj, String key) throws Exception {
    JSONArray rows = obj.has(key) ? obj.getJSONArray(key) : new JSONArray();
    Set<String> unique = new HashSet<>();
    for (int i = 0; i < rows.length(); i++) {
      JSONObject row = rows.getJSONObject(i);
      if (!(row.opt("id") instanceof String) || row.getString("id").trim().isEmpty()
          || !unique.add(row.getString("id").trim())) throw invalid();
    }
    return rows;
  }

  static void validateBoard(JSONObject board) throws Exception {
    JSONArray memos = items(board, "memos"), bookmarks = items(board, "cloudBookmarks"), tools = items(board, "webTools");
    for (int i = 0; i < memos.length(); i++) {
      JSONArray checklist = items(memos.getJSONObject(i), "items");
      for (int n = 0; n < checklist.length(); n++)
        if (LumaLinkProtocol.SyncMemoItem.fromJson(checklist.getJSONObject(n)) == null) throw invalid();
    }
    if (LumaLinkProtocol.parseSyncMemos(memos).size() != memos.length()
        || LumaLinkProtocol.parseSyncCloudBookmarks(bookmarks).size() != bookmarks.length()
        || LumaLinkProtocol.parseSyncWebTools(tools).size() != tools.length()) throw invalid();
  }

  private void collectVault(JSONObject obj) throws Exception {
    JSONArray rows = items(obj, "vault");
    for (int i = 0; i < rows.length(); i++) vault.add(LumaLinkProtocol.SyncVaultEntry.fromJson(rows.getJSONObject(i)));
  }

  void commit(int next, Journal journal, Target target) throws Exception {
    int end = environments.size() + 2;
    if (next < 0 || next > end) throw invalid();
    for (int step = next; step < end; step++) {
      String phase = step == 0 ? "vault" : step == end - 1 ? "workbench" : "environment";
      try {
        journal.save(cursor(step, phase));
        if (step == 0) {
          if (!vault.isEmpty()) target.vault(vault);
        } else if (step < end - 1) target.environment(environments.get(step - 1));
        else if (board != null) target.workbench(board);
        journal.save(cursor(step + 1, step + 1 == end ? "Committed" : "Partial"));
      } catch (Exception failure) {
        try { journal.save(cursor(step, "RetryRequired").put("phase", phase)); } catch (Exception ignored) {}
        throw new RetryRequired(phase, step);
      }
    }
  }

  JSONObject cursor(int next, String status) {
    return J.obj("restoreId", restoreId, "next", next, "status", status);
  }
}
