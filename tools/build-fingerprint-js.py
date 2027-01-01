"""Assemble the ordered fragments of the document-start IIFE, without a JS toolchain."""
import argparse
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
SOURCE = TOOLS / "fingerprint-src"
ASSET = TOOLS.parent / "app/src/main/assets/chromium-fingerprint.js"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify the checked-in asset without writing it")
    args = parser.parse_args()
    parts = sorted(SOURCE.glob("*.js"))
    if not parts:
        parser.error("missing fingerprint sources")
    data = b"\n".join(p.read_bytes().replace(b"\r\n", b"\n") for p in parts)
    if len(data) > 124_000:
        parser.error(f"asset exceeds 124000 bytes ({len(data)})")
    if args.check:
        if not ASSET.is_file() or ASSET.read_bytes() != data:
            parser.error("stale asset, run python tools/build-fingerprint-js.py")
    else:
        ASSET.write_bytes(data)
    print(f"{ASSET.name} OK ({len(parts)} parts, {len(data)} bytes)")


if __name__ == "__main__":
    main()
