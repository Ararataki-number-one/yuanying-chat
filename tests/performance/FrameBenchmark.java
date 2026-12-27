package local.pocketchat;

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONObject;

/** Alternating 4 MiB framing benchmark. Keep JSON creation outside the measured region. */
public final class FrameBenchmark {
  private static volatile byte[] sink;

  public static void main(String[] args) throws Exception {
    var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    @SuppressWarnings("deprecation") // The host regression suite also runs on JDK 17.
    long thread = Thread.currentThread().getId();
    String text = "{\"x\":\"" + "a".repeat((4 << 20) - 8) + "\"}";
    var obj = new JSONObject() {
      @Override public String toString() { return text; }
    };
    long[][] timings = new long[2][31];
    long[][] bytes = new long[2][31];
    for (int n = -16; n < timings[0].length; n++) {
      for (int j = 0; j < 2; j++) {
        int version = (n + j) & 1;
        long start = bean.getThreadAllocatedBytes(thread);
        long time = System.nanoTime();
        sink = version == 0 ? LumaLinkProtocol.encodeFrame(obj.toString().getBytes(StandardCharsets.UTF_8))
            : LumaLinkProtocol.encodeJsonFrame(obj);
        if (n >= 0) {
          timings[version][n] = System.nanoTime() - time;
          bytes[version][n] = bean.getThreadAllocatedBytes(thread) - start;
        }
      }
    }
    for (int i = 0; i < 2; i++) {
      Arrays.sort(bytes[i]);
      Arrays.sort(timings[i]);
      System.out.printf("Wave %d frame: %,d bytes, %.3f ms median%n", 3+i, bytes[i][15], timings[i][15]/1e6);
    }
  }
}
