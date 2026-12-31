package local.pocketchat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import static local.pocketchat.SyncedBrowserSession.Cookies.*;

/** Drives the production admission/exit callbacks without Android, sleeps, or a live PC. */
public final class SyncedBrowserSessionTest {
  private static void check(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  private static final String[] NEW = {"https://fixture.invalid/", "id=new"};

  private static final class Profile extends SyncedBrowserSession.Setup {
    final List<String> calls;
    final List<Consumer<Boolean>> writes = new ArrayList<>();
    boolean current = true, proxy = true;
    Consumer<Integer> cleared;
    Runnable flushed, timeout;

    Profile() { this(new ArrayList<>()); }
    Profile(List<String> calls) {
      super(() -> calls.add("teardown"));
      this.calls = calls;
    }
    @Override boolean current() { return current; }
    @Override boolean applyProxy() { calls.add("proxy"); return proxy; }
    @Override void clear(Consumer<Integer> callback) { calls.add("clear"); cleared = callback; }
    @Override void set(String url, String line, Consumer<Boolean> callback) {
      calls.add(line);
      writes.add(callback);
    }
    @Override void flush(Runnable callback) { calls.add("flush"); flushed = callback; }
    @Override void post(Runnable step) { step.run(); }
    @Override void nextFrame(Runnable step) { step.run(); }
    @Override void scheduleTimeout(Runnable task) { check(timeout == null, "overlap"); timeout = task; }
    @Override void cancelTimeout(Runnable task) { check(task == timeout, "timer"); timeout = null; }
    @Override void showFailure(String reason) { calls.add("failed"); }
    @Override void ready() { calls.add("navigate"); }
  }

  private static void admission() throws Exception {
    var fresh = SyncedBrowserSession.plan(true, true, "v2", "v2");
    check(fresh == REPLACE, "P1-05 formal handoff overrides cached version");
    check(SyncedBrowserSession.plan(false, true, "v2", SyncedBrowserSession.REPLACING) == REPLACE,
        "a failed handoff must clear again before retry");
    check(SyncedBrowserSession.plan(false, true, "v2", "v2") == KEEP, "ordinary reopen preserves live cookies");
    try {
      SyncedBrowserSession.plan(true, false, "v2", null);
      throw new AssertionError("missing payload mistaken for logout");
    } catch (IOException expected) {}

    Profile blocked = new Profile();
    blocked.proxy = false;
    blocked.start(fresh, List.of());
    check(blocked.calls.equals(List.of("proxy", "teardown", "failed")), "P1-09 proxy rejected");

    Profile logout = new Profile();
    logout.start(fresh, List.of());
    check(logout.calls.equals(List.of("proxy", "clear")), "empty snapshot must clear old cookies");
    logout.cleared.accept(3);
    check(logout.calls.equals(List.of("proxy", "clear", "flush")), "logout waits for flush");
    logout.flushed.run();
    logout.flushed.run();
    check(logout.calls.equals(List.of("proxy", "clear", "flush", "navigate")), "logout navigates once");

    Profile changed = new Profile();
    int batch = HotPathPolicy.COOKIE_BATCH;
    changed.start(fresh, Collections.nCopies(batch + 1, NEW));
    check(changed.writes.isEmpty(), "new cookies cannot precede old profile clear");
    changed.cleared.accept(0);
    check(changed.writes.size() == batch, "zero deletions is valid");
    for (int i = batch - 1; i > 0; i--) changed.writes.get(i).accept(true);
    check(changed.writes.size() == batch && changed.flushed == null, "incomplete batch");
    changed.writes.get(0).accept(true);
    changed.writes.get(batch).accept(true);
    check(changed.calls.contains("id=new") && !changed.calls.contains("navigate"), "still flushing");
    changed.flushed.run();
    check(changed.calls.get(changed.calls.size() - 1).equals("navigate"), "changed snapshot complete");

    Profile timeout = new Profile();
    timeout.start(fresh, List.of());
    timeout.timeout.run();
    timeout.cleared.accept(1);
    check(timeout.calls.equals(List.of("proxy", "clear", "teardown", "failed")), "late clear");
    Profile rejected = new Profile();
    rejected.start(fresh, Collections.singletonList(NEW));
    rejected.cleared.accept(1);
    rejected.writes.get(0).accept(false);
    check(rejected.calls.contains("failed") && rejected.flushed == null, "failed injection");
    Profile stale = new Profile();
    stale.start(fresh, List.of());
    stale.cleared.accept(1);
    stale.current = false;
    stale.flushed.run();
    check(!stale.calls.contains("navigate"), "stale generation");
  }

  private static final class Exit extends SyncedBrowserSession.Exit {
    Consumer<SessionSnapshot.Committed> saved;
    Runnable discard, flushed;
    boolean closed, rejected, unchanged = true;
    Exit(CompletableFuture<String> result, AtomicBoolean current) { super(result, current::get); }
    @Override void save(CookieCapture.Success capture, Consumer<SessionSnapshot.Committed> done) { saved = done; }
    @Override void flush(Runnable done) { flushed = done; }
    @Override boolean unchanged() { return unchanged; }
    @Override void close() { closed = true; }
    @Override void confirmDiscard(String reason, Runnable confirm) { discard = confirm; }
    @Override void rejected(String reason) { rejected = true; }
  }

  private static void exit() {
    var current = new AtomicBoolean(true);
    CookieCapture partitioned = CookieCapture.parse(true, J.obj("cookies", J.arr(J.obj(
        "name", "id", "domain", "fixture.invalid", "value", "private", "partitioned", true))).toString());
    check(partitioned instanceof CookieCapture.Failure, "unsupported partition");
    var remote = new CompletableFuture<String>();
    var strict = new Exit(remote, current);
    strict.captured(partitioned);
    check(remote.isDone() && remote.join() == null && strict.rejected && !strict.closed && strict.discard == null,
        "W6-04 failed capture must not acknowledge handoff or force exit");

    var local = new Exit(null, current);
    local.captured(partitioned);
    check(local.saved == null && !local.closed, "no partial overwrite or automatic discard");
    local.discard.run();
    check(local.closed, "local exit after capture failure");

    var ok = new CookieCapture.Success(List.of());
    var tokenChanged = new Exit(null, current);
    tokenChanged.captured(ok);
    tokenChanged.saved.accept(null);
    tokenChanged.discard.run();
    check(tokenChanged.closed && tokenChanged.flushed == null, "local exit after stale write rejection");

    var committed = new SessionSnapshot.Committed(J.obj("revision", 3), "fixture");
    var timedOut = new Exit(null, current);
    timedOut.captured(ok);
    timedOut.saved.accept(committed);
    timedOut.run();
    timedOut.flushed.run();
    check(!timedOut.closed && timedOut.discard != null, "late flush cannot override confirmation");
    current.set(false);
    timedOut.discard.run();
    check(!timedOut.closed, "discard from a stale prompt cannot close a new session");
    current.set(true);

    for (boolean revoke : List.of(false, true)) {
      var result = new CompletableFuture<String>();
      var handoff = new Exit(result, current);
      handoff.captured(ok);
      handoff.saved.accept(committed);
      check(!result.isDone() && !handoff.closed, "handoff waits for flush");
      current.set(!revoke);
      handoff.flushed.run();
      check(result.isDone() && handoff.closed == !revoke
          && (revoke ? result.join() == null : committed.json.equals(result.join())), "authorization at close");
    }
  }

  public static void main(String[] args) throws Exception {
    admission();
    exit();
    System.out.println("SyncedBrowserSessionTest PASS (P1-05, P1-09, W6-04, revocation)");
  }
}
