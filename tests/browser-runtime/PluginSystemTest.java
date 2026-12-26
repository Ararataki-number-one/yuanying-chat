package local.pocketchat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/** Pure-JVM regression suite for PocketChat 4.4.0 .pcplugin ecosystem, CloudDriveResolver, and MediaLinkResolver. */
public final class PluginSystemTest {
  private static int passed = 0;

  private static void check(boolean cond, String msg) {
    if (!cond) throw new AssertionError("FAILED: " + msg);
    passed++;
  }

  private static void expectIOException(RunnableWithIO action, String label) {
    try {
      action.run();
    } catch (IOException expected) {
      passed++;
      return;
    }
    throw new AssertionError("Expected IOException for: " + label);
  }

  private interface RunnableWithIO {
    void run() throws IOException;
  }

  public static void main(String[] args) throws Exception {
    File repoRoot = new File(System.getProperty("pocketchat.repo.root", ".")).getCanonicalFile();
    testCatalogAndMirrorIntegrity(repoRoot);
    testManifestSecurityAndValidation();
    testPluginStoreLifecycle(repoRoot);
    testCloudDriveResolver();
    testMediaLinkResolver();
    System.out.println("{\"passed\":" + passed + ",\"suite\":\"PluginSystemTest\",\"pureJvm\":true}");
  }

  private static void testCatalogAndMirrorIntegrity(File repoRoot) throws Exception {
    File pluginsDir = new File(repoRoot, "plugins");
    File mirrorDir = new File(repoRoot, "app/src/main/assets/plugins-mirror");
    File catalogFile = new File(pluginsDir, "catalog.json");
    File mirrorCatalog = new File(mirrorDir, "catalog.json");
    check(catalogFile.isFile(), "plugins/catalog.json exists");
    check(mirrorCatalog.isFile(), "assets/plugins-mirror/catalog.json exists");

    byte[] catBytes = Files.readAllBytes(catalogFile.toPath());
    byte[] mirCatBytes = Files.readAllBytes(mirrorCatalog.toPath());
    check(Sha256.hash(catBytes).equals(Sha256.hash(mirCatBytes)), "catalog.json matches mirror byte-for-byte");

    PluginManifest.Catalog catalog = PluginManifest.parseCatalog(new String(catBytes, StandardCharsets.UTF_8));
    check(catalog.schemaVersion == 1, "catalog schemaVersion == 1");
    check(catalog.plugins.size() == 9, "catalog ships 9 official lightweight .pcplugin modules");
    boolean hasPcRemote = false;
    for (PluginManifest entry : catalog.plugins) {
      if (PluginManifest.ID_PC_REMOTE_TRANSFER.equals(entry.id)
          && PluginManifest.KIND_PC_REMOTE_TRANSFER.equals(entry.kind)) {
        hasPcRemote = true;
      }
    }
    check(catalog.plugins.stream().anyMatch(e -> PluginManifest.ID_PC_REMOTE_DESKTOP.equals(e.id)
        && PluginManifest.KIND_PC_REMOTE_DESKTOP.equals(e.kind) && e.sizeBytes < 4096), "desktop module");
    check(catalog.plugins.stream().anyMatch(e -> PluginManifest.ID_AI_QUOTA.equals(e.id)
        && PluginManifest.KIND_AI_QUOTA.equals(e.kind) && e.sizeBytes < 4096), "AI quota module");
    check(hasPcRemote, "catalog includes pc-remote-transfer official module");

    // Stale remote catalog with fewer entries must never erase newer bundled modules
    PluginManifest.Catalog staleRemote = new PluginManifest.Catalog(1, "2026-12-24T00:00:00Z", catalog.plugins.subList(0, 2));
    PluginManifest.Catalog merged = PluginManifest.mergeCatalogs(catalog, staleRemote);
    check(merged.plugins.size() == 9, "mergeCatalogs preserves all 9 bundled modules against stale remote CDN");

    for (PluginManifest entry : catalog.plugins) {
      File pkg = new File(pluginsDir, entry.id + ".pcplugin");
      File mirPkg = new File(mirrorDir, entry.id + ".pcplugin");
      check(pkg.isFile(), "plugin package exists: " + entry.id);
      check(mirPkg.isFile(), "mirror package exists: " + entry.id);

      byte[] pkgBytes = Files.readAllBytes(pkg.toPath());
      byte[] mirBytes = Files.readAllBytes(mirPkg.toPath());
      check(pkgBytes.length == entry.sizeBytes, "catalog sizeBytes matches actual file: " + entry.id);
      String actualSha = Sha256.hash(pkgBytes);
      check(actualSha.equals(entry.sha256), "catalog sha256 matches actual file: " + entry.id);
      check(actualSha.equals(Sha256.hash(mirBytes)), "mirror sha256 matches actual file: " + entry.id);

      PluginManifest parsed = PluginManifest.parsePackage(pkgBytes);
      check(parsed.id.equals(entry.id), "package id matches catalog");
      check("GPL-3.0".equals(parsed.license), "package license is GPL-3.0");
      check(entry.downloadUrl.startsWith("https://raw.githubusercontent.com/Ararataki-number-one/yuanying-chat/main/plugins/"),
          "catalog downloadUrl points to official repo");
    }
  }

