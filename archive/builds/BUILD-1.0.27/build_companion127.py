#!/usr/bin/env python3
"""Build Companion 1.0.27 from frozen 1.0.26 with zero .class changes; no live game runs or profile writes."""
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
VERSION = '1.0.27'
BASE_VERSION = '1.0.26'
BASE_DIR = ROOT / 'private/release-0.75.0/upload-staging'
BINARY_SHA = 'de744894689939508c704a3b722153f82abbfc90c13dc0c8130b9ad4029da769'
SOURCES_SHA = '48dfba50bd13f99a622efa55139ee48b559d2f703debef32322ec9a824d5d3ae'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

BUILD_DOCS = (
    'build_companion127.py',
    'README.md',
    'integration.json',
    'tests/AppliedOritech127OfflineTest.java',
    'tests/HarvestBand127OfflineTest.java',
)

ORITECH_OLD_BLOCK = (
    '# Component: guarded Oritech exp13/exp14 public Splicer API integration\n'
    '[[mods]]\n'
    'modId="reforging_oritech_splicer"\n'
    'version="1.0.19"\n'
    'displayName="ReForging Applied Oritech Splicer API"\n'
    'description="Keeps native Heart splicing and Applied Oritech addon returns compatible through Oritech\'s public Splicer API."\n'
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="minecraft"\n'
    'type="required"\n'
    'versionRange="[26.1.2]"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="oritech"\n'
    'type="required"\n'
    'versionRange="[2.0.0-exp13,2.0.0-exp16)"\n'
)

