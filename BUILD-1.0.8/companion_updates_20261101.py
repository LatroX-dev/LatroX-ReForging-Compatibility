#!/usr/bin/env python3
"""Build the separate, untested Companion 1.0.5 development overlay."""
from __future__ import annotations

import argparse
import io
import json
import os
import re
from pathlib import Path
import sys
import zipfile

import companion as portable

ROOT = Path(__file__).resolve().parents[2]
SCOPE = Path("installation/mod-updates-20261101/companion")
BASE = Path("private/release-20261031/published-downloads")
BASE_BINARY = "ad72c670a55d5d4884e34a82725cc43a7a649fdbd3091fd4b110f4e09c0c19f9"
BASE_SOURCES = "0399d79e228f3a395873e26b7db80930978c42713ba3a5a05a754a99a37a5289"
VERSION = "1.0.5"
BINARY_NAME = f"reforging-compatibility-26.1.2-{VERSION}.jar"
SOURCES_NAME = f"reforging-compatibility-26.1.2-{VERSION}-sources.zip"
EXPECTED_CLASSES = {
    "net/latrox/reforging/currency/CurrencyVisualProvider.class",
    "net/latrox/reforging/currency/CurrencyVisualProvider$Processor.class",
    "net/latrox/reforging/viewertransform/ViewerCompatProvider.class",
    "net/latrox/reforging/viewertransform/ViewerCompatProvider$Processor.class",
    "net/latrox/reforging/fruitfulearly/FruitfulProvider.class",
    "net/latrox/reforging/fruitfulearly/FruitfulProvider$Processor.class",
}


def unpack(data: bytes) -> dict[str, bytes]:
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        return {name: archive.read(name) for name in archive.namelist() if not name.endswith("/")}


def sha(data: bytes) -> str:
    import hashlib
    return hashlib.sha256(data).hexdigest()


def public_build_history(sources: dict[str, bytes]) -> dict[str, dict[str, str]]:
    """Replace legacy workstation roots in archival recipes/evidence with example roots.

    Production sources and immutable input archives are never changed. The public
    source ZIP retains every recipe and test, without the original developer's
    computer-specific launcher paths.
    """
    changed = {}
    for name, raw in list(sources.items()):
        if not name.startswith("BUILD-"):
            continue
        try:
            text = raw.decode("utf-8")
        except UnicodeDecodeError:
            continue
        clean = re.sub(r'''[A-Z]:(\\+)Users\1[^\\/"'\s]+''', lambda m: "C:" + m[1] + "MinecraftDeveloper", text)
        clean = re.sub(r'''[A-Z]:/Users/[^/"'\s]+''', "C:/MinecraftDeveloper", clean)
        if clean != text:
            sources[name] = clean.encode()
            changed[name] = {"originalSha256": sha(raw), "publicSha256": sha(sources[name])}
    # Keep the archived waypoint recipe's own file-hash inventory self-consistent
    # with its public example-root copies, not with private historical reports.
    name = "BUILD-1.0.4-R2/ftb-waypoint-r2-inputs.json"
    data = json.loads(sources[name])
    for row in data["files"]:
        target = "BUILD-1.0.4-R2/ftb-waypoint-persistence/" + row["path"]
        if target not in sources and row["path"].startswith("src/"):
            target = row["path"]
        row["sha256"] = sha(sources[target])
    sources[name] = (json.dumps(data, indent=2) + "\n").encode()
    if name in changed:
        changed[name]["publicSha256"] = sha(sources[name])
    return changed


