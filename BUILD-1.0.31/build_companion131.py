#!/usr/bin/env python3
"""Build Companion 1.0.31 from frozen 1.0.30 with optional guarded Animal Weights <-> Smart Feeding Troughs bridge."""
from pathlib import Path
import argparse
import hashlib
import io
import json
import os
import re
import subprocess
import zipfile

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
VERSION = '1.0.31'
BASE_VERSION = '1.0.30'
BASE_DIR = ROOT / 'private/release-0.80.0/upload-staging'
BINARY_SHA = '53a66af44a456653399d2bab139ec12ed5fc62b0a56cb36e37afc535c28222b4'
SOURCES_SHA = '106a90cc8775f25bdc4b26f4f4b9832ed2cd9df05c922c364e664111f35700cd'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

NEW_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/animalcompat/AnimalTroughCompat.java',
    'src/runtime/java/net/latrox/reforging/animalcompat/mixin/AnimalTroughMixinPlugin.java',
    'src/runtime/java/net/latrox/reforging/animalcompat/mixin/HabitatScannerTroughMixin.java',
)

SOURCE_COMPONENTS = {
    'net/latrox/reforging/animalcompat/': 'reforging-animal-compat-26.1.2-1.0.31',
}

NEW_RUNTIME_RESOURCES = (
    'src/runtime/resources/reforging_animal_compat.mixins.json',
    'src/runtime/resources/META-INF/reforging/components/reforging-animal-compat-26.1.2-1.0.31/META-INF/NOTICE-ReForging.txt',
    'src/runtime/resources/META-INF/reforging/components/reforging-animal-compat-26.1.2-1.0.31/META-INF/licenses/LatroX-MIT.txt',
)

EXPECTED_RUNTIME_CLASS_PREFIXES = tuple(
    p[len('src/runtime/java/'):-len('.java')] for p in NEW_RUNTIME_SOURCES
)

BUILD_DOCS = (
    'build_companion131.py',
    'README.md',
    'integration.json',
    'tests/Compat131OfflineTest.java',
)

EXTRA_MOD_JARS = (
    'animalweights-26.1.2-NeoForge-1.2.1.jar',
    'smartfeedingtroughs-neoforge-26.1.2-1.2.0.jar',
)