  private static void testManifestSecurityAndValidation() throws Exception {
    byte[] validBytes = PluginManifest.buildCustomWebToolJson(
        "custom-tool-alpha", "Alpha Tool", "https://chat.deepseek.com/", "sparkles", "#0062CC", -1, "Test", PluginManifest.SIZE_2X1)
        .getBytes(StandardCharsets.UTF_8);
    String goodSha = Sha256.hash(validBytes);
    check(goodSha.equals(PluginManifest.verifyIntegrity(validBytes, goodSha)), "SHA-256 verification succeeds");
    PluginManifest customTool = PluginManifest.parsePackage(validBytes);
    check(PluginManifest.SIZE_2X1.equals(customTool.defaultWidgetSize), "custom tool preserves 2x1 widget size");

    byte[] noteBytes = PluginManifest.buildCustomNoteCardJson(
        "custom-note-beta", "灵感速记", "第一条灵感\n第二条灵感", "note.text", "#9A4D1A", PluginManifest.SIZE_2X2)
        .getBytes(StandardCharsets.UTF_8);
    PluginManifest noteManifest = PluginManifest.parsePackage(noteBytes);
    check(PluginManifest.KIND_WIDGET_NOTE.equals(noteManifest.kind), "custom note card kind valid");
    check(PluginManifest.SIZE_2X2.equals(noteManifest.defaultWidgetSize), "custom note card preserves 2x2 size");

    byte[] tampered = validBytes.clone();
    tampered[tampered.length - 2] ^= 0x01;
    expectIOException(() -> PluginManifest.verifyIntegrity(tampered, goodSha), "tampered SHA-256 rejected");

    // Block malicious schemes (file://, javascript:, localhost/private IPs)
    expectIOException(() -> PluginManifest.buildCustomWebToolJson(
        "custom-evil-1", "Evil", "file:///etc/passwd", "globe", "#0062CC", 0, ""), "file:// blocked");
    expectIOException(() -> PluginManifest.buildCustomWebToolJson(
        "custom-evil-2", "Evil", "javascript:alert(1)", "globe", "#0062CC", 0, ""), "javascript: blocked");
    expectIOException(() -> PluginManifest.buildCustomWebToolJson(
        "custom-evil-3", "Evil", "http://127.0.0.1:8080/admin", "globe", "#0062CC", 0, ""), "localhost blocked");
    expectIOException(() -> PluginManifest.buildCustomWebToolJson(
        "../escape", "Evil", "https://example.com/", "globe", "#0062CC", 0, ""), "path traversal ID blocked");

    // Block plaintext HTTP for catalog/plugin downloadUrl
    expectIOException(() -> PluginManifest.requirePublicUrl(
        "http://example.com/a.pcplugin", true, "插件下载地址"), "http downloadUrl rejected when httpsOnly");
  }

