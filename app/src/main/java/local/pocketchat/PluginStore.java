package local.pocketchat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Atomic file-backed persistence for on-demand .pcplugin packages, Bento widget sizes/appearances,
 * per-widget local data (memos/timers/dividers), and custom workspace header.
 * Pure JVM (zero Android SDK dependency). Starts cleanly with ZERO preinstalled plugins.
 */
final class PluginStore {
  static final String REGISTRY_FILE = "registry.json";
  static final String SOURCE_MARKETPLACE = "marketplace";
  static final String SOURCE_MIRROR = "marketplace-mirror";
  static final String SOURCE_URL = "custom-url";
  static final String SOURCE_JSON = "custom-json";
  static final String SOURCE_TOOL = "custom-tool";
  static final String SOURCE_NOTE = "custom-note";

  static final class WorkspaceHeader {
    final String title;
    final String subtitle;

    WorkspaceHeader(String title, String subtitle) {
      this.title = title == null ? "" : title.trim();
      this.subtitle = subtitle == null ? "" : subtitle.trim();
    }
  }

  static final class Record {
    final String id;
    final boolean enabled;
    final int orderIndex;
    final long installedAt;
    final String source;
    final String sha256;
    final long sizeBytes;
    final int defaultSlot;
    final String widgetSize;
    final String customTitle;
    final String customAccentHex;
    final String customIconSymbol;
    final String widgetDataJson;

    Record(
        String id,
        boolean enabled,
        int orderIndex,
        long installedAt,
        String source,
        String sha256,
        long sizeBytes,
        int defaultSlot,
        String widgetSize,
        String customTitle,
        String customAccentHex,
        String customIconSymbol,
        String widgetDataJson) {
      this.id = id;
      this.enabled = enabled;
      this.orderIndex = orderIndex;
      this.installedAt = installedAt;
      this.source = source == null ? SOURCE_MARKETPLACE : source;
      this.sha256 = sha256 == null ? "" : sha256;
      this.sizeBytes = sizeBytes;
      this.defaultSlot = Math.max(-1, Math.min(7, defaultSlot));
      this.widgetSize = widgetSize == null ? "" : widgetSize.trim();
      this.customTitle = customTitle == null ? "" : customTitle.trim();
      this.customAccentHex = customAccentHex == null ? "" : customAccentHex.trim();
      this.customIconSymbol = customIconSymbol == null ? "" : customIconSymbol.trim();
      this.widgetDataJson = widgetDataJson == null ? "" : widgetDataJson;
    }

    Record withEnabled(boolean next) {
      return new Record(id, next, orderIndex, installedAt, source, sha256, sizeBytes, defaultSlot,
          widgetSize, customTitle, customAccentHex, customIconSymbol, widgetDataJson);
    }

    Record withOrder(int nextOrder) {
      return new Record(id, enabled, nextOrder, installedAt, source, sha256, sizeBytes, defaultSlot,
          widgetSize, customTitle, customAccentHex, customIconSymbol, widgetDataJson);
    }

    Record withDefaultSlot(int nextSlot) {
      return new Record(id, enabled, orderIndex, installedAt, source, sha256, sizeBytes, nextSlot,
          widgetSize, customTitle, customAccentHex, customIconSymbol, widgetDataJson);
    }

    Record withAppearance(String nextTitle, String nextSize, String nextAccent, String nextIcon) {
      return new Record(id, enabled, orderIndex, installedAt, source, sha256, sizeBytes, defaultSlot,
          nextSize == null ? widgetSize : nextSize,
          nextTitle == null ? customTitle : nextTitle,
          nextAccent == null ? customAccentHex : nextAccent,
          nextIcon == null ? customIconSymbol : nextIcon,
          widgetDataJson);
    }

    Record withWidgetData(String nextData) {
      return new Record(id, enabled, orderIndex, installedAt, source, sha256, sizeBytes, defaultSlot,
          widgetSize, customTitle, customAccentHex, customIconSymbol, nextData == null ? "" : nextData);
    }

