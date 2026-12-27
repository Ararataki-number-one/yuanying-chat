"""Offline source, mirror, privacy and APK budgets pinned to Wave 3."""
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = Path("app/src/main")
LOCK = json.loads((ROOT / "tools/contracts/wave3.json").read_text(encoding="utf-8"))


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def check_static(paths):
    frozen = LOCK["protected"]
    for name, expected in frozen.items():
        if name == "BrowserActivity.slots":
            text = (MAIN / "java/local/pocketchat/BrowserActivity.java").read_text(encoding="utf-8")
            data = text[text.index("  int profileSlot()"):text.index("  static boolean open(")].encode()
        else:
            data = Path(name).read_bytes()
            if name.endswith((".java", ".kt", ".xml")):
                data = data.replace(b"\r\n", b"\n")
        require(sha(data) == expected, "Wave 3 contract drift: " + name)
    pkgs = {p for p in frozen if p.endswith(".pcplugin")}
    mirror = MAIN / "assets/plugins-mirror"
    require(len(pkgs) == 9, "expected nine official plugins")
    both = pkgs | {(mirror / Path(p).name).as_posix() for p in pkgs}
    require({p for p in paths if p.endswith(".pcplugin")} == both, "plugin inventory changed")
    for name in pkgs | {"plugins/catalog.json"}:
        data = Path(name).read_bytes()
        if name in pkgs:
            require(0 < len(data) < 4096, "plugin size: " + name)
        require(data == (mirror / Path(name).name).read_bytes(), "plugin mirror: " + name)
    abis = {"arm64-v8a", "x86_64"}
    libs = {(MAIN / "jniLibs" / abi / f"lib{lib}.so").as_posix()
            for abi in abis for lib in ("mihomo", "pocket_core")}
    require({p for p in paths if p.endswith(".so")} == libs, "unexpected native inventory")
    checks = json.loads(Path("app/rust-core-checksums.json").read_text(encoding="utf-8"))["binaries"]
    require(set(checks) == abis, "unexpected Rust ABIs")
    for abi in abis:
        data = (MAIN / "jniLibs" / abi / "libpocket_core.so").read_bytes()
        require(checks[abi] == dict(file=abi + "/libpocket_core.so", bytes=len(data), sha256=sha(data)),
                "Rust digest mismatch " + abi)
    for folder in ("downloads", "extensions"):
        sources = list((MAIN / "kotlin/local/pocketchat/compose" / folder).rglob("*.kt"))
        require(sources, "missing screen components: " + folder)
        for path in sources:
            require(len(path.read_text(encoding="utf-8").splitlines()) <= 500, f"component over 500 lines: {path}")
    print("Wave 3 locks OK: 8 slots, Manifest, network, tab policy, Dock, 9 plugins + mirrors, 4 native libs")


def check_privacy(paths):
    names = ["C:" + sep + "Users" + sep for sep in ("\\", "/")] + ["roxy-rust-" + "github"]
    args = ["git", "grep", "-a", "-l", "-F"]
    for name in names:
        args.extend(["-e", name])
    result = subprocess.run(args + ["--"], stdout=subprocess.PIPE)
    require(result.returncode == 1, "git grep privacy failure " + result.stdout.decode(errors="replace"))
    encodings = ("utf-8", "utf-16le", "utf-16be")
    markers = [name.encode(enc) for enc in encodings for name in names]
    user = getpass.getuser()
    home = [str(Path.home()), Path.home().as_posix()]
    if os.name == "nt":
        markers.extend(name.encode(enc) for enc in encodings for name in home)
    user_bytes = [user.encode(enc) for enc in encodings]
    for path in sorted(paths):
        data = Path(path).read_bytes()
        needles = markers + user_bytes if path.endswith("/libpocket_core.so") else markers
        require(not any(x in data for x in needles), "private path found in " + path)
    print(f"Privacy OK: git grep -a and {len(paths)} files, UTF-8/UTF-16LE/UTF-16BE, 0 hits")


def check_apks(files):
    budgets = LOCK["bytes"]
    require(len(files) == 4 and {f.name for f in files} == set(budgets), "need both ABIs and variants")
    profiles = Path("app/build/intermediates/r8_art_profile/release")
    seeds = {s for s in (MAIN / "baseline-prof.txt").read_text(encoding="utf-8").splitlines() if s and not s.startswith("#")}
    expanded = (profiles / "expandReleaseArtProfileWildcards/baseline-prof.txt").read_text(encoding="utf-8").splitlines()
    rewritten = (profiles / "minifyReleaseWithR8/baseline-prof.txt").read_text(encoding="utf-8")
    require(len(seeds) >= 16 and seeds.issubset(expanded), "missing hot path during Baseline Profile expansion")
    for owner in ("PocketApplication", "BrandLaunchActivity", "WindowHomeActivity",
                  "BrowserActivity", "SyncedBrowserActivity"):
        require(f"Llocal/pocketchat/{owner};->onCreate(" in rewritten, "R8 profile entry lost: " + owner)
    report = {}
    for path in files:
        with zipfile.ZipFile(path) as z:
            entries = z.infolist()
            sizes = dict(apk=path.stat().st_size,
                         dex=sum(i.file_size for i in entries if re.fullmatch(r"classes\d*\.dex", i.filename)),
                         assets=sum(i.compress_size for i in entries if i.filename.startswith("assets/")),
                         native=sum(i.compress_size for i in entries if i.filename.endswith(".so")))
            before = budgets[path.name]
            change = {k: sizes[k] - before[k] for k in sizes}
            if "release" in path.name:
                require(200 * change["apk"] <= before["apk"], "release growth over 0.5% " + path.name)
                for suffix, magic in (("prof", b"pro\0"), ("profm", b"prm\0")):
                    profile = z.read("assets/dexopt/baseline." + suffix)
                    require(len(profile) > 8 and profile.startswith(magic), "invalid baseline." + suffix)
                    sizes[suffix] = len(profile)
            for file in (MAIN / "assets/plugins-mirror").iterdir():
                if file.is_file():
                    require(z.read("assets/plugins-mirror/" + file.name) == file.read_bytes(), "APK mirror mismatch")
            report[path.name] = dict(bytes=sizes, delta=change)
            print(path.name, sizes, "delta", change)
    out = Path("app/build/reports/wave4-size.json")
    out.parent.mkdir(exist_ok=True, parents=True)
    out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    files = [Path(arg).resolve() for arg in sys.argv[1:]]
    os.chdir(ROOT)
    paths = set(subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"]).decode().split("\0")) - {""}
    check_static(paths)
    check_privacy(paths)
    if files:
        check_apks(files)
