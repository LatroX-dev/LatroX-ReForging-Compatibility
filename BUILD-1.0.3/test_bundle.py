"""Native discovery/parity and source-archive reproduction for isolated Companion 1.0.3."""
from pathlib import Path
import argparse, hashlib, json, sys, zipfile
from build_bundle import unpack, run, sha, write_json, BASE_BINARY_SHA, BASE_SOURCE_SHA, SERVICE

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workspace', type=Path, required=True)
    parser.add_argument('--candidate', type=Path, required=True)
    args = parser.parse_args()
    root, candidate = args.workspace.resolve(), args.candidate.resolve()
    assert candidate.is_relative_to(root / 'installation/reload-fixes-20261030')
    report = json.loads((candidate / 'build-report.json').read_text())
    jar = candidate / 'reforging-compatibility-26.1.2-1.0.3.jar'
    sourcezip = candidate / 'reforging-compatibility-26.1.2-1.0.3-sources.zip'
    assert sha(jar.read_bytes()) == report['binary']['sha256']
    assert sha(sourcezip.read_bytes()) == report['sources']['sha256']
    old = root / 'installation/mod-updates-20261030/embers-research'
    baseline = old / 'companion-1.0.2/reforging-compatibility-26.1.2-1.0.2.jar'
    assert sha(baseline.read_bytes()) == BASE_BINARY_SHA
    classes = json.loads((candidate / 'classpaths.json').read_text())
    early_cp, game_cp = classes['early'], classes['runtime']
    jdk = root / 'installation/runtime/jdk-25.0.5.0.2+1/bin'
    test = candidate / 'tests'; test.mkdir(exist_ok=True)
    output = test / 'classes'; output.mkdir(exist_ok=True)
    binary = unpack(jar.read_bytes()); sources = unpack(sourcezip.read_bytes())
    meta = json.loads(binary['META-INF/jarjar/metadata.json'])
    runtime_raw = binary[meta['jars'][0]['path']]
    runtime_path = test / 'candidate-runtime.jar'; runtime_path.write_bytes(runtime_raw)
    runtime = unpack(runtime_raw)
    tests_source = test / 'source'; tests_source.mkdir(exist_ok=True)
    tests = []
    for name, data in sources.items():
        if name.startswith('BUILD-1.0.3/tests/') and name.endswith('.java'):
            p = tests_source / Path(name).name; p.write_bytes(data); tests.append(p)
    compile_cp = ';'.join(dict.fromkeys([str(jar), str(runtime_path), *early_cp, *game_cp]))
    run(jdk, test, 'compile-tests', 'javac.exe', ['--release','25','-proc:none','-g:none','-cp',compile_cp,'-d',output,*tests])
    native_cp = ';'.join([str(output), *early_cp])
    run(jdk, test, 'discovery', 'java.exe', ['-Xverify:all','-cp',native_cp,'NativeBundleDiscovery',jar,test/'fml-sandbox',test/'discovery-result.json','CLIENT'])
    run(jdk, test, 'discovery-server', 'java.exe', ['-Xverify:all','-cp',native_cp,'NativeBundleDiscovery',jar,test/'fml-server-sandbox',test/'discovery-server-result.json','DEDICATED_SERVER'])
    original_mods = root / 'installation/mod-updates-20261030/before-update/mods'
    patched = next(p for p in game_cp if Path(p).name == 'minecraft-client-patched-26.1.2.124.jar')
    jei = next(original_mods.glob('jei-*.jar'))
    run(jdk, test, 'parity', 'java.exe', ['-Xverify:all','-cp',native_cp,'NativeBundleParity',baseline,jar,patched,original_mods,test/'parity-result.json',jei])
    target_cp = ';'.join(dict.fromkeys([str(output), str(jar), str(runtime_path), *early_cp, *game_cp]))
    emi = next(original_mods.glob('semi-*.jar'))
    run(jdk, test, 'emi-native', 'java.exe', ['-Xverify:all','-cp',target_cp,'EmiSearchNativeTest',emi])
    run(jdk, test, 'emi-thread-gate', 'java.exe', ['-Xverify:all','-cp',target_cp,'ReloadUiGateTest'])
    run(jdk, test, 'color-cache', 'java.exe', ['-Xverify:all','-cp',target_cp,'ColorCacheRegression'])
    run(jdk, test, 'atlas-native-id', 'java.exe', ['-Xverify:all','-cp',target_cp,'NativeAtlasIdRegression'])
    services = output / 'META-INF/services'; services.mkdir(parents=True, exist_ok=True)
    (services/'org.spongepowered.asm.service.IMixinService').write_text('NativeMixinService\n')
    (services/'org.spongepowered.asm.service.IGlobalPropertyService').write_text('NativeProperties\n')
    run(jdk, test, 'alex-client-mixin', 'java.exe', ['-Xverify:all','-ea','-cp',target_cp,'ValidateReloadMixin','CLIENT',test])
    run(jdk, test, 'alex-server-mixin', 'java.exe', ['-Xverify:all','-ea','-cp',target_cp,'ValidateReloadMixin','SERVER',test])

    # Compile the seven new sources from the distributable archive, not staged author files.
    rebuilt = []
    for layer, cp in [('early', early_cp), ('runtime', game_cp)]:
        folder = test / ('source-rebuild-' + layer); folder.mkdir(exist_ok=True)
        source_files = []
        for row in report['inputs']:
            if row['archivePath'].startswith('src/' + layer + '/'):
                raw = sources[row['archivePath']]
                assert sha(raw) == row['sha256']
                p = folder / row['archivePath']; p.parent.mkdir(parents=True, exist_ok=True); p.write_bytes(raw); source_files.append(p)
        classdir = folder / 'classes'; classdir.mkdir(exist_ok=True)
        run(jdk,test,'source-rebuild-'+layer,'javac.exe',['--release','25','-proc:none','-g:none','-cp',';'.join(cp),'-d',classdir,*source_files])
        entries = binary if layer == 'early' else runtime
        for p in classdir.rglob('*.class'):
            name = p.relative_to(classdir).as_posix()
            assert p.read_bytes() == entries[name], f'Non-reproducible {layer} class: {name}'
            rebuilt.append({'layer':layer,'entry':name,'sha256':sha(p.read_bytes())})
    assert len(rebuilt) == 9
    write_json(test/'source-rebuild-result.json',{'status':'PASS_NEW_SOURCE_ARCHIVE_REBUILD','newSources':7,'reproducedClasses':rebuilt,'existingClasses':'Retained byte-identically, not claimed rebuilt'})
    # Archive-level preservation is independent of the code generator's bookkeeping.
    prior = unpack(baseline.read_bytes())
    old_nested = json.loads(prior['META-INF/jarjar/metadata.json'])['jars'][0]['path']
    old_runtime = unpack(prior[old_nested])
    unchanged_outer = [n for n in prior if n not in {SERVICE,'META-INF/MANIFEST.MF','META-INF/jarjar/metadata.json',old_nested}]
    for n in unchanged_outer: assert binary[n] == prior[n], n
    unchanged_runtime = [n for n in old_runtime if n != 'META-INF/neoforge.mods.toml']
    for n in unchanged_runtime: assert runtime[n] == old_runtime[n], n
    assert len(binary[SERVICE].decode().splitlines()) == 20
    assert len(json.loads(runtime['reforging_reload_minimap.mixins.json'])['client']) == 1
    assert set(json.loads(sources['source-manifest.json'])['sources'][i]['archivePath'] for i in range(104)) == {n for n in sources if n.startswith('src/') and n.endswith('.java')}
    # The approved baseline also contains its own reforging/templates class. Only
    # newly added classfiles must belong to the two reviewed own-source additions.
    added_class_names = [n for n in binary if n.endswith('.class') and n not in prior]
    added_class_names += [n for n in runtime if n.endswith('.class') and n not in old_runtime]
    assert len(added_class_names) == 9
    assert all(n.startswith(('net/latrox/reforging/emisearch/', 'net/latrox/reforging/reload/client/')) for n in added_class_names)
    write_json(test/'archive-parity-result.json',{'status':'PASS_ARCHIVE_PRESERVATION','unchangedOuterEntries':len(unchanged_outer),'unchangedRuntimeEntries':len(unchanged_runtime),'newClassCount':9,'allExistingImplementationBytesPreserved':True,'noThirdPartyClassAdded':True})
    result = {'status':'PASS_NATIVE_BUNDLE_DISCOVERY_PARITY_AND_NEW_SOURCE_REBUILD_RUNTIME_PENDING',
        'binarySha256':sha(jar.read_bytes()), 'sourcesSha256':sha(sourcezip.read_bytes()),
        'discovery':json.loads((test/'discovery-result.json').read_text()),
        'serverDiscovery':json.loads((test/'discovery-server-result.json').read_text()),
        'parity':json.loads((test/'parity-result.json').read_text()),
        'newSourcesRebuilt':7,'newClassesReproduced':9,
        'tests':{name:(test/(name+'.log')).read_text().strip() for name in ['emi-native','emi-thread-gate','color-cache','atlas-native-id','alex-client-mixin','alex-server-mixin']},
        'originalArchivesModified':False,'liveProfilesModified':False,
        'remainingAcceptance':'Actual TEST client startup, world opening and repeated resource reloads; no claim that every renderer or third-party mod has been tested.'}
    write_json(test/'verification.json',result)
    print(json.dumps({k:result[k] for k in ['status','binarySha256','sourcesSha256','newSourcesRebuilt','newClassesReproduced']},indent=2))

if __name__ == '__main__': main()
