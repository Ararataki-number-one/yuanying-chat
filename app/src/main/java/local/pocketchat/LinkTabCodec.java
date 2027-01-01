package local.pocketchat;

import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkTabCodec {
  private LinkTabCodec() {}

  static SyncedTabItem parseSyncedTabItem(JSONObject o) {
    if (o == null) return null;
    String uuid = o.optString("syncUuid", "").trim();
    String url = o.optString("url", "").trim();
    if (uuid.isEmpty() || url.isEmpty()) return null;
    return new SyncedTabItem(
        uuid,
        o.optString("envName", ""),
        o.optString("title", ""),
        url,
        o.optBoolean("active", false));
  }

  static JSONObject encode(SyncedTabItem value) {
    return J.obj(
        "syncUuid", value.syncUuid,
        "envName", value.envName,
        "title", value.title,
        "url", value.url,
        "active", value.active);
  }
}