  private static void testPluginStoreLifecycle(File repoRoot) throws Exception {
    File tmpDir = Files.createTempDirectory("pocketchat-pluginstore-").toFile();
    try {
      PluginStore store = new PluginStore(tmpDir);
      // Must default to 0 preinstalled plugins!
      check(store.listInstalled().isEmpty(), "fresh PluginStore has 0 preinstalled plugins");

      byte[] p1 = Files.readAllBytes(new File(repoRoot, "plugins/cloud-drive-downloader.pcplugin").toPath());
      byte[] p2 = Files.readAllBytes(new File(repoRoot, "plugins/video-media-downloader.pcplugin").toPath());
      byte[] p3 = Files.readAllBytes(new File(repoRoot, "plugins/widget-timer.pcplugin").toPath());
      byte[] p4 = Files.readAllBytes(new File(repoRoot, "plugins/widget-memo.pcplugin").toPath());
      byte[] p5 = Files.readAllBytes(new File(repoRoot, "plugins/widget-section.pcplugin").toPath());
      String sha1 = Sha256.hash(p1);
      String sha2 = Sha256.hash(p2);
      String sha3 = Sha256.hash(p3);
      String sha4 = Sha256.hash(p4);
      String sha5 = Sha256.hash(p5);

      // Tampered install must fail closed
      byte[] badP1 = p1.clone();
      badP1[10] ^= 0x20;
      expectIOException(() -> store.install(badP1, sha1, PluginStore.SOURCE_MARKETPLACE), "store rejects tampered package");
      check(store.listInstalled().isEmpty(), "failed install leaves store empty");

      // Install mixed Bento sizes: 2x2, 1x1, 1x1, 2x2, divider
      store.install(p1, sha1, PluginStore.SOURCE_MARKETPLACE);
      store.install(p2, sha2, PluginStore.SOURCE_MARKETPLACE);
      store.install(p3, sha3, PluginStore.SOURCE_MARKETPLACE);
      store.install(p4, sha4, PluginStore.SOURCE_MARKETPLACE);
      store.install(p5, sha5, PluginStore.SOURCE_MARKETPLACE);
      List<PluginStore.InstalledPlugin> list = store.listInstalled();
      check(list.size() == 5, "5 modules installed");
      check(PluginManifest.ID_CLOUD_DRIVE.equals(list.get(0).manifest.id), "initial order[0] is cloud drive");
      check(PluginManifest.ID_VIDEO_MEDIA.equals(list.get(1).manifest.id), "initial order[1] is video media");

      // Bento 2-column packing: [2x2] -> full, [1x1, 1x1] -> pair, [2x2] -> full, [divider] -> full
      List<PluginStore.BentoRow> rows = PluginStore.packBentoRows(list);
      check(rows.size() == 4, "5 mixed modules pack into 4 Bento rows");
      check(!rows.get(0).isPair && PluginManifest.ID_CLOUD_DRIVE.equals(rows.get(0).primary.manifest.id), "row 0 is full 2x2 cloud drive");
      check(rows.get(1).isPair
          && PluginManifest.ID_VIDEO_MEDIA.equals(rows.get(1).primary.manifest.id)
          && rows.get(1).secondary != null
          && PluginManifest.ID_WIDGET_TIMER.equals(rows.get(1).secondary.manifest.id), "row 1 pairs 1x1 video + 1x1 timer");
      check(!rows.get(2).isPair && PluginManifest.ID_WIDGET_MEMO.equals(rows.get(2).primary.manifest.id), "row 2 is full 2x2 memo");
      check(!rows.get(3).isPair && PluginManifest.ID_WIDGET_SECTION.equals(rows.get(3).primary.manifest.id), "row 3 is full divider");

      // Custom appearance (title, size morph, accent, icon) & widget data & workspace header persistence
      check(store.updateAppearance(PluginManifest.ID_WIDGET_TIMER, "深度专注", PluginManifest.SIZE_2X1, "#1E7A45", "flame.fill"),
          "updateAppearance succeeds");
      check(store.updateWidgetData(PluginManifest.ID_WIDGET_MEMO, "{\"items\":[{\"id\":\"x1\",\"text\":\"已勾选任务\",\"done\":true}]}"),
          "updateWidgetData succeeds");
      store.setWorkspaceHeader("我的效率台", "只装真正顺手的模块");

      // Reorder: move video-media up
      check(store.move(PluginManifest.ID_VIDEO_MEDIA, -1), "move up returns true");
      list = store.listInstalled();
      check(PluginManifest.ID_VIDEO_MEDIA.equals(list.get(0).manifest.id), "reordered[0] is video media");
      check(PluginManifest.ID_CLOUD_DRIVE.equals(list.get(1).manifest.id), "reordered[1] is cloud drive");

      // Lone 1x1 at index 0 before 2x2 produces paired row with null secondary slot
      List<PluginStore.BentoRow> loneRows = PluginStore.packBentoRows(list);
      check(loneRows.get(0).isPair && loneRows.get(0).secondary == null, "lone 1x1 pairs with open add slot");

      // Re-instantiate store from disk to verify persistence of order, appearance, data, and workspace header
      PluginStore reloaded = new PluginStore(tmpDir);
      check(PluginManifest.ID_VIDEO_MEDIA.equals(reloaded.listInstalled().get(0).manifest.id), "order persists across restart");
      PluginStore.InstalledPlugin reloadedTimer = reloaded.getInstalled(PluginManifest.ID_WIDGET_TIMER);
      check("深度专注".equals(reloadedTimer.displayTitle(false)), "custom title persists");
      check(PluginManifest.SIZE_2X1.equals(reloadedTimer.effectiveWidgetSize()), "morphed 2x1 widget size persists");
      check("#1E7A45".equals(reloadedTimer.effectiveAccentHex()), "custom accent persists");
      check("flame.fill".equals(reloadedTimer.effectiveIconSymbol()), "custom icon persists");
      PluginStore.InstalledPlugin reloadedMemo = reloaded.getInstalled(PluginManifest.ID_WIDGET_MEMO);
      check(reloadedMemo.record.widgetDataJson.contains("已勾选任务"), "memo widget data persists");
      PluginStore.WorkspaceHeader header = reloaded.getWorkspaceHeader();
      check("我的效率台".equals(header.title) && "只装真正顺手的模块".equals(header.subtitle), "workspace header persists");

      // Disable & re-enable
      check(reloaded.setEnabled(PluginManifest.ID_CLOUD_DRIVE, false), "disable plugin");
      check(!reloaded.getInstalled(PluginManifest.ID_CLOUD_DRIVE).record.enabled, "disabled state persisted");
      check(reloaded.setEnabled(PluginManifest.ID_CLOUD_DRIVE, true), "re-enable plugin");
      check(reloaded.getInstalled(PluginManifest.ID_CLOUD_DRIVE).record.enabled, "enabled state persisted");

      // Uninstall one and verify clean removal
      check(reloaded.uninstall(PluginManifest.ID_VIDEO_MEDIA), "uninstall succeeds");
      check(reloaded.listInstalled().size() == 4, "4 modules remaining after uninstall");
      check(!new File(tmpDir, PluginManifest.ID_VIDEO_MEDIA + ".pcplugin").exists(), "package file deleted on uninstall");
    } finally {
      deleteRecursive(tmpDir);
    }
  }

