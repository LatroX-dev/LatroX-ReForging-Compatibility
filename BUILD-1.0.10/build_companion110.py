#!/usr/bin/env python3
"""Build the isolated Companion 1.0.10 overlay; no installation, game run or upload."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import sys
import tomllib

ROOT = Path(__file__).resolve().parents[3]
SCOPE = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT / "tools/portable"))
import companion as portable
import companion_updates_20261101 as archive_tools

VERSION = "1.0.10"
BASE_VERSION = "1.0.9"
NAME = "reforging-compatibility-26.1.2-"
BASE_BINARY = "c5066288d1de76f98fbb32bb662eced18509062d2221a0519df7ac5246bf52b4"
BASE_SOURCES = "b810cdcbe7ccf7fb145d4a9a396b1cb5c5dca0d2ab210e4aa871d97890f6c8ce"
META = "META-INF/neoforge.mods.toml"
MANIFEST = "META-INF/MANIFEST.MF"
JIJ = "META-INF/jarjar/metadata.json"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
# Production source roots only. Private instrumentation and QA scripts are never inputs.
COMPONENTS = (
    ("material-emi-links", SCOPE, "net/latrox/reforging/materialemi/"),
    ("zombie-villager-constructor", SCOPE.parent / "worldgen-freeze", "net/latrox/reforging/worldgenfreeze/"),
    ("renderer-startup", SCOPE.parent / "renderer-startup", "net/latrox/reforging/rendererstartup/"),
    ("emi-lifecycle", SCOPE.parent / "emi-lifecycle", "net/latrox/reforging/emilifecycle/"),
    ("amendments-compat", SCOPE.parent / "mod-update-compat", "net/latrox/reforging/amendments/"),
    ("catalog-reload", SCOPE.parent / "catalog-reload-compat", "net/latrox/reforging/catalogreload/"),
)
# Exact own 1.0.9 implementations superseded for the reviewed Amendments 3.0.2
# bytecode/optional-mixin contracts. Original third-party and base archives stay immutable.
REPLACED_EARLY = {
    "net/latrox/reforging/amendments/CanvasSignCompatProcessor$1.class": "c817509a159da54758e1772ac0677f9abf1075812bd5dd0310a646dcdf859974",
    "net/latrox/reforging/amendments/CanvasSignCompatProcessor.class": "1c063891b69ce3966b28cd8bfea92257a916879b4e4d07a1b05fc22b4886a347",
    "net/latrox/reforging/amendments/ExplosionCompatProvider$ExplosionSelectorProcessor.class": "e86dc10467223c93a8a05647d1fd41e5e55ac510b110213fa4ecbc3782f576a7",
    "net/latrox/reforging/amendments/ExplosionCompatProvider.class": "b8e032548022893f9f240f729fc039faef64371ceccf9cda768cfa9a939bd1d3",
}
REPLACED_SOURCES = {
    "src/early/java/net/latrox/reforging/amendments/CanvasSignCompatProcessor.java": "7304f566c77fe6bab117d2e98b51808687949485f2621bfd0ec1488ac541c460",
    "src/early/java/net/latrox/reforging/amendments/ExplosionCompatProvider.java": "cb6ad3dfb769061caa6de20eb20b4a02227fe0bfe056fbe9f6d12d1d0898af65",
}


def production_inputs():
    java = {"early": [], "runtime": []}
    resources = {"early": {}, "runtime": {}}
    rows, providers = [], []
    for component, scope, prefix in COMPONENTS:
        count = 0
        for layer in java:
            source_root = scope / f"src/{layer}/java"
            for source in sorted(source_root.rglob("*.java")):
                portable.require(source.relative_to(source_root).as_posix().startswith(prefix),
                                 "Unexpected source outside own production component")
                portable.require(not source.is_symlink() and source.resolve().is_relative_to(scope.resolve()),
                                 "Production source must not redirect outside its component")
                java[layer].append(source)
                rows.append((component, layer, source.relative_to(scope).as_posix(), source))
                count += 1
            resource_root = scope / f"src/{layer}/resources"
            for source in sorted(resource_root.rglob("*")):
                if not source.is_file():
                    continue
                portable.require(not source.is_symlink() and source.resolve().is_relative_to(scope.resolve()),
                                 "Production resource must not redirect outside its component")
                name, raw = source.relative_to(resource_root).as_posix(), source.read_bytes()
                if layer == "early":
                    portable.require(name == SERVICE, "Only explicit early provider registration is permitted")
                    entries = raw.decode().splitlines()
                    portable.require(entries and all(e and e.replace(".", "/").startswith(prefix) for e in entries),
                                     "Unexpected provider registration")
                    providers.extend(entries)
                else:
                    if name == META:
                        portable.require(component == "emi-lifecycle" and name not in resources[layer],
                                         "Only the explicit lifecycle component may add runtime mod metadata")
                        fragment = tomllib.loads(raw.decode())
                        portable.require(set(fragment) <= {"mods", "dependencies"}
                                         and [m["modId"] for m in fragment.get("mods", [])] == ["reforging_emi_lifecycle"]
                                         and set(fragment.get("dependencies", {})) == {"reforging_emi_lifecycle"},
                                         "Unexpected lifecycle metadata fragment")
                        resources[layer][name] = raw
                        continue
                    portable.require(name.startswith("reforging_") and name.endswith(".mixins.json"),
                                     "Only own runtime mixin resources are permitted")
                    config = json.loads(raw)
                    portable.require(config.get("package", "").replace(".", "/").startswith(prefix.rstrip("/")),
                                     "Mixin package outside own component")
                    portable.require(bool(config.get("client")) and not config.get("mixins") and not config.get("server"),
                                     "New runtime injections must be client-only")
                    portable.require(name not in resources[layer], "Duplicate runtime resource")
                    resources[layer][name] = raw
        portable.require(count > 0, "Missing required production component: " + component)
    portable.require(len(providers) == len(set(providers)), "Duplicate new provider")
    return java, resources, rows, providers


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def build(base: Path, archives: Path, output: Path, java_home: Path) -> dict:
    jar = base / (NAME + BASE_VERSION + ".jar")
    source_zip = base / (NAME + BASE_VERSION + "-sources.zip")
    portable.require(portable.digest(jar) == BASE_BINARY, "Immutable published Companion 1.0.9 required")
    portable.require(portable.digest(source_zip) == BASE_SOURCES, "Complete published 1.0.9 sources required")
    portable.require(archives.is_dir(), "Compile archive directory missing")
    original = archive_tools.unpack(jar.read_bytes())
    binary = dict(original)
    original_sources = archive_tools.unpack(source_zip.read_bytes())
    sources = dict(original_sources)
    jij = json.loads(binary[JIJ])
    portable.require(len(jij["jars"]) == 1, "Expected one nested runtime archive")
    old_runtime_path = jij["jars"][0]["path"]
    original_runtime = archive_tools.unpack(binary.pop(old_runtime_path))
    runtime = dict(original_runtime)
    production, component_resources, source_rows, providers = production_inputs()
    resources = component_resources["runtime"]
    metadata_fragment = resources.pop(META, b"")
    portable.require(bool(metadata_fragment), "Lifecycle mod metadata missing")
    fragment = tomllib.loads(metadata_fragment.decode())
    configs = sorted(resources)
    portable.require("reforging_material_emi.mixins.json" in configs, "Material viewer registration missing")
    portable.require(not (set(resources) & set(original_runtime)), "New resource collides with existing runtime")

    output.mkdir(parents=True, exist_ok=False)
    work = output / "build"
    work.mkdir()
    old_runtime_jar = work / ("runtime-" + BASE_VERSION + ".jar")
    old_runtime_jar.write_bytes(original[old_runtime_path])
    paths = json.loads((base / "classpaths.json").read_text())
    classpath = list(dict.fromkeys([str(old_runtime_jar), *[str(p) for p in sorted(archives.glob("*.jar"))],
                                   *paths["early"], *paths["runtime"]]))
    portable.require(all(Path(p).is_file() for p in classpath), "A compile classpath archive is missing")
    compiled_layers = {}
    for layer in ("early", "runtime"):
        classes = work / (layer + "-classes")
        classes.mkdir()
        portable.require(production[layer], "Required production layer is empty")
        portable.java_run(java_home / "bin", work, "compile-" + layer, "javac", [
            "--release", "25", "-g:none", "-proc:none", "-cp",
            os.pathsep.join(paths["early"] if layer == "early" else classpath),
            "-d", classes, *production[layer],
        ])
        compiled_layers[layer] = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
        portable.require(bool(compiled_layers[layer]) and all(any(n.startswith(prefix) for _, _, prefix in COMPONENTS)
                         for n in compiled_layers[layer]), "Compiler emitted unexpected implementation classes")
    compiled = compiled_layers["runtime"]
    portable.require(not (set(compiled) & set(original_runtime)), "New component must not replace old classes")
    portable.require(set(compiled_layers["early"]) & set(original) == set(REPLACED_EARLY),
                     "Only the complete explicitly reviewed Amendments implementation may replace baseline classes")
    portable.require(all(sha(original[n]) == digest for n, digest in REPLACED_EARLY.items()),
                     "Reviewed baseline Amendments implementation hash changed")
    binary.update(compiled_layers["early"])
    previous_providers = original[SERVICE].decode().splitlines()
    portable.require(not (set(previous_providers) & set(providers)), "Provider already registered in base")
    portable.require(all(p.replace(".", "/") + ".class" in compiled_layers["early"] for p in providers),
                     "Provider service entry has no own implementation")
    binary[SERVICE] = original[SERVICE].rstrip() + b"\n" + ("\n".join(providers) + "\n").encode()
    sources["src/early/resources/" + SERVICE] = binary[SERVICE]
    runtime.update(compiled)
    runtime.update(resources)
    for name in configs:
        config = json.loads(resources[name])
        mixin_prefix = config["package"].replace(".", "/") + "/"
        portable.require(all(mixin_prefix + value.replace(".", "/") + ".class" in compiled
                             for value in config["client"]), "Mixin resource references an absent implementation")
        if config.get("plugin"):
            portable.require(config["plugin"].replace(".", "/") + ".class" in compiled,
                             "Mixin plugin is not part of the own production sources")

    old_metadata = original_runtime[META].decode()
    old_parsed = tomllib.loads(old_metadata)
    portable.require(not ({row["config"] for row in old_parsed.get("mixins", [])} & set(configs)),
                     "New mixin already registered")
    portable.require(not ({m["modId"] for m in old_parsed["mods"]} & {m["modId"] for m in fragment["mods"]}),
                     "Lifecycle mod already exists in base")
    metadata = old_metadata + '\n\n' + metadata_fragment.decode() + ''.join(
        '\n\n[[mixins]]\nconfig="' + name + '"\n' for name in configs)
    parsed = tomllib.loads(metadata)
    portable.require(parsed["mods"] == old_parsed["mods"] + fragment["mods"]
                     and parsed["dependencies"] == old_parsed["dependencies"] | fragment["dependencies"],
                     "Existing runtime mod metadata or dependency boundary changed")
    portable.require(parsed["mixins"] == old_parsed.get("mixins", []) + [{"config": name} for name in configs],
                     "Mixin registration changed outside own additions")
    runtime[META] = metadata.encode()
    sources["src/runtime/resources/" + META] = runtime[META]
    for name, raw in resources.items():
        path = "src/runtime/resources/" + name
        portable.require(path not in sources, "New own resource collides with a base source")
        sources[path] = raw
    notice = "META-INF/NOTICE-ReForging-1.0.10.txt"
    runtime[notice] = ("Own MIT-licensed ReForging material recipe viewer and lifecycle integration. "
                       "Client recipe queries use the pack's explicit material groups to expose existing manufacturing routes. "
                       "Guarded native catalog synchronization and visible-recipe lookups preserve current routes after reload. "
                       "Reviewed native cooking, crafting and machine views may be grouped while preserving their actual recipe objects. "
                       "The display comparison ignores reviewed reward XP and processing-time fields; production recipes are unchanged. "
                       "No third-party implementation classes, dependency archives or pack material mapping are bundled by this addition.\n").encode()
    sources["src/runtime/resources/" + notice] = runtime[notice]

    index = json.loads(sources["source-manifest.json"])
    portable.require(index["version"] == BASE_VERSION and index["sourceCount"] == 116,
                     "Unexpected complete base source inventory")
    early_notice = "META-INF/NOTICE-ReForging-Stability-1.0.10.txt"
    binary[early_notice] = ("Own MIT-licensed ReForging compatibility processors for guarded zombie-villager construction, "
                           "parallel renderer registration and client recipe lifecycle. Original dependency archives remain unchanged. "
                           "Private test instrumentation is excluded.\n").encode()
    sources["src/early/resources/" + early_notice] = binary[early_notice]
    for component, layer, path, source in source_rows:
        old_rows = [r for r in index["sources"] if r["archivePath"] == path]
        if path in REPLACED_SOURCES:
            portable.require(component == "amendments-compat" and layer == "early"
                             and sha(original_sources[path]) == REPLACED_SOURCES[path]
                             and len(old_rows) == 1 and old_rows[0]["sha256"] == REPLACED_SOURCES[path],
                             "Replacement source must match the complete reviewed old implementation")
            index["sources"].remove(old_rows[0])
        else:
            portable.require(path not in sources and not old_rows, "Own production source must be new")
        sources[path] = source.read_bytes()
        index["sources"].append({"component": component, "layer": layer, "archivePath": path,
                                 "sha256": sha(sources[path])})
    index["version"] = VERSION
    index["sourceCount"] = len(index["sources"])
    index["components"] = len({row["component"] for row in index["sources"]})
    index["sourceScope"] = (f"Complete own implementation sources for the preserved early providers, "
                            f"{len(parsed['mods'])} runtime mod components, material EMI and stability integrations. "
                            "Original dependency archives and the external pack mapping are not included.")
    index["licenses"].append({"layer": "runtime", "path": notice, "sha256": sha(runtime[notice])})
    index["licenses"].append({"layer": "early", "path": early_notice, "sha256": sha(binary[early_notice])})
    index["compatibilityRevision110"] = {
        "status": "BUILT_VALIDATION_SEPARATE", "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "scope": "Material recipe views, worker zombie-villager constructor repair, safe renderer setup, client recipe lifecycle and native catalog reload synchronization; no production recipe changes",
        "existingImplementationClassesUnchangedExcept": sorted(REPLACED_EARLY), "originalModArchivesModified": False,
        "packMaterialMappingBundled": False, "testsRun": False, "nativeAcceptance": "PENDING",
    }
    for row in index["sources"]:
        portable.require(sha(sources[row["archivePath"]]) == row["sha256"], "Source inventory mismatch")
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    sources["BUILD-1.0.10/build_companion110.py"] = Path(__file__).read_bytes()
    readme = SCOPE / "README.md"
    if readme.exists():
        sources["BUILD-1.0.10/README.md"] = readme.read_bytes()

    old_version = ("Implementation-Version: " + BASE_VERSION).encode()
    portable.require(binary[MANIFEST].count(old_version) == 1, "Unexpected binary implementation version")
    binary[MANIFEST] = binary[MANIFEST].replace(old_version, ("Implementation-Version: " + VERSION).encode())
    sources["src/early/resources/" + MANIFEST] = binary[MANIFEST]
    new_runtime_path = f"META-INF/jarjar/reforging-compatibility-runtime-{VERSION}.jar"
    binary[new_runtime_path] = portable.historical_pack(runtime)
    jij["jars"][0]["path"] = new_runtime_path
    jij["jars"][0]["version"] = {"range": f"[{VERSION}]", "artifactVersion": VERSION}
    binary[JIJ] = (json.dumps(jij, indent=2) + "\n").encode()
    sources["src/early/resources/" + JIJ] = binary[JIJ]

    allowed_early = {MANIFEST, JIJ, SERVICE, old_runtime_path, *REPLACED_EARLY}
    portable.require(all(binary.get(n) == raw for n, raw in original.items() if n not in allowed_early),
                     "Existing early production content changed")
    portable.require(all(runtime.get(n) == raw for n, raw in original_runtime.items() if n != META),
                     "Existing runtime implementation or unrelated resource changed")
    allowed_sources = {"source-manifest.json", "src/runtime/resources/" + META,
                       "src/early/resources/" + MANIFEST, "src/early/resources/" + JIJ,
                       "src/early/resources/" + SERVICE, *REPLACED_SOURCES}
    portable.require(all(sources.get(n) == raw for n, raw in original_sources.items() if n not in allowed_sources),
                     "Existing own source or unrelated source resource changed")
    portable.require(not any(n.endswith("material_groups.json") for n in runtime), "Pack material groups must remain external")
    for layer in (binary, runtime, sources):
        portable.require(not any("privateqa" in n.lower() or "PrivateConstructorTrace" in n
                                 or "WorldgenFreezeProbe" in n or "PRIVATE-QA" in n for n in layer),
                         "Private QA content must never enter a production candidate")
    archive = output / (NAME + VERSION + ".jar")
    source_output = output / (NAME + VERSION + "-sources.zip")
    archive.write_bytes(portable.historical_pack(binary))
    source_output.write_bytes(portable.historical_pack(sources))
    paths["compile110"] = classpath
    (output / "classpaths.json").write_text(json.dumps(paths, indent=2) + "\n")
    report = {
        "status": "BUILT_VALIDATION_SEPARATE", "version": VERSION, "binary": str(archive),
        "binarySha256": portable.digest(archive), "sources": str(source_output),
        "sourcesSha256": portable.digest(source_output), "sourceCount": index["sourceCount"],
        "runtimeModCount": len(parsed["mods"]), "compiledClassCount": len(compiled),
        "compiledEarlyClassCount": len(compiled_layers["early"]), "addedProviders": providers,
        "addedMixinConfigurations": configs,
        "runtimeChanges": {n: sha(runtime[n]) for n in sorted(runtime) if original_runtime.get(n) != runtime[n]},
        "preservedEarlyClasses": sum(n.endswith(".class") and n not in REPLACED_EARLY for n in original),
        "preservedRuntimeClasses": sum(n.endswith(".class") for n in original_runtime),
        "reviewedEarlyReplacements": {n: {"beforeSha256": digest, "afterSha256": sha(binary[n])}
                                      for n, digest in REPLACED_EARLY.items()},
        "existingEarlyEntriesByteIdenticalExcept": sorted(allowed_early),
        "existingRuntimeEntriesByteIdenticalExcept": [META],
        "existingSourcesByteIdenticalExcept": sorted(allowed_sources),
        "baseBinarySha256": BASE_BINARY, "baseSourcesSha256": BASE_SOURCES,
        "classpathFile": str(output / "classpaths.json"), "compileClasspathKey": "compile110",
        "compileClasspathEntryCount": len(classpath), "javaHome": str(java_home),
        "testsRun": False, "installed": False, "published": False, "packMaterialMappingBundled": False,
        "notes": "Compilation and archive integrity guards only; behavioral and live EMI validation are separate.",
    }
    (output / "build-report.json").write_text(json.dumps(report, indent=2) + "\n")
    portable.require(portable.digest(jar) == BASE_BINARY and portable.digest(source_zip) == BASE_SOURCES,
                     "Published base artifacts changed")
    return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, required=True)
    parser.add_argument("--archives", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    args = parser.parse_args()
    print(json.dumps(build(args.base_dir.resolve(), args.archives.resolve(), args.output.resolve(),
                           portable.find_java_home(args.java_home)), indent=2))
