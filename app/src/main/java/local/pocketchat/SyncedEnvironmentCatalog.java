package local.pocketchat;

import static local.pocketchat.SyncedPayloadSlots.legacySecretSlotKey;
import static local.pocketchat.SyncedPayloadSlots.secretSlotKey;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Independent SQLite catalog + AndroidKeyStore SecretStore for unlimited desktop-synced environments.
 *
 * <p>Architectural isolation guarantee:
 * <ul>
 *   <li>Uses its own {@code synced-environments.db} — NEVER touches {@code environment-catalog.db} or local {@code slot 0..7}.</li>
 *   <li>Sensitive payload fields (cookies, vault credentials, proxy credentials) are NEVER stored in SQLite;
 *       they live encrypted in {@link SecretStore} under {@code pc-env-<hash>}.</li>
 *   <li>Browser profiles use {@code profile-pc-<safeSyncUuid>} under Cefrium's data directory; cleanup never touches {@code env-*}.</li>
 * </ul>
 */
final class SyncedEnvironmentCatalog extends SQLiteOpenHelper {
  private static final String DB_NAME = "synced-environments.db";
  private static final int DB_VERSION = 3;
  private static final String TABLE = "synced_envs";
  private static final int DEFAULT_LRU_CACHE_LIMIT = 24;

  private static volatile SyncedEnvironmentCatalog instance;
  private final Context appContext;
  private final Object lock = new Object();

  static final class Record {
    final String syncUuid;
    final String name;
    final String groupName;
    final String note;
    final int color;
    final boolean favorite;
    final long revision, remoteRevision;
    final String payloadToken;
    final long updatedAtMs;
    final long lastOpenedMs;
    final boolean pinned;
    final boolean preferPcTunnel;
    final boolean pcRunning;
    final String peerNodeId;
    final String homeUrl;
    final String countryCode;
    final String city;
    final String exitIp;
    final int cookieCount;
    final int vaultCount;
    final int openTabCount;
    final boolean handedOff;

    Record(String syncUuid, String name, String groupName, String note, int color, boolean favorite,
        long revision, long updatedAtMs, long lastOpenedMs, boolean pinned, boolean preferPcTunnel,
        boolean pcRunning, String peerNodeId, String homeUrl, String countryCode, String city,
        String exitIp, int cookieCount, int vaultCount, int openTabCount, boolean handedOff,String payloadToken,long remoteRevision) {
      this.payloadToken=payloadToken;this.remoteRevision=remoteRevision;
      this.syncUuid = syncUuid;
      this.name = name;
      this.groupName = groupName;
      this.note = note;
      this.color = color;
      this.favorite = favorite;
      this.revision = revision;
      this.updatedAtMs = updatedAtMs;
      this.lastOpenedMs = lastOpenedMs;
      this.pinned = pinned;
      this.preferPcTunnel = preferPcTunnel;
      this.pcRunning = pcRunning;
      this.peerNodeId = peerNodeId;
      this.homeUrl = homeUrl;
      this.countryCode = countryCode;
      this.city = city;
      this.exitIp = exitIp;
      this.cookieCount = cookieCount;
      this.vaultCount = vaultCount;
      this.openTabCount = openTabCount;
      this.handedOff = handedOff;
    }

    String cefriumProfileName() {
      return profileNameFor(syncUuid);
    }

