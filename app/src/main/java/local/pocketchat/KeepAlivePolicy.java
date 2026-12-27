package local.pocketchat;

/** Main-thread notification coalescing and persisted opt-in transitions. */
final class KeepAlivePolicy {
  enum State { OFF, ENABLED, SYSTEM_PAUSED }

  static State restore(boolean enabled, boolean paused) {
    if (paused) return State.SYSTEM_PAUSED;
    return enabled ? State.ENABLED : State.OFF;
  }

  static void onTimeout(java.util.function.Consumer<State> persist, Runnable stop) {
    try {
      persist.accept(State.SYSTEM_PAUSED);
    } catch (RuntimeException ignored) {
      // A preferences failure must never prevent stopSelf within the system deadline.
    } finally {
      stop.run();
    }
  }

  private long nextAllowed;
  private boolean pending;

  long schedule(long now) {
    if (pending) return -1;
    pending = true;
    return Math.max(250, nextAllowed - now);
  }

  void dispatched(long now) {
    pending = false;
    nextAllowed = now + 5000;
  }
}
