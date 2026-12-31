package local.pocketchat;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Deterministic ordering of the durable grant, cancellation, and file ownership boundaries. */
public final class Stage1PeerTest {
  private static final String NODE = "a".repeat(64);
  private static final String OTHER = "b".repeat(64);

  private static void check(boolean ok, String message) {
    if (!ok) throw new AssertionError(message);
  }

  private static void reject(PeerAccess.Write action) throws IOException {
    try { action.run(); }
    catch (IOException expected) { return; }
    throw new AssertionError("obsolete operation accepted");
  }

  public static void main(String[] args) throws Exception {
    if (args.length == 1 && "--hex-benchmark".equals(args[0])) {
      benchmark();
      return;
    }
    revokeDuringCommit();
    waitingPull();
    partsAndOwnership();
    System.out.println("Stage1PeerTest PASS (P1-08 / W6-03)");
  }

  // Optional host measurement, deliberately excluded from correctness assertions.
  private static volatile String sink;
  private static String oldHex(byte[] hash) {
    var sb = new StringBuilder(hash.length * 2);
    for (byte b : hash) sb.append(String.format(Locale.ROOT, "%02x", b));
    return sb.toString();
  }

  private static void benchmark() {
    var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    byte[] hash = new byte[32];
    new Random(123).nextBytes(hash);
    check(oldHex(hash).equals(Sha256.hex(hash)), "hex mismatch");
    long[][] allocated = new long[2][5], ns = new long[2][5];
    for (int round = -1; round < 5; round++) {
      int count = round < 0 ? 10000 : 50000;
      for (int impl = 0; impl < 2; impl++) {
        long bytes = bean.getCurrentThreadAllocatedBytes(), start = System.nanoTime();
        for (int i = 0; i < count; i++) {
          hash[0] = (byte) i;
          sink = impl == 0 ? oldHex(hash) : Sha256.hex(hash);
        }
        if (round >= 0) {
          ns[impl][round] = (System.nanoTime() - start) / count;
          allocated[impl][round] = (bean.getCurrentThreadAllocatedBytes() - bytes) / count;
        }
      }
    }
    for (int impl = 0; impl < 2; impl++) {
      Arrays.sort(allocated[impl]);
      Arrays.sort(ns[impl]);
      System.out.printf(Locale.ROOT, "%s median %d B/op %d ns/op%n",
          impl == 0 ? "String.format" : "Sha256.hex", allocated[impl][2], ns[impl][2]);
    }
  }

  private static void revokeDuringCommit() throws Exception {
    var pairings = new PeerAccess.Pairings();
    var markerFile = Files.createTempFile("peer-revoke-", ".flag");
    PeerAccess.Marker marker = blocked -> Files.writeString(markerFile, blocked ? "disabled" : "allowed");
    var record = new AtomicReference<>("old");
    var enabling = new CountDownLatch(1);
    var resume = new CountDownLatch(1);
    var worker = Executors.newSingleThreadExecutor();
    long queued = PeerAccess.checkpoint();
    long before = PeerAccess.epoch(NODE);
    try {
      var paired = worker.submit(() -> {
        reject(() -> pairings.replace(NODE, before, blocked -> {
          if (!blocked) {
            enabling.countDown();
            try { check(resume.await(5, TimeUnit.SECONDS), "release pairing"); }
            catch (InterruptedException interrupted) { throw new AssertionError(interrupted); }
          }
          marker.set(blocked);
        }, () -> {
          check(Files.readString(markerFile).equals("disabled"), "missing initial tombstone");
          record.set("replacement");
        }, () -> {}));
        return true;
      });
      check(enabling.await(5, TimeUnit.SECONDS), "reached final enable");
      long revoked = PeerAccess.revoke(NODE);
      resume.countDown();
      check(paired.get(5, TimeUnit.SECONDS), "stale pairing returned");
      check(PeerAccess.epoch(NODE) == revoked && !PeerAccess.valid(NODE, revoked), "revocation lost");
      reject(() -> PeerAccess.epochAt(NODE, queued));
      check(PeerAccess.epochAt(OTHER, queued) == 0, "unrelated peer changed");
      reject(() -> pairings.replace(NODE, before, marker, () -> record.set("stale"), () -> {}));
      check(Files.readString(markerFile).equals("disabled"), "restarting would restore the old peer");
      marker.set(false); // Also exercise deletion of a previously active peer.
      reject(() -> pairings.remove(NODE, revoked, marker, () -> {
        check(Files.readString(markerFile).equals("disabled"), "tombstone must precede secret removal");
        throw new IOException("simulated storage outage");
      }));
      check(Files.readString(markerFile).equals("disabled") && record.get() != null, "failed deletion on disk");
      reject(() -> pairings.replace(NODE, revoked, blocked -> { throw new IOException("failed pre-write"); },
          () -> record.set("uncommitted"), () -> {}));
      check(PeerAccess.epoch(NODE) == revoked, "a failed pre-write superseded the retry");
      pairings.remove(NODE, revoked, marker, () -> record.set(null));
      check(record.get() == null && Files.readString(markerFile).equals("disabled"), "retry deletion");
      long current = pairings.replace(NODE, revoked, marker, () -> record.set("fresh"), () -> {});
      pairings.remove(NODE, revoked, marker, () -> record.set(null));
      check("fresh".equals(record.get()) && Files.readString(markerFile).equals("allowed") && PeerAccess.valid(NODE, current),
          "stale retry must not delete an explicit new pairing");
      long removed = PeerAccess.revoke(NODE);
      pairings.remove(NODE, removed, blocked -> { throw new IOException("preferences unavailable"); },
          () -> record.set(null));
      check(record.get() == null, "preferences failure skipped independent credential deletion");
      pairings.replace(NODE, removed, marker, () -> record.set("next"), () -> {});
    } finally {
      resume.countDown();
      worker.shutdownNow();
      Files.deleteIfExists(markerFile);
    }
  }

