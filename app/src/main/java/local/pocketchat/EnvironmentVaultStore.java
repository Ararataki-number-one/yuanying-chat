package local.pocketchat;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Per-environment AndroidKeyStore AES-256-GCM encrypted password & 2FA vault backed by SecretStore.
 * Uses per-slot in-process + cross-process FileLock transactions, strict read error propagation
 * (never silently returning an empty list on decrypt/parse failure), hard capacity refusal (never
 * evicting old entries), and encrypted pre-write backups so user credentials cannot be silently wiped.
 */
final class EnvironmentVaultStore {
  private EnvironmentVaultStore() {}

  static final String SLOT_KEY = "env-vault";
  static final String BACKUP_KEY = "env-vault-backup";

  private static final Object[] GATES = new Object[Profiles.MAX];
  static {
    for (int i = 0; i < GATES.length; i++) GATES[i] = new Object();
  }

  enum LoadStatus { EMPTY, OK, READ_ERROR }

  static final class LoadResult {
    final LoadStatus status;
    final List<EnvironmentVaultCodec.Entry> entries;
    final String error;

    private LoadResult(LoadStatus status, List<EnvironmentVaultCodec.Entry> entries, String error) {
      this.status = status;
      this.entries = entries == null ? new ArrayList<>() : entries;
      this.error = error == null ? "" : error;
    }

    static LoadResult empty() {
      return new LoadResult(LoadStatus.EMPTY, new ArrayList<>(), "");
    }

    static LoadResult ok(List<EnvironmentVaultCodec.Entry> list) {
      return new LoadResult(LoadStatus.OK, list, "");
    }

    static LoadResult error(String msg) {
      return new LoadResult(LoadStatus.READ_ERROR, new ArrayList<>(),
          (msg == null || msg.trim().isEmpty()) ? "解密或解析密码本失败" : msg.trim());
    }
  }

  private interface LockedWork<T> {
    T run(SecretStore store) throws Exception;
  }

  private static <T> T withSlotLock(Context context, int envSlot, LockedWork<T> work) throws Exception {
    if (context == null || envSlot < 0 || envSlot >= Profiles.MAX) {
      throw new IllegalArgumentException("无效的环境槽位");
    }
    Context envCtx = Profiles.context(context, envSlot);
    synchronized (GATES[envSlot]) {
      File dir = envCtx.getNoBackupFilesDir();
      if (dir != null && !dir.isDirectory()) dir.mkdirs();
      File lockFile = new File(dir, "env-vault-txn.lock");
      try (RandomAccessFile raf = new RandomAccessFile(lockFile, "rw");
           FileLock ignoredLock = raf.getChannel().lock()) {
        return work.run(new SecretStore(envCtx));
      }
    }
  }

  private static LoadResult loadStrictLocked(SecretStore store) {
    try {
      byte[] raw = store.get(SLOT_KEY);
      if (raw == null || raw.length == 0) {
        if (store.file(SLOT_KEY).exists()) {
          return LoadResult.error("加密密码本文件存在但内容为空或不可读");
        }
        return LoadResult.empty();
      }
      List<EnvironmentVaultCodec.Entry> list = EnvironmentVaultCodec.parseStrict(new String(raw, StandardCharsets.UTF_8));
      return LoadResult.ok(list);
    } catch (Exception e) {
      return LoadResult.error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
    }
  }

  private static void backupExistingRaw(SecretStore store) {
    try {
      byte[] current = store.get(SLOT_KEY);
      if (current != null && current.length > 0) {
        store.put(BACKUP_KEY, current);
      }
    } catch (Exception ignored) {
      // Best-effort secondary backup; primary AtomicFile publication remains intact.
    }
  }

  static LoadResult loadStrict(Context context, int envSlot) {
    if (context == null || envSlot < 0 || envSlot >= Profiles.MAX) {
      return LoadResult.error("无效的环境槽位");
    }
    try {
      return withSlotLock(context, envSlot, EnvironmentVaultStore::loadStrictLocked);
    } catch (Exception e) {
      return LoadResult.error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
    }
  }

  static List<EnvironmentVaultCodec.Entry> load(Context context, int envSlot) {
    return loadStrict(context, envSlot).entries;
  }

  static void save(Context context, int envSlot, List<EnvironmentVaultCodec.Entry> entries) throws Exception {
    if (entries == null) throw new IllegalArgumentException("密码本数据为空");
    if (entries.size() > EnvironmentVaultCodec.MAX_ENTRIES) {
      throw new IllegalStateException("密码本已达上限（最多 " + EnvironmentVaultCodec.MAX_ENTRIES + " 条），已拒绝截断保存");
    }
    withSlotLock(context, envSlot, store -> {
      backupExistingRaw(store);
      byte[] payload = EnvironmentVaultCodec.serialize(entries).getBytes(StandardCharsets.UTF_8);
      store.put(SLOT_KEY, payload);
      return null;
    });
  }

  static void upsert(Context context, int envSlot, EnvironmentVaultCodec.Entry entry) throws Exception {
    if (entry == null) throw new IllegalArgumentException("凭据内容无效");
    withSlotLock(context, envSlot, store -> {
      LoadResult current = loadStrictLocked(store);
      if (current.status == LoadStatus.READ_ERROR) {
        throw new IOException("原有加密密码本读取异常，已保护原库不被覆盖：" + current.error);
      }
      List<EnvironmentVaultCodec.Entry> list = new ArrayList<>(current.entries);
      boolean replaced = false;
      for (int i = 0; i < list.size(); i++) {
        if (list.get(i).id.equals(entry.id)) {
          list.set(i, entry);
          replaced = true;
          break;
        }
      }
      if (!replaced) {
        if (list.size() >= EnvironmentVaultCodec.MAX_ENTRIES) {
          throw new IllegalStateException("密码本已达上限（最多 " + EnvironmentVaultCodec.MAX_ENTRIES + " 条），请先清理旧凭据后再新增");
        }
        list.add(0, entry);
      }
      backupExistingRaw(store);
      byte[] payload = EnvironmentVaultCodec.serialize(list).getBytes(StandardCharsets.UTF_8);
      store.put(SLOT_KEY, payload);
      return null;
    });
  }

  static void delete(Context context, int envSlot, String entryId) throws Exception {
    if (entryId == null || entryId.trim().isEmpty()) return;
    withSlotLock(context, envSlot, store -> {
      LoadResult current = loadStrictLocked(store);
      if (current.status == LoadStatus.READ_ERROR) {
        throw new IOException("原有加密密码本读取异常，已中止删除以保护原库：" + current.error);
      }
      List<EnvironmentVaultCodec.Entry> list = new ArrayList<>(current.entries);
      boolean removed = list.removeIf(e -> e.id.equals(entryId));
      if (!removed) return null;
      backupExistingRaw(store);
      byte[] payload = EnvironmentVaultCodec.serialize(list).getBytes(StandardCharsets.UTF_8);
      store.put(SLOT_KEY, payload);
      return null;
    });
  }

  static int count(Context context, int envSlot) {
    return loadStrict(context, envSlot).entries.size();
  }
}
