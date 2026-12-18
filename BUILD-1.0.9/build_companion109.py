#!/usr/bin/env python3
"""Build the isolated 1.0.9 development overlay; no tests, profile writes or upload."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import sys
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[3]
SCOPE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as archive_tools

VERSION = "1.0.9"
NAME = "reforging-compatibility-26.1.2-"
BASE_BINARY = "14eaaf360daf1794dd8ffbf130c21e7d4f5688313bb9ae767b795233ee987ef8"
BASE_SOURCES = "db306fd6961842d7f5a1049c93dac7117183dbaec60472c091c369ecb69128f1"
META = "META-INF/neoforge.mods.toml"
SOURCE = "src/runtime/java/net/latrox/reforging/occultismsync/BattlefieldSync.java"
NATIVE_OCCULTISM = "occultism-26.1.2-neoforge-1.260.4.jar"
NATIVE_OCCULTISM_SHA = "cc0dbcb436a2460ce5b40848008345456e4d679d3499205481ff38ec4916db34"


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build(base: Path, archives: Path, output: Path, java_home: Path) -> dict:
    jar = base / (NAME + "1.0.8.jar")
    source_zip = base / (NAME + "1.0.8-sources.zip")
    portable.require(portable.digest(jar) == BASE_BINARY, "Immutable published Companion 1.0.8 required")
    portable.require(portable.digest(source_zip) == BASE_SOURCES, "Complete published 1.0.8 source archive required")
    occultism = archives / NATIVE_OCCULTISM
    portable.require(portable.digest(occultism) == NATIVE_OCCULTISM_SHA, "Reviewed Occultism 1.260.4 required")
    guards_path = SCOPE / "occultism-native-guards.json"
    guards = json.loads(guards_path.read_text())
    with zipfile.ZipFile(occultism) as upstream:
        for path, expected in guards.items():
            portable.require(sha(upstream.read(path)) == expected, "Changed native synchronization capability: " + path)

    original = archive_tools.unpack(jar.read_bytes())
    binary = dict(original)
    sources = archive_tools.unpack(source_zip.read_bytes())
    old_jij = json.loads(binary["META-INF/jarjar/metadata.json"])
    portable.require(len(old_jij["jars"]) == 1, "Expected one nested runtime archive")
    old_runtime_path = old_jij["jars"][0]["path"]
    original_runtime = archive_tools.unpack(binary.pop(old_runtime_path))
    runtime = dict(original_runtime)
    output.mkdir(parents=True, exist_ok=False)
    work = output / "build"
    work.mkdir()
    old_runtime_jar = work / "runtime-1.0.8.jar"
    old_runtime_jar.write_bytes(original[old_runtime_path])
    paths = json.loads((base / "classpaths.json").read_text())
    production = sorted((SCOPE / "src/runtime/java").rglob("*.java"))
    portable.require(any(p.relative_to(SCOPE).as_posix() == SOURCE for p in production), "Occultism overlay source missing")
    portable.require(all("/occultismsync/" in str(p) or "/pets/" in str(p) for p in production), "Unexpected source outside reviewed components")
    classpath = [str(old_runtime_jar), str(occultism), *[str(p) for p in sorted(archives.glob("*.jar"))], *paths["early"], *paths["runtime"]]
    classes = work / "runtime-classes"
    classes.mkdir()
    portable.java_run(java_home / "bin", work, "compile-runtime", "javac", [
        "--release", "25", "-g:none", "-proc:none", "-cp", os.pathsep.join(dict.fromkeys(classpath)),
        "-d", classes, *production,
    ])
    compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
    portable.require(compiled and all(n.startswith(("net/latrox/reforging/occultismsync/BattlefieldSync", "net/latrox/reforging/pets/")) for n in compiled), "Compiler emitted unexpected classes")
    # javac emits the unchanged nested record again, dropping its historical
    # SourceFile attribute under -g:none. Retain the original transport bytecode;
    # only the outer constructor/guard and the independent pet component change.
    snapshot = "net/latrox/reforging/occultismsync/BattlefieldSync$SnapshotPacket.class"
    portable.require(snapshot in compiled and snapshot in original_runtime, "Original legacy packet missing")
    replacements = {n: raw for n, raw in compiled.items() if n != snapshot}
    runtime.update(replacements)

    metadata = runtime[META].decode()
    old_block = 'modId="reforging_occultism_sync"\nversion="1.0.3"'
    portable.require(metadata.count(old_block) == 1 and metadata.count('versionRange="[1.259.0]"') == 1, "Unexpected legacy Occultism metadata")
    metadata = metadata.replace(old_block, 'modId="reforging_occultism_sync"\nversion="1.0.4"')
    metadata = metadata.replace('versionRange="[1.259.0]"', 'versionRange="[1.259.0,1.261)"')
    metadata = metadata.replace('Separate exact-version transport for the original server-generated Occultism Battlefield recipe data; required on client and server.', 'Hash-guarded Battlefield recipe compatibility: legacy transport or independently reviewed native synchronization.')
    fragment = SCOPE / "src/runtime/resources/META-INF/reforging-pets.mods.toml"
    if fragment.exists():
        portable.require(any("/pets/" in str(p) for p in production), "Pet metadata requires its source")
        metadata += "\n\n" + fragment.read_text().strip() + "\n"
    else:
        portable.require(not any("/pets/" in str(p) for p in production), "Pet source requires metadata")
    parsed = tomllib.loads(metadata)
    ids = [row["modId"] for row in parsed["mods"]]
    portable.require(len(ids) == len(set(ids)), "Duplicate runtime mod IDs")
    runtime[META] = metadata.encode()
    sources["src/runtime/resources/" + META] = runtime[META]
    notice = "META-INF/NOTICE-ReForging-1.0.9.txt"
    runtime[notice] = b"Own MIT-licensed ReForging compatibility additions: independently hash-guarded selection of native Occultism Battlefield synchronization, retaining the legacy transport only for its reviewed original classes; optional protection of temporary summoned companions from permanent conversion or capture. Original third-party archives and implementation code are not redistributed by these additions.\n"
    sources["src/runtime/resources/" + notice] = runtime[notice]
    if fragment.exists():
        sources[fragment.relative_to(SCOPE).as_posix()] = fragment.read_bytes()

    index = json.loads(sources["source-manifest.json"])
    portable.require(index["version"] == "1.0.8" and index["sourceCount"] == 115, "Unexpected complete base source inventory")
    for source in production:
        path = source.relative_to(SCOPE).as_posix()
        sources[path] = source.read_bytes()
        found = [row for row in index["sources"] if row["archivePath"] == path]
        if found:
            portable.require(len(found) == 1 and path == SOURCE, "Only the own Battlefield source can be replaced")
            found[0]["sha256"] = sha(sources[path])
        else:
            portable.require("/pets/" in path, "Unreviewed source addition")
            index["sources"].append({"component": "pet-conversion-guard", "layer": "runtime", "archivePath": path, "sha256": sha(sources[path])})
    index["version"] = VERSION
    index["sourceCount"] = len(index["sources"])
    index["components"] = len({row["component"] for row in index["sources"]})
    index["sourceScope"] = f"Complete own implementation sources for the preserved early providers and {len(ids)} runtime mod components. Original dependency archives are not included."
    index["licenses"].append({"layer": "runtime", "path": notice, "sha256": sha(runtime[notice])})
    index["compatibilityRevision109"] = {
        "status": "BUILT_UNTESTED", "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "occultismRange": "[1.259.0,1.261)", "nativeOccultismClassGuards": guards,
        "unknownChangedClassesFailClosed": True, "nativeTransportHasNoLegacyListenersOrPayload": True,
        "originalModArchivesModified": False, "testsRun": False, "nativeAcceptance": "PENDING_CURRENT_BATCH_AUTHORIZATION",
    }
    for row in index["sources"]:
        portable.require(sha(sources[row["archivePath"]]) == row["sha256"], "Source inventory mismatch")
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    sources["BUILD-1.0.9/build_companion109.py"] = Path(__file__).read_bytes()
    sources["BUILD-1.0.9/occultism-native-guards.json"] = guards_path.read_bytes()
    readme = SCOPE / "README.md"
    if readme.exists():
        sources["BUILD-1.0.9/README.md"] = readme.read_bytes()

    manifest = "META-INF/MANIFEST.MF"
    portable.require(binary[manifest].count(b"Implementation-Version: 1.0.8") == 1, "Unexpected binary implementation version")
    binary[manifest] = binary[manifest].replace(b"Implementation-Version: 1.0.8", b"Implementation-Version: 1.0.9")
    sources["src/early/resources/" + manifest] = binary[manifest]
    new_runtime_path = "META-INF/jarjar/reforging-compatibility-runtime-1.0.9.jar"
    binary[new_runtime_path] = portable.historical_pack(runtime)
    old_jij["jars"][0]["path"] = new_runtime_path
    old_jij["jars"][0]["version"] = {"range": "[1.0.9]", "artifactVersion": VERSION}
    binary["META-INF/jarjar/metadata.json"] = (json.dumps(old_jij, indent=2) + "\n").encode()
    sources["src/early/resources/META-INF/jarjar/metadata.json"] = binary["META-INF/jarjar/metadata.json"]

    allowed_early = {manifest, "META-INF/jarjar/metadata.json", old_runtime_path}
    portable.require(all(binary.get(n) == raw for n, raw in original.items() if n not in allowed_early), "Existing early production content changed")
    allowed_runtime = set(replacements) | {META}
    portable.require(all(runtime.get(n) == raw for n, raw in original_runtime.items() if n not in allowed_runtime), "Unrelated runtime implementation changed")
    archive = output / (NAME + VERSION + ".jar")
    source_output = output / (NAME + VERSION + "-sources.zip")
    archive.write_bytes(portable.historical_pack(binary))
    source_output.write_bytes(portable.historical_pack(sources))
    changes = {n: sha(runtime[n]) for n in sorted(runtime) if original_runtime.get(n) != runtime[n]}
    report = {
        "status": "BUILT_UNTESTED", "version": VERSION, "binary": str(archive), "binarySha256": portable.digest(archive),
        "sources": str(source_output), "sourcesSha256": portable.digest(source_output), "sourceCount": index["sourceCount"],
        "runtimeModCount": len(ids), "compiledClassCount": len(compiled), "runtimeChanges": changes,
        "preservedEarlyClasses": True, "testsRun": False, "installed": False, "published": False,
        "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "notes": "Compilation and input/packaging integrity guards only; behavioral validation and native acceptance remain pending.",
    }
    (output / "build-report.json").write_text(json.dumps(report, indent=2) + "\n")
    (output / "classpaths.json").write_text(json.dumps(paths, indent=2) + "\n")
    portable.require(portable.digest(jar) == BASE_BINARY and portable.digest(source_zip) == BASE_SOURCES, "Base artifacts changed")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, required=True)
    parser.add_argument("--archives", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    print(json.dumps(build(args.base_dir.resolve(), args.archives.resolve(), args.output.resolve(), portable.find_java_home(args.java_home)), indent=2))
