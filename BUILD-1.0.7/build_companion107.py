#!/usr/bin/env python3
"""Build the separate 1.0.7 overlay; validation and deployment are separate steps."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[3]
SCOPE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as archive_tools

VERSION = "1.0.7"
BASE_BINARY = "46c5884b67f1fb7cd49f845d3e3415e49549dccf3799dfcf064f3e15c111ca38"
BASE_SOURCES = "9a927bc1d17f281f680dcaffff0b27326594e76e20115fd803d11fd01c58fd00"
NAME = "reforging-compatibility-26.1.2-"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
PROVIDERS = {
    "net.latrox.reforging.farmland.FarmlandProtectionProvider": "regions-farmland-protection",
    "net.latrox.reforging.kjscomponents.ItemStackSelfProvider": "kubejs-itemstack-self",
}


def build(base_dir: Path, output: Path, java_home: Path) -> dict:
    base_jar, base_src = (base_dir / (NAME + "1.0.6" + suffix) for suffix in (".jar", "-sources.zip"))
    portable.require(portable.digest(base_jar) == BASE_BINARY and portable.digest(base_src) == BASE_SOURCES,
                     "Immutable published 1.0.6 base required")
    binary = archive_tools.unpack(base_jar.read_bytes())
    sources = archive_tools.unpack(base_src.read_bytes())
    initial = dict(binary)
    paths = json.loads((base_dir / "classpaths.json").read_text())
    output.mkdir(parents=True)
    classes = output / "build/early-classes"
    classes.mkdir(parents=True)
    production = sorted((SCOPE / "src/early/java").rglob("*.java"))
    portable.require(len(production) == len(PROVIDERS), "Exactly the reviewed new provider sources")
    portable.java_run(java_home / "bin", output / "build", "compile-early", "javac", [
        "--release", "25", "-g:none", "-proc:none", "-cp", os.pathsep.join(paths["early"]),
        "-d", classes, *production])
    compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
    expected = {provider.replace(".", "/") + suffix for provider in PROVIDERS for suffix in (".class", "$Processor.class")}
    portable.require(set(compiled) == expected and not (expected & binary.keys()), "Only new provider classes may be added")
    binary.update(compiled)
    for provider in PROVIDERS:
        portable.require(provider.encode() not in binary[SERVICE], "Provider already registered")
        binary[SERVICE] = binary[SERVICE].rstrip() + b"\n" + provider.encode() + b"\n"
    sources["src/early/resources/" + SERVICE] = binary[SERVICE]
    manifest = "META-INF/MANIFEST.MF"
    portable.require(binary[manifest].count(b"Implementation-Version: 1.0.6") == 1, "Expected base bundle version")
    binary[manifest] = binary[manifest].replace(b"Implementation-Version: 1.0.6", b"Implementation-Version: 1.0.7")
    sources["src/early/resources/" + manifest] = binary[manifest]
    metadata = "META-INF/jarjar/metadata.json"
    jij = json.loads(binary[metadata])
    portable.require(len(jij["jars"]) == 1, "Expected one runtime archive")
    old_nested = jij["jars"][0]["path"]
    unchanged_runtime = binary.pop(old_nested)
    new_nested = "META-INF/jarjar/reforging-compatibility-runtime-1.0.7.jar"
    binary[new_nested] = unchanged_runtime
    jij["jars"][0]["path"] = new_nested
    jij["jars"][0]["version"] = {"range": "[1.0.7]", "artifactVersion": "1.0.7"}
    binary[metadata] = (json.dumps(jij, indent=2) + "\n").encode()
    sources["src/early/resources/" + metadata] = binary[metadata]
    notice = "META-INF/NOTICE-ReForging-1.0.7.txt"
    binary[notice] = b"Own MIT-licensed Companion 1.0.7 additions: guarded Regions Unexplored farmland delegation through the native trample event and guarded concrete KubeJS ItemStack self bridges. Original archives remain unchanged.\n"
    sources["src/early/resources/" + notice] = binary[notice]
    index = json.loads(sources["source-manifest.json"])
    portable.require(index["version"] == "1.0.6" and index["sourceCount"] == 110, "Expected complete base source inventory")
    for p in production:
        path = p.relative_to(SCOPE).as_posix()
        portable.require(path not in sources, "New source cannot replace existing production")
        sources[path] = p.read_bytes()
        index["sources"].append({"component": next(component for provider, component in PROVIDERS.items() if path.endswith(provider.replace(".", "/") + ".java")), "layer": "early", "archivePath": path,
                                 "sha256": archive_tools.sha(sources[path])})
    index["version"], index["sourceCount"] = VERSION, 112
    index["components"] += 2
    index["licenses"].append({"layer": "early", "path": notice, "sha256": archive_tools.sha(binary[notice])})
    index["compatibilityRevision107"] = {
        "status": "BUILT_VALIDATION_SEPARATE", "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "upstreamArchivesModified": False, "runtimeArchiveByteIdentical": True,
        "compiledClasses": {name: archive_tools.sha(raw) for name, raw in compiled.items()},
        "scope": "Guarded RUFarmlandBlock superclass delegation and concrete ItemStack self bridges for the reviewed KubeJS default-method conflict"}
    sources["BUILD-1.0.7/build_companion107.py"] = Path(__file__).read_bytes()
    sources["BUILD-1.0.7/README.md"] = (SCOPE / "README.md").read_bytes()
    sources["BUILD-1.0.7/validate_companion107.py"] = (SCOPE / "validate_companion107.py").read_bytes()
    for path in sorted((SCOPE / "tests").glob("*.java")):
        sources["BUILD-1.0.7/" + path.relative_to(SCOPE).as_posix()] = path.read_bytes()
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    allowed = {SERVICE, manifest, metadata, old_nested}
    portable.require(all(binary.get(name) == raw for name, raw in initial.items() if name not in allowed),
                     "Existing production classes and resources must remain unchanged")
    portable.require(binary[new_nested] == initial[old_nested], "Runtime archive must remain byte-identical")
    jar = output / (NAME + VERSION + ".jar")
    src = output / (NAME + VERSION + "-sources.zip")
    jar.write_bytes(portable.historical_pack(binary))
    src.write_bytes(portable.historical_pack(sources))
    portable.json_write(output / "classpaths.json", paths)
    report = {"status": "BUILT_VALIDATION_SEPARATE", "version": VERSION,
        "binary": {"path": str(jar), "sha256": portable.digest(jar)},
        "sources": {"path": str(src), "sha256": portable.digest(src)},
        "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES, "sourceCount": 112,
        "allExistingProductionClassesByteIdentical": True, "runtimeArchiveByteIdentical": True,
        "originalArchivesModified": False, "profilesModified": False,
        "testsIncluded": True, "testsRunByBuild": False, "validationProgramsRunByBuild": False,
        "gameLaunched": False, "published": False}
    portable.json_write(output / "build-report.json", report)
    portable.require(portable.digest(base_jar) == BASE_BINARY and portable.digest(base_src) == BASE_SOURCES, "Base inputs changed")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/mod-updates-20261101/companion-106-candidate1")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    output = args.output.resolve()
    portable.require(output.is_relative_to(ROOT / ".local-build") and not output.exists(), "Fresh local development output required")
    print(json.dumps(build(args.base_dir.resolve(), output, portable.find_java_home(args.java_home)), indent=2))
