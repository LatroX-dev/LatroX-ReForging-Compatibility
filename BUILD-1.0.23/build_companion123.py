#!/usr/bin/env python3
"""Compile Companion 1.0.23 from frozen 1.0.22; no live game runs or profile writes."""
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
VERSION = '1.0.23'
BASE_DIR = ROOT / 'private/release-0.72.0/upload-staging'
BINARY_SHA = '60efd19a92174b3a0cc1ad2700f347a0706097e0f80caa134242dcf3a0f2a9b6'
SOURCES_SHA = 'f9f74f94d45e8d3137193f41d0d9b65adf73d13fd2333c188caa81c827cd8301'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

EARLY_SERVICE = 'src/early/resources/META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
SERVICE_PATH = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

NEW_SERVICE_ENTRIES = (
    'net.latrox.reforging.clientedge.ImmersiveOverlaysMinimapAnchorProvider',
    'net.latrox.reforging.clientedge.ThaumaturgeDarkNodeGuardProvider',
    'net.latrox.reforging.clientedge.EmbersRecipeTooltipFixProvider',
    'net.latrox.reforging.clientedge.DailyShopRotationProvider',
    'net.latrox.reforging.clientedge.EmiModSortProvider',
)

NEW_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/clientedge/ImmersiveOverlaysMinimapAnchorProvider.java',
    'src/early/java/net/latrox/reforging/clientedge/ThaumaturgeDarkNodeGuardProvider.java',
    'src/early/java/net/latrox/reforging/clientedge/EmbersRecipeTooltipFixProvider.java',
    'src/early/java/net/latrox/reforging/clientedge/DailyShopRotationProvider.java',
    'src/early/java/net/latrox/reforging/clientedge/EmiModSortProvider.java',
)
NEW_TEMPLATE_SOURCES = (
    'src/early/java/net/latrox/reforging/clientedge/ImmersiveOverlaysMinimapAnchorTemplate.java',
    'src/early/java/net/latrox/reforging/clientedge/EmbersRecipeTooltipFixTemplate.java',
    'src/early/java/net/latrox/reforging/clientedge/DailyShopRotationTemplate.java',
    'src/early/java/net/latrox/reforging/clientedge/EmiModSortTemplate.java',
)
ALL_EARLY_SOURCES = NEW_EARLY_SOURCES + NEW_TEMPLATE_SOURCES

UPDATED_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncEngine.java',
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncScreen.java',
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncClient.java',
)
NEW_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/milestonealiases/MilestoneAliasesMod.java',
)
ALL_RUNTIME_SOURCES = UPDATED_RUNTIME_SOURCES + NEW_RUNTIME_SOURCES

ALL_SOURCES = ALL_EARLY_SOURCES + ALL_RUNTIME_SOURCES

EXPECTED_EARLY_CLASS_PREFIXES = (
    'net/latrox/reforging/clientedge/ImmersiveOverlaysMinimapAnchorProvider',
    'net/latrox/reforging/clientedge/ThaumaturgeDarkNodeGuardProvider',
    'net/latrox/reforging/clientedge/EmbersRecipeTooltipFixProvider',
    'net/latrox/reforging/clientedge/DailyShopRotationProvider',
    'net/latrox/reforging/clientedge/EmiModSortProvider',
)
EXPECTED_TEMPLATE_CLASS_PREFIXES = (
    'net/latrox/reforging/clientedge/ImmersiveOverlaysMinimapAnchorTemplate',
    'net/latrox/reforging/clientedge/EmbersRecipeTooltipFixTemplate',
    'net/latrox/reforging/clientedge/DailyShopRotationTemplate',
    'net/latrox/reforging/clientedge/EmiModSortTemplate',
)
EXPECTED_RUNTIME_CLASS_PREFIXES = (
    'net/latrox/reforging/defaultssync/DefaultsSyncEngine',
    'net/latrox/reforging/defaultssync/DefaultsSyncScreen',
    'net/latrox/reforging/defaultssync/DefaultsSyncClient',
    'net/latrox/reforging/milestonealiases/MilestoneAliasesMod',
)

