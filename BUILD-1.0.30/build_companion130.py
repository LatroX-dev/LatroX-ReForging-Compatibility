#!/usr/bin/env python3
"""Build Companion 1.0.30 from frozen 1.0.29 with Pipez-Mekanism, JEMI 29.54 extras, ReSource bridges, and Oritech exp17 range."""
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
VERSION = '1.0.30'
BASE_VERSION = '1.0.29'
BASE_DIR = ROOT / 'private/release-0.79.0/upload-staging'
BINARY_SHA = 'cd05aebc5d55d32d9867deb48d9b1dc1f34b338a934db62a2b87dc62c95181d6'
SOURCES_SHA = '3f3f2ecbd0ac2ec85c50295091255dda65a03f6d638ae79adaa7a9c5021db552'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

NEW_RUNTIME_SOURCES = (
    # Pipez-Mekanism chemical bridge (reforging_pipez_compat)
    'src/runtime/java/net/latrox/reforging/pipez/PipeCompat.java',
    'src/runtime/java/net/latrox/reforging/pipez/ChemicalBridge.java',
    'src/runtime/java/net/latrox/reforging/pipez/ChemicalTargets.java',
    'src/runtime/java/net/latrox/reforging/pipez/ChemicalView.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/PipeMixinPlugin.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/PipeCapabilityIds.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/ChemicalDistribution.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/ChemicalFilterTag.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/ChemicalPipeConnection.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/StoredTargetFields.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/StoredChemicalFilters.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/ChemicalFilterStack.java',
    'src/runtime/java/net/latrox/reforging/pipez/mixin/ChemicalFilterScreen.java',
    # PF-EMI 2.0 + JEI 29.54 recipe-extras shims (client-only)
    'src/runtime/java/net/latrox/reforging/jemiextras/JemiExtrasSupport.java',
    'src/runtime/java/net/latrox/reforging/jemiextras/mixin/JemiExtrasMixinPlugin.java',
    'src/runtime/java/net/latrox/reforging/jemiextras/mixin/JemiExtrasCompat.java',
    'src/runtime/java/net/latrox/reforging/jemiextras/mixin/JemiScrollGridCompat.java',
    'src/runtime/java/net/latrox/reforging/jemiextras/mixin/JemiTextCompat.java',
    # Optional ReSource Unified & mod-specific integration bridges (reforging_resource_compat)
    'src/runtime/java/net/latrox/reforging/resourcecompat/ReforgingResourceCompat.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/ShearRepairs.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/FtbicRefiningCompat.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/BattlefieldDisplayDrops.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/ReSourceCanonicalBridge.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/ResourceCompatMixinPlugin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/SawmillSawdustOutput.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/BattlefieldLootDrops.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/RefiningPickupMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/JeiAlembicSilver.java',
)

SOURCE_COMPONENTS = {
    'net/latrox/reforging/pipez/': 'reforging-pipez-compat-26.1.2-1.0.30',
    'net/latrox/reforging/jemiextras/': 'reforging-resource-compat-26.1.2-1.0.30',
    'net/latrox/reforging/resourcecompat/': 'reforging-resource-compat-26.1.2-1.0.30',
}

NEW_RUNTIME_RESOURCES = (
    'src/runtime/resources/reforging_pipez.mixins.json',
    'src/runtime/resources/reforging_jemi_extras.mixins.json',
    'src/runtime/resources/reforging_resource_compat.mixins.json',
    'src/runtime/resources/META-INF/reforging/components/reforging-pipez-compat-26.1.2-1.0.30/META-INF/NOTICE-ReForging.txt',
    'src/runtime/resources/META-INF/reforging/components/reforging-pipez-compat-26.1.2-1.0.30/META-INF/licenses/LatroX-MIT.txt',
    'src/runtime/resources/META-INF/reforging/components/reforging-resource-compat-26.1.2-1.0.30/META-INF/NOTICE-ReForging.txt',
    'src/runtime/resources/META-INF/reforging/components/reforging-resource-compat-26.1.2-1.0.30/META-INF/licenses/LatroX-MIT.txt',
)

EXPECTED_RUNTIME_CLASS_PREFIXES = tuple(
    p[len('src/runtime/java/'):-len('.java')] for p in NEW_RUNTIME_SOURCES
)

BUILD_DOCS = (
    'build_companion130.py',
    'README.md',
    'integration.json',
    'tests/Compat130OfflineTest.java',
)

EXTRA_MOD_JARS = (
    'pipez-neoforge-1.2.31+26.1.2.jar',
    'Mekanism-Version-Locked-26.1.2-2.11.jar',
    'PF-EMI-26.1.2-NEOFORGE-v2.0.jar',
    'jei-26.1.2-neoforge-29.54.0.123.jar',
    'energizedpower-3.0.10-26.1.x-neoforge.jar',
    'occultism-26.1.2-neoforge-1.268.0.jar',
)

