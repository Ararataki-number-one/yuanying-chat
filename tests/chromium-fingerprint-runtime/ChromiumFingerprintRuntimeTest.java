package local.pocketchat;

import com.cefrium.CefriumBrowser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONObject;

/** Host-only Cefrium boundary assertions. Uses the real production renderer and Android JSON. */
public final class ChromiumFingerprintRuntimeTest {
  private static int checks;
  private static final String SEED = "1".repeat(64);

  private static void expect(Object expected, Object actual) {
    if (!expected.equals(actual)) throw new AssertionError("expected " + expected + ", got " + actual);
    checks++;
  }

  private static void checkBoundary(CefriumBrowser browser, JSONArray low, JSONArray high) throws Exception {
    JSONObject cdp = new JSONObject(browser.override).getJSONObject("userAgentMetadata");
    expect(low.toString(), browser.metadata.brands.toString());
    expect(low.toString(), cdp.getJSONArray("brands").toString());
    expect(high.toString(), cdp.getJSONArray("fullVersionList").toString());
  }

  private static void version(String full, String grease, String v, int chrome, int chromium, int fake) throws Exception {
    CefriumEngine.version = full;
    var list = ChromiumFingerprintRuntime.greaseBrandList(full);
    expect(Arrays.asList(list), Arrays.asList(ChromiumFingerprintRuntime.greaseBrandList(full)));
    String major = full.split("\\.")[0];
    expect(3, list.length);
    expect(new ChromiumFingerprintRuntime.Brand(grease, v, v + ".0.0.0"), list[fake]);
    expect(new ChromiumFingerprintRuntime.Brand("Chromium", major, full), list[chromium]);
    expect(new ChromiumFingerprintRuntime.Brand("Google Chrome", major, full), list[chrome]);

    var spec = ChromiumFingerprintSpec.from(J.obj("display", "desktop", "deviceProfile", "win11-rtx-4060"));
    var browser = new CefriumBrowser();
    try (var prepared = ChromiumFingerprintRuntime.prepare(browser, spec, SEED, ChromiumFingerprintRuntime.TOKEN)) {
      JSONObject config = new JSONObject(browser.script);
      JSONArray low = config.getJSONArray("uaBrands"), high = config.getJSONArray("uaFullVersionList");
      JSONArray receipt = prepared.receipt().getJSONObject("nativeRequested").getJSONArray("brands");
      expect(3, low.length());
      expect(3, high.length());
      for (int i = 0; i < list.length; i++) {
        var b = list[i];
        expect(J.obj("brand", b.brand(), "version", b.majorVersion()).toString(), low.getJSONObject(i).toString());
        expect(J.obj("brand", b.brand(), "version", b.fullVersion()).toString(), high.getJSONObject(i).toString());
        expect(b.brand(), receipt.getJSONObject(i).getString("brand"));
        expect(b.majorVersion(), receipt.getJSONObject(i).getString("majorVersion"));
        expect(b.fullVersion(), receipt.getJSONObject(i).getString("fullVersion"));
      }
      checkBoundary(browser, low, high);
      browser.override = null;
      browser.metadata = null;
      ChromiumFingerprintRuntime.applyGoogleAuthIdentity(browser, spec, "US");
      checkBoundary(browser, low, high);
      browser.override = null;
      browser.metadata = null;
      ChromiumFingerprintRuntime.restoreEnvironmentIdentity(browser, null, spec, SEED, "US", "", Double.NaN, Double.NaN);
      checkBoundary(browser, low, high);
    }
  }

  public static void main(String[] args) throws Exception {
    version("148.0.1.2", "Not/A)Brand", "99", 1, 0, 2);
    version("150.0.3.4", "Not;A=Brand", "8", 2, 1, 0);
    version("158.0.8127.18", "Not.A/Brand", "24", 2, 0, 1);
    version("159.0.123.4", "Not/A)Brand", "8", 0, 2, 1);
    for (String invalid : new String[]{null, "", "-1", "bad.0", "2147483648"}) {
      expect(Arrays.asList(ChromiumFingerprintRuntime.greaseBrandList("158.0.0.0")),
          Arrays.asList(ChromiumFingerprintRuntime.greaseBrandList(invalid)));
    }
    var profile = DeviceProfileCatalog.findById("win11-rtx-4060");
    expect("NVIDIA GeForce RTX 4060", profile.webgpuDescription());
    expect("NVIDIA GeForce RTX 4060", DeviceProfileCatalog.findById("linux-nvidia-4060").webgpuDescription());
    expect("Apple M3", DeviceProfileCatalog.findById("macos-m3").webgpuDescription());
    expect("rdna-2", DeviceProfileCatalog.findById("win11-amd-rx").webgpuArchitecture());
    expect("rdna-3", DeviceProfileCatalog.findById("linux-amd-navi").webgpuArchitecture());
    for (boolean desktop : new boolean[]{false, true}) {
      for (var p : DeviceProfileCatalog.profilesForMode(desktop)) {
        expect(false, p.webgpuDescription().isEmpty());
        expect(false, p.webgpuArchitecture().isEmpty());
      }
    }
    String full = "158.0.8127.18";
    String script = ChromiumFingerprintRuntime.script(Files.readString(Path.of(args[0])),
        ChromiumFingerprintSpec.from(J.obj("display", "desktop", "deviceProfile", profile.id)), SEED,
        new FingerprintEnvironmentPolicy.WebGlProfile(profile.webglVendor, profile.webglRenderer),
        "America/New_York", "fr-FR", "fr-FR,fr", 16, 8, profile, full, profile.buildUserAgent(full));
    expect(false, script.contains(ChromiumFingerprintRuntime.TOKEN));
    Files.writeString(Path.of(args[1]), script);
    System.out.println("ChromiumFingerprintRuntimeTest " + checks + "/" + checks);
  }
}
