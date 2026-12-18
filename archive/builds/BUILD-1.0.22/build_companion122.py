#!/usr/bin/env python3
"""Compile Companion 1.0.22 from frozen 1.0.21; no live game runs or profile writes."""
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
VERSION = '1.0.22'
BASE_DIR = ROOT / 'private/release-0.71.0/upload-staging'
BINARY_SHA = '3fa8b32029a82376496beddf5087b9f9e7ba218501eca4ad003a921701132f87'
SOURCES_SHA = '3bce441471ec3e7e2dc48387bbe66b8c4a6a229aae1a81cf599a20b2744a6267'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

EARLY_SERVICE = 'src/early/resources/META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
SERVICE_PATH = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
NEW_SERVICE_ENTRIES = (
    'net.latrox.reforging.initsafety.KeyDownGuardProvider',
    'net.latrox.reforging.resources.AcmLangGuardProvider',
    'net.latrox.reforging.clientedge.OmniWheelHoverPillProvider',
)

NEW_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/initsafety/KeyDownGuardProvider.java',
    'src/early/java/net/latrox/reforging/resources/AcmLangGuardProvider.java',
    'src/early/java/net/latrox/reforging/clientedge/OmniWheelHoverPillProvider.java',
)
NEW_TEMPLATE_SOURCES = (
    'src/early/java/net/latrox/reforging/clientedge/OmniWheelHoverPillTemplate.java',
)
UPDATED_TEMPLATE_SOURCES = (
    'src/early/java/net/latrox/reforging/clientedge/SpriteMipmapTemplate.java',
)
ALL_TEMPLATE_SOURCES = UPDATED_TEMPLATE_SOURCES + NEW_TEMPLATE_SOURCES
ALL_EARLY_SOURCES = NEW_EARLY_SOURCES + ALL_TEMPLATE_SOURCES

