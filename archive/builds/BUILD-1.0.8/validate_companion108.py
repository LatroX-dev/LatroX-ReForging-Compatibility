#!/usr/bin/env python3
"""Validate the assembled candidate with current native archives; never install or launch."""
from __future__ import annotations
import argparse
import json
import os
from pathlib import Path
import re
import tomllib

import build_companion108 as builder
ROOT, SCOPE, portable, archives = builder.ROOT, builder.SCOPE, builder.portable, builder.archive_tools


def inventory(mods: Path, runtime: dict) -> dict:
    metadata = tomllib.loads(runtime["META-INF/neoforge.mods.toml"].decode())
    deps = [d for rows in metadata["dependencies"].values() for d in rows]
    needed = {d["modId"] for d in deps}
    versions = {"minecraft": "26.1.2", "neoforge": "26.1.2.124"}
    depths, originals, origins = {}, [], {}
    def scan(raw: bytes, origin: str, depth: int = 0) -> None:
        portable.require(depth < 8, "Nested dependency depth exceeded")
        entries = archives.unpack(raw)
        text = re.sub(r"\r?\n ", "", entries.get("META-INF/MANIFEST.MF", b"").decode("utf-8", "replace"))
        manifest = dict(line.split(": ", 1) for line in text.splitlines() if ": " in line)
        if "META-INF/neoforge.mods.toml" in entries:
            data = tomllib.loads(entries["META-INF/neoforge.mods.toml"].decode("utf-8-sig"))
            for mod in data.get("mods", []):
                mid = mod["modId"]
                if mid not in needed: continue
                version = mod.get("version", "1").replace("${file.jarVersion}", manifest.get("Implementation-Version", "UNRESOLVED"))
                portable.require("$" not in version and version != "UNRESOLVED", "Unresolved current dependency version")
                if mid in depths and versions[mid] != version: portable.require(depth != depths[mid], "Ambiguous equal-depth dependency version")
                if mid not in depths or depth < depths[mid]: versions[mid], depths[mid] = version, depth
                origins.setdefault(mid, []).append({"origin": origin, "version": version, "depth": depth, "sha256": archives.sha(raw)})
        if "META-INF/jarjar/metadata.json" in entries:
            for child in json.loads(entries["META-INF/jarjar/metadata.json"]).get("jars", []):
                scan(entries[child["path"]], origin + "!/" + child["path"], depth + 1)
    for path in sorted(mods.glob("*.jar")):
        if path.name.startswith("reforging-compatibility-"): continue
        raw = path.read_bytes(); originals.append({"fileName": path.name, "sha256": archives.sha(raw)}); scan(raw, path.name)
    portable.require(needed <= versions.keys(), "Missing actual dependency metadata: " + str(needed - versions.keys()))
    if "fruitfulfun" in needed:
        fruitful = next(row for row in origins["fruitfulfun"] if row["depth"] == 0)
        portable.require(fruitful["sha256"] == "eb9af8596dff1bf82d7b46c933a76b152e8ad456e613788833191bbefb7c3c0c" and versions["fruitfulfun"] == "26.1.1+neoforge", "Review changed FruitfulFun version parsing")
        versions["fruitfulfun"] = "1"  # Exact archive's previously verified native FML fallback.
    return {"versions": versions, "originals": originals, "origins": origins, "dependencyCount": len(deps)}


