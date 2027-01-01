package local.pocketchat;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkWorkbenchCodec {
  private LinkWorkbenchCodec() {}

  static SyncMemoItem parseSyncMemoItem(JSONObject o) {
    if (o == null) return null;
    String txt = o.optString("text", "").trim();
    if (txt.isEmpty()) return null;
    return new SyncMemoItem(o.optString("id", ""), txt, o.optBoolean("done", false));
  }

  static SyncMemo parseSyncMemo(JSONObject o) {
    if (o == null) return null;
    String id = o.optString("id", "").trim();
    if (id.isEmpty()) return null;
    JSONArray arr = o.optJSONArray("items");
    List<SyncMemoItem> list = new ArrayList<>();
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        SyncMemoItem it = SyncMemoItem.fromJson(arr.optJSONObject(i));
        if (it != null) list.add(it);
      }
    }
    return new SyncMemo(id, o.optString("title", ""), o.optString("content", ""), list,
        o.optLong("updatedAtMs", 0L), o.optBoolean("deleted", false));
  }

  static SyncCloudBookmark parseSyncCloudBookmark(JSONObject o) {
    if (o == null) return null;
    String id = o.optString("id", "").trim();
    if (id.isEmpty()) return null;
    return new SyncCloudBookmark(
        id,
        o.optString("title", ""),
        o.optString("providerId", ""),
        o.optString("providerName", ""),
        o.optString("cleanUrl", ""),
        o.optString("extractCode", ""),
        o.optString("note", ""),
        o.optLong("updatedAtMs", 0L),
        o.optBoolean("deleted", false));
  }

  static SyncWebTool parseSyncWebTool(JSONObject o) {
    if (o == null) return null;
    String id = o.optString("id", "").trim();
    if (id.isEmpty()) return null;
    return new SyncWebTool(
        id,
        o.optString("title", ""),
        o.optString("url", ""),
        o.optString("description", ""),
        o.optString("accentHex", "#0062CC"),
        o.optString("icon", "globe"),
        o.optLong("updatedAtMs", 0L),
        o.optBoolean("deleted", false));
  }

  static JSONObject buildWorkbenchSyncParams(List<SyncMemo> memos,
      List<SyncCloudBookmark> cloudBookmarks, List<SyncWebTool> webTools) {
    JSONArray mArr = new JSONArray();
    if (memos != null) for (SyncMemo m : memos) if (m != null) mArr.put(m.toJson());
    JSONArray bArr = new JSONArray();
    if (cloudBookmarks != null) for (SyncCloudBookmark b : cloudBookmarks) if (b != null) bArr.put(b.toJson());
    JSONArray tArr = new JSONArray();
    if (webTools != null) for (SyncWebTool t : webTools) if (t != null) tArr.put(t.toJson());
    return J.obj("memos", mArr, "cloudBookmarks", bArr, "webTools", tArr);
  }

  static List<SyncMemo> parseSyncMemos(JSONArray arr) {
    List<SyncMemo> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncMemo m = SyncMemo.fromJson(arr.optJSONObject(i));
      if (m != null) out.add(m);
    }
    return out;
  }

  static List<SyncCloudBookmark> parseSyncCloudBookmarks(JSONArray arr) {
    List<SyncCloudBookmark> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncCloudBookmark b = SyncCloudBookmark.fromJson(arr.optJSONObject(i));
      if (b != null) out.add(b);
    }
    return out;
  }

  static List<SyncWebTool> parseSyncWebTools(JSONArray arr) {
    List<SyncWebTool> out = new ArrayList<>();
    if (arr == null) return out;
    for (int i = 0; i < arr.length(); i++) {
      SyncWebTool t = SyncWebTool.fromJson(arr.optJSONObject(i));
      if (t != null) out.add(t);
    }
    return out;
  }

  static JSONObject encode(SyncMemoItem value) {
    return J.obj("id", value.id, "text", value.text, "done", value.done);
  }

  static JSONObject encode(SyncMemo value) {
    JSONArray arr = new JSONArray();
    for (SyncMemoItem it : value.items) if (it != null) arr.put(it.toJson());
    return J.obj(
        "id", value.id,
        "title", value.title,
        "content", value.content,
        "items", arr,
        "updatedAtMs", value.updatedAtMs,
        "deleted", value.deleted);
  }

  static JSONObject encode(SyncCloudBookmark value) {
    return J.obj(
        "id", value.id,
        "title", value.title,
        "providerId", value.providerId,
        "providerName", value.providerName,
        "cleanUrl", value.cleanUrl,
        "extractCode", value.extractCode,
        "note", value.note,
        "updatedAtMs", value.updatedAtMs,
        "deleted", value.deleted);
  }

  static JSONObject encode(SyncWebTool value) {
    return J.obj(
        "id", value.id,
        "title", value.title,
        "url", value.url,
        "description", value.description,
        "accentHex", value.accentHex,
        "icon", value.icon,
        "updatedAtMs", value.updatedAtMs,
        "deleted", value.deleted);
  }

  static JSONObject encode(WorkbenchMergeResult value, long serverNowMs) {
    JSONArray mArr = new JSONArray();
    for (SyncMemo m : value.memos) mArr.put(m.toJson());
    JSONArray bArr = new JSONArray();
    for (SyncCloudBookmark b : value.cloudBookmarks) bArr.put(b.toJson());
    JSONArray tArr = new JSONArray();
    for (SyncWebTool t : value.webTools) tArr.put(t.toJson());
    return J.obj(
        "serverNowMs", serverNowMs,
        "memos", mArr,
        "cloudBookmarks", bArr,
        "webTools", tArr,
        "stats", J.obj(
            "memosMerged", value.memosMerged,
            "bookmarksMerged", value.bookmarksMerged,
            "toolsMerged", value.toolsMerged));
  }
}
