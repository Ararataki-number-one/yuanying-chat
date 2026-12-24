"""Run the real search projection with isolated profile preferences and a manually drained UI queue."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
APP = HERE.parents[1] / "app/src/main/java/local/pocketchat"
PRODUCTION = ("PocketMemoryStore", "PocketRustCore", "BrowserLibrary", "SavedTabsCodec",
              "BrowserAddressPolicy", "EnvironmentPresentation", "EnvironmentWorkspacePolicy",
              "EnvironmentSpec", "Sha256", "J")
STUBS = {
    "android.app.Activity": """
        public class Activity extends android.content.Context {
            public boolean isDestroyed(){return false;}
            public boolean isFinishing(){return false;}
            public android.content.Intent launched;
            public void startActivity(android.content.Intent target){launched=target;}
        }""",
    "android.content.Context": """
        public class Context {
            public java.io.File files;
            public final SharedPreferences prefs=new SharedPreferences();
            public java.io.File getFilesDir(){return files;}
            public SharedPreferences getSharedPreferences(String name,int mode){
                if(!name.equals("universal-browser"))throw new AssertionError("unexpected store");
                return prefs;
            }
        }""",
    "android.content.SharedPreferences": """
        public class SharedPreferences extends java.util.HashMap<String,String> {
            public String getString(String key,String fallback){return getOrDefault(key,fallback);}
            public Editor edit(){throw new AssertionError("indexing must be read only");}
            public interface Editor {Editor putString(String k,String v); Editor remove(String k); void apply();}
        }""",
    "android.content.Intent": """
        public class Intent {
            public int slot;
            public String url;
            public Intent putExtra(String key,String value){
                if(!key.equals("url"))throw new AssertionError("unexpected extra");
                url=value;
                return this;
            }
        }""",
    "android.net.Uri": """
        public class Uri {
            public static java.net.URI parse(String raw){return java.net.URI.create(raw);}
        }""",
    "android.os.Looper": "public class Looper {public static Looper getMainLooper(){return new Looper();}}",
    "android.os.Handler": """
        public class Handler {
            public static final java.util.concurrent.BlockingQueue<Runnable> callbacks =
                new java.util.concurrent.LinkedBlockingQueue<>();
            public Handler(Looper looper){}
            public boolean post(Runnable task){return callbacks.add(task);}
        }""",
    "android.widget.Toast": """
        public class Toast {
            public static final int LENGTH_SHORT=0;
            public static Toast makeText(android.content.Context context,String text,int length){return new Toast();}
            public void show(){}
        }""",
}

parser = argparse.ArgumentParser()
parser.add_argument("--java-home", required=True, type=Path)
parser.add_argument("--json-jar", required=True, type=Path)
parser.add_argument("--rust-library", required=True, type=Path)
args = parser.parse_args()
java = args.java_home.resolve() / "bin"
jar = str(args.json_jar.resolve(strict=True))
native = args.rust_library.resolve(strict=True)
with tempfile.TemporaryDirectory(prefix="pocket-memory-host-") as directory:
    base = Path(directory)
    for name, body in STUBS.items():
        package, cls = name.rsplit(".", 1)
        (base / (cls + ".java")).write_text("package " + package + ";\n" + body, encoding="utf-8")
    subprocess.run([java / "javac", "-encoding", "UTF-8", "-cp", jar, "-d", base,
                    *(APP / (name + ".java") for name in PRODUCTION),
                    *base.glob("*.java"), HERE / "MemoryHost.java"], check=True, timeout=60)
    for mode, library in (("fallback", base / "absent.dll"), ("live", native)):
        files = base / mode
        files.mkdir()
        subprocess.run([java / "java", "--enable-native-access=ALL-UNNAMED", "-Xcheck:jni",
                        "-Dpocketchat.rust.lib=" + str(library), "-cp", str(base) + os.pathsep + jar,
                        "local.pocketchat.MemoryHost", mode, files], check=True, timeout=60)