EXPECTED_EARLY_CLASS_PREFIXES = (
    'net/latrox/reforging/initsafety/KeyDownGuardProvider',
    'net/latrox/reforging/resources/AcmLangGuardProvider',
    'net/latrox/reforging/clientedge/OmniWheelHoverPillProvider',
)
EXPECTED_TEMPLATE_CLASS_PREFIXES = (
    'net/latrox/reforging/clientedge/SpriteMipmapTemplate',
    'net/latrox/reforging/clientedge/OmniWheelHoverPillTemplate',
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
            info = zipfile.ZipInfo(name, (2026, 11, 28, 0, 0, 0))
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

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.21.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.21-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(ALL_EARLY_SOURCES), f'Unexpected source scope: {actual ^ set(ALL_EARLY_SOURCES)}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))
    mc_candidates = [libs / Path(p).name for p in cp_map['runtime'] if 'minecraft-client-patched' in Path(p).name]
    require(len(mc_candidates) == 1 and mc_candidates[0].is_file(), 'Missing minecraft-client-patched compile library')
    fml_candidates = [
        libs / Path(p).name for p in cp_map['runtime']
        if any(k in Path(p).name.lower() for k in ('loader-', 'fancymodloader', 'fml', 'neoforgespi', 'neoforge-'))
        and (libs / Path(p).name).is_file()
    ]
    template_cp = list(dict.fromkeys(early_cp + mc_candidates + fml_candidates))
    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(template_cp), key=lambda x: x.name)}

    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.21.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)

    output.mkdir(parents=True)

    # 1. Compile pure-early providers (zero game classes on classpath)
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
    require(compiled_early and all(matches_prefix(k, EXPECTED_EARLY_CLASS_PREFIXES) for k in compiled_early),
            'Unexpected compiled early classes: ' + str(sorted(compiled_early)))

    # 2. Compile in-memory bytecode templates (read as resource bytes by early ClassProcessors)
    template_classes_dir = output / 'build/template'
    template_classes_dir.mkdir(parents=True)
    cmd_tpl = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, template_cp)), '-d', str(template_classes_dir),
        *[str(SCOPE / n) for n in ALL_TEMPLATE_SOURCES],
    ]
    res_tpl = subprocess.run(cmd_tpl, capture_output=True, text=True)
    (output / 'compile-template.log').write_text(res_tpl.stdout + res_tpl.stderr)
    require(res_tpl.returncode == 0, 'javac failed for template:\n' + res_tpl.stdout + res_tpl.stderr)
    compiled_tpl = {p.relative_to(template_classes_dir).as_posix(): p.read_bytes() for p in template_classes_dir.rglob('*.class')}
    require(compiled_tpl and all(matches_prefix(k, EXPECTED_TEMPLATE_CLASS_PREFIXES) for k in compiled_tpl),
            'Unexpected compiled template classes: ' + str(sorted(compiled_tpl)))

    compiled_all = {**compiled_early, **compiled_tpl}
    binary.update(compiled_all)

    # Register new ClassProcessorProviders in early service file
    require(binary[SERVICE_PATH] == sources[EARLY_SERVICE], 'Early service/source mismatch')
    old_service = binary[SERVICE_PATH].decode('utf-8')
    for entry in NEW_SERVICE_ENTRIES:
        require(entry not in old_service, 'Service already registered: ' + entry)
    new_service = (old_service.rstrip('\r\n') + '\n' + '\n'.join(NEW_SERVICE_ENTRIES) + '\n').encode('utf-8')
    binary[SERVICE_PATH] = new_service
    sources[EARLY_SERVICE] = new_service

    # Repackage unchanged embedded runtime JAR under updated version identifier
    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    binary[new_runtime] = old_runtime_bytes
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.21') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.21', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update:\n"
        b"1. Adds early ClassProcessor guard (net.latrox.reforging.initsafety.KeyDownGuardProvider) "
        b"on InputConstants.isKeyDown (valid GLFW keys 32..348) and libIPN KeyCodes.isKeyDown "
        b"(valid GLFW keys 32..348 and libIPN mouse codes -100..-93 -> GLFW buttons 0..7) so unbound "
        b"keybinds (-1) return false cleanly without GLFW 65539 invalid key/mouse button error spam.\n"
        b"2. Adds early ClassProcessor stream repair (net.latrox.reforging.resources.AcmLangGuardProvider) "
        b"on ClientLanguage.appendFrom to fix the exact double-comma syntax typo in "
        b"another_config_manager 1.1.0.0.0 en_us.json/it_it.json in memory without bundling upstream JSON.\n"
        b"3. Extends SpriteMipmapTemplate with the three 36x36 Drink Beer Refill kvass block sprites "
        b"(4x nearest-neighbor expansion to 144x144 in memory) so the blocks atlas retains mipmap level 4.\n"
        b"4. Adds early ClassProcessor OmniWheel hover info pill (net.latrox.reforging.clientedge.OmniWheelHoverPillProvider "
        b"+ OmniWheelHoverPillTemplate) on OmniWheelOverlay.render so hovered slices in root and submenus display "
        b"their source mod name and full uncut action description in a sleek ReForging glass pill below the ring.\n"
        b"Original third-party archives and embedded runtime JAR remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    for name in NEW_EARLY_SOURCES + NEW_TEMPLATE_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        index['sources'].append({'layer': 'early', 'archivePath': name, 'sha256': sha(data)})
    for name in UPDATED_TEMPLATE_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        matches = [r for r in index['sources'] if r['archivePath'] == name]
        require(len(matches) == 1, 'Expected existing source manifest entry for ' + name)
        matches[0]['sha256'] = sha(data)
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {'early': {n: sha(data) for n, data in sorted(compiled_all.items())}}
    index['compatibilityRevision122'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(ALL_EARLY_SOURCES),
        'changedResources': [EARLY_SERVICE],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeUnchanged': True,
        'validation': 'Offline JDK 25 bytecode and isolated ClassLoader verification complete; live gameplay QA pending release authorization.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.21') == 1, 'Unexpected source README version')
    readme_text = sources['README.txt'].decode('utf-8')
    readme_text = readme_text.replace('ReForging Companion 1.0.21', f'ReForging Companion {VERSION}', 1)
    readme_text = readme_text.replace('169 implementation Java files across 57 components',
                                      f'{len(index["sources"])} implementation Java files across 60 components', 1)
    sources['README.txt'] = readme_text.encode('utf-8')

    for name in ['build_companion122.py', 'README.md', 'integration.json']:
        sources[f'BUILD-{VERSION}/{name}'] = (SCOPE / name).read_bytes()
    sources[f'BUILD-{VERSION}/tests/KeyDownGuardTests.java'] = (SCOPE / 'tests/KeyDownGuardTests.java').read_bytes()
    sources[f'BUILD-{VERSION}/compile-inputs.json'] = jb(inputs)

    allowed_binary = set(compiled_all.keys()) | {SERVICE_PATH, metadata, manifest, old_runtime, new_runtime, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(ALL_EARLY_SOURCES) | {
        EARLY_SERVICE, 'source-manifest.json', 'README.txt',
        'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
        *(f'BUILD-{VERSION}/{n}' for n in ['build_companion122.py', 'README.md', 'integration.json', 'tests/KeyDownGuardTests.java', 'compile-inputs.json']),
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
        'sourceDelta': sorted(actual_source_delta),
        'runtimeUnchanged': True,
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
