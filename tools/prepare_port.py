#!/usr/bin/env python3
"""Create an isolated, buildable Fabric source tree; never edit the 26.3 checkout."""
import argparse
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[1]
TARGETS = {'26.1': '0.145.1+26.1', '26.2': '0.161.2+26.2'}
INPUTS = ('src', 'gradle', 'gradlew', 'gradlew.bat', 'build.gradle',
          'settings.gradle', 'gradle.properties', 'LICENSE')


def properties(folder):
    lines = (folder / 'gradle.properties').read_text(encoding='utf-8').splitlines()
    return dict(line.strip().split('=', 1) for line in lines
                if '=' in line and not line.lstrip().startswith(('#', '!')))


def check(folder, target, version, api):
    p = properties(folder)
    manifest = json.loads((folder / 'src/main/resources/fabric.mod.json').read_bytes())
    expected = {'minecraft_version': target, 'version': version, 'fabric_api_version': api}
    for key, value in expected.items():
        if p.get(key) != value:
            raise SystemExit(f'{folder.name}: expected {key}={value}, got {p.get(key)}')
    if (manifest['id'] != 'twinly' or manifest['version'] != '${version}'
            or manifest['depends']['minecraft'] != target
            or manifest['depends']['fabricloader'] != '>=' + p['loader_version']
            or manifest['depends']['java'] != '>=25'):
        raise SystemExit(f'Unexpected fabric.mod.json for {target}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('target', choices=TARGETS)
    parser.add_argument('--out', type=Path, help='New directory; never overwritten')
    args = parser.parse_args()
    p = properties(ROOT)
    check(ROOT, '26.3', p['version'], p['fabric_api_version'])
    if '+' in p['version'] or not p['fabric_api_version'].endswith('+26.3'):
        parser.error('Start from the common 26.3 source, not a generated port.')
    out = (args.out or ROOT / 'build/ports' / args.target).resolve()
    if out.exists():
        parser.error(f'{out} already exists. Choose a fresh --out directory.')
    if ROOT in out.parents and ROOT / 'build' not in out.parents:
        parser.error('Inside the source tree only build/ subdirectories are allowed.')
    for name in INPUTS:
        src = ROOT / name
        if not src.exists() or src.is_symlink() or (src.is_dir() and any(
                child.is_symlink() for child in src.rglob('*'))):
            parser.error(f'Missing or symlinked build input: {name}')
    script = ROOT / 'tools/ports' / ('port' + args.target.replace('.', '') + '.py')
    if not script.is_file() or script.is_symlink():
        parser.error(f'Missing source overlay: {script}')
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='twinly-', dir=out.parent) as staging:
        tmp = Path(staging)
        for name in INPUTS:
            src = ROOT / name
            (shutil.copytree if src.is_dir() else shutil.copy2)(src, tmp / name)
        subprocess.run([sys.executable, str(script), str(tmp)], check=True)
        check(tmp, args.target, p['version'] + '+' + args.target, TARGETS[args.target])
        shutil.copytree(tmp, out)  # fails if an existing directory appears
    print(f'Prepared Minecraft {args.target}: {out}')
    print('Run gradlew.bat build (Windows) or ./gradlew build (Unix) in that directory.')


if __name__ == '__main__':
    main()
