package local.pocketchat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Pure-JVM verification suite for PocketChat Android 4.6.0 / LumaPocket Sync v2.0 Phase 2:
 * - /lumapocket/blob/1 framing, resume offsets, SHA-256 tamper rejection, TTL & peer-authz 403
 * - download.submit / download.status / file.offer contracts
 * - workbench.sync conflict-preserving & tombstone-safe bidirectional merge
 * - inbox.send strict anti-collision isolation (scope != "clipboard" NEVER writes system clipboard)
 * - tabs.list contract & Phase 2 device.info capabilities
 */
public final class Phase2SyncProtocolTest {
  private static int passed = 0;

  private static void check(boolean cond, String msg) {
    if (!cond) throw new AssertionError("Phase2SyncProtocolTest failed: " + msg);
    passed++;
  }

  private static void testSyncedPayloadSlots() throws Exception {
    String first = "550e8400-e29b-41d4-a716-446655440001";
    String second = "550e8400-e29b-41d4-a716-446655440002";
    String a = SyncedPayloadSlots.secretSlotKey(first);
    String b = SyncedPayloadSlots.secretSlotKey(second);
    check(a.matches("pc-env-[a-p]{64}") && b.matches("pc-env-[a-p]{64}") && !a.equals(b),
        "full digest keys isolate shared-prefix UUIDs");
    check(a.equals("pc-env-gofbhahhafhadibmkllpecnaidgcoookpblmikojbplbbidfbmicnomlmnobidnc"),
        "stable SHA-256 slot encoding");
    check(SyncedPayloadSlots.legacySecretSlotKey(first).equals(SyncedPayloadSlots.legacySecretSlotKey(second)),
        "fixture reproduces 4.5.0 collision");
    String payload = new JSONObject().put("syncUuid", second).toString();
    check(SyncedPayloadSlots.decodeOwned(first, payload.getBytes(StandardCharsets.UTF_8)) == null,
        "reject another environment's legacy payload");
    check(SyncedPayloadSlots.decodeOwned(second, payload.getBytes(StandardCharsets.UTF_8)) != null,
        "read matching legacy payload");
    check(SyncedPayloadSlots.decodeOwned(first, "{}".getBytes(StandardCharsets.UTF_8)) == null,
        "reject missing owner");
  }

  private static void testCapabilitiesAndAlpn() throws Exception {
    check("/lumapocket/blob/1".equals(LumaLinkProtocol.ALPN_BLOB), "ALPN_BLOB exact string");
    JSONObject info = LumaLinkProtocol.buildDeviceInfoResult("a".repeat(64), "OPPO Find X8", "4.6.0");
    JSONArray caps = info.getJSONArray("capabilities");
    String joined = caps.toString();
    check(joined.contains("synced_browser") && joined.contains("proxy_tunnel") && joined.contains("vault_sync"),
        "Phase 1 capabilities preserved");
    check(joined.contains("remote_download") && joined.contains("file_transfer") && joined.contains("bento_sync"),
        "Phase 2 capabilities advertised: " + joined);
  }

