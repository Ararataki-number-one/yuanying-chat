package local.pocketchat;

import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Per-environment AndroidKeyStore AES-256-GCM encrypted password & 2FA vault backed by SecretStore. */
final class EnvironmentVaultStore {
  private EnvironmentVaultStore() {}

  static final String SLOT_KEY = "env-vault";

  static List<EnvironmentVaultCodec.Entry> load(Context context, int envSlot) {
    if (context == null || envSlot < 0 || envSlot >= Profiles.MAX) return new ArrayList<>();
    try {
      SecretStore store = new SecretStore(Profiles.context(context, envSlot));
      byte[] raw = store.get(SLOT_KEY);
      if (raw == null || raw.length == 0) return new ArrayList<>();
      return EnvironmentVaultCodec.parse(new String(raw, StandardCharsets.UTF_8));
    } catch (Exception ignored) {
      return new ArrayList<>();
    }
  }

  static void save(Context context, int envSlot, List<EnvironmentVaultCodec.Entry> entries) throws Exception {
    if (context == null || envSlot < 0 || envSlot >= Profiles.MAX) {
      throw new IllegalArgumentException("无效的环境槽位");
    }
    SecretStore store = new SecretStore(Profiles.context(context, envSlot));
    byte[] payload = EnvironmentVaultCodec.serialize(entries).getBytes(StandardCharsets.UTF_8);
    store.put(SLOT_KEY, payload);
  }

  static void upsert(Context context, int envSlot, EnvironmentVaultCodec.Entry entry) throws Exception {
    List<EnvironmentVaultCodec.Entry> list = load(context, envSlot);
    boolean replaced = false;
    for (int i = 0; i < list.size(); i++) {
      if (list.get(i).id.equals(entry.id)) {
        list.set(i, entry);
        replaced = true;
        break;
      }
    }
    if (!replaced) list.add(0, entry);
    save(context, envSlot, list);
  }

  static void delete(Context context, int envSlot, String entryId) throws Exception {
    List<EnvironmentVaultCodec.Entry> list = load(context, envSlot);
    list.removeIf(e -> e.id.equals(entryId));
    save(context, envSlot, list);
  }

  static int count(Context context, int envSlot) {
    return load(context, envSlot).size();
  }
}
