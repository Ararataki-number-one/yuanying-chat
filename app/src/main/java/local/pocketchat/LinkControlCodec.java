package local.pocketchat;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkControlCodec {
  private LinkControlCodec() {}

  static JSONObject buildPcControlParams(String action, long profileId, String syncUuid, String proxy, String layout) {
    return J.obj("action", action, "profileId", profileId, "syncUuid", syncUuid == null ? "" : syncUuid,
        "proxy", proxy == null ? "" : proxy, "layout", layout == null || layout.isEmpty() ? "grid" : layout);
  }

  static JSONObject buildApolloInfoParams() { return new JSONObject(); }

  static String directPath(String remote) {
    if (remote == null || remote.isEmpty()) return "直连";
    String address = remote.trim().toLowerCase(Locale.ROOT);
    if (address.startsWith("[")) {
      if (address.startsWith("[fc") || address.startsWith("[fd") || address.startsWith("[fe80:")
          || address.startsWith("[::1]")) return "LAN 局域网直连";
      return "WAN 打洞直连";
    }
    String[] parts = address.split(":",2)[0].split("\\.");
    if (parts.length != 4) return "直连";
    try {
      int a = Integer.parseInt(parts[0]), b = Integer.parseInt(parts[1]);
      if (a == 10 || a == 127 || a == 192 && b == 168 || a == 172 && b >= 16 && b <= 31 || a == 169 && b == 254)
        return "LAN 局域网直连";
      return "WAN 打洞直连";
    } catch (NumberFormatException invalid) { return "直连"; }
  }

  static boolean isChannelProbe(JSONObject frame) {
    return frame.length() == 1 && "probe".equals(frame.optString("type"));
  }

  static JSONObject channelProbe(String alpn) {
    if (!ALPN_PROXY.equals(alpn) && !ALPN_BLOB.equals(alpn) && !ALPN_EVENTS.equals(alpn))
      throw new IllegalArgumentException("Invalid probe");
    return J.obj("ok",true,"type","probe","alpn",alpn);
  }

  static boolean matchesPcEnvironment(String name, String group, String query) {
    String value = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    return value.isEmpty() || name != null && name.toLowerCase(Locale.ROOT).contains(value)
        || group != null && group.toLowerCase(Locale.ROOT).contains(value);
  }

  static JSONObject healthCheck(String uuid, int limit) {
    return J.obj("action", "health_check", "syncUuid", uuid == null ? "" : uuid,
        "limit", Math.min(10, Math.max(1, limit)));
  }

  static boolean mayRetryCachedRpc(String method, JSONObject params) {
    if (METHOD_SWITCH.equals(method)) return false;
    if (!METHOD_PC_CONTROL.equals(method)) return true;
    String action = params.optString("action");
    return !"open_url".equals(action) && !"batch_group".equals(action);
  }

  static JSONObject batchGroup(String group, String operation) {
    if (group == null || group.trim().isEmpty() || (!"open".equals(operation) && !"close".equals(operation)))
      throw new IllegalArgumentException("Invalid group action");
    return J.obj("action", "batch_group", "group", group, "operation", operation);
  }

  static List<String> appNames(JSONArray rows) {
    List<String> names = new ArrayList<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      if (rows.isNull(i)) continue;
      JSONObject app = rows.optJSONObject(i);
      String name = app == null ? rows.optString(i, "").trim() : app.optString("name", "").trim();
      if (!name.isEmpty()) names.add(name);
    }
    return java.util.Collections.unmodifiableList(names);
  }

  static List<String> stringList(JSONArray rows) {
    List<String> values = new ArrayList<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      String value = rows.optString(i, "").trim();
      if (!value.isEmpty()) values.add(value);
    }
    return java.util.Collections.unmodifiableList(values);
  }

  static Map<String, Health> checkedHealth(JSONObject request, JSONObject result) {
    String action = request.optString("action");
    if (!result.optBoolean("ok", false) || !action.equals(result.optString("action")))
      throw new IllegalArgumentException("Invalid control response");
    Map<String, Health> checks = new LinkedHashMap<>();
    if ("health_check".equals(action)) {
      JSONArray rows = result.optJSONArray("results");
      if (rows == null || rows.length() > request.optInt("limit"))
        throw new IllegalArgumentException("Invalid health response");
      for (int i=0; i<rows.length(); i++) {
        JSONObject row = rows.optJSONObject(i);
        if (row == null) continue;
        String id = row.optString("syncUuid","").trim();
        if (!id.isEmpty() && !checks.containsKey(id)) {
          checks.put(id, new Health(row));
        }
      }
    } else if (!"batch_group".equals(action) || !request.optString("group").equals(result.optString("group"))
        || !request.optString("operation").equals(result.optString("operation"))
        || result.optInt("affectedCount", -1) < 0
        || ("open".equals(request.optString("operation")) && result.optInt("affectedCount") > 6)) {
      throw new IllegalArgumentException("Invalid group response");
    }
    return java.util.Collections.unmodifiableMap(checks);
  }

  static List<PcControlProfile> profiles(JSONObject o) {
    JSONArray rows = o.optJSONArray("profiles");
    if (rows == null) rows = o.optJSONArray("windows");
    List<PcControlProfile> items = new ArrayList<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      JSONObject row = rows.optJSONObject(i);
      if (row == null) continue;
      items.add(new PcControlProfile(row));
    }
    return java.util.Collections.unmodifiableList(items);
  }
}
