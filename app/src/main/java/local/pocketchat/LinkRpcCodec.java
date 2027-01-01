package local.pocketchat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkRpcCodec {
  private LinkRpcCodec() {}

  /** Extracts {@code env.pull} / {@code env.handoff_acquire} payload from either wrapped {@code {payload: {...}}} or top-level {@code {syncUuid: ...}}. */
  static JSONObject extractEnvPayload(JSONObject resultObj) {
    if (resultObj == null) return null;
    JSONObject payload = resultObj.optJSONObject("payload");
    if (payload == null && resultObj.has("syncUuid")) payload = resultObj;
    return payload;
  }

  /** Extracts {@code vault.sync} array preferring canonical {@code items} key with {@code entries} fallback. */
  static JSONArray extractVaultItems(JSONObject obj) {
    if (obj == null) return null;
    JSONArray items = obj.optJSONArray("items");
    return items != null ? items : obj.optJSONArray("entries");
  }

  static JSONObject buildRpcRequest(String id, String method, JSONObject params) {
    return J.obj("id", id == null ? "req-1" : id, "method", method,
        "params", params == null ? new JSONObject() : params);
  }

  static JSONObject buildRpcOk(String id, Object result) {
    return J.obj("id", id == null ? "" : id, "ok", true, "result", result == null ? new JSONObject() : result);
  }

  static JSONObject buildRpcErr(String id, String code, String message) {
    return J.obj("id", id == null ? "" : id, "ok", false,
        "error", J.obj("code", code == null ? "error" : code, "message", message == null ? "" : message));
  }

  static JSONObject buildDeviceInfoResult(String nodeId, String deviceName, String appVersion) {
    JSONArray caps = new JSONArray();
    caps.put(CAP_SYNCED_BROWSER);
    caps.put(CAP_PROXY_TUNNEL);
    caps.put(CAP_VAULT_SYNC);
    caps.put(CAP_REMOTE_DOWNLOAD);
    caps.put(CAP_FILE_TRANSFER);
    caps.put(CAP_BENTO_SYNC);
    caps.put("pc_control");
    caps.put("apollo_companion");
    caps.put("cloud_sync_age");
    caps.put("events_stream");
    caps.put("ai_quota_radar");
    caps.put("ai_quota_v2");
    caps.put("pc_health");
    caps.put("batch_group");
    caps.put("link_diagnostics");
    Map<String, Boolean> flags = new LinkedHashMap<>();
    for (int i = 0; i < caps.length(); i++) flags.put(caps.optString(i), true);
    return J.obj(
        "nodeId", nodeId == null ? "" : nodeId,
        "deviceName", deviceName == null ? "PocketChat Android" : deviceName,
        "platform", PLATFORM_ANDROID,
        "appName", APP_NAME,
        "appVersion", appVersion == null ? "4.9.0" : appVersion,
        "protocolVersion", PROTOCOL_VERSION,
        "capabilities", caps,
        "capabilityMap", new JSONObject(flags));
  }

  static JSONObject buildProxyOpenRequest(String syncUuid, String host, int port) {
    return J.obj("syncUuid", syncUuid == null ? "" : syncUuid,
        "host", host == null ? "" : host,
        "port", port);
  }
}
