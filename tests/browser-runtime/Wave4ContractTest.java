package local.pocketchat;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.TreeSet;
import org.json.JSONObject;

/** Freeze Wave 3 package-visible signatures, nested models, constants and wire bytes. */
public final class Wave4ContractTest {
  private static final String API = "50ad7cce7926c4e62466173aa84a1251e0fc3f544d0367042a66a15237f886b8";

  private static void collect(Class<?> owner, TreeSet<String> api) throws Exception {
    api.add(owner.toGenericString());
    for (var field : owner.getDeclaredFields()) {
      int modifiers = field.getModifiers();
      if (Modifier.isPrivate(modifiers) || field.isSynthetic()) continue;
      String row = field.toGenericString();
      if (Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers)) {
        Object value = field.get(null);
        row += "=" + (value instanceof byte[] bytes ? Arrays.toString(bytes) : value);
      }
      api.add(row);
    }
    for (var ctor : owner.getDeclaredConstructors())
      if (!Modifier.isPrivate(ctor.getModifiers())) api.add(ctor.toGenericString());
    for (var method : owner.getDeclaredMethods())
      if (!Modifier.isPrivate(method.getModifiers()) && !method.isSynthetic()) api.add(method.toGenericString());
    for (var type : owner.getDeclaredClasses())
      if (!Modifier.isPrivate(type.getModifiers())) collect(type, api);
  }

  private static JSONObject fixture(String text) {
    return new JSONObject() {
      @Override public String toString() { return text; }
    };
  }

  private static void golden(String text) throws Exception {
    byte[] raw = text.getBytes(StandardCharsets.UTF_8);
    byte[] expected = ByteBuffer.allocate(raw.length + 4).putInt(raw.length).put(raw).array();
    byte[] frame = LumaLinkProtocol.encodeJsonFrame(fixture(text));
    if (!Arrays.equals(expected, frame)) throw new AssertionError("frame mismatch at " + Arrays.mismatch(expected, frame));
  }

  static void seedWorkspace(Path root) throws Exception {
    Path repo = Path.of(System.getProperty("pocketchat.repo.root", "."));
    PluginStore store = new PluginStore(root.toFile());
    if (!store.snapshot(true).installed.isEmpty()) throw new AssertionError("preinstalled plugin");
    try (var files = Files.list(repo.resolve("plugins"))) {
      for (Path p : files.filter(f -> f.toString().endsWith(".pcplugin")).sorted().toList()) {
        byte[] bytes = Files.readAllBytes(p);
        store.install(bytes, Sha256.hash(bytes), PluginStore.SOURCE_MARKETPLACE);
      }
    }
  }

  private static void workspace() throws Exception {
    Path root = Files.createTempDirectory("wave4-workspace");
    try {
      seedWorkspace(root);
      PluginStore store = new PluginStore(root.toFile());
      var list = store.snapshot(true).installed;
      if (list.size() != 9 || store.packageHashCount() != 9) throw new AssertionError("cold scan");
      for (var plugin : list) {
        String id = plugin.manifest.id;
        if (!store.setEnabled(id, false) || !store.updateAppearance(id, "test", null, null, null))
          throw new AssertionError("edit " + id);
      }
      String first = list.get(0).manifest.id;
      if (!store.move(first, 1)) throw new AssertionError("move");
      store = new PluginStore(root.toFile());
      list = store.snapshot(true).installed;
      if (list.size() != 9 || !first.equals(list.get(1).manifest.id)) throw new AssertionError("reorder");
      for (var plugin : list) {
        String id = plugin.manifest.id;
        if (plugin.record.enabled || !"test".equals(plugin.displayTitle(false))
            || !store.setEnabled(id, true) || !store.uninstall(id)) throw new AssertionError("reload " + id);
      }
      if (!new PluginStore(root.toFile()).snapshot(true).installed.isEmpty()) throw new AssertionError("uninstall");
      System.out.println("Wave4 workspace PASS 9/9 install, disable, edit, move, restart, enable, uninstall");
    } finally {
      try (var paths = Files.walk(root)) {
        for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
      }
    }
  }

  public static void main(String[] args) throws Exception {
    workspace();
    TreeSet<String> api = new TreeSet<>();
    collect(LumaLinkProtocol.class, api);
    collect(LinkEvents.class, api);
    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
        .digest(String.join("\n", api).getBytes(StandardCharsets.UTF_8)));
    if (!API.equals(hash)) throw new AssertionError("protocol API changed " + api.size() + " " + hash);
    for (int size : new int[] {65535, 65536, 65537, 4 << 20, 8 << 20})
      golden("{\"x\":\"" + "a".repeat(size - 8) + "\"}");
    for (String value : new String[] {"\u00e9", "\u4e2d", "\ud83d\ude80", "\ud800a", "\udc00"})
      golden("{\"x\":\"" + value.repeat(70000) + "\"}");
    try {
      LumaLinkProtocol.encodeJsonFrame(fixture("a".repeat((8 << 20) - 1) + "\u00e9"));
      throw new AssertionError("accepted oversized UTF-8");
    } catch (IOException expected) {
      if (!expected.getMessage().contains("8388609")) throw expected;
    }
    System.out.println("Wave4ContractTest PASS " + api.size() + " API entries, 10 golden frames and overflow");
  }
}
