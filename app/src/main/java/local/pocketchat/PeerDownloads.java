package local.pocketchat;

import java.io.File;
import java.io.IOException;

/** Owns one resumable pull until publication has either completed or rolled back. */
final class PeerDownloads implements AutoCloseable {
  interface Reader<T> { T identity(int slot) throws IOException; }

  static <T> T owner(int preferred, int count, Reader<T> catalog) throws IOException {
    // The selected default can be stale, reset, or deleted. Pin the entire identity once.
    if (preferred >= 0 && preferred < count) {
      try { return catalog.identity(preferred); } catch (IOException unavailable) {}
    }
    for (int slot = 0; slot < count; slot++) {
      if (slot == preferred) continue;
      try { return catalog.identity(slot); } catch (IOException unavailable) {}
    }
    throw new IOException("暂无可用环境，无法拉回文件");
  }

  final File part, meta;
  private final String node;
  private final long epoch;
  private final PeerAccess.Lease lease;

  PeerDownloads(File dir, String node, long epoch, String ticket) throws IOException {
    PeerAccess.require(node, epoch);
    this.node = node;
    this.epoch = epoch;
    String digest = Sha256.hash(ticket);
    String name = node + "-" + digest;
    part = new File(dir, name + ".part");
    meta = new File(dir, name + ".meta");
    lease = PeerAccess.claimDigest(node, digest);
  }

  void rejected(String code) {
    if (BlobTicketRegistry.ERR_EXPIRED.equals(code) || BlobTicketRegistry.ERR_NOT_FOUND.equals(code)
        || BlobTicketRegistry.ERR_FORBIDDEN.equals(code) || BlobTicketRegistry.ERR_INVALID_OFFSET.equals(code)) {
      discard();
    }
  }

  void discard() {
    part.delete();
    meta.delete();
  }

  @Override public void close() {
    synchronized (PeerAccess.class) {
      if (PeerAccess.valid(node, epoch)) {
        lease.close();
        return;
      }
    }
    try { discard(); } finally { lease.close(); }
  }

  /** On startup reap abandoned tickets. On unpair discard all inactive parts for that node.
   * Active owners discard their own files on revocation. */
  static void prune(File dir, String revoked, long expectedEpoch, long now) {
    File[] files = dir.listFiles();
    if (files == null) return;
    for (File file : files) {
      String name = file.getName();
      if (name.length() != 134 || name.charAt(64) != '-' ||
          !(name.endsWith(".part") || name.endsWith(".meta"))) continue;
      String node = name.substring(0, 64);
      if (revoked != null && !revoked.equals(node)) continue;
      long cutoff = now - BlobTicketRegistry.DEFAULT_TTL_MS;
      if (revoked == null && file.lastModified() > cutoff) continue;
      try (PeerAccess.Lease lease = PeerAccess.claimDigest(node, name.substring(65, 129))) {
        File part = new File(dir, name.substring(0, 129) + ".part");
        File meta = new File(dir, name.substring(0, 129) + ".meta");
        if (revoked == null ? Math.max(part.lastModified(), meta.lastModified()) <= cutoff
            : PeerAccess.epoch(revoked) == expectedEpoch) {
          part.delete();
          meta.delete();
        }
      } catch (IOException active) { /* Keep an owner's files intact. */ }
    }
  }
}
