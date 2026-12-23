package local.pocketchat;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** One deadline and one terminal delivery, including setup, publication and cleanup. */
final class SubscriptionTask {
  static final int LOCAL_MS = 12_000;
  static final int REFRESH_MS = 55_000;
  static final int IMPORT_MS = 75_000; // May also validate a separate exit provider.

  interface Work<T> { T run(SubscriptionTask task) throws Exception; }
  interface Done<T> { void done(T result, String error); }

  /** Only for fixed local labels or messages already classified at a trust boundary. */
  static final class Failure extends IOException {
    Failure(String safeMessage) { super(safeMessage); }
  }

  // A stuck content provider or keystore must not own the queue for the next paste.
  private static final Semaphore slots = new Semaphore(8);
  private static final ScheduledThreadPoolExecutor timer =
      new ScheduledThreadPoolExecutor(1, r -> daemon("subscription-deadline", r));
  static { timer.setRemoveOnCancelPolicy(true); }

  private final long deadline;
  private final AtomicBoolean finished = new AtomicBoolean();
  private final AtomicReference<Runnable> abort = new AtomicReference<>();
  private volatile String stage;
  private volatile boolean cancelled;
  private volatile Thread worker;
  private volatile ScheduledFuture<?> alarm;
  private Runnable cancelAction;

  private SubscriptionTask(String stage, int timeoutMs) {
    this.stage = stage;
    deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
  }

  private static Thread daemon(String name, Runnable r) {
    Thread thread = new Thread(r, name);
    thread.setDaemon(true);
    return thread;
  }

  static <T> SubscriptionTask start(String stage, int timeoutMs, Executor delivery,
      Work<T> work, Done<T> callback) {
    SubscriptionTask task = new SubscriptionTask(stage, timeoutMs);
    task.cancelAction = () -> task.complete(delivery, callback, null, "操作已取消", true);
    boolean acquired = false;
    try {
      acquired = slots.tryAcquire();
      if (!acquired) {
        task.complete(delivery, callback, null, "[" + stage + "] 任务繁忙，请稍后重试", false);
        return task;
      }
      task.worker = daemon("subscription-work", () -> {
        T result = null;
        String error = "";
        try {
          task.check();
          result = work.run(task);
        } catch (Throwable failure) {
          error = task.reason(failure);
        } finally {
          slots.release();
          task.complete(delivery, callback, result, error, false);
        }
      });
      task.alarm = timer.schedule(() -> task.complete(delivery, callback, null, "", true),
          task.deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
      task.worker.start();
    } catch (Throwable unavailable) {
      if (acquired) slots.release();
      task.complete(delivery, callback, null, "[" + stage + "] 无法启动任务，请稍后重试", false);
    }
    return task;
  }

  private <T> void complete(Executor delivery, Done<T> callback, T result, String error, boolean stop) {
    if (!finished.compareAndSet(false, true)) return;
    boolean timeout = expired() || (stop && error.isEmpty());
    cancelled = stop || timeout;
    ScheduledFuture<?> pending = alarm;
    if (pending != null) pending.cancel(false);
    String message = timeout ? "[" + stage + "] 操作超时，请检查后重试"
        : stop ? "[" + stage + "] " + error : error;
    try {
      delivery.execute(() -> callback.done(message.isEmpty() ? result : null, message));
    } finally {
      if (cancelled) {
        // Neither a blocking close nor a slow interrupt handler may occupy the timer.
        abortAsync(abort.getAndSet(null));
        Thread running = worker;
        if (running != null && running != Thread.currentThread()) abortAsync(running::interrupt);
      }
    }
  }

  private static void abortAsync(Runnable action) {
    if (action == null) return;
    try {
      daemon("subscription-cancel", () -> {
        try { action.run(); } catch (Throwable ignored) { /* Already terminal. */ }
      }).start();
    } catch (Throwable ignored) { /* Resource exhaustion, keep the deadline thread alive. */ }
  }

  void onCancel(Runnable action) {
    abort.set(action);
    if (cancelled) abortAsync(abort.getAndSet(null));
  }

  void cancel() { cancelAction.run(); }
  boolean cancelled() { return cancelled; }

  private boolean expired() { return System.nanoTime() - deadline >= 0; }

  void check() throws InterruptedIOException {
    if (finished.get() || expired() || Thread.currentThread().isInterrupted())
      throw new InterruptedIOException();
  }

  void stage(String next) throws InterruptedIOException {
    check();
    stage = next;
  }

  String reason(Throwable failure) {
    if (failure instanceof Failure) return failure.getMessage();
    String prefix = "[" + stage + "] ";
    if (failure instanceof LinkageError) return prefix + "组件加载失败，请更新应用";
    if (failure instanceof OutOfMemoryError) return prefix + "内存不足，请关闭其他应用后重试";
    if (failure instanceof SecurityException) return prefix + "无法访问所需资源，请检查权限";
    if (failure instanceof java.util.concurrent.TimeoutException) return prefix + "网络库正忙，等待超时，请重试";
    if (failure.getClass() == IOException.class) {
      String detail = failure.getMessage();
      if ("此订阅地址已存在".equals(detail)) return prefix + "此订阅地址已存在";
      if ("此出口已存在".equals(detail)) return prefix + "此出口已存在";
      if ("请填写有效的固定出口地址".equals(detail)) return prefix + "请填写有效的固定出口地址";
      if ("订阅已编辑、删除或重新更新，旧结果未应用".equals(detail))
        return prefix + "订阅已变更，请重新读取";
    }
    if (failure instanceof InterruptedIOException || failure instanceof InterruptedException)
      return prefix + "操作中断或超时，请重试";
    switch (stage) {
      case "parse": return prefix + "配置不完整或格式不支持，请检查分享文件或 HTTP/HTTPS 订阅链接";
      case "save": return prefix + "无法保存，请检查存储空间或重新读取网络库";
      case "core": return prefix + "内置网络内核未能读取节点";
      case "fetch": return prefix + "订阅下载失败，请检查网络";
      default: return prefix + "无法读取数据，请检查来源或稍后重试";
    }
  }
}
