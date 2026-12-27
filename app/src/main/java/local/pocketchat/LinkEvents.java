package local.pocketchat;

import java.util.*;
import org.json.*;

/** Wire values only. No Android dependencies and no raw AI response caching. */
final class LinkEvents {
  private LinkEvents() {}
  static final List<String> TOPICS = List.of("transfer", "workbench", "inbox", "pc_control", "ai_quota", "env");

  static JSONObject hello(long since) {
    return LinkEventCodec.hello(since);
  }

  static JSONObject event(String topic, String kind, JSONObject payload) {
    return LinkEventCodec.event(topic, kind, payload);
  }

  static boolean autoPull(JSONObject payload) {
    return LinkEventCodec.autoPull(payload);
  }

  static String taskKey(String node, String taskId) {
    return LinkEventCodec.taskKey(node, taskId);
  }

  static JSONObject switchParams(String action, String id, int seconds, String strategy) {
    return LinkQuotaCodec.switchParams(action, id, seconds, strategy);
  }

  static JSONObject openUrl(String syncUuid, String url) {
    return LinkEventCodec.openUrl(syncUuid, url);
  }

  static String formOrigin(String page, LumaLinkProtocol.SyncVaultEntry item) {
    return LinkEventCodec.formOrigin(page, item);
  }

  static String fillScript(String page, LumaLinkProtocol.SyncVaultEntry item, String otp) {
    return LinkEventCodec.fillScript(page, item, otp);
  }

  static boolean unsupported(JSONObject response) {
    return LinkEventCodec.unsupported(response);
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
    return LinkEventCodec.targets(rows, fallback);
  }

  private static String safe(String text) {
    return LinkQuotaCodec.safe(text);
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
    return LinkQuotaCodec.metric(source, field);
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
