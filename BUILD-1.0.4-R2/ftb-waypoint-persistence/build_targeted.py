"""Compile only the FTB shutdown overlay and its native-bytecode regression; never deploy."""
from pathlib import Path
import hashlib
import json
import os
import subprocess

BASE = Path(__file__).resolve().parent
WORK = BASE.parents[3]
JAVA = WORK / "installation/runtime/jdk-25.0.5.0.2+1/bin"
CLASSPATH = json.loads((WORK / "installation/gameplay-fixes-20261030/bundle-1.0.4-r1/classpaths.json").read_text())["early"]
FTB = Path(r"C:\MinecraftDeveloper\curseforge\minecraft\Instances\LatroX's Xtreme Tech ReForging\mods\ftb-chunks-neoforge-26.1.2.10.jar")
BUILD = BASE / "build"
CLASSES = BUILD / "classes"
TESTS = BUILD / "tests"
for directory in (CLASSES, TESTS):
    directory.mkdir(parents=True, exist_ok=True)
sources = sorted((BASE / "src/early/java").rglob("*.java"))
test_sources = sorted((BASE / "tests").rglob("*.java"))
classpath = os.pathsep.join(CLASSPATH)
commands = [
    [str(JAVA / "javac.exe"), "--release", "25", "-proc:none", "-g:none", "-cp", classpath, "-d", str(CLASSES), *map(str, sources)],
    [str(JAVA / "javac.exe"), "--release", "25", "-proc:none", "-g:none", "-cp", str(CLASSES) + os.pathsep + classpath, "-d", str(TESTS), *map(str, test_sources)],
    [str(JAVA / "java.exe"), "-Xverify:all", "-cp", os.pathsep.join([str(CLASSES), str(TESTS), classpath]), "net.latrox.reforging.ftbwaypoints.NativeWaypointTests", str(FTB), str(BASE / "native-regression.json")],
]
logs = []
for command in commands:
    result = subprocess.run(command, capture_output=True, text=True)
    logs.append(result.stdout + result.stderr)
    (BUILD / "targeted.log").write_text("\n".join(logs), encoding="utf-8")
    if result.returncode:
        print(logs[-1])
        raise SystemExit(result.returncode)
def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()
report = {
    "status": "PASS",
    "mainClass": "net.latrox.reforging.ftbwaypoints.NativeWaypointTests",
    "provider": "net.latrox.reforging.ftbwaypoints.WaypointPersistenceProvider",
    "sourceFiles": [{"path": str(p.relative_to(BASE)), "sha256": sha(p)} for p in sources + test_sources],
    "originalFtbJar": str(FTB), "originalFtbSha256": sha(FTB),
    "compileFlags": ["--release", "25", "-proc:none", "-g:none"],
    "classpath": CLASSPATH, "extraClasspath": [],
    "compiledClasses": [{"path": str(p.relative_to(BASE)), "sha256": sha(p)} for p in sorted(CLASSES.rglob("*.class"))],
    "regression": json.loads((BASE / "native-regression.json").read_text()),
    "deployment": "none",
}
(BASE / "targeted-build.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(logs[-1].strip())
