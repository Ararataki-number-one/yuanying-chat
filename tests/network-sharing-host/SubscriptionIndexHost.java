package local.pocketchat;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** A broken optional SnakeYAML dependency must not invalidate Mihomo's verification. */
public final class SubscriptionIndexHost {
  public static void main(String[] args) throws Exception {
    URL classes = SubscriptionIndexHost.class.getProtectionDomain().getCodeSource().getLocation();
    URL yaml = org.yaml.snakeyaml.Yaml.class.getProtectionDomain().getCodeSource().getLocation();
    URL json = JSONObject.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader broken = new URLClassLoader(new URL[]{classes, yaml, json},
        ClassLoader.getPlatformClassLoader()) {
      @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.equals("org.yaml.snakeyaml.TypeDescription")) throw new ClassNotFoundException();
        return super.loadClass(name, resolve);
      }
    }) {
      broken.loadClass(SubscriptionIndexHost.class.getName()).getMethod("verify").invoke(null);
    }
    System.out.println("{\"suite\":\"SubscriptionIndexHost\",\"passed\":2}");
  }

  public static void verify() throws Exception {
    byte[] source = "proxies: []".getBytes(StandardCharsets.UTF_8);
    JSONArray metadata = J.arr(J.obj("name", "Entry|demo", "configFingerprint", "a".repeat(64),
        "configFingerprintVersion", 1));
    for (int i = 0; i < 2; i++) {
      JSONArray candidates = NetworkShareCodec.candidates(source, "entry", metadata);
      NetworkShareSnapshot.Parts parts = NetworkShareSnapshot.split(candidates, source);
      JSONObject row = parts.details.getJSONObject(0);
      if (parts.index != null || !"unavailable".equals(row.getString("shareAvailability"))
          || !row.getString("configFingerprint").equals("a".repeat(64)))
        throw new AssertionError("Optional index failure changed verified metadata");
    }
  }
}