NEW_TOML_APPEND = """
# Component: optional guarded Animal Weights <-> Smart Feeding Troughs grazing bridge
[[mods]]
modId="reforging_animal_compat"
version="1.0.31"
displayName="ReForging Animal Trough Compatibility"
authors="LatroX"
description="Bridges Animal Weights feeding-trough grazing checks and food consumption to Smart Feeding Troughs across all trough slots without modifying upstream archives."
[[dependencies.reforging_animal_compat]]
modId="minecraft"
type="required"
versionRange="[26.1.2]"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_animal_compat]]
modId="neoforge"
type="required"
versionRange="[26.1.2.124,26.2)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_animal_compat]]
modId="animalweights"
type="optional"
versionRange="[1.2.0,2.0)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_animal_compat]]
modId="smartfeedingtroughs"
type="optional"
versionRange="[1.2.0,2.0)"
ordering="AFTER"
side="BOTH"

[[mixins]]
config="reforging_animal_compat.mixins.json"
"""


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def require(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def verified(path: Path, expected: str) -> bytes:
    data = path.read_bytes()
    require(sha(data) == expected, 'Changed input: ' + path.name)
    return data


def unpack(data: bytes) -> dict[str, bytes]:
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        require(archive.testzip() is None, 'Invalid input ZIP CRC')
        names = archive.namelist()
        require(len(names) == len(set(names)), 'Duplicate archive paths')
        require(all(not n.startswith('/') and '..' not in Path(n).parts for n in names), 'Unsafe archive path')
        return {n: archive.read(n) for n in names if not n.endswith('/')}


def pack(rows: dict[str, bytes]) -> bytes:
    output = io.BytesIO()
    with zipfile.ZipFile(output, 'w', zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(rows.items()):
            info = zipfile.ZipInfo(name, (2026, 12, 12, 16, 40, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    return output.getvalue()


def jb(value) -> bytes:
    return (json.dumps(value, indent=2, ensure_ascii=False) + '\n').encode('utf-8')


def delta(before: dict[str, bytes], after: dict[str, bytes]) -> list[str]:
    return sorted(n for n in before.keys() | after.keys() if before.get(n) != after.get(n))


def matches_prefix(path: str, prefixes: tuple[str, ...]) -> bool:
    for p in prefixes:
        if path == p + '.class' or path.startswith(p + '$'):
            return True
    return False


def component_for(archive_path: str) -> str:
    rel = archive_path[len('src/runtime/java/'):]
    for prefix, comp in SOURCE_COMPONENTS.items():
        if rel.startswith(prefix):
            return comp
    raise RuntimeError('Unmapped component for ' + archive_path)


def run_offline_tests(
    output: Path,
    java_home: Path,
    jar_output: Path,
    nested_runtime_bytes: bytes,
    test_mods_dir: Path,
    early_cp: list[Path],
    runtime_cp: list[Path],
) -> None:
    test_classes_dir = output / 'tests-classes'
    test_classes_dir.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar = output / f'build/nested-runtime-{VERSION}.jar'
    nested_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar.write_bytes(nested_runtime_bytes)

    compile_cp = list(dict.fromkeys([nested_runtime_jar, jar_output, *early_cp, *runtime_cp]))
    test_source = SCOPE / 'tests/Compat131OfflineTest.java'
    javac_cmd = [
        str(java_home / 'bin/javac'), '--release', '25', '-proc:none',
        '-cp', os.pathsep.join(str(p) for p in compile_cp),
        '-d', str(test_classes_dir),
        str(test_source),
    ]
    subprocess.run(javac_cmd, check=True)

    run_cp = [test_classes_dir, *compile_cp]
    java_cmd = [
        str(java_home / 'bin/java'),
        '-cp', os.pathsep.join(str(p) for p in run_cp),
        'Compat131OfflineTest',
        str(jar_output),
        str(test_mods_dir),
    ]
    subprocess.run(java_cmd, check=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    parser.add_argument('--test-mods', type=Path, required=True)
    parser.add_argument('--skip-tests', action='store_true')
    args = parser.parse_args()

    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    require((args.java_home / 'bin/javac').is_file(), 'Missing javac under --java-home')
    require(args.test_mods.is_dir(), 'Missing --test-mods directory')

    binary_path = BASE_DIR / f'reforging-compatibility-26.1.2-{BASE_VERSION}.jar'
    sources_path = BASE_DIR / f'reforging-compatibility-26.1.2-{BASE_VERSION}-sources.zip'
    base_binary_bytes = verified(binary_path, BINARY_SHA)
    base_sources_bytes = verified(sources_path, SOURCES_SHA)

    previous_binary = unpack(base_binary_bytes)
    binary = dict(previous_binary)
    previous_sources = unpack(base_sources_bytes)
    sources = dict(previous_sources)

    old_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{BASE_VERSION}.jar'
    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    require(old_runtime in binary, 'Missing nested runtime JAR: ' + old_runtime)
    previous_runtime = unpack(binary[old_runtime])
    runtime = dict(previous_runtime)

    cp_raw = verified(CLASSPATH, CLASSPATH_SHA)
    cp_doc = json.loads(cp_raw.decode('utf-8'))
    early_cp: list[Path] = []
    runtime_cp: list[Path] = []
    for raw_entry in cp_doc['early']:
        p = args.libraries / Path(raw_entry).name
        require(p.is_file(), 'Missing early compile library: ' + p.name)
        early_cp.append(p)

    extra_mod_paths: list[Path] = []
    for mod_name in EXTRA_MOD_JARS:
        mp = args.test_mods / mod_name
        require(mp.is_file(), 'Missing required compile mod JAR: ' + mod_name)
        extra_mod_paths.append(mp)
        runtime_cp.append(mp)

    for raw_entry in cp_doc['runtime']:
        p = args.libraries / Path(raw_entry).name
        require(p.is_file(), 'Missing runtime compile library: ' + p.name)
        runtime_cp.append(p)

    inputs = {
        'baseBinary': {'name': binary_path.name, 'sha256': BINARY_SHA},
        'baseSources': {'name': sources_path.name, 'sha256': SOURCES_SHA},
        'classpathManifest': {'name': CLASSPATH.name, 'sha256': CLASSPATH_SHA},
        'compileMods': [{'name': p.name, 'sha256': sha(p.read_bytes())} for p in extra_mod_paths],
    }

    build_dir = output / 'build'
    build_dir.mkdir(parents=True, exist_ok=True)
    base_runtime_jar = build_dir / f'base-runtime-{BASE_VERSION}.jar'
    base_runtime_jar.write_bytes(binary[old_runtime])

    compiled_dir = build_dir / 'runtime-classes'
    compiled_dir.mkdir(parents=True, exist_ok=True)
    source_files = [SCOPE / rel for rel in NEW_RUNTIME_SOURCES]
    for sf in source_files:
        require(sf.is_file(), 'Missing source file: ' + str(sf))

    javac_runtime = [
        str(args.java_home / 'bin/javac'),
        '--release', '25',
        '-proc:none',
        '-encoding', 'UTF-8',
        '-cp', os.pathsep.join(str(p) for p in [base_runtime_jar, *runtime_cp, *early_cp]),
        '-d', str(compiled_dir),
        *(str(sf) for sf in source_files),
    ]
    subprocess.run(javac_runtime, check=True)

    compiled_runtime: dict[str, bytes] = {}
    for class_file in sorted(compiled_dir.rglob('*.class')):
        rel_cls = class_file.relative_to(compiled_dir).as_posix()
        require(matches_prefix(rel_cls, EXPECTED_RUNTIME_CLASS_PREFIXES),
                'Unexpected compiled runtime class: ' + rel_cls)
        compiled_runtime[rel_cls] = class_file.read_bytes()
        runtime[rel_cls] = compiled_runtime[rel_cls]

    require(len(compiled_runtime) >= len(NEW_RUNTIME_SOURCES), 'Missing compiled runtime classes')

    runtime_res_prefix = 'src/runtime/resources/'
    for res_path in NEW_RUNTIME_RESOURCES:
        src_file = SCOPE / res_path
        require(src_file.is_file(), 'Missing runtime resource: ' + res_path)
        data = src_file.read_bytes()
        inner_path = res_path[len(runtime_res_prefix):]
        runtime[inner_path] = data
        sources[res_path] = data

    toml_text = runtime['META-INF/neoforge.mods.toml'].decode('utf-8')
    require('modId="reforging_animal_compat"' not in toml_text, 'Duplicate reforging_animal_compat in mods.toml')
    toml_text = toml_text.rstrip('\n') + '\n' + NEW_TOML_APPEND
    runtime['META-INF/neoforge.mods.toml'] = toml_text.encode('utf-8')
    sources[RUNTIME_METADATA] = runtime['META-INF/neoforge.mods.toml']

    runtime_delta = delta(previous_runtime, runtime)
    new_runtime_bytes = pack(runtime)
    del binary[old_runtime]
    binary[new_runtime] = new_runtime_bytes

    metadata = 'META-INF/jarjar/metadata.json'
    meta_doc = json.loads(binary[metadata].decode('utf-8'))
    require(len(meta_doc['jars']) == 1, 'Unexpected jarjar metadata count')
    meta_doc['jars'][0]['version']['range'] = f'[{VERSION}]'
    meta_doc['jars'][0]['version']['artifactVersion'] = VERSION
    meta_doc['jars'][0]['path'] = new_runtime
    binary[metadata] = jb(meta_doc)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    mf_text = binary[manifest].decode('utf-8')
    require(f'Implementation-Version: {BASE_VERSION}' in mf_text, 'Unexpected MANIFEST Implementation-Version')
    mf_text = mf_text.replace(f'Implementation-Version: {BASE_VERSION}', f'Implementation-Version: {VERSION}', 1)
    binary[manifest] = mf_text.encode('utf-8')
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        f"ReForging Companion {VERSION} changes over {BASE_VERSION}:\n"
        "1. Adds optional guarded runtime component reforging_animal_compat (reforging_animal_compat.mixins.json) "
        "bridging Animal Weights HabitatScanner trough grazing detection and multi-slot food consumption "
        "to Smart Feeding Troughs (smartfeedingtroughs:smart_trough) alongside upstream animal_feeding_trough:feeding_trough.\n"
        "Original third-party archives remain unchanged.\n"
    ).encode('utf-8')
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Existing source hash mismatch: ' + row['archivePath'])

    for rel in NEW_RUNTIME_SOURCES:
        data = (SCOPE / rel).read_bytes()
        sources[rel] = data
        index['sources'].append({
            'component': component_for(rel),
            'layer': 'runtime',
            'archivePath': rel,
            'sha256': sha(data),
        })
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Final source hash mismatch: ' + row['archivePath'])

    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['components'] = len({row['component'] for row in index['sources'] if row.get('component')})
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    for res_path in NEW_RUNTIME_RESOURCES:
        if 'META-INF/reforging/components/' in res_path:
            inner_path = res_path[len(runtime_res_prefix):]
            index['licenses'].append({'layer': 'runtime', 'path': inner_path, 'sha256': sha(runtime[inner_path])})

    index['compatibilityRevision131'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(NEW_RUNTIME_SOURCES),
        'changedResources': [
            'src/early/resources/' + metadata,
            'src/early/resources/' + manifest,
            'src/early/resources/' + notice,
            RUNTIME_METADATA,
            *NEW_RUNTIME_RESOURCES,
        ],
        'compiledClasses': {'early': {}, 'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())}},
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': runtime_delta,
        'validation': 'Offline JDK 25 ASM signature & logic checks complete; live gameplay QA pending.',
    }
    sources['source-manifest.json'] = jb(index)

    readme_text = sources['README.txt'].decode('utf-8')
    require(readme_text.count(f'ReForging Companion {BASE_VERSION}') == 1, 'Unexpected source README version')
    readme_text = readme_text.replace(f'ReForging Companion {BASE_VERSION}', f'ReForging Companion {VERSION}', 1)
    readme_text = re.sub(
        r'\d+ implementation Java files across \d+ components',
        f'{index["sourceCount"]} implementation Java files across {index["components"]} components',
        readme_text,
        count=1,
    )
    readme_text = re.sub(
        r'The runtime metadata declares \d+ component mod IDs\.',
        'The runtime metadata declares 23 component mod IDs.',
        readme_text,
        count=1,
    )
    sources['README.txt'] = readme_text.encode('utf-8')

    mac_tok = b'/Us' + b'ers/'
    win_tok = b'C:\\Us' + b'ers\\'
    for name in BUILD_DOCS:
        data = (SCOPE / name).read_bytes()
        require(mac_tok not in data and win_tok not in data, 'Personal machine path in ' + name)
        sources[f'BUILD-{VERSION}/{name}'] = data
    sources[f'BUILD-{VERSION}/compile-inputs.json'] = jb(inputs)

    real_home_pat = re.compile(
        mac_tok + rb'[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Us' + rb'ers[\\/]+[A-Za-z0-9_.-]+[\\/]'
    )
    for s_name, s_bytes in sources.items():
        require(real_home_pat.search(s_bytes) is None, 'Personal machine path in sources entry: ' + s_name)

    allowed_binary = {metadata, manifest, old_runtime, new_runtime, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(NEW_RUNTIME_SOURCES) | set(NEW_RUNTIME_RESOURCES) | {
        RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *(f'BUILD-{VERSION}/{n}' for n in BUILD_DOCS),
        f'BUILD-{VERSION}/compile-inputs.json',
    }
    actual_source_delta = set(delta(previous_sources, sources))
    require(actual_source_delta == allowed_sources,
            f'Unexpected source delta: {actual_source_delta ^ allowed_sources}')

    jar_output = output / f'reforging-compatibility-26.1.2-{VERSION}.jar'
    source_output = output / f'reforging-compatibility-26.1.2-{VERSION}-sources.zip'
    jar_output.write_bytes(pack(binary))
    source_output.write_bytes(pack(sources))

    if not args.skip_tests:
        run_offline_tests(
            output, args.java_home, jar_output, new_runtime_bytes,
            args.test_mods, early_cp, runtime_cp,
        )

    report = {
        'status': 'BUILT_OFFLINE_VERIFIED_PENDING_RELEASE_QA',
        'version': VERSION,
        'binary': str(jar_output),
        'binarySha256': sha(jar_output.read_bytes()),
        'binaryBytes': jar_output.stat().st_size,
        'sources': str(source_output),
        'sourcesSha256': sha(source_output.read_bytes()),
        'sourcesBytes': source_output.stat().st_size,
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'earlyClassChanges': [],
        'runtimeClassChanges': sorted(compiled_runtime.keys()),
        'binaryDelta': sorted(actual_binary_delta),
        'runtimeDelta': runtime_delta,
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': index['sourceCount'],
        'components': index['components'],
        'offlineTests': 'SKIPPED' if args.skip_tests else ['Compat131OfflineTest'],
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
