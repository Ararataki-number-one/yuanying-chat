#!/usr/bin/env python3
"""Offline GSFC1 subset for the reviewed Glasmio Android artifacts."""
import argparse
import gzip
import hashlib
import io
import json
import os
from pathlib import Path
import re
import struct
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PREFIX = 'assets/glasmio/sfcompose/'
OUT = ROOT / 'app/build/stage2/glasmio/sfcompose'
INDEX = 'symbols/index.json'
FILL = 'symbols/fill-images/index.json'
LIMIT = 3_000_000
SHA = {'core': 'ddc07cc79a0a2666f0a1791e2532a5453aac9f96cea548f899f252b7f230a3ee',
 'glass': '786f1fdde28bd2c650b66b7b8684aaf1a8b8af93f70e7de582cc0465e350bed4',
 'icons': '3990a254b8830e3d9397765680dd999996c9138444040908cfb63a5c6ed7d2bc',
 'preference': 'eb238f47a49278b6f5a7016b9e60c072c1c1ff0f8658d76127bf6a67756ec417',
 'scaffold': '45b2f97211fe4908fcf1c26a42ec6a9c4c1e09cde908820b7ebde57a2cf06961',
 'ui': '2ea33836c4e95197d641f0080d7588163bfea453acd1ebf4a79536dcef84baac'}
ENUM = {'ArrowClockwise': 'arrow.clockwise',
 'BackwardFilled': 'backward.fill',
 'ChevronBack': 'chevron.left',
 'Clock': 'clock',
 'ClockFilled': 'clock.fill',
 'Close': 'xmark',
 'Cloud': 'icloud',
 'CloudFilled': 'icloud.fill',
 'Download': 'arrow.down.circle',
 'DownloadFilled': 'arrow.down.circle.fill',
 'Ellipsis': 'ellipsis',
 'ForwardFilled': 'forward.fill',
 'Gearshape': 'gearshape',
 'Heart': 'heart',
 'House': 'house',
 'HouseFilled': 'house.fill',
 'InfoCircle': 'info.circle',
 'Layers': 'square.3.layers.3d',
 'Microphone': 'mic',
 'MusicHouse': 'music.house',
 'MusicHouseFilled': 'music.house.fill',
 'MusicNote': 'music.note',
 'MusicNoteList': 'music.note.list',
 'MusicNoteSquareStackFilled': 'music.note.square.stack.fill',
 'PauseFilled': 'pause.fill',
 'PersonFilled': 'person.fill',
 'PlayFilled': 'play.fill',
 'RadioFilled': 'radio.fill',
 'RadioWaves': 'dot.radiowaves.left.and.right',
 'Safari': 'safari',
 'SafariFilled': 'safari.fill',
 'Search': 'magnifyingglass',
 'Settings': 'gear',
 'Sparkles': 'sparkles',
 'SquareStack': 'square.stack',
 'SquareStackFilled': 'square.stack.fill',
 'Star': 'star',
 'StarFilled': 'star.fill',
 'Warning': 'exclamationmark.triangle',
 'Waveform': 'waveform'}
CHOICES = set("""bookmark clock externaldrive safari globe sparkles checkmark document circle
link folder qrcode trash plus network ellipsis command xmark desktopcomputer touchid
house magnifyingglass shield gearshape translate key star checklist cpu shuffle eye""".split())
EXTRA = set("""house house.fill chevron.left chevron.right arrow.left arrow.right arrow.clockwise
magnifyingglass plus minus xmark checkmark ellipsis trash pencil square.and.arrow.up
square.and.arrow.down doc doc.on.doc folder folder.fill bookmark star heart clock
gearshape person person.fill bell camera photo mic play.fill pause.fill iphone ipad
desktopcomputer laptopcomputer wifi network globe link cloud arrow.down.circle lock
lock.open key shield eye eye.slash qrcode""".split())


def check(ok, message):
    if not ok:
        raise ValueError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def libraries(home):
    base = home / 'caches/modules-2/files-2.1/io.github.neoruaa.glasmio'
    result = {}
    for key, digest in SHA.items():
        module = 'glasmio-' + key
        paths = sorted(base.glob(f'{module}/0.1.7/*/{module}-0.1.7.aar'))
        check(paths and all(sha(p.read_bytes()) == digest for p in paths),
              f'Missing or unreviewed {module} 0.1.7, expected SHA256 {digest}')
        result[key] = paths[0]
    return result


def constants(data):
    check(data[:4] == bytes.fromhex('cafebabe'), 'invalid class')
    def pair(pos):
        return struct.unpack_from('>H', data, pos)[0]
    pool = {}
    i, pos = 1, 10
    while i < pair(8):
        t = data[pos]
        pos += 1
        if t == 1:
            n = pair(pos)
            pos += 2
            pool[i] = data[pos:pos+n].decode('utf8', 'replace')
        else:
            n = {3:4, 4:4, 5:8, 6:8, 7:2, 8:2, 9:4, 10:4, 11:4, 12:4,
                 15:3, 16:2, 17:4, 18:4, 19:2, 20:2}[t]
            pool[i] = (t, pair(pos), pair(pos+2) if n == 4 else None)
            i += int(t in (5, 6))
        pos += n
        i += 1
    for item in pool.values():
        if isinstance(item, str):
            continue
        tag, a, b = item
        if tag == 8:
            yield pool[a]
        if tag == 9 and pool[pool[a][1]] == 'io/github/neoruaa/glasmio/icons/SfSymbol':
            yield ENUM[pool[pool[b][1]]]


