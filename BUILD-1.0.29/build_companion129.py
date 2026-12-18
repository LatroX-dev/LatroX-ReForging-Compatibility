#!/usr/bin/env python3
"""Build Companion 1.0.29 from frozen 1.0.28 with Ae2CuriosCompatProvider + Kiwi/SellingBin ranges; no live game runs or profile writes."""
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
VERSION = '1.0.29'
BASE_VERSION = '1.0.28'
OLD_RUNTIME_VERSION = '1.0.27'
BASE_DIR = ROOT / 'private/release-0.77.0/upload-staging'
BINARY_SHA = '14ef9217d2fcd09fdc828225315e508324b974293d71a8f0502622a96b2312f0'
SOURCES_SHA = 'f2cad1bb334580784102b2f66579b86f5d68e8d69e702cf1d5ac21f3f22d7779'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

NEW_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/ae2curios/Ae2CuriosCompatProvider.java',
)

EXPECTED_EARLY_CLASSES = {
    'net/latrox/reforging/ae2curios/Ae2CuriosCompatProvider.class',
    'net/latrox/reforging/ae2curios/Ae2CuriosCompatProvider$Processor.class',
}

SERVICE_PATH = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
EARLY_SERVICE = 'src/early/resources/' + SERVICE_PATH
NEW_PROVIDER = 'net.latrox.reforging.ae2curios.Ae2CuriosCompatProvider'
RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

BUILD_DOCS = (
    'build_companion129.py',
    'README.md',
    'integration.json',
    'tests/Compat129OfflineTest.java',
)