  private static void testCloudDriveResolver() throws Exception {
    // 1. Share text + password auto extraction across all major drives
    CloudDriveResolver.ShareInput lz = CloudDriveResolver.extractShare(
        "资源分享 https://wwm.lanzoum.com/iXyZ123ab 密码：8k9p 请及时保存", "");
    check(lz != null && lz.provider == CloudDriveResolver.Provider.LANZOU, "Lanzou detected");
    check("8k9p".equals(lz.password), "Lanzou password extracted");

    CloudDriveResolver.ShareInput p123 = CloudDriveResolver.extractShare(
        "123云盘链接：https://www.123pan.com/s/AbCd-1234 提取码: 6688", "");
    check(p123 != null && p123.provider == CloudDriveResolver.Provider.PAN123, "123Pan detected");
    check("AbCd-1234".equals(p123.shareKey), "123Pan shareKey extracted");
    check("6688".equals(p123.password), "123Pan password extracted");

    CloudDriveResolver.ShareInput qk = CloudDriveResolver.extractShare(
        "我用夸克网盘分享了「设计稿」，链接：https://pan.quark.cn/s/99aa88bb77cc?pwd=mnbv", "");
    check(qk != null && qk.provider == CloudDriveResolver.Provider.QUARK, "Quark detected");
    check("mnbv".equals(qk.password), "Quark query pwd extracted");

    CloudDriveResolver.ShareInput bd = CloudDriveResolver.extractShare(
        "链接: https://pan.baidu.com/s/1abcDEFg 提取码: x9y8", "");
    check(bd != null && bd.provider == CloudDriveResolver.Provider.BAIDU && "x9y8".equals(bd.password), "Baidu detected");

    CloudDriveResolver.ShareInput ali = CloudDriveResolver.extractShare("https://www.alipan.com/s/testKey123", "");
    check(ali != null && ali.provider == CloudDriveResolver.Provider.ALIYUN, "Aliyun detected");

    CloudDriveResolver.ShareInput direct = CloudDriveResolver.extractShare("https://cdn.example.org/files/report.pdf", "");
    check(direct != null && direct.provider == CloudDriveResolver.Provider.DIRECT, "Direct HTTP classified");

    // 2. Lanzou HTML + AJAX JSON clean-room parsing
    String lzHtml = "<iframe class=\"ifr2\" src=\"/fn?abc123456\"></iframe>";
    check("/fn?abc123456".equals(CloudDriveResolver.extractLanzouIframeSrc(lzHtml)), "Lanzou iframe extracted");
    String lzSignHtml = "// 'sign':'decoy_commented_out_sign_value_123456'\nvar wp_sign = 'REAL_SIGN_VALUE_ABCDEFGHIJKLMNOPQRSTUVWXYZ';";
    check("REAL_SIGN_VALUE_ABCDEFGHIJKLMNOPQRSTUVWXYZ".equals(CloudDriveResolver.extractLanzouSign(lzSignHtml)), "Lanzou active sign skips comments");

    CloudDriveResolver.FileItem lzFile = CloudDriveResolver.parseLanzouFileAjax(
        "{\"zt\":1,\"dom\":\"https://vip.d0.baidupan.com\",\"url\":\"?abc123\",\"inf\":\"PocketChat-Demo.apk\"}",
        "fallback.apk", "12.4 MB", "https://wwm.lanzoum.com/iXyZ123ab", "UA");
    check(lzFile != null && "PocketChat-Demo.apk".equals(lzFile.name), "Lanzou file ajax parsed");
    check(lzFile.downloadUrl.startsWith("https://vip.d0.baidupan.com/file/"), "Lanzou direct URL assembled");

    List<CloudDriveResolver.FileItem> lzFolder = CloudDriveResolver.parseLanzouFolderAjax(
        "{\"zt\":1,\"text\":[{\"id\":\"iFile001\",\"name_all\":\"Arch_Spec.pdf\",\"size\":\"4.2 MB\"},{\"id\":\"iFile002\",\"name_all\":\"Build.zip\",\"size\":\"18.0 MB\"}]}",
        "https://wwm.lanzoum.com", "UA");
    check(lzFolder.size() == 2 && "Arch_Spec.pdf".equals(lzFolder.get(0).name), "Lanzou folder ajax parsed");

    // 3. 123Pan public API JSON parsing
    String pan123Json = "{\"code\":0,\"message\":\"ok\",\"data\":{\"InfoList\":["
        + "{\"FileId\":101,\"FileName\":\"Release_Notes.pdf\",\"Type\":0,\"Size\":204800,\"DownloadUrl\":\"https://dl.123pan.com/f/101\"},"
        + "{\"FileId\":102,\"FileName\":\"SubFolder\",\"Type\":1,\"Size\":0},"
        + "{\"FileId\":103,\"FileName\":\"App_Arm64.apk\",\"Type\":0,\"Size\":10485760,\"DownloadUrl\":\"https://dl.123pan.com/f/103\"}"
        + "]}}";
    List<CloudDriveResolver.FileItem> panItems = CloudDriveResolver.parse123PanShareList(pan123Json, "https://www.123pan.com/s/AbCd-1234", "UA");
    check(panItems.size() == 2, "123Pan parses 2 files and skips folder entry");
    check("Release_Notes.pdf".equals(panItems.get(0).name) && panItems.get(0).sizeBytes == 204800, "123Pan file metadata parsed");
    check("https://dl.123pan.com/f/999".equals(
        CloudDriveResolver.parse123PanDownloadUrl("{\"code\":0,\"data\":{\"DownloadURL\":\"https://dl.123pan.com/f/999\"}}")),
        "123Pan download info URL parsed");

    // 4. GitHub Release multi-asset parser & multi-URL batch extractor
    String ghJson = "{\"name\":\"4.3.4\",\"assets\":["
        + "{\"id\":1,\"name\":\"PocketChat-4.3.4-chromium-arm64.apk\",\"size\":224634728,\"content_type\":\"application/vnd.android.package-archive\",\"browser_download_url\":\"https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v4.3.4-chromium/PocketChat-4.3.4-chromium-arm64.apk\"},"
        + "{\"id\":2,\"name\":\"release-manifest.json\",\"size\":3106,\"content_type\":\"application/json\",\"browser_download_url\":\"https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v4.3.4-chromium/release-manifest.json\"}"
        + "]}";
    List<CloudDriveResolver.FileItem> ghAssets = CloudDriveResolver.parseGitHubReleaseAssets(ghJson, "https://github.com/Ararataki-number-one/yuanying-chat/releases/tag/v4.3.4-chromium", "UA");
    check(ghAssets.size() == 2 && "PocketChat-4.3.4-chromium-arm64.apk".equals(ghAssets.get(0).name), "GitHub Release multi-asset list parsed");
    List<String> batchUrls = CloudDriveResolver.extractAllUrls("https://example.org/a.pdf\nhttps://example.org/b.zip");
    check(batchUrls.size() == 2, "Multi-URL batch extraction splits 2 URLs");
  }

