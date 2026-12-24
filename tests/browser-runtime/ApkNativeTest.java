import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;

/** Read the ELF program headers from the actual APK, including transitive Compose/Cefrium libraries. */
public final class ApkNativeTest {
  private static void check(boolean condition, String name) {
    if (!condition) throw new AssertionError("Invalid ELF/ABI or 16 KiB alignment: " + name);
  }

  public static void main(String[] args) throws Exception {
    for (String file : args) {
      Path path = Path.of(file);
      String abi = path.getFileName().toString().contains("-arm64-v8a-") ? "arm64-v8a" : "x86_64";
      int machine = abi.equals("arm64-v8a") ? 183 : 62;
      Set<String> missing = new HashSet<>(Set.of("libcef.so", "libmihomo.so", "libpocket_core.so"));
      int count = 0, segments = 0;
      try (ZipFile apk = new ZipFile(file)) {
        for (var e : apk.stream().filter(it -> it.getName().startsWith("lib/") && it.getName().endsWith(".so")).toList()) {
          String name = e.getName();
          check(name.startsWith("lib/" + abi + "/"), name);
          missing.remove(name.substring(name.lastIndexOf('/') + 1));
          try (InputStream in = apk.getInputStream(e)) {
            ByteBuffer head = ByteBuffer.wrap(in.readNBytes(64)).order(ByteOrder.LITTLE_ENDIAN);
            check(head.getInt(0) == 0x464c457f && head.get(4) == 2 && head.get(5) == 1 && head.getShort(18) == machine, name);
            long ph = head.getLong(32);
            int size = Short.toUnsignedInt(head.getShort(54));
            int n = Short.toUnsignedInt(head.getShort(56));
            check(ph >= 64 && size == 56 && ph + (long)n * size <= e.getSize(), name);
            in.skipNBytes(ph - 64);
            int loads = 0;
            for (int i = 0; i < n; i++) {
              ByteBuffer h = ByteBuffer.wrap(in.readNBytes(size)).order(ByteOrder.LITTLE_ENDIAN);
              if (h.getInt(0) != 1) continue;
              long align = h.getLong(48);
              check(align >= 16384 && Long.bitCount(align) == 1 &&
                  (h.getLong(8) - h.getLong(16)) % align == 0, name);
              loads++;
            }
            check(loads > 0, name);
            segments += loads;
            count++;
          }
        }
      }
      check(missing.isEmpty(), path.getFileName() + " missing " + missing);
      System.out.printf("  [OK] %s bytes=%d ELF=%d PT_LOAD=%d 16KiB%n", path.getFileName(),
          java.nio.file.Files.size(path), count, segments);
    }
  }
}