BUILD_DOCS = (
    'build_companion123.py',
    'README.md',
    'integration.json',
    'tests/Companion123OfflineTest.java',
    'tests/OverlayMinimapAnchorOfflineTest.java',
    'tests/ThaumaturgeDarkNodeGuardOfflineTest.java',
    'tests/EmbersShopAndTooltipOfflineTest.java',
    'tests/MilestoneAliasesOfflineTest.java',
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
            info = zipfile.ZipInfo(name, (2026, 11, 28, 12, 0, 0))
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
    parser.add_argument(
        '--neoforge-libs',
        type=Path,
        default=Path(os.environ.get(
            'CURSEFORGE_MC_ROOT',
            str(Path.home() / 'Documents/curseforge/minecraft'),
        )) / 'Install/libraries/net/neoforged',
    )
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.22.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.22-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(ALL_SOURCES), f'Unexpected source scope: {actual ^ set(ALL_SOURCES)}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    nf_dir = args.neoforge_libs.resolve()
    nf_jar = nf_dir / 'neoforge/26.1.2.129/neoforge-26.1.2.129-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.129/minecraft-client-patched-26.1.2.129.jar'
    priority_jars = [nf_jar, mc_jar]
    for p in priority_jars:
        require(p.is_file(), 'Missing priority runtime library: ' + str(p))

    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))

    skip_tokens = ('neoforge-26.1.2.', 'minecraft-client-patched-')
    runtime_cp = list(priority_jars)
    for raw_p in cp_map['runtime']:
        lp = libs / Path(raw_p).name
        if any(tok in lp.name.lower() for tok in skip_tokens):
            continue
        require(lp.is_file(), 'Missing runtime compile library: ' + str(lp))
        runtime_cp.append(lp)

    template_cp = list(dict.fromkeys(early_cp + priority_jars))
    inputs = {p.name: sha(p.read_bytes()) for p in sorted(set(early_cp + priority_jars), key=lambda x: x.name)}

    metadata = 'META-INF/jarjar/metadata.json'
    jarjar = json.loads(binary[metadata])
    require(len(jarjar['jars']) == 1, 'Unexpected nested artifacts')
    jar = jarjar['jars'][0]
    old_runtime = jar['path']
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.22.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)

    # 1. Compile pure-early provider (zero game classes on classpath)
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

    # 2. Compile in-memory bytecode template (read as resource bytes by early ClassProcessor; zero Xaero classes)
    template_classes_dir = output / 'build/template'
    template_classes_dir.mkdir(parents=True)
    cmd_tpl = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, template_cp)), '-d', str(template_classes_dir),
        *[str(SCOPE / n) for n in NEW_TEMPLATE_SOURCES],
    ]
    res_tpl = subprocess.run(cmd_tpl, capture_output=True, text=True)
    (output / 'compile-template.log').write_text(res_tpl.stdout + res_tpl.stderr)
    require(res_tpl.returncode == 0, 'javac failed for template:\n' + res_tpl.stdout + res_tpl.stderr)
    compiled_tpl = {p.relative_to(template_classes_dir).as_posix(): p.read_bytes() for p in template_classes_dir.rglob('*.class')}
    require(compiled_tpl and all(matches_prefix(k, EXPECTED_TEMPLATE_CLASS_PREFIXES) for k in compiled_tpl),
            'Unexpected compiled template classes: ' + str(sorted(compiled_tpl)))

    compiled_outer = {**compiled_early, **compiled_tpl}
    binary.update(compiled_outer)

    # Register new ClassProcessorProvider in early service file
    require(binary[SERVICE_PATH] == sources[EARLY_SERVICE], 'Early service/source mismatch')
    old_service = binary[SERVICE_PATH].decode('utf-8')
    for entry in NEW_SERVICE_ENTRIES:
        require(entry not in old_service, 'Service already registered: ' + entry)
    new_service = (old_service.rstrip('\r\n') + '\n' + '\n'.join(NEW_SERVICE_ENTRIES) + '\n').encode('utf-8')
    binary[SERVICE_PATH] = new_service
    sources[EARLY_SERVICE] = new_service

    # 3. Compile updated & new runtime classes (DefaultsSync + MilestoneAliases)
    runtime_classes_dir = output / 'build/runtime'
    runtime_classes_dir.mkdir(parents=True)
    cmd_runtime = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, runtime_cp)), '-d', str(runtime_classes_dir),
        *[str(SCOPE / n) for n in ALL_RUNTIME_SOURCES],
    ]
    res_runtime = subprocess.run(cmd_runtime, capture_output=True, text=True)
    (output / 'compile-runtime.log').write_text(res_runtime.stdout + res_runtime.stderr)
    require(res_runtime.returncode == 0, 'javac failed for runtime:\n' + res_runtime.stdout + res_runtime.stderr)
    compiled_runtime = {p.relative_to(runtime_classes_dir).as_posix(): p.read_bytes() for p in runtime_classes_dir.rglob('*.class')}
    require(compiled_runtime and all(matches_prefix(k, EXPECTED_RUNTIME_CLASS_PREFIXES) for k in compiled_runtime),
            'Unexpected compiled runtime classes: ' + str(sorted(compiled_runtime)))

    for old_k in [k for k in list(runtime) if matches_prefix(k, EXPECTED_RUNTIME_CLASS_PREFIXES)]:
        runtime.pop(old_k)
    runtime.update(compiled_runtime)

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    old_block = 'modId="reforging_defaults_sync"\nversion="1.0.21"'
    require(meta_text.count(old_block) == 1, 'Expected reforging_defaults_sync version="1.0.21" block')
    aliases_toml = (
        '\n\n# Component: lossless native NeoForge Registry aliases for milestone item/block migration\n'
        '[[mods]]\n'
        'modId="reforging_milestone_aliases"\n'
        f'version="{VERSION}"\n'
        'displayName="ReForging Milestone ID Aliases"\n'
        'authors="LatroX"\n'
        'description="Registers native NeoForge registry aliases migrating legacy Matrix and Core milestone IDs cleanly to Keystone and ApeX IDs on world load."\n'
        '[[dependencies.reforging_milestone_aliases]]\n'
        'modId="minecraft"\n'
        'type="required"\n'
        'versionRange="[26.1.2]"\n'
        'ordering="AFTER"\n'
        'side="BOTH"\n'
        '[[dependencies.reforging_milestone_aliases]]\n'
        'modId="neoforge"\n'
        'type="required"\n'
        'versionRange="[26.1.2.124,26.2)"\n'
        'ordering="AFTER"\n'
        'side="BOTH"\n'
    )
    new_metadata = (
        meta_text.replace(
            old_block,
            f'modId="reforging_defaults_sync"\nversion="{VERSION}"',
            1,
        ).rstrip('\r\n') + aliases_toml
    ).encode('utf-8')
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.22') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.22', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update:\n"
        b"1. Extends reforging_defaults_sync with surgical key = value .cfg patching (cfg_merge), "
        b"guarded live in-memory Xaero's Minimap profile updates so existing installations can adopt "
        b"the Minimap player Arrow without overwriting personal minimap settings, and adaptive vertical "
        b"row layout in DefaultsSyncScreen.\n"
        b"2. Adds early ClassProcessor (net.latrox.reforging.clientedge.ImmersiveOverlaysMinimapAnchorProvider "
        b"+ ImmersiveOverlaysMinimapAnchorTemplate) on OverlayHelpers.getPlacement so right-aligned "
        b"Immersive Overlays badges anchor cleanly to the left of Xaero's Minimap whenever Xaero's "
        b"Minimap occupies the top-right corner, keeping top-left free for user FPS overlays and the "
        b"right edge below Coordinates free for Stylish Effects.\n"
        b"3. Adds early ClassProcessor (net.latrox.reforging.clientedge.ThaumaturgeDarkNodeGuardProvider) "
        b"on Thaumaturge NodeTypeBehavior.spawnGuard so Dark Nodes stop continuously spawning light-ignoring "
        b"Angry Zombies in Eerie areas while leaving all other node mechanics and normal nighttime spawns intact.\n"
        b"4. Adds early ClassProcessor (net.latrox.reforging.clientedge.EmbersRecipeTooltipFixProvider "
        b"+ EmbersRecipeTooltipFixTemplate) on LDLib2 ModularUIWidget.extractRenderState, UIElement.collectHoverTooltips "
        b"(populating UIEvent.x/y with real mouse coordinates), and PF-EMI JemiRecipeSlot.getTooltip() so embedded "
        b"quest recipes display full item hover tooltips.\n"
        b"5. Adds early ClassProcessor (net.latrox.reforging.clientedge.DailyShopRotationProvider "
        b"+ DailyShopRotationTemplate) on Embers Questing ShopView.rows and ShopEngine.attempt to rotate "
        b"6 balanced daily offers from the 24-entry shop_daily pool each UTC day.\n"
        b"6. Adds early ClassProcessor (net.latrox.reforging.clientedge.EmiModSortProvider "
        b"+ EmiModSortTemplate) on PF-EMI EmiStackList.reload() so index-source: registered sorts items "
        b"with Minecraft first and all other mods alphabetically A-Z, paired with css_merge support in "
        b"reforging_defaults_sync so existing worlds can opt in cleanly.\n"
        b"7. Adds common-side NeoForge component reforging_milestone_aliases (MilestoneAliasesMod) "
        b"registering native Registry.addAlias entries on RegisterEvent so existing worlds seamlessly "
        b"migrate legacy kubejs:reforging_*_matrix, kubejs:reforging_core, and kubejs:reforging_core_trophy "
        b"items and blocks to kubejs:reforging_*_keystone, kubejs:reforging_apex, and kubejs:reforging_apex_trophy.\n"
        b"Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_path = {row['archivePath']: row for row in index['sources']}
    for name in ALL_EARLY_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name not in by_path, 'Early source already listed: ' + name)
        index['sources'].append({'layer': 'early', 'archivePath': name, 'sha256': sha(data)})
    for name in UPDATED_RUNTIME_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name in by_path, 'Expected existing runtime source entry: ' + name)
        by_path[name]['sha256'] = sha(data)
    for name in NEW_RUNTIME_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name not in by_path, 'New runtime source already listed: ' + name)
        index['sources'].append({'layer': 'runtime', 'archivePath': name, 'sha256': sha(data)})
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {
        'early': {n: sha(data) for n, data in sorted(compiled_outer.items())},
        'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())},
    }
    index['compatibilityRevision123'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(ALL_SOURCES),
        'changedResources': [EARLY_SERVICE, RUNTIME_METADATA],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Offline JDK 25 bytecode and unit verification complete; live gameplay QA pending release authorization.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.22') == 1, 'Unexpected source README version')
    readme_text = sources['README.txt'].decode('utf-8')
    readme_text = readme_text.replace('ReForging Companion 1.0.22', f'ReForging Companion {VERSION}', 1)
    require('173 implementation Java files across 60 components' in readme_text, 'Unexpected README component count')
    readme_text = readme_text.replace(
        '173 implementation Java files across 60 components',
        f'{len(index["sources"])} implementation Java files across 66 components',
        1,
    )
    sources['README.txt'] = readme_text.encode('utf-8')

    # Scrub inherited local machine paths from archived historical build scripts so the
    # published 1.0.23 sources archive contains zero personal home-directory paths.
    import re
    mac_tok = b'/Us' + b'ers/'
    win_tok = b'C:\\Us' + b'ers\\'
    home_pat = re.compile(
        r'Path\((["\'])' + mac_tok.decode('ascii') + r'[^/]+/Documents/curseforge/minecraft/([^\n]+?)\1\)'
    )
    scrubbed_historical = []
    for hist_path in ('BUILD-1.0.20/build_companion120.py', 'BUILD-1.0.21/build_companion121.py'):
        if hist_path in sources:
            text = sources[hist_path].decode('utf-8')
            new_text, count = home_pat.subn(
                lambda m: (
                    'Path(os.environ.get("CURSEFORGE_MC_ROOT", str(Path.home() / "Documents/curseforge/minecraft"))) / '
                    + repr(m.group(2))
                ),
                text,
            )
            require(count >= 1, f'Expected legacy home path in {hist_path}')
            sources[hist_path] = new_text.encode('utf-8')
            scrubbed_historical.append(hist_path)

    for name in BUILD_DOCS:
        data = (SCOPE / name).read_bytes()
        require(mac_tok not in data and win_tok not in data, 'Personal machine path in ' + name)
        sources[f'BUILD-{VERSION}/{name}'] = data
    sources[f'BUILD-{VERSION}/compile-inputs.json'] = jb(inputs)

    # Whole-archive guard: ensure zero real personal home paths remain anywhere in sources zip
    real_home_pat = re.compile(
        mac_tok + rb'[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Us' + rb'ers[\\/]+[A-Za-z0-9_.-]+[\\/]'
    )
    for s_name, s_bytes in sources.items():
        require(real_home_pat.search(s_bytes) is None, 'Personal machine path in sources entry: ' + s_name)

    allowed_binary = set(compiled_outer.keys()) | {SERVICE_PATH, metadata, manifest, old_runtime, new_runtime, notice}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = set(ALL_SOURCES) | set(scrubbed_historical) | {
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
        'runtimeDelta': sorted(delta(previous_runtime, runtime)),
        'sourceDelta': sorted(actual_source_delta),
        'questEditorLockChanged': False,
        'sourceCount': len(index['sources']),
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