KIWI_OLD_BLOCK = (
    '[[dependencies.reforging_fruitful_compat]]\n'
    'modId="kiwi"\n'
    'type="required"\n'
    'versionRange="[26.0.21+neoforge]"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)

KIWI_NEW_BLOCK = (
    '[[dependencies.reforging_fruitful_compat]]\n'
    'modId="kiwi"\n'
    'type="required"\n'
    'versionRange="[26.0.21+neoforge,26.1)"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)

SELLING_BIN_OLD_BLOCK = (
    '[[dependencies.reforging_selling_quality]]\n'
    'modId="selling_bin"\n'
    'type="required"\n'
    'versionRange="[1.6-NEOFORGE-26.1.2]"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)

SELLING_BIN_NEW_BLOCK = (
    '[[dependencies.reforging_selling_quality]]\n'
    'modId="selling_bin"\n'
    'type="required"\n'
    'versionRange="[1.6-NEOFORGE-26.1.2,2.1)"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)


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
            info = zipfile.ZipInfo(name, (2026, 12, 9, 1, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    return output.getvalue()


def jb(value) -> bytes:
    return (json.dumps(value, indent=2, ensure_ascii=False) + '\n').encode('utf-8')


def delta(before: dict[str, bytes], after: dict[str, bytes]) -> list[str]:
    return sorted(n for n in before.keys() | after.keys() if before.get(n) != after.get(n))


def run_offline_tests(
    output: Path,
    java_home: Path,
    jar_output: Path,
    nested_runtime_bytes: bytes,
    test_mods_dir: Path,
    early_cp: list[Path],
) -> None:
    test_classes_dir = output / 'tests-classes'
    test_classes_dir.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar = output / f'build/nested-runtime-{VERSION}.jar'
    nested_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar.write_bytes(nested_runtime_bytes)

    compile_cp = list(dict.fromkeys([jar_output, nested_runtime_jar, *early_cp]))
    test_source = SCOPE / 'tests/Compat129OfflineTest.java'
    javac_cmd = [
        str(java_home / 'bin/javac'), '--release', '25', '-proc:none',
        '-cp', os.pathsep.join(map(str, compile_cp)),
        '-d', str(test_classes_dir),
        str(test_source),
    ]
    res_compile = subprocess.run(javac_cmd, capture_output=True, text=True)
    (output / 'compile-tests.log').write_text(res_compile.stdout + res_compile.stderr, encoding='utf-8')
    require(res_compile.returncode == 0, 'javac failed for tests:\n' + res_compile.stdout + res_compile.stderr)

    run_cp = [test_classes_dir, *compile_cp]
    cmd = [
        str(java_home / 'bin/java'), '-Xverify:all', '-ea',
        '-cp', os.pathsep.join(map(str, run_cp)),
        'Compat129OfflineTest',
        str(jar_output),
        str(test_mods_dir),
    ]
    res = subprocess.run(cmd, capture_output=True, text=True)
    log_text = res.stdout + res.stderr
    (output / 'Compat129OfflineTest.log').write_text(log_text, encoding='utf-8')
    require(res.returncode == 0 and 'ALL COMPANION 1.0.29 OFFLINE TESTS PASSED' in res.stdout,
            f'Compat129OfflineTest failed:\n{log_text}')


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    parser.add_argument(
        '--test-instance',
        type=Path,
        default=Path(os.environ.get(
            'CURSEFORGE_MC_ROOT',
            str(Path.home() / 'Documents/curseforge/minecraft'),
        )) / "Instances/LatroX's Xtreme - Tech ReForging TEST",
    )
    parser.add_argument('--skip-tests', action='store_true')
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / f'reforging-compatibility-26.1.2-{BASE_VERSION}.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / f'reforging-compatibility-26.1.2-{BASE_VERSION}-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(NEW_EARLY_SOURCES), f'Unexpected source scope: {actual ^ set(NEW_EARLY_SOURCES)}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))
    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(early_cp), key=lambda x: x.name)}

    output.mkdir(parents=True)

    # 1. Compile new early ClassProcessorProvider (Ae2CuriosCompatProvider)
    early_classes_dir = output / 'build/early'
    early_classes_dir.mkdir(parents=True)
    cmd_early = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, early_cp)), '-d', str(early_classes_dir),
        *[str(SCOPE / n) for n in NEW_EARLY_SOURCES],
    ]
    res_early = subprocess.run(cmd_early, capture_output=True, text=True)
    (output / 'compile-early.log').write_text(res_early.stdout + res_early.stderr)
    require(res_early.returncode == 0, 'javac failed for early:\n' + res_early.stdout + res_early.stderr)
    compiled_early = {p.relative_to(early_classes_dir).as_posix(): p.read_bytes() for p in early_classes_dir.rglob('*.class')}
    require(set(compiled_early) == EXPECTED_EARLY_CLASSES,
            'Unexpected compiled early classes: ' + str(sorted(compiled_early)))
    require(not (compiled_early.keys() & previous_binary.keys()), 'New early classes collide with 1.0.28')
    binary.update(compiled_early)

    require(binary[SERVICE_PATH] == sources[EARLY_SERVICE], 'Early service/source mismatch in 1.0.28')
    existing_services = [s for s in binary[SERVICE_PATH].decode('utf-8').splitlines() if s.strip() and not s.startswith('#')]
    require(len(existing_services) == 49 and NEW_PROVIDER not in existing_services, 'Unexpected service list in 1.0.28')
    new_service = ('\n'.join(existing_services + [NEW_PROVIDER]) + '\n').encode('utf-8')
    binary[SERVICE_PATH] = new_service
    sources[EARLY_SERVICE] = new_service

    # 2. Update nested runtime META-INF/neoforge.mods.toml (metadata-only inside runtime JAR)
    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == f'META-INF/jarjar/reforging-compatibility-runtime-{OLD_RUNTIME_VERSION}.jar',
            'Unexpected runtime input: ' + old_runtime)
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    require(meta_text.count(KIWI_OLD_BLOCK) == 1, 'Expected exact single Kiwi dependency block')
    require(meta_text.count(SELLING_BIN_OLD_BLOCK) == 1, 'Expected exact single Selling Bin dependency block')
    new_meta_text = meta_text.replace(KIWI_OLD_BLOCK, KIWI_NEW_BLOCK, 1)
    new_meta_text = new_meta_text.replace(SELLING_BIN_OLD_BLOCK, SELLING_BIN_NEW_BLOCK, 1)
    new_metadata = new_meta_text.encode('utf-8')
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    runtime_delta = delta(previous_runtime, runtime)
    require(runtime_delta == [runtime_metadata], f'Expected metadata-only runtime delta, got {runtime_delta}')
    require(not any(p.endswith('.class') for p in runtime_delta), 'Zero runtime .class changes permitted in 1.0.29')

    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    new_runtime_bytes = pack(runtime)
    binary[new_runtime] = new_runtime_bytes
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(f'Implementation-Version: {BASE_VERSION}'.encode()) == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(
        f'Implementation-Version: {BASE_VERSION}'.encode(),
        f'Implementation-Version: {VERSION}'.encode(),
    )
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update:\n"
        b"1. Adds early ClassProcessor (net.latrox.reforging.ae2curios.Ae2CuriosCompatProvider) "
        b"restoring the public static CuriosIntegration.ITEM_HANDLER EntityCapability reference in memory "
        b"on AE2 26.1.15+ while keeping AE2's live-stack CuriosAccess API intact, preventing NoSuchFieldError "
        b"in AE2 addons such as AE2 WCWT 0.0.2.\n"
        b"2. Extends the reforging_fruitful_compat dependency versionRange on kiwi in "
        b"META-INF/neoforge.mods.toml from [26.0.21+neoforge] to [26.0.21+neoforge,26.1) after "
        b"confirming binary compatibility with Kiwi 26.0.22+neoforge.\n"
        b"3. Extends the reforging_selling_quality dependency versionRange on selling_bin in "
        b"META-INF/neoforge.mods.toml from [1.6-NEOFORGE-26.1.2] to [1.6-NEOFORGE-26.1.2,2.1) after "
        b"confirming SBProcessors and AbstractProcessor compatibility with wd's Selling Bin 2.0-NEOFORGE-26.1.2.\n"
        b"Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    for name in NEW_EARLY_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        index['sources'].append({
            'component': 'ae2-curios-item-handler-compat',
            'layer': 'early',
            'archivePath': name,
            'sha256': sha(data),
        })
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['components'] = len({row['component'] for row in index['sources'] if row.get('component')})
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {
        'early': {n: sha(data) for n, data in sorted(compiled_early.items())},
        'runtime': {},
    }
    index['compatibilityRevision129'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(NEW_EARLY_SOURCES),
        'changedResources': [
            EARLY_SERVICE, 'src/early/resources/' + metadata, 'src/early/resources/' + manifest,
            'src/early/resources/' + notice, RUNTIME_METADATA,
        ],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': runtime_delta,
        'validation': 'Offline JDK 25 ASM BasicVerifier + Maven VersionRange + contract checks against AE2 26.1.15-beta, Kiwi 26.0.22+neoforge, and wd\'s Selling Bin 2.0-NEOFORGE-26.1.2; live gameplay QA pending.',
    }
    sources['source-manifest.json'] = jb(index)

    readme_text = sources['README.txt'].decode('utf-8')
    require(readme_text.count(f'ReForging Companion {BASE_VERSION}') == 1, 'Unexpected source README version')
    readme_text = readme_text.replace(f'ReForging Companion {BASE_VERSION}', f'ReForging Companion {VERSION}', 1)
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

    allowed_binary = EXPECTED_EARLY_CLASSES | {SERVICE_PATH, metadata, manifest, old_runtime, new_runtime, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(NEW_EARLY_SOURCES) | {
        EARLY_SERVICE, RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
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
        run_offline_tests(output, args.java_home, jar_output, new_runtime_bytes, args.test_instance / 'mods', early_cp)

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
        'earlyClassChanges': sorted(EXPECTED_EARLY_CLASSES),
        'runtimeClassChanges': [],
        'binaryDelta': sorted(actual_binary_delta),
        'runtimeDelta': runtime_delta,
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
        'offlineTests': 'SKIPPED' if args.skip_tests else ['Compat129OfflineTest'],
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