    JSONObject toJson() {
      return J.obj(
          "id", id,
          "installed", true,
          "enabled", enabled,
          "orderIndex", orderIndex,
          "installedAt", installedAt,
          "source", source,
          "sha256", sha256,
          "sizeBytes", sizeBytes,
          "defaultSlot", defaultSlot,
          "widgetSize", widgetSize,
          "customTitle", customTitle,
          "customAccentHex", customAccentHex,
          "customIconSymbol", customIconSymbol,
          "widgetDataJson", widgetDataJson);
    }

    static Record fromJson(JSONObject obj) {
      if (obj == null) return null;
      String id = obj.optString("id", "").trim();
      if (!PluginManifest.validId(id)) return null;
      return new Record(
          id,
          obj.optBoolean("enabled", true),
          obj.optInt("orderIndex", 0),
          obj.optLong("installedAt", 0L),
          obj.optString("source", SOURCE_MARKETPLACE),
          obj.optString("sha256", ""),
          obj.optLong("sizeBytes", 0L),
          obj.optInt("defaultSlot", -1),
          obj.optString("widgetSize", ""),
          obj.optString("customTitle", ""),
          obj.optString("customAccentHex", ""),
          obj.optString("customIconSymbol", ""),
          obj.optString("widgetDataJson", ""));
    }
  }

  static final class InstalledPlugin {
    final PluginManifest manifest;
    final Record record;

    InstalledPlugin(PluginManifest manifest, Record record) {
      this.manifest = manifest;
      this.record = record;
    }

    String displayTitle(boolean english) {
      return !record.customTitle.isEmpty() ? record.customTitle : manifest.displayName(english);
    }

    String effectiveAccentHex() {
      return record.customAccentHex.matches("^#[0-9A-Fa-f]{6}$") ? record.customAccentHex : manifest.accentHex;
    }

    String effectiveIconSymbol() {
      return PluginManifest.validIcon(record.customIconSymbol) ? record.customIconSymbol : manifest.iconSymbol;
    }

    String effectiveWidgetSize() {
      String raw = record.widgetSize.isEmpty() ? manifest.defaultWidgetSize : record.widgetSize;
      return PluginManifest.normalizeWidgetSize(raw, manifest.kind);
    }
  }

  /** Flattened row for 120Hz LazyColumn Bento desktop rendering (either full-width 2x1/2x2/divider or paired 1x1). */
  static final class BentoRow {
    final String rowKey;
    final boolean isPair;
    final InstalledPlugin primary;
    final InstalledPlugin secondary;

    BentoRow(String rowKey, boolean isPair, InstalledPlugin primary, InstalledPlugin secondary) {
      this.rowKey = rowKey;
      this.isPair = isPair;
      this.primary = primary;
      this.secondary = secondary;
    }
  }

  /** Pure-JVM 2-column Bento layout packer: pairs consecutive 1x1 widgets; full-width items occupy their own row. */
  static List<BentoRow> packBentoRows(List<InstalledPlugin> items) {
    if (items == null || items.isEmpty()) return Collections.emptyList();
    List<BentoRow> rows = new ArrayList<>();
    int i = 0;
    while (i < items.size()) {
      InstalledPlugin current = items.get(i);
      if (PluginManifest.SIZE_1X1.equals(current.effectiveWidgetSize())) {
        if (i + 1 < items.size() && PluginManifest.SIZE_1X1.equals(items.get(i + 1).effectiveWidgetSize())) {
          InstalledPlugin right = items.get(i + 1);
          rows.add(new BentoRow("pair:" + current.manifest.id + "+" + right.manifest.id, true, current, right));
          i += 2;
        } else {
          rows.add(new BentoRow("pair:" + current.manifest.id + "+slot", true, current, null));
          i += 1;
        }
      } else {
        rows.add(new BentoRow("full:" + current.manifest.id, false, current, null));
        i += 1;
      }
    }
    return rows;
  }

