package local.pocketchat;

import android.content.Context;
import android.os.Build;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * AndroidKeyStore {@link SecretStore}-backed identity & trusted peer persistence for LumaPocket Sync v2.0.
 * Zero raw Ed25519 key material is ever written in plaintext to disk.
 */
final class LumaLinkStore {
  private LumaLinkStore() {}

  private static final String IDENTITY_KEY = "lumalink-identity-secret";
  private static final String PEERS_KEY = "lumalink-trusted-peers";
  private static final String PREF_DEVICE_NAME = "lumalinkDeviceName";
  private static final Object LOCK = new Object();

  static final class TrustedPeer {
    final String nodeId;
    final String name;
    final String platform;
    final String relayUrl;
    final List<String> directAddrs;
    final long pairedAtMs;
    final long epoch;
    final long lastSeenMs;

    TrustedPeer(String nodeId, String name, String platform, String relayUrl,
        List<String> directAddrs, long pairedAtMs, long lastSeenMs) {
      this.nodeId = nodeId == null ? "" : nodeId.trim().toLowerCase(Locale.ROOT);
      this.name = (name == null || name.trim().isEmpty()) ? "LumaBrowse" : name.trim();
      this.platform = (platform == null || platform.trim().isEmpty()) ? "windows" : platform.trim();
      this.relayUrl = relayUrl == null ? "" : relayUrl.trim();
      this.directAddrs = directAddrs == null ? List.of() : List.copyOf(directAddrs);
      this.pairedAtMs = pairedAtMs;
      this.epoch = PeerAccess.epoch(this.nodeId);
      this.lastSeenMs = lastSeenMs;
    }

    JSONObject toJson() {
      JSONArray addrArr = new JSONArray();
      for (String a : directAddrs) addrArr.put(a);
      return J.obj(
          "nodeId", nodeId,
          "name", name,
          "platform", platform,
          "relayUrl", relayUrl,
          "directAddrs", addrArr,
          "pairedAtMs", pairedAtMs,
          "lastSeenMs", lastSeenMs);
    }

    static TrustedPeer fromJson(JSONObject obj) {
      if (obj == null) return null;
      String nodeId = obj.optString("nodeId", "").trim().toLowerCase(Locale.ROOT);
      if (!LumaLinkProtocol.isValidEndpointId(nodeId)) return null;
      JSONArray arr = obj.optJSONArray("directAddrs");
      List<String> addrs = new ArrayList<>();
      if (arr != null) {
        for (int i = 0; i < arr.length(); i++) {
          String s = arr.optString(i, "").trim();
          if (LumaLinkProtocol.isValidSocketAddr(s)) addrs.add(s);
        }
      }
      return new TrustedPeer(
          nodeId,
          obj.optString("name", "LumaBrowse"),
          obj.optString("platform", "windows"),
          obj.optString("relayUrl", ""),
          addrs,
          obj.optLong("pairedAtMs", 0L),
          obj.optLong("lastSeenMs", 0L));
    }
  }

  /** Loads the 32-byte Ed25519 secret key from SecretStore, generating one on first use. */
  static byte[] loadOrCreateSecretKey(Context context) throws IOException {
    synchronized (LOCK) {
      SecretStore store = new SecretStore(Profiles.global(context));
      try {
        byte[] existing = store.get(IDENTITY_KEY);
        if (existing != null && existing.length == 32) {
          return existing;
        }
        byte[] fresh = new byte[32];
        new SecureRandom().nextBytes(fresh);
        store.put(IDENTITY_KEY, fresh);
        return fresh;
      } catch (Exception e) {
        throw new IOException("无法读取或生成设备互联密钥", e);
      }
    }
  }

  static String deviceName(Context context) {
    String custom = AppSettings.str(AppSettings.all(Profiles.global(context)), PREF_DEVICE_NAME, "").trim();
    if (!custom.isEmpty()) return custom;
    String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
    String model = Build.MODEL == null ? "Android" : Build.MODEL.trim();
    if (!manufacturer.isEmpty() && !model.toLowerCase(Locale.ROOT).startsWith(manufacturer.toLowerCase(Locale.ROOT))) {
      return manufacturer + " " + model;
    }
    return model;
  }

  static void setDeviceName(Context context, String name) {
    String clean = name == null ? "" : name.trim();
    if (clean.length() > 36) clean = clean.substring(0, 36);
    AppSettings.put(Profiles.global(context), PREF_DEVICE_NAME, clean);
  }

  private static final PeerAccess.Pairings PAIRINGS = new PeerAccess.Pairings();
  private static final Map<String, Long> lastTouch = new java.util.concurrent.ConcurrentHashMap<>();

  private static void resetPeer(String node) {
    lastTouch.remove(node);
    LumaLinkNode.revokePeer(node);
    LinkStream.forget(node);
  }

  static long revokePending(String node) {
    long revoked = PeerAccess.revoke(node);
    resetPeer(node);
    return revoked;
  }

  private static android.content.SharedPreferences disabled(Context c) {
    return Profiles.global(c).getSharedPreferences("disabled-peers",0);
  }

  private static PeerAccess.Marker marker(Context app, String node) {
    return blocked -> {
      var editor = disabled(app).edit();
      if (blocked) editor.putBoolean(node, true);
      else editor.remove(node);
      if (!editor.commit()) throw new IOException("配对授权保存失败");
    };
  }

