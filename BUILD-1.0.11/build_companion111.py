#!/usr/bin/env python3
"""Build the 1.0.11 overlays against the published 1.0.10 binary and sources."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import tempfile
from pathlib import Path

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
sys.path.insert(0, str(ROOT / "tools/portable"))
from companion import digest, find_java_home, historical_pack, java_run, require
from companion_updates_20261101 import unpack
from mod_update_metadata import adapt_runtime_metadata

BASE = ROOT / ".local-build/release-0.6.0/companion110-candidate5"
STEM = "reforging-compatibility-26.1.2-"
OLD, NEW = "1.0.10", "1.0.11"
BASE_BINARY = "e25e7b0381e7f9faaf88d39de8293735ecb8665b2fee4aba98c143acc811ad1d"
BASE_SOURCES = "8f66432d10c5b21f376b9f74e366b7c39492db30054963f9730c0fd7eeee0327"
BASE_CLASSPATH = "1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de"
OUTPUT = ROOT / ".local-build/next-update-after-0.6.0/companion111-dev3"
PACKAGE = "net/latrox/reforging/"
LAN_PROVIDER = "net.latrox.reforging.lanmap.loader.LanMapProvider"
TRADER_PROVIDER = "net.latrox.reforging.traderleave.loader.TraderLeaveProvider"
NEXUS_PROVIDER = "net.latrox.reforging.nexusoutput.loader.NexusOutputProvider"
PROVIDERS = (LAN_PROVIDER, TRADER_PROVIDER, NEXUS_PROVIDER)
COMPONENTS = {"lanmap": "lan-map-identity", "traderleave": "trader-leave", "nexusoutput": "nexus-machine-output"}
REQUIRED = {
    "early": {"lanmap/loader/LanMapProvider", "traderleave/loader/TraderLeaveProvider", "nexusoutput/loader/NexusOutputProvider"},
    "runtime": {"lanmap/LanMapIdentity", "lanmap/LanMapRoots", "lanmap/LanMapClientRoots",
                "traderleave/TraderLeaveGuard", "traderleave/TraderLeaveClient", "traderleave/mixin/MerchantMenuAccess", "traderleave/mixin/WanderingTraderDrinkGoals", "nexusoutput/NexusOutput"},
}
TRADER_REFERENCES = {
    "wanderingtradermayleave-26.1.2-2.0.jar": "86c7a56d93b2247793ba40c5035c8a28d3caefdf5045896a97a08c874d696ae2",
    "collective-26.1.2-8.77.jar": "42b29e296c3b89fa8411f50a377fb6364af07c1a0d56569d1b1c0a09f22747ce",
}
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
MANIFEST = "META-INF/MANIFEST.MF"
JIJ = "META-INF/jarjar/metadata.json"


def json_bytes(value):
    return (json.dumps(value, indent=2) + "\n").encode()


def verified_input(path, expected):
    raw = path.read_bytes()
    require(hashlib.sha256(raw).hexdigest() == expected, f"Published input differs: {path.name}")
    return raw


def update_early_guards(archive, sources, index, classpath, jdk, work):
    # Only QuestScreen changed in Ember 1.4.0; updateHeader still uses the same
    # wallet condition. Bakeries keeps its exact third-party descriptor/JAR guards.
    previous = b'"95acc10215f097c80268638c6426c1307f9dea1401df6a9e6a893de0536b8b91"'
    current = b'"d6d3fd6f76322d435259c3e03b2dff180a1da5109cf980ddaa2299fa38b18dd5"'
    currency = PACKAGE + "currency/CurrencyVisualProvider"
    bakeries = PACKAGE + "bakeries/loader/BakeriesReader"
    edits = {
        currency: [(previous, previous + b',\n            ' + current),
                   (b"from Ember 1.2.0 and 1.3.0", b"from Ember 1.2.0 through 1.4.0")],
        bakeries: [(b'"[26.1.2.124]"', b'"[26.1.2.124,26.1.2.127)"')],
    }
    snapshots = []
    for path, replacements in edits.items():
        name = f"src/early/java/{path}.java"
        row, = (entry for entry in index["sources"] if entry["archivePath"] == name)
        source = sources[name]
        require(hashlib.sha256(source).hexdigest() == row["sha256"], f"Wrong published source: {path}")
        for before, after in replacements:
            require(source.count(before) == 1 and after not in source, f"Unexpected original in {path}")
            source = source.replace(before, after)
        sources[name] = source
        row["sha256"] = hashlib.sha256(source).hexdigest()
        snapshot = work / name
        snapshot.parent.mkdir(parents=True, exist_ok=True)
        snapshot.write_bytes(source)
        snapshots.append(snapshot)
    classes = work / "updated-guard-classes"
    classes.mkdir()
    java_run(jdk / "bin", work, "compile-early-guards", "javac", [
        "--release", "25", "-g:none", "-proc:none", "-classpath", os.pathsep.join(map(str, classpath)),
        "-d", classes, *snapshots])
    outputs = {path.relative_to(classes).as_posix(): path.read_bytes() for path in classes.rglob("*.class")}
    require(set(outputs) == {currency + ".class", currency + "$Processor.class", bakeries + ".class"}
            and outputs.keys() <= archive.keys(), "Unexpected compatibility compiler output")
    archive.update(outputs)
    return sorted(outputs)


def add_layer(layer, archive, sources, index, classpath, jdk, work, trader_classpath=None):
    java_root = SCOPE / "src" / layer / "java"
    source_files = sorted(java_root.rglob("*.java"))
    classes = work / (layer + "-classes")
    classes.mkdir()
    inputs = {component: [] for component in COMPONENTS.values()}
    required_classes = {PACKAGE + name for name in REQUIRED[layer]}
    for source in source_files:
        name = source.relative_to(java_root).as_posix()
        require(name.removesuffix(".java") in required_classes and source.resolve() == source,
                f"Unexpected {layer} overlay source: {source}")
        component = COMPONENTS[name.removeprefix(PACKAGE).split("/", 1)[0]]
        path = f"src/{layer}/java/{name}"
        require(path not in sources, f"Source would replace published code: {path}")
        sources[path] = source.read_bytes()
        index["sources"].append({"component": component, "layer": layer, "archivePath": path,
                                 "sha256": hashlib.sha256(sources[path]).hexdigest()})
        snapshot = work / path
        snapshot.parent.mkdir(exist_ok=True, parents=True)
        snapshot.write_bytes(sources[path])
        inputs[component].append(snapshot)
    require(all(f"src/{layer}/java/{name}.java" in sources for name in required_classes),
            f"Incomplete 1.0.11 overlay sources: {layer}")
    for component, component_inputs in inputs.items():
        cp = trader_classpath if trader_classpath is not None and component == COMPONENTS["traderleave"] else classpath
        java_run(jdk / "bin", work, f"compile-{layer}-{component}", "javac", [
            "--release", "25", "-g:none", "-proc:none", "-classpath", os.pathsep.join(map(str, cp)),
            "-d", classes, *component_inputs])
    added = {}
    for path in sorted(classes.rglob("*.class")):
        name = path.relative_to(classes).as_posix()
        outer_class = name.removesuffix(".class").split("$", 1)[0]
        require(outer_class in required_classes and name not in archive, f"Unexpected compiled class: {name}")
        added[name] = path.read_bytes()
    require(all(name + ".class" in added for name in required_classes), f"Missing compiled {layer} classes")
    archive.update(added)
    return sorted(added)


def build(base, libraries, output, jdk):
    require(output.is_relative_to(ROOT / ".local-build") and not output.exists(), "Use a fresh .local-build output")
    require(not output.is_relative_to(base) and not output.is_relative_to(BASE.parent), "Protect the frozen build")
    binary = unpack(verified_input(base / (STEM + OLD + ".jar"), BASE_BINARY))
    sources = unpack(verified_input(base / (STEM + OLD + "-sources.zip"), BASE_SOURCES))
    classpaths = json.loads(verified_input(base / "classpaths.json", BASE_CLASSPATH))
    early, runtime_cp = ([libraries / Path(name).name for name in classpaths[layer]]
                         for layer in ("early", "runtime"))
    for path in set(early + runtime_cp):
        require(path.is_file() and digest(path).startswith(path.name.split("-", 1)[0]),
                f"Frozen compile library missing or changed: {path.name}")
    trader_directory = ROOT / "private/next-update-after-0.6.0/trader-leave"
    updates_directory = ROOT / "private/next-update-after-0.6.0/mod-updates/archives/new"
    trader_refs = []
    for name, checksum in TRADER_REFERENCES.items():
        path = updates_directory / name if name.startswith("collective-") else trader_directory / (checksum[:16] + "-" + name)
        require(path.is_file() and digest(path) == checksum, f"Missing or changed trader compile input: {name}")
        trader_refs.append(path)
    index = json.loads(sources["source-manifest.json"])
    require(index["version"] == OLD and index["sourceCount"] == len(index["sources"]) == 141,
            "Unexpected published source inventory")
    jij = json.loads(binary[JIJ])
    require(len(jij["jars"]) == 1, "Unexpected nested runtime layout")
    nested = jij["jars"][0]
    old_path = f"META-INF/jarjar/reforging-compatibility-runtime-{OLD}.jar"
    require(nested["path"] == old_path and nested["version"]["artifactVersion"] == OLD, "Wrong nested runtime")
    old_runtime = binary.pop(old_path)
    runtime = unpack(old_runtime)
    adapt_runtime_metadata(runtime, sources)
    config = "reforging_trader_leave.mixins.json"
    descriptor = "META-INF/neoforge.mods.toml"
    require(config not in runtime and config.encode() not in runtime[descriptor], "Trader mixins already registered")
    runtime[config] = sources["src/runtime/resources/" + config] = (SCOPE / "src/runtime/resources" / config).read_bytes()
    runtime[descriptor] += ('\n[[mixins]]\nconfig="' + config + '"\n').encode()
    sources["src/runtime/resources/" + descriptor] = runtime[descriptor]
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output.parent, prefix=".companion111-") as staging:
        work = Path(staging)
        runtime_ref = work / "base-runtime.jar"
        runtime_ref.write_bytes(old_runtime)
        shared_runtime = list(dict.fromkeys([runtime_ref, *runtime_cp, *early]))
        # Trader ConfigHandler extends Collective's DuskConfig. Use the updated library only for
        # this component; the LAN classes retain exactly the original development classpath.
        trader_runtime = [*trader_refs, *(p for p in shared_runtime if "-collective-" not in p.name)]
        added = {
            "early": add_layer("early", binary, sources, index, early, jdk, work),
            "runtime": add_layer("runtime", runtime, sources, index,
                                 shared_runtime, jdk, work, trader_classpath=trader_runtime),
        }
        replaced = update_early_guards(binary, sources, index, early, jdk, work)
        existing_providers = binary[SERVICE].decode().splitlines()
        require(all(name not in existing_providers for name in PROVIDERS), "Provider already registered")
        binary[SERVICE] = binary[SERVICE].rstrip(b"\r\n") + b"\n" + ("\n".join(PROVIDERS) + "\n").encode()
        old_version = ("Implementation-Version: " + OLD + "\r\n").encode()
        require(binary[MANIFEST].count(old_version) == 1, "Wrong outer version")
        binary[MANIFEST] = binary[MANIFEST].replace(old_version, ("Implementation-Version: " + NEW + "\r\n").encode())
        nested["version"] = {"range": f"[{NEW}]", "artifactVersion": NEW}
        nested["path"] = old_path.replace(OLD, NEW)
        binary[JIJ] = json_bytes(jij)
        binary[nested["path"]] = historical_pack(runtime)
        for name in (SERVICE, MANIFEST, JIJ):
            sources["src/early/resources/" + name] = binary[name]
        index["version"] = NEW
        index["sourceCount"] = len(index["sources"])
        index["components"] = len({row["component"] for row in index["sources"]})
        index["sourceScope"] += " Includes LAN map identity, wandering traders and reviewed mod update compatibility."
        for row in index["sources"]:
            require(hashlib.sha256(sources[row["archivePath"]]).hexdigest() == row["sha256"],
                    "Source inventory differs: " + row["archivePath"])
        sources["source-manifest.json"] = json_bytes(index)
        sources["BUILD-1.0.11/build_companion111.py"] = Path(__file__).read_bytes()
        sources["BUILD-1.0.11/mod_update_metadata.py"] = (SCOPE / "mod_update_metadata.py").read_bytes()
        result = work / "result"
        result.mkdir()
        jar, src = result / (STEM + NEW + ".jar"), result / (STEM + NEW + "-sources.zip")
        jar.write_bytes(historical_pack(binary))
        src.write_bytes(historical_pack(sources))
        report = {"status": "BUILT_DEVELOPMENT", "version": NEW, "baseBinarySha256": BASE_BINARY,
                  "baseSourcesSha256": BASE_SOURCES, "binary": str(output / jar.name), "binarySha256": digest(jar),
                  "sources": str(output / src.name), "sourcesSha256": digest(src), "sourceCount": index["sourceCount"],
                  "addedClasses": added, "recompiledEarlyClasses": replaced,
                  "addedProviders": list(PROVIDERS), "traderCompileReferences": TRADER_REFERENCES,
                  "testsRun": False, "installed": False}
        (result / "build-report.json").write_bytes(json_bytes(report))
        require(not output.exists(), "Output already exists")
        result.rename(output)
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=BASE)
    parser.add_argument("--libraries", type=Path, default=ROOT / "private/build-libraries")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    print(json.dumps(build(args.base_dir.resolve(), args.libraries.resolve(), args.output.resolve(),
                           find_java_home(args.java_home)), indent=2))
