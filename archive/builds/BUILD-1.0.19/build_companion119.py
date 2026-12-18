#!/usr/bin/env python3
"""Compile Companion 1.0.19 from frozen 1.0.18; no tests or profile writes."""
from pathlib import Path
import argparse
import hashlib
import io
import json
import os
import subprocess
import tempfile
import zipfile

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
VERSION = '1.0.19'
BASE = ROOT / '.local-build/mod-updates-20261121b/companion118-dev1'
BINARY_SHA = 'ff431a591a9ad71550c657ba261193fb274b8734e876d4c55ac099318a328044'
SOURCES_SHA = 'dd4ae350c373053a08649f68dd0d227c703cdcae3250dcdb4994a40370f3ebeb'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'
SOURCES = {
    'early': (
        'src/early/java/net/latrox/reforging/bakeries/loader/BakeriesReader.java',
    ),
}
CLASSES = {
    'early': {
        'net/latrox/reforging/bakeries/loader/BakeriesReader.class',
    },
}
RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def verified(path, expected):
    data = path.read_bytes()
    require(sha(data) == expected, 'Changed input: ' + path.name)
    return data


def unpack(data):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        require(archive.testzip() is None, 'Invalid input ZIP CRC')
        names = archive.namelist()
        require(len(names) == len(set(names)), 'Duplicate archive paths')
        require(all(not n.startswith('/') and '..' not in Path(n).parts for n in names), 'Unsafe archive path')
        return {n: archive.read(n) for n in names if not n.endswith('/')}


def pack(rows):
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(rows.items()):
            info = zipfile.ZipInfo(name, (2026, 11, 22, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    return output.getvalue()


def jb(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + '\n').encode()


def delta(before, after):
    return sorted(n for n in before.keys() | after.keys() if before.get(n) != after.get(n))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(), 'Output must be a new .local-build directory')

    binary = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.18.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.18-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)
    all_sources = tuple(n for names in SOURCES.values() for n in names)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(all_sources) | {RUNTIME_METADATA}, 'Unexpected source/resource scope')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing compile library: ' + str(p))
    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(early_cp), key=lambda x: x.name)}

    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.18.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)
    compiled = {}
    for layer, names in SOURCES.items():
        classes = output / 'build' / layer
        classes.mkdir(parents=True)
        command = [str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
                   '-cp', os.pathsep.join(map(str, early_cp)), '-d', str(classes), *[str(SCOPE / n) for n in names]]
        result = subprocess.run(command, capture_output=True, text=True)
        (output / ('compile-' + layer + '.log')).write_text(result.stdout + result.stderr)
        require(result.returncode == 0, 'javac failed for ' + layer + ':\n' + result.stdout + result.stderr)
        compiled[layer] = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')}
        require(set(compiled[layer]) == CLASSES[layer], 'Compiled class scope mismatch: ' + layer)

    binary.update(compiled['early'])

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    changed_metadata = (SCOPE / RUNTIME_METADATA).read_bytes()
    expected_metadata = runtime[runtime_metadata].replace(
        b'[26.1.2.124,26.1.2.127)',
        b'[26.1.2.124,26.2)',
    ).replace(
        b'modId="reforging_oritech_splicer"\nversion="1.0.18"',
        b'modId="reforging_oritech_splicer"\nversion="1.0.19"', 1)
    require(changed_metadata == expected_metadata, 'Unexpected runtime metadata edit')

    runtime[runtime_metadata] = changed_metadata
    sources[RUNTIME_METADATA] = changed_metadata
    require(set(delta(previous_runtime, runtime)) == {runtime_metadata},
            'Unexpected runtime changes: ' + str(delta(previous_runtime, runtime)))

    new_runtime = 'META-INF/jarjar/reforging-compatibility-runtime-1.0.19.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': '[1.0.19]', 'artifactVersion': '1.0.19'}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.18') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.18', b'Implementation-Version: 1.0.19')
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = 'META-INF/NOTICE-ReForging-1.0.19.txt'
    binary[notice] = (
        b'Own MIT-licensed compatibility update: widens reviewed NeoForge 26.1.2 '
        b'dependency ranges in neoforge.mods.toml and BakeriesReader from [26.1.2.124,26.1.2.127) '
        b'to [26.1.2.124,26.2) for NeoForge 26.1.2.129+ while preserving all class and resource '
        b'SHA-256 guards. Original third-party archives remain unchanged.\n'
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_name = {row['archivePath']: row for row in index['sources']}
    for name in all_sources:
        require(name in by_name and sha(sources[name]) == by_name[name]['sha256'], 'Baseline source hash mismatch: ' + name)
        sources[name] = (SCOPE / name).read_bytes()
        by_name[name]['sha256'] = sha(sources[name])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch')
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {layer: {n: sha(data) for n, data in rows.items()} for layer, rows in compiled.items()}
    index['compatibilityRevision119'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(all_sources),
        'changedResources': [RUNTIME_METADATA],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Compilation complete; runtime QA in progress.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.18') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(b'ReForging Companion 1.0.18', b'ReForging Companion 1.0.19', 1)

    for name in ['build_companion119.py', 'README.md', 'integration.json']:
        sources['BUILD-1.0.19/' + name] = (SCOPE / name).read_bytes()
    sources['BUILD-1.0.19/compile-inputs.json'] = jb(inputs)

    allowed_binary = CLASSES['early'] | {metadata, manifest, old_runtime, new_runtime, notice}
    require(set(delta(previous_binary, binary)) <= allowed_binary, 'Unexpected production archive changes')

    source_delta = delta(previous_sources, sources)
    allowed_sources = set(all_sources) | {
        RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *('BUILD-1.0.19/' + n for n in ['build_companion119.py', 'README.md', 'integration.json', 'compile-inputs.json']),
    }
    require(set(source_delta) == allowed_sources, 'Unexpected source archive changes: ' + str(set(source_delta) ^ allowed_sources))

    jar_output = output / 'reforging-compatibility-26.1.2-1.0.19.jar'
    source_output = output / 'reforging-compatibility-26.1.2-1.0.19-sources.zip'
    jar_output.write_bytes(pack(binary))
    source_output.write_bytes(pack(sources))

    report = {
        'status': 'DEVELOPMENT_BUILT_UNTESTED',
        'version': VERSION,
        'binary': str(jar_output),
        'binarySha256': sha(jar_output.read_bytes()),
        'sources': str(source_output),
        'sourcesSha256': sha(source_output.read_bytes()),
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'compiledClasses': compiled_hashes,
        'binaryDelta': delta(previous_binary, binary),
        'runtimeDelta': delta(previous_runtime, runtime),
        'sourceDelta': source_delta,
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
