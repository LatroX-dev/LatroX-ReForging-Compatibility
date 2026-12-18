#!/usr/bin/env python3
"""Compile Companion 1.0.16 from frozen 1.0.15; no tests or profile writes."""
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
VERSION = '1.0.16'
BASE = ROOT / '.local-build/mod-updates-20261111/companion115-dev4-final'
BINARY_SHA = 'fa6e5c15a1c39723bd096570e94cdb4e8ff9d01f10a638231a28395653b0f9b2'
SOURCES_SHA = '9046b596c2ec144a54587effdcb57abf5427f262c86a4515f1a1dc777d719bfe'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'
SOURCES = {
    'early': (
        'src/early/java/net/latrox/reforging/pluginmanifest/PluginManifestRepair.java',
        'src/early/java/net/latrox/reforging/currency/CurrencyVisualProvider.java',
        'src/early/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider.java',
        'src/early/java/net/latrox/reforging/cellmodelreload/CellModelReloadProvider.java',
    ),
    'runtime': (
        'src/runtime/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.java',
    ),
}
CLASSES = {
    'early': {
        'net/latrox/reforging/pluginmanifest/PluginManifestRepair.class',
        'net/latrox/reforging/pluginmanifest/PluginManifestRepair$Rule.class',
        'net/latrox/reforging/currency/CurrencyVisualProvider.class',
        'net/latrox/reforging/currency/CurrencyVisualProvider$Processor.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider$Processor.class',
        'net/latrox/reforging/cellmodelreload/CellModelReloadProvider.class',
        'net/latrox/reforging/cellmodelreload/CellModelReloadProvider$Processor.class',
    },
    'runtime': {
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat$DeferredDrop.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat$Operation.class',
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
    binary = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.15.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.15-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)
    all_sources = tuple(n for names in SOURCES.values() for n in names)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(all_sources) | {RUNTIME_METADATA}, 'Unexpected source/resource scope')

    cp = json.loads(verified(CLASSPATH, CLASSPATH_SHA))['early']
    known = json.loads(sources['BUILD-1.0.15/compile-inputs.json'])
    cp = [args.libraries.resolve() / Path(p).name for p in cp]
    inputs = {p.name: sha(verified(p, known[p.name])) for p in cp}
    runtime_cp = []
    for row in json.loads((SCOPE / 'runtime-compile-inputs.json').read_text()):
        path = ROOT / row['path']
        require(path.is_relative_to(ROOT / 'private'), 'Unexpected runtime compile input root')
        inputs[path.name] = sha(verified(path, row['sha256']))
        runtime_cp.append(path)
    output.mkdir(parents=True)
    compiled = {}
    for layer, names in SOURCES.items():
        classes = output / 'build' / layer
        classes.mkdir(parents=True)
        command = [str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
                   '-cp', os.pathsep.join(map(str, runtime_cp + cp if layer == 'runtime' else cp)), '-d', str(classes), *[str(SCOPE / n) for n in names]]
        result = subprocess.run(command, capture_output=True, text=True)
        (output / ('compile-' + layer + '.log')).write_text(result.stdout + result.stderr)
        require(result.returncode == 0, 'javac failed for ' + layer)
        compiled[layer] = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')}
        require(set(compiled[layer]) == CLASSES[layer], 'Compiled class scope mismatch: ' + layer)

    binary.update(compiled['early'])
    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.15.jar', 'Unexpected runtime input')
    runtime = unpack(binary.pop(old_runtime))
    previous_runtime = dict(runtime)
    runtime.update(compiled['runtime'])
    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    changed_metadata = (SCOPE / RUNTIME_METADATA).read_bytes()
    expected_metadata = runtime[runtime_metadata]
    for old_b, new_b in (
        (b'versionRange="[20.1.17]"', b'versionRange="[20.1.17,20.2)"'),
        (b'versionRange="[1.259.0,1.264)"', b'versionRange="[1.259.0,1.266)"'),
        (b'versionRange="[4.0.16]"', b'versionRange="[4.0.16,4.1)"'),
        (b'modId="reforging_oritech_splicer"\nversion="1.0.15"', b'modId="reforging_oritech_splicer"\nversion="1.0.16"'),
    ):
        require(expected_metadata.count(old_b) == 1, 'Ambiguous runtime metadata target: ' + old_b.decode())
        expected_metadata = expected_metadata.replace(old_b, new_b, 1)
    require(changed_metadata == expected_metadata, 'Unexpected runtime metadata edit')
    runtime[runtime_metadata] = changed_metadata
    sources[RUNTIME_METADATA] = changed_metadata
    require(set(delta(previous_runtime, runtime)) <= CLASSES['runtime'] | {runtime_metadata}, 'Unexpected runtime changes')
    require({'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.class', runtime_metadata} <= set(delta(previous_runtime, runtime)),
            'Missing required runtime changes')
    new_runtime = 'META-INF/jarjar/reforging-compatibility-runtime-1.0.16.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': '[1.0.16]', 'artifactVersion': '1.0.16'}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]
    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.15') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.15', b'Implementation-Version: 1.0.16')
    sources['src/early/resources/' + manifest] = binary[manifest]
    notice = 'META-INF/NOTICE-ReForging-1.0.16.txt'
    binary[notice] = (b'Own MIT-licensed compatibility update: exact JAOPCA 6.0.3.4 stale KubeJS plugin '
                      b'declaration, reviewed Ember\'s Questing 1.9.0 RC visual adapters, verified native '
                      b'Applied Oritech 1.0.7fix SplicerOperation integration without duplicate wrapping, '
                      b'verified native Replication AE2 Bridge 3.2.0.2.3 idempotent cell-model registration, '
                      b'and compatible dependency boundaries for Architectury 20.1.18, Occultism 1.265.0, '
                      b'and Titanium 4.0.17. Original third-party archives remain unchanged.\n')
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
    index['compatibilityRevision116'] = {
        'baseBinarySha256': BINARY_SHA, 'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(all_sources), 'changedResources': [RUNTIME_METADATA],
        'compiledClasses': compiled_hashes, 'originalModArchivesModified': False,
        'questEditorLockChanged': False, 'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Compilation and isolated JVM verification only. Runtime QA and publication remain pending release authorization.'}
    sources['source-manifest.json'] = jb(index)
    require(sources['README.txt'].count(b'ReForging Companion 1.0.15') == 1, 'Unexpected source README version')
    readme_txt = sources['README.txt'].replace(b'ReForging Companion 1.0.15', b'ReForging Companion 1.0.16', 1)
    readme_txt = readme_txt.replace(b'158 implementation Java files across 54 components', b'162 implementation Java files across 56 components', 1)
    readme_txt = readme_txt.replace(b'15 component mod IDs', b'16 component mod IDs', 1)
    sources['README.txt'] = readme_txt
    for name in ['build_companion116.py', 'README.md', 'integration.json', 'runtime-compile-inputs.json']:
        sources['BUILD-1.0.16/' + name] = (SCOPE / name).read_bytes()
    sources['BUILD-1.0.16/compile-inputs.json'] = jb(inputs)
    allowed_binary = CLASSES['early'] | {metadata, manifest, old_runtime, new_runtime, notice}
    require(set(delta(previous_binary, binary)) <= allowed_binary, 'Unexpected production archive changes')
    require({metadata, manifest, old_runtime, new_runtime, notice} <= set(delta(previous_binary, binary)),
            'Missing required production metadata/runtime changes')
    source_delta = delta(previous_sources, sources)
    allowed_sources = set(all_sources) | {RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *('BUILD-1.0.16/' + n for n in ['build_companion116.py', 'README.md', 'integration.json', 'compile-inputs.json', 'runtime-compile-inputs.json'])}
    require(set(source_delta) == allowed_sources, 'Unexpected source archive changes')
    jar_output = output / 'reforging-compatibility-26.1.2-1.0.16.jar'
    source_output = output / 'reforging-compatibility-26.1.2-1.0.16-sources.zip'
    jar_output.write_bytes(pack(binary))
    source_output.write_bytes(pack(sources))
    report = {
        'status': 'DEVELOPMENT_BUILT_UNTESTED', 'version': VERSION,
        'binary': str(jar_output), 'binarySha256': sha(jar_output.read_bytes()),
        'sources': str(source_output), 'sourcesSha256': sha(source_output.read_bytes()),
        'baseBinarySha256': BINARY_SHA, 'baseSourcesSha256': SOURCES_SHA,
        'compiledClasses': compiled_hashes, 'binaryDelta': delta(previous_binary, binary),
        'runtimeDelta': delta(previous_runtime, runtime), 'sourceDelta': source_delta,
        'runtimeJarPreserved': False, 'questEditorLockChanged': False, 'sourceCount': len(index['sources']),
        'metadataChanged': True, 'testsRun': False, 'gameLaunched': False, 'profilesModified': False, 'published': False}
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
