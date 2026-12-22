"""Run Java regressions against the verified release JAR."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

import build


CASES = (
    ('1.0.3', 'ReloadUiGateTest'),
    ('1.0.3', 'ColorCacheRegression'),
    ('1.0.24', 'DefaultsSync124OfflineTest'),
    ('1.0.32', 'net.latrox.reforging.snapshots.ChunkSnapshotsTest'),
)
GROWTH = (None, 'OreCaneGrowthTest')
CONDITIONS = ('1.0.32', 'net.latrox.reforging.conditions.Compat132OfflineTest')


def fixtures(mods, target):
    # The archived test selects the first file by prefix. Isolate its three inputs.
    target.mkdir()
    for pattern in ('supplementaries-*-neoforge.jar', 'justenoughbreeding-*.jar', 'refined-types-*.jar'):
        matches = [p for p in mods.glob(pattern) if p.is_file()]
        if len(matches) != 1:
            raise ValueError(f'Expected exactly one {pattern} in {mods}, found {len(matches)}')
        shutil.copyfile(matches[0], target / matches[0].name)


def run(args, temp):
    release = args.release.resolve() / (build.NAME + '.jar')
    if not release.is_file() or build.digest(release.read_bytes()) != build.jar_digest():
        raise ValueError('Missing or mismatched release JAR. Run build.py release first.')
    runtime = temp / 'runtime.jar'
    with zipfile.ZipFile(release) as jar:
        [module] = json.loads(jar.read('META-INF/jarjar/metadata.json'))['jars']
        runtime.write_bytes(jar.read(module['path']))

    cases = CASES
    if args.growth_libs is not None:
        cases += (GROWTH,)
    if args.mods is not None:
        fixtures(args.mods, temp / 'mods')
        cases += (CONDITIONS,)
    archive = build.ROOT / 'archive' / 'builds'
    sources = []
    for version, name in cases:
        root = archive / f'BUILD-{version}' if version else build.ROOT
        sources.append(root / 'tests' / (name.rsplit('.', 1)[-1] + '.java'))
    cp = [release, runtime, *build.libraries(args.libs, temp)]
    classes = temp / 'classes'
    build.compile_java('javac', classes, cp, sources, '-g:none')
    if args.growth_libs is not None:
        cp.extend(build.libraries(args.growth_libs, temp, build.ROOT / 'tests' / 'growth-libraries.json'))
    argfile = temp / 'java.args'
    classpath = os.pathsep.join(map(str, [classes, *cp]))
    argfile.write_text('-ea\n-cp\n' + json.dumps(classpath, ensure_ascii=False), encoding='utf-8')
    for case in cases:
        name = case[1]
        print(f'Running {name}', flush=True)
        extra = [release, temp / 'mods'] if case == CONDITIONS else []
        subprocess.run(['java', '@java.args', name, *extra], cwd=temp, check=True, timeout=60)
    print(f'Passed {len(cases)} Java regression tests.')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--libs', type=Path, action='append', required=True, help='Library directory, repeatable')
    parser.add_argument('--mods', type=Path, help='Also test native conditions with matching mod JARs')
    parser.add_argument('--growth-libs', type=Path, action='append',
                        help='Also test ore cane growth with additional game libraries, repeatable')
    parser.add_argument('--release', type=Path, default=build.ROOT / 'build' / 'release',
                        help='Directory with the compiled release JAR')
    with tempfile.TemporaryDirectory() as temp:
        run(parser.parse_args(), Path(temp))


if __name__ == '__main__':
    main()
