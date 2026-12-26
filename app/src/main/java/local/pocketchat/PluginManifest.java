package local.pocketchat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Pure-JVM schema & security validator for PocketChat on-demand .pcplugin manifests and catalogs.
 * Enforces Android 15 W^X safety (data/rules only, zero executable binaries) and strict public HTTP(S) URLs.
 */
final class PluginManifest {
  static final int SCHEMA_VERSION = 1;
  static final int MAX_PACKAGE_BYTES = 256 * 1024;
  static final int MAX_CATALOG_BYTES = 512 * 1024;
  static final String REPO = "Ararataki-number-one/yuanying-chat";
  static final String DEFAULT_CATALOG_URL =
      "https://raw.githubusercontent.com/" + REPO + "/main/plugins/catalog.json";

  static final String ID_CLOUD_DRIVE = "cloud-drive-downloader";
  static final String ID_VIDEO_MEDIA = "video-media-downloader";
  static final String ID_WIDGET_MEMO = "widget-memo";
  static final String ID_WIDGET_TIMER = "widget-timer";
  static final String ID_WIDGET_CLIPBOARD = "widget-clipboard";
  static final String ID_WIDGET_SECTION = "widget-section";
  static final String ID_AI_QUOTA = "ai-quota-radar";
  static final String KIND_AI_QUOTA = "ai_quota_radar";
  static final String ID_PC_REMOTE_DESKTOP = "pc-remote-desktop";
  static final String ID_PC_REMOTE_TRANSFER = "pc-remote-transfer";

  static final String KIND_CLOUD_DRIVE = "cloud_drive";
  static final String KIND_VIDEO_DOWNLOADER = "video_downloader";
  static final String KIND_PC_REMOTE_DESKTOP = "pc_remote_desktop";
  static final String KIND_PC_REMOTE_TRANSFER = "pc_remote_transfer";
  static final String KIND_WEB_TOOL = "web_tool";
  static final String KIND_CUSTOM_EXTRACTOR = "custom_extractor";
  static final String KIND_WIDGET_MEMO = "widget_memo";
  static final String KIND_WIDGET_TIMER = "widget_timer";
  static final String KIND_WIDGET_CLIPBOARD = "widget_clipboard";
  static final String KIND_WIDGET_DIVIDER = "widget_divider";
  static final String KIND_WIDGET_NOTE = "widget_note";

  static final String CAT_DOWNLOAD = "download";
  static final String CAT_WIDGET = "widget";
  static final String CAT_PRODUCTIVITY = "productivity";
  static final String CAT_CUSTOM = "custom";

  static final String SIZE_1X1 = "1x1";
  static final String SIZE_2X1 = "2x1";
  static final String SIZE_2X2 = "2x2";
  static final String SIZE_DIVIDER = "divider";

  static final String DEFAULT_VERSION = "1.0.0";
  static final String SAMPLE_HTTPS_URL = "https://example.com/";
  static final String SAMPLE_PLUGIN_URL =
      "https://raw.githubusercontent.com/" + REPO + "/main/plugins/cloud-drive-downloader.pcplugin";

  final int schemaVersion;
  final String id;
  final String name;
  final String nameEn;
  final String version;
  final int versionCode;
  final String category;
  final String kind;
  final String defaultWidgetSize;
  final String iconSymbol;
  final String accentHex;
  final String description;
  final String descriptionEn;
  final List<String> supportedSites;
  final String author;
  final String license;
  final String homepageUrl;
  final String entryUrl;
  final int defaultSlot;
  final JSONObject rules;
  final long sizeBytes;
  final String sha256;
  final String downloadUrl;
  final String rawJson;

