package local.pocketchat;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class LinkOperations {
  private LinkOperations() {}

  // Called under the same lock as network changes and peer removal.
  static boolean acceptEpoch(Long current, long opening, boolean active, boolean jobActive) {
    return active && jobActive && current != null && current == opening;
  }

  static void acknowledge(ConcurrentHashMap<String, Long> connected, String node, long generation) {
    connected.merge(node, generation, Math::max);
  }

  static boolean release(ConcurrentHashMap<String, Long> connected, String node, long generation) {
    return connected.remove(node, generation);
  }

  static final class PendingQuotaRefresh {
    private final List<Consumer<Boolean>> waiters = new ArrayList<>();
    private boolean running, probing, requireProbe;

    synchronized boolean offer(boolean probe, Consumer<Boolean> waiter) {
      waiters.add(waiter);
      if (running) {
        requireProbe |= probe && !probing;
        return false;
      }
      running = true;
      probing = probe;
      return true;
    }

    // Null reserves one stronger follow-up. The worker delivers outside the lock.
    synchronized List<Consumer<Boolean>> finish() {
      if (requireProbe) {
        requireProbe = false;
        probing = true;
        return null;
      }
      running = false;
      probing = false;
      List<Consumer<Boolean>> ready = new ArrayList<>(waiters);
      waiters.clear();
      return ready;
    }
  }
}
