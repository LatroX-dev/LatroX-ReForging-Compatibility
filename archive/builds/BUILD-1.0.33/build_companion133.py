#!/usr/bin/env python3
"""Compile Companion 1.0.33 from frozen 1.0.32; no live game runs or profile writes."""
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
VERSION = '1.0.33'
BASE_DIR = ROOT / 'private/release-0.84.1/companion'
BINARY_SHA = '7ea38f0d56422a3fdd8992b2027ba466c1ef8c80e5af7a7cd985d1c06d07b009'
SOURCES_SHA = '81726dc2a481d6f42495e608437f15184a04c759623ade4c6a1387ec7c2ae5a4'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

STYLE_SOURCE = 'src/runtime/java/net/latrox/reforging/creativecompat/mixin/CreativeCoreClientMixin.java'
STYLE_CONFIG = 'reforging_creativecompat.mixins.json'
STYLE_RESOURCE = 'src/runtime/resources/' + STYLE_CONFIG

CONTENT_CONFIG = 'reforging_pack_content.mixins.json'
CONTENT_RESOURCES = (CONTENT_CONFIG, 'reforging_asset_repairs.json', 'reforging_asset_paths.json')
CONTENT_SOURCES = (
    'src/runtime/java/net/latrox/reforging/resourcecompat/AtlasAnimations.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/PackAssetPaths.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/ShippingContext.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/loot/PetBagDrops.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/loot/ReForgingLootAdapters.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/loot/TableDrops.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/AtlasAnimationsMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/LootContextRegistryAccessor.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/PackAssetPathMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/WorldgenGroupMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/AssetRepairs.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/ExperienceFluidModels.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/ali/ReForgingLootTooltips.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/AssetResourceMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/EntityIconLoaderMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/ExperienceFluidMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/BotaniaGiftLootMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/OccultismBookCategoryMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/SushiCuttingPlacementMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/EssenceTransformPlacementMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/SushiFermentingPlacementMixin.java',
    'src/runtime/java/net/latrox/reforging/resourcecompat/mixin/HolderCallbacksMixin.java',
)
CONTENT_FILES = tuple('src/runtime/resources/' + name for name in CONTENT_RESOURCES)

SUSHI_SOURCES = (
    'src/runtime/java/net/latrox/reforging/sushi/mixin/CuttingBoardMixin.java',
    'src/runtime/java/net/latrox/reforging/sushi/mixin/RiceCookerMixin.java',
)
UPDATED_RUNTIME_SOURCES = (
    *SUSHI_SOURCES,
    *CONTENT_SOURCES,
    STYLE_SOURCE,
    'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackCuriosHandler.java',
)

EXPECTED_RUNTIME_CLASS_PREFIXES = (
    *(path.removeprefix('src/runtime/java/').removesuffix('.java') for path in (*CONTENT_SOURCES, *SUSHI_SOURCES)),
    'net/latrox/reforging/creativecompat/mixin/CreativeCoreClientMixin',
    'net/latrox/reforging/tbcompat/TravelersBackpackCuriosHandler',
)

