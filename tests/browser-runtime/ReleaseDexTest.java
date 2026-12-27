import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Offline DEX contract. References and string literals do not count as class or method definitions. */
public final class ReleaseDexTest {
  private static final String BRIDGE = "Llocal/pocketchat/PocketRustCore;";
  private static final String GLASS = "Lio/github/neoruaa/glasmio/glass/LiquidMenuNativeField;";
  private static final Set<String> GLASS_METHODS = Set.of(
      "buildNative([FFFFII[FI[F)Z", "packNative([FIIILjava/nio/ByteBuffer;)Z",
      "buildContactNative([FFFFIIF[F)Z", "buildNavigationPathNative([F[F)I", "releaseNative()V");
  private static final String YAML = "Lorg/yaml/snakeyaml/TypeDescription;";
  private static final int STATIC = 0x8;
  private static final int NATIVE = 0x100;

  // Pin the 0.2.0 ABI independently of the source tree. L denotes exactly java.lang.String.
  private static final Set<String> EXPECTED = Set.of(
      "nativeVersion()L", "nativeCleanSubscriptionUrl(L)L", "nativeExtractSubscriptionUrls(L)L",
      "nativeParseSubscriptionPayload(L)L", "nativeCompileFingerprint(L)L",
      "nativeEvaluateFingerprintSelfCheck(LL)L", "nativeSealBundleV2(LL)L", "nativeOpenBundleV2(LL)L",
      "nativeGenerateTotp(LJ)L", "nativeCheckAdblockUrl(L)L", "nativeMemoryUpsert(LL)L",
      "nativeMemorySearch(LLLLI)L", "nativeMemoryDelete(LL)L", "nativeMemoryStats(LL)L",
      "nativeVaultOriginMatches(LL)L", "nativeClassifyRegion(LL)L", "nativeRankProxyCandidates(LL)L",
      "nativeEvaluateDnsLeak(LZZLL)L", "nativeSanitizeDiagnostic(L)L", "nativePlanDownloadRanges(JJL)L",
      "nativePlanZipReuse(LL)L", "nativeFilterCookiesForUrl(LLJ)L", "nativeMergeCookies(LLI)L");

  private final ByteBuffer dex;

  private ReleaseDexTest(byte[] bytes) {
    dex = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    require(dex.getInt(0) == 0x0a786564 && dex.getInt(40) == 0x12345678, "unsupported DEX header");
  }

  private static void require(boolean ok, String error) {
    if (!ok) throw new AssertionError(error);
  }

  private static int uleb(ByteBuffer cursor) {
    int value = 0;
    for (int shift = 0; shift < 32; shift += 7) {
      int next = Byte.toUnsignedInt(cursor.get());
      value |= (next & 127) << shift;
      if (next < 128) return value;
    }
    throw new AssertionError("malformed DEX ULEB128");
  }

  private String string(int index) {
    int data = dex.getInt(dex.getInt(0x3c) + 4 * index);
    ByteBuffer cursor = dex.duplicate().position(data);
    uleb(cursor); // UTF-16 length. Only ASCII names/descriptors are compared.
    int start = cursor.position();
    while (cursor.get() != 0) { /* MUTF-8 data */ }
    return new String(dex.array(), start, cursor.position() - start - 1, StandardCharsets.US_ASCII);
  }

  private String type(int index) {
    return string(dex.getInt(dex.getInt(0x44) + 4 * index));
  }

  private String signature(int methodIndex, int owner) {
    int method = dex.getInt(0x5c) + 8 * methodIndex;
    require(dex.getChar(method) == owner, "wrong native method owner");
    int proto = dex.getInt(0x4c) + 12 * dex.getChar(method + 2);
    int parameters = dex.getInt(proto + 8);
    StringBuilder result = new StringBuilder(string(dex.getInt(method + 4))).append('(');
    if (parameters != 0) {
      int count = dex.getInt(parameters);
      for (int i = 0; i < count; i++) result.append(type(dex.getChar(parameters + 4 + i * 2)));
    }
    return result.append(')').append(type(dex.getInt(proto + 4))).toString().replace("Ljava/lang/String;", "L");
  }

