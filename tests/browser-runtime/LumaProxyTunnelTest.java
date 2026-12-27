package local.pocketchat;

import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

public final class LumaProxyTunnelTest {
  private static void check(boolean value) {
    if (!value) throw new AssertionError();
  }

  private static void await(BooleanSupplier condition) throws Exception {
    long start = System.nanoTime();
    while (!condition.getAsBoolean()) {
      if (System.nanoTime() - start > TimeUnit.SECONDS.toNanos(4)) throw new AssertionError("timeout");
      Thread.sleep(5);
    }
  }

  private static final class Pair implements AutoCloseable {
    final Socket user, proxy;
    Pair() throws IOException {
      try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
        user = new Socket(server.getInetAddress(), server.getLocalPort());
        user.setSoTimeout(4000);
        proxy = server.accept();
      }
    }
    public void close() throws IOException { proxy.close(); user.close(); }
  }

  private static final class Stream implements ProxySessions.Remote {
    final BlockingQueue<byte[]> inbound = new LinkedBlockingQueue<>();
    final ByteArrayOutputStream upload = new ByteArrayOutputStream();
    final AtomicInteger closes = new AtomicInteger();
    final AtomicInteger finishes = new AtomicInteger();
    volatile boolean failWrite;

    public byte[] readBlocking(int limit) throws IOException {
      try {
        byte[] bytes = inbound.take();
        if (bytes.length == 1) throw new IOException("read failure");
        return bytes.length == 0 ? null : bytes;
      } catch (InterruptedException e) { throw new IOException(e); }
    }
    public void writeAllBlocking(byte[] bytes) throws IOException {
      if (failWrite) throw new IOException("write failure");
      upload.write(bytes);
    }
    public void finishSendBlocking() { finishes.incrementAndGet(); }
    public void close() { closes.incrementAndGet(); inbound.add(new byte[0]); }
  }

  private static Stream start(ProxySessions pool, Pair pair) {
    Stream remote = new Stream();
    check(pool.submit(pair.proxy, session -> {
      session.attach(remote);
      session.relay(pair.proxy.getInputStream(), pair.proxy.getOutputStream(), remote);
    }));
    return remote;
  }

  private static void halfClose(boolean clientFirst) throws Exception {
    try (ProxySessions pool = new ProxySessions(1, 10000); Pair pair = new Pair()) {
      Stream remote = start(pool, pair);
      byte[] payload = new byte[32769];
      Arrays.fill(payload, (byte) 71);
      if (!clientFirst) {
        remote.inbound.add(new byte[0]);
        check(pair.user.getInputStream().read() == -1);
        check(remote.finishes.get() == 0 && remote.closes.get() == 0);
      }
      pair.user.getOutputStream().write(payload);
      pair.user.shutdownOutput();
      await(() -> remote.finishes.get() == 1);
      check(Arrays.equals(payload, remote.upload.toByteArray()));
      if (clientFirst) {
        check(remote.closes.get() == 0);
        remote.inbound.add(Arrays.copyOfRange(payload, 0, 16000));
        remote.inbound.add(Arrays.copyOfRange(payload, 16000, 32000));
        remote.inbound.add(Arrays.copyOfRange(payload, 32000, payload.length));
        remote.inbound.add(new byte[0]);
        check(Arrays.equals(payload, pair.user.getInputStream().readAllBytes()));
      }
      await(() -> pool.count() == 0);
      check(remote.closes.get() == 1 && pair.proxy.isClosed());
    }
  }

  private static void abort(String cause) throws Exception {
    try (ProxySessions pool = new ProxySessions(1, cause.equals("idle") ? 100 : 10000);
         Pair pair = new Pair()) {
      Stream remote = start(pool, pair);
      switch (cause) {
        case "read" -> remote.inbound.add(new byte[1]);
        case "write" -> {
          remote.failWrite = true;
          pair.user.getOutputStream().write(1);
        }
        case "idle" -> pair.user.shutdownOutput();
      }
      await(() -> pool.count() == 0);
      check(remote.closes.get() == 1 && pair.proxy.isClosed());
    }
  }

  private static void capacity() throws Exception {
    try (ProxySessions pool = new ProxySessions(2, 10000);
         Pair a = new Pair(); Pair b = new Pair(); Pair extra = new Pair()) {
      Stream first = start(pool, a);
      Stream second = start(pool, b);
      check(!pool.submit(extra.proxy, session -> { throw new AssertionError(); }));
      check(extra.proxy.isClosed() && pool.count() == 2);
      a.user.shutdownOutput();
      b.user.shutdownOutput();
      await(() -> first.finishes.get() == 1 && second.finishes.get() == 1);
      pool.close();
      pool.close();
      await(() -> pool.count() == 0);
      check(first.closes.get() == 1 && second.closes.get() == 1);
    }
  }

  private static void lateOpen() throws Exception {
    try (ProxySessions pool = new ProxySessions(1, 10000); Pair pair = new Pair()) {
      CountDownLatch opening = new CountDownLatch(1), resume = new CountDownLatch(1);
      Stream remote = new Stream();
      check(pool.submit(pair.proxy, session -> {
        session.attach(resume::countDown);
        opening.countDown();
        check(resume.await(4, TimeUnit.SECONDS));
        session.attach(remote);
      }));
      check(opening.await(4, TimeUnit.SECONDS));
      pool.close();
      check(resume.getCount() == 0);
      await(() -> pool.count() == 0);
      check(remote.closes.get() == 1 && pair.proxy.isClosed());
    }
  }

  public static void main(String[] args) throws Exception {
    halfClose(true);
    halfClose(false);
    abort("read");
    abort("write");
    abort("idle");
    capacity();
    lateOpen();
    System.out.println("LumaProxyTunnelTest PASS (7 scenarios)");
  }
}
