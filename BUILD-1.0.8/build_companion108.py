#!/usr/bin/env python3
"""Build the guarded 1.0.8 compatibility overlay; never test, install or publish."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[3]
SCOPE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as archive_tools

VERSION = "1.0.8"
NAME = "reforging-compatibility-26.1.2-"
BASE_BINARY = "247bdf86fee0767b8c6d45c6c3894f2c4df248582e6808ad3adaab055c7a9a57"
BASE_SOURCES = "68bdfdaf97d0c35b58ac5f2e47b5a899b954a26f8e8d9c0f631ee95586afb2b9"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
PROVIDER = "net.latrox.reforging.heat.HeatEnergyRemainderProvider"
WORKBENCH_PROVIDER = "net.latrox.reforging.workbench.WorkbenchShiftProvider"
PROVIDERS = (PROVIDER, WORKBENCH_PROVIDER)
TEMPLATE = "reforging/templates/HeatEnergyTemplate.class"
CORE_NAME = "Mekanism-Version-Locked-26.1.2-2.11.jar"
GENERATORS_NAME = "MekanismGenerators-Version-Locked-26.1.2-1.4.jar"
FURNITURE_NAME = "refurbished_furniture-neoforge-26.1.2-1.0.23.jar"
REVIEWED_CLASSES = {
    CORE_NAME: {
        "mekanism/common/lib/transaction/SimpleDoubleJournal.class": "dca6b4480e61697af0c157bf7c13c9693b25a976a36612bf2623b2d57c221248",
        "mekanism/common/capabilities/energy/BasicEnergyContainer.class": "6d47ed15434a48ba3001d5407d0c0f81796aa3f924b4e59bf43fedad2e69fc93",
        "mekanism/api/energy/IEnergyContainer.class": "93f0d066899bce10ea58470ad61211e0ac23b36440c8e6e56f57e15111e8a05b",
    },
    GENERATORS_NAME: {
        "mekanism/generators/common/tile/TileEntityHeatGenerator.class": "fcc584be2f1d89818aafbe2347afe3501c7a14b0f63770db2075c151ead6f27c",
    },
    FURNITURE_NAME: {
        "com/mrcrayfish/furniture/refurbished/inventory/WorkbenchMenu.class": "a69f58a230bc16c7f37a90a245c98e6f2d4f3807acb964f4b8f5ae65a72b3b76",
    },
}


def build(base_dir: Path, mods: Path, output: Path, java_home: Path) -> dict:
    base_jar, base_sources = (base_dir / (NAME + "1.0.7" + suffix) for suffix in (".jar", "-sources.zip"))
    portable.require(portable.digest(base_jar) == BASE_BINARY and portable.digest(base_sources) == BASE_SOURCES,
                     "Immutable published 1.0.7 binary and sources required")
    inputs = {base_jar: BASE_BINARY, base_sources: BASE_SOURCES}
    for filename, expected in REVIEWED_CLASSES.items():
        original = mods / filename
        inputs[original] = portable.digest(original)
        with zipfile.ZipFile(original) as archive:
            for name, digest in expected.items():
                portable.require(archive_tools.sha(archive.read(name)) == digest, "Review changed native class before building: " + name)

    binary = archive_tools.unpack(base_jar.read_bytes())
    sources = archive_tools.unpack(base_sources.read_bytes())
    before = dict(binary)
    paths = json.loads((base_dir / "classpaths.json").read_text())
    inputs[base_dir / "classpaths.json"] = portable.digest(base_dir / "classpaths.json")
    output.mkdir(parents=True)
    work = output / "build"
    work.mkdir()
    early_sources = sorted((SCOPE / "src/early/java").rglob("*.java"))
    templates = sorted((SCOPE / "src/templates/java").rglob("*.java"))
    portable.require(len(early_sources) == 2 and len(templates) == 1, "Only the two providers and one own template are in scope")
    for source in [*early_sources, *templates]:
        inputs[source] = portable.digest(source)

    compiled = {}
    for layer, production, classpath in (
        ("early", early_sources, paths["early"]),
        ("templates", templates, [str(mods / CORE_NAME), str(mods / GENERATORS_NAME), *paths["early"], *paths["runtime"]]),
    ):
        classes = work / (layer + "-classes")
        classes.mkdir()
        portable.java_run(java_home / "bin", work, "compile-" + layer, "javac", [
            "--release", "25", "-g:none", "-proc:none", "-cp", os.pathsep.join(dict.fromkeys(classpath)),
            "-d", classes, *production,
        ])
        additions = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
        portable.require(not (additions.keys() & compiled.keys()), "Compiled class collision")
        compiled.update(additions)
    expected = {provider.replace(".", "/") + suffix for provider in PROVIDERS for suffix in (".class", "$Processor.class")} | {TEMPLATE}
    portable.require(set(compiled) == expected and not (expected & binary.keys()), "Only the reviewed new classes may be added")
    binary.update(compiled)
    for provider in PROVIDERS:
        portable.require(provider.encode() not in binary[SERVICE], "Provider already present")
        binary[SERVICE] = binary[SERVICE].rstrip() + b"\n" + provider.encode() + b"\n"
    sources["src/early/resources/" + SERVICE] = binary[SERVICE]

    manifest = "META-INF/MANIFEST.MF"
    portable.require(binary[manifest].count(b"Implementation-Version: 1.0.7") == 1, "Unexpected base version")
    binary[manifest] = binary[manifest].replace(b"Implementation-Version: 1.0.7", b"Implementation-Version: 1.0.8")
    sources["src/early/resources/" + manifest] = binary[manifest]
    metadata = "META-INF/jarjar/metadata.json"
    jij = json.loads(binary[metadata])
    portable.require(len(jij["jars"]) == 1, "Expected one unchanged nested runtime archive")
    old_nested = jij["jars"][0]["path"]
    new_nested = "META-INF/jarjar/reforging-compatibility-runtime-1.0.8.jar"
    original_runtime = archive_tools.unpack(binary.pop(old_nested))
    runtime = dict(original_runtime)
    runtime_metadata = "META-INF/neoforge.mods.toml"
    old_range, new_range = b'[26.1.2-8.0.7]', b'[26.1.2-8.0.7,26.1.2-8.1)'
    portable.require(runtime[runtime_metadata].count(old_range) == 1, "Expected one reviewed KubeJS dependency pin")
    runtime[runtime_metadata] = runtime[runtime_metadata].replace(old_range, new_range)
    # The component's four independently guarded classes are unchanged in 8.0.8.
    # Metadata permits the same minor API line; unknown changed classes still
    # fail their exact bytecode guards rather than being silently accepted.
    sources["src/runtime/resources/" + runtime_metadata] = runtime[runtime_metadata]
    binary[new_nested] = portable.historical_pack(runtime)
    jij["jars"][0]["path"] = new_nested
    jij["jars"][0]["version"] = {"range": "[1.0.8]", "artifactVersion": VERSION}
    binary[metadata] = (json.dumps(jij, indent=2) + "\n").encode()
    sources["src/early/resources/" + metadata] = binary[metadata]
    notice = "META-INF/NOTICE-ReForging-1.0.8.txt"
    binary[notice] = b"Own MIT-licensed Companion 1.0.8 additions: guarded Mekanism Heat Generator fractional-energy accumulation with a bounded native transaction journal, and Refurbished Furniture Workbench outbound slot-range correction. Thermal equations, native output limits and Workbench crafting callbacks are retained. Original third-party archives remain unchanged. Native classes are inspected and transformed in memory, not redistributed in these additions.\n"
    sources["src/early/resources/" + notice] = binary[notice]

    index = json.loads(sources["source-manifest.json"])
    portable.require(index["version"] == "1.0.7" and index["sourceCount"] == 112, "Complete immutable 1.0.7 source inventory required")
    for source in [*early_sources, *templates]:
        archive_path = source.relative_to(SCOPE).as_posix()
        portable.require(archive_path not in sources, "New source must not overwrite previous production source")
        sources[archive_path] = source.read_bytes()
        component = "workbench-shift-range" if "/workbench/" in archive_path else "mekanism-heat-fraction"
        index["sources"].append({"component": component, "layer": "early", "archivePath": archive_path,
                                 "sha256": archive_tools.sha(sources[archive_path])})
    index["version"] = VERSION
    index["sourceCount"] = len(index["sources"])
    index["components"] = len({row["component"] for row in index["sources"]})
    index["licenses"].append({"layer": "early", "path": notice, "sha256": archive_tools.sha(binary[notice])})
    index["compatibilityRevision108"] = {
        "status": "BUILT_UNTESTED", "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "upstreamArchivesModified": False, "runtimeArchiveByteIdentical": False,
        "runtimeOnlyChange": {"path": runtime_metadata, "kubejsVersionRange": new_range.decode(), "allRuntimeClassesByteIdentical": True},
        "compiledClasses": {name: archive_tools.sha(raw) for name, raw in compiled.items()},
        "reviewedNativeClassSha256": REVIEWED_CLASSES,
        "scope": "Heat Generator bounded transient fractional FE; Workbench outbound player ranges exclude result preview",
    }
    for row in index["sources"]:
        portable.require(archive_tools.sha(sources[row["archivePath"]]) == row["sha256"], "Source inventory mismatch")
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    sources["BUILD-1.0.8/build_companion108.py"] = Path(__file__).read_bytes()
    sources["BUILD-1.0.8/README.md"] = (SCOPE / "README.md").read_bytes()
    # Historical migration helpers contain a private Windows-profile search
    # anchor. Publish the same generic anchor used by the accepted source ZIPs.
    helper = (ROOT / "tools/portable/companion.py").read_text()
    helper = re.sub(r"([A-Z]:\\\\)Users\\\\[^\\]+\\\\", lambda m: m[1] + "MinecraftDeveloper\\\\", helper)
    sources["BUILD-1.0.8/companion.py"] = helper.encode()
    sources["BUILD-1.0.8/companion_updates_20261101.py"] = (ROOT / "tools/portable/companion_updates_20261101.py").read_bytes()
    sources["BUILD-1.0.8/validate_companion108.py"] = (SCOPE / "validate_companion108.py").read_bytes()
    for test in sorted((SCOPE / "tests").glob("*.java")):
        sources["BUILD-1.0.8/tests/" + test.name] = test.read_bytes()
    allowed = {SERVICE, manifest, metadata, old_nested}
    portable.require(all(binary.get(name) == raw for name, raw in before.items() if name not in allowed),
                     "Existing production classes/resources changed")
    portable.require(all(runtime[n] == raw for n, raw in original_runtime.items() if n != runtime_metadata)
                     and runtime.keys() == original_runtime.keys(), "Unexpected nested runtime change")
    for path, digest in inputs.items():
        portable.require(portable.digest(path) == digest, "Input changed while building: " + str(path))
    jar = output / (NAME + VERSION + ".jar")
    source_archive = output / (NAME + VERSION + "-sources.zip")
    jar.write_bytes(portable.historical_pack(binary))
    source_archive.write_bytes(portable.historical_pack(sources))
    portable.json_write(output / "classpaths.json", paths)
    report = {
        "status": "DEVELOPMENT_BUILT_UNTESTED", "version": VERSION,
        "binary": {"path": str(jar), "sha256": portable.digest(jar)},
        "sources": {"path": str(source_archive), "sha256": portable.digest(source_archive)},
        "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "sourceCount": index["sourceCount"], "providersAdded": list(PROVIDERS),
        "allExistingProductionClassesByteIdentical": True, "runtimeArchiveByteIdentical": False,
        "runtimeOnlyChange": "KubeJS dependency range; independently guarded production code unchanged",
        "originalArchivesModified": False, "profilesModified": False,
        "testsRun": False, "gameLaunched": False, "published": False,
    }
    portable.json_write(output / "build-report.json", report)
    portable.json_write(output / "immutable-inputs.json", {str(path): digest for path, digest in inputs.items()})
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/release-0.3.1/companion107-candidate3")
    parser.add_argument("--mods", type=Path, required=True, help="Read-only folder containing the reviewed native Mekanism and Furniture archives")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    portable.require(sys.version_info >= (3, 11) and sys.flags.optimize == 0, "Python 3.11+ without -O required")
    output = args.output.resolve()
    portable.require(output.is_relative_to(ROOT / ".local-build") and not output.exists(), "Fresh .local-build output required")
    print(json.dumps(build(args.base_dir.resolve(), args.mods.resolve(), output, portable.find_java_home(args.java_home)), indent=2))
