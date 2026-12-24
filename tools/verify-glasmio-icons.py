#!/usr/bin/env python3
"""Check Compose SF Symbols against actual Glasmio SFCompose payloads, offline."""
import argparse
import gzip
import json
import re
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = 'assets/glasmio/sfcompose/'
# Checked against SfSymbol.<clinit> in the 0.1.7 icons AAR. An unreviewed enum fails closed.
ENUM = {
    'SquareStack': 'square.stack', 'SquareStackFilled': 'square.stack.fill',
    'RadioWaves': 'dot.radiowaves.left.and.right', 'Download': 'arrow.down.circle',
    'DownloadFilled': 'arrow.down.circle.fill', 'Search': 'magnifyingglass', 'Gearshape': 'gearshape',
}
# Single-word string choices passed through local functions (the rest contain a dot).
CHOICES = {'bookmark', 'clock', 'externaldrive', 'safari', 'globe', 'sparkles', 'checkmark', 'document', 'circle',
           'link', 'folder', 'qrcode', 'trash', 'plus', 'network', 'ellipsis', 'command', 'xmark'}


def required():
    files = sorted((ROOT / 'app/src/main/kotlin').rglob('*.kt'))
    src = '\n'.join(p.read_text(encoding='utf-8') for p in files)
    literals = set(re.findall(r'"([a-z0-9]+(?:\.[a-z0-9]+)*)"', src))
    # Include variable-based icon branches. The two exceptions are stable menu IDs.
    names = {s for s in literals if '.' in s or s in CHOICES} - {'network.add', 'network.more'}
    names.update(re.findall(r'(?:SfIcon\(|systemName\s*=\s*|headerIcon\(|SettingIcon\()\s*"([^"]+)"', src))
    names.update(ENUM[key] for key in re.findall(r'\bSfSymbol\.(\w+)', src))
    if not files or not names:
        raise ValueError('No Compose icon usages found')
    return names


def verify(path, names):
    with zipfile.ZipFile(path) as archive:
        def unpack(chunk):
            return gzip.decompress(archive.read(ASSETS + chunk + '.sfc'))

        paths = {s.split('\t')[-1] for s in unpack('names').decode().splitlines()}
        header, *entries = unpack('index').decode().splitlines()
        if header != 'GSFC1':
            raise ValueError('Unexpected SFCompose format')
        chunks = {}
        for line in entries:
            file, chunk, offset, length = line.split('\t')
            name = file.removeprefix('symbols/').removesuffix('.json')
            if name in names:
                chunks.setdefault(chunk, []).append((name, int(offset), int(length)))
        verified = set()
        for chunk, symbols in chunks.items():
            data = archive.read(ASSETS + chunk + '.sfc')
            for name, offset, size in symbols:
                glyph = json.loads(gzip.decompress(data[offset:offset + size]))
                if name in paths and glyph['name'] == name and glyph['layerTree']:
                    verified.add(name)
        if names != verified:
            raise ValueError(f'{path.name}: missing glyphs {sorted(names - verified)}')
        print(f'{path.name}: verified {len(verified)}/{len(names)} Compose symbols in {len(chunks)} chunks')


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('archives', nargs='*', type=Path, help='APK or icons AAR (default: all built APKs)')
    archives = parser.parse_args().archives or sorted((ROOT / 'app/build/outputs/apk').glob('*/*.apk'))
    if not archives:
        parser.error('Build the APKs first')
    symbols = required()
    print(' '.join(sorted(symbols)))
    for artifact in archives:
        verify(artifact, symbols)
