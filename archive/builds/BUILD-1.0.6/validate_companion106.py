#!/usr/bin/env python3
"""Validate only the changed 1.0.6 scope and assembled bundle, without starting Minecraft."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import re
import sys

import build_companion106 as builder
ROOT, SCOPE, portable, previous = builder.ROOT, builder.SCOPE, builder.portable, builder.previous
sys.path.insert(0, str(SCOPE.parent))
import validate_companion105 as old_checks


def integrity(candidate: Path, base: Path) -> dict:
    report = json.loads((candidate / "build-report.json").read_text())
    jar, src = (Path(report[k]["path"]) for k in ("binary", "sources"))
    for key, path in (("binary", jar), ("sources", src)):
        portable.require(portable.digest(path) == report[key]["sha256"], "Candidate hash changed")
    binary, sources = previous.unpack(jar.read_bytes()), previous.unpack(src.read_bytes())
    original = previous.unpack((base / (builder.NAME + "1.0.5.jar")).read_bytes())
    index = json.loads(sources["source-manifest.json"])
    actual = {name for name in sources if name.startswith("src/") and name.endswith(".java")}
    portable.require(actual == {row["archivePath"] for row in index["sources"]} and len(actual) == 110, "Complete 110-source coverage")
    for row in index["sources"]:
        portable.require(previous.sha(sources[row["archivePath"]]) == row["sha256"], "Production source inventory mismatch")
    old_nested = json.loads(original["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    new_nested = json.loads(binary["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime, old_runtime = previous.unpack(binary[new_nested]), previous.unpack(original[old_nested])
    deltas = {name for name in binary.keys() & original.keys() if binary[name] != original[name]}
    portable.require(deltas == {builder.SERVICE, "META-INF/MANIFEST.MF", "META-INF/jarjar/metadata.json"}, "Only existing outer metadata changes")
    provider_classes = {builder.PROVIDER.replace(".", "/") + suffix for suffix in (".class", "$Processor.class")}
    portable.require(binary.keys() - original.keys() == provider_classes | {new_nested, "META-INF/NOTICE-ReForging-1.0.6.txt"}, "Only new provider and versioned archive/notice")
    portable.require(original.keys() - binary.keys() == {old_nested}, "Only renamed runtime entry removed")
    portable.require(set(runtime) == set(old_runtime), "All runtime entries retained")
    portable.require({name for name in runtime if runtime[name] != old_runtime[name]} == {"META-INF/neoforge.mods.toml"}, "Only runtime metadata changed")
    portable.require(runtime["META-INF/neoforge.mods.toml"] == old_runtime["META-INF/neoforge.mods.toml"].replace(
        b'versionRange="[1.1.24+26.1.2+neoforge]"', b'versionRange="[1.1.24,1.2)"'), "Only justified guarded SEMI range changed")
    for row in index["licenses"]:
        entries = binary if row["layer"] == "early" else runtime
        portable.require(previous.sha(entries[row["path"]]) == row["sha256"], "License inventory mismatch")
    failures = []
    for name, raw in sources.items():
        if name.endswith((".jar", ".class")) or re.search(r"(^|/)(saves|credentials|private|logs)/", name): failures.append(name)
        try: text = raw.decode()
        except UnicodeDecodeError: continue
        if re.search(r"/Users/[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Users[\\/]+[A-Za-z0-9_.-]+[\\/]", text): failures.append(name)
        if re.search(r'''(?i)(?:accessToken|refreshToken|authorization|password|api_key|apiKey)\s*[=:]\s*["'][^"']{15,}''', text): failures.append(name)
        if not name.endswith(("validate_companion105.py", "validate_companion106.py")) and re.search(r"BDcraft|PureBDcraft|MCPFabric|ReForging - Release QA", text): failures.append(name)
    portable.require(not failures, "Private source content: " + str(failures))
    return {"status": "PASS", "productionSources": 110, "entries": len(sources), "privateContent": [],
            "allExistingProductionClassesByteIdentical": True, "exactSingleRuntimeMetadataChange": True,
            "licensesAndSourceManifestVerified": True}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--mods", type=Path, required=True)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/mod-updates-20261101/companion-final4")
    parser.add_argument("--discovery-log", type=Path)
    args = parser.parse_args()
    candidate, base, mods = args.candidate.resolve(), args.base_dir.resolve(), args.mods.resolve()
    portable.require(candidate.is_relative_to(ROOT / ".local-build"), "Candidate-local evidence only")
    out = candidate / "validation"
    out.mkdir()
    source_check = integrity(candidate, base)
    # Dependency IDs are unchanged. The old reader inventories the actual current
    # original archives; native FML below parses and validates the new constraints.
    inventory = old_checks.current_versions(mods, base, args.discovery_log)
    portable.json_write(out / "current-original-metadata.json", inventory)
    tsv = out / "current-versions.tsv"
    tsv.write_text("".join(key + "\t" + value + "\n" for key, value in sorted(inventory["versions"].items())))
    paths = json.loads((candidate / "classpaths.json").read_text())
    jar = candidate / (builder.NAME + "1.0.6.jar")
    semi = next(mods.glob("semi-*.jar"))
    portable.require(portable.digest(semi) == "c7b77b94725ec69ed39343d4c83f2c5c880fcb7b8ff025654bf07a9b842586a2", "Reviewed original SEMI archive")
    jdk = portable.find_java_home(None) / "bin"
    classes = out / "classes"; classes.mkdir()
    cp = os.pathsep.join([str(jar), str(semi), *paths["early"], *paths["runtime"]])
    portable.java_run(jdk, out, "compile-tests", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp,
        "-d", classes, *sorted((SCOPE / "tests").glob("*.java"))])
    portable.java_run(jdk, out, "targeted", "java", ["-Xverify:all", "-ea", "-cp", str(classes) + os.pathsep + cp,
        "EmiProfilerTest", semi, out / "EmiScreenManager-transformed.class", out / "targeted.json"])
    native_cp = os.pathsep.join([str(classes), *paths["early"]])
    for side in ("CLIENT", "DEDICATED_SERVER"):
        portable.java_run(jdk, out, "discovery-" + side.lower(), "java", ["-Xverify:all", "-cp", native_cp,
            "NativeBundleDiscovery106", jar, out / ("sandbox-" + side), out / ("discovery-" + side + ".json"), side, tsv])
    for row in inventory["originals"]:
        portable.require(portable.digest(mods / row["fileName"]) == row["sha256"], "Original archive changed")
    check = {"status": "PASS_TARGETED_AND_NATIVE_BUNDLE_CHECKS", "sourceIntegrity": source_check,
        "targeted": json.loads((out / "targeted.json").read_text()),
        "client": json.loads((out / "discovery-CLIENT.json").read_text()),
        "server": json.loads((out / "discovery-DEDICATED_SERVER.json").read_text()),
        "unaffected105Checks": "Inherited by byte-identical existing classes; not needlessly repeated",
        "nativeGameAcceptance": "PENDING", "profilesModified": False, "thirdPartyArchivesModified": False}
    portable.json_write(out / "verification.json", check)
    print(json.dumps({"status": check["status"], "targetedChecks": check["targeted"]["checks"],
        "clientChecks": check["client"]["checks"], "serverChecks": check["server"]["checks"], "sourceIntegrity": source_check}, indent=2))


if __name__ == "__main__": main()
