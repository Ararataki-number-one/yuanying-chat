#!/usr/bin/env python3
"""Check Compose SF Symbols against actual Glasmio SFCompose payloads, offline."""
import argparse
import gzip
import hashlib
import io
import json
import os
import re
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = 'assets/glasmio/sfcompose/'
# Checked against SfSymbol.<clinit> in the 0.1.7 icons AAR. An unreviewed enum fails closed.
ENUM = {
    'Safari': 'safari', 'SafariFilled': 'safari.fill', 'Sparkles': 'sparkles',
    'SquareStack': 'square.stack', 'SquareStackFilled': 'square.stack.fill', 'Layers': 'square.3.layers.3d',
    'RadioWaves': 'dot.radiowaves.left.and.right', 'Download': 'arrow.down.circle',
    'DownloadFilled': 'arrow.down.circle.fill', 'Search': 'magnifyingglass',
    'Gearshape': 'gearshape', 'Settings': 'gear',
}
# Single-word string choices passed through local functions (the rest contain a dot).
CHOICES = {'bookmark', 'clock', 'externaldrive', 'safari', 'globe', 'sparkles', 'checkmark', 'document', 'circle',
           'link', 'folder', 'qrcode', 'trash', 'plus', 'network', 'ellipsis', 'command', 'xmark', 'desktopcomputer', 'touchid',
           'house', 'magnifyingglass', 'shield', 'gearshape', 'translate', 'key', 'star', 'checklist', 'cpu', 'shuffle', 'eye'}


def required():
    files = sorted((ROOT / 'app/src/main/kotlin').rglob('*.kt'))
    kotlin = '\n'.join(p.read_text(encoding='utf-8') for p in files)
    java = sorted((ROOT / 'app/src/main/java').rglob('*.java'))
    src = kotlin + '\n' + '\n'.join(p.read_text(encoding='utf-8') for p in java)
    literals = set(re.findall(r'"([a-z0-9]+(?:\.[a-z0-9]+)*)"', kotlin))
    # Include variable-based icon branches. The two exceptions are stable menu IDs.
    names = {s for s in literals if '.' in s or s in CHOICES} - {'network.add', 'network.more'}
    # Android package identifiers in <queries> are also dotted strings. Explicit icon calls
    # below still take precedence, and bundled plugin glyphs must resolve independently.
    manifest = ET.parse(ROOT / 'app/src/main/AndroidManifest.xml')
    names.difference_update(node.get('{http://schemas.android.com/apk/res/android}name')
                            for node in manifest.findall('./queries/package'))
    for plugin in (ROOT / 'app/src/main/assets/plugins-mirror').glob('*.pcplugin'):
        names.add(json.loads(plugin.read_text(encoding='utf-8'))['iconSymbol'])
    names.update(re.findall(r'(?:SfIcon\(|systemName\s*=\s*|headerIcon\(|SettingIcon\(|Tool\(|ExtensionSlot\(|Entry\()\s*"([^"]+)"', src))
    names.update(ENUM[key] for key in re.findall(r'\bSfSymbol\.(\w+)', src))
    if not files or not names:
        raise ValueError('No Compose icon usages found')
    return names


def class_strings(data):
    """Resolve CONSTANT_String entries, including the SfSymbolCatalog initializer."""
    if data[:4] != b'\xca\xfe\xba\xbe':
        raise ValueError("Not a class file")
    utf, strings = {}, []
    i, pos = 1, 10
    while i < int.from_bytes(data[8:10], 'big'):
        tag = data[pos]
        pos += 1
        if tag == 1:
            size = int.from_bytes(data[pos:pos + 2], 'big')
            pos += 2
            utf[i] = data[pos:pos + size].decode('utf8', 'replace')
            pos += size
        else:
            if tag == 8:
                strings.append(int.from_bytes(data[pos:pos + 2], 'big'))
            if tag in (5, 6):
                i += 1
            pos += {3: 4, 4: 4, 5: 8, 6: 8, 7: 2, 8: 2, 9: 4, 10: 4, 11: 4,
                    12: 4, 15: 3, 16: 2, 17: 4, 18: 4, 19: 2, 20: 2}[tag]
        i += 1
    return {utf[n] for n in strings}


def libraries(home):
    base = home / 'caches/modules-2/files-2.1/io.github.neoruaa.glasmio'
    aars = {}
    for module in ('ui', 'scaffold', 'preference', 'glass', 'core', 'icons'):
        hits = list(base.glob(f'glasmio-{module}/0.1.7/*/glasmio-{module}-0.1.7.aar'))
        if len(hits) != 1:
            raise ValueError(f'Expected one cached {module} 0.1.7 AAR in {base}')
        aars[module] = hits[0]
    return aars


def catalog(archive):
    lines = gzip.decompress(archive.read(ASSETS + 'names.sfc')).decode().splitlines()
    return {line.split('\t')[0]: line.split('\t')[-1] for line in lines}


