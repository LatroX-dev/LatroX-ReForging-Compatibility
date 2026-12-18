#!/usr/bin/env python3
"""Build Companion 1.0.28 from frozen 1.0.27 with ShulkerShellCompatProvider; no live game runs or profile writes."""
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
VERSION = '1.0.28'
BASE_VERSION = '1.0.27'
BASE_DIR = ROOT / 'private/release-0.76.0/upload-staging'
BINARY_SHA = '42d511a7d0b0b2e4aca8af50cfe6e27013088e264caac98a02bd9875d2eff65c'
SOURCES_SHA = '900720b28bbbce47fe777cb44315e46d2d6779833eab636715bb576b61b61bbe'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

NEW_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/supplementaries/ShulkerShellCompatProvider.java',
)

EXPECTED_EARLY_CLASSES = {
    'net/latrox/reforging/supplementaries/ShulkerShellCompatProvider.class',
    'net/latrox/reforging/supplementaries/ShulkerShellCompatProvider$Processor.class',
}

SERVICE_PATH = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
EARLY_SERVICE = 'src/early/resources/' + SERVICE_PATH
NEW_PROVIDER = 'net.latrox.reforging.supplementaries.ShulkerShellCompatProvider'

BUILD_DOCS = (
    'build_companion128.py',
    'README.md',
    'integration.json',
    'tests/ShulkerShell128OfflineTest.java',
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
            info = zipfile.ZipInfo(name, (2026, 12, 4, 19, 30, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            archive.writestr(info, data)
    return output.getvalue()


def jb(value) -> bytes:
    return (json.dumps(value, indent=2, ensure_ascii=False) + '\n').encode('utf-8')


def delta(before: dict[str, bytes], after: dict[str, bytes]) -> list[str]:
    return sorted(n for n in before.keys() | after.keys() if before.get(n) != after.get(n))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    parser.add_argument('--supplementaries-jar', type=Path, required=True)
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
    require(not (compiled_early.keys() & previous_binary.keys()), 'New early classes collide with 1.0.27')
    binary.update(compiled_early)

    require(binary[SERVICE_PATH] == sources[EARLY_SERVICE], 'Early service/source mismatch in 1.0.27')
    existing_services = [s for s in binary[SERVICE_PATH].decode('utf-8').splitlines() if s.strip() and not s.startswith('#')]
    require(len(existing_services) == 48 and NEW_PROVIDER not in existing_services, 'Unexpected service list in 1.0.27')
    new_service = ('\n'.join(existing_services + [NEW_PROVIDER]) + '\n').encode('utf-8')
    binary[SERVICE_PATH] = new_service
    sources[EARLY_SERVICE] = new_service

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
        b"1. Adds early ClassProcessor (net.latrox.reforging.supplementaries.ShulkerShellCompatProvider) "
        b"restoring vanilla default components on Supplementaries ShulkerShellItem in memory with "
        b"structural fail-closed validation so minecraft:shulker_shell remains compatible with ReMatter "
        b"synthesis across all existing and new worlds.\n"
        b"Original third-party archives remain unchanged. Nested reforging-compatibility-runtime-1.0.27.jar "
        b"and all prior classes remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    for name in NEW_EARLY_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        index['sources'].append({
            'component': 'supplementaries-shulker-shell-compat',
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
    index['compatibilityRevision128'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(NEW_EARLY_SOURCES),
        'changedResources': [EARLY_SERVICE, 'src/early/resources/' + manifest, 'src/early/resources/' + notice],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': [],
        'validation': 'Offline JDK 25 ASM structural verify + BasicVerifier + negative fail-closed check against Supplementaries ShulkerShellItem; live gameplay QA pending.',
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

    allowed_binary = EXPECTED_EARLY_CLASSES | {SERVICE_PATH, manifest, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(NEW_EARLY_SOURCES) | {
        EARLY_SERVICE, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        'source-manifest.json', 'README.txt',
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

    tests_dir = output / 'tests-classes'
    tests_dir.mkdir(parents=True)
    test_cp = os.pathsep.join([str(jar_output), *map(str, early_cp)])
    comp_test = subprocess.run([
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', test_cp, '-d', str(tests_dir),
        str(SCOPE / 'tests/ShulkerShell128OfflineTest.java'),
    ], capture_output=True, text=True)
    (output / 'compile-tests.log').write_text(comp_test.stdout + comp_test.stderr)
    require(comp_test.returncode == 0, 'javac failed for tests:\n' + comp_test.stdout + comp_test.stderr)

    run_test = subprocess.run([
        str(args.java_home / 'bin/java'), '-Xverify:all', '-ea',
        '-cp', os.pathsep.join([str(tests_dir), test_cp]),
        'ShulkerShell128OfflineTest', str(args.supplementaries_jar.resolve()), str(jar_output),
    ], capture_output=True, text=True)
    (output / 'ShulkerShell128OfflineTest.log').write_text(run_test.stdout + run_test.stderr)
    require(run_test.returncode == 0 and 'ALL COMPANION 1.0.28 OFFLINE TESTS PASSED!' in run_test.stdout,
            'Offline tests failed:\n' + run_test.stdout + run_test.stderr)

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
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': index['sourceCount'],
        'offlineTests': ['ShulkerShell128OfflineTest'],
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
