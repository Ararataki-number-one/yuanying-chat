"""Compile the real runtime against recording host adapters, then run the rendered JS in Node."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SOURCE = ROOT / "app/src/main/java/local/pocketchat"
ASSET = ROOT / "app/src/main/assets/chromium-fingerprint.js"
SOURCES = ("J", "BrowserDisplay", "BrowserStabilityPolicy", "ChromiumFingerprintRuntime",
           "ChromiumFingerprintSpec", "DeviceProfileCatalog", "FingerprintEnvironmentPolicy",
           "GoogleAuthCompatPolicy", "BrowserTrackerBlocker", "TabHibernationPolicy", "PocketRustCore")
ADAPTERS = {
    "Looper": """package android.os;
public class Looper {
  public static Looper myLooper() { return null; }
  public static Looper getMainLooper() { return null; }
}""",
    "FrameLayout": """package android.widget;
public class FrameLayout { public void postInvalidateOnAnimation() {} }""",
    "Host": """package local.pocketchat;
final class CefriumEngine {
  static String version;
  static final String PROVIDER_PACKAGE = "host";
  static String chromiumVersion() { return version; }
  static String sdkVersion() { return "0.22.0"; }
}
final class BrowserPreferences {
  static final float ZOOM_DEFAULT = 1;
  static float clampZoom(float scale) { return scale; }
}""",
    "CefriumProfile": """package com.cefrium;
public class CefriumProfile { public boolean setAcceptLanguages(String languages) { return true; } }""",
    "CefriumBrowser": """package com.cefrium;
public class CefriumBrowser {
  public String script, override;
  public CefriumUserAgentMetadata metadata;
  public interface ScriptHandler { void remove(); }
  public ScriptHandler addDocumentStartJavaScript(String js, java.util.Set<String> origins) {
    script = js;
    return () -> {};
  }
  public void setUserAgentOverride(String ua, CefriumUserAgentMetadata meta) { metadata = meta; }
  public void executeDevToolsMethod(String name, String args, java.util.function.BiConsumer<Boolean,String> done) {
    if (name.equals("Emulation.setUserAgentOverride")) override = args;
    done.accept(true, "{}");
  }
  public boolean isClosed() { return false; }
  public void setJavaScriptEnabled(boolean value) {}
  public void setPinchToZoomEnabled(boolean value) {}
  public void setCookieFilterEnabled(boolean value) {}
  public void setZoomLevel(double level) {}
  public void invalidate() {}
  public android.widget.FrameLayout getSurfaceContainer() { return null; }
}""",
    "CefriumUserAgentMetadata": """package com.cefrium;
import org.json.*;
public class CefriumUserAgentMetadata {
  public final JSONArray brands = new JSONArray();
  public static class Builder {
    private final CefriumUserAgentMetadata value = new CefriumUserAgentMetadata();
    public Builder addBrand(String name, String version) {
      try { value.brands.put(new JSONObject().put("brand", name).put("version", version)); }
      catch (JSONException e) { throw new AssertionError(e); }
      return this;
    }
    public Builder setFullVersion(String full) { return this; }
    public Builder setPlatform(String platform) { return this; }
    public Builder setPlatformVersion(String version) { return this; }
    public Builder setArchitecture(String architecture) { return this; }
    public Builder setBitness(String bitness) { return this; }
    public Builder setModel(String model) { return this; }
    public Builder setMobile(boolean mobile) { return this; }
    public Builder addFormFactor(String form) { return this; }
    public CefriumUserAgentMetadata build() { return value; }
  }
}""",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java-home", type=Path, default=os.getenv("JAVA_HOME"))
    parser.add_argument("--json-jar", type=Path, default=ROOT / "work/profile-host/android-json.jar")
    args = parser.parse_args()
    java_bin = args.java_home / "bin" if args.java_home else Path()
    with tempfile.TemporaryDirectory(prefix="pocketchat-ua-") as name:
        tmp = Path(name)
        for cls, source in ADAPTERS.items():
            (tmp / (cls + ".java")).write_text(source, encoding="utf-8")
        rendered = tmp / "rendered.js"
        subprocess.run([java_bin / "javac", "-encoding", "UTF-8", "-cp", args.json_jar, "-d", tmp,
                        *tmp.glob("*.java"), *(SOURCE / (cls + ".java") for cls in SOURCES),
                        HERE / "ChromiumFingerprintRuntimeTest.java"], check=True)
        subprocess.run([java_bin / "java", "-cp", os.pathsep.join([name, str(args.json_jar)]),
                        "local.pocketchat.ChromiumFingerprintRuntimeTest", ASSET, rendered], check=True)
        subprocess.run(["node", "--check", rendered], check=True)
        subprocess.run(["node", "--test", HERE / "realms.test.cjs"], check=True,
                       env={**os.environ, "POCKETCHAT_RENDERED": str(rendered), "TZ": "UTC"})


if __name__ == "__main__":
    main()
