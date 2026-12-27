import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;
import java.nio.charset.StandardCharsets;

/** Read the ELF program headers from the actual APK, including transitive Compose/Cefrium libraries. */
public final class ApkNativeTest {
  private static void check(boolean condition, String name) {
    if (!condition) throw new AssertionError("Invalid ELF/ABI or 16 KiB alignment: " + name);
  }

  // Verify the actual SFCompose payload index, including dynamically selected glyphs.
  private static void checkSymbols(ZipFile apk) throws Exception {
    String root = "assets/glasmio/sfcompose/";
    String symbols = """
        app.badge archivebox.fill arrow.counterclockwise arrow.down.circle arrow.down.circle.fill
        arrow.left.arrow.right arrow.trianglehead.2.clockwise.rotate.90 arrow.up.arrow.down
        arrow.up.document bell.badge bookmark checkmark.circle checkmark.circle.fill chevron.left
        chevron.right circle clock command document dot.radiowaves.left.and.right ellipsis
        ellipsis.circle exclamationmark.bubble externaldrive externaldrive.badge.icloud film.fill folder
        gearshape globe info.circle line.3.horizontal.decrease.circle
        line.3.horizontal.decrease.circle.fill lock.shield magnifyingglass minus.circle network
        pause.fill photo.fill play.fill plus safari shield.lefthalf.filled slider.horizontal.3 sparkles
        square.and.arrow.up square.stack square.stack.3d.up square.stack.fill star.fill sun.max
        text.document text.document.fill text.pad.header text.page.badge.magnifyingglass trash
        xmark.circle
        """;
    Set<String> missing = new HashSet<>(Set.of(symbols.trim().split("\\s+")));
    int count = missing.size();
    try (InputStream stream = new GZIPInputStream(apk.getInputStream(apk.getEntry(root + "index.sfc")))) {
      String index = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
      for (String name : symbols.trim().split("\\s+")) {
        String prefix = "\nsymbols/" + name + ".json\t";
        int start = index.indexOf(prefix);
        if (start < 0) continue;
        start += prefix.length();
        String chunk = index.substring(start, index.indexOf('\t', start));
        if (apk.getEntry(root + chunk + ".sfc") != null) missing.remove(name);
      }
    }
    if (!missing.isEmpty()) throw new AssertionError("Missing SFCompose payloads " + missing);
    System.out.printf("  [OK] %d SFCompose symbols in %s%n", count, Path.of(apk.getName()).getFileName());
  }

  public static void main(String[] args) throws Exception {
    for (String file : args) {
      Path path = Path.of(file);
      String abi = path.getFileName().toString().contains("-arm64-v8a-") ? "arm64-v8a" : "x86_64";
      int machine = abi.equals("arm64-v8a") ? 183 : 62;
      Set<String> missing = new HashSet<>(Set.of("libandroidx.graphics.path.so", "libcef.so", "libmihomo.so", "libpocket_core.so", "libglasmio_liquid_menu_sdf.so", "libiroh_ffi.so", "libjnidispatch.so"));
      int count = 0, segments = 0;
      try (ZipFile apk = new ZipFile(file)) {
        checkSymbols(apk);
        for (var e : apk.stream().filter(it -> it.getName().startsWith("lib/") && it.getName().endsWith(".so")).toList()) {
          String name = e.getName();
          check(name.startsWith("lib/" + abi + "/"), name);
          missing.remove(name.substring(name.lastIndexOf('/') + 1));
          if (name.endsWith("/libpocket_core.so")) {
            Path original = Path.of(System.getProperty("pocketchat.repo.root", "."),
                "app/src/main/jniLibs", abi, "libpocket_core.so");
            try (InputStream core = apk.getInputStream(e)) {
              check(java.util.Arrays.equals(core.readAllBytes(), java.nio.file.Files.readAllBytes(original)),
                  name + " changed during packaging");
            }
          }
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
              check((h.getInt(4) & 3) != 3, name + " writable executable PT_LOAD");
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
      check(count == 7 && segments == 24, path.getFileName() + " native inventory");
      check(missing.isEmpty(), path.getFileName() + " missing " + missing);
      System.out.printf("  [OK] %s bytes=%d ELF=%d PT_LOAD=%d 16KiB%n", path.getFileName(),
          java.nio.file.Files.size(path), count, segments);
    }
  }
}