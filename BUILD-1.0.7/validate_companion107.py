#!/usr/bin/env python3
"""Validate the changed 1.0.7 scope and assembled loader bundle without a game."""
from __future__ import annotations
import argparse
import io
import json
import os
from pathlib import Path
import re
import tomllib
import zipfile

import build_companion107 as builder
ROOT, SCOPE, portable, archives = builder.ROOT, builder.SCOPE, builder.portable, builder.archive_tools


def integrity(candidate: Path, base: Path) -> dict:
    report = json.loads((candidate / "build-report.json").read_text())
    jar, src = (Path(report[k]["path"]) for k in ("binary", "sources"))
    for key, path in (("binary", jar), ("sources", src)):
        portable.require(portable.digest(path) == report[key]["sha256"], "Candidate hash changed")
    binary, sources = archives.unpack(jar.read_bytes()), archives.unpack(src.read_bytes())
    original = archives.unpack((base / (builder.NAME + "1.0.6.jar")).read_bytes())
    original_sources = archives.unpack((base / (builder.NAME + "1.0.6-sources.zip")).read_bytes())
    index = json.loads(sources["source-manifest.json"])
    actual = {name for name in sources if name.startswith("src/") and name.endswith(".java")}
    portable.require(actual == {row["archivePath"] for row in index["sources"]} and len(actual) == 112, "Complete 112-source coverage")
    for row in index["sources"]:
        portable.require(archives.sha(sources[row["archivePath"]]) == row["sha256"], "Production source inventory mismatch")
    for name, raw in original_sources.items():
        if name.startswith("src/") and name.endswith(".java"):
            portable.require(sources[name] == raw, "Previously accepted production source changed")
    for path in (SCOPE / "tests").glob("*.java"):
        portable.require(sources["BUILD-1.0.7/tests/" + path.name] == path.read_bytes(), "New tests missing from public sources")
    portable.require(sources["BUILD-1.0.7/validate_companion107.py"] == Path(__file__).read_bytes(), "New validator missing from public sources")
    old_nested = json.loads(original["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    new_nested = json.loads(binary["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime = archives.unpack(binary[new_nested])
    deltas = {name for name in binary.keys() & original.keys() if binary[name] != original[name]}
    portable.require(deltas == {builder.SERVICE, "META-INF/MANIFEST.MF", "META-INF/jarjar/metadata.json"}, "Only existing outer metadata changes")
    provider_classes = {provider.replace(".", "/") + suffix for provider in builder.PROVIDERS for suffix in (".class", "$Processor.class")}
    portable.require(binary.keys() - original.keys() == provider_classes | {new_nested, "META-INF/NOTICE-ReForging-1.0.7.txt"}, "Only new provider, versioned archive and notice")
    portable.require(original.keys() - binary.keys() == {old_nested}, "Only renamed runtime entry removed")
    portable.require(binary[new_nested] == original[old_nested], "Entire runtime archive stays byte-identical")
    for row in index["licenses"]:
        entries = binary if row["layer"] == "early" else runtime
        portable.require(archives.sha(entries[row["path"]]) == row["sha256"], "License inventory mismatch")
        portable.require(sources["src/" + row["layer"] + "/resources/" + row["path"]] == entries[row["path"]], "License absent from public sources")
    portable.require(any(b"Permission is hereby granted, free of charge" in raw for name, raw in binary.items() if "MIT" in name), "Own MIT license text retained")
    # Every binary top-level production class must have a named Java source. Inner
    # and anonymous classes are covered by the enclosing production source.
    source_classes = set()
    for name in actual:
        text = sources[name].decode()
        package = re.search(r"(?m)^package\s+([\w.]+)\s*;", text)
        source_classes.add((package[1].replace(".", "/") + "/" if package else "") + Path(name).stem)
    missing = []
    for layer, entries in (("early", binary), ("runtime", runtime)):
        for name in entries:
            if name.endswith(".class") and name != "module-info.class":
                top = name[:-6].split("$", 1)[0]
                # The inherited currency font is an ASM template resource, whose
                # internal class name intentionally has no resource-path package.
                if name == "reforging/templates/CurrencyFontTemplate.class":
                    portable.require(binary[name] == original[name] and "CurrencyFontTemplate" in source_classes,
                                     "Inherited unqualified currency template source retained")
                    continue
                if top not in source_classes: missing.append(layer + ":" + name)
    portable.require(not missing, "Compiled production classes lack source: " + str(missing))
    failures = []
    for name, raw in sources.items():
        if name.endswith((".jar", ".class")) or re.search(r"(^|/)(saves|credentials|private|logs)/", name): failures.append(name)
        try: text = raw.decode()
        except UnicodeDecodeError: continue
        if re.search(r"/Users/[A-Za-z0-9_.-]+/|[A-Z]:[\\/]+Users[\\/]+[A-Za-z0-9_.-]+[\\/]", text): failures.append(name)
        if re.search(r'''(?i)(?:accessToken|refreshToken|authorization|password|api_key|apiKey)\s*[=:]\s*["'][^"']{15,}''', text): failures.append(name)
        if not Path(name).name.startswith("validate_companion") and re.search(r"BDcraft|PureBDcraft|MCPFabric|ReForging - Release QA", text): failures.append(name)
    portable.require(not failures, "Private source content: " + str(failures))
    return {"status": "PASS", "productionSources": 112, "entries": len(sources), "privateContent": [],
            "allExistingProductionClassesByteIdentical": True, "entireRuntimeArchiveByteIdentical": True,
            "licensesVerified": len(index["licenses"]), "compiledClassesWithoutSource": [], "newTestAndValidatorSourcesIncluded": True}


def current_versions(mods: Path, jar: Path) -> dict:
    outer = archives.unpack(jar.read_bytes())
    nested = json.loads(outer["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime = archives.unpack(outer[nested])
    metadata = tomllib.loads(runtime["META-INF/neoforge.mods.toml"].decode())
    dependencies = [dep for rows in metadata["dependencies"].values() for dep in rows]
    portable.require(len(dependencies) == 54, "Expected unchanged 54 dependencies")
    needed = {dep["modId"] for dep in dependencies}
    versions = {"minecraft": "26.1.2", "neoforge": "26.1.2.124"}
    depths, originals, origins = {}, [], {}
    def scan(raw: bytes, origin: str, depth: int = 0) -> None:
        portable.require(depth < 8, "Nested mod depth exceeded")
        entries = archives.unpack(raw)
        manifest_text = re.sub(r"\r?\n ", "", entries.get("META-INF/MANIFEST.MF", b"").decode("utf-8", "replace"))
        manifest = dict(line.split(": ", 1) for line in manifest_text.splitlines() if ": " in line)
        if "META-INF/neoforge.mods.toml" in entries:
            data = tomllib.loads(entries["META-INF/neoforge.mods.toml"].decode("utf-8-sig"))
            for mod in data.get("mods", []):
                mid = mod["modId"]
                if mid not in needed: continue
                version = mod.get("version", "1").replace("${file.jarVersion}", manifest.get("Implementation-Version", "UNRESOLVED"))
                portable.require("$" not in version and version != "UNRESOLVED", "Unresolved dependency version")
                if mid in depths and versions[mid] != version: portable.require(depth != depths[mid], "Ambiguous equal-depth dependency version")
                if mid not in depths or depth < depths[mid]: versions[mid], depths[mid] = version, depth
                origins.setdefault(mid, []).append({"origin": origin, "version": version, "depth": depth, "sha256": archives.sha(raw)})
        if "META-INF/jarjar/metadata.json" in entries:
            for child in json.loads(entries["META-INF/jarjar/metadata.json"]).get("jars", []):
                scan(entries[child["path"]], origin + "!/" + child["path"], depth + 1)
    for path in sorted(mods.glob("*.jar")):
        if path.name.startswith("reforging-compatibility-"): continue
        raw = path.read_bytes(); originals.append({"fileName": path.name, "sha256": archives.sha(raw)})
        scan(raw, path.name)
    portable.require(needed <= versions.keys(), "Missing actual dependency metadata")
    fruitful = next(row for row in origins["fruitfulfun"] if row["depth"] == 0)
    portable.require(fruitful["sha256"] == "eb9af8596dff1bf82d7b46c933a76b152e8ad456e613788833191bbefb7c3c0c" and versions["fruitfulfun"] == "26.1.1+neoforge", "Previously accepted native FruitfulFun fallback applies only to identical archive")
    versions["fruitfulfun"] = "1"
    return {"versions": versions, "originals": originals, "origins": origins,
            "fruitfulFunVersionEvidence": "Exact unchanged 0.3.0 accepted archive; native FML invalid-version fallback 1. Fresh game startup remains separate."}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path, required=True)
    parser.add_argument("--mods", type=Path, required=True)
    parser.add_argument("--base-dir", type=Path, default=ROOT / ".local-build/mod-updates-20261101/companion-106-candidate1")
    args = parser.parse_args()
    candidate, base, mods = args.candidate.resolve(), args.base_dir.resolve(), args.mods.resolve()
    portable.require(candidate.is_relative_to(ROOT / ".local-build"), "Candidate-local evidence only")
    out = candidate / "validation"; out.mkdir()
    source_check = integrity(candidate, base)
    jar = candidate / (builder.NAME + "1.0.7.jar")
    inventory = current_versions(mods, jar)
    portable.json_write(out / "current-original-metadata.json", inventory)
    tsv = out / "current-versions.tsv"
    tsv.write_text("".join(key + "\t" + value + "\n" for key, value in sorted(inventory["versions"].items())))
    paths = json.loads((candidate / "classpaths.json").read_text())
    ru = next(mods.glob("regions-unexplored-*.jar"))
    portable.require(portable.digest(ru) == "a4be3aa0c3e0474b943860cd0c51fa0469c5ea1f717fe12cebd5e054f001758c", "Reviewed original RU archive")
    minecraft = next(Path(p) for p in paths["runtime"] if "minecraft-client-patched-" in Path(p).name)
    neoforge = next(Path(p) for p in paths["runtime"] if "neoforge-26.1.2.124-universal" in Path(p).name)
    jdk = portable.find_java_home(None) / "bin"
    classes = out / "classes"; classes.mkdir()
    cp = os.pathsep.join([str(jar), *paths["early"]])
    portable.java_run(jdk, out, "compile-tests", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp,
        "-d", classes, *sorted((SCOPE / "tests").glob("*.java"))])
    native_cp = os.pathsep.join([str(classes), cp])
    portable.java_run(jdk, out, "targeted", "java", ["-Xverify:all", "-ea", "-cp", native_cp,
        "FarmlandProtectionTest", ru, minecraft, neoforge, out / "RUFarmlandBlock-transformed.class", out / "targeted.json"])
    kubejs = mods / "kubejs-neoforge-26.1.2-8.0.7.jar"
    portable.java_run(jdk, out, "itemstack-self", "java", ["-Xverify:all", "-ea", "-cp", native_cp,
        "ItemStackSelfTest", kubejs, out / "ItemStackMixin-transformed.class", out / "itemstack-self.json"])
    for side in ("CLIENT", "DEDICATED_SERVER"):
        portable.java_run(jdk, out, "discovery-" + side.lower(), "java", ["-Xverify:all", "-cp", os.pathsep.join([str(classes), *paths["early"]]),
            "NativeBundleDiscovery107", jar, out / ("sandbox-" + side), out / ("discovery-" + side + ".json"), side, tsv])
    for row in inventory["originals"]:
        portable.require(portable.digest(mods / row["fileName"]) == row["sha256"], "Original archive changed")
    check = {"status": "PASS_TARGETED_AND_NATIVE_BUNDLE_CHECKS", "sourceIntegrity": source_check,
        "targeted": json.loads((out / "targeted.json").read_text()),
        "itemStackSelf": json.loads((out / "itemstack-self.json").read_text()),
        "client": json.loads((out / "discovery-CLIENT.json").read_text()),
        "server": json.loads((out / "discovery-DEDICATED_SERVER.json").read_text()),
        "unaffected106Checks": "Inherited by byte-identical existing classes and runtime; not repeated",
        "nativeGameplayAcceptance": "PENDING", "profilesModified": False, "thirdPartyArchivesModified": False}
    portable.json_write(out / "verification.json", check)
    print(json.dumps({"status": check["status"], "targetedChecks": check["targeted"]["checks"],
        "itemStackChecks": check["itemStackSelf"]["checks"], "clientChecks": check["client"]["checks"], "serverChecks": check["server"]["checks"], "sourceIntegrity": source_check}, indent=2))


if __name__ == "__main__": main()