  private static void testBlobTicketRegistryAndFraming() throws Exception {
    String trustedPeer = "1111111111111111111111111111111111111111111111111111111111111111";
    String intruderPeer = "2222222222222222222222222222222222222222222222222222222222222222";
    byte[] payload = "LumaPocket Phase 2 resumable blob transfer test payload!".getBytes(StandardCharsets.UTF_8);
    String goodSha = Sha256.hash(payload);

    BlobTicketRegistry reg = new BlobTicketRegistry();
    long now = 1_800_000_000_000L;
    BlobTicketRegistry.Ticket t = reg.issue(
        "ticket-001", "demo_video.mp4", payload.length, goodSha, "video/mp4",
        trustedPeer, now + BlobTicketRegistry.DEFAULT_TTL_MS, "/tmp/demo_video.mp4");

    // 1. Authorized peer at offset 0 and mid-stream resume offset
    BlobTicketRegistry.AccessResult ok0 = reg.validateAccess(t.ticketId, trustedPeer, 0L, now + 1000L);
    check(ok0.ok && ok0.ticket != null && ok0.ticket.sizeBytes == payload.length, "offset 0 allowed");
    BlobTicketRegistry.AccessResult okResume = reg.validateAccess(t.ticketId, trustedPeer, 16L, now + 1000L);
    check(okResume.ok && okResume.ticket != null, "mid-stream resume offset allowed");

    // 2. Untrusted/wrong peer denied with forbidden_peer
    BlobTicketRegistry.AccessResult badPeer = reg.validateAccess(t.ticketId, intruderPeer, 0L, now + 1000L);
    check(!badPeer.ok && BlobTicketRegistry.ERR_FORBIDDEN.equals(badPeer.errorCode), "wrong peer denied");

    // 3. Out-of-range offsets rejected
    BlobTicketRegistry.AccessResult negOff = reg.validateAccess(t.ticketId, trustedPeer, -1L, now + 1000L);
    check(!negOff.ok && BlobTicketRegistry.ERR_INVALID_OFFSET.equals(negOff.errorCode), "negative offset rejected");
    BlobTicketRegistry.AccessResult overOff = reg.validateAccess(t.ticketId, trustedPeer, payload.length + 1L, now + 1000L);
    check(!overOff.ok && BlobTicketRegistry.ERR_INVALID_OFFSET.equals(overOff.errorCode), "offset > size rejected");

    // 4. Expired ticket rejected and pruned
    BlobTicketRegistry.AccessResult expired = reg.validateAccess(
        t.ticketId, trustedPeer, 0L, now + BlobTicketRegistry.DEFAULT_TTL_MS + 1L);
    check(!expired.ok && (BlobTicketRegistry.ERR_EXPIRED.equals(expired.errorCode)
        || BlobTicketRegistry.ERR_NOT_FOUND.equals(expired.errorCode)), "expired ticket denied");
    check(reg.activeCount() == 0, "expired ticket pruned");

    // 5. Blob framing roundtrip + SHA-256 tamper rejection
    byte[] reqFrame = LumaLinkProtocol.encodeJsonFrame(LumaLinkProtocol.buildBlobRequest("ticket-001", 16L));
    JSONObject reqObj = LumaLinkProtocol.readJsonFrame(new ByteArrayInputStream(reqFrame));
    check("ticket-001".equals(reqObj.getString("ticketId")) && reqObj.getLong("offset") == 16L, "blob req frame");

    JSONObject hdrJson = LumaLinkProtocol.buildBlobOkHeader("demo_video.mp4", payload.length, goodSha, 16L, "video/mp4");
    LumaLinkProtocol.BlobHeader parsedHdr = LumaLinkProtocol.BlobHeader.fromJson(hdrJson);
    check(parsedHdr.ok && parsedHdr.offset == 16L && goodSha.equals(parsedHdr.sha256), "blob ok header");

    // Malformed SHA-256 or offset > sizeBytes must throw
    boolean badShaRejected = false;
    try {
      LumaLinkProtocol.BlobHeader.fromJson(J.obj("ok", true, "fileName", "a.bin", "sizeBytes", 10L, "offset", 0L, "sha256", "not-hex"));
    } catch (IOException expected) {
      badShaRejected = true;
    }
    check(badShaRejected, "invalid sha256 header rejected");

    byte[] tampered = payload.clone();
    tampered[0] ^= 0x01;
    check(!goodSha.equals(Sha256.hash(tampered)), "tampered payload must fail SHA-256 verification");
  }