  private PluginManifest(
      int schemaVersion,
      String id,
      String name,
      String nameEn,
      String version,
      int versionCode,
      String category,
      String kind,
      String defaultWidgetSize,
      String iconSymbol,
      String accentHex,
      String description,
      String descriptionEn,
      List<String> supportedSites,
      String author,
      String license,
      String homepageUrl,
      String entryUrl,
      int defaultSlot,
      JSONObject rules,
      long sizeBytes,
      String sha256,
      String downloadUrl,
      String rawJson) {
    this.schemaVersion = schemaVersion;
    this.id = id;
    this.name = name;
    this.nameEn = nameEn;
    this.version = version;
    this.versionCode = versionCode;
    this.category = category;
    this.kind = kind;
    this.defaultWidgetSize = defaultWidgetSize;
    this.iconSymbol = iconSymbol;
    this.accentHex = accentHex;
    this.description = description;
    this.descriptionEn = descriptionEn;
    this.supportedSites = Collections.unmodifiableList(supportedSites);
    this.author = author;
    this.license = license;
    this.homepageUrl = homepageUrl;
    this.entryUrl = entryUrl;
    this.defaultSlot = defaultSlot;
    this.rules = rules;
    this.sizeBytes = sizeBytes;
    this.sha256 = sha256;
    this.downloadUrl = downloadUrl;
    this.rawJson = rawJson;
  }

  static final class Catalog {
    final int schemaVersion;
    final String updatedAt;
    final List<PluginManifest> plugins;

    Catalog(int schemaVersion, String updatedAt, List<PluginManifest> plugins) {
      this.schemaVersion = schemaVersion;
      this.updatedAt = updatedAt;
      this.plugins = Collections.unmodifiableList(plugins);
    }
  }

  /**
   * Merges a remote/cached catalog with the APK's bundled mirror catalog so a stale CDN response
   * can never erase or downgrade newly shipped official modules while still accepting newer remote additions.
   */
  static Catalog mergeCatalogs(Catalog bundled, Catalog remote) {
    if (remote == null || remote.plugins.isEmpty()) {
      return bundled != null ? bundled : new Catalog(SCHEMA_VERSION, "", Collections.emptyList());
    }
    if (bundled == null || bundled.plugins.isEmpty()) {
      return remote;
    }
    java.util.LinkedHashMap<String, PluginManifest> merged = new java.util.LinkedHashMap<>();
    for (PluginManifest b : bundled.plugins) {
      merged.put(b.id, b);
    }
    for (PluginManifest r : remote.plugins) {
      PluginManifest cur = merged.get(r.id);
      if (cur == null || r.versionCode > cur.versionCode) {
        merged.put(r.id, r);
      }
    }
    String updatedAt = (remote.updatedAt != null && remote.updatedAt.compareTo(bundled.updatedAt) > 0)
        ? remote.updatedAt : bundled.updatedAt;
    return new Catalog(SCHEMA_VERSION, updatedAt, new ArrayList<>(merged.values()));
  }

  String displayName(boolean english) {
    return english && !nameEn.isEmpty() ? nameEn : name;
  }

  String displayDescription(boolean english) {
    return english && !descriptionEn.isEmpty() ? descriptionEn : description;
  }

  static boolean validId(String id) {
    return id != null && id.matches("^[a-z0-9][a-z0-9-]{1,47}$");
  }

  static boolean validSha256(String hash) {
    return hash != null && hash.matches("^[a-f0-9]{64}$");
  }

  static boolean validKind(String kind) {
    return KIND_CLOUD_DRIVE.equals(kind)
        || KIND_VIDEO_DOWNLOADER.equals(kind)
        || KIND_AI_QUOTA.equals(kind) || KIND_PC_REMOTE_DESKTOP.equals(kind)
        || KIND_PC_REMOTE_TRANSFER.equals(kind)
        || KIND_WEB_TOOL.equals(kind)
        || KIND_CUSTOM_EXTRACTOR.equals(kind)
        || KIND_WIDGET_MEMO.equals(kind)
        || KIND_WIDGET_TIMER.equals(kind)
        || KIND_WIDGET_CLIPBOARD.equals(kind)
        || KIND_WIDGET_DIVIDER.equals(kind)
        || KIND_WIDGET_NOTE.equals(kind);
  }

