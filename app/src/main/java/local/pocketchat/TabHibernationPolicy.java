package local.pocketchat;

import java.util.*;

/** Pure-Java LRU policy selecting excess cold background tabs to hibernate while keeping hot tabs instant. */
final class TabHibernationPolicy {
  static final int MAX_HOT_TABS = 3;

  private TabHibernationPolicy() {}

  static final class Entry {
    final int index;
    final boolean active;
    final boolean liveSurface;
    final boolean protectedBusy;
    final long lastUsedMono;

    Entry(int index, boolean active, boolean liveSurface, boolean protectedBusy, long lastUsedMono) {
      this.index = index;
      this.active = active;
      this.liveSurface = liveSurface;
      this.protectedBusy = protectedBusy;
      this.lastUsedMono = lastUsedMono;
    }
  }

  /**
   * Returns indices of cold background tabs that should be hibernated so at most {@code maxHotTabs} live
   * surfaces remain resident. Active and busy tabs (downloading / pending file picker) are never hibernated.
   */
  static List<Integer> selectForHibernation(List<Entry> entries, int maxHotTabs) {
    if (entries == null || entries.isEmpty() || maxHotTabs < 1) return Collections.emptyList();
    int liveCount = 0;
    List<Entry> evictable = new ArrayList<>();
    for (Entry e : entries) {
      if (e == null || !e.liveSurface) continue;
      liveCount++;
      if (!e.active && !e.protectedBusy) evictable.add(e);
    }
    int excess = liveCount - maxHotTabs;
    if (excess <= 0 || evictable.isEmpty()) return Collections.emptyList();

    evictable.sort((a, b) -> {
      int cmp = Long.compare(a.lastUsedMono, b.lastUsedMono);
      return cmp != 0 ? cmp : Integer.compare(a.index, b.index);
    });
    int count = Math.min(excess, evictable.size());
    List<Integer> victims = new ArrayList<>(count);
    for (int i = 0; i < count; i++) victims.add(evictable.get(i).index);
    return victims;
  }
}
