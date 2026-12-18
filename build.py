#!/usr/bin/env python3
"""Compile both loader layers from source and verify the release archives offline."""
import argparse
import hashlib
import io
import json
import os
import re
from pathlib import Path, PurePosixPath
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
SRC = ROOT / 'src'
SUPPORT = ROOT / 'build-support'
PLAN = json.loads((SUPPORT / 'release.json').read_text())
NAME = 'reforging-compatibility-26.1.2-' + PLAN['version']


def checksums(text):
    expected = {NAME + '.jar', NAME + '-sources.zip'}
    sums = {}
    for line in text.splitlines():
        sha, _, name = line.partition('  ')
        if name not in expected or name in sums or not re.fullmatch('[a-f0-9]{64}', sha):
            raise ValueError('Malformed or duplicate release checksum')
        sums[name] = sha
    if set(sums) != expected:
        raise ValueError('Expected exactly one binary and one source checksum')
    return sums


SHA = checksums((ROOT / 'SHA256SUMS').read_text(encoding='ascii'))


def digest(data):
    return hashlib.sha256(data).hexdigest()


def archive(files):
    stream = io.BytesIO()
    with zipfile.ZipFile(stream, 'w') as out:
        for name, data in sorted(files.items()):
            info = zipfile.ZipInfo(name, tuple(PLAN['timestamp']))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3
            info.external_attr = 0o644 << 16
            out.writestr(info, data)
    return stream.getvalue()


def tree_files(root, pattern='*'):
    """Keep local filesystem metadata out of both compilation and packaging."""
    for path in root.rglob(pattern):
        if (path.name == '.DS_Store' or path.name.startswith('._') or path.suffix == '.pyc'
                or '__pycache__' in path.relative_to(root).parts):
            continue
        if path.is_file():
            yield path


def read_tree(root, pattern):
    return {f.relative_to(root).as_posix(): f.read_bytes() for f in tree_files(root, pattern)}


# The distribution keeps the paths used by its original build instructions.
SOURCE_PATHS = {
    'README.txt': 'archive/distribution-readme.txt',
    'NOTICE-Clumps-updates.txt': 'docs/notices/NOTICE-Clumps-updates.txt',
    'source-manifest.json': 'build-support/source-manifest.json',
}


def source_path(name):
    member = PurePosixPath(name)
    if (not member.parts or member.as_posix() != name or member.is_absolute()
            or '..' in member.parts or '\\' in name or ':' in name):
        raise ValueError(f'Unsafe source path: {name}')
    first = member.parts[0]
    if name in SOURCE_PATHS:
        path = ROOT / SOURCE_PATHS[name]
    elif first == 'src':
        path = ROOT / member
    elif first.startswith('BUILD-') and len(member.parts) > 1:
        path = ROOT / 'archive/builds' / member
    elif len(member.parts) == 1 and name.startswith('REVISION-') and name.endswith('.txt'):
        path = ROOT / 'archive/revisions' / member
    else:
        raise ValueError(f'Unknown source path: {name}')
    if path.resolve() != path or not path.is_file():
        raise ValueError(f'Missing or redirected source: {name}')
    return path


def source_files(names):
    files = {}
    for name in names:
        if name in files:
            raise ValueError(f'Repeated source path: {name}')
        files[name] = source_path(name).read_bytes()
    return files


def source_archive():
    files = source_files(json.loads((SUPPORT / 'sources.json').read_text()))
    manifest = json.loads(files['source-manifest.json'])
    if manifest['version'] != PLAN['version']:
        raise ValueError('Wrong source version')
    expected = {item['archivePath']: item['sha256'] for item in manifest['sources']}
    actual = {name: digest(data) for name, data in files.items()
              if name.startswith('src/') and name.endswith('.java')}
    sources = {p.relative_to(ROOT).as_posix() for p in tree_files(SRC, '*.java')}
    if (expected != actual or sources != expected.keys()
            or len(expected) != len(manifest['sources']) or len(expected) != manifest['sourceCount']):
        raise ValueError('Implementation sources differ from source-manifest.json')
    return archive(files)


# Only these known, pinned compile inputs may be read from nested archives.
NESTED = {
    'neoforge-26.1.2.130-universal.jar': 'META-INF/jarjar/mixinextras-neoforge-0.5.5.jar',
    'embersquesting-neoforge-26.1-1.12.0.jar': 'META-INF/jarjar/ldlib2-neoforge-26.1-26.1.2.42.jar',
    'dynamicnutrition-neoforge-4.0.0.jar': 'META-INF/monolith/jars/dynamicnutrition-neoforge-26.x-4.0.0.jar',
    'forgified-fabric-api-0.155.3+26.1.2+3.5.10.jar': (
        'META-INF/jarjar/org.sinytra.forgified-fabric-api.fabric-resource-loader-v1-2.0.10+1dfc8f4d4c.jar'
    ),
}