  private static void testDownloadAndFileOfferContracts() throws Exception {
    JSONObject submit = LumaLinkProtocol.buildDownloadSubmitParams(
        "cloud", "https://www.123pan.com/s/AbCd-1234 提取码:6688", "550e8400-e29b-41d4-a716-446655440001", "1080p", true);
    check("cloud".equals(submit.getString("kind")) && submit.getBoolean("autoPullBack"), "download.submit cloud params");

    JSONObject statusRes = J.obj("tasks", new JSONArray().put(J.obj(
        "taskId", "dl-42",
        "source", "video",
        "title", "4K 产品发布演示",
        "status", "completed",
        "percent", 100.0,
        "downloadedBytes", 10485760L,
        "totalBytes", 10485760L,
        "speedText", "18.4 MB/s",
        "etaText", "0s",
        "fileName", "product_demo_4k.mp4",
        "error", "",
        "blobTicketId", "ticket-dl-42",
        "sha256", "a".repeat(64),
        "syncUuid", "550e8400-e29b-41d4-a716-446655440001")));
    List<LumaLinkProtocol.RemoteDownloadTask> tasks = LumaLinkProtocol.parseRemoteDownloadTasks(statusRes);
    check(tasks.size() == 1 && tasks.get(0).canPullBack(), "completed task with ticketId can pull back");

    LumaLinkProtocol.FileOffer offer = LumaLinkProtocol.FileOffer.fromJson(J.obj(
        "ticketId", "t-offer-9",
        "fileName", "report.pdf",
        "sizeBytes", 4096L,
        "sha256", "b".repeat(64),
        "mime", "application/pdf",
        "targetScope", "workbench"));
    check("report.pdf".equals(offer.fileName) && "workbench".equals(offer.targetScope), "file.offer parsed cleanly");
  }

  private static void testWorkbenchConflictAndTombstoneMerge() {
    // 1. Concurrent memo edit: union checklist items + preserve differing text
    LumaLinkProtocol.SyncMemo localMemo = new LumaLinkProtocol.SyncMemo(
        "memo-1", "运营备忘", "手机端新增备注",
        List.of(new LumaLinkProtocol.SyncMemoItem("i1", "核对美区代理", true),
            new LumaLinkProtocol.SyncMemoItem("i2", "手机端待办", false)),
        1000L, false);
    LumaLinkProtocol.SyncMemo remoteMemo = new LumaLinkProtocol.SyncMemo(
        "memo-1", "运营备忘", "电脑端更新备注",
        List.of(new LumaLinkProtocol.SyncMemoItem("i1", "核对美区代理", true),
            new LumaLinkProtocol.SyncMemoItem("i3", "电脑端待办", false)),
        2000L, false);

    // 2. Concurrent cloud bookmark edit with differing extractCode -> conflict copy preserved!
    LumaLinkProtocol.SyncCloudBookmark localBm = new LumaLinkProtocol.SyncCloudBookmark(
        "bm-1", "设计素材包", "lanzou", "蓝奏云", "https://wwm.lanzoum.com/iDemo1", "1111", "旧码", 1000L, false);
    LumaLinkProtocol.SyncCloudBookmark remoteBm = new LumaLinkProtocol.SyncCloudBookmark(
        "bm-1", "设计素材包", "lanzou", "蓝奏云", "https://wwm.lanzoum.com/iDemo1", "8888", "新码", 2000L, false);

    // 3. Tombstone prevents stale webTool resurrection
    LumaLinkProtocol.SyncWebTool deletedTool = new LumaLinkProtocol.SyncWebTool(
        "tool-del", "旧工具", "https://old.example.com", "", "#0062CC", "globe", 5000L, true);
    LumaLinkProtocol.SyncWebTool staleTool = new LumaLinkProtocol.SyncWebTool(
        "tool-del", "旧工具", "https://old.example.com", "", "#0062CC", "globe", 4000L, false);

    LumaLinkProtocol.WorkbenchMergeResult res = LumaLinkProtocol.mergeWorkbench(
        List.of(localMemo), List.of(remoteMemo),
        List.of(localBm), List.of(remoteBm),
        List.of(deletedTool), List.of(staleTool));

    check(res.memos.size() == 1, "merged into 1 memo");
    LumaLinkProtocol.SyncMemo m = res.memos.get(0);
    check(m.items.size() == 3, "checklist union keeps all 3 items (no silent drop)");
    check(m.content.contains("电脑端更新备注") && m.content.contains("手机端新增备注"),
        "concurrent memo body text preserved: " + m.content);

    check(res.cloudBookmarks.size() == 2, "conflicting cloud bookmark preserves conflict copy");
    check("8888".equals(res.cloudBookmarks.get(0).extractCode), "newer extractCode is primary");
    check("1111".equals(res.cloudBookmarks.get(1).extractCode)
        && res.cloudBookmarks.get(1).title.endsWith(LumaLinkProtocol.CONFLICT_SUFFIX),
        "older extractCode preserved as conflict copy");

    check(res.webTools.size() == 1 && res.webTools.get(0).deleted, "tombstone blocks stale webTool resurrection");

    JSONObject wire = res.toResponseJson(1800000000000L);
    check(wire.has("serverNowMs") && wire.has("memos") && wire.has("cloudBookmarks")
        && wire.has("webTools") && wire.has("stats"), "workbench.sync response schema complete");
  }