def references(aars, aliases):
    result = {}
    for module, path in aars.items():
        hits = set()
        with zipfile.ZipFile(path) as aar:
            for name in aar.namelist():
                if name != 'classes.jar' and not (name.startswith('libs/') and name.endswith('.jar')):
                    continue
                with zipfile.ZipFile(io.BytesIO(aar.read(name))) as jar:
                    for f in jar.namelist():
                        if not f.endswith('.class') or 'SfSymbolCatalog' in f:
                            continue
                        if module == 'icons' and f.endswith('/SfSymbol.class'):
                            continue
                        hits.update(aliases.keys() & set(constants(jar.read(f))))
        result[module] = hits
    return result


def required(aliases):
    src = ROOT / 'app/src'
    main = src / 'main'
    files = sorted(p for p in src.rglob('*') if p.suffix in ('.java', '.kt')
                   and not p.relative_to(src).parts[0].startswith(('androidTest', 'test', 'testFixtures')))
    check(files, 'no sources')
    manifest = ET.parse(main / 'AndroidManifest.xml')
    ids = {p.get('{http://schemas.android.com/apk/res/android}name')
           for p in manifest.findall('./queries/package')} | {'network.add', 'network.more'}
    app = set()
    for path in files:
        s = path.read_text('utf-8')
        literals = set(re.findall(r'"([^"\r\n]*)"', s))
        # A separate pass catches adjacent empty strings and Kotlin raw strings.
        literals.update(re.findall(r'"([a-z0-9_.-]+)"', s))
        for left, right in re.findall(r'"([a-z0-9_.-]+)"\s*\+\s*"([a-z0-9_.-]+)"', s):
            literals.add(left + right)
        app.update(aliases.keys() & literals)
        app.update(literals & CHOICES)
        if path.suffix == '.kt' and path.is_relative_to(main):
            app.update(set(re.findall(r'"([a-z0-9]+(?:\.[a-z0-9]+)+)"', s)) - ids)
        app.update(re.findall(r'(?:\b(?:SfIcon|GlasmioIcon|headerIcon|SettingIcon|Tool|ExtensionSlot|Entry)\s*\(|\bsystemName\s*=)\s*"([^"\n]+)"', s))
        for k in re.findall(r'\bSfSymbol\s*\.\s*(\w+)', s):
            if k in ('entries', 'values', 'valueOf'):
                app.update(ENUM.values())
            else:
                app.add(ENUM[k])
        if re.search(r'import\s+[^\n]*SfSymbol\.\*', s):
            app.update(ENUM.values())
    extra = ROOT / 'tools/glasmio-dynamic-names.txt'
    if extra.exists():
        app.update(line.strip() for line in extra.read_text('utf-8-sig').splitlines()
                   if line.strip() and not line.strip().startswith('#'))
    check(app, 'no app symbols')
    plugins = set()
    mirror = main / 'assets/plugins-mirror'
    paths = sorted((ROOT / 'plugins').glob('*.pcplugin'))
    check(len(paths) == 9 and {p.name for p in paths} == {p.name for p in mirror.glob('*.pcplugin')},
          'plugin inventory')
    for path in paths:
        check(path.read_bytes() == (mirror / path.name).read_bytes(), path.name)
        plugins.add(json.loads(path.read_text('utf-8'))['iconSymbol'])
    return app, plugins


def unpack(files):
    rows = gzip.decompress(files['names.sfc']).decode().splitlines()
    aliases = {}
    for row in rows:
        fields = row.split('\t')
        check(len(fields) in (1, 2) and all(fields) and fields[0] not in aliases, row)
        aliases[fields[0]] = fields[-1]
    header, *lines = gzip.decompress(files['index.sfc']).decode().splitlines()
    check(header == 'GSFC1', 'bad magic')
    slices, offsets = {}, {}
    for line in lines:
        path, shard, start, size = line.split('\t')
        check(re.fullmatch(r'0|[1-9][0-9]*', shard) and start.isdecimal() and size.isdecimal(), line)
        name = shard + '.sfc'
        start, size = int(start), int(size)
        end = start + size
        check(path not in slices and start == offsets.get(name, 0) and size > 0 and
              end <= len(files[name]), 'duplicate or invalid slice ' + line)
        slices[path] = files[name][start:end]
        offsets[name] = end
    check(set(files) == set(offsets) | {'index.sfc', 'names.sfc'}, 'unexpected files')
    check(all(len(files[k]) == v for k, v in offsets.items()), 'unindexed bytes')
    idx = document(slices, INDEX)
    names = idx['symbols']
    check(idx['formatVersion'] == 1 and len(names) == len(set(names)) and
          set(names) == set(aliases.values()) and all(aliases[n] == n for n in names),
          'canonical names disagree')
    check({f'symbols/{n}.json' for n in names} <= slices.keys(), 'missing canonical slice')
    return aliases, slices, idx


