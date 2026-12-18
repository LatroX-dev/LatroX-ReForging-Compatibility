"""Reproducible own-source 1.0.3 delta over the approved, immutable 1.0.2 bundle.

Never modifies a profile or an original mod. Requires the reviewed workspace inputs.
Use a fresh --output directory for each build; existing output is rejected.
"""
from pathlib import Path
import argparse, hashlib, io, json, re, subprocess, zipfile

VERSION = '1.0.3'
BASE_BINARY_SHA = '35beb07be58368f85817eec43cb7fb719fc700d0c7f7d6071ac9dabf3aac0faa'
BASE_SOURCE_SHA = '87db9d1e52ad6570c3072b40c55266f8c6e0894acd57519550816d10232d8da0'
SERVICE = 'META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'
PROVIDER = 'net.latrox.reforging.emisearch.processor.EmiSearchReloadProvider'
MIXIN = 'reforging_reload_minimap.mixins.json'
sha = lambda b: hashlib.sha256(b).hexdigest()

def unpack(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        assert z.testzip() is None
        names = z.namelist()
        assert len(names) == len(set(names))
        assert all(not n.startswith(('/', '\\')) and '..' not in Path(n).parts for n in names)
        return {n: z.read(n) for n in names if not n.endswith('/')}

def pack(entries):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name, data in sorted(entries.items()):
            info = zipfile.ZipInfo(name, (2026, 10, 30, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, data, compresslevel=9)
    return out.getvalue()

def write_json(path, value):
    path.write_text(json.dumps(value, indent=2) + '\n', encoding='utf-8')

def run(jdk, out, name, executable, args):
    argfile = out / (name + '.args')
    argfile.write_text('\n'.join('"' + str(a).replace('\\', '/') + '"' for a in args), encoding='utf-8')
    result = subprocess.run([str(jdk / executable), '@' + str(argfile)], capture_output=True, text=True, encoding='utf-8', errors='replace')
    (out / (name + '.log')).write_text(result.stdout + result.stderr, encoding='utf-8')
    if result.returncode: print(result.stdout + result.stderr)
    result.check_returncode()

def verified_file(path, expected):
    data = path.read_bytes()
    assert sha(data) == expected, f'Input hash mismatch: {path}'
    return data

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workspace', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    root, out = args.workspace.resolve(), args.output.resolve()
    scope = (root / 'installation/reload-fixes-20261030').resolve()
    assert out.is_relative_to(scope) and out != scope, 'Build output must remain inside the isolated reload-fixes tree'
    assert not out.exists(), 'Use a fresh output directory, never overwrite an earlier candidate'
    old = root / 'installation/mod-updates-20261030/embers-research'
    base = old / 'companion-1.0.2'
    base_binary_path = base / 'reforging-compatibility-26.1.2-1.0.2.jar'
    base_source_path = base / 'reforging-compatibility-26.1.2-1.0.2-sources.zip'
    raw = verified_file(base_binary_path, BASE_BINARY_SHA)
    source_raw = verified_file(base_source_path, BASE_SOURCE_SHA)
    original_outer, original_sources = unpack(raw), unpack(source_raw)
    binary, sources = dict(original_outer), dict(original_sources)
    meta = json.loads(binary['META-INF/jarjar/metadata.json'])
    assert len(meta['jars']) == 1
    old_nested = meta['jars'][0]['path']
    original_runtime = unpack(binary[old_nested])
    runtime = dict(original_runtime)
    del binary[old_nested]
    index = json.loads(sources['source-manifest.json'])
    assert index['version'] == '1.0.2' and index['sourceCount'] == 97
    for row in index['sources']:
        assert sha(sources[row['archivePath']]) == row['sha256']

    # Both owners must have completed their native verification before consolidation.
    emi = scope / 'emi'; minimap = scope / 'minimap'
    emi_review = json.loads((emi / 'verification.json').read_text())
    assert emi_review['status'].startswith('PASS_')
    mini_review_path = minimap / 'build/verification.json'
    mini_review = json.loads(mini_review_path.read_text())
    assert mini_review['status'].startswith('PASS ')
    original_inputs = [(Path(emi_review['originalJar']['path']), emi_review['originalJar']['sha256']),
                       (Path(mini_review['originalJar']), mini_review['originalSha256'])]
    for p, expected in original_inputs: verified_file(p, expected)
    updates = {}
    inputs = []
    for component, directory, review in [('emi-search-reload', emi, emi_review), ('alexmobs-reload', minimap, mini_review)]:
        for row in review['sources']:
            p = directory / row['path']
            data = verified_file(p, row['sha256'])
            # Each handoff names a canonical src/{early,runtime}/java archive path.
            relative = row.get('archivePath')
            if relative is None:
                relative = (p.relative_to(directory / 'staged').as_posix() if directory == emi
                    else 'src/runtime/java/' + p.relative_to(directory / 'src').as_posix())
            assert relative.startswith(('src/early/java/', 'src/runtime/java/')) and relative.endswith('.java')
            assert relative not in sources and relative not in updates, f'Unexpected replacement: {relative}'
            updates[relative] = data
            inputs.append({'component': component, 'archivePath': relative, 'sha256': sha(data)})
        for row in review.get('resources', []):
            data = verified_file(directory / row['path'], row['sha256'])
            relative = row.get('archivePath', 'src/runtime/resources/' + Path(row['path']).name)
            assert relative == 'src/runtime/resources/' + MIXIN
            assert MIXIN not in runtime
            runtime[MIXIN] = data
            sources[relative] = data
    assert len(updates) == 7 and MIXIN in runtime
    assert sum(n.startswith('src/early/') for n in updates) == 1
    assert sum(n.startswith('src/runtime/') for n in updates) == 6
    mixin_json = json.loads(runtime[MIXIN])
    assert mixin_json['client'] == ['AlexOctopusColorReloadMixin']
    assert not mixin_json.get('mixins') and not mixin_json.get('server')

    out.mkdir(parents=True)
    source_tree = out / 'source'
    source_tree.mkdir()
    for name, data in updates.items():
        p = source_tree / name; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(data)
    jdk = root / 'installation/runtime/jdk-25.0.5.0.2+1/bin'
    early_cp = json.loads((old / 'companion-1.0.2-work/early-classpath.json').read_text())
    runtime_cp = json.loads((old / 'companion-1.0.2-work/runtime-classpath.json').read_text())
    for p in [*early_cp, *runtime_cp]: assert Path(p).is_file(), f'Missing exact dependency: {p}'
    classpaths = {'early': early_cp, 'runtime': runtime_cp}
    dependency_rows = [{'file': str(p), 'sha256': sha(Path(p).read_bytes())} for p in dict.fromkeys([*early_cp, *runtime_cp])]
    classes_added = []
    for layer, entries in [('early', binary), ('runtime', runtime)]:
        classes = out / (layer + '-classes'); classes.mkdir()
        java = [source_tree / n for n in updates if n.startswith('src/' + layer + '/')]
        run(jdk, out, 'compile-' + layer, 'javac.exe', ['--release', '25', '-proc:none', '-g:none', '-cp', ';'.join(classpaths[layer]), '-d', classes, *java])
        for p in sorted(classes.rglob('*.class')):
            name = p.relative_to(classes).as_posix()
            assert name.startswith('net/latrox/reforging/') and name not in entries
            data = p.read_bytes(); entries[name] = data
            classes_added.append({'layer': layer, 'entry': name, 'sha256': sha(data)})
    assert len(classes_added) == 9, classes_added
    early_packages = {n.rsplit('/', 1)[0] for n in binary if n.endswith('.class')}
    runtime_packages = {n.rsplit('/', 1)[0] for n in runtime if n.endswith('.class')}
    assert not (early_packages & runtime_packages), f'Split packages: {early_packages & runtime_packages}'

    providers = binary[SERVICE].decode().splitlines()
    assert len(providers) == 19 and PROVIDER not in providers
    providers.append(PROVIDER)
    binary[SERVICE] = ('\n'.join(providers) + '\n').encode()
    manifest = binary['META-INF/MANIFEST.MF']
    assert manifest.count(b'Implementation-Version: 1.0.2') == 1
    binary['META-INF/MANIFEST.MF'] = manifest.replace(b'Implementation-Version: 1.0.2', b'Implementation-Version: 1.0.3')
    descriptor = runtime['META-INF/neoforge.mods.toml']
    assert MIXIN.encode() not in descriptor
    runtime['META-INF/neoforge.mods.toml'] = descriptor.rstrip() + ('\n\n[[mixins]]\nconfig="' + MIXIN + '"\n').encode()
    # Internal component IDs/versions and exact dependency ranges remain byte-for-byte unchanged.
    assert runtime['META-INF/neoforge.mods.toml'].startswith(descriptor.rstrip())
    new_nested = 'META-INF/jarjar/reforging-compatibility-runtime-1.0.3.jar'
    meta['jars'][0]['path'] = new_nested
    meta['jars'][0]['version'] = {'range': '[1.0.3]', 'artifactVersion': '1.0.3'}
    binary['META-INF/jarjar/metadata.json'] = (json.dumps(meta, indent=2) + '\n').encode()
    binary[new_nested] = pack(runtime)
    for name in [SERVICE, 'META-INF/MANIFEST.MF', 'META-INF/jarjar/metadata.json']:
        sources['src/early/resources/' + name] = binary[name]
    sources['src/runtime/resources/META-INF/neoforge.mods.toml'] = runtime['META-INF/neoforge.mods.toml']
    for row in inputs:
        sources[row['archivePath']] = updates[row['archivePath']]
        index['sources'].append({'archivePath': row['archivePath'], 'sha256': row['sha256'], 'component': row['component'], 'layer': row['archivePath'].split('/')[1]})
    index.update(version=VERSION, sourceCount=104, components=33,
        sourceScope='Complete own implementation sources for 20 early providers and the 13 preserved runtime mod components. Original dependency archives are not included.')
    index['compatibilityRevision103'] = {'baselineBinarySha256': BASE_BINARY_SHA, 'baselineSourcesSha256': BASE_SOURCE_SHA,
        'newEarlyProvider': PROVIDER, 'newClientMixin': MIXIN,
        'scope': 'Ordered EMI reload search update and live-atlas Alexs Mobs block color sampling. All previous implementation bytes remain unchanged.'}
    sources['source-manifest.json'] = (json.dumps(index, indent=2) + '\n').encode()
    sources['README.txt'] = sources['README.txt'].replace(b'Compatibility1.0.2', b'Compatibility 1.0.3').replace(b'contains97 reviewed Java files', b'contains 104 reviewed implementation Java files, plus isolated own test/build sources')
    sources['REVISION-1.0.3.txt'] = b'1.0.3 adds an exact-guarded EMI reload callsite redirect and a client-only Alexs Mobs live-atlas color fix. All approved 1.0.2 implementation bytes and attribution are preserved. This source archive contains 104 own implementation Java files plus isolated test sources. No original mod JAR is included. See BUILD-1.0.3/README.txt for the delta-build contract and limitations.\n'
    sources['BUILD-1.0.3/README.txt'] = b'This is a reproducible delta build, not a standalone Gradle project. It retains the approved 1.0.2 classfiles and compiles only the seven new implementation sources with JDK 25 (--release 25 -proc:none -g:none), in separate early/runtime layers. Supply the exact approved 1.0.2 binary/source ZIP and external dependencies recorded in dependency-manifest.json; originals are not redistributed. Run build_bundle.py --workspace <reviewed workspace> --output <fresh directory below installation/reload-fixes-20261030>. The reviewed emi/minimap verification manifests and staged files are required workspace inputs. Existing implementation classes are byte-identical, not claimed rebuilt. New source-archive recompilation and native FML discovery are separately verified by test_bundle.py. Real client reload/world QA remains separate.\n'
    # Stable portable dependency identities; machine-local classpaths stay in private build output.
    sources['BUILD-1.0.3/dependency-manifest.json'] = (json.dumps([{'filename': Path(r['file']).name, 'sha256': r['sha256']} for r in dependency_rows], indent=2) + '\n').encode()
    for path in [Path(__file__), Path(__file__).with_name('test_bundle.py')]:
        sources['BUILD-1.0.3/' + path.name] = path.read_bytes()
    for p in sorted(Path(__file__).parent.joinpath('tests').glob('*.java')):
        sources['BUILD-1.0.3/tests/' + p.name] = p.read_bytes()
    for n, data in sources.items():
        if n.startswith('src/'):
            p = source_tree / n; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(data)
    for row in index['sources']: assert sha(sources[row['archivePath']]) == row['sha256']
    assert sum(n.startswith('src/') and n.endswith('.java') for n in sources) == 104
    assert not any(n.endswith(('.jar', '.class')) for n in sources)
    allowed_outer = {SERVICE, 'META-INF/MANIFEST.MF', 'META-INF/jarjar/metadata.json', old_nested}
    for n, data in original_outer.items():
        if n not in allowed_outer: assert binary[n] == data, f'Existing outer entry changed: {n}'
    for n, data in original_runtime.items():
        if n != 'META-INF/neoforge.mods.toml': assert runtime[n] == data, f'Existing runtime entry changed: {n}'
    for n, data in original_sources.items():
        if n.endswith('.java') or 'license' in n.lower() or 'notice' in n.lower(): assert sources[n] == data, f'Existing source/notice changed: {n}'
    artifact = out / 'reforging-compatibility-26.1.2-1.0.3.jar'
    sourcezip = out / 'reforging-compatibility-26.1.2-1.0.3-sources.zip'
    artifact.write_bytes(pack(binary)); sourcezip.write_bytes(pack(sources))
    assert pack(unpack(artifact.read_bytes())) == artifact.read_bytes()
    assert pack(unpack(sourcezip.read_bytes())) == sourcezip.read_bytes()
    write_json(out / 'classpaths.json', classpaths)
    write_json(out / 'dependency-manifest.json', dependency_rows)
    report = {'status': 'BUILT_ISOLATED_NATIVE_TESTS_PENDING', 'version': VERSION,
        'binary': {'path': str(artifact), 'sha256': sha(artifact.read_bytes()), 'bytes': artifact.stat().st_size},
        'sources': {'path': str(sourcezip), 'sha256': sha(sourcezip.read_bytes()), 'bytes': sourcezip.stat().st_size},
        'baselineBinarySha256': BASE_BINARY_SHA, 'baselineSourcesSha256': BASE_SOURCE_SHA,
        'implementationSourceCount': 104, 'newSourceCount': 7, 'newClasses': classes_added,
        'inputs': inputs, 'earlyProviders': providers, 'newMixin': MIXIN,
        'unchangedExistingImplementationBytes': True, 'unchangedExistingImplementationSources': True,
        'unchangedExistingNotices': True, 'originalArchivesModified': False, 'profilesModified': False,
        'builderSha256': sha(Path(__file__).read_bytes()),
        'componentVerification': [{'path': str(p), 'sha256': sha(p.read_bytes())} for p in [emi / 'verification.json', mini_review_path]],
        'originalInputs': [{'path': str(p), 'sha256': expected} for p, expected in original_inputs],
        'runtimeAcceptance': 'PENDING_TEST_INSTANCE_START_AND_REPEATED_RESOURCE_RELOAD'}
    write_json(out / 'build-report.json', report)
    # Recheck immutable parent after every output write.
    verified_file(base_binary_path, BASE_BINARY_SHA); verified_file(base_source_path, BASE_SOURCE_SHA)
    for p, expected in original_inputs: verified_file(p, expected)
    print(json.dumps({k: report[k] for k in ['status', 'binary', 'sources']}, indent=2))

if __name__ == '__main__': main()