def build(inputs: portable.Inputs, jdk: Path, out: Path) -> dict:
    binary_path = inputs.check(ROOT / BASE / portable.JAR_NAME, BASE_BINARY)
    sources_path = inputs.check(ROOT / BASE / portable.SOURCES_NAME, BASE_SOURCES)
    binary = unpack(binary_path.read_bytes())
    sources = unpack(sources_path.read_bytes())
    previous_binary = dict(binary)
    jij = json.loads(binary["META-INF/jarjar/metadata.json"])
    portable.require(len(jij["jars"]) == 1, "Unexpected baseline nested artifacts")
    nested_old = jij["jars"][0]["path"]
    nested_new = f"META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar"
    runtime = unpack(binary.pop(nested_old))
    previous_runtime = dict(runtime)
    paths = inputs.classpaths(json.loads(inputs.source(
        portable.SCOPE / "bundle-1.0.4-r2/classpaths.json").read_text()))
    out.mkdir(parents=True)
    work = out / "build"
    work.mkdir()
    classes = work / "early-classes"
    classes.mkdir()
    production = sorted((ROOT / SCOPE / "src/early/java").rglob("*.java"))
    portable.require(len(production) == 3, "Expected exactly three own source overlays")
    portable.java_run(jdk, work, "compile-early", "javac", [
        "--release", "25", "-g:none", "-proc:none", "-cp", os.pathsep.join(paths["early"]),
        "-d", classes, *production,
    ])
    compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
    portable.require(set(compiled) == EXPECTED_CLASSES, "Unexpected compiled class scope")
    portable.require(EXPECTED_CLASSES <= binary.keys(), "Overlay absent from baseline")
    binary.update(compiled)

    metadata_name = "META-INF/neoforge.mods.toml"
    text = runtime[metadata_name].decode()
    old_range = 'versionRange="[29.53.0.112],[29.53.0.114]"'
    portable.require(text.count(old_range) == 2, "Expected two exact JEI dependency constraints")
    # Both adapters retain independent exact bytecode/shape checks. This range admits
    # the reviewed patch line without claiming arbitrary later JEI releases work.
    text = text.replace(old_range, 'versionRange="[29.53.0.112,29.54)"')
    runtime[metadata_name] = text.encode()
    sources["src/runtime/resources/" + metadata_name] = runtime[metadata_name]

    manifest_name = "META-INF/MANIFEST.MF"
    text = binary[manifest_name].decode()
    portable.require(text.count("Implementation-Version: 1.0.4") == 1, "Unexpected bundle version")
    binary[manifest_name] = text.replace("Implementation-Version: 1.0.4", f"Implementation-Version: {VERSION}").encode()
    sources["src/early/resources/" + manifest_name] = binary[manifest_name]
    jij["jars"][0]["path"] = nested_new
    jij["jars"][0]["version"] = {"range": f"[{VERSION}]", "artifactVersion": VERSION}
    binary["META-INF/jarjar/metadata.json"] = (json.dumps(jij, indent=2) + "\n").encode()
    sources["src/early/resources/META-INF/jarjar/metadata.json"] = binary["META-INF/jarjar/metadata.json"]
    binary[nested_new] = portable.historical_pack(runtime)

    notice_name = "META-INF/NOTICE-ReForging-1.0.5.txt"
    binary[notice_name] = (
        "Own MIT-licensed Companion 1.0.5 changes: reviewed Ember's Questing 1.3.0 "
        "journal-wallet, JEI 29.53.0.115 filter-config and Fruitful Fun brewer-transfer compatibility. Original upstream "
        "archives are unchanged. Exact target class and instruction guards remain active.\n"
    ).encode()
    sources["src/early/resources/" + notice_name] = binary[notice_name]
    index = json.loads(sources["source-manifest.json"])
    index_rows = {row["archivePath"]: row for row in index["sources"]}
    for path in production:
        archive = path.relative_to(ROOT / SCOPE).as_posix()
        portable.require(archive in index_rows, "Own overlay missing from source inventory")
        sources[archive] = path.read_bytes()
        index_rows[archive]["sha256"] = sha(sources[archive])
    index["version"] = VERSION
    index["licenses"].append({"layer": "early", "path": notice_name, "sha256": sha(binary[notice_name])})
    index["compatibilityRevision105"] = {
        "baseBinarySha256": BASE_BINARY,
        "baseSourcesSha256": BASE_SOURCES,
        "upstreamArchivesModified": False,
        "compiledClasses": {name: sha(data) for name, data in compiled.items()},
        "jeiRange": "[29.53.0.112,29.54)",
        "validation": "Recorded separately by validate_companion105.py; build alone does not establish acceptance",
    }
    for row in index["sources"]:
        portable.require(sha(sources[row["archivePath"]]) == row["sha256"], "Source inventory mismatch")
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    sources["BUILD-1.0.5/companion_updates_20261101.py"] = Path(__file__).read_bytes()
    sources["BUILD-1.0.5/companion.py"] = Path(__file__).with_name("companion.py").read_bytes()
    sources["BUILD-1.0.5/README.md"] = (ROOT / SCOPE / "README.md").read_bytes()
    sources["BUILD-1.0.5/validate_companion105.py"] = (ROOT / SCOPE / "validate_companion105.py").read_bytes()
    for test in sorted((ROOT / SCOPE / "tests").glob("*.java")):
        sources["BUILD-1.0.5/tests/" + test.name] = test.read_bytes()
    index["publicBuildHistory"] = {"policy": "Legacy workstation roots replaced by generic example roots; production source bytes preserved",
                                    "entries": public_build_history(sources)}
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()

    allowed_changes = EXPECTED_CLASSES | {manifest_name, nested_old, "META-INF/jarjar/metadata.json"}
    portable.require(all(binary.get(name) == data for name, data in previous_binary.items()
                         if name not in allowed_changes), "Unexpected early binary change")
    portable.require(all(runtime[name] == data for name, data in previous_runtime.items()
                         if name != metadata_name), "Unexpected runtime change")
    binary_out = out / BINARY_NAME
    sources_out = out / SOURCES_NAME
    binary_out.write_bytes(portable.historical_pack(binary))
    sources_out.write_bytes(portable.historical_pack(sources))
    portable.json_write(out / "classpaths.json", paths)
    report = {
        "status": "DEVELOPMENT_BUILT_UNTESTED",
        "version": VERSION,
        "binary": {"path": str(binary_out), "sha256": portable.digest(binary_out)},
        "sources": {"path": str(sources_out), "sha256": portable.digest(sources_out)},
        "baseBinarySha256": BASE_BINARY,
        "baseSourcesSha256": BASE_SOURCES,
        "compiled": {name: sha(data) for name, data in compiled.items()},
        "sourceCount": index["sourceCount"],
        "allOtherProductionClassesPreserved": True,
        "thirdPartyArchivesModified": False,
        "profilesModified": False,
        "testsRun": False,
        "gameLaunched": False,
        "published": False,
    }
    portable.json_write(out / "build-report.json", report)
    return report


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    portable.require(sys.version_info >= (3, 11) and sys.flags.optimize == 0, "Python 3.11+ without -O required")
    out = args.output.resolve()
    portable.require(out.is_relative_to(ROOT / ".local-build") and not out.exists(),
                     "Use a fresh output directory below .local-build")
    inputs = portable.Inputs(ROOT)
    try:
        report = build(inputs, portable.find_java_home(args.java_home) / "bin", out)
        inputs.unchanged()
        portable.json_write(out / "immutable-inputs.json", inputs.snapshot)
        print(json.dumps(report, indent=2))
    finally:
        inputs.unchanged()


if __name__ == "__main__":
    main()