def document(slices, path):
    return json.loads(gzip.decompress(slices[path]))


def closure(slices, idx, roots):
    selection = idx['resourceSelectionAsset']
    rules = document(slices, selection)
    check(rules['source']['carSha256'] == idx['source']['sourceCarSha256'], 'source mismatch')
    keep = {INDEX, FILL, selection}
    for entry in document(slices, FILL)['images']:
        path = entry['asset']
        check(slices[path].startswith(b'\x89PNG\r\n\x1a\n') and sha(slices[path]) == entry['sha256'], path)
        keep.add(path)
    names = set(roots)
    todo = list(names)
    while todo:
        name = todo.pop()
        rtl = rules['rightToLeftNames'].get(name)
        if rtl and rtl not in names:
            names.add(rtl)
            todo.append(rtl)
        base = f'symbols/{name}.json'
        primary = document(slices, base)
        default = primary.get('systemVariantId')
        pending = [(base, default)]
        seen = set()
        while pending:
            path, wanted = pending.pop()
            if (path, wanted) in seen:
                continue
            seen.add((path, wanted))
            glyph = primary if path == base else document(slices, path)
            check(glyph['name'] == name and glyph['layerTree'] and glyph['scales'] and
                  glyph.get('systemVariantId') == wanted, 'glyph mismatch ' + path)
            keep.add(path)
            for v in glyph.get('systemVariants', []):
                pending.append((v.get('asset') or base, v['id']))
    return names, keep


def compress(data):
    buf = io.BytesIO()
    with gzip.GzipFile(fileobj=buf, mode='wb', mtime=0, compresslevel=9) as stream:
        stream.write(data)
    return buf.getvalue()


def lines(rows):
    return compress(('\n'.join(rows) + '\n').encode())


def build(home):
    aars = libraries(home)
    with zipfile.ZipFile(aars['icons']) as z:
        files = {n[len(PREFIX):]: z.read(n) for n in z.namelist() if n.startswith(PREFIX) and not n.endswith('/')}
    aliases, slices, idx = unpack(files)
    app, plugins = required(aliases)
    sources = dict(app=app, plugins=plugins, extras=EXTRA, **references(aars, aliases))
    requested = set().union(*sources.values())
    check(requested <= aliases.keys(), f'Unknown icons: {sorted(requested - aliases.keys())}')
    names, keep = closure(slices, idx, {aliases[x] for x in requested})
    idx['symbols'] = sorted(names)
    slices[INDEX] = compress(json.dumps(idx, separators=(',', ':'), ensure_ascii=False).encode())
    data = bytearray()
    records = ['GSFC1']
    for path in sorted(keep, key=lambda p: (p != INDEX, p)):
        records.append(f'{path}\t0\t{len(data)}\t{len(slices[path])}')
        data.extend(slices[path])
    rows = [k if k == v else k + '\t' + v for k, v in sorted(aliases.items()) if v in names]
    result = {'names.sfc': lines(rows), 'index.sfc': lines(records), '0.sfc': bytes(data)}
    print('SFCompose candidate:', sum(map(len, result.values())), 'bytes for', len(names), 'canonical names')
    validate(result, requested)
    print({k:len(v) for k,v in sources.items()}, len(names), 'canonical,', len(keep),
          'slices,', sum(map(len, result.values())), 'bytes')
    return result, requested, sources


def validate(files, requested):
    check(set(files) == {'0.sfc', 'index.sfc', 'names.sfc'}, 'expected exactly one data shard')
    check(sum(map(len, files.values())) < LIMIT, 'SFCompose exceeds budget')
    aliases, slices, idx = unpack(files)
    check(requested <= aliases.keys(), 'missing requested names')
    names, keep = closure(slices, idx, {aliases[n] for n in requested})
    check(names == set(aliases.values()) and keep == slices.keys(), 'closure mismatch')


def parser():
    p = argparse.ArgumentParser()
    p.add_argument('--gradle-home', type=Path, default=Path(os.environ.get('GRADLE_USER_HOME', ROOT.parent / 'gradle-home-c')))
    p.add_argument('--out', type=Path, default=OUT)
    return p


if __name__ == '__main__':
    args = parser().parse_args()
    files, requested, sources = build(args.gradle_home)
    args.out.mkdir(parents=True, exist_ok=True)
    check(all(p.name in files and not p.is_symlink() for p in args.out.iterdir()), 'use a dedicated empty output')
    for name, data in files.items():
        (args.out / name).write_bytes(data)
    report = ROOT / 'app/build/reports/stage2-icons.json'
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text(json.dumps({k:sorted(v) for k,v in sources.items()}, indent=2) + '\n', encoding='utf8')
