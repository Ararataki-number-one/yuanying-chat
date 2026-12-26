package local.pocketchat;

import java.io.*;
import java.util.*;
import org.json.*;

public final class Phase4EventsAndAiQuotaTest {
  private static void check(boolean value, String label) {
    if (!value) throw new AssertionError(label);
  }

  public static void main(String[] args) throws Exception {
    check(LumaLinkProtocol.ALPN_EVENTS.equals("/lumapocket/events/1"), "ALPN");
    JSONObject hello = LinkEvents.hello(-1);
    byte[] frame = LumaLinkProtocol.encodeJsonFrame(hello);
    check(LumaLinkProtocol.decodeFrameLengthHeader(Arrays.copyOf(frame, 4)) == frame.length - 4, "frame length");
    JSONObject decoded = LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(frame));
    check(decoded.getLong("sinceMs") == 0 && decoded.getJSONArray("topics").length() == 6
        && "hello".equals(decoded.getString("type")), "handshake");
    JSONObject device = LumaLinkProtocol.buildDeviceInfoResult("p","a",null);
    JSONArray caps = device.getJSONArray("capabilities");
    JSONObject flags = device.getJSONObject("capabilityMap");
    check(caps.length() == flags.length(), "capabilities have one boolean per legacy entry");
    for (int i = 0; i < caps.length(); i++) check(Boolean.TRUE.equals(flags.get(caps.getString(i))), "capability flag");
    check(Boolean.TRUE.equals(flags.get("events_stream")) && Boolean.TRUE.equals(flags.get("ai_quota_radar")),
        "Phase 4 capabilities");
    JSONObject task = J.obj("autoPullBack",true,"taskId","a","blobTicketId","b","sha256","a".repeat(64),"sizeBytes",40L);
    check(LinkEvents.autoPull(task), "eligible");
    check(!LinkEvents.autoPull(task.put("autoPullBack",false)), "explicit opt in");
    check(!LinkEvents.autoPull(task.put("autoPullBack",true).put("sha256","short")), "integrity required");
    check(!LinkEvents.taskKey("peer","id").equals(LinkEvents.taskKey("other","id")), "peer scoped");
    JSONObject event = LinkEvents.event("transfer","download_completed",task);
    check(event.getLong("tsMs") > 0 && event.getString("eventId").length()==36, "event");
    var choices = new JSONArray().put(J.obj("address","203.0.113.2","kind","tailscale","priority",2))
        .put(J.obj("address","192.0.2.8","kind","lan","priority",1));
    check(LinkEvents.targets(choices,List.of("localhost")).get(0).kind.equals("lan"),"network ordering");
    check(LinkEvents.targets(null,List.of("localhost")).get(0).address.equals("localhost"),"legacy address");
    String page = "https://example.org/login";
    check(LinkEvents.openUrl("u",page).length()==3 && LinkEvents.openUrl("u","file:///tmp") == null,"open URL");
    check(LinkEvents.unsupported(LumaLinkProtocol.buildRpcErr("r","invalid_action","")),"older desktop");
    check(!LinkEvents.unsupported(LumaLinkProtocol.buildRpcErr("r","invalid_url","")),"never retry rejection");
    String value = UUID.randomUUID().toString();
    var entry = new LumaLinkProtocol.SyncVaultEntry("a","example",page,"example.org","u",value+"\"</script>",value,"",0,false);
    for (String rejected : List.of("http://example.org","https://example.org.invalid","https://other.example.org",
        "https://example.org:444","https://example.org" + "@" + "invalid.test","javascript:void(0)")) {
      check(LinkEvents.fillScript(rejected,entry,"").equals("false"),"exact HTTPS origin");
    }
    String js = LinkEvents.fillScript(page,entry,"321456");
    check(js.contains("location.origin") && js.contains("window.top") && js.contains("elementFromPoint")
        && js.contains("321456") && !js.contains("</script>") && !js.contains(".submit("), "safe fill");
    var accounts = new JSONArray().put(J.obj("id","a","name","A","status","ready","maskedKey","••••…abcd",
        "enabled",true,"remainingPercent",72.5)).put(J.obj("id","b","name","B","status","cooldown",
        "maskedKey",value,"lastError",value));
    var data = new LinkEvents.Quota(J.obj("activeAccountId","a","accounts",accounts,"recentSwitches",
        new JSONArray().put(J.obj("reason","HTTP 429","fromName","B","toName","A"))));
    check(data.activeName.equals("A") && data.availableAt(System.currentTimeMillis()) == 1 && data.minimum == 72.5
        && data.recentSwitches.get(0).toName.equals("A"), "quota");
    check(data.accounts.get(0).maskedKey.equals("••••…abcd") && data.accounts.get(1).maskedKey.isEmpty()
        && !data.accounts.get(1).lastError.contains(value), "redacted fields");
    check(LinkEvents.switchParams("mark_cooldown","a",1800,"priority").getInt("cooldownSec")==1800,"switch");
    var config = new CloudSyncClient.Config("webdav","http://127.0.0.1","/",value,"u",value,"","","","");
    check(!config.autoSyncEnabled,"auto sync off by default");
    try {
      new CloudSyncClient(new CloudSyncClient.Config("webdav",config.endpointUrl,"/",value,"u",value,"","","","",true));
      throw new AssertionError("automatic upload requires HTTPS");
    } catch (IOException expected) { }
    System.out.println("[OK] Phase4EventsAndAiQuotaTest framing, pull-back, network, form, quota, cloud");
  }
}
