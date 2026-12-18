#!/usr/bin/env python3
"""Reproduce the private Companion 1.0.4-r2 using immutable historical inputs."""
from __future__ import annotations

import argparse
import contextlib
import hashlib
import io
import json
import os
import platform
from pathlib import Path, PureWindowsPath
import shutil
import subprocess
import sys
import types
import zipfile

sys.dont_write_bytecode = True

SCOPE = Path("installation/gameplay-fixes-20261030")
JAR_NAME = "reforging-compatibility-26.1.2-1.0.4.jar"
SOURCES_NAME = "reforging-compatibility-26.1.2-1.0.4-sources.zip"
EXPECTED_JAR = "56f35caec990fb515cf2b8a68ad32c77ccba74f26878c2ba0ad158b8c9db5911"
EXPECTED_SOURCES = "87329474e1075faf118b70ce1ee5eadc6218ed6e08950eb7fdeb0d49f71f21d6"
PINNED_INPUTS = {
    "HANDOFF-MANIFEST.json": "4d85985d62ca6d01427befd0dc4034536f1875f2d4007930b13ca89859bbeeca",
    "build-library-map.json": "2a9b862245503f0765ef711ee729d463b02d232a6415fbe150d158056818178f",
    str(SCOPE / "build_companion_104_r2.py"): "a5be804da4fec6143faf00dc1bcfa97ffe545611fc2f3c1358e584b1f9865a78",
    str(SCOPE / "build_companion_104.py"): "ec8374902e53db3853758270d2892f016abc9d462ccd4560c359d034c2e3a77b",
    str(SCOPE / "ftb-waypoint-r2-inputs.json"): "14bd65ab7536130f1b83989fb6419136bb714f701b5c324ebf3c1867263cab0b",
}


def digest(path: Path) -> str:
    with path.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def require(condition: bool, message: str) -> None:
    if not condition:
        raise RuntimeError(message)


def replace_once(text: str, before: str, after: str) -> str:
    require(text.count(before) == 1, f"Historical adapter anchor changed: {before!r}")
    return text.replace(before, after)


def json_write(path: Path, data: object) -> None:
    path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")


@contextlib.contextmanager
def script_arguments(args: list[str]):
    previous = sys.argv
    sys.argv = args
    try:
        yield
    finally:
        sys.argv = previous


@contextlib.contextmanager
def temporary_module(name: str, module: types.ModuleType):
    previous = sys.modules.get(name)
    sys.modules[name] = module
    try:
        yield
    finally:
        if previous is None:
            sys.modules.pop(name, None)
        else:
            sys.modules[name] = previous


class Inputs:
    """Resolve only the reviewed handoff's source and dependency files."""

    def __init__(self, root: Path):
        self.root = root
        self.snapshot: dict[str, str] = {}
        for relative, expected in PINNED_INPUTS.items():
            self.check(root / relative, expected)
        self.manifest = {
            row["path"]: row for row in json.loads((root / "HANDOFF-MANIFEST.json").read_text())["files"]
        }
        self.library_map = json.loads((root / "build-library-map.json").read_text())
        self.mapping: dict[str, Path] = {}
        for row in self.library_map["entries"]:
            target = root / row["relativePath"]
            require(target.resolve().is_relative_to(root), "Library escaped workspace")
            self.check(target, row["sha256"])
            key = self.windows_key(row["originalWindowsPath"])
            require(key not in self.mapping, f"Duplicate library-map source: {key}")
            self.mapping[key] = target
        self.omitted = {self.windows_key(row["path"]) for row in self.library_map["omitted"]}
        self.omitted_used: set[str] = set()

    @staticmethod
    def windows_key(path: str) -> str:
        return str(PureWindowsPath(path)).casefold()

    def check(self, path: Path, expected: str) -> Path:
        require(path.is_file(), f"Required input missing: {path}")
        actual = digest(path)
        require(actual == expected, f"Immutable input hash differs: {path}")
        self.snapshot[str(path)] = actual
        return path

    def source(self, relative: Path | str) -> Path:
        relative = Path(relative).as_posix()
        require(relative in self.manifest, f"Source absent from immutable handoff manifest: {relative}")
        return self.check(self.root / relative, self.manifest[relative]["sha256"])

    def resolve(self, old_path: str, *, allow_omitted: bool = False) -> Path | None:
        key = self.windows_key(old_path)
        if key in self.omitted and allow_omitted:
            self.omitted_used.add(key)
            return None
        require(key in self.mapping, f"Unknown Windows library path: {old_path}")
        return self.mapping[key]

    def classpaths(self, old: dict[str, list[str]]) -> dict[str, list[str]]:
        return {
            layer: [str(mapped) for path in paths if (mapped := self.resolve(path, allow_omitted=True))]
            for layer, paths in old.items()
        }

    def unchanged(self) -> None:
        for path, expected in self.snapshot.items():
            require(digest(Path(path)) == expected, f"Input changed during build/check: {path}")


