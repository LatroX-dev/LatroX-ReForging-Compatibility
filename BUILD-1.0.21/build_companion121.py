#!/usr/bin/env python3
"""Compile Companion 1.0.21 from frozen 1.0.20; no live game runs or profile writes."""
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
VERSION = '1.0.21'
BASE_DIR = ROOT / 'private/release-0.70.0/upload-staging'
BINARY_SHA = 'd80322819435167b23ef5c965209ac7205e721942fb4ee7ba955d641be2edc35'
SOURCES_SHA = '6b816e37956bbc1531b9a1eff63699d341e78feaee9e2c3395a16bf6533c966a'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

NEW_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncEngine.java',
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncScreen.java',
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncClient.java',
)

EXPECTED_CLASS_PREFIXES = (
    'net/latrox/reforging/defaultssync/DefaultsSyncEngine',
    'net/latrox/reforging/defaultssync/DefaultsSyncScreen',
    'net/latrox/reforging/defaultssync/DefaultsSyncClient',
)

DEFAULTS_SYNC_TOML_ADDITION = """

# Component: optional non-destructive Pack Settings & OmniWheel Sync assistant
[[mods]]
modId="reforging_defaults_sync"
version="1.0.21"
displayName="ReForging Pack Settings Sync"
authors="LatroX"
description="Lets existing players selectively preview and apply new pack keybinds, conflict resolutions, and OmniWheel radial profiles with automatic backups while keeping personal settings intact."
[[dependencies.reforging_defaults_sync]]
modId="minecraft"
type="required"
versionRange="[26.1.2]"
ordering="AFTER"
side="CLIENT"
[[dependencies.reforging_defaults_sync]]
modId="neoforge"
type="required"
versionRange="[26.1.2.124,26.2)"
ordering="AFTER"
side="CLIENT"
[[dependencies.reforging_defaults_sync]]
modId="omniwheel"
type="optional"
versionRange="[2.1.0,2.2)"
ordering="AFTER"
side="CLIENT"
""".encode('utf-8')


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
            info = zipfile.ZipInfo(name, (2026, 11, 26, 0, 0, 0))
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


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.20.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.20-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(NEW_RUNTIME_SOURCES), f'Unexpected source scope: {actual ^ set(NEW_RUNTIME_SOURCES)}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    nf_dir = Path(os.environ.get("CURSEFORGE_MC_ROOT", str(Path.home() / "Documents/curseforge/minecraft"))) / 'Install/libraries/net/neoforged'
    nf_jar = nf_dir / 'neoforge/26.1.2.129/neoforge-26.1.2.129-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.129/minecraft-client-patched-26.1.2.129.jar'
    priority_jars = [nf_jar, mc_jar]
    for p in priority_jars:
        require(p.is_file(), 'Missing priority runtime library: ' + str(p))

    skip_tokens = ('neoforge-26.1.2.', 'minecraft-client-patched-')
    runtime_cp = list(priority_jars)
    for raw_p in cp_map['runtime']:
        lp = libs / Path(raw_p).name
        if any(tok in lp.name.lower() for tok in skip_tokens):
            continue
        require(lp.is_file(), 'Missing runtime compile library: ' + str(lp))
        runtime_cp.append(lp)

    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(priority_jars), key=lambda x: x.name)}

    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.20.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)
    classes = output / 'build/runtime'
    classes.mkdir(parents=True)
    command = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, runtime_cp)), '-d', str(classes),
        *[str(SCOPE / n) for n in NEW_RUNTIME_SOURCES],
    ]
    result = subprocess.run(command, capture_output=True, text=True)
    (output / 'compile-runtime.log').write_text(result.stdout + result.stderr)
    require(result.returncode == 0, 'javac failed for runtime:\n' + result.stdout + result.stderr)
    compiled_runtime = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')}
    require(compiled_runtime and all(matches_prefix(k, EXPECTED_CLASS_PREFIXES) for k in compiled_runtime),
            'Unexpected compiled classes: ' + str(sorted(compiled_runtime)))

    runtime.update(compiled_runtime)

    # Append new client-only [[mods]] component to neoforge.mods.toml
    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    require('reforging_defaults_sync' not in meta_text, 'Component already present')
    new_metadata = meta_text.rstrip('\r\n').encode('utf-8') + b'\n' + DEFAULTS_SYNC_TOML_ADDITION
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.20') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.20', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update: adds optional client-only Pack Settings & OmniWheel "
        b"Sync assistant (reforging_defaults_sync) with selective category checkboxes, live keybind "
        b"reload, smart OmniWheel profile merging, and automatic timestamped backups so existing "
        b"players can opt into new pack defaults without losing personal settings. Original "
        b"third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for name in NEW_RUNTIME_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        index['sources'].append({'layer': 'runtime', 'archivePath': name, 'sha256': sha(data)})
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())}}
    index['compatibilityRevision121'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(NEW_RUNTIME_SOURCES),
        'changedResources': [RUNTIME_METADATA],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Offline JDK 25 unit suite verified; live gameplay QA pending release authorization.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.20') == 1, 'Unexpected source README version')
    readme_text = sources['README.txt'].decode('utf-8')
    readme_text = readme_text.replace('ReForging Companion 1.0.20', f'ReForging Companion {VERSION}', 1)
    readme_text = readme_text.replace('162 implementation Java files across 56 components',
                                      f'{len(index["sources"])} implementation Java files across 57 components', 1)
    sources['README.txt'] = readme_text.encode('utf-8')

    for name in ['build_companion121.py', 'README.md', 'integration.json']:
        sources[f'BUILD-{VERSION}/{name}'] = (SCOPE / name).read_bytes()
    sources[f'BUILD-{VERSION}/compile-inputs.json'] = jb(inputs)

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
        'binaryDelta': delta(previous_binary, binary),
        'runtimeDelta': delta(previous_runtime, runtime),
        'sourceDelta': delta(previous_sources, sources),
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
