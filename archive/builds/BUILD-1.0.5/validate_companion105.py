#!/usr/bin/env python3
"""Read-only upstream/candidate validation; writes only candidate-local evidence."""
from __future__ import annotations

import argparse
import io
import json
import os
from pathlib import Path
import re
import sys
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as builder


def source_integrity(candidate: Path) -> dict:
    report = json.loads((candidate / "build-report.json").read_text())
    binary_path = Path(report["binary"]["path"])
    sources_path = Path(report["sources"]["path"])
    portable.require(portable.digest(binary_path) == report["binary"]["sha256"], "Candidate binary changed")
    portable.require(portable.digest(sources_path) == report["sources"]["sha256"], "Candidate source archive changed")
    sources = builder.unpack(sources_path.read_bytes())
    index = json.loads(sources["source-manifest.json"])
    production = {row["archivePath"] for row in index["sources"]}
    actual = {name for name in sources if name.startswith("src/") and name.endswith(".java")}
    portable.require(production == actual and len(actual) == 109, "Complete 109-source production coverage")
    for row in index["sources"]:
        portable.require(builder.sha(sources[row["archivePath"]]) == row["sha256"], "Production source hash mismatch")
    paths = []
    secrets = []
    forbidden = []
    for name, raw in sources.items():
        if name.endswith((".jar", ".class")) or re.search(r"(^|/)(saves|credentials|private|logs)/", name):
            forbidden.append(name)
        try:
            text = raw.decode()
        except UnicodeDecodeError:
            continue
        if re.search(r"/Users/[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Users[\\/]+[A-Za-z0-9_.-]+[\\/]", text):
            paths.append(name)
        if re.search(r'''(?i)(?:accessToken|refreshToken|authorization|password|api_key|apiKey)\s*[=:]\s*["'][^"']{15,}''', text):
            secrets.append(name)
        if name != "BUILD-1.0.5/validate_companion105.py" and re.search(r"BDcraft|PureBDcraft|MCPFabric|ReForging - Release QA", text):
            forbidden.append(name)
    portable.require(not (paths or secrets or forbidden), f"Public source exclusion failure: {paths + secrets + forbidden}")
    binary = builder.unpack(binary_path.read_bytes())
    base = builder.unpack((ROOT / builder.BASE / portable.JAR_NAME).read_bytes())
    old_nested = json.loads(base["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    new_nested = json.loads(binary["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime, old_runtime = builder.unpack(binary[new_nested]), builder.unpack(base[old_nested])
    top_deltas = {name for name in binary.keys() & base.keys() if binary[name] != base[name]}
    expected_deltas = builder.EXPECTED_CLASSES | {"META-INF/MANIFEST.MF", "META-INF/jarjar/metadata.json"}
    portable.require(top_deltas <= expected_deltas and {"META-INF/MANIFEST.MF", "META-INF/jarjar/metadata.json"} <= top_deltas,
                     "Only reviewed provider classes and two bundle metadata entries may change")
    portable.require({name for name in runtime if runtime[name] != old_runtime[name]} == {"META-INF/neoforge.mods.toml"}, "Only runtime dependency metadata changes")
    portable.require(set(runtime) == set(old_runtime), "Runtime entries preserved")
    portable.require(binary.keys() - base.keys() == {new_nested, "META-INF/NOTICE-ReForging-1.0.5.txt"}, "Expected new bundle entries")
    portable.require(base.keys() - binary.keys() == {old_nested}, "Only old nested artifact name replaced")
    for row in index["licenses"]:
        entries = binary if row["layer"] == "early" else runtime
        portable.require(builder.sha(entries[row["path"]]) == row["sha256"], "License inventory mismatch")
    return {"status": "PASS", "productionSources": len(actual), "entries": len(sources),
            "sourceHashInventory": "complete", "licenseHashInventory": "complete",
            "privatePaths": paths, "credentialAssignments": secrets, "forbiddenContent": forbidden,
            "allOtherProductionClassesByteIdentical": True}


def current_versions(mods: Path, candidate: Path, discovery_log: Path | None) -> dict:
    outer = builder.unpack((candidate / builder.BINARY_NAME).read_bytes())
    nested = json.loads(outer["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime = builder.unpack(outer[nested])
    metadata = tomllib.loads(runtime["META-INF/neoforge.mods.toml"].decode())
    dependencies = [dep for rows in metadata["dependencies"].values() for dep in rows]
    portable.require(len(dependencies) == 54, "Expected 54 Companion dependency entries")
    needed = {dep["modId"] for dep in dependencies}
    versions = {"minecraft": "26.1.2", "neoforge": "26.1.2.124"}
    selected_depth = {}
    origins = {}
    files = []

    def scan(raw: bytes, origin: str, depth: int = 0) -> None:
        portable.require(depth < 8, "Nested mod depth exceeded")
        with zipfile.ZipFile(io.BytesIO(raw)) as archive:
            names = archive.namelist()
            manifest = {}
            if "META-INF/MANIFEST.MF" in names:
                text = re.sub(r"\r?\n ", "", archive.read("META-INF/MANIFEST.MF").decode("utf-8", "replace"))
                manifest = dict(line.split(": ", 1) for line in text.splitlines() if ": " in line)
            if "META-INF/neoforge.mods.toml" in names:
                data = tomllib.loads(archive.read("META-INF/neoforge.mods.toml").decode("utf-8-sig"))
                for mod in data.get("mods", []):
                    mod_id = mod["modId"]
                    if mod_id not in needed:
                        continue
                    version = mod.get("version", "1").replace("${file.jarVersion}", manifest.get("Implementation-Version", "UNRESOLVED"))
                    portable.require("$" not in version and version != "UNRESOLVED", "Unresolved dependency version")
                    if mod_id in selected_depth and versions[mod_id] != version:
                        portable.require(depth != selected_depth[mod_id], "Ambiguous equal-depth dependency version")
                    if mod_id not in selected_depth or depth < selected_depth[mod_id]:
                        versions[mod_id], selected_depth[mod_id] = version, depth
                    origins.setdefault(mod_id, []).append({"origin": origin, "version": version, "depth": depth, "sha256": builder.sha(raw)})
            if "META-INF/jarjar/metadata.json" in names:
                for jar in json.loads(archive.read("META-INF/jarjar/metadata.json")).get("jars", []):
                    if jar["path"] in names:
                        scan(archive.read(jar["path"]), origin + "!/" + jar["path"], depth + 1)

    for path in sorted(mods.glob("*.jar")):
        if path.name.startswith("reforging-compatibility-"):
            continue
        raw = path.read_bytes()
        files.append({"fileName": path.name, "sha256": builder.sha(raw), "size": len(raw)})
        scan(raw, path.name)
    portable.require(needed <= versions.keys(), "Missing current Companion dependency metadata")
    adaptations = []
    if discovery_log:
        text = discovery_log.read_text(errors="replace")
        native = {m[2]: m[1] for m in re.finditer(r"^\s+.+ ([^\s]+) \(([a-z0-9_]+)\)\s*$", text, re.M)}
        portable.require(needed <= native.keys(), "Native startup log lacks Companion dependencies")
        for mod_id in needed:
            if native[mod_id] != versions[mod_id]:
                portable.require(mod_id == "fruitfulfun" and versions[mod_id] == "26.1.1+neoforge" and native[mod_id] == "1"
                                 and "Ignoring invalid version for mod fruitfulfun" in text, "Native metadata differs from current original archives")
                adaptations.append({"modId": mod_id, "from": versions[mod_id], "to": native[mod_id], "evidence": "supplied native startup log"})
                versions[mod_id] = native[mod_id]
        evidence = {"mode": "CURRENT_NATIVE_LOG_CROSSCHECK", "sha256": portable.digest(discovery_log)}
    else:
        # FruitfulFun has an invalid Fabric version. Reuse only the observed
        # fallback for the exact unchanged archive, never all old log versions.
        historical = ROOT / ".local-build/release-20261031/companion-candidate2/fml-discovery/current-original-metadata.json"
        data = json.loads(historical.read_text())
        current = next(row for row in origins["fruitfulfun"] if row["depth"] == 0)
        prior = next(row for row in data["origins"]["fruitfulfun"] if row["depth"] == 0)
        portable.require(current["sha256"] == prior["archiveSha256"] and versions["fruitfulfun"] == "26.1.1+neoforge", "Historical fallback archive changed")
        portable.require(data["requiredVersions"]["fruitfulfun"] == "1", "Historical native fallback unavailable")
        versions["fruitfulfun"] = "1"
        adaptations.append({"modId": "fruitfulfun", "to": "1", "archiveSha256": current["sha256"], "evidence": "unchanged archive and prior native FML discovery"})
        evidence = {"mode": "CURRENT_ARCHIVES_WITH_HASH_BOUND_HISTORICAL_FRUITFULFUN_FALLBACK", "currentStartupCrosscheck": "PENDING"}
    return {"versions": versions, "originals": files, "origins": origins, "adaptations": adaptations, "nativeEvidence": evidence}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--mods", type=Path, required=True)
    parser.add_argument("--before-mods", type=Path, required=True)
    parser.add_argument("--legacy-jei113", type=Path, required=True)
    parser.add_argument("--discovery-log", type=Path)
    parser.add_argument("--evidence-name", default="validation")
    parser.add_argument("--java-home")
    args = parser.parse_args()
    args.mods = args.mods.resolve()
    args.before_mods = args.before_mods.resolve()
    candidate = args.candidate.resolve()
    portable.require(candidate.is_relative_to(ROOT / ".local-build"), "Candidate must be under .local-build")
    portable.require(re.fullmatch(r"[a-z0-9-]+", args.evidence_name) is not None, "Use a simple evidence directory name")
    out = candidate / args.evidence_name
    portable.require(not out.exists(), "Evidence directory must be fresh")
    out.mkdir()
    integrity = source_integrity(candidate)
    inventory = current_versions(args.mods.resolve(), candidate, args.discovery_log.resolve() if args.discovery_log else None)
    portable.json_write(out / "current-original-metadata.json", inventory)
    tsv = out / "current-versions.tsv"
    tsv.write_text("".join(k + "\t" + v + "\n" for k, v in sorted(inventory["versions"].items())))
    paths = json.loads((candidate / "classpaths.json").read_text())
    jar = candidate / builder.BINARY_NAME
    jdk = portable.find_java_home(args.java_home) / "bin"
    classes = out / "classes"
    classes.mkdir()
    tests = sorted((ROOT / builder.SCOPE / "tests").glob("*.java"))
    portable.require(len(tests) == 5, "Expected three harnesses and two isolated Mixin service fixtures")
    mixin_extras = list((args.mods.parent / ".cache/jij").rglob("mixinextras-neoforge-0.5.5.jar"))
    portable.require(len(mixin_extras) == 1, "Expected current native MixinExtras 0.5.5 dependency")
    mixin_extras_hash = portable.digest(mixin_extras[0])
    cp = os.pathsep.join([str(jar), str(mixin_extras[0]), *paths["early"]])
    portable.java_run(jdk, out, "compile", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp, "-d", classes, *tests])
    test_cp = os.pathsep.join([str(classes), cp])
    portable.java_run(jdk, out, "targeted", "java", ["-Xverify:all", "-ea", "-cp", test_cp, "UpdatedOriginalsTest",
        next(args.before_mods.glob("embersquesting*.jar")), next(args.mods.glob("embersquesting*.jar")),
        next(args.before_mods.glob("jei-*.jar")), next(args.mods.glob("jei-*.jar")), out / "targeted.json", jar])
    services = classes / "META-INF/services"
    services.mkdir(parents=True)
    (services / "org.spongepowered.asm.service.IMixinService").write_text("NativeMixinService\n")
    (services / "org.spongepowered.asm.service.IGlobalPropertyService").write_text("NativeProperties\n")
    current_jei = next(args.mods.glob("jei-*.jar"))
    legacy_jei = next(args.before_mods.glob("jei-*.jar"))
    legacy113 = args.legacy_jei113.resolve()
    portable.require(portable.digest(legacy113) == "219436a114d4d5041516f3b2da26083a05d6a407ca81a2f59332e3a1e9e2f2ba", "JEI 113 reference archive changed")
    fruitful = next(args.mods.glob("FruitfulFun-*.jar"))
    mixin_checks = {}
    # The selected original JEI archive precedes historical compile libraries.
    runtime = [p for p in paths["runtime"] if "jei-26.1.2-neoforge-" not in Path(p).name]
    for mode, target_jei in (("raw115", current_jei), ("patched115", current_jei), ("legacy113", legacy113), ("legacy114", legacy_jei)):
        resources = out / mode
        resources.mkdir()
        mixin_cp = os.pathsep.join([str(resources), str(classes), str(target_jei), str(fruitful), str(jar), str(mixin_extras[0]), *paths["early"], *runtime])
        portable.java_run(jdk, out, mode, "java", ["-Xverify:all", "-ea", "-Dmixin.service=NativeMixinService", "-Dmixin.env.disableRefMap=true",
            "-cp", mixin_cp, "FruitfulTransferTest", mode, fruitful, target_jei, resources, out / (mode + ".json"), jar])
        mixin_checks[mode] = json.loads((out / (mode + ".json")).read_text())
    native_cp = os.pathsep.join([str(classes), *paths["early"]])
    for side in ("CLIENT", "DEDICATED_SERVER"):
        portable.java_run(jdk, out, "discovery-" + side.lower(), "java", ["-Xverify:all", "-cp", native_cp,
            "NativeBundleDiscoveryR5", jar, out / ("sandbox-" + side), out / ("discovery-" + side + ".json"), side, tsv])
    for row in inventory["originals"]:
        portable.require(portable.digest(args.mods / row["fileName"]) == row["sha256"], "Original mod changed during validation")
    portable.require(portable.digest(mixin_extras[0]) == mixin_extras_hash, "Original MixinExtras archive changed during validation")
    result = {"status": "PASS_TARGETED_AND_NATIVE_FML_DISCOVERY", "binarySha256": portable.digest(jar),
              "sourcesSha256": portable.digest(candidate / builder.SOURCES_NAME), "sourceIntegrity": integrity,
              "targeted": json.loads((out / "targeted.json").read_text()),
              "fruitfulJeiMixinExtras": mixin_checks,
              "mixinExtrasSha256": mixin_extras_hash,
              "nativeClient": json.loads((out / "discovery-CLIENT.json").read_text()),
              "nativeServer": json.loads((out / "discovery-DEDICATED_SERVER.json").read_text()),
              "versionEvidence": inventory["nativeEvidence"], "profilesModified": False,
              "limits": "Isolated real FML discovery and dependency parsing, not a full modpack boot; gameplay acceptance remains separate."}
    portable.json_write(out / "verification.json", result)
    print(json.dumps({"status": result["status"], "targetedChecks": result["targeted"]["checks"],
                      "clientChecks": result["nativeClient"]["checks"], "serverChecks": result["nativeServer"]["checks"],
                      "fruitfulJeiMixinExtras": mixin_checks,
                      "sources": integrity, "versionEvidence": inventory["nativeEvidence"]}, indent=2))


if __name__ == "__main__":
    main()
