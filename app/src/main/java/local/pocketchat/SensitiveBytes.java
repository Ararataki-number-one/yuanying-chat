package local.pocketchat;

import java.util.Arrays;

final class SensitiveBytes implements AutoCloseable {
  final byte[] bytes;
  SensitiveBytes(byte[] bytes) { this.bytes = bytes; }
  @Override public void close() { if (bytes != null) Arrays.fill(bytes, (byte) 0); }
}
