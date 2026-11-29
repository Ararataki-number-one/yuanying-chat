"""Verify a single-kernel PocketChat APK against its package and manifest contract."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from zipfile import ZipFile

from gecko.verify_portrait_apk import NS, ROOT, activity_records, checked, dex_declares, dump


def verify(apk, aapt2, abi, debug):
    package = "local.pocketchat.debug" if debug else "local.pocketchat"
    badging = dump(aapt2, "badging", apk)
    package_line = next(line for line in badging.splitlines() if line.startswith("package: "))
    checked(f"name='{package}'" in package_line and " split=" not in package_line,
            "Expected a standalone PocketChat APK with package " + package)
    checked(("application-debuggable" in badging) == debug, "APK debug flag differs")
    version = re.search(r"versionCode='(\d+)' versionName='([^']+)'", package_line)
    checked(version is not None, "APK package version is missing")

    manifest = dump(aapt2, "xmltree", "--file", "AndroidManifest.xml", apk)
    checked(not re.search(r"org\.mozilla\.|com\.cefrium\.|GeckoEnvironmentServices|"
                          r"ProfileChatService|ChromiumModule|CHROMIUM_DELIVERY", manifest),
            "A retired engine or service is registered in the APK manifest")
    declared = ET.parse(ROOT / "app/src/main/AndroidManifest.xml")
    expected = {item.get(NS + "name") for item in declared.findall("application/activity")}
    activities = activity_records(manifest)
    checked(len(activities) == len(expected) and {item["name"] for item in activities} == expected,
            "APK activity set differs from the application manifest")
    for item in activities:
        checked(item["tag"] == "activity" and int(item.get("screenOrientation", "-1"), 0) == 1,
                "APK activity is not locked to portrait: " + item["name"])

    with ZipFile(apk) as archive:
        files = archive.namelist()
        checked(len(files) == len(set(files)), "APK contains duplicate ZIP entries")
        checked(not any(path.startswith(("assets/gecko/", "assets/+com.cefrium+"))
                        or Path(path).name in {"libxul.so", "libmozglue.so", "libcef.so"} for path in files),
                "APK contains a retired browser SDK asset or library")
        libs = [path for path in files if re.fullmatch(r"lib/[^/]+/[^/]+\.so", path)]
        checked(f"lib/{abi}/libmihomo.so" in libs and all(path.split("/")[1] == abi for path in libs),
                "APK is missing its network core or contains a different ABI")
        dex_files = [archive.read(path) for path in files if re.fullmatch(r"classes\d*\.dex", path)]
        checked(all(b"Lorg/mozilla/geckoview/" not in dex and b"Lcom/cefrium/" not in dex for dex in dex_files),
                "APK DEX contains a retired browser SDK")
        checked(any(dex_declares(dex, b"Llocal/pocketchat/BrowserActivity;") for dex in dex_files)
                and any(b"Landroid/webkit/WebView;\0" in dex for dex in dex_files),
                "APK is missing the Android WebView browser")

    with apk.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    return {"package": package, "versionCode": int(version[1]), "versionName": version[2],
            "abi": abi, "engine": "android-system-webview",
            "portraitActivities": len(activities), "sha256": digest}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--aapt2", type=Path, required=True)
    parser.add_argument("--abi", choices=("arm64-v8a", "x86_64"), required=True)
    parser.add_argument("--debug", action="store_true")
    args = parser.parse_args()
    print(json.dumps(verify(args.apk, args.aapt2, args.abi, args.debug)))
