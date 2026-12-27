package local.pocketchat;

import java.util.*;
import java.net.URI;
import org.json.*;
import static local.pocketchat.LinkEvents.*;

final class LinkEventCodec {
  private LinkEventCodec() {}

  static JSONObject hello(long since) {
    return J.obj("type", "hello", "deviceName", "PocketChat Android", "sinceMs", Math.max(0L, since),
        "topics", new JSONArray(TOPICS));
  }

  static JSONObject event(String topic, String kind, JSONObject payload) {
    return J.obj("eventId", UUID.randomUUID().toString(), "topic", topic, "kind", kind,
        "tsMs", System.currentTimeMillis(), "payload", payload);
  }

  static boolean autoPull(JSONObject payload) {
    return payload != null && Boolean.TRUE.equals(payload.opt("autoPullBack"))
        && !payload.optString("taskId", "").trim().isEmpty() && payload.optString("taskId", "").length() <= 256
        && payload.optString("blobTicketId", "").matches("[a-zA-Z0-9_-]{1,192}")
        && payload.optString("sha256", "").matches("[a-fA-F0-9]{64}") && payload.optLong("sizeBytes", -1) >= 0;
  }

  static String taskKey(String node, String taskId) {
    return UUID.nameUUIDFromBytes((node + "\0" + taskId).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
  }

  static JSONObject openUrl(String syncUuid, String url) {
    try {
      URI u = new URI(url);
      if (syncUuid == null || syncUuid.trim().isEmpty() || u.getHost() == null || u.getUserInfo() != null
          || !("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme()))) return null;
      return J.obj("action", "open_url", "syncUuid", syncUuid, "url", url);
    } catch (Exception invalid) { return null; }
  }

  static String formOrigin(String page, LumaLinkProtocol.SyncVaultEntry item) {
    if (item == null || item.deleted) return "";
    try {
      URI u = new URI(page);
      if (!"https".equals(u.getScheme()) || u.getHost() == null || u.getUserInfo() != null) return "";
      String host = u.getHost().toLowerCase(Locale.ROOT);
      if (!item.domain.isEmpty() && !host.equals(item.domain)) return "";
      int port = u.getPort() == -1 ? 443 : u.getPort();
      if (!item.url.isEmpty()) {
        URI source = new URI(item.url);
        if (!"https".equalsIgnoreCase(source.getScheme()) || source.getUserInfo() != null
            || !host.equalsIgnoreCase(source.getHost()) || port != (source.getPort() == -1 ? 443 : source.getPort())) return "";
      } else if (item.domain.isEmpty() || port != 443) return "";
      return "https://" + host + (port == 443 ? "" : ":" + port);
    } catch (Exception e) { return ""; }
  }

  static String fillScript(String page, LumaLinkProtocol.SyncVaultEntry item, String otp) {
    String origin = formOrigin(page,item);
    if (origin.isEmpty()) return "false";
    String args = J.obj("page",page,"origin",origin,"user",item.username,"password",item.password,
        "otp",otp != null && otp.matches("[0-9]{6}") ? otp : "").toString()
        .replace("\u2028","\\u2028").replace("\u2029","\\u2029").replace("<","\\u003c");
    return """
      (args => {
        const same = () => window.top === window && window.isSecureContext &&
          location.origin === args.origin && location.href === args.page &&
          document.visibilityState === 'visible' && document.readyState !== 'loading';
        if (!same()) return false;
        const visible = el => {
          if (!el || !el.isConnected || el.matches(':disabled,[readonly]') ||
              el.closest('[inert],[hidden],[aria-hidden="true"]') || el.type === 'hidden') return false;
          if (el.form && new URL(el.form.action,location.href).origin !== args.origin) return false;
          if (!el.checkVisibility({opacityProperty:true,visibilityProperty:true,contentVisibilityAuto:true})) return false;
          const b = el.getBoundingClientRect();
          return b.width >= 24 && b.height >= 12 && document.elementFromPoint(b.x+b.width/2,b.y+b.height/2) === el;
        };
        const list = [...document.querySelectorAll('input')].filter(visible);
        const pass = list.find(el => el.type === 'password' && !el.autocomplete.includes('new-password'));
        const code = list.find(el => ['text','number','tel'].includes(el.type) &&
          (el.autocomplete.includes('one-time-code') || /otp|totp|verification.?code|2fa/i.test(el.name+' '+el.id)));
        const form = (pass || code)?.form;
        const user = list.find(el => el !== code && ['text','email','tel'].includes(el.type)
          && (!form || form === el.form) && (el.autocomplete.includes('username') || el.type === 'email'
          || /username|user.?id|login|email|account/i.test(el.name+' '+el.id)));
        const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
        let count = 0;
        for (const [el,value] of [[user,args.user],[pass,args.password],[code,args.otp]]) {
          if (!value || !same() || !visible(el) || (form && form !== el.form)) continue;
          set.call(el,value);
          el.dispatchEvent(new Event('input',{bubbles:true}));
          el.dispatchEvent(new Event('change',{bubbles:true}));
          count++;
        }
        return count > 0;
      })(
      """ + args + ")";
  }

  static boolean unsupported(JSONObject response) {
    if (response == null || response.optBoolean("ok")) return false;
    JSONObject error = response.optJSONObject("error");
    return error != null && List.of("invalid_action", "unsupported_action", "method_not_found")
        .contains(error.optString("code", ""));
  }

  static List<NetworkTarget> targets(JSONArray rows, List<String> fallback) {
    List<NetworkTarget> result = new ArrayList<>();
    Set<String> addresses = new HashSet<>();
    for (int i = 0; rows != null && i < rows.length(); i++) {
      JSONObject row = rows.optJSONObject(i);
      if (row == null) continue;
      String ip = row.optString("address", "").trim();
      String kind = row.optString("kind", "");
      if (!List.of("lan","tailscale","zerotier","wireguard").contains(kind)
          || !ip.matches("[0-9a-fA-F:.]{2,64}") || !addresses.add(ip)) continue;
      result.add(new NetworkTarget(ip, kind, row.optString("label", ""), row.optInt("priority", 99)));
    }
    result.sort(Comparator.comparingInt(t -> t.priority));
    if (result.isEmpty()) for (String address : fallback) {
      if (address.matches("[a-zA-Z0-9.:-]{1,128}")) result.add(new NetworkTarget(address,"lan","",1));
    }
    return Collections.unmodifiableList(result);
  }
}