  private final File rootDir;
  private final File registryFile;

  interface Fault { void check(String step) throws IOException; }
  private final Fault fault;
  private byte[] expectedRegistry;
  private boolean damaged;
  private static final Object COMMIT = new Object();

  PluginStore(File rootDir) { this(rootDir, step -> {}); }

  PluginStore(File rootDir, Fault fault) {
    this.fault = fault;
    this.rootDir = rootDir;
    this.registryFile = new File(rootDir, REGISTRY_FILE);
  }

  File packageFile(String id) throws IOException {
    if (!PluginManifest.validId(id)) {
      throw new IOException("非法模块 ID：" + id);
    }
    return new File(rootDir, id + ".pcplugin");
  }

  synchronized InstalledPlugin install(byte[] rawBytes, String expectedSha256, String source) throws IOException {
    PluginManifest manifest = PluginManifest.parsePackage(rawBytes);
    String verifiedSha = manifest.sha256;
    if (expectedSha256 != null && !expectedSha256.trim().isEmpty()
        && !verifiedSha.equalsIgnoreCase(expectedSha256.trim())) throw new IOException("插件包校验失败");
    ensureRootDir();

    RegistrySnapshot snap = readRegistryLocked();
    File target = versioned(manifest.id, verifiedSha);

    List<Record> records = snap.records;
    Record existing = null;
    int existingPos = -1;
    for (int i = 0; i < records.size(); i++) {
      if (records.get(i).id.equals(manifest.id)) {
        existing = records.get(i);
        existingPos = i;
        break;
      }
    }
    long now = System.currentTimeMillis();
    String defaultData = initialWidgetData(manifest);
    Record next = new Record(
        manifest.id,
        existing == null || existing.enabled,
        existing != null ? existing.orderIndex : records.size(),
        now,
        source,
        verifiedSha,
        rawBytes.length,
        existing != null ? existing.defaultSlot : manifest.defaultSlot,
        existing != null && !existing.widgetSize.isEmpty() ? existing.widgetSize : manifest.defaultWidgetSize,
        existing != null ? existing.customTitle : "",
        existing != null ? existing.customAccentHex : "",
        existing != null ? existing.customIconSymbol : "",
        existing != null && !existing.widgetDataJson.isEmpty() ? existing.widgetDataJson : defaultData);
    if (existingPos >= 0) {
      records.set(existingPos, next);
    } else {
      records.add(next);
    }
    writeRegistryLocked(snap.header, records,target,rawBytes);
    return new InstalledPlugin(manifest, next);
  }

  private static String initialWidgetData(PluginManifest manifest) {
    if (PluginManifest.KIND_WIDGET_MEMO.equals(manifest.kind)) {
      JSONArray sample = manifest.rules.optJSONArray("defaultItems");
      if (sample != null) {
        return J.obj("items", sample).toString();
      }
      return J.obj("items", J.arr(
          J.obj("id", "m1", "text", "轻点左侧圆圈完成待办", "done", false),
          J.obj("id", "m2", "text", "点右上角 + 随时记录灵感与清单", "done", false)
      )).toString();
    }
    if (PluginManifest.KIND_WIDGET_TIMER.equals(manifest.kind)) {
      int mins = manifest.rules.optInt("defaultMinutes", 25);
      return J.obj("minutes", mins).toString();
    }
    if (PluginManifest.KIND_WIDGET_DIVIDER.equals(manifest.kind)) {
      return J.obj("label", manifest.name).toString();
    }
    if (PluginManifest.KIND_WIDGET_NOTE.equals(manifest.kind)) {
      return J.obj("text", manifest.rules.optString("initialText", manifest.description)).toString();
    }
    return "";
  }

