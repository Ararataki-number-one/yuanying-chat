package local.pocketchat;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** A grant belongs to one pairing. Closing registrations never calls native code under the lock. */
final class PeerAccess {
  private static final Map<String,Long> epochs = new HashMap<>();
  private static long revision;
  private static final Set<String> blocked = new HashSet<>();
  private static final Map<String,Set<Runnable>> hooks = new HashMap<>();
  private static final Map<String,Object> transfers = new ConcurrentHashMap<>();
  private static final Map<String,Runnable> receiving = new HashMap<>();

  // A queued operation may not know its target node until its IO worker runs.
  static synchronized long checkpoint() { return revision; }
  static synchronized long epochAt(String node, long queued) throws IOException {
    long current = epoch(node);
    if (current > queued) throw new IOException("目标设备配对已改变，请重新选择");
    return current;
  }
  static synchronized long epoch(String node) { return epochs.getOrDefault(node,0L); }
  static synchronized boolean valid(String node,long epoch) {
    return node!=null && !node.isEmpty() && !blocked.contains(node) && epoch(node)==epoch;
  }
  static void require(String node,long epoch) throws IOException {
    if (!valid(node,epoch)) throw new IOException("目标设备配对已改变，请重新选择");
  }
  static synchronized AutoCloseable watch(String node,long epoch,Runnable stop) throws IOException {
    require(node,epoch);
    hooks.computeIfAbsent(node,k->new HashSet<>()).add(stop);
    return () -> {
      synchronized(PeerAccess.class) {
        Set<Runnable> set=hooks.get(node);
        if(set!=null && set.remove(stop) && set.isEmpty()) hooks.remove(node);
      }
    };
  }
  /** Register before starting a lazy job, including time spent waiting for connectivity. */
  static synchronized AutoCloseable receive(String node, long epoch, String task, Runnable cancel) throws IOException {
    require(node, epoch);
    String key = node + "/" + task;
    if (receiving.containsKey(key)) throw new IOException("已在拉回该任务");
    Runnable stop = new Runnable() {
      @Override public void run() {
        synchronized (PeerAccess.class) { receiving.remove(key, this); }
        cancel.run();
      }
    };
    AutoCloseable lease = watch(node, epoch, stop);
    receiving.put(key, stop);
    return () -> {
      synchronized (PeerAccess.class) {
        receiving.remove(key, stop);
        lease.close();
      }
    };
  }

  static long revoke(String node) {
    return invalidate(node, -1);
  }

  private static long invalidate(String node, long expected) {
    Set<Runnable> closing;
    long next;
    synchronized(PeerAccess.class) {
      if (expected >= 0 && epoch(node) != expected) return -1;
      epochs.put(node, next = ++revision);
      blocked.add(node);
      closing=hooks.remove(node);
      BlobTicketRegistry.shared().revokePeer(node);
    }
    if(closing!=null) for(Runnable stop:closing) try {stop.run();} catch(RuntimeException ignored){}
    return next;
  }

  interface Write { void run() throws IOException; }
  interface Marker { void set(boolean disabled) throws IOException; }

  /** One writer for the encrypted peer list and its durable tombstones. Revocation can
   * interrupt a write immediately, without waiting for disk or holding the grant lock. */
  static final class Pairings {
    synchronized long replace(String node, long expected, Marker marker, Write save, Runnable reset) throws IOException {
      // A failed pre-write may not supersede a pending removal or its retry.
      if (expected < 0 || epoch(node) != expected) throw new IOException("配对已取消");
      marker.set(true);
      long next = invalidate(node, expected);
      if (next < 0) throw new IOException("配对已取消");
      reset.run();
      save.run();
      if (epoch(node) != next) throw new IOException("配对已取消");
      boolean enabled = false;
      try {
        marker.set(false);
        synchronized (PeerAccess.class) {
          if (epoch(node) != next) throw new IOException("配对已取消");
          blocked.remove(node);
          enabled = true;
          return next;
        }
      } finally {
        if (!enabled) marker.set(true);
      }
    }

    synchronized void remove(String node, long expected, Marker marker, Write delete) throws IOException {
      synchronized (PeerAccess.class) {
        if (epoch(node) != expected || !blocked.contains(node)) return;
      }
      // A preferences failure must not skip removal from the independent sealed store.
      // Only report success if the old credential was actually deleted.
      try {
        marker.set(true);
      } catch (IOException | RuntimeException markerError) {
        try { delete.run(); }
        catch (IOException | RuntimeException deleteError) {
          markerError.addSuppressed(deleteError);
          throw markerError;
        }
        return;
      }
      delete.run();
    }
  }

  interface Lease extends AutoCloseable { @Override void close(); }

  static Lease claim(String node, String ticket) throws IOException {
    return claimDigest(node, Sha256.hash(ticket));
  }

  static Lease claimDigest(String node, String digest) throws IOException {
    String key = node + "/" + digest;
    Object token = new Object();
    if (transfers.putIfAbsent(key, token) != null) throw new IOException("该文件正在拉回");
    return () -> transfers.remove(key, token);
  }

  static void verify(long expected,long copied,String sha,byte[] digest) throws IOException {
    if(expected!=copied || sha==null || sha.length()!=64 || digest.length!=32)
      throw new IOException("文件长度或摘要无效");
    for(int i=0;i<32;i++){
      int high=Character.digit(sha.charAt(i*2),16), low=Character.digit(sha.charAt(i*2+1),16);
      if(high<0||low<0||(high*16+low)!=(digest[i]&255))throw new IOException("发布文件摘要不一致");
    }
  }
}
