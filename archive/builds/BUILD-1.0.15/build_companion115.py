#!/usr/bin/env python3
"""Compile Companion 1.0.15 from frozen 1.0.14; no tests or profile writes."""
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
VERSION = '1.0.15'
BASE = ROOT / '.local-build/mod-updates-20261108/companion114-dev2'
BINARY_SHA = 'ab8ede24d50e0737916854fc1f3bad5c322ad0df32b1ee10defc82120eb498e4'
SOURCES_SHA = '10aa2e582bf93f221bf4696db7490dcbed85079346b2618153e355107910e9ee'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'
SOURCES = {
    'early': (
        'src/early/java/net/latrox/reforging/fancymenu/FancyMenuCompatProvider.java',
        'src/early/java/net/latrox/reforging/pluginmanifest/PluginManifestRepair.java',
        'src/early/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider.java',
        'src/early/java/net/latrox/reforging/cellmodelreload/CellModelReloadProvider.java',
    ),
    'runtime': ('src/runtime/java/net/latrox/reforging/materialemi/NativeRecipeClassGuard.java',
                'src/runtime/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.java',
                'src/runtime/java/net/latrox/reforging/cellmodelreload/CellModelReloadCompat.java'),
}
CLASSES = {
    'early': {
        'net/latrox/reforging/fancymenu/FancyMenuCompatProvider.class',
        'net/latrox/reforging/fancymenu/FancyMenuCompatProvider$ServerEntrySelectorProcessor.class',
        'net/latrox/reforging/pluginmanifest/PluginManifestRepair.class',
        'net/latrox/reforging/pluginmanifest/PluginManifestRepair$Rule.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider.class',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider$Processor.class',
        'net/latrox/reforging/cellmodelreload/CellModelReloadProvider.class',
        'net/latrox/reforging/cellmodelreload/CellModelReloadProvider$Processor.class',
    },
    'runtime': {'net/latrox/reforging/materialemi/NativeRecipeClassGuard.class',
                'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.class',
                'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat$DeferredDrop.class',
                'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat$Operation.class',
                'net/latrox/reforging/cellmodelreload/CellModelReloadCompat.class'},
}
RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'
PROVIDER_SERVICE = 'src/early/resources/META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'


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
    binary = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.14.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.14-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)
    all_sources = tuple(n for names in SOURCES.values() for n in names)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(all_sources) | {RUNTIME_METADATA, PROVIDER_SERVICE}, 'Unexpected source/resource scope')

    cp = json.loads(verified(CLASSPATH, CLASSPATH_SHA))['early']
    known = json.loads(sources['BUILD-1.0.14/compile-inputs.json'])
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
    provider_service = PROVIDER_SERVICE.removeprefix('src/early/resources/')
    expected_service = sources[PROVIDER_SERVICE].rstrip() + b'\nnet.latrox.reforging.oritechsplicer.AppliedOritechSplicerProvider\nnet.latrox.reforging.cellmodelreload.CellModelReloadProvider\n'
    require((SCOPE / PROVIDER_SERVICE).read_bytes() == expected_service, 'Unexpected provider service delta')
    require(binary[provider_service] == sources[PROVIDER_SERVICE], 'Baseline provider source/resource mismatch')
    binary[provider_service] = expected_service
    sources[PROVIDER_SERVICE] = expected_service
    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.14.jar', 'Unexpected runtime input')
    runtime = unpack(binary.pop(old_runtime))
    previous_runtime = dict(runtime)
    runtime.update(compiled['runtime'])
    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    changed_metadata = (SCOPE / RUNTIME_METADATA).read_bytes()
    expected_metadata = runtime[runtime_metadata].replace(b'versionRange="[1.259.0,1.263)"', b'versionRange="[1.259.0,1.264)"', 1)
    require(changed_metadata.startswith(expected_metadata) and changed_metadata[len(expected_metadata):].count(b'modId="reforging_oritech_splicer"') == 1,
            'Unexpected runtime metadata edit')
    require(runtime[runtime_metadata].count(b'versionRange="[1.259.0,1.263)"') == 1, 'Ambiguous Occultism metadata')
    runtime[runtime_metadata] = changed_metadata
    sources[RUNTIME_METADATA] = changed_metadata
    require(set(delta(previous_runtime, runtime)) == CLASSES['runtime'] | {runtime_metadata}, 'Unexpected runtime changes')
    new_runtime = 'META-INF/jarjar/reforging-compatibility-runtime-1.0.15.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': '[1.0.15]', 'artifactVersion': '1.0.15'}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]
    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.14') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.14', b'Implementation-Version: 1.0.15')
    sources['src/early/resources/' + manifest] = binary[manifest]
    notice = 'META-INF/NOTICE-ReForging-1.0.15.txt'
    binary[notice] = (b'Own MIT-licensed compatibility update: reviewed native FancyMenu 3.10 selectors, '
                      b'exact JAOPCA 6.0.3.3 stale KubeJS plugin declaration, Infinity Nexus 7.1 recipe grouping, '
                      b'Occultism 1.263 compatibility metadata with unchanged native synchronization guards, '
                      b'Applied Oritech 1.0.7 integration through the reviewed Oritech exp13 public Splicer API, '
                      b'and idempotent Replication AE2 Bridge cell-model registration across resource reloads. '
                      b'Original third-party archives remain unchanged.\n')
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_name = {row['archivePath']: row for row in index['sources']}
    for name in all_sources:
        if name in by_name:
            require(sha(sources[name]) == by_name[name]['sha256'], 'Baseline source hash mismatch: ' + name)
        else:
            require('/oritechsplicer/' in name or '/cellmodelreload/' in name, 'Unreviewed added source')
            row = {'component': 'replication-cell-model-reload' if '/cellmodelreload/' in name else 'applied-oritech-splicer-api', 'layer': name.split('/')[1], 'archivePath': name}
            index['sources'].append(row)
            by_name[name] = row
        sources[name] = (SCOPE / name).read_bytes()
        by_name[name]['sha256'] = sha(sources[name])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch')
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['components'] += 2
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {layer: {n: sha(data) for n, data in rows.items()} for layer, rows in compiled.items()}
    index['compatibilityRevision115'] = {
        'baseBinarySha256': BINARY_SHA, 'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(all_sources), 'changedResources': [RUNTIME_METADATA, PROVIDER_SERVICE],
        'compiledClasses': compiled_hashes, 'originalModArchivesModified': False,
        'questEditorLockChanged': False, 'runtimeChanges': sorted(CLASSES['runtime'] | {runtime_metadata}),
        'validation': 'Compilation and static archive review only. Tests and native acceptance are recorded separately.'}
    sources['source-manifest.json'] = jb(index)
    require(sources['README.txt'].count(b'ReForging Companion 1.0.14') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(b'ReForging Companion 1.0.14', b'ReForging Companion 1.0.15', 1)
    for name in ['build_companion115.py', 'README.md', 'integration.json', 'runtime-compile-inputs.json']:
        sources['BUILD-1.0.15/' + name] = (SCOPE / name).read_bytes()
    sources['BUILD-1.0.15/compile-inputs.json'] = jb(inputs)
    allowed_binary = CLASSES['early'] | {metadata, manifest, old_runtime, new_runtime, notice, provider_service}
    require(set(delta(previous_binary, binary)) <= allowed_binary, 'Unexpected production archive changes')
    require({metadata, manifest, old_runtime, new_runtime, notice} <= set(delta(previous_binary, binary)),
            'Missing required production metadata/runtime changes')
    source_delta = delta(previous_sources, sources)
    allowed_sources = set(all_sources) | {RUNTIME_METADATA, PROVIDER_SERVICE, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *('BUILD-1.0.15/' + n for n in ['build_companion115.py', 'README.md', 'integration.json', 'compile-inputs.json', 'runtime-compile-inputs.json'])}
    require(set(source_delta) == allowed_sources, 'Unexpected source archive changes')
    jar_output = output / 'reforging-compatibility-26.1.2-1.0.15.jar'
    source_output = output / 'reforging-compatibility-26.1.2-1.0.15-sources.zip'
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
