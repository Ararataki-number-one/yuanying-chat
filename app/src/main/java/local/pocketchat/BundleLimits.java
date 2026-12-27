package local.pocketchat;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.*;

final class BundleLimits {
  enum Layer {
    RAW(32), GZIP(32), CIPHERTEXT(48);
    final int bytes;
    Layer(int mib) { bytes = mib * 1024 * 1024; }
    void check(long size) throws TooLarge {
      if (size < 0 || size > bytes) throw new TooLarge(this);
    }
  }

  static final class TooLarge extends IOException {
    final Layer layer;
    TooLarge(Layer layer) {
      super("size_limit_" + layer.name() + " (" + (layer.bytes >> 20) + " MiB)");
      this.layer = layer;
    }
  }

  // Bound each write before growing the backing buffer. Wipe even on gzip failure.
  static final class Buffer extends OutputStream {
    private final Layer layer;
    private byte[] data = new byte[8192];
    private int used;
    Buffer(Layer layer) { this.layer = layer; }
    private void grow(int count) throws IOException {
      layer.check((long) used + count);
      if (used + count > data.length) {
        byte[] old = data;
        data = Arrays.copyOf(old, Math.min(layer.bytes, Math.max(used + count, old.length * 2)));
        Arrays.fill(old, (byte) 0);
      }
    }
    public void write(int value) throws IOException { grow(1); data[used++] = (byte) value; }
    public void write(byte[] bytes, int off, int count) throws IOException {
      grow(count);
      System.arraycopy(bytes, off, data, used, count);
      used += count;
    }
    byte[] copy() { return Arrays.copyOf(data, used); }
    public void close() { Arrays.fill(data, (byte) 0); used = 0; }
  }

  static void checkRaw(String text) throws TooLarge {
    long size = 0;
    for (int i = 0; i < text.length();) {
      int ch = text.codePointAt(i);
      size += ch <= 127 ? 1 : ch <= 2047 ? 2 : ch <= 65535 ? 3 : 4;
      i += Character.charCount(ch);
    }
    Layer.RAW.check(size);
  }

  static byte[] compress(String json) throws IOException {
    try (Buffer bytes = new Buffer(Layer.GZIP);
         GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
      long size = 0;
      for (int pos = 0; pos < json.length();) {
        int end = Math.min(pos + 8192, json.length());
        if (end < json.length() && Character.isHighSurrogate(json.charAt(end - 1))) end--;
        byte[] chunk = json.substring(pos, end).getBytes(StandardCharsets.UTF_8);
        try {
          size += chunk.length;
          Layer.RAW.check(size);
          gzip.write(chunk);
        } finally { Arrays.fill(chunk, (byte) 0); }
        pos = end;
      }
      gzip.finish();
      return bytes.copy();
    }
  }

  static byte[] expand(byte[] compressed) throws IOException {
    if (compressed == null) throw new IOException("Missing gzip data");
    Layer.GZIP.check(compressed.length);
    try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(compressed));
         Buffer bytes = new Buffer(Layer.RAW)) {
      byte[] buf = new byte[8192];
      try {
        for (int n; (n = in.read(buf)) >= 0;) bytes.write(buf, 0, n);
        return bytes.copy();
      } finally { Arrays.fill(buf, (byte) 0); }
    }
  }
}
