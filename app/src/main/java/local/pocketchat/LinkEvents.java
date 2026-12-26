package local.pocketchat;

import java.util.*;
import java.net.URI;
import org.json.*;

/** Wire values only. No Android dependencies and no raw AI response caching. */
final class LinkEvents {
  private LinkEvents() {}
  static final List<String> TOPICS = List.of("transfer", "workbench", "inbox", "pc_control", "ai_quota", "env");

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

  static JSONObject switchParams(String action, String id, int seconds, String strategy) {
    return J.obj("action", action, "accountId", id, "cooldownSec", seconds, "strategy", strategy);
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

  static final class NetworkTarget {
    final String address, kind, label;
    final int priority;
    NetworkTarget(String address, String kind, String label, int priority) {
      this.address = address;
      this.kind = kind;
      this.label = label;
      this.priority = priority;
    }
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

  private static String safe(String text) {
    String value = text.trim();
    if (value.length() > 80 || value.matches("(?is).*(?:bearer\\s+|sk-[a-z0-9_-]{8,}|AIza[a-z0-9_-]{12,}|[a-z0-9_=-]{32,}|https?://|[\\r\\n]).*"))
      return "已隐藏";
    return value;
  }

  static final class Account {
    final String id, name, provider, mode, status, maskedKey, balanceText, syncUuid, lastError;
    final long cooldownUntilMs, resetAtMs, providerRetryUntilMs, lastCheckedMs, profileId;
    final long todayRequests, todayTokens, avgLatencyMs;
    final String modelFilter;
    final int priority;
    final boolean enabled;
    final double remainingPercent;
    Account(JSONObject a) {
      id = a.optString("id", "");
      name = safe(a.optString("name", ""));
      provider = safe(a.optString("provider", ""));
      mode = a.optString("mode", "");
      String key = a.optString("maskedKey", "");
      maskedKey = key.matches("••••(?:…[a-zA-Z0-9_-]{4})?") || key.matches("[A-Za-z0-9_-]{0,10}(?:\\.\\.\\.|…|\\*{3,})[A-Za-z0-9_-]{1,4}") ? key : "";
      lastError = a.optString("lastError", "").isEmpty() ? "" : "检测未成功，请在电脑上查看";
      profileId = a.optLong("profileId",0);
      syncUuid = a.optString("syncUuid","");
      status = a.optString("status", "error");
      double percent = a.optDouble("remainingPercent", -1);
      remainingPercent = Double.isFinite(percent) && percent >= 0 ? Math.min(100d, percent) : -1;
      balanceText = safe(a.optString("balanceText", ""));
      resetAtMs = a.optLong("resetAtMs",0);
      cooldownUntilMs = a.optLong("cooldownUntilMs",0);
      // The desktop can clear its own cooldown before a provider's Retry-After expires.
      // Older peers have only resetAtMs and this exact reason; never echo arbitrary errors.
      long legacyRetry = "ready".equals(status) && "仍需等待服务商重置".equals(a.optString("lastError"))
          ? resetAtMs : 0;
      providerRetryUntilMs = Math.max(0, a.optLong("providerRetryUntilMs",legacyRetry));
      priority = a.optInt("priority",0);
      enabled = a.optBoolean("enabled",true);
      lastCheckedMs = a.optLong("lastCheckedMs",0);
      todayRequests = metric(a,"todayRequests");
      todayTokens = metric(a,"todayTokens");
      avgLatencyMs = metric(a,"avgLatencyMs");
      modelFilter = a.isNull("modelFilter") ? null : safe(a.optString("modelFilter",""));
    }
    boolean providerLimited(long now) { return providerRetryUntilMs > now; }
    String statusAt(long now) {
      if ("cooldown".equals(status) && cooldownUntilMs > 0 && cooldownUntilMs <= now) return "ready";
      return status;
    }
    boolean availableAt(long now) {
      String current = statusAt(now);
      return enabled && !providerLimited(now) && ("ready".equals(current) || "low".equals(current));
    }
  }

  static final class SwitchLog {
    final String fromName, toName, reason;
    final long atMs;
    SwitchLog(JSONObject item) {
      fromName = safe(item.optString("fromName",""));
      toName = safe(item.optString("toName",""));
      reason = safe(item.optString("reason",""));
      atMs = item.optLong("atMs",0);
    }
  }

  private static long metric(JSONObject source, String field) {
    return source.isNull(field) ? -1L : Math.max(-1L, source.optLong(field, -1L));
  }

  static final class Quota {
    final String strategy, activeAccountId, activeName;
    final boolean gatewayRunning;
    final int gatewayPort;
    final long updatedAtMs, todayRequests, todayTokens, todayFailovers;
    final double minimum;
    final List<Account> accounts;
    final List<SwitchLog> recentSwitches;
    int availableAt(long now) {
      int count = 0;
      for (Account account : accounts) if (account.availableAt(now)) count++;
      return count;
    }

    Quota(JSONObject result) {
      strategy = result.optString("strategy","priority");
      gatewayRunning = result.optBoolean("gatewayRunning",false);
      gatewayPort = result.optInt("gatewayPort",0);
      activeAccountId = result.optString("activeAccountId","");
      updatedAtMs = result.optLong("updatedAtMs",0);
      todayRequests = metric(result,"todayRequests");
      todayTokens = metric(result,"todayTokens");
      todayFailovers = metric(result,"todayFailovers");
      JSONArray rows = result.optJSONArray("accounts");
      List<Account> data = new ArrayList<>();
      String active = "";
      double min = -1;
      for (int i=0; rows!=null && i<rows.length(); i++) {
        JSONObject obj = rows.optJSONObject(i);
        if (obj == null) continue;
        Account account = new Account(obj);
        if (account.id.isEmpty()) continue;
        data.add(account);
        if (account.id.equals(activeAccountId)) active = account.name;
        if (account.enabled && account.remainingPercent >= 0 && (min < 0 || account.remainingPercent < min))
          min = account.remainingPercent;
      }
      accounts = Collections.unmodifiableList(data);
      activeName = active;
      minimum = min;
      List<SwitchLog> logs = new ArrayList<>();
      JSONArray log = result.optJSONArray("recentSwitches");
      for (int i=0; log!=null && i<Math.min(30,log.length()); i++) {
        if (log.optJSONObject(i)!=null) logs.add(new SwitchLog(log.optJSONObject(i)));
      }
      recentSwitches = Collections.unmodifiableList(logs);
    }
  }
}
