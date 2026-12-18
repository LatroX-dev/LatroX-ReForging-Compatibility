#!/usr/bin/env python3
"""Reproducible, separate 1.0.6 overlay over the immutable published 1.0.5 bundle."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import sys

ROOT = Path(__file__).resolve().parents[4]
SCOPE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as previous

VERSION = "1.0.6"
BASE_BINARY = "edfacf35095a8cc9a9c56c07fcdc372b957bfb5b60570b97b067372e1924fc68"
BASE_SOURCES = "22a2ec2147696942a192d3671f38afaded6781b544eea5e97b0fd0469d5b3ab1"
NAME = "reforging-compatibility-26.1.2-"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
PROVIDER = "net.latrox.reforging.emiprofiler.EmiProfilerProvider"


def build(base_dir: Path, output: Path, java_home: Path) -> dict:
    base_jar = base_dir / (NAME + "1.0.5.jar")
    base_src = base_dir / (NAME + "1.0.5-sources.zip")
    portable.require(portable.digest(base_jar) == BASE_BINARY and portable.digest(base_src) == BASE_SOURCES,
                     "Immutable published 1.0.5 inputs required")
    binary, sources = previous.unpack(base_jar.read_bytes()), previous.unpack(base_src.read_bytes())
    initial = dict(binary)
    paths = json.loads((base_dir / "classpaths.json").read_text())
    output.mkdir(parents=True)
    classes = output / "build/early-classes"
    classes.mkdir(parents=True)
    production = sorted((SCOPE / "src/early/java").rglob("*.java"))
    portable.require(len(production) == 1, "Exactly one new source provider")
    portable.java_run(java_home / "bin", output / "build", "compile-early", "javac", [
        "--release", "25", "-g:none", "-proc:none", "-cp", os.pathsep.join(paths["early"]),
        "-d", classes, *production])
    compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
    names = {PROVIDER.replace(".", "/") + suffix for suffix in (".class", "$Processor.class")}
    portable.require(set(compiled) == names and not (names & binary.keys()), "Only new profiler provider classes")
    binary.update(compiled)
    portable.require(PROVIDER.encode() not in binary[SERVICE], "Provider already present")
    binary[SERVICE] = binary[SERVICE].rstrip() + b"\n" + PROVIDER.encode() + b"\n"
    sources["src/early/resources/" + SERVICE] = binary[SERVICE]
    manifest = "META-INF/MANIFEST.MF"
    portable.require(binary[manifest].count(b"Implementation-Version: 1.0.5") == 1, "Base version")
    binary[manifest] = binary[manifest].replace(b"Implementation-Version: 1.0.5", b"Implementation-Version: 1.0.6")
    sources["src/early/resources/" + manifest] = binary[manifest]
    metadata = "META-INF/jarjar/metadata.json"
    jij = json.loads(binary[metadata])
    portable.require(len(jij["jars"]) == 1, "One runtime bundle")
    old_nested = jij["jars"][0]["path"]
    runtime = previous.unpack(binary.pop(old_nested))
    toml = "META-INF/neoforge.mods.toml"
    old_range = b'versionRange="[1.1.24+26.1.2+neoforge]"'
    portable.require(runtime[toml].count(old_range) == 1, "One guarded SEMI viewer constraint")
    runtime[toml] = runtime[toml].replace(old_range, b'versionRange="[1.1.24,1.2)"')
    sources["src/runtime/resources/" + toml] = runtime[toml]
    new_nested = "META-INF/jarjar/reforging-compatibility-runtime-1.0.6.jar"
    jij["jars"][0]["path"] = new_nested
    jij["jars"][0]["version"] = {"range": "[1.0.6]", "artifactVersion": "1.0.6"}
    binary[metadata] = (json.dumps(jij, indent=2) + "\n").encode()
    sources["src/early/resources/" + metadata] = binary[metadata]
    binary[new_nested] = portable.historical_pack(runtime)
    notice = "META-INF/NOTICE-ReForging-1.0.6.txt"
    binary[notice] = b"Own MIT-licensed Companion 1.0.6 change: exact-guarded SEMI tooltip profiler scope repair. Original third-party archives remain unchanged.\n"
    sources["src/early/resources/" + notice] = binary[notice]
    index = json.loads(sources["source-manifest.json"])
    for p in production:
        name = p.relative_to(SCOPE).as_posix()
        portable.require(name not in sources, "New production source expected")
        sources[name] = p.read_bytes()
        index["sources"].append({"component": "emi-tooltip-profiler", "layer": "early", "archivePath": name, "sha256": previous.sha(sources[name])})
    index["version"], index["sourceCount"], index["components"] = VERSION, 110, 38
    index["licenses"].append({"layer": "early", "path": notice, "sha256": previous.sha(binary[notice])})
    index["compatibilityRevision106"] = {
        "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "upstreamArchivesModified": False, "semiRange": "[1.1.24,1.2)",
        "scope": "Only renderCurrentTooltip hover profiler swap becomes push; exact class and instruction guards remain active",
        "compiledClasses": {name: previous.sha(raw) for name, raw in compiled.items()}}
    for p in sorted(SCOPE.glob("*.py")) + sorted(SCOPE.glob("*.md")) + sorted((SCOPE / "tests").glob("*.java")):
        sources["BUILD-1.0.6/" + p.relative_to(SCOPE).as_posix()] = p.read_bytes()
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    allowed = {SERVICE, manifest, metadata, old_nested}
    portable.require(all(binary.get(name) == raw for name, raw in initial.items() if name not in allowed),
                     "Every existing production class must remain byte-identical to 1.0.5")
    jar, src = output / (NAME + VERSION + ".jar"), output / (NAME + VERSION + "-sources.zip")
    jar.write_bytes(portable.historical_pack(binary))
    src.write_bytes(portable.historical_pack(sources))
    portable.json_write(output / "classpaths.json", paths)
    report = {"version": VERSION, "status": "BUILT_VALIDATION_PENDING", "binary": {"path": str(jar), "sha256": portable.digest(jar)},
              "sources": {"path": str(src), "sha256": portable.digest(src)}, "baseBinarySha256": BASE_BINARY,
              "baseSourcesSha256": BASE_SOURCES, "sourceCount": 110, "allExistingProductionClassesByteIdentical": True,
              "originalArchivesModified": False, "profilesModified": False}
    portable.json_write(output / "build-report.json", report)
    portable.require(portable.digest(base_jar) == BASE_BINARY and portable.digest(base_src) == BASE_SOURCES, "Base inputs changed")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/mod-updates-20261101/companion-final4")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    output = args.output.resolve()
    portable.require(output.is_relative_to(ROOT / ".local-build") and not output.exists(), "Fresh .local-build output required")
    print(json.dumps(build(args.base_dir.resolve(), output, portable.find_java_home(args.java_home)), indent=2))
