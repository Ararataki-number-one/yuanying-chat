package local.pocketchat;

import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkPairingCodec {
  private LinkPairingCodec() {}

  static boolean looksLikePairingUri(String raw) {
    if (raw == null) return false;
    String lower = raw.trim().toLowerCase(Locale.ROOT);
    return lower.startsWith("lumapocket://pair/v2?") || lower.startsWith("lumapocket://pair/v2");
  }

  static String buildPairingUri(String nodeId, String code, String relayUrl, List<String> addrs,
      String deviceName, long expiresAtSec) {
    StringBuilder sb = new StringBuilder("lumapocket://pair/v2?");
    appendQuery(sb, "node", nodeId == null ? "" : nodeId.trim(), true);
    appendQuery(sb, "code", code == null ? "" : code.trim(), false);
    appendQuery(sb, "relay", relayUrl == null ? "" : relayUrl.trim(), false);
    String addrsCsv = addrs == null ? "" : String.join(",", addrs);
    appendQuery(sb, "addrs", addrsCsv, false);
    appendQuery(sb, "name", deviceName == null ? "PocketChat" : deviceName.trim(), false);
    appendQuery(sb, "exp", Long.toString(expiresAtSec), false);
    return sb.toString();
  }

  static PairingUri parsePairingUri(String raw) throws IOException {
    if (raw == null) throw new IOException("配对链接为空");
    String s = raw.trim();
    if (s.length() > 4096) throw new IOException("配对链接过长");
    int q = s.indexOf('?');
    if (q < 0) throw new IOException("配对链接缺少参数");
    String prefix = s.substring(0, q).toLowerCase(Locale.ROOT);
    if (!"lumapocket://pair/v2".equals(prefix)) {
      throw new IOException("不是有效的 lumapocket://pair/v2 配对链接");
    }
    String query = s.substring(q + 1);
    String node = "";
    String code = "";
    String relay = "";
    String addrsRaw = "";
    String name = "LumaBrowse";
    long exp = -1L;

    for (String pair : query.split("&")) {
      if (pair.isEmpty()) continue;
      int eq = pair.indexOf('=');
      String k = urlDecode(eq >= 0 ? pair.substring(0, eq) : pair);
      String v = eq >= 0 ? urlDecode(pair.substring(eq + 1)) : "";
      switch (k) {
        case "node": node = v.trim(); break;
        case "code": code = v.trim(); break;
        case "relay": relay = v.trim(); break;
        case "addrs": addrsRaw = v.trim(); break;
        case "name": if (!v.trim().isEmpty()) name = v.trim(); break;
        case "exp":
          try { exp = Long.parseLong(v.trim()); } catch (NumberFormatException bad) {
            throw new IOException("配对链接过期时间无效");
          }
          break;
        default: break;
      }
    }
    if (!isValidEndpointId(node)) throw new IOException("配对链接中的节点公钥格式无效");
    if (!isValidPairingCode(code)) throw new IOException("配对码格式无效（需 32 位字母数字）");
    if (exp <= 0) throw new IOException("配对链接缺少有效期");
    if (!relay.isEmpty() && !relay.startsWith("https://") && !relay.startsWith("http://")) {
      throw new IOException("中继地址格式无效");
    }

    List<String> addrs = new ArrayList<>();
    if (!addrsRaw.isEmpty()) {
      for (String part : addrsRaw.split(",")) {
        String trimmed = part.trim();
        if (isValidSocketAddr(trimmed)) addrs.add(trimmed);
      }
    }
    return new PairingUri(node.toLowerCase(Locale.ROOT), code, relay, addrs, name, exp);
  }

  static boolean isValidEndpointId(String nodeId) {
    if (nodeId == null) return false;
    String s = nodeId.trim();
    // Iroh 1.7 EndpointId displays as 64 lowercase hex characters (32-byte Ed25519 public key).
    if (s.length() != 64) return false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F'))) return false;
    }
    return true;
  }

  static boolean isValidPairingCode(String code) {
    if (code == null || code.length() != PAIRING_CODE_LEN) return false;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
      if (!ok) return false;
    }
    return true;
  }

  static boolean isValidSocketAddr(String addr) {
    if (addr == null || addr.isEmpty() || addr.length() > 128) return false;
    int colon = addr.lastIndexOf(':');
    if (colon <= 0 || colon >= addr.length() - 1) return false;
    String host = addr.substring(0, colon);
    String portStr = addr.substring(colon + 1);
    try {
      int port = Integer.parseInt(portStr);
      if (port < 1 || port > 65535) return false;
    } catch (NumberFormatException bad) {
      return false;
    }
    if (host.startsWith("[") && host.endsWith("]")) {
      return host.length() > 3 && host.indexOf(':') > 0;
    }
    return host.indexOf(' ') < 0 && host.indexOf('/') < 0;
  }

  static boolean isRoutableSocketAddr(String addr) {
    if (!isValidSocketAddr(addr)) return false;
    return !addr.startsWith("0.0.0.0:") && !addr.startsWith("[::]:");
  }

  static JSONObject buildPairRequest(String code, String deviceName) {
    return buildPairRequest(code, deviceName, "", List.of());
  }

  static JSONObject buildPairRequest(String code, String deviceName, String relayUrl, List<String> addrs) {
    JSONArray addrArr = new JSONArray();
    if (addrs != null) {
      java.util.LinkedHashSet<String> dedup = new java.util.LinkedHashSet<>();
      for (String raw : addrs) {
        if (raw == null) continue;
        String trimmed = raw.trim();
        if (isRoutableSocketAddr(trimmed) && dedup.add(trimmed)) {
          addrArr.put(trimmed);
        }
      }
    }
    JSONObject obj = J.obj(
        "code", code,
        "name", deviceName == null ? "PocketChat Android" : deviceName,
        "platform", PLATFORM_ANDROID,
        "addrs", addrArr);
    String cleanRelay = relayUrl == null ? "" : relayUrl.trim();
    if (!cleanRelay.isEmpty()) {
      try { obj.put("relayUrl", cleanRelay); } catch (JSONException ignored) {}
    }
    return obj;
  }

  static void appendQuery(StringBuilder sb, String key, String value, boolean first) {
    if (!first) sb.append('&');
    try {
      sb.append(URLEncoder.encode(key, "UTF-8")).append('=').append(URLEncoder.encode(value, "UTF-8"));
    } catch (Exception impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  static String urlDecode(String s) {
    try {
      return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
    } catch (Exception ignored) {
      return s;
    }
  }
}