def libraries(roots, temp):
    entries = json.loads((SUPPORT / 'libraries.json').read_text())
    names = {item['name'] for item in entries}
    resolved = {}
    containers = []
    for root in roots:
        if not root.is_dir():
            raise ValueError(f'Expected a directory: {root}')
        for jar in root.rglob('*.jar'):
            if jar.name in NESTED:
                containers.append(jar)
            if jar.name in names and jar.is_file():
                with jar.open('rb') as f:
                    key = (jar.name, hashlib.file_digest(f, 'sha256').hexdigest())
                resolved[key] = jar.resolve()
    keys = [(item['name'], item['sha256']) for item in entries]
    wanted = set(keys) - resolved.keys()
    for jar in containers:
        member = NESTED[jar.name]
        name = Path(member).name
        if name not in {key[0] for key in wanted}:
            continue
        with zipfile.ZipFile(jar) as bundle:
            if member not in bundle.namelist() or bundle.getinfo(member).file_size > 32 * 1024 * 1024:
                continue
            data = bundle.read(member)
        key = (name, digest(data))
        if key in wanted:
            target = temp / name
            target.write_bytes(data)
            resolved[key] = target
            wanted.remove(key)
    missing = [key[0] for key in keys if key not in resolved]
    if missing:
        raise ValueError('Missing or mismatched libraries:\n' + '\n'.join(missing))
    return [resolved[key] for key in keys]


def compile_java(javac, out, cp, files, debug):
    out.mkdir()
    args = ['--release', '25', '-encoding', 'UTF-8', '-proc:none', debug,
            '-cp', os.pathsep.join(map(str, cp)), '-d', str(out), *map(str, files)]
    # A response file also works with a long Windows classpath.
    argfile = out / 'javac.args'
    argfile.write_text('\n'.join(json.dumps(a, ensure_ascii=False) for a in args), encoding='utf-8')
    subprocess.run([javac, '@' + str(argfile)], check=True)
    return read_tree(out, '*.class')


def compile_layer(layer, temp, javac, libs):
    sources = sorted(tree_files(SRC / layer / 'java', '*.java'))
    if layer == 'early':
        sources.extend(sorted(tree_files(SRC / 'templates' / 'java', '*.java')))
    base = temp / layer
    classes = compile_java(javac, base, libs, sources, '-g:none')
    # Preserve the debug settings of each original component. A few inner
    # processors shipped without line tables even when their outer class had them.
    for index, (debug, subset) in enumerate(PLAN['debug'][layer].items()):
        result = compile_java(javac, temp / f'{layer}-{index}', [base, *libs],
                              [SRC / name for name in subset], debug)
        for key, data in result.items():
            if key not in PLAN['withoutDebug']:
                classes[key] = data
    resources = read_tree(SRC / layer / 'resources', '*')
    if layer == 'early':
        classes['reforging/templates/CurrencyFontTemplate.class'] = classes.pop('CurrencyFontTemplate.class')
        resources['reforging-iris-template.bin'] = classes.pop('net/latrox/reforging/iris/IrisBridgeTemplate.class')
    else:
        # The pet registration fragment is already part of neoforge.mods.toml.
        resources.pop('META-INF/reforging-pets.mods.toml')
    if resources.keys() & classes.keys():
        raise ValueError('Resource shadows a compiled class')
    return {**resources, **classes}


def binary(javac, roots):
    with tempfile.TemporaryDirectory() as tmp:
        libs = libraries(roots, Path(tmp))
        outer = compile_layer('early', Path(tmp), javac, libs)
        runtime = compile_layer('runtime', Path(tmp), javac, libs)
    [module] = json.loads(outer['META-INF/jarjar/metadata.json'])['jars']
    if module['version']['artifactVersion'] != PLAN['version']:
        raise ValueError('Embedded module version mismatch')
    outer[module['path']] = archive(runtime)
    return archive(outer)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['sources', 'release', 'dev', 'verify'])
    parser.add_argument('--libs', type=Path, action='append', help='Library directory, repeatable')
    parser.add_argument('--javac', default='javac')
    parser.add_argument('--output', type=Path)
    args = parser.parse_args()
    dev = args.action == 'dev'
    out = args.output or ROOT / 'build' / ('release' if args.action == 'verify' else args.action)
    if args.action == 'verify':
        if checksums((out / 'SHA256SUMS').read_text(encoding='ascii')) != SHA:
            raise ValueError('Published checksum list differs from this tag')
        results = {name: (out / name).read_bytes() for name in SHA}
    else:
        results = {}
        if not dev:
            results[NAME + '-sources.zip'] = source_archive()
        if args.action != 'sources':
            results[NAME + '.jar'] = binary(args.javac, args.libs or [ROOT / 'libraries'])
    for name, data in results.items():
        actual = digest(data)
        print(actual, name)
        if not dev and actual != SHA[name]:
            raise ValueError(f'Unexpected SHA-256 for {name}. Check the toolchain and source tree.')
    if args.action != 'verify':
        out.mkdir(parents=True, exist_ok=True)
        for name, data in results.items():
            (out / name).write_bytes(data)
        if args.action == 'release':
            (out / 'SHA256SUMS').write_bytes((ROOT / 'SHA256SUMS').read_bytes())


if __name__ == '__main__':
    main()