  private static void testScopedInboxIsolationAndTabsList() throws Exception {
    String envUuid = "550e8400-e29b-41d4-a716-446655440002";
    LumaLinkProtocol.InboxItem scoped = LumaLinkProtocol.InboxItem.fromJson(J.obj(
        "id", "inb-1",
        "scope", envUuid,
        "kind", "url",
        "content", "https://seller.example.org/orders/998",
        "title", "日区新订单 #998",
        "createdAtMs", 1800000000000L));
    check(scoped.isScopedEnv(), "env uuid must be classified as scoped env inbox");
    check(!LumaLinkProtocol.allowsSystemClipboardWrite(scoped.scope),
        "scoped env inbox MUST NEVER allow Android system clipboard write!");

    // Simulated guard confirming zero global clipboard writes for scoped deliveries
    AtomicBoolean globalClipboardTouched = new AtomicBoolean(false);
    if (LumaLinkProtocol.allowsSystemClipboardWrite(scoped.scope)) {
      globalClipboardTouched.set(true);
    }
    check(!globalClipboardTouched.get(), "global clipboard remained untouched on scoped env delivery");

    LumaLinkProtocol.InboxItem clip = LumaLinkProtocol.InboxItem.fromJson(J.obj(
        "id", "inb-2",
        "scope", "clipboard",
        "kind", "text",
        "content", "hello world",
        "title", "剪贴板文本",
        "createdAtMs", 1800000000001L));
    check(!clip.isScopedEnv() && LumaLinkProtocol.allowsSystemClipboardWrite(clip.scope),
        "clipboard scope classified distinctly from scoped env");

    // tabs.list DTO roundtrip
    LumaLinkProtocol.SyncedTabItem tab = new LumaLinkProtocol.SyncedTabItem(
        envUuid, "日区电商店铺-02", "Example Domain", "https://example.org/orders", true);
    LumaLinkProtocol.SyncedTabItem restored = LumaLinkProtocol.SyncedTabItem.fromJson(tab.toJson());
    check(restored != null && envUuid.equals(restored.syncUuid)
        && "https://example.org/orders".equals(restored.url) && restored.active,
        "tabs.list item roundtrip");
  }

  public static void main(String[] args) throws Exception {
    testSyncedPayloadSlots();
    testCapabilitiesAndAlpn();
    testBlobTicketRegistryAndFraming();
    testDownloadAndFileOfferContracts();
    testWorkbenchConflictAndTombstoneMerge();
    testScopedInboxIsolationAndTabsList();
    System.out.println("  [OK] Phase2SyncProtocolTest (" + passed + " checks: /lumapocket/blob/1 + 6 Phase 2 RPCs + scoped inbox isolation)");
  }
}
