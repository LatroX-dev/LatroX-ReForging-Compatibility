#!/usr/bin/env python3
"""Compile Companion 1.0.20 from frozen 1.0.19; no live game runs or profile writes."""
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
VERSION = '1.0.20'
BASE = ROOT / '.local-build/mod-updates-20261122/companion119-dev1'
BINARY_SHA = '611527defe210e57f0cca2ba41fcda36f37edb677e907111b6625f437dfbc562'
SOURCES_SHA = '7f8246f779d380f1535e328a85c85eb10755efdaeb5c67a574d9d4f581a03883'
CLASSPATH = ROOT / '.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA = '1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'

EARLY_SERVICE = 'src/early/resources/META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
RUNTIME_METADATA = 'src/runtime/resources/META-INF/neoforge.mods.toml'

SOURCES = {
    'early': (
        'src/early/java/net/latrox/reforging/catalogreload/processor/CatalogReloadProvider.java',
        'src/early/java/net/latrox/reforging/emilifecycle/processor/EmiLifecycleProvider.java',
        'src/early/java/net/latrox/reforging/emiprofiler/EmiProfilerProvider.java',
        'src/early/java/net/latrox/reforging/emisearch/processor/EmiSearchReloadProvider.java',
        'src/early/java/net/latrox/reforging/jemilayout/JemiLayoutProvider.java',
        'src/early/java/net/latrox/reforging/tbcompat/loader/TravelersBackpackCompatProvider.java',
    ),
    'runtime': (
        'src/runtime/java/net/latrox/reforging/emilifecycle/EmiLifecycleCoordinator.java',
        'src/runtime/java/net/latrox/reforging/lanmap/LanMapIdentity.java',
        'src/runtime/java/net/latrox/reforging/lanmap/LanMapClientRoots.java',
        'src/runtime/java/net/latrox/reforging/lanmap/LanMapRoots.java',
        'src/runtime/java/net/latrox/reforging/materialemi/MachineRecipeViews.java',
        'src/runtime/java/net/latrox/reforging/materialemi/NativeRecipeClassGuard.java',
        'src/runtime/java/net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat.java',
        'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackCompat.java',
        'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackClientCompat.java',
        'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackCuriosHandler.java',
    ),
}

NEW_SOURCES = {
    'src/early/java/net/latrox/reforging/tbcompat/loader/TravelersBackpackCompatProvider.java': 'early',
    'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackCompat.java': 'runtime',
    'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackClientCompat.java': 'runtime',
    'src/runtime/java/net/latrox/reforging/tbcompat/TravelersBackpackCuriosHandler.java': 'runtime',
}

EXPECTED_CLASS_PREFIXES = {
    'early': (
        'net/latrox/reforging/catalogreload/processor/CatalogReloadProvider',
        'net/latrox/reforging/emilifecycle/processor/EmiLifecycleProvider',
        'net/latrox/reforging/emiprofiler/EmiProfilerProvider',
        'net/latrox/reforging/emisearch/processor/EmiSearchReloadProvider',
        'net/latrox/reforging/jemilayout/JemiLayoutProvider',
        'net/latrox/reforging/tbcompat/loader/TravelersBackpackCompatProvider',
    ),
    'runtime': (
        'net/latrox/reforging/emilifecycle/EmiLifecycleCoordinator',
        'net/latrox/reforging/lanmap/LanMapIdentity',
        'net/latrox/reforging/lanmap/LanMapClientRoots',
        'net/latrox/reforging/lanmap/LanMapRoots',
        'net/latrox/reforging/materialemi/MachineRecipeViews',
        'net/latrox/reforging/materialemi/NativeRecipeClassGuard',
        'net/latrox/reforging/oritechsplicer/AppliedOritechSplicerCompat',
        'net/latrox/reforging/tbcompat/TravelersBackpackCompat',
        'net/latrox/reforging/tbcompat/TravelersBackpackClientCompat',
        'net/latrox/reforging/tbcompat/TravelersBackpackCuriosHandler',
    ),
}

