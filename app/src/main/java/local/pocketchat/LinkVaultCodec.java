package local.pocketchat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkVaultCodec {
  private LinkVaultCodec() {}

  static SyncVaultEntry parseSyncVaultEntry(JSONObject obj) {
    if (obj == null) return null;
    return new SyncVaultEntry(
        obj.optString("id", ""),
        obj.optString("title", ""),
        obj.optString("url", ""),
        obj.optString("domain", ""),
        obj.optString("username", ""),
        obj.optString("password", ""),
        obj.optString("totpSecret", ""),
        obj.optString("note", ""),
        obj.optLong("updatedAtMs", 0L),
        obj.optBoolean("deleted", false));
  }

  static String normalizeTotpSecret(String raw) {
    if (raw == null) return "";
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) return "";
    try {
      TotpGenerator.Spec spec = TotpGenerator.parse(trimmed);
      return spec.rawSecret;
    } catch (IllegalArgumentException fallback) {
      return TotpGenerator.normalizeBase32(trimmed);
    }
  }

  static VaultMergeResult mergeVaultEntries(List<SyncVaultEntry> local, List<SyncVaultEntry> incoming) {
    Map<String, SyncVaultEntry> out = new LinkedHashMap<>();
    if (local != null) {
      for (SyncVaultEntry e : local) {
        if (e != null) out.put(e.id, e);
      }
    }
    int added = 0, updated = 0, conflicts = 0, deleted = 0;
    if (incoming != null) {
      for (SyncVaultEntry inc : incoming) {
        if (inc == null) continue;
        SyncVaultEntry cur = out.get(inc.id);
        if (cur == null) {
          out.put(inc.id, inc);
          if (inc.deleted) deleted++; else added++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) out.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            out.put(inc.id, inc);
            deleted++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          // Tombstone prevents resurrection unless incoming is strictly newer.
          if (inc.updatedAtMs > cur.updatedAtMs) {
            out.put(inc.id, inc);
            updated++;
          }
          continue;
        }
        // Both active
        if (cur.sameSecretContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) out.put(inc.id, inc);
          continue;
        }
        SyncVaultEntry winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncVaultEntry loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        out.put(inc.id, winner);
        if (winner == inc) updated++;

        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!out.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.domain : loser.title) + CONFLICT_SUFFIX);
          out.put(conflictId, new SyncVaultEntry(
              conflictId, baseTitle, loser.url, loser.domain, loser.username,
              loser.password, loser.totpSecret, loser.note, loser.updatedAtMs, false));
          conflicts++;
        }
      }
    }
    return new VaultMergeResult(new ArrayList<>(out.values()), added, updated, conflicts, deleted);
  }

  static JSONObject encode(SyncVaultEntry value) {
    return J.obj(
        "id", value.id,
        "title", value.title,
        "url", value.url,
        "domain", value.domain,
        "username", value.username,
        "password", value.password,
        "totpSecret", value.totpSecret,
        "note", value.note,
        "updatedAtMs", value.updatedAtMs,
        "deleted", value.deleted);
  }

  static boolean sameSecretContent(SyncVaultEntry first, SyncVaultEntry other) {
    if (other == null) return false;
    return first.username.equals(other.username)
        && first.password.equals(other.password)
        && first.totpSecret.equals(other.totpSecret)
        && first.title.equals(other.title)
        && first.url.equals(other.url)
        && first.domain.equals(other.domain)
        && first.note.equals(other.note);
  }
}
