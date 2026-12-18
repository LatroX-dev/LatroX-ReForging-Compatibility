#!/usr/bin/env python3
"""Build the quest editor overlay against the published Companion 1.0.11."""
import argparse
import json
import os
from pathlib import Path
import sys
import tempfile

SCOPE = Path(__file__).resolve().parent
ROOT = SCOPE.parents[2]
sys.path.insert(0, str(ROOT / "tools/portable"))
from companion import digest, find_java_home, historical_pack, java_run, json_write, require
from companion_updates_20261101 import sha, unpack

OLD, NEW = "1.0.11", "1.0.12"
STEM = "reforging-compatibility-26.1.2-"
BASE = ROOT / ".local-build/release-0.7.0/companion111-candidate4"
BASE_BINARY = "6b0d78f6830eb3ac9b3a5310c6ca7d6958c7004a8d0875fd269a5bac52de8283"
BASE_SOURCES = "9c5ed7d6c0456b2e1ed093c3c4abe642d39afa47e4a63b050fe76ce227eeaa13"
OUTPUT = ROOT / ".local-build/next-update-after-0.7.0/companion112-dev1"
MINECRAFT_SHA = "91cbee5434a87fb6ffbc71a24f7449c846f33b9f6f29df7aa3615c709cea45d2"
NEOFORGE_SHA = "6d480a6b83d279b85b8e8069a05528c4f69e9bee6b67e72358efa035ee47cedf"
LIBRARIES = {
    "sponge-mixin-0.17.4+mixin.0.8.7.jar": "1f0ae44db7295f8626f33b1dc0ad7f043d8954a8d6847247875fcc5dfcecc934",
    "loader-11.0.15.jar": "dad0947efdfbc1b09f52c7779c86c3660ed6d385fd5c07b3b649332f6f75a429",
    "jspecify-1.0.0.jar": "1fad6e6be7557781e4d33729d49ae1cdc8fdda6fe477bb0cc68ce351eafdfbab",
    "mergetool-2.0.7-api.jar": "e78f586e085206e3b5699bf0a8de3ee94c59dd34d8cd5b4033e8c58e5ac9c2ec",
    "netty-transport-4.2.7.Final.jar": "aadc6fb05c14fb789368ca3f854721549c72f6c0d81798bbccf9de1bb716892b",
    "netty-common-4.2.7.Final.jar": "2345bc0ed5843fa57aa49eba67529485c3a1d420fcf0429324c8220c7a80e9a6",
    "fastutil-8.5.18.jar": "9094ae67d01d0ad246f886f11ad557fc2e79c72cbf3feed83e1512a8ae90a74a",
    "datafixerupper-9.0.19.jar": "9653a39cf5c4853cc98628d902dcb23ffeb2755122ecc563bde38c8f60c0b61e",
}
OVERLAY = "net/latrox/reforging/questlock"
CONFIG = "reforging_questlock.mixins.json"
MODS = "META-INF/neoforge.mods.toml"
MANIFEST = "META-INF/MANIFEST.MF"
JIJ = "META-INF/jarjar/metadata.json"


def verified_archive(path, expected):
    raw = path.read_bytes()
    require(sha(raw) == expected, f"Unexpected published input: {path.name}")
    return unpack(raw)


def json_bytes(value):
    return (json.dumps(value, indent=2) + "\n").encode()


