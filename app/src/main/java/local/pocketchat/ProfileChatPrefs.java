package local.pocketchat;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Xml;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReferenceArray;
import org.xmlpull.v1.XmlPullParser;

/**
 * Reads environment chat preferences freshly across processes.
 * Android caches SharedPreferences per process and ignores cross-process commits;
 * for slots 1..7 read from the main process, parsing env<slot>_chat.xml directly
 * guarantees immediate visibility of edits made in :profile<slot> without spawning processes.
 */
final class ProfileChatPrefs {
  private static final long STAT_TTL_MS = 500L;
  private static final AtomicReferenceArray<CachedXml> CACHE = new AtomicReferenceArray<>(Profiles.MAX);
  private static final class CachedXml {
    final String path;
    final long modified, length, checkedAt;
    final ProfileChatPrefs value;
    CachedXml(String path, long modified, long length, long checkedAt, ProfileChatPrefs value) {
      this.path = path; this.modified = modified; this.length = length; this.checkedAt = checkedAt; this.value = value;
    }
  }
  static void invalidate(int slot) {
    // Unique stamp prevents a reader still parsing the previous file from publishing after a reset.
    if (slot >= 0 && slot < CACHE.length()) CACHE.set(slot, new CachedXml("", -1, -1, -1, null));
  }
  final String networkMode;
  final String proxy;
  final String lastGoodEntry;
  final boolean requireExternalVpn;
  final boolean networkConfigured;
  final boolean hasProxy;
  final boolean hasNetworkMode;
  final String browserHomeUrl;
  final String browserStartScreen;
  private final Map<String, Object> raw;

  private ProfileChatPrefs(String networkMode, String proxy, String lastGoodEntry,
                           boolean requireExternalVpn, boolean networkConfigured,
                           boolean hasProxy, boolean hasNetworkMode,
                           String browserHomeUrl, String browserStartScreen,
                           Map<String, Object> raw) {
    this.networkMode = networkMode;
    this.proxy = proxy;
    this.lastGoodEntry = lastGoodEntry;
    this.requireExternalVpn = requireExternalVpn;
    this.networkConfigured = networkConfigured;
    this.hasProxy = hasProxy;
    this.hasNetworkMode = hasNetworkMode;
    this.browserHomeUrl = browserHomeUrl;
    this.browserStartScreen = browserStartScreen;
    this.raw = raw;
  }

  boolean flag(String key, boolean fallback) {
    Object value = raw.get(key);
    return value instanceof Boolean ? (Boolean) value : fallback;
  }

  float floatValue(String key, float fallback) {
    Object value = raw.get(key);
    if (value instanceof Float) return (Float) value;
    if (value instanceof Number) return ((Number) value).floatValue();
    return fallback;
  }

  static ProfileChatPrefs read(Context context, int slot) {
    Context profile = Profiles.context(context, slot);
    if (slot == Profiles.processSlot()) {
      return fromShared(profile.getSharedPreferences("chat", Context.MODE_PRIVATE));
    }
    try {
      File dir = new File(Profiles.global(context).getApplicationInfo().dataDir, "shared_prefs");
      File xml = new File(dir, (slot == 0 ? "chat" : "env" + slot + "_chat") + ".xml");
      String path = xml.getPath();
      long now = SystemClock.elapsedRealtime();
      CachedXml cached = CACHE.get(slot);
      if (cached != null && path.equals(cached.path) && now - cached.checkedAt < STAT_TTL_MS) {
        return cached.value;
      }
      if (xml.isFile()) {
        long mod = xml.lastModified(), len = xml.length();
        if (cached != null && path.equals(cached.path) && cached.modified == mod && cached.length == len) {
          CACHE.compareAndSet(slot, cached, new CachedXml(path, mod, len, now, cached.value));
          return cached.value;
        }
        Map<String, Object> parsed = parseXml(xml);
        if (parsed != null) {
          ProfileChatPrefs fresh = fromMap(parsed);
          CACHE.compareAndSet(slot, cached, new CachedXml(path, mod, len, now, fresh));
          return fresh;
        }
      }
    } catch (RuntimeException ignored) {}
    return fromShared(profile.getSharedPreferences("chat", Context.MODE_PRIVATE));
  }

  private static ProfileChatPrefs fromShared(SharedPreferences p) {
    Map<String, Object> snapshot = new HashMap<>();
    try {
      Map<String, ?> all = p.getAll();
      if (all != null) snapshot.putAll(all);
    } catch (RuntimeException ignored) {}
    return new ProfileChatPrefs(
        p.getString("networkMode", "external"),
        p.getString("proxy", "").trim(),
        p.getString("lastGoodEntry", ""),
        p.getBoolean("requireExternalVpn", true),
        p.getBoolean("networkConfigured", false),
        p.contains("proxy"),
        p.contains("networkMode"),
        p.getString(BrowserPreferences.KEY_HOME, BrowserPreferences.DEFAULT_URL),
        p.getString(EnvironmentEngine.KEY, null),
        snapshot);
  }

  private static ProfileChatPrefs fromMap(Map<String, Object> map) {
    String mode = map.get("networkMode") instanceof String ? (String) map.get("networkMode") : "external";
    String proxy = map.get("proxy") instanceof String ? ((String) map.get("proxy")).trim() : "";
    String lastGoodEntry = map.get("lastGoodEntry") instanceof String ? (String) map.get("lastGoodEntry") : "";
    boolean vpn = !(map.get("requireExternalVpn") instanceof Boolean) || (Boolean) map.get("requireExternalVpn");
    boolean configured = map.get("networkConfigured") instanceof Boolean && (Boolean) map.get("networkConfigured");
    String home = map.get(BrowserPreferences.KEY_HOME) instanceof String
        ? (String) map.get(BrowserPreferences.KEY_HOME) : BrowserPreferences.DEFAULT_URL;
    String engine = map.get(EnvironmentEngine.KEY) instanceof String
        ? (String) map.get(EnvironmentEngine.KEY) : null;
    return new ProfileChatPrefs(mode, proxy, lastGoodEntry, vpn, configured,
        map.containsKey("proxy"), map.containsKey("networkMode"), home, engine, map);
  }

  private static Map<String, Object> parseXml(File file) {
    Map<String, Object> out = new HashMap<>();
    try (InputStream in = new FileInputStream(file)) {
      XmlPullParser parser = Xml.newPullParser();
      parser.setInput(in, "UTF-8");
      int event = parser.getEventType();
      while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
          String tag = parser.getName();
          String name = parser.getAttributeValue(null, "name");
          if (name != null) {
            if ("boolean".equals(tag)) {
              out.put(name, Boolean.parseBoolean(parser.getAttributeValue(null, "value")));
            } else if ("string".equals(tag)) {
              out.put(name, parser.nextText());
            } else if ("int".equals(tag)) {
              try { out.put(name, Integer.parseInt(parser.getAttributeValue(null, "value"))); } catch (NumberFormatException ignored) {}
            } else if ("long".equals(tag)) {
              try { out.put(name, Long.parseLong(parser.getAttributeValue(null, "value"))); } catch (NumberFormatException ignored) {}
            } else if ("float".equals(tag)) {
              try { out.put(name, Float.parseFloat(parser.getAttributeValue(null, "value"))); } catch (NumberFormatException ignored) {}
            }
          }
        }
        event = parser.next();
      }
      return out;
    } catch (Exception ignored) {
      return null;
    }
  }
}