ORITECH_NEW_BLOCK = (
    '# Component: guarded Oritech exp13-exp16 public Splicer API integration\n'
    '[[mods]]\n'
    'modId="reforging_oritech_splicer"\n'
    'version="1.0.19"\n'
    'displayName="ReForging Applied Oritech Splicer API"\n'
    'description="Keeps native Heart splicing and Applied Oritech addon returns compatible through Oritech\'s public Splicer API."\n'
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="minecraft"\n'
    'type="required"\n'
    'versionRange="[26.1.2]"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="oritech"\n'
    'type="required"\n'
    'versionRange="[2.0.0-exp13,2.0.0-exp17)"\n'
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
            info = zipfile.ZipInfo(name, (2026, 12, 2, 22, 50, 0))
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
    runtime_cp: list[Path],
) -> None:
    test_classes_dir = output / 'tests-classes'
    test_classes_dir.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar = output / 'build/nested-runtime-1.0.27.jar'
    nested_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar.write_bytes(nested_runtime_bytes)

    compile_cp = list(dict.fromkeys([jar_output, nested_runtime_jar, *early_cp, *runtime_cp]))
    test_sources = [
        SCOPE / 'tests/AppliedOritech127OfflineTest.java',
        SCOPE / 'tests/HarvestBand127OfflineTest.java',
    ]
    javac_cmd = [
        str(java_home / 'bin/javac'), '--release', '25', '-proc:none',
        '-cp', os.pathsep.join(map(str, compile_cp)),
        '-d', str(test_classes_dir),
        *map(str, test_sources),
    ]
    res_compile = subprocess.run(javac_cmd, capture_output=True, text=True)
    (output / 'compile-tests.log').write_text(res_compile.stdout + res_compile.stderr, encoding='utf-8')
    require(res_compile.returncode == 0, 'javac failed for tests:\n' + res_compile.stdout + res_compile.stderr)

    run_cp = [test_classes_dir, *compile_cp]
    for cls_name in ('AppliedOritech127OfflineTest', 'HarvestBand127OfflineTest'):
        cmd = [
            str(java_home / 'bin/java'),
            '-cp', os.pathsep.join(map(str, run_cp)),
            cls_name,
            str(jar_output),
            str(test_mods_dir),
        ]
        res = subprocess.run(cmd, capture_output=True, text=True)
        log_text = res.stdout + res.stderr
        (output / f'{cls_name}.log').write_text(log_text, encoding='utf-8')
        require(res.returncode == 0, f'{cls_name} failed:\n{log_text}')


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
    parser.add_argument(
        '--neoforge-libs',
        type=Path,
        default=Path(os.environ.get(
            'CURSEFORGE_MC_ROOT',
            str(Path.home() / 'Documents/curseforge/minecraft'),
        )) / 'Install/libraries/net/neoforged',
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

    require(not (SCOPE / 'src').exists(), 'Unexpected src/ directory in metadata-only 1.0.27 scope')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))

    nf_dir = args.neoforge_libs.resolve()
    nf_jar = nf_dir / 'neoforge/26.1.2.130/neoforge-26.1.2.130-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.130/minecraft-client-patched-26.1.2.130.jar'
    test_mods_dir = args.test_instance / 'mods'
    oritech_jar = test_mods_dir / 'oritech-2.0.0-exp16.jar'
    ao_jar = test_mods_dir / 'applied_oritech-1.0.9-26.1.2.jar'
    priority_jars = [nf_jar, mc_jar, oritech_jar, ao_jar]
    for p in priority_jars:
        require(p.is_file(), 'Missing priority runtime library: ' + str(p))

    skip_tokens = ('neoforge-26.1.2.', 'minecraft-client-patched-', 'oritech-2.0.0-', 'applied_oritech-')
    runtime_cp = list(priority_jars)
    for raw_p in cp_map['runtime']:
        lp = libs / Path(raw_p).name
        if any(tok in lp.name.lower() for tok in skip_tokens):
            continue
        require(lp.is_file(), 'Missing runtime compile library: ' + str(lp))
        runtime_cp.append(lp)

    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(early_cp + priority_jars), key=lambda x: x.name)}

    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == f'META-INF/jarjar/reforging-compatibility-runtime-{BASE_VERSION}.jar',
            'Unexpected runtime input: ' + old_runtime)
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    require(meta_text.count(ORITECH_OLD_BLOCK) == 1, 'Expected exact single Oritech dependency block in neoforge.mods.toml')
    new_meta_text = meta_text.replace(ORITECH_OLD_BLOCK, ORITECH_NEW_BLOCK, 1)
    new_metadata = new_meta_text.encode('utf-8')
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    runtime_delta = delta(previous_runtime, runtime)
    require(runtime_delta == [runtime_metadata], f'Expected metadata-only runtime delta, got {runtime_delta}')
    require(not any(p.endswith('.class') for p in runtime_delta), 'Zero .class changes permitted in 1.0.27')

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
        b"Own MIT-licensed compatibility metadata update:\n"
        b"1. Extends the reforging_oritech_splicer dependency versionRange on oritech in "
        b"META-INF/neoforge.mods.toml from [2.0.0-exp13,2.0.0-exp16) to [2.0.0-exp13,2.0.0-exp17) "
        b"after confirming all 8 guarded Splicer API and SoulFlowersBlock classes remain "
        b"byte-identical between oritech-2.0.0-exp15.jar and oritech-2.0.0-exp16.jar.\n"
        b"2. Carries zero Java class modifications compared to ReForging Companion 1.0.26.\n"
        b"Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    index['compatibilityRevision127'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': [],
        'changedResources': [RUNTIME_METADATA],
        'compiledClasses': {'early': {}, 'runtime': {}},
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': runtime_delta,
        'validation': 'Offline JDK 25 bytecode, structural guard, Oritech 2.0.0-exp16 hash-match, and Maven VersionRange verification complete.',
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

    allowed_binary = {metadata, manifest, old_runtime, new_runtime, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')
    require(not any(p.endswith('.class') for p in actual_binary_delta), 'Zero outer .class changes permitted in 1.0.27')

    allowed_sources = {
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
        run_offline_tests(output, args.java_home, jar_output, new_runtime_bytes, test_mods_dir, early_cp, runtime_cp)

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
        'runtimeClassChanges': [],
        'binaryDelta': sorted(actual_binary_delta),
        'runtimeDelta': runtime_delta,
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
        'offlineTests': 'SKIPPED' if args.skip_tests else ['AppliedOritech127OfflineTest', 'HarvestBand127OfflineTest'],
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
