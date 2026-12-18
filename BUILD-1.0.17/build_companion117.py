#!/usr/bin/env python3
"""Compile Companion 1.0.17 from frozen 1.0.16; no tests or profile writes."""
from pathlib import Path
import argparse
import hashlib
import io
import json
import os
import subprocess
import zipfile

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
VERSION = '1.0.17'
BASE = ROOT / '.local-build/mod-updates-20261116/companion116-dev1'
BINARY_SHA = '529dd0f447ed1d931abdbc64cf355d0232569300b06afc1e7c0ab4d68ca76d71'
SOURCES_SHA = 'bda7ef811ccdef15b183a5ba48dda87cd2ceb96edc6ce2656143d2f23c1e4249'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'
SOURCES = {
    'early': (
        'src/early/java/net/latrox/reforging/viewertransform/ViewerCompatProvider.java',
        'src/early/java/net/latrox/reforging/catalogreload/processor/CatalogReloadProvider.java',
        'src/early/java/net/latrox/reforging/fruitfulearly/FruitfulProvider.java',
    ),
}
CLASSES = {
    'early': {
        'net/latrox/reforging/viewertransform/ViewerCompatProvider.class',
        'net/latrox/reforging/viewertransform/ViewerCompatProvider$Processor.class',
        'net/latrox/reforging/catalogreload/processor/CatalogReloadProvider.class',
        'net/latrox/reforging/catalogreload/processor/CatalogReloadProvider$Processor.class',
        'net/latrox/reforging/fruitfulearly/FruitfulProvider.class',
        'net/latrox/reforging/fruitfulearly/FruitfulProvider$Processor.class',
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
            info = zipfile.ZipInfo(name, (2026, 10, 1, 0, 0, 0))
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

    binary = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.16.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.16-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)
    all_sources = tuple(n for names in SOURCES.values() for n in names)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(all_sources) | {RUNTIME_METADATA}, 'Unexpected source/resource scope')

    cp = json.loads(verified(CLASSPATH, CLASSPATH_SHA))['early']
    known = json.loads(sources['BUILD-1.0.16/compile-inputs.json'])
    cp = [args.libraries.resolve() / Path(p).name for p in cp]
    inputs = {p.name: sha(verified(p, known[p.name])) for p in cp}

    output.mkdir(parents=True)
    compiled = {}
    for layer, names in SOURCES.items():
        classes = output / 'build' / layer
        classes.mkdir(parents=True)
        command = [str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
                   '-cp', os.pathsep.join(map(str, cp)), '-d', str(classes), *[str(SCOPE / n) for n in names]]
        result = subprocess.run(command, capture_output=True, text=True)
        (output / ('compile-' + layer + '.log')).write_text(result.stdout + result.stderr)
        require(result.returncode == 0, 'javac failed for ' + layer + ':\n' + result.stdout + result.stderr)
        compiled[layer] = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')}
        require(set(compiled[layer]) == CLASSES[layer], 'Compiled class scope mismatch: ' + layer)

    binary.update(compiled['early'])
    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.16.jar', 'Unexpected runtime input')
    runtime = unpack(binary.pop(old_runtime))
    previous_runtime = dict(runtime)

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    changed_metadata = (SCOPE / RUNTIME_METADATA).read_bytes()
    expected_metadata = runtime[runtime_metadata]
    for old_b, new_b, expected_count in (
        (b'versionRange="[1.259.0,1.266)"', b'versionRange="[1.259.0,1.270)"', 1),
        (b'versionRange="[29.53.0.112,29.54)"', b'versionRange="[29.53.0.112,29.55)"', 2),
        (b'# Component: guarded Oritech exp13 public Splicer API integration',
         b'# Component: guarded Oritech exp13/exp14 public Splicer API integration', 1),
        (b'modId="reforging_oritech_splicer"\nversion="1.0.16"',
         b'modId="reforging_oritech_splicer"\nversion="1.0.17"', 1),
        (b'versionRange="[2.0.0-exp13]"', b'versionRange="[2.0.0-exp13,2.0.0-exp15)"', 1),
    ):
        require(expected_metadata.count(old_b) == expected_count, 'Unexpected runtime metadata target count: ' + old_b.decode())
        expected_metadata = expected_metadata.replace(old_b, new_b, expected_count)
    require(changed_metadata == expected_metadata, 'Unexpected runtime metadata edit')

    runtime[runtime_metadata] = changed_metadata
    sources[RUNTIME_METADATA] = changed_metadata
    require(delta(previous_runtime, runtime) == [runtime_metadata], 'Unexpected runtime changes')

    new_runtime = 'META-INF/jarjar/reforging-compatibility-runtime-1.0.17.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': '[1.0.17]', 'artifactVersion': '1.0.17'}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.16') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.16', b'Implementation-Version: 1.0.17')
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = 'META-INF/NOTICE-ReForging-1.0.17.txt'
    binary[notice] = (
        b'Own MIT-licensed compatibility update: independently reviewed JEI 29.54.0.116 '
        b'un-shrunk IngredientFilter, native AnvilRecipeCategory constructor verification '
        b'(NO_REWRITE while retaining legacy R8 support), PluginManager recipe stream, and '
        b'Fruitful Fun RecipeTransferManager guards, plus compatible metadata boundaries '
        b'for Occultism 1.266.0, JEI 29.54.0.116, and Oritech 2.0.0-exp14 whose guarded '
        b'classes remain byte-identical. Original third-party archives remain unchanged.\n'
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
    index['compatibilityRevision117'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(all_sources),
        'changedResources': [RUNTIME_METADATA],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Compilation and isolated JVM verification only. Runtime QA and publication remain pending release authorization.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.16') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(b'ReForging Companion 1.0.16', b'ReForging Companion 1.0.17', 1)

    for name in ['build_companion117.py', 'README.md', 'integration.json']:
        sources['BUILD-1.0.17/' + name] = (SCOPE / name).read_bytes()
    sources['BUILD-1.0.17/compile-inputs.json'] = jb(inputs)

    allowed_binary = CLASSES['early'] | {metadata, manifest, old_runtime, new_runtime, notice}
    require(set(delta(previous_binary, binary)) <= allowed_binary, 'Unexpected production archive changes')
    require({metadata, manifest, old_runtime, new_runtime, notice} <= set(delta(previous_binary, binary)),
            'Missing required production metadata/runtime changes')

    source_delta = delta(previous_sources, sources)
    allowed_sources = set(all_sources) | {
        RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *('BUILD-1.0.17/' + n for n in ['build_companion117.py', 'README.md', 'integration.json', 'compile-inputs.json']),
    }
    require(set(source_delta) == allowed_sources, 'Unexpected source archive changes: ' + str(set(source_delta) ^ allowed_sources))

    jar_output = output / 'reforging-compatibility-26.1.2-1.0.17.jar'
    source_output = output / 'reforging-compatibility-26.1.2-1.0.17-sources.zip'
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
        'runtimeJarClassesPreserved': True,
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
        'metadataChanged': True,
        'testsRun': False,
        'gameLaunched': False,
        'profilesModified': False,
        'published': False,
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
