"""Build a test-only instrumentation APK for a fresh Wave 6 emulator. No production credentials."""
import argparse
from pathlib import Path
import subprocess as sp
import zipfile

root = Path(__file__).resolve().parents[2]
tool = root.parents[1] / "pocketchat-arm64-toolchain"
sdk = tool / "sdk"
bt = sdk / "build-tools/37.0.0"
jar = sdk / "platforms/android-37.1/android.jar"
jdk = tool / "jdk-25.0.5.1+2/bin"
out = root / "build/w6/device"
classes = root / "app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"
out.mkdir(exist_ok=True, parents=True)
source = Path(__file__).with_name("Wave6Device.java")
parser = argparse.ArgumentParser()
parser.add_argument("--serial")
args = parser.parse_args()

def run(*command):
    sp.run(command, cwd=out, check=True, timeout=180)

manifest = out / "AndroidManifest.xml"
manifest.write_text("""<manifest xmlns:android="http://schemas.android.com/apk/res/android"
 package="local.pocketchat.wave6">
 <uses-sdk android:minSdkVersion="31" android:targetSdkVersion="35"/>
 <application android:debuggable="true"/>
 <instrumentation android:name="local.pocketchat.Wave6Device" android:targetPackage="local.pocketchat.debug"/>
</manifest>""", encoding="utf8")
run(jdk/"javac.exe","-encoding","UTF-8","-cp",f"{jar};{classes}","--release","17","-d",out,source.resolve())
java = jdk/"java.exe"
run(java,"-cp",bt/"lib/d8.jar","com.android.tools.r8.D8","--min-api","31","--lib",jar,
    "--classpath",classes,"--output",out,*sorted((out/"local/pocketchat").glob("Wave6Device*.class")))
run(bt/"aapt2.exe","link","-I",jar,"--manifest",manifest,"-o","test.apk")
with zipfile.ZipFile(out/"test.apk","a") as package:
    package.write(out/"classes.dex","classes.dex")
run(bt/"zipalign.exe","-f","4","test.apk","aligned.apk")
run(java,"-jar",bt/"lib/apksigner.jar","sign","--ks",tool/"android-user/debug.keystore",
    "--ks-pass","pass:android","--out","wave6-test.apk","aligned.apk")
if args.serial:
    adb = [tool.parent/"android-preview-sdk/platform-tools/adb.exe","-s",args.serial]
    if sp.check_output([*adb,"emu","avd","name"],text=True,timeout=10).splitlines()[0]!="wave6":
        raise SystemExit("Use a disposable wave6 AVD")
    run(*adb,"install","-r",root/"app/build/outputs/apk/debug/app-x86_64-debug.apk")
    run(*adb,"install","-r",out/"wave6-test.apk")
    result=sp.check_output([*adb,"shell","am","instrument","-w",
        "local.pocketchat.wave6/local.pocketchat.Wave6Device"],text=True,timeout=120)
    print(result)
    if "wave6=PASS" not in result:
        raise SystemExit(1)