TB_TOML_ADDITION = """

# Component: guarded Traveler's Backpack 11.2.10 Curios & sleeping bag compatibility
[[mods]]
modId="reforging_tb_compat"
version="1.0.20"
displayName="ReForging Traveler's Backpack Compatibility"
authors="LatroX"
description="Restores Shift+Right-Click Curios placement/pickup and improves sleeping bag visibility and placement reliability for Traveler's Backpack without modifying upstream archives."
[[dependencies.reforging_tb_compat]]
modId="minecraft"
type="required"
versionRange="[26.1.2]"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_tb_compat]]
modId="neoforge"
type="required"
versionRange="[26.1.2.124,26.2)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_tb_compat]]
modId="travelersbackpack"
type="optional"
versionRange="[11.2.10,11.3)"
ordering="AFTER"
side="BOTH"
[[dependencies.reforging_tb_compat]]
modId="curios"
type="optional"
versionRange="[15.0.0,15.1)"
ordering="AFTER"
side="BOTH"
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
            info = zipfile.ZipInfo(name, (2026, 11, 23, 0, 0, 0))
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
    parser.add_argument('--test-instance', type=Path,
                        default=Path(os.environ.get("CURSEFORGE_MC_ROOT", str(Path.home() / "Documents/curseforge/minecraft"))) / "Instances/LatroX's Xtreme - Tech ReForging TEST")
    args = parser.parse_args()
    output = args.output.resolve()
    require(output.is_relative_to(ROOT / '.local-build') and not output.exists(),
            'Output must be a new .local-build directory')

    binary = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.19.jar', BINARY_SHA))
    previous_binary = dict(binary)
    sources = unpack(verified(BASE / 'reforging-compatibility-26.1.2-1.0.19-sources.zip', SOURCES_SHA))
    previous_sources = dict(sources)
    all_sources = tuple(n for names in SOURCES.values() for n in names)
    actual = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / 'src').rglob('*') if p.is_file()}
    require(actual == set(all_sources), f'Unexpected source scope: {actual ^ set(all_sources)}')

    cp_map = json.loads(verified(CLASSPATH, CLASSPATH_SHA))
    libs = args.libraries.resolve()
    early_cp = [libs / Path(p).name for p in cp_map['early']]
    for p in early_cp:
        require(p.is_file(), 'Missing early compile library: ' + str(p))

    # Build runtime classpath: use NeoForge 26.1.2.129 + current TEST travelersbackpack/curios/xaero first,
    # followed by frozen build-libraries (skipping superseded TB/MC/NF jars so latest APIs win).
    nf_dir = Path(os.environ.get("CURSEFORGE_MC_ROOT", str(Path.home() / "Documents/curseforge/minecraft"))) / 'Install/libraries/net/neoforged'
    nf_jar = nf_dir / 'neoforge/26.1.2.129/neoforge-26.1.2.129-universal.jar'
    mc_jar = nf_dir / 'minecraft-client-patched/26.1.2.129/minecraft-client-patched-26.1.2.129.jar'
    tb_jar = next((args.test_instance / 'mods').glob('travelersbackpack-*.jar'))
    curios_jar = next((args.test_instance / 'mods').glob('curios-*.jar'))
    xw_jar = next((args.test_instance / 'mods').glob('xaeroworldmap-*.jar'))
    xm_jar = next((args.test_instance / 'mods').glob('xaerominimap-*.jar'))
    emi_jar = next((args.test_instance / 'mods').glob('PF-EMI-*.jar'))
    oritech_jar = next((args.test_instance / 'mods').glob('oritech-*.jar'))
    ao_jar = next((args.test_instance / 'mods').glob('applied_oritech-*.jar'))
    priority_jars = [nf_jar, mc_jar, tb_jar, curios_jar, xw_jar, xm_jar, emi_jar, oritech_jar, ao_jar]
    for p in priority_jars:
        require(p.is_file(), 'Missing priority runtime library: ' + str(p))

    skip_tokens = ('travelersbackpack-', 'neoforge-26.1.2.', 'minecraft-client-patched-', 'xaeroworldmap-', 'xaerominimap-', 'curios-', 'semi-', 'oritech-2.0.0-', 'applied_oritech-')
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
    require(old_runtime == 'META-INF/jarjar/reforging-compatibility-runtime-1.0.19.jar', 'Unexpected runtime input')
    old_runtime_bytes = binary.pop(old_runtime)
    runtime = unpack(old_runtime_bytes)
    previous_runtime = dict(runtime)

    output.mkdir(parents=True)
    # Write previous runtime jar to build/ so runtime compilation can resolve any sibling runtime classes if needed.
    prev_runtime_jar = output / 'build/runtime-1.0.19.jar'
    prev_runtime_jar.parent.mkdir(parents=True, exist_ok=True)
    prev_runtime_jar.write_bytes(old_runtime_bytes)
    runtime_cp.append(prev_runtime_jar)

    compiled = {}
    for layer, names in SOURCES.items():
        classes = output / 'build' / layer
        classes.mkdir(parents=True)
        cp = early_cp if layer == 'early' else runtime_cp
        command = [
            str(args.java_home / 'bin/javac'), '--release', '25', '-g:none', '-proc:none',
            '-cp', os.pathsep.join(map(str, cp)), '-d', str(classes),
            *[str(SCOPE / n) for n in names],
        ]
        result = subprocess.run(command, capture_output=True, text=True)
        (output / ('compile-' + layer + '.log')).write_text(result.stdout + result.stderr)
        require(result.returncode == 0, 'javac failed for ' + layer + ':\n' + result.stdout + result.stderr)
        compiled[layer] = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob('*.class')}
        require(compiled[layer] and all(matches_prefix(k, EXPECTED_CLASS_PREFIXES[layer]) for k in compiled[layer]),
                'Unexpected compiled classes in ' + layer + ': ' + str(sorted(compiled[layer])))

    # Remove old inner classes before updating so no stale anonymous/nested classes survive.
    for old_key in list(runtime.keys()):
        if matches_prefix(old_key, EXPECTED_CLASS_PREFIXES['runtime']):
            del runtime[old_key]
    for old_key in list(binary.keys()):
        if matches_prefix(old_key, EXPECTED_CLASS_PREFIXES['early']):
            del binary[old_key]
    runtime.update(compiled['runtime'])
    binary.update(compiled['early'])

    # Update ClassProcessorProvider service registry in early JAR & sources.
    service_path = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
    service_entry = 'net.latrox.reforging.tbcompat.loader.TravelersBackpackCompatProvider'
    old_service = binary[service_path].decode('utf-8')
    require(service_entry not in old_service, 'Service already registered')
    new_service = (old_service.rstrip('\r\n') + '\n' + service_entry + '\n').encode('utf-8')
    binary[service_path] = new_service
    sources[EARLY_SERVICE] = new_service

    # Update neoforge.mods.toml in runtime JAR & sources (bump reviewed Architectury 20.2.x & Oritech exp15 bounds).
    runtime_metadata = 'META-INF/neoforge.mods.toml'
    require(runtime[runtime_metadata] == sources[RUNTIME_METADATA], 'Runtime metadata/source mismatch')
    meta_text = runtime[runtime_metadata].decode('utf-8')
    for old, new in (
        ('modId="architectury"\ntype="required"\nversionRange="[20.1.17,20.2)"',
         'modId="architectury"\ntype="required"\nversionRange="[20.1.17,20.3)"'),
        ('modId="oritech"\ntype="required"\nversionRange="[2.0.0-exp13,2.0.0-exp15)"',
         'modId="oritech"\ntype="required"\nversionRange="[2.0.0-exp13,2.0.0-exp16)"'),
        ('modId="emi"\ntype="required"\nversionRange="[1.1.24,1.2)"',
         'modId="emi"\ntype="required"\nversionRange="[1.1.24,)"'),
    ):
        require(meta_text.count(old) == 1, 'Expected exact metadata block: ' + old)
        meta_text = meta_text.replace(old, new, 1)
    new_metadata = meta_text.rstrip('\r\n').encode('utf-8') + b'\n' + TB_TOML_ADDITION
    runtime[runtime_metadata] = new_metadata
    sources[RUNTIME_METADATA] = new_metadata

    new_runtime = f'META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar'
    binary[new_runtime] = pack(runtime)
    jar['path'] = new_runtime
    jar['version'] = {'range': f'[{VERSION}]', 'artifactVersion': VERSION}
    binary[metadata] = jb(jarjar)
    sources['src/early/resources/' + metadata] = binary[metadata]

    manifest = 'META-INF/MANIFEST.MF'
    require(binary[manifest].count(b'Implementation-Version: 1.0.19') == 1, 'Unexpected outer version')
    binary[manifest] = binary[manifest].replace(b'Implementation-Version: 1.0.19', f'Implementation-Version: {VERSION}'.encode())
    sources['src/early/resources/' + manifest] = binary[manifest]

    notice = f'META-INF/NOTICE-ReForging-{VERSION}.txt'
    binary[notice] = (
        b"Own MIT-licensed compatibility update: fixes LAN guest Xaero waypoint persistence "
        b"across mcwifipnp/public IP/VPN/Direct Connect and multi-session/multi-dimension joins, "
        b"adds guarded Traveler's Backpack 11.2.10 Curios placement/pickup and sleeping bag "
        b"visibility/placement compatibility, and adds reviewed PF-EMI 2.0.0+26.1.2 compatibility "
        b"across EMI lifecycle, search, tooltip profiling, JEMI layout, catalog reload and material "
        b"recipe deduplication while retaining SEMI 1.1.24 support. Original third-party archives remain unchanged.\n"
    )
    sources['src/early/resources/' + notice] = binary[notice]

    index = json.loads(sources['source-manifest.json'])
    by_name = {row['archivePath']: row for row in index['sources']}
    for name in all_sources:
        data = (SCOPE / name).read_bytes()
        sources[name] = data
        if name in by_name:
            by_name[name]['sha256'] = sha(data)
        else:
            layer = NEW_SOURCES[name]
            index['sources'].append({'layer': layer, 'archivePath': name, 'sha256': sha(data)})
    index['sources'].sort(key=lambda r: (r['layer'], r['archivePath']))
    for row in index['sources']:
        require(sha(sources[row['archivePath']]) == row['sha256'], 'Source index hash mismatch: ' + row['archivePath'])
    index['version'] = VERSION
    index['sourceCount'] = len(index['sources'])
    index['licenses'].append({'layer': 'early', 'path': notice, 'sha256': sha(binary[notice])})
    compiled_hashes = {layer: {n: sha(data) for n, data in sorted(rows.items())} for layer, rows in compiled.items()}
    index['compatibilityRevision120'] = {
        'baseBinarySha256': BINARY_SHA,
        'baseSourcesSha256': SOURCES_SHA,
        'changedSources': list(all_sources),
        'changedResources': [EARLY_SERVICE, RUNTIME_METADATA],
        'compiledClasses': compiled_hashes,
        'originalModArchivesModified': False,
        'questEditorLockChanged': False,
        'runtimeChanges': sorted(delta(previous_runtime, runtime)),
        'validation': 'Compilation complete; offline bytecode and unit verification pending.',
    }
    sources['source-manifest.json'] = jb(index)

    require(sources['README.txt'].count(b'ReForging Companion 1.0.19') == 1, 'Unexpected source README version')
    sources['README.txt'] = sources['README.txt'].replace(b'ReForging Companion 1.0.19', f'ReForging Companion {VERSION}'.encode(), 1)

    for name in ['build_companion120.py', 'README.md', 'integration.json']:
        sources[f'BUILD-{VERSION}/{name}'] = (SCOPE / name).read_bytes()
    sources[f'BUILD-{VERSION}/compile-inputs.json'] = jb(inputs)

    jar_output = output / f'reforging-compatibility-26.1.2-{VERSION}.jar'
    source_output = output / f'reforging-compatibility-26.1.2-{VERSION}-sources.zip'
    jar_output.write_bytes(pack(binary))
    source_output.write_bytes(pack(sources))

    report = {
        'status': 'DEVELOPMENT_BUILT_UNTESTED',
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
