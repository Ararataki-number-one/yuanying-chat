package local.pocketchat;

import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;

/** Self-contained HTTP regression for ZIP-entry smart reuse, resume and self-healing fallback. */
public final class AppUpdateZipReuseTest {
  static final String ORIGIN = AppUpdatePolicy.asset("99.0.0");
  static final String CDN = "https://release-assets.githubusercontent.com/github-production-release-asset/42/PocketChat-99.0.0-chromium-arm64.apk?se=9999999999";
  static int passed;

  static void check(boolean ok, String name) {
    if (!ok) throw new AssertionError("FAILED: " + name);
    passed++;
  }

  static byte[] randomBytes(long seed, int len) {
    byte[] out = new byte[len];
    new Random(seed).nextBytes(out);
    return out;
  }

  static File writeApk(File target, byte[] libA, byte[] libB, byte[] dex, int extraPadA) throws IOException {
    try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
      zos.setLevel(Deflater.NO_COMPRESSION);
      addStored(zos, "lib/arm64-v8a/libcef.so", libA, extraPadA);
      addDeflated(zos, "classes.dex", dex);
      addStored(zos, "lib/arm64-v8a/libmihomo.so", libB, 12);
      addDeflated(zos, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    return target;
  }

  static void addStored(ZipOutputStream zos, String name, byte[] data, int extraLen) throws IOException {
    CRC32 crc = new CRC32();
    crc.update(data);
    ZipEntry entry = new ZipEntry(name);
    entry.setMethod(ZipEntry.STORED);
    entry.setSize(data.length);
    entry.setCompressedSize(data.length);
    entry.setCrc(crc.getValue());
    if (extraLen > 0) entry.setExtra(new byte[extraLen]);
    zos.putNextEntry(entry);
    zos.write(data);
    zos.closeEntry();
  }

  static void addDeflated(ZipOutputStream zos, String name, byte[] data) throws IOException {
    ZipEntry entry = new ZipEntry(name);
    entry.setMethod(ZipEntry.DEFLATED);
    zos.putNextEntry(entry);
    zos.write(data);
    zos.closeEntry();
  }

  static final class Server implements HttpHandler {
    final byte[] payload;
    volatile String mode = "range"; // range | weak | no-range
    final AtomicLong served = new AtomicLong();
    final AtomicInteger redirects = new AtomicInteger();

    Server(byte[] payload) { this.payload = payload; }

    void reset() { served.set(0); redirects.set(0); }

    @Override
    public void handle(HttpExchange x) throws IOException {
      if ("/origin".equals(x.getRequestURI().getPath())) {
        redirects.incrementAndGet();
        x.getResponseHeaders().add("Location", CDN);
        x.sendResponseHeaders(302, -1);
        x.close();
        return;
      }
      String range = x.getRequestHeaders().getFirst("Range");
      x.getResponseHeaders().add("ETag", "weak".equals(mode) ? "W/\"zip-reuse-99\"" : "\"zip-reuse-99\"");
      boolean useRange = !"no-range".equals(mode) && range != null && range.startsWith("bytes=");
      int start = 0, end = payload.length - 1;
      if (useRange) {
        String[] parts = range.substring(6).split("-", -1);
        start = Integer.parseInt(parts[0]);
        if (!parts[1].isEmpty()) end = Integer.parseInt(parts[1]);
        x.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
      }
      int len = end - start + 1;
      x.sendResponseHeaders(useRange ? 206 : 200, len);
      try (OutputStream out = x.getResponseBody()) {
        for (int at = start; at <= end; ) {
          int chunk = Math.min(32768, end - at + 1);
          out.write(payload, at, chunk);
          served.addAndGet(chunk);
          at += chunk;
        }
      } catch (IOException ignored) {
      } finally {
        x.close();
      }
    }
  }

  static AppUpdateTransfer.ConnectionFactory factory(int port) {
    return target -> {
      String path = target.startsWith("https://github.com/") ? "/origin" : "/cdn";
      HttpURLConnection local = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
      return new HttpURLConnection(new URL(target)) {
        public void connect() throws IOException { local.connect(); }
        public void disconnect() { local.disconnect(); }
        public boolean usingProxy() { return false; }
        public void setInstanceFollowRedirects(boolean f) { local.setInstanceFollowRedirects(f); }
        public void setUseCaches(boolean u) { local.setUseCaches(u); }
        public void setRequestProperty(String k, String v) { local.setRequestProperty(k, v); }
        public void setConnectTimeout(int v) { local.setConnectTimeout(v); }
        public void setReadTimeout(int v) { local.setReadTimeout(v); }
        public int getResponseCode() throws IOException { return local.getResponseCode(); }
        public String getHeaderField(String name) { return local.getHeaderField(name); }
        public long getContentLengthLong() { return local.getContentLengthLong(); }
        public InputStream getInputStream() throws IOException { return local.getInputStream(); }
      };
    };
  }

  public static void main(String[] args) throws Exception {
    Path root = Files.createTempDirectory("update-zip-reuse-");
    byte[] libA = randomBytes(11, 5 * 1024 * 1024 + 77);
    byte[] libB = randomBytes(22, 2 * 1024 * 1024 + 33);
    byte[] oldDex = randomBytes(33, 1800 * 1024);
    byte[] newDex = randomBytes(44, 1900 * 1024);
    File oldApk = writeApk(root.resolve("old.apk").toFile(), libA, libB, oldDex, 16);
    // Use large zipalign-style LFH extra padding (> 256 bytes) on libA to cover separate head-fingerprint fetch.
    File newApk = writeApk(root.resolve("new.apk").toFile(), libA, libB, newDex, 4096);
    byte[] expectedBytes = Files.readAllBytes(newApk.toPath());
    String expectedSha = AppUpdatePolicy.hash(expectedBytes);
    AppUpdateTransfer.Request req = new AppUpdateTransfer.Request(99, expectedSha, expectedBytes.length, ORIGIN);

    Server handler = new Server(expectedBytes);
    HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    ExecutorService pool = Executors.newCachedThreadPool();
    http.setExecutor(pool);
    http.createContext("/origin", handler);
    http.createContext("/cdn", handler);
    http.start();
    int port = http.getAddress().getPort();

    try {
      // 1. Smart reuse across different LFH extra padding
      handler.mode = "range";
      handler.reset();
      File d1 = Files.createDirectory(root.resolve("reuse")).toFile();
      AppUpdateTransfer t1 = new AppUpdateTransfer(d1, req, factory(port), null, oldApk);
      t1.run(() -> false);
      check(t1.reuse && t1.reusedBytes() >= 6L * 1024 * 1024, "Reuses unchanged large ZIP entries despite different zipalign extra padding");
      check(handler.served.get() < expectedBytes.length / 2, "Network traffic drops below half the full APK size");
      check(handler.redirects.get() == 1, "Resolves official redirect once across probes and range fetches");
      check(Arrays.equals(expectedBytes, Files.readAllBytes(t1.partial().toPath())), "Reconstructed APK is byte-for-byte identical");

      // 2. Pause & resume across transfer recreation
      handler.mode = "range";
      handler.reset();
      File d2 = Files.createDirectory(root.resolve("resume")).toFile();
      AtomicBoolean stop = new AtomicBoolean();
      AppUpdateTransfer t2a = new AppUpdateTransfer(d2, req, factory(port), (have, total, speed) -> {
        if (handler.served.get() >= 1024 * 1024) stop.set(true);
      }, oldApk);
      boolean stopped = false;
      try { t2a.run(stop::get); } catch (AppUpdateTransfer.Stopped expected) { stopped = true; }
      check(stopped && t2a.reuse, "Pausing during reuse missing-range transfer raises Stopped");
      long savedReceived = t2a.received(), savedReused = t2a.reusedBytes();
      AppUpdateTransfer t2b = new AppUpdateTransfer(d2, req, factory(port), null, oldApk);
      check(t2b.reuse && t2b.received() == savedReceived && t2b.reusedBytes() == savedReused, "Recreated transfer restores durable reuse progress");
      t2b.run(() -> false);
      check(Arrays.equals(expectedBytes, Files.readAllBytes(t2b.partial().toPath())), "Resumed reuse transfer reconstructs exact APK");
      check(handler.served.get() < expectedBytes.length / 2, "Pause and resume does not re-download reused entries");

      // 3. Corrupted local APK mid-entry flip -> automatic self-healing fallback
      File badOld = root.resolve("bad-old.apk").toFile();
      Files.copy(oldApk.toPath(), badOld.toPath());
      AppUpdateTransfer.ZipReuse.Entry entry = AppUpdateTransfer.ZipReuse.scanLocal(badOld).get("lib/arm64-v8a/libcef.so");
      check(entry != null, "Local ZIP scanner locates libcef.so");
      try (RandomAccessFile raf = new RandomAccessFile(badOld, "rw")) {
        long mid = entry.dataOffset + entry.compSize / 2;
        raf.seek(mid);
        int b = raf.read();
        raf.seek(mid);
        raf.write(b ^ 0x5A);
      }
      handler.mode = "range";
      handler.reset();
      File d3 = Files.createDirectory(root.resolve("corrupt")).toFile();
      AppUpdateTransfer t3 = new AppUpdateTransfer(d3, req, factory(port), null, badOld);
      t3.run(() -> false);
      check(!t3.reuse && t3.parallel, "Corrupted local reuse triggers automatic full-download self-healing");
      check(Arrays.equals(expectedBytes, Files.readAllBytes(t3.partial().toPath())), "Self-healed download reconstructs exact APK");

      // 4. Weak ETag fallback
      handler.mode = "weak";
      handler.reset();
      File d4 = Files.createDirectory(root.resolve("weak")).toFile();
      AppUpdateTransfer t4 = new AppUpdateTransfer(d4, req, factory(port), null, oldApk);
      t4.run(() -> false);
      check(!t4.reuse && !t4.parallel && Arrays.equals(expectedBytes, Files.readAllBytes(t4.partial().toPath())), "Weak ETag falls back cleanly to sequential transfer");

      // 5. Server ignoring Range (200 OK) fallback
      handler.mode = "no-range";
      handler.reset();
      File d5 = Files.createDirectory(root.resolve("no-range")).toFile();
      AppUpdateTransfer t5 = new AppUpdateTransfer(d5, req, factory(port), null, oldApk);
      t5.run(() -> false);
      check(!t5.reuse && !t5.parallel && Arrays.equals(expectedBytes, Files.readAllBytes(t5.partial().toPath())), "Non-Range 200 server falls back cleanly to sequential transfer");

      System.out.println("{\"passed\":" + passed + ",\"actualHttp\":true,\"zipReuse\":true}");
    } finally {
      http.stop(0);
      pool.shutdownNow();
      try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
        paths.sorted(Comparator.reverseOrder()).forEach(p -> { try { Files.deleteIfExists(p); } catch (IOException ignored) {} });
      }
    }
  }
}