  static final class LocalSnapshot {
    final List<InstalledPlugin> installed;
    final WorkspaceHeader header;
    LocalSnapshot(List<InstalledPlugin> installed, WorkspaceHeader header) {
      this.installed = List.copyOf(installed);
      this.header = header;
    }
  }

  private static final class Parsed {
    final byte[] bytes;
    final PluginManifest manifest;
    Parsed(byte[] bytes, PluginManifest manifest) { this.bytes = bytes; this.manifest = manifest; }
  }
  private final Map<String,Parsed> parsed = new HashMap<>();
  private int hashCount;
  synchronized int packageHashCount() { return hashCount; }

  synchronized LocalSnapshot snapshot(boolean full) {
    if (full) parsed.clear();
    RegistrySnapshot snap = readRegistryLocked();
    boolean migrated=false;
    try {
      for(int i=0;i<snap.records.size();i++){
        Record row=snap.records.get(i);
        if(!PluginManifest.ID_WIDGET_MEMO.equals(row.id))continue;
        String fixed=MemoOps.normalize(row.widgetDataJson);
        if(!fixed.equals(row.widgetDataJson)){
          snap.records.set(i,row.withWidgetData(fixed));
          migrated=true;
        }
      }
      if(migrated)writeRegistryLocked(snap.header,snap.records);
    }catch(IOException error){state=RegistryState.CORRUPT;}
    List<InstalledPlugin> items = new ArrayList<>();
    java.util.Set<String> live = new java.util.HashSet<>();
    for (Record r : snap.records) {
      live.add(r.sha256);
      items.add(new InstalledPlugin(parsed.get(r.sha256).manifest, r));
    }
    parsed.keySet().retainAll(live);
    return new LocalSnapshot(items, snap.header);
  }

  synchronized List<InstalledPlugin> checkedInstalled() throws IOException {
    LocalSnapshot snapshot = snapshot(false);
    if (state == RegistryState.CORRUPT) throw new IOException("模块注册表无法读取");
    return snapshot.installed;
  }

  synchronized List<InstalledPlugin> listInstalled() { return snapshot(false).installed; }

  synchronized InstalledPlugin getInstalled(String id) {
    if (!PluginManifest.validId(id)) return null;
    for (InstalledPlugin item : listInstalled()) {
      if (item.manifest.id.equals(id)) return item;
    }
    return null;
  }

  synchronized Map<String, InstalledPlugin> installedMap() {
    List<InstalledPlugin> list = listInstalled();
    Map<String, InstalledPlugin> map = new HashMap<>(list.size());
    for (InstalledPlugin p : list) map.put(p.manifest.id, p);
    return map;
  }

  synchronized WorkspaceHeader getWorkspaceHeader() {
    return readRegistryLocked().header;
  }

  synchronized void setWorkspaceHeader(String title, String subtitle) throws IOException {
    RegistrySnapshot snap = readRegistryLocked();
    String cleanTitle = title == null ? "" : title.trim();
    if (cleanTitle.length() > 24) cleanTitle = cleanTitle.substring(0, 24).trim();
    String cleanSub = subtitle == null ? "" : subtitle.trim();
    if (cleanSub.length() > 48) cleanSub = cleanSub.substring(0, 48).trim();
    writeRegistryLocked(new WorkspaceHeader(cleanTitle, cleanSub), snap.records);
  }

  synchronized boolean setEnabled(String id, boolean enabled) throws IOException {
    RegistrySnapshot snap = readRegistryLocked();
    boolean found = false;
    for (int i = 0; i < snap.records.size(); i++) {
      if (snap.records.get(i).id.equals(id)) {
        snap.records.set(i, snap.records.get(i).withEnabled(enabled));
        found = true;
        break;
      }
    }
    if (found) writeRegistryLocked(snap.header, snap.records);
    return found;
  }

