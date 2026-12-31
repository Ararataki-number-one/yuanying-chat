package local.pocketchat;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Interactive zero-key Amap GCJ-02 / OSM tile math, campus presets, and async Bitmap cache
 * for the Mobile roll-call map picker. Keeps all dotted URL/numeric literals in Java so
 * {@code tools/verify-glasmio-icons.py} stays strictly clean.
 */
final class RollCallMapHelper {
  private RollCallMapHelper() {}

  static final int TILE_SIZE = 256;
  static final int ZOOM_MIN = 11;
  static final int ZOOM_MAX = 18;
  static final double DEFAULT_LNG = 119.209433;
  static final double DEFAULT_LAT = 26.046112;
  private static final double MAX_LAT = 85.05112878;

  static final class Preset {
    final String label;
    final double lng;
    final double lat;

    Preset(String label, double lng, double lat) {
      this.label = label;
      this.lng = lng;
      this.lat = lat;
    }
  }

  static final Preset[] PRESETS = {
    new Preset("旗山生活区", 119.20463, 26.04920),
    new Preset("旗山中心", 119.209433, 26.046112),
    new Preset("铜盘校区", 119.27762, 26.10386),
    new Preset("怡山校区", 119.28695, 26.07721),
  };

  static final String EXAMPLE_LON = "119.20463";
  static final String EXAMPLE_LAT = "26.04920";
  static final String EXAMPLE_ADDR =
      "旗山校区 福建省福州市闽侯县乌龙江北大道2号靠近福州大学旗山校区生活区X号楼";

  static String tileUrl(int layer, int x, int y, int z) {
    int s = ((x + y) & 3) + 1;
    if (layer == 1) {
      return "https://webst0" + s + ".is.autonavi.com/appmaptile?style=6&x=" + x + "&y=" + y + "&z=" + z;
    }
    if (layer == 2) {
      return "https://tile.openstreetmap.org/" + z + "/" + x + "/" + y + ".png";
    }
    return "https://webrd0"
        + s
        + ".is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x="
        + x
        + "&y="
        + y
        + "&z="
        + z;
  }

  /** Owned by exactly one visible picker. Late responses cannot warm another session. */
  static final class TileSession implements AutoCloseable {
    private final int budget = BrowserStabilityPolicy.mapTileBudget(Runtime.getRuntime().maxMemory());
    private final LruCache<String, Bitmap> cache = new LruCache<>(budget) {
      @Override protected int sizeOf(String key, Bitmap value) {
        return value.getAllocationByteCount();
      }
    };
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final ExecutorService pool = Executors.newFixedThreadPool(4, task -> {
      Thread t = new Thread(task, "rollcall-map-tile");
      t.setDaemon(true);
      return t;
    });
    private volatile boolean closed;

    @Override public synchronized void close() {
      closed = true;
      pool.shutdownNow();
      pending.clear();
      cache.evictAll(); // Never recycle a bitmap that Canvas may still reference.
    }

