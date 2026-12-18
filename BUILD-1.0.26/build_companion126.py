#!/usr/bin/env python3
"""Compile Companion 1.0.26 from frozen 1.0.25; no live game runs or profile writes."""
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
VERSION = '1.0.26'
BASE_DIR = ROOT / 'private/release-0.74.0/upload-staging'
BINARY_SHA = '6cdc5d9f8a689c881a8184df0eba05f44434a351e0fc51ea1e13b6d158310c17'
SOURCES_SHA = 'a3c8d57b8e517f63d0b0908c00530e4cfbd700dd76b033886adca2037a3852fe'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

UPDATED_EARLY_SOURCES = (
    'src/early/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider.java',
)

EXPECTED_EARLY_CLASS_PREFIXES = (
    'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerProvider',
)

UPDATED_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.java',
    'src/runtime/java/net/latrox/reforging/defaultssync/DefaultsSyncEngine.java',
)

NEW_RUNTIME_SOURCES = (
    'src/runtime/java/net/latrox/reforging/harvestband/HarvestBandCompatMod.java',
    'src/runtime/java/net/latrox/reforging/harvestband/HarvestBandMixinPlugin.java',
    'src/runtime/java/net/latrox/reforging/harvestband/PlantClassifier.java',
    'src/runtime/java/net/latrox/reforging/harvestband/HarvestBandCompat.java',
    'src/runtime/java/net/latrox/reforging/harvestband/mixin/HarvestBandItemMixin.java',
)

NEW_RUNTIME_RESOURCES = (
    'src/runtime/resources/reforging_harvest_band.mixins.json',
    'src/runtime/resources/META-INF/reforging/components/reforging-harvest-band-26.1.2-1.0.26/META-INF/NOTICE-ReForging.txt',
    'src/runtime/resources/META-INF/reforging/components/reforging-harvest-band-26.1.2-1.0.26/META-INF/licenses/LatroX-MIT.txt',
)

EXPECTED_RUNTIME_CLASS_PREFIXES = (
    'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat',
    'net/latrox/reforging/defaultssync/DefaultsSyncEngine',
    'net/latrox/reforging/harvestband/HarvestBandCompatMod',
    'net/latrox/reforging/harvestband/HarvestBandMixinPlugin',
    'net/latrox/reforging/harvestband/PlantClassifier',
    'net/latrox/reforging/harvestband/HarvestBandCompat',
    'net/latrox/reforging/harvestband/mixin/HarvestBandItemMixin',
)