  synchronized boolean updateDefaultSlot(String id, int slot) throws IOException {
    RegistrySnapshot snap = readRegistryLocked();
    boolean found = false;
    for (int i = 0; i < snap.records.size(); i++) {
      if (snap.records.get(i).id.equals(id)) {
        snap.records.set(i, snap.records.get(i).withDefaultSlot(slot));
        found = true;
        break;
      }
    }
    if (found) writeRegistryLocked(snap.header, snap.records);
    return found;
  }

  synchronized boolean updateAppearance(
      String id,
      String customTitle,
      String widgetSize,
      String customAccentHex,
      String customIconSymbol) throws IOException {
    RegistrySnapshot snap = readRegistryLocked();
    boolean found = false;
    for (int i = 0; i < snap.records.size(); i++) {
      Record cur = snap.records.get(i);
      if (cur.id.equals(id)) {
        String cleanTitle = customTitle == null ? cur.customTitle : customTitle.trim();
        if (cleanTitle.length() > 36) cleanTitle = cleanTitle.substring(0, 36).trim();
        String cleanAccent = customAccentHex == null ? cur.customAccentHex : customAccentHex.trim();
        if (!cleanAccent.isEmpty() && !cleanAccent.matches("^#[0-9A-Fa-f]{6}$")) cleanAccent = cur.customAccentHex;
        String cleanIcon = customIconSymbol == null ? cur.customIconSymbol : customIconSymbol.trim();
        if (!cleanIcon.isEmpty() && !PluginManifest.validIcon(cleanIcon)) cleanIcon = cur.customIconSymbol;
        String cleanSize = widgetSize == null ? cur.widgetSize : widgetSize.trim();
        snap.records.set(i, cur.withAppearance(cleanTitle, cleanSize, cleanAccent, cleanIcon));
        found = true;
        break;
      }
    }
    if (found) writeRegistryLocked(snap.header, snap.records);
    return found;
  }

  synchronized boolean updateWidgetData(String id, String widgetDataJson) throws IOException {
    if (widgetDataJson != null && widgetDataJson.length() > 65536) {
      throw new IOException("组件数据超出大小限制");
    }
    RegistrySnapshot snap = readRegistryLocked();
    boolean found = false;
    for (int i = 0; i < snap.records.size(); i++) {
      if (snap.records.get(i).id.equals(id)) {
        snap.records.set(i, snap.records.get(i).withWidgetData(widgetDataJson));
        found = true;
        break;
      }
    }
    if (found) writeRegistryLocked(snap.header, snap.records);
    return found;
  }

  synchronized boolean move(String id, int delta) throws IOException {
    if (delta == 0) return false;
    RegistrySnapshot snap = readRegistryLocked();
    List<Record> records = snap.records;
    int idx = -1;
    for (int i = 0; i < records.size(); i++) {
      if (records.get(i).id.equals(id)) {
        idx = i;
        break;
      }
    }
    if (idx < 0) return false;
    int target = idx + (delta > 0 ? 1 : -1);
    if (target < 0 || target >= records.size()) return false;
    Collections.swap(records, idx, target);
    writeRegistryLocked(snap.header, records);
    return true;
  }

  synchronized boolean uninstall(String id) throws IOException {
    if (!PluginManifest.validId(id)) return false;
    RegistrySnapshot snap = readRegistryLocked();
    List<Record> records = snap.records;
    boolean removed = false;
    for (int i = records.size() - 1; i >= 0; i--) {
      if (records.get(i).id.equals(id)) {
        records.remove(i);
        removed = true;
      }
    }
    // Old packages remain reachable from the recovery registry.
    if (removed) {
      writeRegistryLocked(snap.header, records);
    }
    return removed;
  }

  private static final class RegistrySnapshot {
    final WorkspaceHeader header;
    final List<Record> records;

    RegistrySnapshot(WorkspaceHeader header, List<Record> records) {
      this.header = header;
      this.records = records;
    }
  }