  private static void waitingPull() throws Exception {
    long epoch = PeerAccess.epoch(NODE);
    var pending = new CompletableFuture<Void>();
    var old = PeerAccess.receive(NODE, epoch, "task", () -> pending.cancel(false));
    reject(() -> PeerAccess.receive(NODE, epoch, "task", () -> {}));
    long revoked = PeerAccess.revoke(NODE);
    check(pending.isCancelled(), "network wait survived unpair");
    reject(() -> PeerAccess.receive(NODE, epoch, "task", () -> {}));
    long current = new PeerAccess.Pairings().replace(NODE, revoked, b -> {}, () -> {}, () -> {});
    try (var fresh = PeerAccess.receive(NODE, current, "task", () -> {})) {
      old.close();
      reject(() -> PeerAccess.receive(NODE, current, "task", () -> {}));
      reject(() -> PeerAccess.require(NODE, epoch));
    }
    try (var completed = PeerAccess.receive(NODE, current, "task", () -> {})) {
      check(PeerAccess.valid(NODE, current), "completion leaked registration");
    }
  }

  private static void partsAndOwnership() throws Exception {
    var identities = new String[] {null, "slot1/g3", "slot2/g2", null, null, null, null, null};
    PeerDownloads.Reader<String> reader = slot -> {
      if (identities[slot] == null) throw new IOException("unavailable");
      return identities[slot];
    };
    String owner = PeerDownloads.owner(0, identities.length, reader);
    check(owner.equals("slot1/g3"), "deleted slot 0 must not prevent publication");
    check(PeerDownloads.owner(2, identities.length, reader).equals("slot2/g2"), "selected default");
    identities[1] = "slot1/g4";
    check(!owner.equals(reader.identity(1)), "owner must stay pinned through slot reuse");
    reject(() -> PeerDownloads.owner(0, 1, reader));
    File dir = Files.createTempDirectory("peer-download-").toFile();
    long epoch = PeerAccess.epoch(NODE);
    try {
      long now = System.currentTimeMillis();
      try (var p = new PeerDownloads(dir, NODE, epoch, "ticket")) {
        Files.writeString(p.part.toPath(), "data");
        Files.writeString(p.meta.toPath(), "metadata");
        reject(() -> new PeerDownloads(dir, NODE, epoch, "ticket"));
        reject(() -> PeerAccess.claim(NODE, "ticket"));
        PeerDownloads.prune(dir, null, 0, now + 2 * BlobTicketRegistry.DEFAULT_TTL_MS);
        check(p.part.exists() && p.meta.exists(), "sweep removed active transfer");
      }
      try (var p = new PeerDownloads(dir, NODE, epoch, "ticket")) {
        check(p.part.exists(), "transient outage lost resume");
        p.rejected("stream_error");
        check(p.part.exists() && p.meta.exists(), "temporary error cleared resume");
        p.rejected(BlobTicketRegistry.ERR_EXPIRED);
        check(!p.part.exists() && !p.meta.exists(), "expired ticket retained data");
        Files.writeString(p.meta.toPath(), "orphan");
      }
      PeerDownloads.prune(dir, null, 0, now + 2 * BlobTicketRegistry.DEFAULT_TTL_MS);
      check(dir.list().length == 0, "orphan sweep");
      try (var p = new PeerDownloads(dir, NODE, epoch, "stopped")) {
        Files.writeString(p.part.toPath(), "abandoned");
      }
      try (var p = new PeerDownloads(dir, NODE, epoch, "interrupted")) {
        Files.writeString(p.part.toPath(), "private");
        long revoked = PeerAccess.revoke(NODE);
        PeerDownloads.prune(dir, NODE, revoked, now);
        check(p.part.exists() && dir.list().length == 1, "revocation sweep touched active owner");
      }
      check(dir.list().length == 0, "revoked partial transfer");
    } finally {
      for (File file : dir.listFiles()) Files.delete(file.toPath());
      Files.delete(dir.toPath());
    }
  }
}
