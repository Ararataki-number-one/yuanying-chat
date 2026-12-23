"""Exercise the production preview controller against real, disposable JVM children."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument("--java-home", required=True, type=Path)
parser.add_argument("--json-jar", required=True, type=Path)
args = parser.parse_args()
here = Path(__file__).resolve().parent
source = here.parents[1] / "app/src/main/java/local/pocketchat"
java = args.java_home.resolve() / "bin"
jar = args.json_jar.resolve()
production = ["SubscriptionPreviewCore", "SubscriptionTask", "SubscriptionFetchPolicy", "PocketRustCore",
              "NetworkRoutePolicy", "Sha256", "J"]
with tempfile.TemporaryDirectory(prefix="preview-host-") as temp:
    subprocess.run([java / "javac", "-encoding", "UTF-8", "-cp", jar, "-d", temp,
                    *(source / (name + ".java") for name in production),
                    here / "PreviewHost.java"], check=True, timeout=45)
    subprocess.run([java / "java", "-cp", temp + os.pathsep + str(jar),
                    "local.pocketchat.PreviewHost", temp], check=True, timeout=60)
