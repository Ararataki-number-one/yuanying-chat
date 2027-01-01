package local.pocketchat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkWorkbenchMerge {
  private LinkWorkbenchMerge() {}

  static WorkbenchMergeResult mergeWorkbench(
      List<SyncMemo> localMemos, List<SyncMemo> incomingMemos,
      List<SyncCloudBookmark> localBookmarks, List<SyncCloudBookmark> incomingBookmarks,
      List<SyncWebTool> localTools, List<SyncWebTool> incomingTools) {

    // 1. Merge Memos (union checklist items by id, preserve conflicting body text)
    Map<String, SyncMemo> memoMap = new LinkedHashMap<>();
    if (localMemos != null) for (SyncMemo m : localMemos) if (m != null) memoMap.put(m.id, m);
    int memosMerged = 0;
    if (incomingMemos != null) {
      for (SyncMemo inc : incomingMemos) {
        if (inc == null) continue;
        SyncMemo cur = memoMap.get(inc.id);
        if (cur == null) {
          memoMap.put(inc.id, inc);
          memosMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) memoMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            memoMap.put(inc.id, inc);
            memosMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            memoMap.put(inc.id, inc);
            memosMerged++;
          }
          continue;
        }
        // Both active: merge checklist items (union by id, newer timestamp wins per-id) and preserve differing text.
        SyncMemo winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncMemo loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        Map<String, SyncMemoItem> itemUnion = new LinkedHashMap<>();
        for (SyncMemoItem it : winner.items) itemUnion.put(it.id, it);
        boolean unionAdded = false;
        for (SyncMemoItem it : loser.items) {
          if (!itemUnion.containsKey(it.id)) {
            itemUnion.put(it.id, it);
            unionAdded = true;
          }
        }
        String mergedContent = winner.content;
        String loserTrim = loser.content.trim();
        String winnerTrim = winner.content.trim();
        if (!loserTrim.isEmpty() && !winnerTrim.equals(loserTrim) && !winnerTrim.contains(loserTrim)) {
          mergedContent = winnerTrim.isEmpty() ? loserTrim : (winnerTrim + "\n---\n" + loserTrim);
          unionAdded = true;
        }
        if (!winnerTrim.isEmpty() && loserTrim.contains(winnerTrim + "\n---\n")) mergedContent = loser.content;
        long ts = Math.max(winner.updatedAtMs, loser.updatedAtMs);
        SyncMemo combined = new SyncMemo(winner.id,
            winner.title.isEmpty() ? loser.title : winner.title,
            mergedContent, new ArrayList<>(itemUnion.values()), ts, false);
        memoMap.put(combined.id, combined);
        if (winner == inc || unionAdded) memosMerged++;
      }
    }

    // 2. Merge Cloud Bookmarks (tombstone-safe + conflict copy on differing active URL/extractCode)
    Map<String, SyncCloudBookmark> bmMap = new LinkedHashMap<>();
    if (localBookmarks != null) for (SyncCloudBookmark b : localBookmarks) if (b != null) bmMap.put(b.id, b);
    int bookmarksMerged = 0;
    if (incomingBookmarks != null) {
      for (SyncCloudBookmark inc : incomingBookmarks) {
        if (inc == null) continue;
        SyncCloudBookmark cur = bmMap.get(inc.id);
        if (cur == null) {
          bmMap.put(inc.id, inc);
          bookmarksMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) bmMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            bmMap.put(inc.id, inc);
            bookmarksMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            bmMap.put(inc.id, inc);
            bookmarksMerged++;
          }
          continue;
        }
        if (cur.sameContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) bmMap.put(inc.id, inc);
          continue;
        }
        SyncCloudBookmark winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncCloudBookmark loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        bmMap.put(winner.id, winner);
        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!bmMap.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.providerName : loser.title) + CONFLICT_SUFFIX);
          bmMap.put(conflictId, new SyncCloudBookmark(
              conflictId, baseTitle, loser.providerId, loser.providerName,
              loser.cleanUrl, loser.extractCode, loser.note, loser.updatedAtMs, false));
        }
        bookmarksMerged++;
      }
    }

    // 3. Merge Web Tools (tombstone-safe + conflict copy on differing URL)
    Map<String, SyncWebTool> toolMap = new LinkedHashMap<>();
    if (localTools != null) for (SyncWebTool t : localTools) if (t != null) toolMap.put(t.id, t);
    int toolsMerged = 0;
    if (incomingTools != null) {
      for (SyncWebTool inc : incomingTools) {
        if (inc == null) continue;
        SyncWebTool cur = toolMap.get(inc.id);
        if (cur == null) {
          toolMap.put(inc.id, inc);
          toolsMerged++;
          continue;
        }
        if (cur.deleted && inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) toolMap.put(inc.id, inc);
          continue;
        }
        if (inc.deleted && !cur.deleted) {
          if (inc.updatedAtMs >= cur.updatedAtMs) {
            toolMap.put(inc.id, inc);
            toolsMerged++;
          }
          continue;
        }
        if (cur.deleted && !inc.deleted) {
          if (inc.updatedAtMs > cur.updatedAtMs) {
            toolMap.put(inc.id, inc);
            toolsMerged++;
          }
          continue;
        }
        if (cur.sameContent(inc)) {
          if (inc.updatedAtMs > cur.updatedAtMs) toolMap.put(inc.id, inc);
          continue;
        }
        SyncWebTool winner = inc.updatedAtMs >= cur.updatedAtMs ? inc : cur;
        SyncWebTool loser = inc.updatedAtMs >= cur.updatedAtMs ? cur : inc;
        toolMap.put(winner.id, winner);
        String conflictId = loser.id + "-conflict-" + loser.updatedAtMs;
        if (!toolMap.containsKey(conflictId)) {
          String baseTitle = loser.title.endsWith(CONFLICT_SUFFIX)
              ? loser.title
              : ((loser.title.isEmpty() ? loser.url : loser.title) + CONFLICT_SUFFIX);
          toolMap.put(conflictId, new SyncWebTool(
              conflictId, baseTitle, loser.url, loser.description,
              loser.accentHex, loser.icon, loser.updatedAtMs, false));
        }
        toolsMerged++;
      }
    }

    return new WorkbenchMergeResult(
        new ArrayList<>(memoMap.values()),
        new ArrayList<>(bmMap.values()),
        new ArrayList<>(toolMap.values()),
        memosMerged, bookmarksMerged, toolsMerged);
  }

  static boolean sameContent(SyncCloudBookmark first, SyncCloudBookmark o) {
    return o != null
        && first.title.equals(o.title)
        && first.providerId.equals(o.providerId)
        && first.cleanUrl.equals(o.cleanUrl)
        && first.extractCode.equals(o.extractCode)
        && first.note.equals(o.note);
  }

  static boolean sameContent(SyncWebTool first, SyncWebTool o) {
    return o != null
        && first.title.equals(o.title)
        && first.url.equals(o.url)
        && first.description.equals(o.description)
        && first.accentHex.equals(o.accentHex)
        && first.icon.equals(o.icon);
  }
}
