package local.pocketchat;

public final class LumaKeepAliveTest {
  private static void check(boolean value) {
    if (!value) throw new AssertionError();
  }

  public static void main(String[] args) {
    check(KeepAlivePolicy.restore(false, false) == KeepAlivePolicy.State.OFF);
    check(KeepAlivePolicy.restore(true, true) == KeepAlivePolicy.State.SYSTEM_PAUSED);
    check(KeepAlivePolicy.restore(false, true) == KeepAlivePolicy.State.SYSTEM_PAUSED);
    check(KeepAlivePolicy.restore(true, false) == KeepAlivePolicy.State.ENABLED);
    java.util.List<String> actions = new java.util.ArrayList<>();
    KeepAlivePolicy.onTimeout(state -> actions.add(state.name()), () -> actions.add("stop"));
    check(actions.equals(java.util.List.of("SYSTEM_PAUSED", "stop")));
    actions.clear();
    KeepAlivePolicy.onTimeout(state -> { throw new IllegalStateException(); }, () -> actions.add("stop"));
    check(actions.equals(java.util.List.of("stop")));
    KeepAlivePolicy updates = new KeepAlivePolicy();
    updates.dispatched(100);
    check(updates.schedule(101) == 4999);
    for (int i = 0; i < 1000; i++) check(updates.schedule(102 + i) == -1);
    updates.dispatched(5100);
    check(updates.schedule(15000) == 250);
    long[] steps = {2000, 4000, 8000, 16000, 30000, 60000, 60000};
    for (int i = 0; i < steps.length; i++) {
      for (int n = 0; n < 100; n++) {
        long delay = LinkRetry.delayMillis(i);
        check(delay >= steps[i] * 4 / 5 && delay <= steps[i]);
      }
    }
    System.out.println("LumaKeepAliveTest PASS (pause/resume, burst coalescing, jitter and cap)");
  }
}