def find_java_home(explicit: str | None) -> Path:
    selected = explicit or os.environ.get("JAVA_HOME")
    candidates = [selected] if selected else []
    if not selected:
        if platform.system() == "Darwin":
            candidates += ["/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home"]
        executable = shutil.which("javac")
        if executable:
            candidates.append(str(Path(executable).resolve().parent.parent))
    suffix = ".exe" if os.name == "nt" else ""
    for candidate in candidates:
        if candidate:
            home = Path(candidate).expanduser().resolve()
            complete = all((home / "bin" / (tool + suffix)).is_file() for tool in ("java", "javac"))
            require(complete or not selected, f"Selected JAVA_HOME lacks java/javac: {home}")
            if complete:
                check = subprocess.run([str(home / "bin" / ("javac" + suffix)), "-version"], capture_output=True, text=True, check=True)
                if check.stdout.strip().startswith("javac 25."):
                    return home
                if selected:
                    raise RuntimeError(f"Selected JAVA_HOME is not JDK 25: {home}")
    raise RuntimeError("JDK 25 not found; supply --java-home or JAVA_HOME")


def java_run(jdk: Path, out: Path, name: str, tool: str, args: list[object]) -> None:
    # Each whole argument is quoted, including classpaths and workspace paths with spaces.
    # Backslashes are normalized only for Java's argument-file escaping on Windows.
    argfile = out / (name + ".args")
    argfile.write_text("\n".join('"' + str(value).replace("\\", "/").replace('"', '\\"') + '"' for value in args), encoding="utf-8")
    executable = tool.removesuffix(".exe") + (".exe" if os.name == "nt" else "")
    env = dict(os.environ)
    env["JAVA_HOME"] = str(jdk.parent)
    result = subprocess.run([str(jdk / executable), "@" + str(argfile)], cwd=out, env=env, capture_output=True, text=True, encoding="utf-8", errors="replace")
    (out / (name + ".log")).write_text(result.stdout + result.stderr, encoding="utf-8")
    require(result.returncode == 0, f"{name} exited {result.returncode}:\n{(result.stdout + result.stderr)[-9000:]}")


def historical_helpers(inputs: Inputs) -> types.ModuleType:
    path = inputs.source(SCOPE / "build_companion_104.py")
    module = types.ModuleType("build_companion_104")
    module.__file__ = str(path)
    exec(compile(path.read_bytes(), str(path), "exec"), module.__dict__)
    module.run = java_run
    module.pack = historical_pack
    return module


def historical_pack(entries: dict[str, bytes]) -> bytes:
    """Preserve the original Windows ZIP headers on every build platform."""
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, (2026, 10, 31, 0, 0, 0))
            info.create_system = 0
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, data, compresslevel=9)
    return output.getvalue()


def build(inputs: Inputs, jdk: Path, out: Path, helpers: types.ModuleType) -> dict:
    """Execute four explicit platform adaptations in memory; archive original sources."""
    scope = inputs.root / SCOPE
    for name in ("classpaths.json", JAR_NAME, SOURCES_NAME):
        inputs.source(SCOPE / "bundle-1.0.4-r1" / name)
    handoff = json.loads(inputs.source(SCOPE / "ftb-waypoint-r2-inputs.json").read_text())
    for row in handoff["files"]:
        inputs.source(SCOPE / "corpse-beam/ftb-waypoint-persistence" / row["path"])
    inputs.source(SCOPE / "validate_companion_104_r2.py")
    path = inputs.source(SCOPE / "build_companion_104_r2.py")
    text = path.read_text()
    text = replace_once(text, "assert out.is_relative_to(scope) and out!=scope and not out.exists(), 'Use a fresh candidate output directory'", "assert out.is_relative_to(root/'.local-build') and out!=root/'.local-build' and not out.exists(), 'Use a fresh .local-build output directory'")
    text = replace_once(text, "paths=json.loads((base/'classpaths.json').read_text())", "paths=portable_classpaths(json.loads((base/'classpaths.json').read_text()))")
    text = replace_once(text, "jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'", "jdk=portable_jdk")
    text = replace_once(text, "';'.join(earlycp)", "portable_pathsep.join(earlycp)")
    namespace = {"__name__": "portable_historical_builder", "__file__": str(path), "portable_classpaths": inputs.classpaths, "portable_jdk": jdk, "portable_pathsep": os.pathsep}
    with temporary_module("build_companion_104", helpers), script_arguments([str(path), "--workspace", str(inputs.root), "--output", str(out)]):
        exec(compile(text, str(path), "exec"), namespace)
        namespace["main"]()
    report = json.loads((out / "build-report.json").read_text())
    require(report["binary"]["sha256"] == EXPECTED_JAR, "New binary differs from verified Windows r2")
    require(report["sources"]["sha256"] == EXPECTED_SOURCES, "Source archive differs from verified Windows r2")
    return report