def integrity(candidate: Path, base: Path) -> tuple[dict, dict, dict]:
    report = json.loads((candidate / "build-report.json").read_text())
    jar, src = (Path(report[k]["path"]) for k in ("binary", "sources"))
    for key, path in (("binary", jar), ("sources", src)):
        portable.require(portable.digest(path) == report[key]["sha256"], "Candidate hash changed")
    binary, sources = archives.unpack(jar.read_bytes()), archives.unpack(src.read_bytes())
    original = archives.unpack((base / (builder.NAME + "1.0.7.jar")).read_bytes())
    original_sources = archives.unpack((base / (builder.NAME + "1.0.7-sources.zip")).read_bytes())
    index, previous = (json.loads(x["source-manifest.json"]) for x in (sources, original_sources))
    actual = {name for name in sources if name.startswith("src/") and name.endswith(".java")}
    portable.require(actual == {r["archivePath"] for r in index["sources"]} and len(actual) == index["sourceCount"], "Complete indexed production sources")
    added = {p.relative_to(SCOPE).as_posix() for p in (SCOPE / "src").rglob("*.java")}
    portable.require(actual - {r["archivePath"] for r in previous["sources"]} == added, "Only reviewed new production sources")
    for row in index["sources"]: portable.require(archives.sha(sources[row["archivePath"]]) == row["sha256"], "Production source hash mismatch")
    for name, raw in original_sources.items():
        if name.startswith("src/") and name.endswith(".java"): portable.require(sources[name] == raw, "Previously accepted production source changed")
    for path in [SCOPE / "validate_companion108.py", *(SCOPE / "tests").glob("*.java")]:
        portable.require(sources["BUILD-1.0.8/" + path.relative_to(SCOPE).as_posix()] == path.read_bytes(), "Current test/validator missing from source archive")
    old_nested = json.loads(original["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    new_nested = json.loads(binary["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime = archives.unpack(binary[new_nested])
    deltas = {n for n in binary.keys() & original.keys() if binary[n] != original[n]}
    portable.require(deltas == {builder.SERVICE, "META-INF/MANIFEST.MF", "META-INF/jarjar/metadata.json"}, "Only existing outer metadata changes")
    classes = {provider.replace(".", "/") + suffix for provider in builder.PROVIDERS for suffix in (".class", "$Processor.class")} | {builder.TEMPLATE}
    portable.require(binary.keys() - original.keys() == classes | {new_nested, "META-INF/NOTICE-ReForging-1.0.8.txt"}, "Only reviewed new classes/resources added")
    old_runtime = archives.unpack(original[old_nested])
    runtime_metadata = "META-INF/neoforge.mods.toml"
    portable.require(original.keys() - binary.keys() == {old_nested} and runtime.keys() == old_runtime.keys(), "Only runtime entry version changes")
    portable.require(all(runtime[n] == raw for n, raw in old_runtime.items() if n != runtime_metadata), "Every previous runtime class/resource preserved")
    portable.require(runtime[runtime_metadata] == old_runtime[runtime_metadata].replace(b'[26.1.2-8.0.7]', b'[26.1.2-8.0.7,26.1.2-8.1)')
                     and sources["src/runtime/resources/" + runtime_metadata] == runtime[runtime_metadata], "Only reviewed KubeJS dependency range changes")
    for row in index["licenses"]:
        entries = binary if row["layer"] == "early" else runtime
        portable.require(archives.sha(entries[row["path"]]) == row["sha256"] and sources["src/" + row["layer"] + "/resources/" + row["path"]] == entries[row["path"]], "Complete matching license inventory")
    failures = []
    for name, raw in sources.items():
        if name.endswith((".jar", ".class")) or re.search(r"(^|/)(saves|credentials|private|logs)/", name): failures.append(name)
        try: text = raw.decode()
        except UnicodeDecodeError: continue
        if re.search(r"/Users/[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Users[\\/]+[A-Za-z0-9_.-]+[\\/]", text): failures.append(name)
        if re.search(r'''(?i)(?:accessToken|refreshToken|authorization|password|api_key|apiKey)\s*[=:]\s*["'][^"']{15,}''', text): failures.append(name)
        if not Path(name).name.startswith("validate_companion") and re.search(r"BDcraft|PureBDcraft|MCPFabric|ReForging - Release QA", text): failures.append(name)
    portable.require(not failures, "Private source content: " + str(failures))
    return {"status": "PASS", "productionSources": len(actual), "allExistingProductionClassesByteIdentical": True,
            "runtimeOnlyChange": "KubeJS dependency metadata; all runtime classes unchanged", "licensesVerified": len(index["licenses"]), "publicTestsIncluded": True, "privateContent": []}, binary, runtime


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, required=True); parser.add_argument("--mods", type=Path, required=True)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/release-0.3.1/companion107-candidate3")
    args = parser.parse_args(); candidate, mods = args.candidate.resolve(), args.mods.resolve()
    portable.require(candidate.is_relative_to(ROOT / ".local-build"), "Candidate-local evidence only")
    out = candidate / "validation"; out.mkdir()
    source_check, binary, runtime = integrity(candidate, args.base_dir.resolve())
    current = inventory(mods, runtime); portable.json_write(out / "current-original-metadata.json", current)
    versions = out / "current-versions.tsv"; versions.write_text("".join(k + "\t" + v + "\n" for k, v in sorted(current["versions"].items())))
    metadata = tomllib.loads(runtime["META-INF/neoforge.mods.toml"].decode())
    expected = {"providers": binary[builder.SERVICE].decode().splitlines(), "runtimeModIds": [m["modId"] for m in metadata["mods"]],
                "mixinConfigCount": len(metadata.get("mixins", [])), "dependencyCount": current["dependencyCount"],
                "heatTargets": [n.removesuffix(".class") for filename in (builder.CORE_NAME, builder.GENERATORS_NAME) for n in builder.REVIEWED_CLASSES[filename]],
                "workbenchTarget": next(iter(builder.REVIEWED_CLASSES[builder.FURNITURE_NAME])).removesuffix(".class")}
    portable.json_write(out / "expected-discovery.json", expected)
    paths = json.loads((candidate / "classpaths.json").read_text()); jdk = portable.find_java_home(None) / "bin"
    jar = candidate / (builder.NAME + "1.0.8.jar"); classes = out / "classes"; classes.mkdir()
    early_cp = os.pathsep.join([str(jar), *paths["early"]])
    full_cp = os.pathsep.join([str(jar), str(mods / builder.CORE_NAME), str(mods / builder.GENERATORS_NAME), str(mods / builder.FURNITURE_NAME), *paths["early"], *paths["runtime"]])
    portable.java_run(jdk, out, "compile-tests", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", full_cp, "-d", classes, *sorted((SCOPE / "tests").glob("*.java"))])
    test_cp = str(classes) + os.pathsep + full_cp
    def run(name: str, main: str, arguments: list, cp: str = test_cp) -> None:
        portable.java_run(jdk, out, name, "java", ["-Xverify:all", "-ea", "-cp", cp, main, *arguments])
    run("service-bootstrap", "HeatEnergyTest", ["--prepare-service-bootstrap", mods / builder.CORE_NAME, out / "bootstrap-classes"])
    run("heat", "HeatEnergyTest", [mods / builder.CORE_NAME, mods / builder.GENERATORS_NAME, out], str(out / "bootstrap-classes") + os.pathsep + test_cp)
    run("workbench", "WorkbenchShiftTest", [mods / builder.FURNITURE_NAME, out / "workbench.json"])
    kube = mods / "kubejs-neoforge-26.1.2-8.0.8.jar"
    run("itemstack", "ItemStackSelfTest", [kube, out / "ItemStackMixin-transformed.class", out / "itemstack.json"])
    run("ember", "EmberCompatibilityTest", [mods / "embersquesting-neoforge-26.1-1.3.1.jar", jar, out / "ember.json"])
    run("resources", "UpdatedResourcesTest", [kube, mods / "nautec-26.1.2-NeoForge-2.0.22.jar", out / "resources.json"])
    for side in ("CLIENT", "DEDICATED_SERVER"):
        run("discovery-" + side.lower(), "NativeBundleDiscovery108", [jar, out / ("sandbox-" + side), out / ("discovery-" + side + ".json"), side, versions, out / "expected-discovery.json"], os.pathsep.join([str(classes), *paths["early"]]))
    for row in current["originals"]: portable.require(portable.digest(mods / row["fileName"]) == row["sha256"], "Original archive changed during validation")
    result = {"status": "PASS_TARGETED_AND_NATIVE_DISCOVERY", "sourceIntegrity": source_check,
              "checks": {key: json.loads((out / name).read_text()) for key, name in [("heat", "heat-verification.json"), ("workbench", "workbench.json"), ("itemstack", "itemstack.json"), ("ember", "ember.json"), ("resources", "resources.json"), ("client", "discovery-CLIENT.json"), ("server", "discovery-DEDICATED_SERVER.json")]},
              "nativeGameplay": "PENDING", "profilesModified": False, "originalArchivesModified": False}
    portable.json_write(out / "verification.json", result)
    print(json.dumps({"status": result["status"], "checks": {k: v["checks"] for k, v in result["checks"].items()}, "sourceIntegrity": source_check}, indent=2))


if __name__ == "__main__": main()