  private void verifyBridge(int owner, int classData, boolean rust) {
    require(classData != 0, "empty JNI class");
    ByteBuffer cursor = dex.duplicate().position(classData);
    int fields = uleb(cursor) + uleb(cursor);
    int direct = uleb(cursor);
    int virtual = uleb(cursor);
    for (int i = 0; i < fields; i++) {
      uleb(cursor); // field_idx_diff
      uleb(cursor); // access_flags
    }
    Set<String> missing = new HashSet<>(rust ? EXPECTED : GLASS_METHODS);
    int methodIndex = 0;
    for (int i = 0; i < direct + virtual; i++) {
      if (i == direct) methodIndex = 0;
      methodIndex += uleb(cursor);
      int flags = uleb(cursor);
      int code = uleb(cursor);
      if ((flags & NATIVE) == 0) continue;
      String name = signature(methodIndex, owner);
      require(i < direct && ((flags & STATIC) != 0) == rust && code == 0, "invalid JNI flags or code " + name);
      require(missing.remove(name), "unexpected or duplicate JNI signature " + name);
    }
    require(missing.isEmpty(), "missing JNI methods " + missing);
  }

  private static Set<String> manifestEntries() throws Exception {
    var path = Path.of(System.getProperty("pocketchat.repo.root", "."), "app/src/main/AndroidManifest.xml");
    var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    var xml = factory.newDocumentBuilder().parse(path.toFile());
    Set<String> owners = new HashSet<>();
    for (var tag : Set.of("application", "activity", "service", "provider", "receiver")) {
      var nodes = xml.getElementsByTagName(tag);
      for (int i = 0; i < nodes.getLength(); i++) {
        String name = ((org.w3c.dom.Element) nodes.item(i)).getAttribute("android:name");
        if (name.startsWith(".")) name = "local.pocketchat" + name;
        if (name.startsWith("local.pocketchat.")) owners.add("L" + name.replace('.', '/') + ";");
      }
    }
    for (int i = 0; i < 8; i++)
      require(owners.contains("Llocal/pocketchat/BrowserActivity" + (i == 0 ? "" : "$Profile" + i) + ";"),
          "missing browser slot " + i);
    return owners;
  }

  private void scan(Set<String> classes, Set<String> manifest) {
    int count = dex.getInt(0x60);
    int start = dex.getInt(0x64);
    for (int i = 0; i < count; i++) {
      int definition = start + 32 * i;
      int owner = dex.getInt(definition);
      String name = type(owner);
      if (!BRIDGE.equals(name) && !GLASS.equals(name) && !YAML.equals(name) && !manifest.contains(name)) continue;
      require(classes.add(name), "duplicate DEX definition " + name);
      if (GLASS.equals(name) || BRIDGE.equals(name)) verifyBridge(owner, dex.getInt(definition + 24), BRIDGE.equals(name));
    }
  }

  public static void main(String[] apks) throws Exception {
    require(apks.length == 2 && EXPECTED.size() == 23, "expected two release APKs and 23 JNI methods");
    Set<String> manifest = manifestEntries();
    for (String apk : apks) {
      Set<String> classes = new HashSet<>();
      try (ZipFile zip = new ZipFile(apk)) {
        var entries = zip.entries();
        while (entries.hasMoreElements()) {
          ZipEntry entry = entries.nextElement();
          if (!entry.getName().matches("classes[0-9]*\\.dex")) continue;
          try (InputStream input = zip.getInputStream(entry)) {
            new ReleaseDexTest(input.readAllBytes()).scan(classes, manifest);
          }
        }
      }
      Set<String> missing = new HashSet<>(manifest);
      missing.removeAll(classes);
      require(missing.isEmpty(), "missing Manifest definitions " + missing);
      System.out.println("  [OK] " + manifest.size() + " Manifest definitions including all 8 browser slots");
      require(classes.contains(GLASS), "missing LiquidMenuNativeField definition");
      require(classes.contains(YAML), "missing SnakeYAML TypeDescription definition");
      require(classes.contains(BRIDGE), "missing PocketRustCore definition");
      System.out.println("  [OK] " + Path.of(apk).getFileName()
          + " DEX TypeDescription + PocketRustCore 23/23 static native signatures + Glasmio 5/5 instance native signatures");
    }
  }
}