BUILD_DOCS = (
    'build_companion133.py',
    'README.md',
    'integration.json',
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
            info = zipfile.ZipInfo(name, (2026, 12, 15, 12, 0, 0))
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
    parser.add_argument('--mods', type=Path, default=BASE_DIR.parent / 'final/mods')
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.32.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE_DIR / 'reforging-compatibility-26.1.2-1.0.32-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)

    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    expected_files = set(UPDATED_RUNTIME_SOURCES) | {STYLE_RESOURCE, *CONTENT_FILES}
    require(actual == expected_files, f'Unexpected source scope: {actual ^ expected_files}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    nf_dir = args.neoforge_libs.resolve()
    nf_jar = nf_dir / 'neoforge/26.1.2.130/neoforge-26.1.2.130-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.130/minecraft-client-patched-26.1.2.130.jar'
    creative_core = list(args.mods.glob('CreativeCore_NEOFORGE_*_mc26.1.2.jar'))
    require(len(creative_core) == 1, 'Expected one CreativeCore client compile dependency')
    priority_jars = [nf_jar, mc_jar, creative_core[0],
                     args.mods / 'sushigocrafting-26.1.2-0.6.7.jar',
                     args.mods / 'titanium-26.1.2-4.0.19.jar',
                     args.mods / 'jeiworldgen-neoforge-26.1.2-1.4.5.jar',
                     args.mods / 'farmingforblockheads-neoforge-26.1.2-26.1.2.6.jar',
                     args.mods / 'xp_obelisk-neoforge-0.6.0+26.1.2.jar',
                     args.mods / 'architectury-neoforge-20.2.19.jar',
                     args.mods / 'AdvancedLootInfo-neoforge-26.1.2-2.6.0.jar',
                     args.mods / 'AdvancedCoreInfo-neoforge-26.1.2-1.6.0.jar',
                     args.mods / 'travelersbackpack-neoforge-26.1.2-11.2.13.jar',
                     args.mods / 'curios-neoforge-15.0.1-26.1.2.jar']
    for p in priority_jars:
        require(p.is_file(), 'Missing priority runtime library: ' + str(p))

    skip_tokens = ('jeiworldgen-', 'farmingforblockheads-', 'xp_obelisk-', 'architectury-', 'advancedlootinfo-', 'advancedcoreinfo-', 'travelersbackpack-neoforge-', 'curios-neoforge-', 'neoforge-26.1.2.', 'minecraft-client-patched-')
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
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.32.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)

    base_runtime = output / 'base-runtime.jar'
    base_runtime.write_bytes(old_runtime_bytes)
    runtime_cp.insert(0, base_runtime)

    # Compile only the updated runtime components.
    runtime_classes_dir = output / 'build/runtime'
    runtime_classes_dir.mkdir(parents=True)
    cmd_runtime = [
        str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
        '-cp', os.pathsep.join(map(str, runtime_cp)), '-d', str(runtime_classes_dir),
        *[str(SCOPE / n) for n in UPDATED_RUNTIME_SOURCES],
    ]
    res_runtime = subprocess.run(cmd_runtime, capture_output=True, text=True)
    (output / 'compile-runtime.log').write_text(res_runtime.stdout + res_runtime.stderr)
    require(res_runtime.returncode == 0, 'javac failed for runtime:\n' + res_runtime.stdout + res_runtime.stderr)
    compiled_runtime = {p.relative_to(runtime_classes_dir).as_posix(): p.read_bytes() for p in runtime_classes_dir.rglob('*.class')}
    require(compiled_runtime and all(matches_prefix(k, EXPECTED_RUNTIME_CLASS_PREFIXES) for k in compiled_runtime),
            'Unexpected compiled runtime classes: ' + str(sorted(compiled_runtime)))

    for old_k in [k for k in list(runtime) if matches_prefix(k, EXPECTED_RUNTIME_CLASS_PREFIXES)]:
        runtime.pop(old_k)
    require(all(prefix + '.class' in compiled_runtime for prefix in EXPECTED_RUNTIME_CLASS_PREFIXES),
            'Missing compiled compatibility classes')
    runtime.update(compiled_runtime)
    require(STYLE_CONFIG not in runtime and STYLE_RESOURCE not in sources, 'Style config already present')
    runtime[STYLE_CONFIG] = sources[STYLE_RESOURCE] = (SCOPE / STYLE_RESOURCE).read_bytes()

    for key, path in zip(CONTENT_RESOURCES, CONTENT_FILES, strict=True):
        require(key not in runtime and path not in sources, 'Duplicate content resource: ' + key)
        runtime[key] = sources[path] = (SCOPE / path).read_bytes()

    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    old_block = 'modId="reforging_animal_compat"\nversion="1.0.32"'
    require(meta_text.count(old_block) == 1, 'Expected reforging_animal_compat version="1.0.32" block')
    old_tb_block = 'modId="reforging_tb_compat"\nversion="1.0.24"'
    require(meta_text.count(old_tb_block) == 1, 'Expected reforging_tb_compat version="1.0.24" block')
    require(STYLE_CONFIG not in meta_text, 'Duplicate CreativeCore hook')
    meta_text = meta_text.rstrip() + (
        f'\n\n[[mixins]]\nconfig="{STYLE_CONFIG}"\nrequiredMods=["creativecore"]\n'
    )
    require(CONTENT_CONFIG not in meta_text, 'Duplicate content hooks')
    meta_text += f'\n[[mixins]]\nconfig="{CONTENT_CONFIG}"\n'
    new_metadata = (
        meta_text
        .replace(old_block, f'modId="reforging_animal_compat"\nversion="{VERSION}"', 1)
        .replace(old_tb_block, f'modId="reforging_tb_compat"\nversion="{VERSION}"', 1)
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
    require(binary[manifest].count(b'Implementation-Version: 1.0.32') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.32', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = b"MIT-licensed Companion change: coordinate worn backpack placement, CreativeCore bootstrap, Sushi board synchronization, rice cooker fuel and mod resource compatibility.\n"
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_path = {row['archivePath']: row for row in index['sources']}
    require(STYLE_SOURCE not in by_path, 'Style hook already present')
    by_path[STYLE_SOURCE] = {'layer': 'runtime', 'component': 'creativecompat', 'archivePath': STYLE_SOURCE}
    index['sources'].append(by_path[STYLE_SOURCE])
    for path in CONTENT_SOURCES:
        require(path not in by_path, 'Duplicate source index entry: ' + path)
        by_path[path] = {'layer': 'runtime', 'component': 'resourcecompat', 'archivePath': path}
        index['sources'].append(by_path[path])
    for name in UPDATED_RUNTIME_SOURCES:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        require(name in by_path, 'Expected existing runtime source entry: ' + name)
        by_path[name]['sha256'] = sha(data)
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['components'] = len({row['component'] for row in index['sources'] if 'component' in row})
    index['sourceScope'] = index['sourceScope'].replace('15 runtime mod components', 'the runtime components')
    index['buildContract']['gameApi'] = (
        'Minecraft 26.1.2. The changed runtime sources compile against NeoForge 26.1.2.130 '
        'and the dependencies listed in compile-inputs.json. Use separate early and runtime source sets.'
    )
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {
        'early': {},
        'runtime': {n: sha(data) for n, data in sorted(compiled_runtime.items())},
    }
    index['compatibilityRevision133'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(UPDATED_RUNTIME_SOURCES),
        'changedResources': [RUNTIME_METADATA, STYLE_RESOURCE, *CONTENT_FILES],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Development build. Separate release validation required.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.32') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(
        b'ReForging Companion 1.0.32',
        f'ReForging Companion {VERSION}'.encode('utf-8'),
        1,
    )

    old_counts = b'224 implementation Java files across 64 components'
    new_counts = f"{index['sourceCount']} implementation Java files across {index['components']} components"
    require(sources['README.txt'].count(old_counts) == 1, 'Unexpected source README counts')
    sources['README.txt'] = sources['README.txt'].replace(old_counts, new_counts.encode())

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

    allowed_sources = set(UPDATED_RUNTIME_SOURCES) | {
        RUNTIME_METADATA, STYLE_RESOURCE, *CONTENT_FILES, 'source-manifest.json', 'README.txt',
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
        'status': 'DEVELOPMENT_BUILT_PENDING_RELEASE_QA',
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
