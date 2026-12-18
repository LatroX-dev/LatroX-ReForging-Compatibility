#!/usr/bin/env python3
"""Build final numeric Companion 1.0.4 from immutable r2 plus reviewed own release overlays."""
from __future__ import annotations
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import sys
import types
import zipfile

import companion as portable

ROOT = Path(__file__).resolve().parents[2]
SCOPE = Path("installation/release-20261031/companion")
BASE = portable.SCOPE / "bundle-1.0.4-r2"
SERVICE = "META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider"
NEW_PROVIDERS = ["net.latrox.reforging.initsafety.KeyboardInitProvider", "net.latrox.reforging.initsafety.SodiumPromptProvider"]
NEW_ALEX_SHA = "fe0510654f30cb6ecf76ea948d874c92dd8de29424ad27a958f49b13b87fd15d"


def sha(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def unpack(data: bytes) -> dict[str, bytes]:
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        return {name: archive.read(name) for name in archive.namelist() if not name.endswith("/")}


def build(inputs: portable.Inputs, jdk: Path, out: Path) -> dict:
    binary_path = inputs.check(ROOT / BASE / portable.JAR_NAME, portable.EXPECTED_JAR)
    sources_path = inputs.check(ROOT / BASE / portable.SOURCES_NAME, portable.EXPECTED_SOURCES)
    binary, sources = unpack(binary_path.read_bytes()), unpack(sources_path.read_bytes())
    before = dict(binary)
    nested = json.loads(binary["META-INF/jarjar/metadata.json"])["jars"][0]["path"]
    runtime = unpack(binary[nested]); old_runtime = dict(runtime)
    paths = inputs.classpaths(json.loads(inputs.source(BASE / "classpaths.json").read_text()))
    out.mkdir(parents=True)
    portable.json_write(out / "classpaths.json", paths)
    work = out / "build"; work.mkdir()
    baseline_runtime = work / "baseline-runtime.jar"
    baseline_runtime.write_bytes(binary[nested])
    index = json.loads(sources["source-manifest.json"])
    index_rows = {row["archivePath"]: row for row in index["sources"]}
    compiled_by_layer = {}
    for layer, target in (("early", binary), ("runtime", runtime)):
        production = sorted((ROOT / SCOPE / "src" / layer / "java").rglob("*.java"))
        portable.require(len(production) == 2, f"Expected exactly two reviewed {layer} sources")
        classes = work / (layer + "-classes"); classes.mkdir()
        cp = os.pathsep.join(dict.fromkeys(paths["early"] + ([str(baseline_runtime), *paths["runtime"]] if layer == "runtime" else [])))
        portable.java_run(jdk, work, "compile-" + layer, "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp, "-d", classes, *production])
        compiled = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
        portable.require(compiled, f"No {layer} classes generated")
        if layer == "early":
            portable.require(all(n.startswith("net/latrox/reforging/initsafety/") for n in compiled), "Unexpected early classes")
            portable.require(not (compiled.keys() & target.keys()), "New early classes collide with baseline")
        else:
            portable.require(set(compiled) == {
                "net/latrox/reforging/reload/client/AlexReloadMixinPlugin.class",
                "net/latrox/reforging/reload/client/mixin/AlexOctopusColorReloadMixin.class",
            }, "Unexpected runtime classes")
        target.update(compiled); compiled_by_layer[layer] = {n: sha(v) for n, v in compiled.items()}
        for path in production:
            archive = "src/" + path.relative_to(ROOT / SCOPE / "src").as_posix()
            sources[archive] = path.read_bytes()
            if archive in index_rows:
                index_rows[archive]["sha256"] = sha(sources[archive])
            else:
                index["sources"].append({"component": "client-initialization-safety", "layer": layer,
                                         "archivePath": archive, "sha256": sha(sources[archive])})
    services = [s for s in binary[SERVICE].decode().splitlines() if s.strip() and not s.startswith("#")]
    portable.require(len(services) == 21 and not (set(services) & set(NEW_PROVIDERS)), "Unexpected baseline services")
    binary[SERVICE] = ("\n".join(services + NEW_PROVIDERS) + "\n").encode()
    sources["src/early/resources/" + SERVICE] = binary[SERVICE]
    notice = "META-INF/NOTICE-ReForging-1.0.4-Final.txt"
    binary[notice] = ("Own MIT-licensed final 1.0.4 additions: guarded Sodium prompt and early KeyboardHandler initialization; "
                      "reviewed Alex's Mobs 1.3.2 namespace relocation for the unchanged live-atlas reload fix. "
                      "Original third-party archives remain unchanged. Prior r2 classes are retained except for the two explicitly reviewed Alex reload runtime classes.\n").encode()
    sources["src/early/resources/" + notice] = binary[notice]
    index["licenses"].append({"layer": "early", "path": notice, "sha256": sha(binary[notice])})
    index["sourceCount"] = len(index["sources"])
    index["components"] = len({row["component"] for row in index["sources"]})
    index["final104"] = {"baseBinarySha256": portable.EXPECTED_JAR, "baseSourcesSha256": portable.EXPECTED_SOURCES,
                         "newProviders": NEW_PROVIDERS, "runtimeOverlays": compiled_by_layer["runtime"],
                         "upstreamArchivesModified": False}
    sources["source-manifest.json"] = (json.dumps(index, indent=2) + "\n").encode()
    for path in sorted((ROOT / SCOPE / "tests").rglob("*.java")):
        sources["BUILD-1.0.4-FINAL/tests/" + path.name] = path.read_bytes()
    sources["BUILD-1.0.4-FINAL/companion_release.py"] = Path(__file__).read_bytes()
    sources["BUILD-1.0.4-FINAL/companion.py"] = Path(__file__).with_name("companion.py").read_bytes()
    sources["BUILD-1.0.4-FINAL/README.md"] = (ROOT / SCOPE / "README.md").read_bytes()
    for row in index["sources"]:
        portable.require(sha(sources[row["archivePath"]]) == row["sha256"], "Source manifest mismatch")
    portable.require(index["sourceCount"] == 109, "Unexpected source count")
    portable.require(all(binary[n] == v for n, v in before.items() if n not in (SERVICE, nested)), "Unexpected early baseline change")
    portable.require(all(runtime[n] == v for n, v in old_runtime.items() if n not in compiled_by_layer["runtime"]), "Unexpected runtime baseline change")
    binary[nested] = portable.historical_pack(runtime)
    (work / "runtime.jar").write_bytes(binary[nested])
    jar = out / portable.JAR_NAME; jar.write_bytes(portable.historical_pack(binary))
    source = out / portable.SOURCES_NAME; source.write_bytes(portable.historical_pack(sources))
    report = {"status": "BUILT_TARGETED_VALIDATION_PENDING", "version": "1.0.4", "revision": "final",
              "binary": {"path": str(jar), "sha256": portable.digest(jar)},
              "sources": {"path": str(source), "sha256": portable.digest(source)},
              "baseBinarySha256": portable.EXPECTED_JAR, "baseSourcesSha256": portable.EXPECTED_SOURCES,
              "compiled": compiled_by_layer, "providerCount": 23, "sourceCount": index["sourceCount"],
              "allOtherProductionClassesPreserved": True, "profilesModified": False, "published": False}
    portable.json_write(out / "build-report.json", report)
    return report


def validate_targeted(inputs: portable.Inputs, jdk: Path, out: Path, alex: Path) -> dict:
    inputs.check(alex, NEW_ALEX_SHA)
    mc = ROOT / "private/build-libraries/8b38406b2f6593e8-minecraft-client-patched-26.1.2.124.jar"
    sodium = ROOT / "private/build-libraries/c2b5f5974ffbbd55-sodium-net.caffeinemc.sodium-neoforge-0.9.2+mc26.1.2-mod.jar"
    old_alex = ROOT / "private/reference-mods/alexsmobsneoforge-26.1-1.3.1.jar"
    paths = json.loads((out / "classpaths.json").read_text())
    tests = out / "tests"; tests.mkdir()
    classes = tests / "classes"; classes.mkdir()
    jar = out / portable.JAR_NAME; runtime = out / "build/runtime.jar"
    cp = os.pathsep.join([str(jar), str(runtime), *paths["early"]])
    java = sorted((ROOT / SCOPE / "tests").glob("*.java"))
    portable.java_run(jdk, tests, "compile", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp, "-d", classes, *java])
    testcp = os.pathsep.join([str(classes), cp])
    portable.java_run(jdk, tests, "keyboard", "java", ["-Xverify:all", "-ea", "-cp", testcp,
                      "net.latrox.reforging.initsafety.KeyboardInitTests", mc, tests / "keyboard.json", jar])
    portable.java_run(jdk, tests, "sodium", "java", ["-Xverify:all", "-ea", "-cp", testcp, "SodiumPromptTests", sodium])
    portable.java_run(jdk, tests, "alex-relocation", "java", ["-Xverify:all", "-ea", "-cp", testcp, "AlexRelocationTests", old_alex, alex])
    # Exercise the real Mixin implementation against each original namespace on both logical sides.
    archived = unpack((out / portable.SOURCES_NAME).read_bytes())
    mixin = tests / "mixin"; mixin.mkdir()
    mixin_classes = mixin / "classes"; mixin_classes.mkdir()
    java = []
    for name in ("NativeMixinService.java", "NativeProperties.java", "ValidateReloadMixin.java"):
        text = archived["BUILD-1.0.3/tests/" + name].decode()
        if name == "ValidateReloadMixin.java":
            text = portable.replace_once(text, "String name = AlexReloadMixinPlugin.TARGET;", "String name = args[2];")
            text = text.replace("verifyOriginal(original)", "verifyOriginal(name, original)").replace("verifyOriginal(changed)", "verifyOriginal(name, changed)")
        path = mixin / name; path.write_text(text); java.append(path)
    portable.java_run(jdk, mixin, "compile", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp, "-d", mixin_classes, *java])
    service_dir = mixin_classes / "META-INF/services"; service_dir.mkdir(parents=True)
    (service_dir / "org.spongepowered.asm.service.IMixinService").write_text("NativeMixinService\n")
    (service_dir / "org.spongepowered.asm.service.IGlobalPropertyService").write_text("NativeProperties\n")
    # Original Alex jars are exclusive per process. Other runtime libs remain read-only dependencies.
    deps = list(dict.fromkeys([*paths["early"], *paths["runtime"]]))
    deps = [p for p in deps if "alexsmobs" not in Path(p).name.lower() and "reforging-compatibility" not in Path(p).name.lower()]
    for version, original_jar, target in (("1.3.1", old_alex, "com.github.alexthe666.alexsmobs.client.render.OctopusColorRegistry"),
                                          ("1.3.2", alex, "com.github.alexthe668.alexsmobs.client.render.OctopusColorRegistry")):
        nativecp = os.pathsep.join([str(mixin_classes), str(runtime), str(original_jar), str(mc), *deps])
        for side in ("CLIENT", "SERVER"):
            run = mixin / (version + "-" + side); run.mkdir()
            portable.java_run(jdk, run, "transform", "java", ["-Xverify:all", "-cp", nativecp, "ValidateReloadMixin", side, run, target])
    result = {"status": "PASS_TARGETED", "binarySha256": portable.digest(jar), "keyboard": json.loads((tests / "keyboard.json").read_text()),
              "sodium": (tests / "sodium.log").read_text().strip(), "alexRelocation": (tests / "alex-relocation.log").read_text().strip(),
              "nativeMixinTransform": "PASS: Alex 1.3.1 and 1.3.2 CLIENT applied, SERVER unchanged",
              "limitations": "Isolated transformations and native instruction fixtures; live UI/start/reload acceptance remains separate",
              "profilesModified": False}
    portable.json_write(out / "targeted-validation.json", result)
    return result