  static String normalizeCategory(String category) {
    if (CAT_DOWNLOAD.equals(category)
        || CAT_WIDGET.equals(category)
        || CAT_PRODUCTIVITY.equals(category)
        || CAT_CUSTOM.equals(category)) {
      return category;
    }
    return CAT_CUSTOM;
  }

  static String normalizeWidgetSize(String raw, String kind) {
    if (KIND_WIDGET_DIVIDER.equals(kind)) return SIZE_DIVIDER;
    if (SIZE_1X1.equals(raw) || SIZE_2X1.equals(raw) || SIZE_2X2.equals(raw)) {
      return raw;
    }
    if (KIND_CLOUD_DRIVE.equals(kind) || KIND_WIDGET_MEMO.equals(kind) || KIND_AI_QUOTA.equals(kind) || KIND_PC_REMOTE_DESKTOP.equals(kind)
        || KIND_PC_REMOTE_TRANSFER.equals(kind)) return SIZE_2X2;
    if (KIND_WIDGET_CLIPBOARD.equals(kind)) return SIZE_2X1;
    return SIZE_1X1;
  }

  static boolean validIcon(String symbol) {
    return symbol != null && symbol.matches("^[a-z0-9]+(?:\\.[a-z0-9]+)*$") && symbol.length() <= 64;
  }

  static String normalizeAccentHex(String raw) {
    String clean = raw == null ? "" : raw.trim();
    if (clean.matches("^#[0-9A-Fa-f]{6}$")) return clean.toUpperCase(Locale.ROOT);
    return "#0062CC";
  }

  static String requirePublicUrl(String raw, boolean httpsOnly, String label) throws IOException {
    String clean = raw == null ? "" : raw.trim();
    if (clean.isEmpty()) return "";
    if (httpsOnly && !clean.toLowerCase(Locale.ROOT).startsWith("https://")) {
      throw new IOException(label + " 必须使用 HTTPS 公开地址");
    }
    if (!BrowserAddressPolicy.allowed(clean)) {
      throw new IOException(label + " 不符合安全网页地址策略（禁止 file://、javascript: 或内网地址）");
    }
    return BrowserAddressPolicy.normalizeInput(clean);
  }

  static String verifyIntegrity(byte[] rawBytes, String expectedSha256) throws IOException {
    if (rawBytes == null || rawBytes.length == 0) {
      throw new IOException("插件包内容为空");
    }
    if (rawBytes.length > MAX_PACKAGE_BYTES) {
      throw new IOException("插件包超出 256 KB 轻量化上限");
    }
    String actual = Sha256.hash(rawBytes);
    if (expectedSha256 != null && !expectedSha256.trim().isEmpty()) {
      String norm = expectedSha256.trim().toLowerCase(Locale.ROOT);
      if (!validSha256(norm) || !norm.equals(actual)) {
        throw new IOException("插件包 SHA-256 校验失败，已中止安装");
      }
    }
    return actual;
  }

  static PluginManifest parsePackage(byte[] rawBytes) throws IOException {
    if (rawBytes == null || rawBytes.length == 0) {
      throw new IOException("插件包内容为空");
    }
    if (rawBytes.length > MAX_PACKAGE_BYTES) {
      throw new IOException("插件包超出 256 KB 轻量化上限");
    }
    String text = new String(rawBytes, StandardCharsets.UTF_8);
    return parsePackage(text, rawBytes.length, Sha256.hash(rawBytes));
  }

  static PluginManifest parsePackage(String rawJson) throws IOException {
    if (rawJson == null || rawJson.trim().isEmpty()) {
      throw new IOException("插件清单 JSON 不能为空");
    }
    byte[] bytes = rawJson.getBytes(StandardCharsets.UTF_8);
    if (bytes.length > MAX_PACKAGE_BYTES) {
      throw new IOException("插件清单超出 256 KB 上限");
    }
    return parsePackage(rawJson, bytes.length, Sha256.hash(bytes));
  }