    String geoSummary() {
      StringBuilder sb = new StringBuilder();
      if (!countryCode.isEmpty()) sb.append(countryCode.toUpperCase(Locale.ROOT));
      if (!city.isEmpty()) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(city);
      }
      if (!exitIp.isEmpty()) {
        if (sb.length() > 0) sb.append(" · ");
        sb.append(exitIp);
      }
      return sb.toString();
    }
  }

  static SyncedEnvironmentCatalog get(Context context) {
    SyncedEnvironmentCatalog cur = instance;
    if (cur == null) {
      synchronized (SyncedEnvironmentCatalog.class) {
        cur = instance;
        if (cur == null) {
          cur = new SyncedEnvironmentCatalog(Profiles.global(context));
          instance = cur;
        }
      }
    }
    return cur;
  }

  private SyncedEnvironmentCatalog(Context context) {
    super(context, DB_NAME, null, DB_VERSION);
    this.appContext = context.getApplicationContext();
  }

  @Override public void onCreate(SQLiteDatabase db) {
    db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
        + "sync_uuid TEXT PRIMARY KEY NOT NULL,"
        + "name TEXT NOT NULL,"
        + "group_name TEXT NOT NULL DEFAULT '',"
        + "note TEXT NOT NULL DEFAULT '',"
        + "color INTEGER NOT NULL DEFAULT 1,"
        + "favorite INTEGER NOT NULL DEFAULT 0,"
        + "revision INTEGER NOT NULL DEFAULT 0,"
        + "updated_at_ms INTEGER NOT NULL DEFAULT 0,"
        + "last_opened_ms INTEGER NOT NULL DEFAULT 0,"
        + "pinned INTEGER NOT NULL DEFAULT 0,"
        + "prefer_pc_tunnel INTEGER NOT NULL DEFAULT 1,"
        + "pc_running INTEGER NOT NULL DEFAULT 0,"
        + "peer_node_id TEXT NOT NULL DEFAULT '',"
        + "home_url TEXT NOT NULL DEFAULT '',"
        + "country_code TEXT NOT NULL DEFAULT '',"
        + "city TEXT NOT NULL DEFAULT '',"
        + "exit_ip TEXT NOT NULL DEFAULT '',"
        + "cookie_count INTEGER NOT NULL DEFAULT 0,"
        + "vault_count INTEGER NOT NULL DEFAULT 0,"
        + "open_tab_count INTEGER NOT NULL DEFAULT 0,"
        + "handed_off INTEGER NOT NULL DEFAULT 0,"
        + "payload_state TEXT NOT NULL DEFAULT 'summary',"
        + "payload_token TEXT NOT NULL DEFAULT '',remote_revision INTEGER NOT NULL DEFAULT -1,"
        + "public_meta_json TEXT NOT NULL DEFAULT '{}'"
        + ")");
  }

  @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    // v1 had no ownership marker. Missing legacy files block export until a fresh pull.
    if (oldVersion < 2) db.execSQL("ALTER TABLE " + TABLE + " ADD COLUMN payload_state TEXT NOT NULL DEFAULT 'legacy'");
    if(oldVersion<3){
      db.execSQL("ALTER TABLE "+TABLE+" ADD COLUMN payload_token TEXT NOT NULL DEFAULT ''");
      db.execSQL("ALTER TABLE "+TABLE+" ADD COLUMN remote_revision INTEGER NOT NULL DEFAULT -1");
      db.execSQL("UPDATE "+TABLE+" SET payload_token=lower(hex(randomblob(16)))");
    }
  }

  /** Returns a filesystem-safe Cefrium profile directory name strictly isolated under {@code profile-pc-*}. */
  private static final java.util.regex.Pattern UNSAFE_PROFILE = java.util.regex.Pattern.compile("[^A-Za-z0-9_-]");

  static String profileNameFor(String syncUuid) {
    String clean = (syncUuid == null ? "" : syncUuid.trim()).replaceAll("[^A-Za-z0-9_-]", "");
    if (clean.isEmpty()) clean = "default";
    if (clean.length() > 48) clean = clean.substring(0, 48);
    return "profile-pc-" + clean;
  }

  private SecretStore secrets() {
    return new SecretStore(appContext);
  }

  /** Lists all synced environments ordered by pinned/favorite first, then most recently updated/opened. */
  List<Record> list() {
    synchronized (lock) {
      List<Record> out = new ArrayList<>();
      UiPerfStats.syncedQuery();
      try (Cursor c = getReadableDatabase().query(TABLE, null, null, null, null, null,
          "pinned DESC, favorite DESC, pc_running DESC, updated_at_ms DESC, name COLLATE NOCASE ASC")) {
        while (c.moveToNext()) out.add(fromCursor(c));
      } catch (RuntimeException ignored) {}
      return out;
    }
  }

  Record find(String syncUuid) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return null;
    synchronized (lock) {
      UiPerfStats.syncedQuery();
      try (Cursor c = getReadableDatabase().query(TABLE, null, "sync_uuid=?",
          new String[]{syncUuid.trim()}, null, null, null)) {
        return c.moveToFirst() ? fromCursor(c) : null;
      } catch (RuntimeException ignored) {
        return null;
      }
    }
  }

  int count() {
    synchronized (lock) {
      UiPerfStats.syncedQuery();
      try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + TABLE, null)) {
        return c.moveToFirst() ? c.getInt(0) : 0;
      } catch (RuntimeException ignored) {
        return 0;
      }
    }
  }

  /** Updates metadata from a desktop {@code env.list} summary without clobbering locally cached encrypted payload. */
  void upsertSummaryFromPc(String peerNodeId, JSONObject summary) {
    if (summary == null) return;
    String uuid = summary.optString("syncUuid", "").trim();
    if (uuid.isEmpty()) return;
    synchronized (lock) {
      Record existing = find(uuid);
      if (existing != null) {
        if (!existing.peerNodeId.isEmpty() && !existing.peerNodeId.equals(peerNodeId)) return;
        // Preserve local identity, clock and ownership until a full payload wins.
        if (!"summary".equals(payloadState(uuid))) {
          if (existing.peerNodeId.equals(peerNodeId) && existing.pcRunning != summary.optBoolean("running")) {
            ContentValues status = new ContentValues();
            status.put("pc_running", summary.optBoolean("running") ? 1 : 0);
            getWritableDatabase().update(TABLE, status, "sync_uuid=?", new String[]{uuid});
            LinkSnapshots.envChanged();
          }
          return;
        }
      }
      JSONObject geo = summary.optJSONObject("geoHint");
      JSONArray urls = summary.optJSONArray("activeUrls");
      ContentValues cv = new ContentValues();
      cv.put("sync_uuid", uuid);
      cv.put("name", summary.optString("name", existing != null ? existing.name : "电脑环境"));
      cv.put("group_name", summary.optString("group", existing != null ? existing.groupName : ""));
      cv.put("note", summary.optString("note", existing != null ? existing.note : ""));
      cv.put("color", summary.optInt("color", existing != null ? existing.color : 1));
      cv.put("favorite", summary.optBoolean("favorite", existing != null && existing.favorite) ? 1 : 0);
      cv.put("revision", Math.max(summary.optLong("revision", 0L), existing != null ? existing.revision : 0L));
      cv.put("updated_at_ms", summary.optLong("updatedAtMs", System.currentTimeMillis()));
      cv.put("last_opened_ms", existing != null ? existing.lastOpenedMs : 0L);
      cv.put("pinned", existing != null && existing.pinned ? 1 : 0);
      cv.put("prefer_pc_tunnel", existing != null ? (existing.preferPcTunnel ? 1 : 0) : 1);
      cv.put("pc_running", summary.optBoolean("running", false) ? 1 : 0);
      cv.put("peer_node_id", peerNodeId == null ? "" : peerNodeId.trim());
      cv.put("home_url", summary.optString("homeUrl", existing != null ? existing.homeUrl : BrowserAddressPolicy.home()));
      cv.put("country_code", geo != null ? geo.optString("countryCode", "") : (existing != null ? existing.countryCode : ""));
      cv.put("city", geo != null ? geo.optString("city", "") : (existing != null ? existing.city : ""));
      cv.put("exit_ip", geo != null ? geo.optString("lastExitIp", "") : (existing != null ? existing.exitIp : ""));
      cv.put("cookie_count", existing != null ? existing.cookieCount : 0);
      cv.put("vault_count", existing != null ? existing.vaultCount : 0);
      cv.put("open_tab_count", urls != null ? urls.length() : (existing != null ? existing.openTabCount : 0));
      cv.put("handed_off", existing != null && existing.handedOff ? 1 : 0);
      cv.put("payload_token", existing == null ? java.util.UUID.randomUUID().toString() : existing.payloadToken);
      cv.put("remote_revision",existing==null || !existing.peerNodeId.equals(peerNodeId) || existing.remoteRevision<summary.optLong("revision",0)?-1L:existing.remoteRevision);
      cv.put("payload_state", payloadState(uuid));
      replace(cv);
    }
  }

  /**
   * Stores an explicit handoff or offline {@code .lpenv} import.
   * Preserves {@code fingerprints.desktop} verbatim and encrypts the full payload in {@link SecretStore}.
   */
  Record upsertPayload(JSONObject rawPayload, String peerNodeId, boolean pcRunning) throws IOException {
    return upsertPayload(rawPayload, peerNodeId, pcRunning, null);
  }

  Record upsertPayload(JSONObject raw, String peer, boolean running, Long epoch) throws IOException {
    synchronized (lock) {
      if (epoch != null) PeerAccess.require(peer, epoch);
      String uuid = raw.optString("syncUuid", "");
      Record prev = find(uuid);
      if (epoch != null && prev != null && !prev.peerNodeId.isEmpty() && !peer.equals(prev.peerNodeId))
        throw new IOException("环境所属电脑已变更");
      return storeVerified(raw, peer, running, false, verifiedLocal(uuid), prev, epoch);
    }
  }

  // Keep explicit handoff/import separate. The actual sealed file can be newer than
  // the last PC revision (restore, schema migration or a live browser save).
  Record refresh(Record requested, JSONObject raw, String peer, long epoch, long minimum, boolean running)
      throws IOException {
    synchronized (lock) {
      PeerAccess.require(peer, epoch);
      Record current = find(requested.syncUuid);
      if (current == null) return null;
      PayloadRefresh grant = new PayloadRefresh(requested.syncUuid, peer, requested.peerNodeId,
          requested.payloadToken, minimum);
      JSONObject local = verifiedLocal(requested.syncUuid);
      if (!grant.accepts(current.peerNodeId, current.payloadToken, current.revision, local, raw)) return null;
      PeerAccess.require(peer, epoch);
      return storeVerified(raw, peer, running, false, local, current, epoch);
    }
  }

  Record receivePush(JSONObject raw, String peer, long epoch) throws IOException {
    synchronized (lock) {
      PeerAccess.require(peer, epoch);
      String uuid = raw.optString("syncUuid", "").trim();
      if (uuid.isEmpty()) throw new IOException("环境标识缺失");
      Record current = find(uuid);
      if (current == null && "summary".equals(payloadState(uuid)) && uuid.equals(raw.opt("syncUuid")))
        return upsertPayload(raw, peer, false, epoch);
      return current == null ? null : refresh(current, raw, peer, epoch, 0, false);
    }
  }

  /** Compare and apply atomically so a browser save during a cloud pull cannot be rolled back. */
  void mergeCloudPayload(JSONObject payload) throws IOException {
    String uuid = payload.optString("syncUuid", "");
    synchronized (lock) {
      JSONObject local = verifiedLocal(uuid);
      if (!RestorePlan.shouldApply(local, payload)) return;
      Record prev = find(uuid);
      // A full cloud backup is authoritative for desktop fingerprints. Only a
      // mobile-only backup inherits the current desktop fields.
      JSONObject fp = payload.optJSONObject("fingerprints");
      JSONObject inherited = fp != null && fp.optJSONObject("desktop") != null ? null : local;
      storeVerified(payload, prev == null ? "" : prev.peerNodeId, prev != null && prev.pcRunning,
          true, inherited, prev, null);
    }
  }

  // Called only under lock. Reuse the verified copy instead of decrypting and parsing twice.
  private Record storeVerified(JSONObject rawPayload, String peerNodeId, boolean pcRunning, boolean cloud,
      JSONObject existingPayload, Record prev, Long epoch) throws IOException {
    JSONObject normalized = LumaLinkProtocol.preserveDesktopFingerprint(existingPayload, rawPayload);
    String uuid = normalized.optString("syncUuid", "").trim();

    // Save full payload (including cookies, vault, proxy creds, desktop 46-item fingerprint) encrypted at rest.
    String next = nextSlot(uuid);
    byte[] payloadBytes = normalized.toString().getBytes(StandardCharsets.UTF_8);
    try {
      secrets().put(next, payloadBytes);
    } catch (Exception e) {
      throw new IOException("无法加密保存电脑同步环境", e);
    } finally {
      Arrays.fill(payloadBytes, (byte) 0);
    }

    // Encryption may have outlived the pairing. The previous slot is still authoritative.
    if (epoch != null) PeerAccess.require(peerNodeId, epoch);
    // Sync embedded vault entries into SyncedVaultStore (conflict-preserving).
    JSONArray vaultArr = normalized.optJSONArray("vault");
    if (!cloud && vaultArr != null && vaultArr.length() > 0) {
      List<LumaLinkProtocol.SyncVaultEntry> incomingVault = new ArrayList<>(vaultArr.length());
      for (int i = 0; i < vaultArr.length(); i++) {
        LumaLinkProtocol.SyncVaultEntry e = LumaLinkProtocol.SyncVaultEntry.fromJson(vaultArr.optJSONObject(i));
        if (e != null) incomingVault.add(e);
      }
      try {
        SyncedVaultStore.mergeFromRemote(appContext, incomingVault);
      } catch (Exception ignored) {}
    }

    JSONObject id = normalized.optJSONObject("identity");
    JSONObject net = normalized.optJSONObject("network");
    JSONObject geo = net != null ? net.optJSONObject("geoHint") : null;
    JSONArray cookies = normalized.optJSONArray("cookies");
    JSONObject tabs = normalized.optJSONObject("tabs");
    JSONArray tabUrls = tabs != null ? tabs.optJSONArray("urls") : null;

    ContentValues cv = new ContentValues();
    cv.put("sync_uuid", uuid);
    cv.put("name", id != null ? id.optString("name", "电脑环境") : "电脑环境");
    cv.put("group_name", id != null ? id.optString("group", "") : "");
    cv.put("note", id != null ? id.optString("note", "") : "");
    cv.put("color", id != null ? id.optInt("color", 1) : 1);
    cv.put("favorite", (id != null && id.optBoolean("favorite", false)) ? 1 : 0);
    cv.put("revision", normalized.optLong("revision", 1L));
    cv.put("updated_at_ms", normalized.optLong("updatedAtMs", System.currentTimeMillis()));
    cv.put("last_opened_ms", prev != null ? prev.lastOpenedMs : 0L);
    cv.put("pinned", prev != null && prev.pinned ? 1 : 0);
    cv.put("prefer_pc_tunnel", (net == null || net.optBoolean("preferPcTunnel", true)) ? 1 : 0);
    cv.put("pc_running", pcRunning ? 1 : 0);
    cv.put("peer_node_id", (peerNodeId != null && !peerNodeId.isEmpty())
        ? peerNodeId : (prev != null ? prev.peerNodeId : ""));
    cv.put("home_url", id != null ? id.optString("homeUrl", BrowserAddressPolicy.home()) : BrowserAddressPolicy.home());
    cv.put("country_code", geo != null ? geo.optString("countryCode", "") : "");
    cv.put("city", geo != null ? geo.optString("city", "") : "");
    cv.put("exit_ip", geo != null ? geo.optString("lastExitIp", "") : "");
    cv.put("cookie_count", cookies != null ? cookies.length() : 0);
    cv.put("vault_count", vaultArr != null ? vaultArr.length() : 0);
    cv.put("open_tab_count", tabUrls != null ? tabUrls.length() : 0);
    cv.put("handed_off", prev != null && prev.handedOff ? 1 : 0);
    cv.put("payload_state", next);
    cv.put("payload_token",java.util.UUID.randomUUID().toString());
    cv.put("remote_revision",cloud?-1L:normalized.optLong("revision",0L));
    if (epoch != null) PeerAccess.require(peerNodeId, epoch);
    replace(cv);
    pruneUnpinnedProfilesLocked(DEFAULT_LRU_CACHE_LIMIT);
    CloudSyncManager.changed(appContext);
    return find(uuid);
  }

  private void replace(ContentValues values) {
    if (getWritableDatabase().insertWithOnConflict(TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE) < 0)
      throw new IllegalStateException("环境目录提交失败");
    LinkSnapshots.envChanged();
  }

  private String payloadState(String uuid) {
    UiPerfStats.syncedQuery();
    try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"payload_state"}, "sync_uuid=?",
        new String[]{uuid}, null, null, null)) {
      return c.moveToFirst() ? c.getString(0) : "summary";
    }
  }

  // SQLite selects one of two sealed files. A failed commit leaves the previous file live.
  private String nextSlot(String uuid) {
    String primary = secretSlotKey(uuid);
    return (primary + "-next").equals(payloadState(uuid)) ? primary : primary + "-next";
  }

  private SyncedPayloadSlots.PayloadRead readPayload(String uuid, String state) {
    try {
      if ("summary".equals(state)) return SyncedPayloadSlots.read(uuid, true, null);
      String key = secretSlotKey(uuid);
      boolean legacy = "legacy".equals(state);
      if (!legacy && !state.equals(key) && !state.equals(key + "-next")) throw new IOException();
      SecretStore store = secrets();
      byte[] raw = store.get(legacy ? key : state);
      if (raw == null && legacy) raw = store.get(legacySecretSlotKey(uuid));
      return SyncedPayloadSlots.read(uuid, false, raw);
    } catch (Exception failed) {
      return new SyncedPayloadSlots.PayloadRead(SyncedPayloadSlots.State.FAILED, null,
          SyncedPayloadSlots.ErrorCode.STORAGE);
    }
  }

  static final class Opened {
    final Record owner;
    final JSONObject payload;
    Opened(Record owner,JSONObject payload){this.owner=owner;this.payload=payload;}
  }
  Opened forOpening(String uuid)throws IOException{
    synchronized(lock){return new Opened(find(uuid),verifiedLocal(uuid));}
  }

  JSONObject verifiedLocal(String uuid) throws IOException {
    synchronized (lock) {
      String state = payloadState(uuid);
      SyncedPayloadSlots.PayloadRead r = readPayload(uuid, state);
      if (r.state == SyncedPayloadSlots.State.FAILED || (r.state == SyncedPayloadSlots.State.MISSING && !"legacy".equals(state)))
        throw new SyncedPayloadSlots.Incomplete(1);
      return r.value;
    }
  }

  JSONObject loadPayload(String syncUuid) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return null;
    try { return verifiedLocal(syncUuid.trim()); }
    catch (Exception ignored) { return null; }
  }

  List<JSONObject> loadAllPayloads() throws IOException {
    synchronized (lock) {
      List<SyncedPayloadSlots.PayloadRead> reads = new ArrayList<>();
      UiPerfStats.syncedQuery();
      try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"sync_uuid","payload_state"},
          null, null, null, null, "sync_uuid")) {
        while (c.moveToNext()) reads.add(readPayload(c.getString(0), c.getString(1)));
      }
      return SyncedPayloadSlots.complete(reads);
    }
  }

  void setPreferPcTunnel(String syncUuid, boolean prefer) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return;
    synchronized (lock) {
      ContentValues cv = new ContentValues();
      cv.put("prefer_pc_tunnel", prefer ? 1 : 0);
      getWritableDatabase().update(TABLE, cv, "sync_uuid=?", new String[]{syncUuid.trim()});
      LinkSnapshots.envChanged();
      JSONObject payload = loadPayload(syncUuid);
      if (payload != null) {
        try {
          JSONObject net = payload.optJSONObject("network");
          if (net == null) {
            net = new JSONObject();
            payload.put("network", net);
          }
          net.put("preferPcTunnel", prefer);
          byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
          try {
            String slot = nextSlot(syncUuid.trim());
            secrets().put(slot, bytes);
            cv.put("payload_state", slot);
            getWritableDatabase().update(TABLE, cv, "sync_uuid=?", new String[]{syncUuid.trim()});
      LinkSnapshots.envChanged();
          } finally { Arrays.fill(bytes, (byte) 0); }
        } catch (Exception ignored) {}
      }
    }
  }

  void setPinned(String syncUuid, boolean pinned) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return;
    synchronized (lock) {
      ContentValues cv = new ContentValues();
      cv.put("pinned", pinned ? 1 : 0);
      getWritableDatabase().update(TABLE, cv, "sync_uuid=?", new String[]{syncUuid.trim()});
      LinkSnapshots.envChanged();
    }
  }

  void markOpened(String syncUuid, boolean handedOff) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return;
    synchronized (lock) {
      ContentValues cv = new ContentValues();
      cv.put("last_opened_ms", System.currentTimeMillis());
      cv.put("handed_off", handedOff ? 1 : 0);
      if (handedOff) cv.put("pc_running", 0);
      getWritableDatabase().update(TABLE, cv, "sync_uuid=?", new String[]{syncUuid.trim()});
      LinkSnapshots.envChanged();
    }
  }

  /** Updates cached tabs and cookies in SecretStore without mutating {@code fingerprints.desktop}. */
  SessionSnapshot.Committed updateLiveBrowserState(SessionSnapshot session, CookieCapture.Success capture,String token)
      throws IOException {
    synchronized (lock) {
      String uuid = session.syncUuid;
      JSONObject existing = verifiedLocal(uuid);
      Record owner = find(uuid);
      if (existing == null || owner == null) throw new IOException("环境载荷不可用");
      if(!owner.payloadToken.equals(token))throw new IOException("已有新接力载荷");
      SessionSnapshot.Committed committed = session.apply(existing, capture, owner.peerNodeId);
      String next = nextSlot(uuid);
      byte[] bytes = committed.json.getBytes(StandardCharsets.UTF_8);
      try { secrets().put(next, bytes); }
      catch (Exception e) { throw new IOException("保存失败", e); }
      finally { Arrays.fill(bytes, (byte) 0); }
      ContentValues cv = new ContentValues();
      cv.put("payload_state", next);
      cv.put("revision", committed.revision);
      cv.put("updated_at_ms", existing.optLong("updatedAtMs"));
      cv.put("open_tab_count", session.tabs.size());
      if (capture != null) cv.put("cookie_count", capture.entries.size());
      if (getWritableDatabase().update(TABLE, cv, "sync_uuid=?", new String[]{uuid}) != 1)
        throw new IOException("环境目录提交失败");
      CloudSyncManager.changed(appContext);
      LinkSnapshots.envChanged();
      return committed;
    }
  }

  /** Deletes a synced environment record, its encrypted payload, and its isolated {@code profile-pc-*} directory ONLY. */
  void delete(String syncUuid) {
    if (syncUuid == null || syncUuid.trim().isEmpty()) return;
    String key = syncUuid.trim();
    synchronized (lock) {
      getWritableDatabase().delete(TABLE, "sync_uuid=?", new String[]{key});
      LinkSnapshots.envChanged();
      SecretStore store = secrets();
      try { store.remove(secretSlotKey(key) + "-next"); } catch (Exception ignored) {}
      try { store.remove(secretSlotKey(key)); } catch (Exception ignored) {}
      try {
        String legacy = legacySecretSlotKey(key);
        if (SyncedPayloadSlots.decodeOwned(key, store.get(legacy)) != null) store.remove(legacy);
      } catch (Exception ignored) {}
      deleteProfileDirectorySafe(profileNameFor(key));
      CloudSyncManager.changed(appContext);
    }
  }

  /** LRU cleanup of unpinned {@code profile-pc-*} Chromium data folders while preserving all metadata records. */
  private void pruneUnpinnedProfilesLocked(int maxActiveProfiles) {
    try {
      File dataDir = ChromiumProfileCleanup.dataDirectory(appContext);
      if (dataDir == null || !dataDir.isDirectory()) return;
      UiPerfStats.syncedQuery();
      try (Cursor c = getReadableDatabase().query(TABLE, new String[]{"sync_uuid"},
          "pinned=0 AND last_opened_ms>0", null, null, null,
          "last_opened_ms DESC, sync_uuid", maxActiveProfiles + ",2147483647")) {
        while (c.moveToNext()) deleteProfileDirectorySafe(profileNameFor(c.getString(0)));
      }
    } catch (IOException | RuntimeException ignored) {}
  }

  private void deleteProfileDirectorySafe(String profileName) {
    if (profileName == null || !profileName.startsWith("profile-pc-")) return;
    try {
      File dataDir = ChromiumProfileCleanup.dataDirectory(appContext);
      if (dataDir == null) return;
      File target = new File(dataDir, profileName);
      if (target.exists() && target.getCanonicalPath().startsWith(dataDir.getCanonicalPath())) {
        deleteRecursive(target);
      }
    } catch (IOException | RuntimeException ignored) {}
  }

  private static void deleteRecursive(File f) {
    if (f == null || !f.exists()) return;
    File[] children = f.listFiles();
    if (children != null) {
      for (File c : children) deleteRecursive(c);
    }
    //noinspection ResultOfMethodCallIgnored
    f.delete();
  }

  private static Record fromCursor(Cursor c) {
    return new Record(
        c.getString(c.getColumnIndexOrThrow("sync_uuid")),
        c.getString(c.getColumnIndexOrThrow("name")),
        c.getString(c.getColumnIndexOrThrow("group_name")),
        c.getString(c.getColumnIndexOrThrow("note")),
        c.getInt(c.getColumnIndexOrThrow("color")),
        c.getInt(c.getColumnIndexOrThrow("favorite")) != 0,
        c.getLong(c.getColumnIndexOrThrow("revision")),
        c.getLong(c.getColumnIndexOrThrow("updated_at_ms")),
        c.getLong(c.getColumnIndexOrThrow("last_opened_ms")),
        c.getInt(c.getColumnIndexOrThrow("pinned")) != 0,
        c.getInt(c.getColumnIndexOrThrow("prefer_pc_tunnel")) != 0,
        c.getInt(c.getColumnIndexOrThrow("pc_running")) != 0,
        c.getString(c.getColumnIndexOrThrow("peer_node_id")),
        c.getString(c.getColumnIndexOrThrow("home_url")),
        c.getString(c.getColumnIndexOrThrow("country_code")),
        c.getString(c.getColumnIndexOrThrow("city")),
        c.getString(c.getColumnIndexOrThrow("exit_ip")),
        c.getInt(c.getColumnIndexOrThrow("cookie_count")),
        c.getInt(c.getColumnIndexOrThrow("vault_count")),
        c.getInt(c.getColumnIndexOrThrow("open_tab_count")),
        c.getInt(c.getColumnIndexOrThrow("handed_off")) != 0,
        c.getString(c.getColumnIndexOrThrow("payload_token")),c.getLong(c.getColumnIndexOrThrow("remote_revision")));
  }
}
