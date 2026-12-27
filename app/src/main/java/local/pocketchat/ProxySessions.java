package local.pocketchat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns accepted sockets from admission through handshake and both FINs. */
final class ProxySessions implements AutoCloseable {
  interface Handler { void handle(Session session) throws Exception; }
  interface Remote extends AutoCloseable {
    void writeAllBlocking(byte[] bytes) throws IOException;
    byte[] readBlocking(int limit) throws IOException;
    void finishSendBlocking() throws IOException;
    @Override void close();
  }

  private static final Semaphore PROCESS_LIMIT = new Semaphore(32);
  private final Set<Session> active = ConcurrentHashMap.newKeySet();
  private final ThreadPoolExecutor workers;
  private final ScheduledThreadPoolExecutor timer;
  private final int limit;
  private final long idleNanos;
  private boolean stopped;

  ProxySessions(int limit, long idleMillis) {
    this.limit = limit;
    idleNanos = TimeUnit.MILLISECONDS.toNanos(idleMillis);
    // One slot per direction even when all uploads block at once.
    workers = new ThreadPoolExecutor(2 * limit, 2 * limit, 30, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(2 * limit), r -> daemon(r, "luma-proxy-io"));
    workers.allowCoreThreadTimeOut(true);
    timer = new ScheduledThreadPoolExecutor(1, r -> daemon(r, "luma-proxy-idle"));
    timer.setRemoveOnCancelPolicy(true);
  }

  static Thread daemon(Runnable task, String name) {
    Thread thread = new Thread(task, name);
    thread.setDaemon(true);
    return thread;
  }

  synchronized boolean submit(Socket client, Handler handler) {
    if (stopped || active.size() >= limit || !PROCESS_LIMIT.tryAcquire()) {
      closeQuietly(client);
      return false;
    }
    Session session = new Session(client);
    active.add(session);
    session.arm();
    try {
      workers.execute(() -> {
        try (session) {
          if (!session.closed.get()) handler.handle(session);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
        } catch (Exception ignored) {
          // Disconnects and handshake failures terminate only this session.
        } finally {
          active.remove(session);
          PROCESS_LIMIT.release();
        }
      });
      return true;
    } catch (RejectedExecutionException rejected) {
      session.close();
      active.remove(session);
      PROCESS_LIMIT.release();
      return false;
    }
  }

  int count() { return active.size(); }
  static int availablePermits() { return PROCESS_LIMIT.availablePermits(); }

  final class Session implements AutoCloseable {
    final Socket client;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile long progress = System.nanoTime();
    private AutoCloseable upstream, cleanup;
    synchronized void onClose(AutoCloseable hook) {
      if(closed.get())closeQuietly(hook); else cleanup=hook;
    }
    private ScheduledFuture<?> timeout;

    Session(Socket client) {
      this.client = client;
    }

    private synchronized void arm() {
      timeout = timer.schedule(this::checkIdle, idleNanos, TimeUnit.NANOSECONDS);
    }

    // No periodic wakeups while the browser has no active sockets.
    private synchronized void checkIdle() {
      if (closed.get()) return;
      long remaining = idleNanos - (System.nanoTime() - progress);
      if (remaining <= 0) close();
      else timeout = timer.schedule(this::checkIdle, remaining, TimeUnit.NANOSECONDS);
    }

    synchronized void attach(AutoCloseable resource) throws IOException {
      if (closed.get()) {
        closeQuietly(resource);
        throw new IOException("Session stopped during handshake");
      }
      upstream = resource;
    }

    void relay(InputStream in, OutputStream out, Remote remote) throws IOException, InterruptedException {
      // Idle is measured across both directions, including blocked writes and QUIC reads.
      client.setSoTimeout(0);
      progress = System.nanoTime();
      CountDownLatch downloaded = new CountDownLatch(1);
      workers.execute(() -> {
        try {
          while (!closed.get()) {
            byte[] bytes = remote.readBlocking(16384);
            if (bytes == null || bytes.length == 0) {
              client.shutdownOutput();
              return;
            }
            out.write(bytes);
            progress = System.nanoTime();
          }
        } catch (Exception failed) {
          close();
        } finally {
          downloaded.countDown();
        }
      });
      byte[] buffer = new byte[16384];
      while (!closed.get()) {
        int n = in.read(buffer);
        if (n < 0) {
          remote.finishSendBlocking();
          downloaded.await();
          return;
        }
        if (n > 0) {
          remote.writeAllBlocking(n == buffer.length ? buffer : Arrays.copyOf(buffer, n));
          progress = System.nanoTime();
        }
      }
    }

    @Override public synchronized void close() {
      if (!closed.compareAndSet(false, true)) return;
      timeout.cancel(false);
      closeQuietly(client);
      if (cleanup != null) closeQuietly(cleanup);
      if (upstream != null) closeQuietly(upstream);
    }
  }

  static Remote tcp(Socket socket, InputStream input, OutputStream output) {
    return new Remote() {
      private final byte[] buffer = new byte[16384];
      public void writeAllBlocking(byte[] bytes) throws IOException { output.write(bytes); }
      public byte[] readBlocking(int limit) throws IOException {
        int n = input.read(buffer, 0, Math.min(limit, buffer.length));
        return n < 0 ? null : n == buffer.length ? buffer : Arrays.copyOf(buffer, n);
      }
      public void finishSendBlocking() throws IOException { socket.shutdownOutput(); }
      public void close() { closeQuietly(socket); }
    };
  }

  private static void closeQuietly(AutoCloseable resource) {
    try { resource.close(); } catch (Exception ignored) {}
  }

  @Override public synchronized void close() {
    if (stopped) return;
    stopped = true;
    for (Session session : active) session.close();
    timer.shutdownNow();
    // Drain admitted tasks so every permit and completion latch is released.
    workers.shutdown();
  }
}
