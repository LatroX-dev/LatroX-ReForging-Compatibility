#!/usr/bin/env python3
"""Compile Companion 1.0.25 from frozen 1.0.24; no live game runs or profile writes."""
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
VERSION = '1.0.25'
BASE_DIR = ROOT / 'private/release-0.73.2/upload-staging'
BINARY_SHA = '86b1ac567f3944253a2c7b8fc7341bb4ed4bb0b083fd6661ab7d0264627e989c'
SOURCES_SHA = '742a9a2ecade7ef7dccded18c927ef135261247dad4b86bd5eb8a102c0205312'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

UPDATED_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/currency/CurrencyVisualProvider.java',
)

EXPECTED_EARLY_CLASSES = {
    'net/latrox/reforging/currency/CurrencyVisualProvider.class',
    'net/latrox/reforging/currency/CurrencyVisualProvider$Processor.class',
}

BUILD_DOCS = (
    'build_companion125.py',
    'README.md',
    'integration.json',
    'tests/CurrencyVisual125OfflineTest.java',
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
            info = zipfile.ZipInfo(name, (2026, 11, 30, 17, 0, 0))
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
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.24.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.24-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(UPDATED_EARLY_SOURCES), f'Unexpected source scope: {actual ^ set(UPDATED_EARLY_SOURCES)}')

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
        *[str(SCOPE / n) for n in UPDATED_EARLY_SOURCES],
    ]
    res_early = subprocess.run(cmd_early, capture_output=True, text=True)
    (output / 'compile-early.log').write_text(res_early.stdout + res_early.stderr)
    require(res_early.returncode == 0, 'javac failed for early:\n' + res_early.stdout + res_early.stderr)
    compiled_early = {p.relative_to(early_classes_dir).as_posix(): p.read_bytes() for p in early_classes_dir.rglob('*.class')}
    require(set(compiled_early) == EXPECTED_EARLY_CLASSES,
            'Unexpected compiled early classes: ' + str(sorted(compiled_early)))

    binary.update(compiled_early)

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.24') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.24', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update:\n"
        b"1. Admits the independently reviewed Ember's Questing 1.11.0 QuestScreen RC wallet "
        b"presentation class SHA-256 in CurrencyVisualProvider.REVIEWED_UPDATES after verifying "
        b"the unchanged updateHeader() balance/Money.enabled() bytecode anchor; MoneyReward, "
        b"MoneyTask, Money, and bundled LDLib2 TextElementRenderer hashes remain byte-identical "
        b"and all unreviewed revisions still fail closed.\n"
        b"Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_path = {row['archivePath']: row for row in index['sources']}
    for name in UPDATED_EARLY_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name in by_path, 'Expected existing early source entry: ' + name)
        by_path[name]['sha256'] = sha(data)
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {
        'early': {n: sha(data) for n, data in sorted(compiled_early.items())},
        'runtime': {},
    }
    index['compatibilityRevision125'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(UPDATED_EARLY_SOURCES),
        'changedResources': [],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': [],
        'validation': 'Offline JDK 25 bytecode verification against Ember\'s Questing 1.11.0 complete; live gameplay QA pending release authorization.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.24') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(
        b'ReForging Companion 1.0.24',
        f'ReForging Companion {VERSION}'.encode('utf-8'),
        1,
    )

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

    allowed_binary = EXPECTED_EARLY_CLASSES | {manifest, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta <= allowed_binary and 'net/latrox/reforging/currency/CurrencyVisualProvider.class' in actual_binary_delta,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(UPDATED_EARLY_SOURCES) | {
        'source-manifest.json', 'README.txt',
        'src/early/resources/' + manifest, 'src/early/resources/' + notice,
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

    report = {
        'status': 'DEVELOPMENT_BUILT_OFFLINE_VERIFIED_PENDING_RELEASE_QA',
        'version': VERSION,
        'binary': str(jar_output),
        'binarySha256': sha(jar_output.read_bytes()),
        'sources': str(source_output),
        'sourcesSha256': sha(source_output.read_bytes()),
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'compiledClasses': compiled_hashes,
        'binaryDelta': sorted(actual_binary_delta),
        'runtimeDelta': [],
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