def validate(inputs: Inputs, jdk: Path, out: Path, helpers: types.ModuleType, discovery_log: Path) -> dict:
    root = inputs.root
    report = json.loads((out / "build-report.json").read_text())
    jar, source_zip = out / JAR_NAME, out / SOURCES_NAME
    require(digest(jar) == EXPECTED_JAR and digest(source_zip) == EXPECTED_SOURCES, "Candidate archive changed")
    sources = helpers.unpack(source_zip.read_bytes())
    handoff = json.loads(sources["BUILD-1.0.4-R2/ftb-waypoint-r2-inputs.json"])
    native = handoff["nativeTest"]
    nativejar = inputs.resolve(native["originalJar"])
    require(nativejar is not None and digest(nativejar) == native["originalJarSha256"], "Original FTB JAR changed")
    tests = out / "tests"
    tests.mkdir()
    ft = tests / "ftb"
    classes = ft / "classes"
    classes.mkdir(parents=True)
    paths = json.loads((out / "classpaths.json").read_text())
    java_sources = []
    for relative in native["sources"]:
        target = ft / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(sources["BUILD-1.0.4-R2/ftb-waypoint-persistence/" + relative])
        java_sources.append(target)
    extras = [str(inputs.resolve(path)) for path in native.get("additionalClasspath", [])]
    cp = os.pathsep.join([str(jar), *paths["early"], *extras])
    java_run(jdk, ft, "compile-native-test", "javac", ["--release", "25", "-g:none", "-proc:none", "-cp", cp, "-d", classes, *java_sources])
    java_run(jdk, ft, "native-waypoint-regression", "java", ["-Xverify:all", "-ea", "-cp", os.pathsep.join([str(classes), cp]), native["mainClass"], nativejar, ft / "native-regression.json", jar])
    waypoint = json.loads((ft / "native-regression.json").read_text())
    require(waypoint["status"] == "PASS" and waypoint["checkCount"] == 34, "Native waypoint checks failed")
    require(Path(waypoint["providerLocation"]).resolve() == jar.resolve(), "Test did not load final candidate provider")

    runner = tests / "discovery-runner"
    (runner / "tests").mkdir(parents=True)
    java_text = sources["BUILD-1.0.3-R5/tests/NativeBundleDiscoveryR5.java"].decode()
    for old, new in {
        'require(providers.size()==20,"all twenty early providers");': 'require(providers.size()==21,"all twenty-one early providers");',
        'require(processors.size()==21,"all twenty-one native processors (Amendments contributes two): "+processors.size());': 'require(processors.size()==22,"all twenty-two native processors (Amendments contributes two): "+processors.size());',
        'require(runtime.getMixinConfigs().size()==4,"all four mixin configurations");': 'require(runtime.getMixinConfigs().size()==5,"all five mixin configurations");',
    }.items():
        java_text = replace_once(java_text, old, new)
    (runner / "tests/NativeBundleDiscoveryR5.java").write_text(java_text, encoding="utf-8")
    (runner / "tests/JerNativeGuardTest.java").write_bytes(sources["BUILD-1.0.3-R5/tests/JerNativeGuardTest.java"])
    text = sources["BUILD-1.0.3-R5/test_metadata_r5.py"].decode()
    text = replace_once(text, "scope=root/'installation/reload-fixes-20261030';assert out.is_relative_to(scope)", "scope=root/'.local-build';assert out.is_relative_to(scope)")
    old_profile = 'profile=Path(r"C:\\MinecraftDeveloper\\curseforge\\minecraft\\Instances\\LatroX\'s Xtreme Tech ReForging")'
    text = replace_once(text, old_profile, "profile=portable_mods")
    text = replace_once(text, "test=out/'tests';test.mkdir()", "test=out/'tests/native-discovery';test.mkdir()")
    text = replace_once(text, "(profile/'mods').glob('*.jar')", "profile.glob('*.jar')")
    text = replace_once(text, "(profile/'mods'/r['fileName'])", "(profile/r['fileName'])")
    text = replace_once(text, "nativeLog=(profile/'logs/latest.log').read_bytes()", "nativeLog=portable_discovery_log.read_bytes()")
    text = replace_once(text, "jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'", "jdk=portable_jdk")
    require(text.count("';'.join") == 3, "Historical FML classpath anchors changed")
    text = text.replace("';'.join", "portable_pathsep.join")
    adapted = runner / "test_metadata_r5_portable.py"
    adapted.write_text(text, encoding="utf-8")
    shim = types.ModuleType("build_bundle")
    shim.unpack, shim.sha, shim.write_json, shim.run = helpers.unpack, helpers.sha, json_write, java_run
    namespace = {"__name__": "portable_fml_harness", "__file__": str(adapted), "portable_mods": root / "private/reference-mods", "portable_discovery_log": discovery_log, "portable_jdk": jdk, "portable_pathsep": os.pathsep}
    with temporary_module("build_bundle", shim), script_arguments([str(adapted), "--workspace", str(root), "--candidate", str(out)]):
        exec(compile(text, str(adapted), "exec"), namespace)
        namespace["main"]()
    discovery = json.loads((tests / "native-discovery/verification.json").read_text())
    require(discovery["nativeClient"]["checks"] == 163 and discovery["nativeServer"]["checks"] == 163, "FML expected check count differs")
    result = {
        "status": "PASS_FINAL_R2_NATIVE_WAYPOINT_AND_FML_DISCOVERY",
        "binarySha256": digest(jar), "sourcesSha256": digest(source_zip),
        "waypointChecks": waypoint["checkCount"], "waypointProviderLoadedFromFinalJar": True,
        "fmlClientChecks": discovery["nativeClient"]["checks"], "fmlServerChecks": discovery["nativeServer"]["checks"],
        "jerChecks": discovery["nativeJERTransformChecks"],
        "earlyProviders": len(discovery["nativeClient"]["earlyProviders"]), "processors": len(discovery["nativeClient"]["processors"]),
        "versionDiscoveryEvidence": {"path": str(discovery_log), "sha256": digest(discovery_log), "kind": "Windows handoff reference log; not evidence of a Mac game launch"},
        "scope": "Isolated native Java/FML checks against original reference archives; no game launch, graphics or QA-world acceptance.",
        "profilesModified": False, "originalJarsModified": False,
    }
    json_write(out / "validation.json", result)
    return result


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--workspace", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--output", type=Path, required=True, help="Fresh path below workspace/.local-build")
    parser.add_argument("--java-home", help="JDK 25 home; otherwise JAVA_HOME or platform lookup")
    parser.add_argument("--build-only", action="store_true")
    args = parser.parse_args()
    require(sys.version_info >= (3, 11), "Python 3.11 or newer required")
    require(sys.flags.optimize == 0, "Run without -O/PYTHONOPTIMIZE; historical build assertions must remain active")
    root = args.workspace.resolve()
    out = args.output.resolve()
    require(out.is_relative_to(root / ".local-build") and out != root / ".local-build", "Output must be below workspace/.local-build")
    require(not out.exists(), "Output already exists; choose a fresh path")
    java_home = find_java_home(args.java_home)
    jdk = java_home / "bin"
    inputs = Inputs(root)
    helpers = historical_helpers(inputs)
    java_version = subprocess.run([str(jdk / ("java.exe" if os.name == "nt" else "java")), "-XshowSettings:properties", "-version"], capture_output=True, text=True, check=True)
    properties = java_version.stdout + java_version.stderr
    if platform.system() == "Darwin" and platform.machine() == "arm64":
        require("os.arch = aarch64" in properties, "Apple Silicon build requires ARM64 Java")
    try:
        report = build(inputs, jdk, out, helpers)
        validation = None
        if not args.build_only:
            evidence = root / SCOPE / "test-run-20261031/session-r2-final.log"
            # Supplementary evidence is pinned separately from the main handoff manifest.
            inputs.check(evidence, "e62eba64fc3c1da4fe1f9615544ad08db83a96ecfb36cf3e4f0392072c413487")
            validation = validate(inputs, jdk, out, helpers, evidence)
        inputs.unchanged()
        receipt = {
            "status": "PASS" if validation else "BUILT_VALIDATION_NOT_RUN",
            "javaHome": str(java_home), "javaProperties": properties,
            "python": sys.version, "platform": platform.platform(),
            "binarySha256": report["binary"]["sha256"], "sourcesSha256": report["sources"]["sha256"],
            "matchesWindowsR2ByteForByte": True,
            "checkedImmutableInputs": len(inputs.snapshot), "allCheckedInputsUnchanged": True,
            "omittedWindowsNativeLibraries": sorted(inputs.omitted_used),
            "validation": validation, "published": False, "profilesModified": False,
        }
        json_write(out / "portable-receipt.json", receipt)
        json_write(out / "immutable-inputs.json", inputs.snapshot)
        print(json.dumps({"status": receipt["status"], "output": str(out), "binarySha256": report["binary"]["sha256"], "sourcesSha256": report["sources"]["sha256"], "checks": {k: validation[k] for k in ("waypointChecks", "fmlClientChecks", "fmlServerChecks", "jerChecks")} if validation else None}, indent=2))
    finally:
        inputs.unchanged()


if __name__ == "__main__":
    main()
