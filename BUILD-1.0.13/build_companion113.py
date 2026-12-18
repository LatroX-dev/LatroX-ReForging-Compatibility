#!/usr/bin/env python3
"""Build the separate Companion 1.0.13 development overlay; never start Minecraft."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import sys
import tempfile

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
sys.path.insert(0, str(ROOT / "tools/portable"))
from companion import digest, find_java_home, historical_pack, java_run, require
from companion_updates_20261101 import unpack

OLD, NEW = "1.0.12", "1.0.13"
STEM = "reforging-compatibility-26.1.2-"
BASE = ROOT / ".local-build/next-update-after-0.7.0/companion112-dev1"
BASE_BINARY = "7879a5c1205184076cc20741a3ac2fccb6d2bf739a0cf9e46affc0b4aa39dae7"
BASE_SOURCES = "d7a61918267fa88d78a57efd227788cc574dd70e0df8409730070a98d20bbb40"
CLASSPATH_FILE = ROOT / ".local-build/release-0.6.0/companion110-candidate5/classpaths.json"
CLASSPATH_SHA = "1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de"
OUTPUT_PARENT = ROOT / ".local-build/next-update-after-0.7.1"
OUTPUT = OUTPUT_PARENT / "companion113-dev1"
MINECRAFT_SHA = "91cbee5434a87fb6ffbc71a24f7449c846f33b9f6f29df7aa3615c709cea45d2"
NEOFORGE_SHA = "6d480a6b83d279b85b8e8069a05528c4f69e9bee6b67e72358efa035ee47cedf"
THAUMATURGE_SHA = "dffdc6fc9c8fd8d98b033aa1aaf672efaec010bdc390d6cfe17d1e6f7daee878"
MODULES = ("ember-hextale", "thaumaturge-occultism", "machine-updates")
PACKAGE = "net/latrox/reforging/"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
MANIFEST = "META-INF/MANIFEST.MF"
JIJ = "META-INF/jarjar/metadata.json"
MODS = "META-INF/neoforge.mods.toml"
NOTICE = "META-INF/NOTICE-ReForging-1.0.13.txt"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def json_bytes(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode()


def verified(path, expected):
    data = path.read_bytes()
    require(sha(data) == expected, f"Frozen build input changed: {path.name}")
    return data


def archive_path(value):
    require(isinstance(value, str) and value and "\\" not in value,
            "Expected a portable archive path")
    path = PurePosixPath(value)
    require(not path.is_absolute() and ".." not in path.parts and path.as_posix() == value,
            f"Unsafe archive path: {value}")
    return value


def module_inputs(sources, index):
    rows = {entry["archivePath"]: entry for entry in index["sources"]}
    require(len(rows) == len(index["sources"]), "Duplicate published source index entries")
    inputs = {"early": [], "runtime": []}
    classes = {"early": {"replace": set(), "add": set()},
               "runtime": {"replace": set(), "add": set()}}
    plans, providers, resources, seen = {}, [], [], set()
    for module in MODULES:
        folder = SCOPE / module
        require(folder.resolve() == folder and folder.is_dir(), f"Missing overlay module: {module}")
        plan = json.loads((folder / "integration.json").read_bytes())
        require(plan.get("baseCompanionVersion", OLD) == OLD
                and plan.get("targetCompanionVersion", NEW) == NEW,
                f"Unexpected overlay version: {module}")
        plans[module] = plan
        review = plan.get("review")
        if review is not None:
            review_name = archive_path(review["path"])
            review_path = folder / review_name
            require(review_path.resolve() == review_path, "Review reference is a symlink")
            verified(review_path, review["sha256"])
        for reference in plan.get("reviewedReferences", []):
            review_name = archive_path(reference["path"])
            review_path = ROOT / review_name
            require(review_path.resolve() == review_path, "Review reference is a symlink")
            verified(review_path, reference["sha256"])
        declared = set()
        for kind, field, output_field in (("replace", "replaceSources", "replaceClasses"),
                                          ("add", "addSources", "addClasses")):
            require(isinstance(plan.get(field), list), f"Missing {field}: {module}")
            for row in plan[field]:
                name = archive_path(row["archivePath"])
                layer = row["layer"]
                require(layer in inputs and name.startswith(f"src/{layer}/java/{PACKAGE}")
                        and name.endswith(".java") and name not in seen,
                        f"Invalid or duplicated source overlay: {name}")
                seen.add(name)
                declared.add(name)
                path = folder / name
                require(path.resolve() == path and path.is_file(), f"Missing/symlinked source: {name}")
                data = path.read_bytes()
                require(data and b"\x00" not in data, f"Invalid source: {name}")
                if kind == "replace":
                    require(name in rows and name in sources
                            and sha(sources[name]) == row["expectedBaseSha256"] == rows[name]["sha256"],
                            f"Unexpected source baseline: {name}")
                    require(rows[name]["component"] == row["component"] and rows[name]["layer"] == layer,
                            f"Existing source identity changed: {name}")
                    rows[name]["sha256"] = sha(data)
                else:
                    require(name not in rows and name not in sources, f"Added source already exists: {name}")
                    entry = {"archivePath": name, "component": row["component"],
                             "layer": layer, "sha256": sha(data)}
                    rows[name] = entry
                    index["sources"].append(entry)
                sources[name] = data
                inputs[layer].append((name, data))
                expected = row[output_field]
                stem = name.removeprefix(f"src/{layer}/java/").removesuffix(".java")
                require(isinstance(expected, list) and expected and stem + ".class" in expected,
                        f"Incomplete compiled class allowlist: {name}")
                for compiled in expected:
                    archive_path(compiled)
                    require(compiled.endswith(".class") and
                            compiled.removesuffix(".class").split("$", 1)[0] == stem,
                            f"Unexpected compiled class scope: {compiled}")
                    require(compiled not in classes[layer]["replace"] | classes[layer]["add"],
                            f"Duplicate compiled class ownership: {compiled}")
                    classes[layer][kind].add(compiled)
        actual = {p.relative_to(folder).as_posix() for p in (folder / "src").rglob("*.java")}
        require(actual == declared, f"Undeclared or missing Java overlay in {module}")
        service = plan.get("appendService", [])
        if isinstance(service, dict):
            service = [service]
        require(isinstance(service, list), f"Invalid service registration: {module}")
        for entry in service:
            require(entry["archivePath"] == SERVICE, "Unexpected service type")
            provider = entry["provider"]
            require(isinstance(provider, str) and provider.startswith("net.latrox.reforging.")
                    and provider.replace(".", "/") + ".class" in classes["early"]["add"],
                    "Service must refer to a newly compiled own provider")
            providers.append(provider)
        for resource in plan.get("resources", []):
            layer, name = resource["layer"], archive_path(resource["archivePath"])
            require(layer in inputs and not name.endswith((".class", ".jar", ".zip")),
                    "Unexpected binary overlay resource")
            path = folder / f"src/{layer}/resources" / name
            require(path.resolve() == path and path.is_file(), f"Missing resource: {name}")
            resources.append((layer, name, path.read_bytes(), resource.get("expectedBaseSha256")))
    require(len(set(providers)) == len(providers), "Duplicate provider registration")
    return inputs, classes, plans, providers, resources


def update_metadata(runtime, sources):
    name = "src/runtime/resources/" + MODS
    metadata = runtime[MODS]
    require(sources[name] == metadata, "Published metadata/source mismatch")
    # Occultism's six transport classes remain independently hash guarded. The
    # reviewed 1.262 maintenance line can therefore pass metadata without opening
    # later feature lines. Thaumaturge's new API uses a separate reviewed adapter.
    changes = [
        (b'versionRange="[1.259.0,1.262)"', b'versionRange="[1.259.0,1.263)"', 1),
        (b'versionRange="[1.0.2]"', b'versionRange="[1.1.0,1.2)"', 2),
        (b'Exact-version, original JARs unchanged.', b'Hash-guarded original classes; upstream JARs unchanged.', 1),
    ]
    for before, after, count in changes:
        require(metadata.count(before) == count and before != after, "Unexpected dependency metadata baseline")
        metadata = metadata.replace(before, after)
    runtime[MODS] = sources[name] = metadata


def classpaths(args):
    frozen = json.loads(verified(CLASSPATH_FILE, CLASSPATH_SHA))
    paths = {layer: [args.libraries.resolve() / Path(name).name for name in frozen[layer]]
             for layer in ("early", "runtime")}
    receipts = {}
    for path in set(paths["early"] + paths["runtime"]):
        require(path.is_file(), f"Missing frozen compile library: {path.name}")
        checksum = digest(path)
        require(checksum.startswith(path.name.split("-", 1)[0]),
                f"Changed frozen compile library: {path.name}")
        receipts[path.name] = checksum
    fresh = ((args.minecraft_jar.resolve(), MINECRAFT_SHA),
             (args.neoforge_jar.resolve(), NEOFORGE_SHA),
             (args.thaumaturge_jar.resolve(), THAUMATURGE_SHA))
    for path, expected in fresh:
        verified(path, expected)
        receipts[path.name] = expected
    # Compile changed runtime sources against exactly the accepted loader API and
    # new Thaumaturge API, never accidentally against earlier copies later in the path.
    previous = ("-minecraft-client-patched-", "-neoforge-26.1.2.", "-thaumaturge-")
    paths["runtime"] = [path for path, checksum in fresh] + [
        path for path in paths["runtime"] if not any(token in path.name for token in previous)]
    return paths, receipts


def compile_layer(layer, inputs, expected, archive, classpath, jdk, work):
    require(expected["replace"] <= archive.keys(), f"Replacement classes absent from {layer} baseline")
    require(not expected["add"] & archive.keys(), f"Added classes collide with {layer} baseline")
    if not inputs:
        require(not expected["replace"] and not expected["add"], "Class allowlist without sources")
        return {}
    snapshots = []
    for name, data in inputs:
        path = work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        snapshots.append(path)
    output = work / (layer + "-classes")
    output.mkdir()
    java_run(jdk / "bin", work, "compile-" + layer, "javac", [
        "--release", "25", "-g:none", "-proc:none", "-classpath", os.pathsep.join(map(str, classpath)),
        "-d", output, *snapshots])
    compiled = {path.relative_to(output).as_posix(): path.read_bytes() for path in output.rglob("*.class")}
    require(compiled.keys() == expected["replace"] | expected["add"],
            f"Unexpected compiled {layer} class inventory: {sorted(compiled)}")
    archive.update(compiled)
    return compiled


def build(args):
    output = args.output.resolve()
    require(output.is_relative_to(OUTPUT_PARENT) and output != OUTPUT_PARENT and not output.exists(),
            "Use a fresh output directory under .local-build/next-update-after-0.7.1")
    binary = unpack(verified(args.base_dir / (STEM + OLD + ".jar"), BASE_BINARY))
    sources = unpack(verified(args.base_dir / (STEM + OLD + "-sources.zip"), BASE_SOURCES))
    index = json.loads(sources["source-manifest.json"])
    require(index["version"] == OLD and index["sourceCount"] == len(index["sources"]) == 156,
            "Unexpected published source inventory")
    for row in index["sources"]:
        require(sha(sources[row["archivePath"]]) == row["sha256"], "Published source digest differs")
    jij = json.loads(binary[JIJ])
    nested, = jij["jars"]
    old_path = f"META-INF/jarjar/reforging-compatibility-runtime-{OLD}.jar"
    new_path = f"META-INF/jarjar/reforging-compatibility-runtime-{NEW}.jar"
    require(nested["path"] == old_path and nested["version"] == {"range": f"[{OLD}]", "artifactVersion": OLD},
            "Unexpected nested runtime identity")
    runtime_bytes = binary.pop(old_path)
    runtime = unpack(runtime_bytes)
    original_early, original_runtime = dict(binary), dict(runtime)
    inputs, expected, plans, providers, resources = module_inputs(sources, index)
    paths, receipts = classpaths(args)
    jdk = find_java_home(args.java_home)
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".companion113-", dir=output.parent) as temporary:
        work = Path(temporary)
        baseline_runtime = work / "base-runtime.jar"
        baseline_runtime.write_bytes(runtime_bytes)
        runtime_cp = list(dict.fromkeys([baseline_runtime, *paths["runtime"], *paths["early"]]))
        compiled = {
            "early": compile_layer("early", inputs["early"], expected["early"], binary,
                                   paths["early"], jdk, work),
            "runtime": compile_layer("runtime", inputs["runtime"], expected["runtime"], runtime,
                                     runtime_cp, jdk, work),
        }
        modified_resources = {"early": set(), "runtime": set()}
        for layer, name, data, previous in resources:
            target = binary if layer == "early" else runtime
            if previous is None:
                require(name not in target, f"Resource already exists: {name}")
            else:
                require(name in target and sha(target[name]) == previous, f"Resource baseline differs: {name}")
            require(name not in (MANIFEST, JIJ, SERVICE, MODS), "Shared metadata must be changed centrally")
            target[name] = sources[f"src/{layer}/resources/{name}"] = data
            modified_resources[layer].add(name)
        update_metadata(runtime, sources)
        original_providers = binary[SERVICE].decode().splitlines()
        require(all(name not in original_providers for name in providers), "Provider already registered")
        binary[SERVICE] = binary[SERVICE].rstrip(b"\r\n") + b"\n" + ("\n".join(providers) + "\n").encode()
        old_version = f"Implementation-Version: {OLD}\r\n".encode()
        require(binary[MANIFEST].count(old_version) == 1, "Unexpected outer artifact version")
        binary[MANIFEST] = binary[MANIFEST].replace(old_version, f"Implementation-Version: {NEW}\r\n".encode())
        nested["path"], nested["version"] = new_path, {"range": f"[{NEW}]", "artifactVersion": NEW}
        binary[JIJ] = json_bytes(jij)
        binary[NOTICE] = (
            "Own MIT-licensed Companion 1.0.13 changes for the ReForging modpack: "
            "reviewed Ember quest presentation, visible Hextale recipe discovery, updated "
            "Thaumaturge integrations and supported maintenance dependencies. Original upstream "
            "archives remain unchanged; scoped class and instruction guards remain active.\n"
        ).encode()
        for name in (MANIFEST, JIJ, SERVICE, NOTICE):
            sources["src/early/resources/" + name] = binary[name]
        index["licenses"].append({"layer": "early", "path": NOTICE, "sha256": sha(binary[NOTICE])})
        index["version"] = NEW
        index["sourceCount"] = len(index["sources"])
        index["components"] = len({entry["component"] for entry in index["sources"]})
        index["sourceScope"] += " Includes reviewed Ember 1.6, Hextale recipe visibility and Thaumaturge 1.1 compatibility."
        revision = {
            "status": "BUILT_DEVELOPMENT_UNTESTED", "baseBinarySha256": BASE_BINARY,
            "baseSourcesSha256": BASE_SOURCES, "originalModArchivesModified": False,
            "testsRun": False, "installed": False, "questEditorLockChanged": False,
            "compiledClasses": {layer: {name: sha(data) for name, data in values.items()}
                                for layer, values in compiled.items()},
            "addedProviders": providers,
            "metadata": {"occultism": "[1.259.0,1.263)", "thaumaturge": "[1.1.0,1.2)"},
            "runtimeAcceptance": "PENDING_AUTHORIZED_RELEASE_FINALIZATION",
        }
        index["compatibilityRevision113"] = revision
        for row in index["sources"]:
            require(sha(sources[row["archivePath"]]) == row["sha256"], f"Source index mismatch: {row['archivePath']}")
        sources["source-manifest.json"] = json_bytes(index)
        sources["BUILD-1.0.13/build_companion113.py"] = Path(__file__).read_bytes()
        sources["BUILD-1.0.13/compile-inputs.json"] = json_bytes(receipts)
        for module, plan in plans.items():
            # Public source history contains the build contract, not private audit
            # paths, pending gameplay checks, captures or local review records.
            build_fields = {key: value for key, value in plan.items() if key in {
                "module", "component", "baseCompanionVersion", "targetCompanionVersion",
                "replaceSources", "addSources", "appendService", "resources", "compile", "metadataChanges"}}
            sources[f"BUILD-1.0.13/{module}/integration.json"] = json_bytes(build_fields)
        allowed_early = set(compiled["early"]) | modified_resources["early"] | {SERVICE, MANIFEST, JIJ, NOTICE}
        allowed_runtime = set(compiled["runtime"]) | modified_resources["runtime"] | {MODS}
        require(all(binary.get(name) == data for name, data in original_early.items() if name not in allowed_early),
                "Unrelated early implementation or resources changed")
        require(all(runtime.get(name) == data for name, data in original_runtime.items() if name not in allowed_runtime),
                "Unrelated runtime implementation or resources changed")
        require(set(binary) - set(original_early) <= expected["early"]["add"] | modified_resources["early"] | {NOTICE},
                "Unexpected early archive additions")
        require(set(runtime) - set(original_runtime) <= expected["runtime"]["add"] | modified_resources["runtime"],
                "Unexpected runtime archive additions")
        binary[new_path] = historical_pack(runtime)
        result = work / "result"
        result.mkdir()
        jar = result / (STEM + NEW + ".jar")
        src = result / (STEM + NEW + "-sources.zip")
        jar.write_bytes(historical_pack(binary))
        src.write_bytes(historical_pack(sources))
        report = {**revision, "version": NEW, "binary": str(output / jar.name), "binarySha256": digest(jar),
                  "sources": str(output / src.name), "sourcesSha256": digest(src),
                  "sourceCount": index["sourceCount"], "components": index["components"],
                  "compileInputCount": len(receipts),
                  "changedEarlyFiles": sorted(name for name in binary if binary.get(name) != original_early.get(name)),
                  "changedRuntimeFiles": sorted(name for name in runtime if runtime.get(name) != original_runtime.get(name))}
        (result / "build-report.json").write_bytes(json_bytes(report))
        (result / "classpaths.json").write_bytes(json_bytes({layer: list(map(str, paths[layer])) for layer in paths}))
        require(not output.exists(), "Output appeared during build")
        result.rename(output)
        return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=BASE)
    parser.add_argument("--libraries", type=Path, default=ROOT / "private/build-libraries")
    parser.add_argument("--minecraft-jar", type=Path, required=True,
                        help="Original patched Minecraft client JAR for NeoForge 26.1.2.126")
    parser.add_argument("--neoforge-jar", type=Path,
                        default=ROOT / "private/next-update-after-0.6.0/mod-updates/loader-review/neoforge-26.1.2.126-universal.jar")
    parser.add_argument("--thaumaturge-jar", type=Path,
                        default=ROOT / "private/mod-updates-20261105/candidates/thaumaturge-26.1.2-NeoForge-1.1.0.jar")
    parser.add_argument("--java-home")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    print(json.dumps(build(parser.parse_args()), indent=2))