  private static PluginManifest parsePackage(String rawJson, long actualSize, String actualSha) throws IOException {
    final JSONObject obj;
    try {
      obj = new JSONObject(rawJson);
    } catch (JSONException bad) {
      throw new IOException("插件清单不是有效的 JSON 格式", bad);
    }
    return parseObject(obj, false, actualSize, actualSha, rawJson);
  }

  static Catalog parseCatalog(String rawJson) throws IOException {
    if (rawJson == null || rawJson.trim().isEmpty()) {
      throw new IOException("组件市场目录为空");
    }
    if (rawJson.getBytes(StandardCharsets.UTF_8).length > MAX_CATALOG_BYTES) {
      throw new IOException("组件市场目录超出大小上限");
    }
    final JSONObject obj;
    try {
      obj = new JSONObject(rawJson);
    } catch (JSONException bad) {
      throw new IOException("组件市场目录 JSON 解析失败", bad);
    }
    int schema = obj.optInt("schemaVersion", 0);
    if (schema != SCHEMA_VERSION) {
      throw new IOException("不支持的组件目录协议版本：" + schema);
    }
    String updatedAt = obj.optString("updatedAt", "").trim();
    JSONArray arr = obj.optJSONArray("plugins");
    if (arr == null) {
      throw new IOException("组件目录缺少 plugins 列表");
    }
    List<PluginManifest> list = new ArrayList<>(arr.length());
    for (int i = 0; i < arr.length(); i++) {
      JSONObject entry = arr.optJSONObject(i);
      if (entry == null) continue;
      list.add(parseObject(entry, true, entry.optLong("sizeBytes", 0L), entry.optString("sha256", ""), ""));
    }
    return new Catalog(schema, updatedAt, list);
  }

  private static PluginManifest parseObject(
      JSONObject obj,
      boolean catalogEntry,
      long sizeBytes,
      String sha256,
      String rawJson) throws IOException {
    int schema = obj.optInt("schemaVersion", SCHEMA_VERSION);
    if (schema != SCHEMA_VERSION) {
      throw new IOException("不支持的 .pcplugin 协议版本：" + schema);
    }
    String id = obj.optString("id", "").trim();
    if (!validId(id)) {
      throw new IOException("模块 ID 无效（仅限 2-48 位小写字母、数字与短横线）");
    }
    String name = cleanText(obj.optString("name", ""), 48);
    if (name.isEmpty()) {
      throw new IOException("模块名称不能为空");
    }
    String nameEn = cleanText(obj.optString("nameEn", ""), 64);
    String version = cleanText(obj.optString("version", DEFAULT_VERSION), 24);
    if (!version.matches("^[0-9]+(?:\\.[0-9]+){1,2}$")) {
      throw new IOException("模块版本号格式无效：" + version);
    }
    int versionCode = obj.optInt("versionCode", 1);
    if (versionCode < 1 || versionCode > 999999) {
      throw new IOException("模块 versionCode 超出范围");
    }
    String kind = obj.optString("kind", "").trim();
    if (!validKind(kind)) {
      throw new IOException("不支持的模块类型：" + kind);
    }
    String category = normalizeCategory(obj.optString("category", CAT_CUSTOM).trim());
    String defaultSize = normalizeWidgetSize(obj.optString("defaultWidgetSize", "").trim(), kind);
    String icon = obj.optString("iconSymbol", "puzzlepiece.extension").trim();
    if (!validIcon(icon)) {
      icon = "puzzlepiece.extension";
    }
    String accent = normalizeAccentHex(obj.optString("accentHex", "#0062CC"));
    String description = cleanText(obj.optString("description", ""), 240);
    String descriptionEn = cleanText(obj.optString("descriptionEn", ""), 280);
    String author = cleanText(obj.optString("author", "PocketChat"), 48);
    String license = cleanText(obj.optString("license", "GPL-3.0"), 32);

    String homepage = requirePublicUrl(obj.optString("homepageUrl", ""), false, "模块主页链接");
    String entryUrl = requirePublicUrl(obj.optString("entryUrl", ""), false, "模块入口链接");
    if (KIND_WEB_TOOL.equals(kind) && entryUrl.isEmpty()) {
      throw new IOException("自定义网页工具模块必须提供有效的 HTTP/HTTPS 入口链接");
    }

    String downloadUrl = requirePublicUrl(obj.optString("downloadUrl", ""), true, "模块包下载地址");
    if (catalogEntry) {
      if (downloadUrl.isEmpty()) {
        throw new IOException("目录条目缺少 HTTPS 下载地址：" + id);
      }
      if (!validSha256(sha256.trim().toLowerCase(Locale.ROOT))) {
        throw new IOException("目录条目缺少合法 SHA-256 摘要：" + id);
      }
      if (sizeBytes <= 0 || sizeBytes > MAX_PACKAGE_BYTES) {
        throw new IOException("目录条目文件大小无效：" + id);
      }
    }

    List<String> sites = new ArrayList<>();
    JSONArray sitesArr = obj.optJSONArray("supportedSites");
    if (sitesArr != null) {
      int limit = Math.min(sitesArr.length(), 20);
      for (int i = 0; i < limit; i++) {
        String s = cleanText(sitesArr.optString(i, ""), 28);
        if (!s.isEmpty() && !sites.contains(s)) sites.add(s);
      }
    }

    int defaultSlot = obj.optInt("defaultSlot", -1);
    if (defaultSlot < -1 || defaultSlot >= 8) defaultSlot = -1;

    JSONObject rules = obj.optJSONObject("rules");
    if (rules == null) rules = obj.optJSONObject("extractors");
    if (rules == null) rules = new JSONObject();

    return new PluginManifest(
        schema,
        id,
        name,
        nameEn,
        version,
        versionCode,
        category,
        kind,
        defaultSize,
        icon,
        accent,
        description,
        descriptionEn,
        sites,
        author,
        license,
        homepage,
        entryUrl,
        defaultSlot,
        rules,
        sizeBytes,
        sha256 == null ? "" : sha256.trim().toLowerCase(Locale.ROOT),
        downloadUrl,
        rawJson);
  }

