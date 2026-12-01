package local.pocketchat;

import java.util.*;

/** Pure-Java policy deciding when an internal entry node is congested and which faster peer to suggest. */
final class EntryCongestionPolicy {
  private EntryCongestionPolicy() {}

  static final int HIGH_LATENCY_MS = 800;
  static final int MAX_HEALTHY_CANDIDATE_MS = 600;
  static final int MIN_IMPROVEMENT_MS = 250;
  static final double MIN_IMPROVEMENT_RATIO = 0.65;
  static final int CONSECUTIVE_FAIL_THRESHOLD = 2;
  static final long SNOOZE_COOLDOWN_MS = 180_000L;

  static final class Suggestion {
    final String currentEntry;
    final String targetEntry;
    final int currentDelayMs;
    final int targetDelayMs;
    final boolean currentTimedOut;
    final String reason;

    Suggestion(String currentEntry, String targetEntry, int currentDelayMs, int targetDelayMs, boolean currentTimedOut, String reason) {
      this.currentEntry = currentEntry;
      this.targetEntry = targetEntry;
      this.currentDelayMs = currentDelayMs;
      this.targetDelayMs = targetDelayMs;
      this.currentTimedOut = currentTimedOut;
      this.reason = reason;
    }
  }

  /**
   * Evaluates whether the active entry is congested (either >=2 consecutive failed probes or >=800ms latency)
   * and picks the fastest healthy peer in the allowed pool that offers a meaningful latency drop.
   *
   * @param latencySamples map of entryName -> int[]{samples, delayMs}
   */
  static Suggestion evaluate(
      String currentEntry,
      int currentDelayMs,
      boolean currentFreshFail,
      int consecutiveFails,
      List<String> allowedEntries,
      Map<String, int[]> latencySamples) {
    if (currentEntry == null || currentEntry.isEmpty() || allowedEntries == null || allowedEntries.size() < 2 || latencySamples == null) {
      return null;
    }
    boolean timedOut = currentFreshFail && consecutiveFails >= CONSECUTIVE_FAIL_THRESHOLD;
    boolean slow = !timedOut && currentDelayMs >= HIGH_LATENCY_MS;
    if (!timedOut && !slow) return null;

    String bestNode = null;
    int bestDelay = Integer.MAX_VALUE;
    for (String candidate : allowedEntries) {
      if (candidate == null || candidate.isEmpty() || candidate.equals(currentEntry)) continue;
      int[] stats = latencySamples.get(candidate);
      if (stats == null || stats.length < 2) continue;
      int samples = stats[0];
      int delay = stats[1];
      if (samples <= 0 || delay <= 0) continue;
      if (delay < bestDelay) {
        bestDelay = delay;
        bestNode = candidate;
      }
    }
    if (bestNode == null) return null;

    if (timedOut) {
      if (bestDelay > MAX_HEALTHY_CANDIDATE_MS) return null;
      return new Suggestion(currentEntry, bestNode, -1, bestDelay, true, "当前入口连续探测超时");
    }

    int improvement = currentDelayMs - bestDelay;
    if (improvement < MIN_IMPROVEMENT_MS) return null;
    if (bestDelay > (int) Math.floor(currentDelayMs * MIN_IMPROVEMENT_RATIO)) return null;
    return new Suggestion(currentEntry, bestNode, currentDelayMs, bestDelay, false,
        "当前入口延迟较高 (" + currentDelayMs + "ms)");
  }

  static boolean isSnoozed(long dismissedAtMono, long nowMono, String dismissedKey, String currentKey) {
    if (dismissedAtMono <= 0L || dismissedKey == null || !dismissedKey.equals(currentKey)) return false;
    return nowMono - dismissedAtMono < SNOOZE_COOLDOWN_MS;
  }
}