  static List<TrustedPeer> listTrustedPeers(Context context) {
    synchronized (LOCK) {
      List<TrustedPeer> current = new ArrayList<>(loadPeerMapLocked(Profiles.global(context)).values());
      current.removeIf(peer -> !PeerAccess.valid(peer.nodeId,peer.epoch)||disabled(context).getBoolean(peer.nodeId,false));
      return current;
    }
  }

  static boolean hasTrustedPeers(Context context) {
    return !listTrustedPeers(context).isEmpty();
  }

  static TrustedPeer findPeer(Context context, String nodeId) {
    if (nodeId == null) return null;
    synchronized (LOCK) {
      String key = nodeId.trim().toLowerCase(Locale.ROOT);
      long epoch = PeerAccess.epoch(key);
      if (!PeerAccess.valid(key,epoch) || disabled(context).getBoolean(key,false)) return null;
      TrustedPeer peer = loadPeerMapLocked(Profiles.global(context)).get(key);
      return PeerAccess.valid(key,epoch) ? peer : null;
    }
  }

  static boolean isTrusted(Context context, String nodeId) {
    return findPeer(context, nodeId) != null;
  }

  static long upsertTrustedPeer(Context context, TrustedPeer peer,long pairingEpoch) throws IOException {
    if (peer == null || !LumaLinkProtocol.isValidEndpointId(peer.nodeId)) {
      throw new IOException("无效的信任设备公钥");
    }
    Context global = Profiles.global(context);
    try {
      return PAIRINGS.replace(peer.nodeId, pairingEpoch, marker(global, peer.nodeId), () -> {
        synchronized (LOCK) {
          Map<String, TrustedPeer> map = readPeerMapLocked(global);
          map.put(peer.nodeId, peer);
          savePeerMapLocked(global, map);
        }
      }, () -> resetPeer(peer.nodeId));
    } finally { LinkSnapshots.peerChanged(); }
  }

  static boolean retryRemoval(Context context, String nodeId, long expected) {
    Context global = Profiles.global(context);
    try {
      PAIRINGS.remove(nodeId, expected, marker(global, nodeId), () -> {
        synchronized (LOCK) {
          Map<String, TrustedPeer> map = readPeerMapLocked(global);
          if (map.remove(nodeId) == null) throw new IOException("旧配对记录不可用");
          savePeerMapLocked(global, map);
        }
      });
      return true;
    } catch (IOException | RuntimeException failed) {
      return false;
    } finally { LinkSnapshots.peerChanged(); }
  }

  static boolean removeTrustedPeer(Context context, String nodeId) {
    if (nodeId == null) return false;
    String node = nodeId.trim().toLowerCase(Locale.ROOT);
    return retryRemoval(context, node, revokePending(node));
  }

  // Last-seen is advisory. Avoid decrypting and rewriting the peer list for each RPC.
  static void touchLastSeen(Context context, String nodeId, long epoch) {
    long now = android.os.SystemClock.elapsedRealtime();
    if (!PeerAccess.valid(nodeId, epoch) || now < lastTouch.getOrDefault(nodeId, -60000L) + 60000L) return;
    synchronized (LOCK) {
      if (!PeerAccess.valid(nodeId, epoch) || now < lastTouch.getOrDefault(nodeId, -60000L) + 60000L) return;
      Context global = Profiles.global(context);
      Map<String, TrustedPeer> map = loadPeerMapLocked(global);
      TrustedPeer cur = map.get(nodeId.trim().toLowerCase(Locale.ROOT));
      if (cur == null) return;
      map.put(cur.nodeId, new TrustedPeer(
          cur.nodeId, cur.name, cur.platform, cur.relayUrl, cur.directAddrs,
          cur.pairedAtMs, System.currentTimeMillis()));
      try {
        savePeerMapLocked(global, map);
        lastTouch.put(nodeId, now);
      } catch (IOException ignored) {}
    }
  }

  private static Map<String, TrustedPeer> loadPeerMapLocked(Context global) {
    try { return readPeerMapLocked(global); }
    catch (IOException unavailable) { return new LinkedHashMap<>(); }
  }

  private static Map<String, TrustedPeer> readPeerMapLocked(Context global) throws IOException {
    Map<String, TrustedPeer> map = new LinkedHashMap<>();
    byte[] raw = null;
    try {
      raw = new SecretStore(global).get(PEERS_KEY);
      if (raw == null || raw.length == 0) return map;
      JSONArray arr = new JSONArray(new String(raw, StandardCharsets.UTF_8));
      for (int i = 0; i < arr.length(); i++) {
        TrustedPeer p = TrustedPeer.fromJson(arr.optJSONObject(i));
        if (p != null) map.put(p.nodeId, p);
      }
    } catch (Exception failed) {
      throw new IOException("无法读取已配对设备列表", failed);
    } finally {
      if (raw != null) Arrays.fill(raw, (byte) 0);
    }
    return map;
  }

  private static void savePeerMapLocked(Context global, Map<String, TrustedPeer> map) throws IOException {
    JSONArray arr = new JSONArray();
    for (TrustedPeer p : map.values()) arr.put(p.toJson());
    byte[] raw = arr.toString().getBytes(StandardCharsets.UTF_8);
    try {
      new SecretStore(global).put(PEERS_KEY, raw);
    } catch (Exception e) {
      throw new IOException("无法保存已配对设备列表", e);
    } finally {
      Arrays.fill(raw, (byte) 0);
    }
  }
}
