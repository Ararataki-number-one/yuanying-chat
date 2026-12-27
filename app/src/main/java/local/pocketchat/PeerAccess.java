package local.pocketchat;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** A grant belongs to one pairing. Closing registrations never calls native code under the lock. */
final class PeerAccess {
  private static final Map<String,Long> epochs = new HashMap<>();
  private static final Set<String> blocked = new HashSet<>();
  private static final Map<String,Set<Runnable>> hooks = new HashMap<>();
  private static final Set<String> transfers = ConcurrentHashMap.newKeySet();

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
  static void revoke(String node) {
    Set<Runnable> closing;
    synchronized(PeerAccess.class) {
      epochs.put(node,epoch(node)+1);
      blocked.add(node);
      closing=hooks.remove(node);
      BlobTicketRegistry.shared().revokePeer(node);
    }
    if(closing!=null) for(Runnable stop:closing) try {stop.run();} catch(RuntimeException ignored){}
  }
  static synchronized void enable(String node) { blocked.remove(node); }

  static AutoCloseable claim(String node,String ticket) throws IOException {
    String key=node+"/"+ticket;
    if(!transfers.add(key))throw new IOException("该文件正在拉回");
    return () -> transfers.remove(key);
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
