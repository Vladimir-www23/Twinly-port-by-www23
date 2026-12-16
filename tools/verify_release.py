#!/usr/bin/env python3
"""Offline package gate for the three release files. No upload, network or game launch.

  python tools/verify_release.py dist/Twinly-*.jar
  python tools/verify_release.py dist/Twinly-*.jar --compare rebuilt/Twinly-*.jar

Run from the common checkout after a clean build and after downloading the release.
--compare verifies byte equality of each complete JAR, including the ZIP container.
Without --compare, this checks package structure, not source/bytecode correspondence.
"""

import argparse
from email.parser import BytesHeaderParser
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import BadZipFile, ZipFile

from prepare_port import ROOT, TARGETS, properties

# The published 1.4.4 artifacts contain the same three Loom-wrapped dependencies
# on all targets. Review these pins explicitly when updating bundled libraries.
NESTED = {
    'MinecraftAuth-5.0.2.jar': '6e86a41365bd163c013d9e5db0e45d3f5579e866cf9d6363209fb58c508a95d3',
    'gson-1.9.2.jar': 'e32f3072d35c107d891ff9bb8afb1aa06349c4bee2a2da478c9acb56f069c949',
    'httpclient-1.9.2.jar': '99ec84fd8c544722e8f0bfe653f8e50a0e577791622a716e0b211e0dde21a6b4',
}
MANIFEST = 'META-INF/MANIFEST.MF'


def require(condition, message):
    if not condition:
        raise ValueError(message)


def assets(paths, version):
    expected = {f'Twinly-{version}-{game}-fabric.jar': game for game in (*TARGETS, '26.3')}
    require(len(paths) == len(expected) and {p.name for p in paths} == set(expected),
            'Expected exactly these release files: ' + ', '.join(expected))
    return {expected[p.name]: p for p in paths}


def verify(jar, tree, game):
    props = properties(tree)
    require(props['minecraft_version'] == game, f'Wrong source target: {game}')
    source = tree / 'src/main'
    resources = source / 'resources'
    metadata = json.loads((resources / 'fabric.mod.json').read_text(encoding='utf-8')
                          .replace('${version}', props['version']))
    nested = {'META-INF/jars/' + k: v for k, v in NESTED.items()}
    metadata['jars'] = [{'file': k} for k in sorted(nested)]
    source_files = {p.relative_to(resources).as_posix(): p
                    for p in resources.rglob('*') if p.is_file()}
    source_files['LICENSE_twinly'] = tree / 'LICENSE'
    java = source / 'java'
    expected_classes = {p.relative_to(java).with_suffix('.class').as_posix()
                        for p in java.rglob('*.java')}

    with ZipFile(jar) as z:
        names = z.namelist()
        require(len(set(names)) == len(names), 'Duplicate ZIP entry')
        files = {n for n in names if not n.endswith('/')}
        classes = {n for n in files if n.endswith('.class')}
        required = set(source_files) | set(nested) | {MANIFEST}
        require(files - classes == required,
                f'Unexpected or missing resources: {sorted((files - classes) ^ required)}')
        require(expected_classes <= classes,
                f'Missing classes: {sorted(expected_classes - classes)}')
        for entry in classes:
            require(entry.startswith('dev/twinly/') and '..' not in entry and '\\' not in entry,
                    f'Unexpected class path: {entry}')
            require(entry in expected_classes or entry.split('$', 1)[0] + '.class' in expected_classes,
                    f'Unexpected top-level class: {entry}')
            require(z.read(entry)[:8] == bytes.fromhex('cafebabe00000045'),
                    f'Expected non-preview Java 25 class: {entry}')
        for name, path in source_files.items():
            if name == 'fabric.mod.json':
                require(json.loads(z.read(name)) == metadata,
                        f'Wrong metadata, target, entrypoints or dependencies for {game}')
            else:
                require(z.read(name) == path.read_bytes(), f'Stale or incorrect resource: {name}')
        for name, digest in nested.items():
            require(hashlib.sha256(z.read(name)).hexdigest() == digest, f'Changed dependency: {name}')
        manifest = BytesHeaderParser().parsebytes(z.read(MANIFEST))
        for key, value in {'Manifest-Version': '1.0', 'Fabric-Mapping-Namespace': 'official',
                           'Fabric-Minecraft-Version': game,
                           'Fabric-Loader-Version': props['loader_version']}.items():
            require(manifest.get_all(key) == [value], f'Invalid manifest: {key}')
        for name in metadata['mixins']:
            mixins = json.loads(z.read(name))
            targets = [mixins['package'] + '.' + m for group in ('client', 'mixins', 'server')
                       for m in mixins.get(group, [])]
            if 'plugin' in mixins:
                targets.append(mixins['plugin'])
            for target in targets:
                require(target.replace('.', '/') + '.class' in classes, f'Missing mixin: {target}')
        for entries in metadata['entrypoints'].values():
            for entry in entries:
                require(entry.replace('.', '/') + '.class' in classes, f'Missing entrypoint: {entry}')
        require(metadata['icon'] in files and metadata['accessWidener'] in files,
                'Missing icon or access widener')
    return hashlib.sha256(jar.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('jars', nargs=3, type=Path)
    parser.add_argument('--compare', nargs=3, type=Path, help='Independent rebuild or downloads')
    args = parser.parse_args()
    version = properties(ROOT)['version']
    try:
        inputs = assets(args.jars, version)
        comparison = assets(args.compare, version) if args.compare else None
        checksums = []
        with tempfile.TemporaryDirectory(prefix='twinly-release-') as tmp:
            for game, jar in sorted(inputs.items()):
                tree = ROOT
                if game in TARGETS:
                    tree = Path(tmp) / game
                    subprocess.run([sys.executable, str(ROOT / 'tools/prepare_port.py'), game,
                                    '--out', str(tree)], check=True, stdout=subprocess.DEVNULL)
                digest = verify(jar, tree, game)
                if comparison:
                    other = comparison[game]
                    require(not jar.samefile(other), f'Cannot compare a file to itself: {jar.name}')
                    require(hashlib.sha256(other.read_bytes()).hexdigest() == digest,
                            f'Byte mismatch: {jar.name}')
                checksums.append(f'{digest}  {jar.name}')
        print('\n'.join(checksums))
    except (ValueError, KeyError, OSError, BadZipFile, subprocess.CalledProcessError) as exc:
        parser.exit(1, f'Release verification failed: {exc}\n')


if __name__ == '__main__':
    main()