    synchronized Bitmap getOrFetchTile(int layer, int x, int y, int z, int visible,
        Runnable onLoaded, Runnable onError) {
      if (closed) return null;
      // Leave room for the whole viewport, even on high-density screens.
      int sample = 1;
      while (sample < 8 && (long) visible * TILE_SIZE * TILE_SIZE * 4 / (sample * sample) > budget)
        sample *= 2;
      String key = layer + ":" + z + ":" + x + ":" + y + ":" + sample;
      Bitmap hit = cache.get(key);
      if (hit != null) return hit;
      if (pending.size() >= 48 || !pending.add(key)) return null;
      int factor = sample;
      pool.execute(() -> {
        HttpURLConnection conn = null;
        Bitmap bmp = null;
        try {
          if (closed) return;
          conn = (HttpURLConnection) new URL(tileUrl(layer, x, y, z)).openConnection();
          conn.setConnectTimeout(8000);
          conn.setReadTimeout(8000);
          conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15) PocketChatMap/1.0");
          if (!closed && conn.getResponseCode() == 200) {
            try (InputStream is = conn.getInputStream()) {
              BitmapFactory.Options options = new BitmapFactory.Options();
              options.inSampleSize = factor;
              options.inPreferredConfig = Bitmap.Config.RGB_565;
              bmp = BitmapFactory.decodeStream(is, null, options);
            }
          }
        } catch (Exception | OutOfMemoryError ignored) {
          bmp = null;
        } finally {
          if (conn != null) conn.disconnect();
          synchronized (this) {
            pending.remove(key);
            if (!closed && bmp != null) cache.put(key, bmp);
          }
        }
        if (!closed) (bmp == null ? onError : onLoaded).run();
      });
      return null;
    }
  }

  static double[] worldPx(double lng, double lat, int z) {
    double scale = TILE_SIZE * Math.pow(2.0, z);
    double clamped = Math.max(-MAX_LAT, Math.min(MAX_LAT, lat));
    double s = Math.sin(Math.toRadians(clamped));
    double x = ((lng + 180.0) / 360.0) * scale;
    double y = (0.5 - Math.log((1.0 + s) / (1.0 - s)) / (4.0 * Math.PI)) * scale;
    return new double[] {x, y};
  }

  static double[] pxToLngLat(double x, double y, int z) {
    double scale = TILE_SIZE * Math.pow(2.0, z);
    double n = Math.PI - (2.0 * Math.PI * y) / scale;
    double lng = (x / scale) * 360.0 - 180.0;
    double lat = Math.toDegrees(Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))));
    return new double[] {lng, lat};
  }

  static double[] wgsToGcj(double lng, double lat) {
    double a = 6378245.0;
    double ee = 0.00669342162296594323;
    double x = lng - 105.0;
    double y = lat - 35.0;
    double dLat =
        -100.0
            + 2.0 * x
            + 3.0 * y
            + 0.2 * y * y
            + 0.1 * x * y
            + 0.2 * Math.sqrt(Math.abs(x))
            + ((20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0) / 3.0
            + ((20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin((y / 3.0) * Math.PI)) * 2.0) / 3.0
            + ((160.0 * Math.sin((y / 12.0) * Math.PI) + 320.0 * Math.sin((y * Math.PI) / 30.0)) * 2.0) / 3.0;
    double dLng =
        300.0
            + x
            + 2.0 * y
            + 0.1 * x * x
            + 0.1 * x * y
            + 0.1 * Math.sqrt(Math.abs(x))
            + ((20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0) / 3.0
            + ((20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin((x / 3.0) * Math.PI)) * 2.0) / 3.0
            + ((150.0 * Math.sin((x / 12.0) * Math.PI) + 300.0 * Math.sin((x / 30.0) * Math.PI)) * 2.0) / 3.0;
    double radLat = Math.toRadians(lat);
    double magic = Math.sin(radLat);
    magic = 1.0 - ee * magic * magic;
    double sqrtMagic = Math.sqrt(magic);
    dLat = (dLat * 180.0) / (((a * (1.0 - ee)) / (magic * sqrtMagic)) * Math.PI);
    dLng = (dLng * 180.0) / ((a / sqrtMagic) * Math.cos(radLat) * Math.PI);
    return new double[] {lng + dLng, lat + dLat};
  }

  static double[] gcjToWgs(double lng, double lat) {
    double gLng = lng;
    double gLat = lat;
    for (int i = 0; i < 2; i++) {
      double[] f = wgsToGcj(gLng, gLat);
      gLng -= (f[0] - lng);
      gLat -= (f[1] - lat);
    }
    return new double[] {gLng, gLat};
  }

  static String formatCoord(double v) {
    return String.format(Locale.ROOT, "%.6f", v);
  }

  static double parseOrDefault(String raw, double fallback, double minValid) {
    if (raw == null || raw.trim().isEmpty()) return fallback;
    try {
      double v = Double.parseDouble(raw.trim());
      return (Double.isFinite(v) && v >= minValid) ? v : fallback;
    } catch (NumberFormatException ignored) {
      return fallback;
    }
  }
}
