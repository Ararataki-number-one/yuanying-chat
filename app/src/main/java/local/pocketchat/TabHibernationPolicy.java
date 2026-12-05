package local.pocketchat;

import java.util.*;

/** Pure-Java LRU policy selecting excess cold background tabs to hibernate while keeping hot tabs instant. */
final class TabHibernationPolicy {
  static final int MAX_HOT_TABS = 3;
  static final int BACKGROUND_IDLE_MAX_HOT_TABS = 2;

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

  /**
   * Adaptive hot-tab ceiling under Android ComponentCallbacks2 trim levels without importing Android SDK:
   * RUNNING_LOW(10) / UI_HIDDEN(20) -> 2 hot tabs; RUNNING_CRITICAL(15) / BACKGROUND(40)+ -> 1 (active only).
   */
  static int maxHotTabsForTrimLevel(int trimLevel) {
    if (trimLevel >= 40 || trimLevel == 15) return 1;
    if (trimLevel >= 10) return Math.min(2, MAX_HOT_TABS);
    return MAX_HOT_TABS;
  }

  /** Recycle non-selected tab thumbnail bitmaps only under severe memory pressure, not routine UI hide. */
  static boolean shouldRecycleBackgroundThumbnails(int trimLevel) {
    return trimLevel == 15 || trimLevel >= 40;
  }
}
