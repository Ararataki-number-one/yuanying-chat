package local.pocketchat;

final class HotPathPolicy {
  private HotPathPolicy() {}
  static final int IMAGE_BYTES = 4 * 1024 * 1024;
  static final int COOKIE_BATCH = 32;

  static long window(long millis, int period) { return Math.floorDiv(millis, period * 1000L); }
  static int remaining(long millis, int period) {
    return period - (int) Math.floorMod(Math.floorDiv(millis, 1000L), (long) period);
  }

  static int sample(int width, int height) {
    if (width <= 0 || height <= 0) return 0;
    int factor = 1;
    while (true) {
      long w = (width + (long)factor - 1) / factor, h = (height + (long)factor - 1) / factor;
      if (Math.max(w,h) <= 512 && w*h <= 65536 && Math.min(w,h) < 176) return factor;
      factor *= 2;
    }
  }

  // The UI sees only a published value; duplicate background readers join one load.
  static final class Cache<T> {
    private static final class Snapshot<V> {
      final long revision;
      final V value;
      Snapshot(long revision, V value) { this.revision=revision; this.value=value; }
    }
    private volatile Snapshot<T> published;
    synchronized T load(Thread main, long epoch, java.util.function.Supplier<T> reader) {
      requireWorker(main);
      if (published == null || published.revision != epoch) published = new Snapshot<>(epoch,reader.get());
      return published.value;
    }
    T peek(long epoch, T empty) {
      Snapshot<T> snapshot = published;
      return snapshot != null && snapshot.revision == epoch ? snapshot.value : empty;
    }
  }

  static void requireWorker(Thread main) {
    if (Thread.currentThread() == main) throw new IllegalStateException("Storage on UI thread");
  }
}
