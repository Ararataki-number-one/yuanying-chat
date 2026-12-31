#!/usr/bin/env python3
"""Offline four-way APK gate. Rebuild from pinned inputs before comparing."""
from pathlib import Path
import runpy
import re
import struct
import subprocess
import zipfile

shared = runpy.run_path(str(Path(__file__).with_name('prune-glasmio-icons.py')))
check, ROOT, PREFIX = (shared[k] for k in ('check', 'ROOT', 'PREFIX'))
EXPECTED = {f'app-{abi}-{mode}.apk': abi for abi in ('arm64-v8a', 'x86_64')
            for mode in ('debug', 'release-unsigned')}
BAD = re.compile(r'^(?:(?:win32|darwin|linux|freebsd|openbsd|sunos|aix)-[^/]+/|google/protobuf/|DebugProbesKt\.bin$)')
MARKERS = [x.encode(enc) for enc in ('utf-8', 'utf-16le', 'utf-16be')
           for x in ('C:' + chr(92) + 'Users' + chr(92), 'C:' + '/Users/',
                     'roxy-rust-' + 'github', 'runner' + 'admin', '/' + 'Users/')]


def privacy(stream, name):
    tail = b''
    while chunk := stream.read(1024 * 1024):
        data = tail + chunk
        check(not any(x in data for x in MARKERS), f'privacy marker in {name}')
        tail = data[-128:]


def elf(stream, name, abi):
    head = stream.read(64)
    check(head[:6] == b'\x7fELF\x02\x01' and struct.unpack_from('<HH', head, 16) ==
          (3, 183 if abi == 'arm64-v8a' else 62), 'bad ELF ' + name)
    off = struct.unpack_from('<Q', head, 32)[0]
    size, count = struct.unpack_from('<HH', head, 54)
    check(size == 56 and 0 < count < 4096, name)
    stream.seek(off)
    loads = 0
    for _ in range(count):
        kind, flags, offset, va, _, _, _, align = struct.unpack('<II6Q', stream.read(size))
        if kind == 1:
            loads += 1
            check(align >= 16384 and align & (align-1) == 0 and (offset-va) % align == 0
                  and flags & 3 != 3, 'bad LOAD ' + name)
            if name.endswith('/libpocket_core.so'):
                check(align == 16384, name)
    check(loads == 4 if name.endswith('/libpocket_core.so') else loads > 0, name)


def audit(z, abi, release):
    names = {i.filename for i in z.infolist() if not i.is_dir()}
    check(not any(BAD.match(n) for n in names), 'desktop resources remain')
    check(any(n.startswith('assets/licenses/') for n in names), 'licenses missing')
    check(z.getinfo('assets/Mihomo-GPL-3.0.txt').file_size > 0, 'missing GPL')
    libs = {n for n in names if n.startswith('lib/') and n.endswith('.so')}
    prefix = 'lib/' + abi + '/'
    check(all(n.startswith(prefix) for n in libs), 'mixed ABI')
    for lib in ('iroh_ffi', 'jnidispatch', 'pocket_core', 'mihomo', 'cef'):
        check(prefix + 'lib' + lib + '.so' in libs, 'missing ' + lib)
    for n in sorted(libs):
        with z.open(n) as stream:
            elf(stream, n, abi)
        if n.endswith(('/libpocket_core.so', '/libmihomo.so')):
            check(z.read(n) == (ROOT / 'app/src/main/jniLibs' / abi / Path(n).name).read_bytes(), n)
    if release:
        for suffix, magic in (('prof', b'pro\0'), ('profm', b'prm\0')):
            data = z.read('assets/dexopt/baseline.' + suffix)
            check(len(data) > 8 and data.startswith(magic), suffix)
    for n in sorted(names):
        with z.open(n) as stream:
            privacy(stream, n)


def verify(path, reference, requested, zipalign):
    with zipfile.ZipFile(path) as z:
        check(len(z.namelist()) == len(set(z.namelist())), 'duplicate APK entry')
        actual = {n[len(PREFIX):]:z.read(n) for n in z.namelist()
                  if n.startswith(PREFIX) and not n.endswith('/')}
        shared['validate'](actual, requested)
        check(actual == reference, 'altered assets ' + path.name)
        if zipalign:
            audit(z, EXPECTED[path.name], 'release' in path.name)
            subprocess.run([str(zipalign), '-c', '-P', '16', '4', str(path)], check=True)
    print(path.name, len(requested), 'static names, 0 missing, 1 shard, byte-identical')


if __name__ == '__main__':
    parser = shared['parser']()
    parser.add_argument('--zipalign', type=Path, help='also run native, resource and privacy checks')
    parser.add_argument('archives', type=Path, nargs='*')
    args = parser.parse_args()
    paths = args.archives or sorted((ROOT / 'app/build/outputs/apk').glob('*/*.apk'))
    check(len(paths) == 4 and {p.name for p in paths} == EXPECTED.keys() and
          len({p.resolve() for p in paths}) == 4, 'need all four distinct APK paths')
    expected, required, sources = shared['build'](args.gradle_home)
    check({p.name for p in args.out.iterdir()} == expected.keys(), 'stale generated files')
    generated = {name:(args.out / name).read_bytes() for name in expected}
    check(expected == generated, 'generated files differ from clean rebuild')
    for path in paths:
        verify(path, generated, required, args.zipalign)