  private void ensureRootDir() throws IOException {
    if (!rootDir.exists() && !rootDir.mkdirs()) {
      throw new IOException("无法创建模块存储目录");
    }
  }

  private File versioned(String id, String hash) throws IOException {
    if (!PluginManifest.validId(id) || !hash.matches("[a-f0-9]{64}")) throw new IOException("Invalid plugin");
    return new File(rootDir, id + "-" + hash + ".pcplugin");
  }

  private File resolve(Record record) throws IOException {
    File version = versioned(record.id, record.sha256);
    return version.isFile() ? version : packageFile(record.id);
  }

  enum RegistryState { EMPTY, CURRENT, RECOVERED, CORRUPT }
  private RegistryState state;
  synchronized RegistryState registryState() { readRegistryLocked(); return state; }
  private File backup() { return new File(rootDir, "registry.previous.json"); }

  private RegistrySnapshot decode(byte[] raw) throws IOException {
    try {
      JSONObject root = new JSONObject(new String(raw, StandardCharsets.UTF_8));
      if (root.getInt("schemaVersion") != PluginManifest.SCHEMA_VERSION) throw new IOException();
      WorkspaceHeader header = new WorkspaceHeader(root.optString("workspaceTitle", ""),
          root.optString("workspaceSubtitle", ""));
      JSONArray arr = root.getJSONArray("records");
      List<Record> records = new ArrayList<>();
      java.util.Set<String> ids = new java.util.HashSet<>();
      for (int i = 0; i < arr.length(); i++) {
        Record rec = Record.fromJson(arr.getJSONObject(i));
        if (rec == null || !ids.add(rec.id)) throw new IOException();
        byte[] bytes = readAllBytes(resolve(rec), PluginManifest.MAX_PACKAGE_BYTES);
        // Never trust timestamps or a registry digest alone. Only byte-identical
        // files may reuse a verified parse between metadata-only commits.
        Parsed cached = parsed.get(rec.sha256);
        if (cached == null || !java.util.Arrays.equals(bytes, cached.bytes)) {
          hashCount++;
          PluginManifest manifest = PluginManifest.parsePackage(bytes);
          if (!manifest.sha256.equals(rec.sha256)) throw new IOException("Invalid package");
          cached = new Parsed(bytes, manifest);
          parsed.put(rec.sha256, cached);
        }
        if (!rec.id.equals(cached.manifest.id)) throw new IOException("Invalid package");
        records.add(rec);
      }
      records.sort(Comparator.comparingInt(r -> r.orderIndex));
      return new RegistrySnapshot(header, records);
    } catch (Exception failure) { throw new IOException("模块注册表读取失败", failure); }
  }

  private RegistrySnapshot readRegistryLocked() {
    expectedRegistry = null;
    damaged = false;
    state = RegistryState.EMPTY;
    if (registryFile.exists() || backup().exists()) {
      try {
        if (registryFile.exists()) expectedRegistry = readAllBytes(registryFile, PluginManifest.MAX_CATALOG_BYTES);
        if (expectedRegistry != null) {
          RegistrySnapshot current = decode(expectedRegistry);
          state = RegistryState.CURRENT;
          return current;
        }
      } catch (IOException ignored) { /* Recover only from a complete previous generation. */ }
      try {
        RegistrySnapshot previous = decode(readAllBytes(backup(), PluginManifest.MAX_CATALOG_BYTES));
        state = RegistryState.RECOVERED;
        return previous;
      } catch (IOException failed) {
        state = RegistryState.CORRUPT;
        damaged = true;
      }
    }
    return new RegistrySnapshot(new WorkspaceHeader("", ""), new ArrayList<>());
  }

  private void writeRegistryLocked(WorkspaceHeader header,List<Record> records)throws IOException {
    writeRegistryLocked(header,records,null,null);
  }