  static String buildCustomWebToolJson(
      String id,
      String name,
      String entryUrl,
      String iconSymbol,
      String accentHex,
      int defaultSlot,
      String description) throws IOException {
    return buildCustomWebToolJson(id, name, entryUrl, iconSymbol, accentHex, defaultSlot, description, SIZE_1X1);
  }

  static String buildCustomWebToolJson(
      String id,
      String name,
      String entryUrl,
      String iconSymbol,
      String accentHex,
      int defaultSlot,
      String description,
      String widgetSize) throws IOException {
    String cleanId = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    if (!validId(cleanId)) {
      throw new IOException("自定义模块 ID 无效");
    }
    String cleanName = cleanText(name, 48);
    if (cleanName.isEmpty()) {
      throw new IOException("请填写模块名称");
    }
    String normalizedUrl = requirePublicUrl(entryUrl, false, "工具网址");
    if (normalizedUrl.isEmpty()) {
      throw new IOException("请填写有效的 HTTP/HTTPS 网址");
    }
    String cleanIcon = validIcon(iconSymbol) ? iconSymbol : "globe";
    String cleanAccent = normalizeAccentHex(accentHex);
    String cleanSize = normalizeWidgetSize(widgetSize, KIND_WEB_TOOL);
    String cleanDesc = cleanText(description, 200);
    if (cleanDesc.isEmpty()) {
      cleanDesc = "自定义快捷模块";
    }
    int slot = Math.max(-1, Math.min(7, defaultSlot));
    JSONObject obj = J.obj(
        "schemaVersion", SCHEMA_VERSION,
        "id", cleanId,
        "name", cleanName,
        "nameEn", cleanName,
        "version", DEFAULT_VERSION,
        "versionCode", 1,
        "category", CAT_CUSTOM,
        "kind", KIND_WEB_TOOL,
        "defaultWidgetSize", cleanSize,
        "iconSymbol", cleanIcon,
        "accentHex", cleanAccent,
        "description", cleanDesc,
        "descriptionEn", cleanDesc,
        "supportedSites", J.arr(extractHostLabel(normalizedUrl)),
        "author", "自定义",
        "license", "GPL-3.0",
        "entryUrl", normalizedUrl,
        "defaultSlot", slot,
        "rules", new JSONObject());
    try {
      return obj.toString(2) + "\n";
    } catch (JSONException impossible) {
      return obj.toString() + "\n";
    }
  }