def references(aars, aliases):
    internal = set()
    for module, path in aars.items():
        with zipfile.ZipFile(path) as archive, zipfile.ZipFile(io.BytesIO(archive.read('classes.jar'))) as jar:
            hits = set()
            for entry in jar.namelist():
                if entry.endswith('.class'):
                    hits.update(class_strings(jar.read(entry)) & aliases.keys())
            internal.update(hits)
            print(f'{module}: {len(hits)} catalog-matching string constants')
    return internal


def verify(archive, app, internal, aliases):
    # Verify all dynamic names, not just literals found in either codebase.
    names = set(aliases.values())
    missing = (app | internal) - aliases.keys()
    if missing:
        raise ValueError(f'Unknown symbol names: {sorted(missing)}')
    header, *records = gzip.decompress(archive.read(ASSETS + 'index.sfc')).decode().splitlines()
    if header != 'GSFC1':
        raise ValueError('Unexpected SFCompose format')
    chunks = {}
    for record in records:
        file, chunk, offset, size = record.split('\t')
        chunks.setdefault(chunk, []).append((file, int(offset), int(size)))
    verified, internal_chunks = set(), set()
    canonical = {aliases[x] for x in internal}
    variants, requested = {}, set()
    catalog_index = set()
    for chunk, slices in chunks.items():
        data = archive.read(ASSETS + chunk + '.sfc')
        end = 0
        for file, start, size in sorted(slices, key=lambda x: x[1]):
            if start != end or size <= 0 or start + size > len(data):
                raise ValueError(f'Invalid slice: {file}')
            end = start + size
            payload = data[start:end]
            if file.endswith('.png'):
                if not payload.startswith(b'\x89PNG'):
                    raise ValueError(file)
                continue
            obj = json.loads(gzip.decompress(payload))
            name = file.removeprefix('symbols/').removesuffix('.json')
            if file == 'symbols/index.json':
                catalog_index = set(obj['symbols'])
            if file.startswith('symbols/variants/'):
                variants[file.split('/')[-1].split('.')[0]] = chunk
            if name in names:
                if obj['name'] != name or not obj['layerTree'] or name in verified:
                    raise ValueError(f'Invalid glyph: {file}')
                verified.add(name)
                if name in canonical:
                    internal_chunks.add(chunk)
                    requested.update(v['id'] for v in obj.get('systemVariants', []))
        if end != len(data):
            raise ValueError(f'Unindexed bytes in shard {chunk}')
    if names != catalog_index:
        raise ValueError('names.sfc and symbols/index.json disagree')
    variant_hits = requested & variants.keys()
    expanded = internal_chunks | {variants[v] for v in variant_hits}
    print(f'AAR variant references: {len(variant_hits)}/{len(variants)} supplemental glyphs, '
          f'{len(expanded)}/{len(chunks)} shards including variants')
    if verified != names:
        raise ValueError(f'Missing glyphs: {sorted(names - verified)}')
    print(f'{len(verified)} canonical glyphs, {len(records)} records, {len(chunks)} shards, '
          f'{len(internal_chunks)} directly referenced by AAR strings before variant resolution')


def hashes(archive):
    assets = {}
    for entry in archive.infolist():
        if entry.filename.startswith(ASSETS) and not entry.is_dir():
            if entry.filename in assets:
                raise ValueError(f'Duplicate asset: {entry.filename}')
            assets[entry.filename] = hashlib.sha256(archive.read(entry)).digest()
    return assets


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--gradle-home', type=Path, default=Path(os.environ.get('GRADLE_USER_HOME', ROOT.parent / 'gradle-home-c')))
    parser.add_argument('archives', nargs='*', type=Path)
    args = parser.parse_args()
    paths = args.archives or sorted((ROOT / 'app/build/outputs/apk').glob('*/*.apk'))
    expected = {f'app-{abi}-{variant}.apk' for abi in ('arm64-v8a', 'x86_64')
                for variant in ('debug', 'release-unsigned')}
    if not args.archives and {p.name for p in paths} != expected:
        parser.error('Expected both debug and unsigned release APKs for arm64-v8a and x86_64')
    aars = libraries(args.gradle_home)
    with zipfile.ZipFile(aars['icons']) as aar:
        aliases = catalog(aar)
        app = required()
        internal = references(aars, aliases)
        verify(aar, app, internal, aliases)
        reference = hashes(aar)
    for path in paths:
        with zipfile.ZipFile(path) as apk:
            if hashes(apk) != reference:
                raise ValueError(f'{path.name}: incomplete or altered SFCompose assets')
            print(f'{path.name}: {len(app)}/{len(app)} app, {len(internal)}/{len(internal)} AAR, '
                  f'{len(aliases)}/{len(aliases)} catalog names, {len(reference)} assets byte-identical, 0 missing')