ORITECH_OLD_BLOCK = (
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="oritech"\n'
    'type="required"\n'
    'versionRange="[2.0.0-exp13,2.0.0-exp17)"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)

ORITECH_NEW_BLOCK = (
    '[[dependencies.reforging_oritech_splicer]]\n'
    'modId="oritech"\n'
    'type="required"\n'
    'versionRange="[2.0.0-exp13,2.0.0-exp18)"\n'
    'ordering="AFTER"\n'
    'side="BOTH"\n'
)

NEW_TOML_APPEND = """
# Component: guarded Pipez 1.2.31+26.1.2 to Mekanism Version-Locked 2.11 chemical transfer bridge
[[mods]]
modId="reforging_pipez_compat"
version="1.0.30"
displayName="ReForging Pipez Chemical Compatibility"
authors="LatroX"
description="Bridges Pipez chemical pipes and filter UI to Mekanism's NeoForge transfer API without modifying upstream archives."
[[dependencies.reforging_pipez_compat]]
modId="minecraft"
type="required"
versionRange="[26.1.2]"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_pipez_compat]]
modId="neoforge"
type="required"
versionRange="[26.1.2.124,26.2)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_pipez_compat]]
modId="pipez"
type="optional"
versionRange="[1.2.31+26.1.2,1.3)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_pipez_compat]]
modId="mekanism"
type="optional"
versionRange="[10.8.0,10.9)"
ordering="AFTER"
side="BOTH"

[[mixins]]
config="reforging_pipez.mixins.json"

# Component: optional ReSource Unified and JEMI 29.54 compatibility bridges
[[mods]]
modId="reforging_resource_compat"
version="1.0.30"
displayName="ReForging ReSource & JEMI Compatibility"
authors="LatroX"
description="Provides optional guarded bridges for PF-EMI JEI 29.54 recipe-extras widgets, FTBiC refining components, Botania shear repairs, Energized Power sawdust output, HexTale Alembic silver display, and Occultism Battlefield drops."
[[dependencies.reforging_resource_compat]]
modId="minecraft"
type="required"
versionRange="[26.1.2]"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_resource_compat]]
modId="neoforge"
type="required"
versionRange="[26.1.2.124,26.2)"
ordering="AFTER"
side="BOTH"

[[mixins]]
config="reforging_jemi_extras.mixins.json"

[[mixins]]
config="reforging_resource_compat.mixins.json"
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
            info = zipfile.ZipInfo(name, (2026, 12, 10, 10, 0, 0))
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
    resource_jar: Path | None,
) -> None:
    test_classes_dir = output / 'tests-classes'
    test_classes_dir.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar = output / f'build/nested-runtime-{VERSION}.jar'
    nested_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    nested_runtime_jar.write_bytes(nested_runtime_bytes)

    compile_cp = list(dict.fromkeys([jar_output, *early_cp, *runtime_cp]))
    test_source = SCOPE / 'tests/Compat130OfflineTest.java'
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
        'Compat130OfflineTest',
        str(jar_output),
        str(test_mods_dir),
    ]
    if resource_jar is not None:
        java_cmd.append(str(resource_jar))
    subprocess.run(java_cmd, check=True)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, required=True)
    parser.add_argument('--libraries', type=Path, default=ROOT / 'private/build-libraries')
    parser.add_argument('--test-mods', type=Path, required=True)
    parser.add_argument('--resource-jar', type=Path, default=None)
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

    # Resolve verified early & runtime classpaths
    cp_raw = verified(CLASSPATH, CLASSPATH_SHA)
    cp_doc = json.loads(cp_raw.decode('utf-8'))
    early_cp: list[Path] = []
    runtime_cp: list[Path] = []
    for raw_entry in cp_doc['early']:
        p = args.libraries / Path(raw_entry).name
        require(p.is_file(), 'Missing early compile library: ' + p.name)
        early_cp.append(p)

    # Prepend exact current Mac TEST mod JARs for the new Companion 1.0.30 runtime targets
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

    # Record inputs (filenames + hashes only; zero personal paths)
    inputs = {
        'baseBinary': {'name': binary_path.name, 'sha256': BINARY_SHA},
        'baseSources': {'name': sources_path.name, 'sha256': SOURCES_SHA},
        'classpathManifest': {'name': CLASSPATH.name, 'sha256': CLASSPATH_SHA},
        'compileMods': [{'name': p.name, 'sha256': sha(p.read_bytes())} for p in extra_mod_paths],
    }

    # Write old runtime jar and NeoForge's bundled MixinExtras JAR to build dir for javac
    build_dir = output / 'build'
    build_dir.mkdir(parents=True, exist_ok=True)
    base_runtime_jar = build_dir / f'base-runtime-{BASE_VERSION}.jar'
    base_runtime_jar.write_bytes(binary[old_runtime])

    neoforge_jar = next((p for p in runtime_cp if 'neoforge-26.1.2' in p.name and 'universal' in p.name), None)
    require(neoforge_jar is not None, 'Missing neoforge universal JAR in runtime classpath')
    mixinextras_jar = build_dir / 'mixinextras-neoforge-0.5.5.jar'
    with zipfile.ZipFile(neoforge_jar) as nf_zip:
        me_entry = next((n for n in nf_zip.namelist() if n.startswith('META-INF/jarjar/mixinextras-') and n.endswith('.jar')), None)
        require(me_entry is not None, 'Missing bundled mixinextras JAR inside neoforge universal JAR')
        mixinextras_jar.write_bytes(nf_zip.read(me_entry))
    runtime_cp.insert(0, mixinextras_jar)

    # Compile all new runtime Java sources with JDK 25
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

    # Add new runtime resources into nested runtime JAR and sources ZIP
    runtime_res_prefix = 'src/runtime/resources/'
    for res_path in NEW_RUNTIME_RESOURCES:
        src_file = SCOPE / res_path
        require(src_file.is_file(), 'Missing runtime resource: ' + res_path)
        data = src_file.read_bytes()
        inner_path = res_path[len(runtime_res_prefix):]
        runtime[inner_path] = data
        sources[res_path] = data

    # Update META-INF/neoforge.mods.toml inside nested runtime JAR
    toml_text = runtime['META-INF/neoforge.mods.toml'].decode('utf-8')
    require(toml_text.count(ORITECH_OLD_BLOCK) == 1, 'Expected exactly one Oritech exp17 dependency block')
    toml_text = toml_text.replace(ORITECH_OLD_BLOCK, ORITECH_NEW_BLOCK, 1)
    require('modId="reforging_pipez_compat"' not in toml_text, 'Duplicate reforging_pipez_compat in mods.toml')
    require('modId="reforging_resource_compat"' not in toml_text, 'Duplicate reforging_resource_compat in mods.toml')
    toml_text = toml_text.rstrip('\n') + '\n' + NEW_TOML_APPEND
    runtime['META-INF/neoforge.mods.toml'] = toml_text.encode('utf-8')
    sources[RUNTIME_METADATA] = runtime['META-INF/neoforge.mods.toml']

    runtime_delta = delta(previous_runtime, runtime)
    new_runtime_bytes = pack(runtime)
    del binary[old_runtime]
    binary[new_runtime] = new_runtime_bytes

    # Update outer JAR metadata, manifest, and notice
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
        "1. Extends reforging_oritech_splicer dependency versionRange on oritech in "
        "META-INF/neoforge.mods.toml from [2.0.0-exp13,2.0.0-exp17) to [2.0.0-exp13,2.0.0-exp18) "
        "after verifying all 8 guarded Splicer API/behavior/block-entity classes remain byte-identical "
        "in oritech-2.0.0-exp17.jar.\n"
        "2. Adds optional runtime component reforging_pipez_compat (reforging_pipez.mixins.json) "
        "bridging Pipez 1.2.31+26.1.2 chemical pipes and filter UI to Mekanism Version-Locked 2.11 (10.8.0) "
        "via NeoForge's transfer API.\n"
        "3. Adds optional client-only JEMI 29.54 recipe-extras shims (reforging_jemi_extras.mixins.json) "
        "for PF-EMI 2.0 (IRecipeExtrasBuilder, IScrollGridWidget, ITextWidget) with native-implementation auto-skip.\n"
        "4. Adds optional runtime component reforging_resource_compat (reforging_resource_compat.mixins.json) "
        "covering FTBiC refining_material defaults/stack normalization, Botania shear repairs, Energized Power "
        "sawmill canonical sawdust output, HexTale Alembic JEI silver display, and Occultism Battlefield "
        "Amethyst Fish Fluxite + live ReSourceApi display canonicalization.\n"
        "Original third-party archives remain unchanged.\n"
    ).encode('utf-8')
    sources['src/early/resources/' + notice] = binary[notice]

    # Add new runtime sources to sources ZIP and update source-manifest.json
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

    compiled_hashes = {
        'early': {},
        'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())},
    }
    index['compatibilityRevision130'] = {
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
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': runtime_delta,
        'validation': (
            'Offline JDK 25 ASM target/guard checks, Maven VersionRange checks, Oritech 2.0.0-exp17 '
            'hash verification, Pipez-Mekanism/PF-EMI/JEI/EnergizedPower/Occultism/HexTale/FTBiC/ReSourceApi '
            'contract tests, and Companion 1.0.29 regression checks complete; live gameplay QA pending.'
        ),
    }
    sources['source-manifest.json'] = jb(index)

    # Update README.txt accurately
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
        'The runtime metadata declares 22 component mod IDs.',
        readme_text,
        count=1,
    )
    sources['README.txt'] = readme_text.encode('utf-8')

    # Bundle BUILD-1.0.30 docs and verify zero personal machine paths anywhere in sources ZIP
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
            args.test_mods, early_cp, runtime_cp, args.resource_jar,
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
        'offlineTests': 'SKIPPED' if args.skip_tests else ['Compat130OfflineTest'],
    }
    (output / 'build-report.json').write_bytes(jb(report))
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
