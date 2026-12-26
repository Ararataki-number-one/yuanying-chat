package local.pocketchat;

import java.io.IOException;
import java.util.*;
import org.json.*;

public final class Phase5LinkTest {
  static void check(boolean value, String label) {
    if (!value) throw new AssertionError(label);
  }

  public static void main(String[] args) throws Exception {
    var flags = LumaLinkProtocol.buildDeviceInfoResult("n","mobile",null).getJSONObject("capabilityMap");
    for (String key : List.of("ai_quota_v2","pc_health","batch_group","link_diagnostics"))
      check(flags.getBoolean(key),"capability");
    check(LumaLinkProtocol.matchesPcEnvironment("东京店铺 01","跨境主力","01"),"name");
    check(LumaLinkProtocol.matchesPcEnvironment("东京店铺 01","跨境主力"," 境主 "),"group");
    check(!LumaLinkProtocol.matchesPcEnvironment("大阪","日本仓","欧洲"),"no hit");
    check(LumaLinkProtocol.matchesPcEnvironment("Sample","Japan","jAPan"),"case");
    var account = J.obj("id","p","name","one","modelFilter","gpt-,o3-","todayRequests",5L,
        "todayTokens",6_000_000_000L,"avgLatencyMs",28);
    var quota = new LinkEvents.Quota(J.obj("todayRequests",5,"todayTokens",6_000_000_000L,"todayFailovers",1,
        "accounts",new JSONArray().put(account)));
    var row = quota.accounts.get(0);
    check(quota.todayRequests==5 && quota.todayTokens==6_000_000_000L && quota.todayFailovers==1,"summary");
    check(row.todayRequests==5 && row.todayTokens==quota.todayTokens && row.avgLatencyMs==28
        && row.modelFilter.equals("gpt-,o3-"),"account");
    var legacy = new LinkEvents.Account(J.obj("id","p","status","ready"));
    check(legacy.modelFilter==null && legacy.avgLatencyMs==-1 && new LinkEvents.Quota(new JSONObject()).todayTokens==-1,
        "legacy metrics unknown");
    check(new LinkEvents.Account(J.obj("modelFilter","")).modelFilter.isEmpty(),"all models");
    check(LinkEvents.switchParams("clear_cooldown","p",0,"priority").getString("action").equals("clear_cooldown"),"clear");
    var limited = J.obj("id","p","status","ready","resetAtMs",2000L,"lastError","仍需等待服务商重置");
    var legacyLimited = new LinkEvents.Account(limited);
    check(legacyLimited.providerLimited(1999) && !legacyLimited.availableAt(1999)
        && legacyLimited.availableAt(2000), "legacy provider retry expiry");
    limited.put("providerRetryUntilMs",3000L).put("lastError","private-upstream-detail");
    var explicit = new LinkEvents.Account(limited);
    check(explicit.providerLimited(2500) && !explicit.availableAt(2999)
        && explicit.availableAt(3000) && !explicit.lastError.contains("private-upstream-detail"), "provider time and privacy");
    var manual = J.obj("id","q","status","cooldown","cooldownUntilMs",1800L);
    var status = new LinkEvents.Quota(J.obj("accounts",new JSONArray().put(limited).put(manual)));
    check(status.availableAt(1700)==0 && status.availableAt(2000)==1 && status.availableAt(3000)==2, "live count");
    manual.put("status","ready").put("cooldownUntilMs",0).put("resetAtMs",4000L);
    check(new LinkEvents.Account(manual).availableAt(1700), "manual clear and ordinary quota reset");
    check(!new LinkEvents.Account(manual.put("enabled",false)).availableAt(5000),"disabled stays disabled");
    JSONObject probe = LumaLinkProtocol.healthCheck("",99);
    check(probe.length()==3 && probe.getInt("limit")==10 && probe.getString("syncUuid").isEmpty(),"health cap");
    var rows = new JSONArray().put(J.obj("syncUuid","b","healthy",false))
        .put(J.obj("syncUuid","a","healthy",true,"latencyMs",128,"countryCode","jp"));
    var report = new LumaLinkProtocol.ControlSummary(probe,J.obj("ok",true,"action","health_check","results",rows));
    check(report.healthyCount==1 && report.checkedCount==2 && report.byUuid.get("a").countryCode.equals("JP")
        && report.byUuid.get("a").latencyMs==128 && !report.byUuid.get("b").healthy,"health bound to UUID");
    var open = LumaLinkProtocol.batchGroup("团队","open");
    String control = LumaLinkProtocol.METHOD_PC_CONTROL;
    for (var command : List.of(open,LumaLinkProtocol.batchGroup("团队","close"),J.obj("action","open_url")))
      check(!LumaLinkProtocol.mayRetryCachedRpc(control,command),"do not repeat commands after lost reply");
    check(!LumaLinkProtocol.mayRetryCachedRpc(LumaLinkProtocol.METHOD_SWITCH,J.obj("action","clear_cooldown")),
        "do not repeat account changes");
    check(LumaLinkProtocol.mayRetryCachedRpc(control,probe)
        && LumaLinkProtocol.mayRetryCachedRpc(control,J.obj("action","status"))
        && LumaLinkProtocol.mayRetryCachedRpc(LumaLinkProtocol.METHOD_DEVICE_INFO,new JSONObject()),
        "read-only retries remain available");
    var ack = J.obj("ok",true,"action","batch_group","group","团队","operation","open","affectedCount",6,"capped",true);
    check(open.length()==3 && new LumaLinkProtocol.ControlSummary(open,ack).capped,"group cap");
    check(!new LumaLinkProtocol.PcControlResult(ack).updatesWindows("batch_group"),"cache preserved");
    try {
      new LumaLinkProtocol.ControlSummary(open,ack.put("affectedCount",7));
      throw new AssertionError("unexpected open count");
    } catch (IllegalArgumentException expected) {}
    for (String op : List.of("close_all","unknown")) {
      try { LumaLinkProtocol.batchGroup("团队",op); throw new AssertionError("unsafe operation"); }
      catch (IllegalArgumentException expected) {}
    }
    check("LAN 局域网直连".equals(LumaLinkProtocol.directPath("127.0.0.1:1")),"local path");
    check("WAN 打洞直连".equals(LumaLinkProtocol.directPath("203.0.113.8:1")),"direct path");
    check(LumaLinkProtocol.isChannelProbe(J.obj("type","probe"))
        && !LumaLinkProtocol.isChannelProbe(J.obj("type","probe","extra",true))
        && !LumaLinkProtocol.isChannelProbe(LinkEvents.hello(0)), "probe is distinct from subscription");
    for (String alpn : List.of(LumaLinkProtocol.ALPN_BLOB,LumaLinkProtocol.ALPN_PROXY,LumaLinkProtocol.ALPN_EVENTS)) {
      var pong = LumaLinkProtocol.channelProbe(alpn);
      check(pong.getBoolean("ok") && pong.getString("type").equals("probe") && pong.getString("alpn").equals(alpn),"probe");
    }
    check(CloudSyncClient.sealedPool(new JSONObject())==null, "legacy cloud");
    for (Object bad : List.of("invalid",J.obj("format","age-v1","ciphertext","AA=="),J.obj("format","unknown"),
        J.obj("format","age-v1","ciphertext","invalid","extra",true))) {
      try { CloudSyncClient.sealedPool(J.obj("aiQuotaPool", bad)); throw new AssertionError("unknown envelope"); }
      catch (IOException expected) {}
    }
    System.out.println("[OK] Phase5LinkTest search, AI totals, models, cooldown, health, groups, replay guard, probes, encrypted pool");
  }
}