  static String buildCustomNoteCardJson(
      String id,
      String name,
      String noteBody,
      String iconSymbol,
      String accentHex,
      String widgetSize) throws IOException {
    String cleanId = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    if (!validId(cleanId)) {
      throw new IOException("自定义卡片 ID 无效");
    }
    String cleanName = cleanText(name, 48);
    if (cleanName.isEmpty()) {
      throw new IOException("请填写卡片标题");
    }
    String cleanBody = noteBody == null ? "" : noteBody.replace("\u0000", "").trim();
    if (cleanBody.length() > 1000) cleanBody = cleanBody.substring(0, 1000);
    String cleanIcon = validIcon(iconSymbol) ? iconSymbol : "note.text";
    String cleanAccent = normalizeAccentHex(accentHex);
    String cleanSize = normalizeWidgetSize(widgetSize, KIND_WIDGET_NOTE);
    JSONObject obj = J.obj(
        "schemaVersion", SCHEMA_VERSION,
        "id", cleanId,
        "name", cleanName,
        "nameEn", cleanName,
        "version", DEFAULT_VERSION,
        "versionCode", 1,
        "category", CAT_CUSTOM,
        "kind", KIND_WIDGET_NOTE,
        "defaultWidgetSize", cleanSize,
        "iconSymbol", cleanIcon,
        "accentHex", cleanAccent,
        "description", cleanBody.isEmpty() ? "桌面灵感卡片" : cleanBody.replace('\n', ' '),
        "descriptionEn", cleanBody.isEmpty() ? "Personal note card" : cleanBody.replace('\n', ' '),
        "supportedSites", J.arr("个人卡片"),
        "author", "自定义",
        "license", "GPL-3.0",
        "rules", J.obj("initialText", cleanBody));
    try {
      return obj.toString(2) + "\n";
    } catch (JSONException impossible) {
      return obj.toString() + "\n";
    }
  }

  static String generateCustomId(String name, long nowMs) {
    StringBuilder slug = new StringBuilder("custom-");
    if (name != null) {
      String lower = name.toLowerCase(Locale.ROOT);
      for (int i = 0; i < lower.length() && slug.length() < 26; i++) {
        char c = lower.charAt(i);
        if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) slug.append(c);
        else if (c == '-' || c == '_' || c == ' ') {
          if (slug.charAt(slug.length() - 1) != '-') slug.append('-');
        }
      }
    }
    if (slug.charAt(slug.length() - 1) != '-') slug.append('-');
    slug.append(Long.toString(Math.abs(nowMs) % 1_000_000L, 36));
    String res = slug.toString().replaceAll("-+", "-").replaceAll("-$", "");
    if (!validId(res)) return "custom-mod-" + Long.toString(Math.abs(nowMs) % 100000L);
    return res;
  }

  static String formatBytes(long bytes) {
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1024 * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
    return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
  }

  private static String extractHostLabel(String url) {
    try {
      java.net.URI u = new java.net.URI(url);
      String host = u.getHost();
      if (host != null && !host.isEmpty()) {
        return host.startsWith("www.") ? host.substring(4) : host;
      }
    } catch (Exception ignored) {}
    return "Web";
  }

  private static String cleanText(String value, int maxLen) {
    if (value == null) return "";
    String cleaned = value.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "").trim();
    return cleaned.length() > maxLen ? cleaned.substring(0, maxLen).trim() : cleaned;
  }
}
