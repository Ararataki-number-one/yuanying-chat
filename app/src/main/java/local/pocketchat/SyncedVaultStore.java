package local.pocketchat;

import android.content.Context;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted global synced account & 2FA vault backed by AndroidKeyStore {@link SecretStore}.
 * Preserves conflict copies ({@code （冲突副本）}) and tombstones ({@code deleted: true})
 * across Windows LumaBrowse ↔ Android PocketChat syncs without ever touching local slot vaults.
 */
final class SyncedVaultStore {
  private SyncedVaultStore() {}

  private static final String SLOT_KEY = "synced-vault";
  private static final String BACKUP_KEY = "synced-vault-backup";
  private static final Object GATE = new Object();

  static List<LumaLinkProtocol.SyncVaultEntry> loadAllIncludingTombstones(Context context) throws IOException {
    synchronized (GATE) {
      SecretStore store = new SecretStore(Profiles.global(context));
      byte[] raw = null;
      try {
        raw = store.get(SLOT_KEY);
        if (raw == null || raw.length == 0) {
          if (store.file(SLOT_KEY).exists()) {
            throw new IOException("同步账号库文件存在但解密失败，已拒绝覆盖原库");
          }
          return new ArrayList<>();
        }
        JSONArray arr = new JSONArray(new String(raw, StandardCharsets.UTF_8));
        List<LumaLinkProtocol.SyncVaultEntry> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
          LumaLinkProtocol.SyncVaultEntry e = LumaLinkProtocol.SyncVaultEntry.fromJson(arr.optJSONObject(i));
          if (e == null || arr.getJSONObject(i).optString("id", "").trim().isEmpty()) throw new IOException("同步账号库记录无效");
          out.add(e);
        }
        return out;
      } catch (IOException ioe) {
        throw ioe;
      } catch (Exception e) {
        throw new IOException("同步账号库读取失败：" + e.getMessage(), e);
      } finally {
        if (raw != null) Arrays.fill(raw, (byte) 0);
      }
    }
  }

  static List<LumaLinkProtocol.SyncVaultEntry> listActive(Context context) {
    try {
      List<LumaLinkProtocol.SyncVaultEntry> all = loadAllIncludingTombstones(context);
      List<LumaLinkProtocol.SyncVaultEntry> active = new ArrayList<>(all.size());
      for (LumaLinkProtocol.SyncVaultEntry e : all) {
        if (!e.deleted) active.add(e);
      }
      return active;
    } catch (IOException ignored) {
      return new ArrayList<>();
    }
  }

  static int activeCount(Context context) {
    return listActive(context).size();
  }

  static LumaLinkProtocol.VaultMergeResult mergeFromRemote(
      Context context, List<LumaLinkProtocol.SyncVaultEntry> incoming) throws IOException {
    synchronized (GATE) {
      List<LumaLinkProtocol.SyncVaultEntry> current = loadAllIncludingTombstones(context);
      LumaLinkProtocol.VaultMergeResult res = LumaLinkProtocol.mergeVaultEntries(current, incoming);
      if (!toJsonArray(current).toString().equals(toJsonArray(res.merged).toString()))
        saveLocked(Profiles.global(context), res.merged);
      return res;
    }
  }

  static void upsert(Context context, LumaLinkProtocol.SyncVaultEntry entry) throws IOException {
    if (entry == null) return;
    mergeFromRemote(context, List.of(entry));
  }

  static void markDeleted(Context context, String id) throws IOException {
    if (id == null || id.trim().isEmpty()) return;
    synchronized (GATE) {
      List<LumaLinkProtocol.SyncVaultEntry> current = loadAllIncludingTombstones(context);
      boolean changed = false;
      List<LumaLinkProtocol.SyncVaultEntry> next = new ArrayList<>(current.size());
      for (LumaLinkProtocol.SyncVaultEntry e : current) {
        if (e.id.equals(id.trim())) {
          next.add(new LumaLinkProtocol.SyncVaultEntry(
              e.id, e.title, e.url, e.domain, e.username, "", "", "", System.currentTimeMillis(), true));
          changed = true;
        } else {
          next.add(e);
        }
      }
      if (changed) saveLocked(Profiles.global(context), next);
    }
  }

  static JSONArray toJsonArray(List<LumaLinkProtocol.SyncVaultEntry> entries) {
    JSONArray arr = new JSONArray();
    if (entries != null) {
      for (LumaLinkProtocol.SyncVaultEntry e : entries) {
        if (e != null) arr.put(e.toJson());
      }
    }
    return arr;
  }

  static List<LumaLinkProtocol.SyncVaultEntry> fromJsonArray(JSONArray arr) {
    List<LumaLinkProtocol.SyncVaultEntry> out = new ArrayList<>();
    if (arr != null) {
      for (int i = 0; i < arr.length(); i++) {
        JSONObject obj = arr.optJSONObject(i);
        LumaLinkProtocol.SyncVaultEntry e = LumaLinkProtocol.SyncVaultEntry.fromJson(obj);
        if (e != null) out.add(e);
      }
    }
    return out;
  }

  private static void saveLocked(Context global, List<LumaLinkProtocol.SyncVaultEntry> entries) throws IOException {
    SecretStore store = new SecretStore(global);
    try (SensitiveBytes prev = new SensitiveBytes(store.get(SLOT_KEY))) {
      if (prev.bytes != null && prev.bytes.length > 0) store.put(BACKUP_KEY, prev.bytes);
      try (SensitiveBytes next = new SensitiveBytes(toJsonArray(entries).toString().getBytes(StandardCharsets.UTF_8))) {
        store.put(SLOT_KEY, next.bytes);
      }
      LinkSnapshots.vaultChanged();
      CloudSyncManager.changed(global);
    } catch (Exception e) {
      throw new IOException("无法保存同步账号库", e);
    }
  }
}