  // Called under the same in-process and cross-process lease as package creation.
  // A missing registry is empty. An unreadable one forbids reclamation.
  private void collectOrphans() {
    try {
      Map<String,Integer> refs=new HashMap<>();
      for(File registry:new File[]{registryFile,backup()}){
        if(!registry.exists())continue;
        JSONObject root=WireJson.objectFromBytes(readAllBytes(registry,PluginManifest.MAX_CATALOG_BYTES));
        if(root.getInt("schemaVersion")!=PluginManifest.SCHEMA_VERSION)return;
        JSONArray rows=root.getJSONArray("records");
        for(int i=0;i<rows.length();i++){
          Record record=Record.fromJson(rows.getJSONObject(i));
          if(record==null)return;
          refs.merge(versioned(record.id,record.sha256).getName(),1,Integer::sum);
        }
      }
      File[] files=rootDir.listFiles();
      if(files==null)return;
      for(File file:files){
        String name=file.getName();
        if(!refs.containsKey(name)&&name.matches("[a-zA-Z0-9_.-]+-[a-f0-9]{64}[.]pcplugin")&&file.isFile())
          java.nio.file.Files.deleteIfExists(file.toPath());
      }
    }catch(Exception ignored){ /* retry under the next commit lease */ }
  }

  private void writeRegistryLocked(WorkspaceHeader header,List<Record> records,File target,byte[] bytes)throws IOException {
    ensureRootDir();
    JSONArray arr = new JSONArray();
    for (int i = 0; i < records.size(); i++) {
      Record compact = records.get(i).withOrder(i);
      records.set(i, compact);
      arr.put(compact.toJson());
    }
    JSONObject root = J.obj(
        "schemaVersion", PluginManifest.SCHEMA_VERSION,
        "workspaceTitle", header == null ? "" : header.title,
        "workspaceSubtitle", header == null ? "" : header.subtitle,
        "records", arr);
    String json;
    try {
      json = root.toString(2) + "\n";
    } catch (JSONException impossible) {
      json = root.toString() + "\n";
    }
    if (damaged) throw new IOException("模块注册表损坏，已停止写入");
    byte[] data = json.getBytes(StandardCharsets.UTF_8);
    if (data.length > PluginManifest.MAX_CATALOG_BYTES) throw new IOException("模块注册表过大");
    fault.check("serialized");
    synchronized (COMMIT) {
      try (java.io.RandomAccessFile guard = new java.io.RandomAccessFile(new File(rootDir, ".registry.lock"), "rw");
           java.nio.channels.FileLock lease = guard.getChannel().lock()) {
        byte[] current = registryFile.exists() ? readAllBytes(registryFile, PluginManifest.MAX_CATALOG_BYTES) : null;
        if (!java.util.Arrays.equals(current, expectedRegistry)) throw new IOException("模块已更新，请重试");
        try {
          if(target!=null){atomicWrite(target,bytes);fault.check("package");}
          decode(data);
          if (state == RegistryState.CURRENT) atomicWrite(backup(), current);
          atomicWrite(registryFile, data);
        } finally { collectOrphans(); }
      }
    }
  }

  private static byte[] readAllBytes(File file, int maxBytes) throws IOException {
    try (FileInputStream in = new FileInputStream(file)) {
      return J.read(in, maxBytes);
    }
  }

  private void atomicWrite(File dest, byte[] data) throws IOException {
    File tmp = File.createTempFile("plugin-", ".tmp", rootDir);
    try {
      try (FileOutputStream out = new FileOutputStream(tmp)) {
        out.write(data);
        out.getFD().sync();
      }
      if (dest.equals(registryFile)) fault.check("synced");
      if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
      java.nio.file.Files.move(tmp.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
          java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      if (!java.util.Arrays.equals(data, readAllBytes(dest, data.length))) throw new IOException("模块提交失败");
      if (dest.equals(registryFile)) fault.check("committed");
    } finally { java.nio.file.Files.deleteIfExists(tmp.toPath()); }
  }
}