def build(args):
    output = args.output.resolve()
    require(output.is_relative_to(OUTPUT.parent) and not output.exists(), "Use a fresh development output directory")
    binary = verified_archive(args.base_dir / (STEM + OLD + ".jar"), BASE_BINARY)
    sources = verified_archive(args.base_dir / (STEM + OLD + "-sources.zip"), BASE_SOURCES)
    index = json.loads(sources["source-manifest.json"])
    require(index["version"] == OLD and index["sourceCount"] == len(index["sources"]) == 152, "Unexpected baseline sources")
    ji = json.loads(binary[JIJ])
    nested, = ji["jars"]
    old_path = f"META-INF/jarjar/reforging-compatibility-runtime-{OLD}.jar"
    require(nested["path"] == old_path and nested["version"]["artifactVersion"] == OLD, "Unexpected nested runtime")
    runtime = unpack(binary.pop(old_path))
    java = find_java_home(args.java_home) / "bin"
    classpath = [args.minecraft_jar.resolve(), args.neoforge_jar.resolve()]
    require(digest(classpath[0]) == MINECRAFT_SHA, "Unexpected patched Minecraft compile input")
    require(digest(classpath[1]) == NEOFORGE_SHA, "Unexpected NeoForge compile input")
    for name, checksum in LIBRARIES.items():
        path = args.libraries / (checksum[:16] + "-" + name)
        require(digest(path) == checksum, f"Unexpected compile library: {name}")
        classpath.append(path)

    config = (SCOPE / "src/runtime/resources" / CONFIG).read_bytes()
    mixins = json.loads(config)
    required = {OVERLAY + "/QuestAuthoring"}
    required.update(OVERLAY + "/mixin/" + name for name in mixins["mixins"] + mixins["client"])
    java_root = SCOPE / "src/runtime/java"
    files = sorted(java_root.rglob("*.java"))
    require({p.relative_to(java_root).with_suffix("").as_posix() for p in files} == required,
            "Incomplete or unexpected quest editor sources")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix=".companion112-", dir=output.parent) as tmp:
        work = Path(tmp)
        classes = work / "classes"
        classes.mkdir()
        inputs = []
        for path in files:
            name = path.relative_to(SCOPE).as_posix()
            require(path.resolve() == path and name not in sources, f"Unexpected source: {name}")
            sources[name] = path.read_bytes()
            index["sources"].append({"component": "quest-editor-lock", "layer": "runtime", "archivePath": name,
                                     "sha256": sha(sources[name])})
            snap = work / name
            snap.parent.mkdir(parents=True, exist_ok=True)
            snap.write_bytes(sources[name])
            inputs.append(snap)
        java_run(java, work, "compile-quest-editor", "javac", [
            "--release", "25", "-g:none", "-proc:none", "-classpath", os.pathsep.join(map(str, classpath)),
            "-d", classes, *inputs])
        compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
        require({n.removesuffix(".class").split("$", 1)[0] for n in compiled} == required
                and not compiled.keys() & runtime.keys(), "Unexpected compiled output")
        runtime.update(compiled)
        require(CONFIG not in runtime and runtime[MODS] == sources["src/runtime/resources/" + MODS],
                "Unexpected existing runtime metadata")
        runtime[CONFIG] = sources["src/runtime/resources/" + CONFIG] = config
        runtime[MODS] += f'\n[[mixins]]\nconfig="{CONFIG}"\n'.encode()
        sources["src/runtime/resources/" + MODS] = runtime[MODS]

        old_version = f"Implementation-Version: {OLD}\r\n".encode()
        require(binary[MANIFEST].count(old_version) == 1, "Unexpected outer version")
        binary[MANIFEST] = binary[MANIFEST].replace(old_version, f"Implementation-Version: {NEW}\r\n".encode())
        nested["version"] = {"range": f"[{NEW}]", "artifactVersion": NEW}
        nested["path"] = f"META-INF/jarjar/reforging-compatibility-runtime-{NEW}.jar"
        binary[JIJ] = json_bytes(ji)
        binary[nested["path"]] = historical_pack(runtime)
        for name in (MANIFEST, JIJ):
            sources["src/early/resources/" + name] = binary[name]
        index["version"] = NEW
        index["sourceCount"] = len(index["sources"])
        index["components"] = len({row["component"] for row in index["sources"]})
        index["sourceScope"] += " Includes the ReForging quest editor lock."
        sources["source-manifest.json"] = json_bytes(index)
        sources["BUILD-1.0.12/build_companion112.py"] = Path(__file__).read_bytes()
        result = work / "result"
        result.mkdir()
        jar, src = result / (STEM + NEW + ".jar"), result / (STEM + NEW + "-sources.zip")
        jar.write_bytes(historical_pack(binary))
        src.write_bytes(historical_pack(sources))
        report = {"status": "BUILT_DEVELOPMENT", "version": NEW, "baseBinarySha256": BASE_BINARY,
                  "baseSourcesSha256": BASE_SOURCES, "binary": str(output / jar.name), "binarySha256": digest(jar),
                  "sources": str(output / src.name), "sourcesSha256": digest(src), "sourceCount": index["sourceCount"],
                  "addedRuntimeClasses": sorted(compiled), "testsRun": False, "installed": False}
        json_write(result / "build-report.json", report)
        result.rename(output)
        return report


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-dir", type=Path, default=BASE)
    parser.add_argument("--minecraft-jar", type=Path, required=True, help="Patched Minecraft client JAR for 26.1.2.126")
    parser.add_argument("--neoforge-jar", type=Path,
                        default=ROOT / "private/next-update-after-0.6.0/mod-updates/loader-review/neoforge-26.1.2.126-universal.jar")
    parser.add_argument("--libraries", type=Path, default=ROOT / "private/build-libraries")
    parser.add_argument("--java-home")
    parser.add_argument("--output", type=Path, default=OUTPUT)
    print(json.dumps(build(parser.parse_args()), indent=2))