  private static void testMediaLinkResolver() {
    // 1. Share-copy extraction
    MediaLinkResolver.ExtractedLink bili = MediaLinkResolver.extractLink("【超清演示】来看这个视频 https://b23.tv/AbCdEf1 很不错");
    check(bili != null && bili.platform == MediaLinkResolver.Platform.BILIBILI, "Bilibili shortlink extracted");

    MediaLinkResolver.ExtractedLink bareBv = MediaLinkResolver.extractLink("推荐看 BV1xx411c7mD 这个教程");
    check(bareBv != null && bareBv.platform == MediaLinkResolver.Platform.BILIBILI && "BV1xx411c7mD".equals(bareBv.bvid), "Bare BV extracted");

    MediaLinkResolver.ExtractedLink xhs = MediaLinkResolver.extractLink("发现好图 http://xhslink.com/a/abc123 复制打开小红书");
    check(xhs != null && xhs.platform == MediaLinkResolver.Platform.XIAOHONGSHU, "Xiaohongshu extracted");

    MediaLinkResolver.ExtractedLink dy = MediaLinkResolver.extractLink("4.82 复制打开抖音 https://v.douyin.com/iXYz1234/");
    check(dy != null && dy.platform == MediaLinkResolver.Platform.DOUYIN, "Douyin extracted");

    MediaLinkResolver.ExtractedLink hls = MediaLinkResolver.extractLink("https://cdn.example.org/live/master.m3u8?token=1");
    check(hls != null && hls.platform == MediaLinkResolver.Platform.HLS, "HLS m3u8 classified");

    MediaLinkResolver.ExtractedLink mp4 = MediaLinkResolver.extractLink("https://cdn.example.org/clips/demo.mp4");
    check(mp4 != null && mp4.platform == MediaLinkResolver.Platform.DIRECT_MEDIA, "Direct mp4 classified");

    // 2. Bilibili DASH video + audio pairing & audio-only M4A
    String biliDash = "{\"code\":0,\"data\":{\"dash\":{"
        + "\"video\":[{\"id\":80,\"height\":1080,\"codecs\":\"avc1.640032\",\"bandwidth\":2400000,\"baseUrl\":\"https://upos.bilivideo.com/v1080.m4s\"},"
        + "{\"id\":64,\"height\":720,\"codecs\":\"avc1.64001f\",\"bandwidth\":1200000,\"baseUrl\":\"https://upos.bilivideo.com/v720.m4s\"}],"
        + "\"audio\":[{\"id\":30280,\"bandwidth\":192000,\"baseUrl\":\"https://upos.bilivideo.com/a192.m4s\"}]}}}";
    List<MediaLinkResolver.StreamOption> biliStreams =
        MediaLinkResolver.parseBilibiliPlayUrlJson(biliDash, 120, "https://www.bilibili.com/", "UA");
    check(biliStreams.size() == 3, "Bilibili DASH produces 1080P + 720P + Audio-only");
    check(biliStreams.get(0).needsDashMux(), "1080P DASH flags needsDashMux for native MediaMuxer");
    check(biliStreams.get(2).isAudioOnly && "m4a".equals(biliStreams.get(2).ext), "Audio-only M4A option present");

    // 3. HTML gallery + video extraction (Xiaohongshu / OpenGraph)
    String xhsHtml = "<html><head><meta property=\"og:title\" content=\"周末摄影合集\"/>"
        + "</head><body><script>window.__INITIAL_STATE__={\"imageList\":[{\"urlDefault\":\"https:\\/\\/sns-img.xhscdn.com\\/1.jpg\"},"
        + "{\"urlDefault\":\"https:\\/\\/sns-img.xhscdn.com\\/2.jpg\"}]}</script></body></html>";
    MediaLinkResolver.MediaResult gallery = MediaLinkResolver.parseHtmlMedia(
        MediaLinkResolver.Platform.XIAOHONGSHU, "https://www.xiaohongshu.com/explore/123", xhsHtml, "UA");
    check("周末摄影合集".equals(gallery.title) && gallery.images.size() == 2, "Xiaohongshu 2-image gallery extracted");

    // 4. HLS Master & Media Playlist parsing + DRM detection
    String masterM3u8 = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1920x1080\n1080p/index.m3u8\n"
        + "#EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720\n720p/index.m3u8\n";
    MediaLinkResolver.HlsPlaylist master = MediaLinkResolver.parseHlsPlaylist(masterM3u8, "https://cdn.example.org/hls/master.m3u8", "UA");
    check(master.isMaster && master.variants.size() == 2, "HLS master playlist variants parsed");
    check("https://cdn.example.org/hls/1080p/index.m3u8".equals(master.variants.get(0).videoUrl), "HLS relative variant resolved");

    String mediaM3u8 = "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXTINF:4.5,\nseg1.m4s\n#EXTINF:5.5,\nseg2.m4s\n#EXT-X-ENDLIST\n";
    MediaLinkResolver.HlsPlaylist media = MediaLinkResolver.parseHlsPlaylist(mediaM3u8, "https://cdn.example.org/hls/1080p/index.m3u8", "UA");
    check(!media.isMaster && media.segmentUrls.size() == 2, "HLS media segments parsed");
    check("https://cdn.example.org/hls/1080p/init.mp4".equals(media.initMapUrl), "HLS fMP4 init map resolved");
    check(Math.abs(media.totalDurationSec - 10.0) < 0.01, "HLS total duration summed");

    String drmM3u8 = "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"https://cdn.example.org/k\"\n#EXTINF:4.0,\nseg1.ts\n";
    MediaLinkResolver.HlsPlaylist drm = MediaLinkResolver.parseHlsPlaylist(drmM3u8, "https://cdn.example.org/hls/drm.m3u8", "UA");
    check(drm.hasUnsupportedDrm, "HLS DRM detected cleanly");
  }

  private static void deleteRecursive(File file) {
    if (file == null || !file.exists()) return;
    File[] children = file.listFiles();
    if (children != null) {
      for (File c : children) deleteRecursive(c);
    }
    file.delete();
  }
}