def validate_discovery(inputs: portable.Inputs, jdk: Path, out: Path, mods: Path, log: Path) -> dict:
    sources = unpack((out / portable.SOURCES_NAME).read_bytes())
    runner = out / "discovery-runner"; (runner / "tests").mkdir(parents=True)
    text = sources["BUILD-1.0.3-R5/tests/NativeBundleDiscoveryR5.java"].decode()
    for before, after in {
        'require(providers.size()==20,"all twenty early providers");': 'require(providers.size()==23,"all twenty-three early providers");',
        'require(processors.size()==21,"all twenty-one native processors (Amendments contributes two): "+processors.size());': 'require(processors.size()==24,"all twenty-four native processors: "+processors.size());',
        'require(runtime.getMixinConfigs().size()==4,"all four mixin configurations");': 'require(runtime.getMixinConfigs().size()==5,"all five mixin configurations");',
    }.items(): text = portable.replace_once(text, before, after)
    (runner / "tests/NativeBundleDiscoveryR5.java").write_text(text)
    (runner / "tests/JerNativeGuardTest.java").write_bytes(sources["BUILD-1.0.3-R5/tests/JerNativeGuardTest.java"])
    text = sources["BUILD-1.0.3-R5/test_metadata_r5.py"].decode()
    replacements = {
        "scope=root/'installation/reload-fixes-20261030';assert out.is_relative_to(scope)": "scope=root/'.local-build';assert out.is_relative_to(scope)",
        'profile=Path(r"C:\\MinecraftDeveloper\\curseforge\\minecraft\\Instances\\LatroX\'s Xtreme Tech ReForging")': "profile=release_mods",
        "test=out/'tests';test.mkdir()": "test=out/'fml-discovery';test.mkdir()",
        "(profile/'mods').glob('*.jar')": "profile.glob('*.jar')",
        "(profile/'mods'/r['fileName'])": "(profile/r['fileName'])",
        "nativeLog=(profile/'logs/latest.log').read_bytes()": "nativeLog=release_log.read_bytes()",
        "jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'": "jdk=release_jdk",
    }
    for before, after in replacements.items(): text = portable.replace_once(text, before, after)
    portable.require(text.count("';'.join") == 3, "Historical classpath anchors changed")
    text = text.replace("';'.join", "release_pathsep.join")
    adapted = runner / "discovery.py"; adapted.write_text(text)
    shim = types.ModuleType("build_bundle")
    shim.unpack, shim.sha, shim.write_json, shim.run = unpack, sha, portable.json_write, portable.java_run
    namespace = {"__name__": "release_discovery", "__file__": str(adapted), "release_mods": mods,
                 "release_log": log, "release_jdk": jdk, "release_pathsep": os.pathsep}
    with portable.temporary_module("build_bundle", shim), portable.script_arguments([str(adapted), "--workspace", str(ROOT), "--candidate", str(out)]):
        exec(compile(text, str(adapted), "exec"), namespace); namespace["main"]()
    result = json.loads((out / "fml-discovery/verification.json").read_text())
    portable.json_write(out / "fml-validation.json", result)
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--java-home")
    parser.add_argument("--alex-jar", type=Path, help="Original native-installed Alex 1.3.2 JAR for targeted validation")
    parser.add_argument("--build-only", action="store_true")
    parser.add_argument("--check-discovery", action="store_true", help="Validate existing candidate against current originals and matching native log")
    parser.add_argument("--mods", type=Path)
    parser.add_argument("--discovery-log", type=Path)
    args = parser.parse_args()
    portable.require(sys.version_info >= (3, 11) and sys.flags.optimize == 0, "Python 3.11+ without -O required")
    out = args.output.resolve()
    portable.require(out.is_relative_to(ROOT / ".local-build") and out != ROOT / ".local-build", "Output must be below .local-build")
    jdk = portable.find_java_home(args.java_home) / "bin"
    inputs = portable.Inputs(ROOT)
    try:
        if args.check_discovery:
            portable.require(out.is_dir() and args.mods is not None and args.discovery_log is not None, "Existing output, --mods and --discovery-log required")
            validate_discovery(inputs, jdk, out, args.mods.resolve(), args.discovery_log.resolve())
        else:
            portable.require(not out.exists(), "Use a fresh output directory")
            portable.require(args.build_only or args.alex_jar is not None, "Provide --alex-jar for targeted validation")
            report = build(inputs, jdk, out)
            result = None if args.build_only else validate_targeted(inputs, jdk, out, args.alex_jar.resolve())
            inputs.unchanged()
            portable.json_write(out / "receipt.json", {"status": "PASS_TARGETED" if result else "BUILT_UNTESTED",
                "build": report, "targetedValidation": result, "checkedImmutableInputs": len(inputs.snapshot),
                "allCheckedInputsUnchanged": True, "fmlDiscovery": "Run --check-discovery after updated originals have a matching native startup log",
                "liveAcceptance": "PENDING_ROOT", "published": False})
            portable.json_write(out / "immutable-inputs.json", inputs.snapshot)
            print(json.dumps(report, indent=2))
    finally:
        inputs.unchanged()


if __name__ == "__main__":
    main()
