package local.pocketchat;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Admission and exit sequencing for one generation of a synced browser. */
final class SyncedBrowserSession {
  private SyncedBrowserSession() {}

  /** A paused window briefly keeps its last background tab warm. Pressure evicts it immediately. */
  static int hotTabLimit(int level, boolean paused) {
    int effective = BrowserStabilityPolicy.effectiveTrim(level, !paused);
    int limit = TabHibernationPolicy.maxHotTabsForTrimLevel(effective);
    return paused ? Math.min(TabHibernationPolicy.BACKGROUND_IDLE_MAX_HOT_TABS, limit) : limit;
  }

  // This cannot be a payload UUID. Interrupted handoffs must retry the entire snapshot.
  static final String REPLACING = "replacing";
  enum Cookies { KEEP, MERGE, REPLACE }

  static Cookies plan(boolean handoff, boolean hasPayload, String token, String installed) throws IOException {
    if (handoff || REPLACING.equals(installed)) {
      if (!hasPayload) throw new IOException("接力载荷不可用");
      return Cookies.REPLACE;
    }
    return hasPayload && !token.equals(installed) ? Cookies.MERGE : Cookies.KEEP;
  }

  /** Each step posts its completion to the main loop, even for synchronous SDK callbacks. */
  abstract static class Setup {
    private final Runnable teardown;
    Setup(Runnable teardown) { this.teardown = teardown; }

    abstract boolean current();
    abstract boolean applyProxy();
    abstract void clear(Consumer<Integer> done);
    abstract void set(String url, String line, Consumer<Boolean> done);
    abstract void flush(Runnable done);
    abstract void post(Runnable step);
    abstract void nextFrame(Runnable step);
    abstract void scheduleTimeout(Runnable timeout);
    abstract void cancelTimeout(Runnable timeout);
    abstract void showFailure(String reason);
    abstract void ready();

    final void failed(String reason) {
      teardown.run();
      showFailure(reason);
    }

    final void start(Cookies mode, List<String[]> headers) {
      if (!current()) return;
      boolean applied;
      try { applied = applyProxy(); }
      catch (RuntimeException | LinkageError error) { applied = false; }
      if (!applied) {
        failed("Chromium 代理应用失败，已阻止直连");
        return;
      }
      if (mode == Cookies.REPLACE) {
        BrowserEpoch.Batch clearing = step("清理", 1, () -> inject(headers, 0));
        // Cefrium reports the deletion count. Zero means the profile was already empty.
        try { clear(n -> clearing.result(0, n != null && n >= 0)); }
        catch (RuntimeException | LinkageError error) { clearing.result(0, null); }
      } else if (mode == Cookies.KEEP || headers.isEmpty()) {
        ready();
      } else {
        inject(headers, 0);
      }
    }

    private void inject(List<String[]> headers, int first) {
      if (!current()) return;
      if (first == headers.size()) {
        BrowserEpoch.Batch flushing = step("刷新", 1, this::ready);
        try { flush(() -> flushing.result(0, true)); }
        catch (RuntimeException | LinkageError error) { flushing.result(0, null); }
        return;
      }
      int end = Math.min(first + HotPathPolicy.COOKIE_BATCH, headers.size());
      BrowserEpoch.Batch batch = step("注入", end - first, () -> nextFrame(() -> inject(headers, end)));
      for (int i = first; i < end; i++) {
        int index = i - first;
        String[] pair = headers.get(i);
        try { set(pair[0], pair[1], ok -> batch.result(index, ok)); }
        catch (RuntimeException | LinkageError error) { batch.result(index, null); }
      }
    }

    private BrowserEpoch.Batch step(String operation, int count, Runnable success) {
      final class Step implements Runnable {
        final BrowserEpoch.Batch batch = new BrowserEpoch.Batch(count, () -> post(this));
        final Runnable timeout = batch::timeout;
        @Override public void run() {
          cancelTimeout(timeout);
          if (!current()) return;
          if (batch.success()) success.run();
          else failed("Cookie " + operation + "失败，成功 " + batch.ok + "，拒绝 " + batch.rejected
              + "，异常 " + batch.errors + "，超时 " + batch.timedOut + "，未打开网页");
        }
      }
      Step step = new Step();
      scheduleTimeout(step.timeout);
      return step.batch;
    }
  }

  /** A remote owner may only receive a fully saved and flushed snapshot. */
  abstract static class Exit implements Runnable {
    private final CompletableFuture<String> remote;
    private final BooleanSupplier current;
    private boolean finished;

    Exit(CompletableFuture<String> remote, BooleanSupplier current) {
      this.remote = remote;
      this.current = current;
    }

    abstract void save(CookieCapture.Success capture, Consumer<SessionSnapshot.Committed> saved);
    abstract void flush(Runnable done);
    abstract boolean unchanged();
    abstract void close();
    abstract void confirmDiscard(String reason, Runnable discard);
    abstract void rejected(String reason);

    private boolean active() {
      if (finished) return false;
      if (current.getAsBoolean() && (remote == null || !remote.isDone())) return true;
      finished = true;
      if (remote != null) remote.complete(null);
      return false;
    }

    final void captured(CookieCapture capture) {
      if (!active()) return;
      if (!(capture instanceof CookieCapture.Success)) {
        fail("无法完整采集实时 Cookie");
        return;
      }
      save((CookieCapture.Success) capture, committed -> {
        if (!active()) return;
        if (committed == null || !unchanged()) {
          fail("会话已变更或实时状态保存失败");
          return;
        }
        try {
          flush(() -> {
            if (!active()) return;
            if (!unchanged()) { fail("页面已变更"); return; }
            finished = true;
            close();
            if (remote != null) remote.complete(committed.json);
          });
        } catch (RuntimeException | LinkageError error) {
          fail("Cookie 刷新失败");
        }
      });
    }

    @Override public final void run() { fail("会话保存超时"); }

    private void fail(String reason) {
      if (!active()) return;
      finished = true;
      if (remote == null) confirmDiscard(reason, () -> {
        if (current.getAsBoolean()) close();
      });
      else if (remote.complete(null)) rejected(reason);
    }
  }
}