BUILD_DOCS = (
    'build_companion126.py',
    'README.md',
    'integration.json',
    'tests/HarvestBand126OfflineTest.java',
    'tests/AppliedOritech126OfflineTest.java',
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
            info = zipfile.ZipInfo(name, (2026, 12, 2, 13, 0, 0))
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
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.25.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.25-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    expected_src_files = set(UPDATED_EARLY_SOURCES) | set(UPDATED_RUNTIME_SOURCES) | set(NEW_RUNTIME_SOURCES) | set(NEW_RUNTIME_RESOURCES)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == expected_src_files, f'Unexpected source scope: {actual ^ expected_src_files}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))

    nf_dir = args.neoforge_libs.resolve()
    nf_jar = nf_dir / 'neoforge/26.1.2.130/neoforge-26.1.2.130-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.130/minecraft-client-patched-26.1.2.130.jar'
    oritech_jar = next((args.test_instance / 'mods').glob('oritech-*.jar'))
    ao_jar = next((args.test_instance / 'mods').glob('applied_oritech-*.jar'))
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
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.24.jar',
            'Unexpected runtime input: ' + old_runtime)
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)

    # Compile updated early provider classes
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
    compiled_early = {
        p.relative_to(early_classes_dir).as_posix(): p.read_bytes()
        for p in early_classes_dir.rglob('*.class')
    }
    require(compiled_early and all(matches_prefix(k, EXPECTED_EARLY_CLASS_PREFIXES) for k in compiled_early),
            'Unexpected compiled early classes: ' + str(sorted(compiled_early)))
    for old_key in list(binary.keys()):
        if matches_prefix(old_key, EXPECTED_EARLY_CLASS_PREFIXES):
            del binary[old_key]
    binary.update(compiled_early)

    # Compile updated + new runtime classes
    prev_runtime_jar = output / 'build/runtime-1.0.25.jar'
    prev_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    prev_runtime_jar.write_bytes(old_runtime_bytes)
    runtime_cp_with_prev = [*runtime_cp, prev_runtime_jar]

    runtime_classes_dir = output / 'build/runtime'
    runtime_classes_dir.mkdir(parents=True)
    all_runtime_sources = (*UPDATED_RUNTIME_SOURCES, *NEW_RUNTIME_SOURCES)
    cmd_runtime = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, runtime_cp_with_prev)), '-d', str(runtime_classes_dir),
        *[str(SCOPE / n) for n in all_runtime_sources],
    ]
    res_runtime = subprocess.run(cmd_runtime, capture_output=True, text=True)
    (output / 'compile-runtime.log').write_text(res_runtime.stdout + res_runtime.stderr)
    require(res_runtime.returncode == 0, 'javac failed for runtime:\n' + res_runtime.stdout + res_runtime.stderr)
    compiled_runtime = {
        p.relative_to(runtime_classes_dir).as_posix(): p.read_bytes()
        for p in runtime_classes_dir.rglob('*.class')
    }
    require(compiled_runtime and all(matches_prefix(k, EXPECTED_RUNTIME_CLASS_PREFIXES) for k in compiled_runtime),
            'Unexpected compiled runtime classes: ' + str(sorted(compiled_runtime)))

    for old_key in list(runtime.keys()):
        if matches_prefix(old_key, EXPECTED_RUNTIME_CLASS_PREFIXES):
            del runtime[old_key]
    runtime.update(compiled_runtime)

    # Add runtime resources (mixin config + component notice/license)
    runtime_res_prefix = 'src/runtime/resources/'
    for res_path in NEW_RUNTIME_RESOURCES:
        require(res_path.startswith(runtime_res_prefix), 'Invalid runtime resource path: ' + res_path)
        inner_path = res_path[len(runtime_res_prefix):]
        data = (SCOPE / res_path).read_bytes()
        require(inner_path not in runtime, 'Resource collision in runtime jar: ' + inner_path)
        runtime[inner_path] = data
        sources[res_path] = data

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    require('modId="reforging_harvest_band"' not in meta_text, 'reforging_harvest_band already declared')
    harvest_toml = (
        '\n\n# Component: Harvest Goddess Band mod-crop and right-click-harvest compatibility\n'
        '[[mods]]\n'
        'modId="reforging_harvest_band"\n'
        f'version="{VERSION}"\n'
        'displayName="ReForging Harvest Goddess Band Compatibility"\n'
        'authors="LatroX"\n'
        'description="Extends Forsaken Relics\' Harvest Goddess Band to cleanly support modded crops, '
        'right-click-harvestable plants, fruit leaves, trellises, vines, mushroom colonies, ore canes, '
        'and Verdant Growth without destroying plants or losing crop traits."\n'
        '[[dependencies.reforging_harvest_band]]\n'
        'modId="minecraft"\n'
        'type="required"\n'
        'versionRange="[26.1.2]"\n'
        'ordering="AFTER"\n'
        'side="BOTH"\n'
        '[[dependencies.reforging_harvest_band]]\n'
        'modId="neoforge"\n'
        'type="required"\n'
        'versionRange="[26.1.2.124,26.2)"\n'
        'ordering="AFTER"\n'
        'side="BOTH"\n'
        '[[dependencies.reforging_harvest_band]]\n'
        'modId="forsaken_relics"\n'
        'type="optional"\n'
        'versionRange="[1.0.1,1.1)"\n'
        'ordering="AFTER"\n'
        'side="BOTH"\n'
        '\n'
        '[[mixins]]\n'
        'config="reforging_harvest_band.mixins.json"\n'
    )
    new_metadata = (meta_text.rstrip('\r\n') + harvest_toml).encode('utf-8')
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.25') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(
        b'Implementation-Version: 1.0.25', f'Implementation-Version: {VERSION}'.encode()
    )
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update:\n"
        b"1. Adds guarded runtime component reforging_harvest_band (HarvestBandCompatMod, "
        b"HarvestBandMixinPlugin, HarvestBandItemMixin, PlantClassifier, HarvestBandCompat) extending "
        b"Forsaken Relics' Harvest Goddess Band to support modded field crops, right-click-harvestable "
        b"plants, fruit tree leaves, trellises, vines, mushroom colonies, and ore canes across "
        b"Productive Farming (preserving CropBlockEntity traits, mutations, DoubleCropBlock halves, "
        b"and getHarvestedAge), Croparium (cp_lib & cp_ae2), Productive Trees, Fruitful Fun, "
        b"Farmer's Delight, Croptopia, Bakeries, Sushi Go Crafting, Growable Ores, XP Obelisk, "
        b"Occultism, Regions Unexplored, Fish of Thieves, YUNG's Cave Biomes, Hextale, Stellaris, "
        b"and vanilla Cave Vines without destroying plants.\n"
        b"2. Preserves vanilla Crops vs. Everything mode separation, routes Quality Food DropData "
        b"during band harvesting, prevents Mystical Agriculture seed duplication on Bounty procs, "
        b"and extends Verdant Growth to bonemealable modded plants while respecting isBonemealSuccess "
        b"rules (including Mystical Agriculture) and preserving blockstate properties.\n"
        b"3. Extends AppliedOritechSplicerProvider and AppliedOritechSplicerCompat to verify and "
        b"accept Applied Oritech 1.0.9 WrapOperation splicer mixins alongside 1.0.7fix and legacy 1.0.7.\n"
        b"4. Updates DefaultsSyncEngine so OmniWheel profile rows compute their live wheel and keybind "
        b"action counts directly from the managed source profile.\n"
        b"Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_path = {row['archivePath']: row for row in index['sources']}
    for name in (*UPDATED_EARLY_SOURCES, *UPDATED_RUNTIME_SOURCES):
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name in by_path, 'Expected existing source entry: ' + name)
        by_path[name]['sha256'] = sha(data)
    for name in NEW_RUNTIME_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name not in by_path, 'New runtime source already listed: ' + name)
        index['sources'].append({
            'component': 'harvest-band-compat',
            'layer': 'runtime',
            'archivePath': name,
            'sha256': sha(data),
        })
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    for res_path in NEW_RUNTIME_RESOURCES:
        if 'META-INF/reforging/components/' in res_path:
            inner_path = res_path[len(runtime_res_prefix):]
            index['licenses'].append({'layer': 'runtime', 'path': inner_path, 'sha256': sha(runtime[inner_path])})

    compiled_hashes = {
        'early': {n: sha(data) for n, data in sorted(compiled_early.items())},
        'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())},
    }
    index['compatibilityRevision126'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': [*UPDATED_EARLY_SOURCES, *UPDATED_RUNTIME_SOURCES, *NEW_RUNTIME_SOURCES],
        'changedResources': [RUNTIME_METADATA, *NEW_RUNTIME_RESOURCES],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Offline JDK 25 bytecode, structural guard, Applied Oritech 1.0.9 splicer, and cross-mod contract verification complete.',
    }
    sources['source-manifest.json'] = jb(index)

    readme_text = sources['README.txt'].decode('utf-8')
    require(readme_text.count('ReForging Companion 1.0.25') == 1, 'Unexpected source README version')
    readme_text = readme_text.replace('ReForging Companion 1.0.25', f'ReForging Companion {VERSION}', 1)
    require('183 implementation Java files across 66 components' in readme_text, 'Unexpected README component count')
    readme_text = readme_text.replace(
        '183 implementation Java files across 66 components',
        f'{len(index["sources"])} implementation Java files across 67 components',
        1,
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

    allowed_binary = {metadata, manifest, old_runtime, new_runtime, notice, *compiled_early.keys()}
    actual_binary_delta = set(delta(previous_binary, binary))
    require(actual_binary_delta == allowed_binary,
            f'Unexpected binary delta: {actual_binary_delta ^ allowed_binary}')

    allowed_sources = (
        set(UPDATED_EARLY_SOURCES) | set(UPDATED_RUNTIME_SOURCES)
        | set(NEW_RUNTIME_SOURCES) | set(NEW_RUNTIME_RESOURCES) | {
            RUNTIME_METADATA, 'source-manifest.json', 'README.txt',
            'src/early/resources/' + metadata, 'src/early/resources/' + manifest, 'src/early/resources/' + notice,
            *(f'BUILD-{VERSION}/{n}' for n in BUILD_DOCS),
            f'BUILD-{VERSION}/compile-inputs.json',
        }
    )
    actual_source_delta = set(delta(previous_sources, sources))
    require(actual_source_delta == allowed_sources,
            f'Unexpected source delta: {actual_source_delta ^ allowed_sources}')

    jar_output = output / f'reforging-compatibility-26.1.2-{VERSION}.jar'
    source_output = output / f'reforging-compatibility-26.1.2-{VERSION}-sources.zip'
    jar_output.write_bytes(pack(binary))
    source_output.write_bytes(pack(sources))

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
