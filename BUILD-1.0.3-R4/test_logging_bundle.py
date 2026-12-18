"""Verify the complete unpublished r4 bundle without touching a profile."""
from pathlib import Path
import argparse,json,subprocess,shutil,re
from build_bundle import unpack,pack,sha,run,write_json
from build_logging_bundle import BASE_SHA,SOURCES_SHA,PATTERN

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--workspace',type=Path,required=True);parser.add_argument('--candidate',type=Path,required=True)
    a=parser.parse_args();root=a.workspace.resolve();out=a.candidate.resolve();scope=root/'installation/reload-fixes-20261030'
    assert out.is_relative_to(scope)
    report=json.loads((out/'build-report.json').read_text());jar=Path(report['binary']['path']);sourcezip=Path(report['sources']['path'])
    assert sha(jar.read_bytes())==report['binary']['sha256'] and sha(sourcezip.read_bytes())==report['sources']['sha256']
    binary=unpack(jar.read_bytes());sources=unpack(sourcezip.read_bytes());nested=json.loads(binary['META-INF/jarjar/metadata.json'])['jars'][0]['path'];runtime=unpack(binary[nested])
    base=scope/'bundle-1.0.3-r3';prior=unpack((base/'reforging-compatibility-26.1.2-1.0.3.jar').read_bytes());prior_src=unpack((base/'reforging-compatibility-26.1.2-1.0.3-sources.zip').read_bytes());prior_runtime=unpack(prior[nested])
    test=out/'tests';test.mkdir(exist_ok=True);classes=test/'classes';classes.mkdir(exist_ok=True);src=test/'source';src.mkdir(exist_ok=True)
    runtimefile=test/'candidate-runtime.jar';runtimefile.write_bytes(binary[nested])
    paths=json.loads((out/'classpaths.json').read_text());early=paths['early'];game=paths['runtime'];jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'
    java={}
    for n,data in sources.items():
        if n.startswith(('BUILD-1.0.3/tests/','BUILD-1.0.3-R4/tests/')) and n.endswith('.java'):
            name=Path(n).name
            if name in java: assert java[name]==data,name
            java[name]=data
    for n,data in java.items():(src/n).write_bytes(data)
    cp=';'.join(dict.fromkeys([str(jar),str(runtimefile),*early,*game]))
    run(jdk,test,'compile-tests','javac.exe',['--release','25','-g:none','-proc:none','-cp',cp,'-d',classes,*sorted(src.glob('*.java'))])
    nativecp=';'.join([str(classes),*early]);targetcp=';'.join([str(classes),cp])
    for side in ['CLIENT','DEDICATED_SERVER']:
        run(jdk,test,'discovery-'+side.lower(),'java.exe',['-Xverify:all','-cp',nativecp,'NativeBundleDiscovery',jar,test/('sandbox-'+side),test/('discovery-'+side+'.json'),side])
    originals=root/'installation/mod-updates-20261030/before-update/mods';jei=next(originals.glob('jei-*.jar'));emi=next(originals.glob('semi-*.jar'))
    mc=next(p for p in game if Path(p).name=='minecraft-client-patched-26.1.2.124.jar')
    original102=root/'installation/mod-updates-20261030/embers-research/companion-1.0.2/reforging-compatibility-26.1.2-1.0.2.jar'
    run(jdk,test,'provider-parity','java.exe',['-Xverify:all','-cp',nativecp,'NativeBundleParity',original102,jar,mc,originals,test/'parity.json',jei])
    for name,main,args in [('emi-native','EmiSearchNativeTest',[emi]),('emi-thread','ReloadUiGateTest',[]),('atlas-id','NativeAtlasIdRegression',[]),('color-cache','ColorCacheRegression',[])]:
        run(jdk,test,name,'java.exe',['-Xverify:all','-cp',targetcp,main,*args])
    services=classes/'META-INF/services';services.mkdir(parents=True,exist_ok=True)
    (services/'org.spongepowered.asm.service.IMixinService').write_text('NativeMixinService\n');(services/'org.spongepowered.asm.service.IGlobalPropertyService').write_text('NativeProperties\n')
    for side in ['CLIENT','SERVER']:run(jdk,test,'alex-'+side.lower(),'java.exe',['-Xverify:all','-ea','-cp',targetcp,'ValidateReloadMixin',side,test])
    # Only this disposable fixture contains the routing probe. Production archive stays untouched.
    fixture=dict(binary);probe=classes/'net/latrox/reforging/loggingtest/OwnLoggerProbe.class';fixture['net/latrox/reforging/loggingtest/OwnLoggerProbe.class']=probe.read_bytes()
    fixturejar=test/'TEST-ONLY-logging-fixture.jar';fixturejar.write_bytes(pack(fixture))
    launcher=test/'routing-launcher';launcher.mkdir(exist_ok=True);shutil.copyfile(classes/'NativeOwnLoggingTest.class',launcher/'NativeOwnLoggingTest.class')
    routingcp=';'.join([str(launcher),*early]);routing={}
    for label,arg in [('jdk-baseline','BASELINE'),('slf4j-candidate',str(fixturejar))]:
        result=subprocess.run([str(jdk/'java.exe'),'-Xverify:all','-cp',routingcp,'NativeOwnLoggingTest',arg],capture_output=True,text=True,encoding='utf-8',errors='replace');result.check_returncode()
        (test/(label+'.stdout.log')).write_text(result.stdout);(test/(label+'.stderr.log')).write_text(result.stderr);routing[label]=result
    old,new=routing['jdk-baseline'],routing['slf4j-candidate']
    assert 'REFORGING_JDK_INFO_ROUTE_PROBE' in old.stderr and 'REFORGING_JDK_INFO_ROUTE_PROBE' not in old.stdout
    assert 'REFORGING_SLF4J_INFO_ROUTE_PROBE' in new.stdout and 'REFORGING_SLF4J_INFO_ROUTE_PROBE' not in new.stderr
    assert re.search(r'\bWARN\b.*REFORGING_SLF4J_WARN_ROUTE_PROBE',new.stdout+new.stderr)
    assert re.search(r'\bERROR\b.*REFORGING_SLF4J_ERROR_ROUTE_PROBE',new.stdout+new.stderr)
    assert 'java.lang.IllegalStateException: expected regression throwable' in new.stdout+new.stderr
    changed={(r['layer'],r['entry']):r for r in report['changedClasses']};reproduced=[]
    for layer,entries in [('early',binary),('runtime',runtime)]:
        folder=test/('rebuild-'+layer);folder.mkdir(exist_ok=True);files=[]
        for row in report['sourceChanges']:
            n=row['archivePath']
            if not n.startswith('src/'+layer+'/'):continue
            data=sources[n];assert sha(data)==row['sha256'];p=folder/n;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(data);files.append(p)
            expected,count=PATTERN.subn(r'org.slf4j.LoggerFactory.getLogger(\1).info(',prior_src[n].decode('utf-8-sig'));assert count==1 and data==expected.encode()
        target=folder/'classes';target.mkdir(exist_ok=True)
        deps=[str(base/'reforging-compatibility-26.1.2-1.0.3.jar'),str(base/'tests/candidate-runtime.jar'),*paths[layer]]
        run(jdk,test,'source-rebuild-'+layer,'javac.exe',['--release','25','-g:none','-proc:none','-cp',';'.join(deps),'-d',target,*files])
        for p in target.rglob('*.class'):
            n=p.relative_to(target).as_posix()
            if (layer,n) in changed:
                assert p.read_bytes()==entries[n],n;reproduced.append({'layer':layer,'entry':n,'sha256':sha(p.read_bytes())})
    assert len(reproduced)==19
    for n,data in prior.items():
        if n!=nested and ('early',n) not in changed:assert binary[n]==data,n
    for n,data in prior_runtime.items():
        if ('runtime',n) not in changed and not(report['metadataHandoff'] and n=='META-INF/neoforge.mods.toml'):assert runtime[n]==data,n
    assert set(binary)==set(prior) and set(runtime)==set(prior_runtime)
    assert not any('loggingtest' in n for n in binary)
    index=json.loads(sources['source-manifest.json']);assert index['sourceCount']==104
    for row in index['sources']:assert sha(sources[row['archivePath']])==row['sha256']
    result={'status':'PASS_R4_NATIVE_DISCOVERY_TRANSFORMS_ROUTING_AND_19_CLASS_SOURCE_REBUILD_RUNTIME_PENDING','binarySha256':sha(jar.read_bytes()),'sourcesSha256':sha(sourcezip.read_bytes()),'clientDiscovery':json.loads((test/'discovery-CLIENT.json').read_text())['checks'],'serverDiscovery':json.loads((test/'discovery-DEDICATED_SERVER.json').read_text())['checks'],'providerParity':json.loads((test/'parity.json').read_text()),'changedSourceCount':19,'sourceArchiveClassesReproduced':reproduced,'allOtherR3ClassBytesPreserved':True,'nativeNamedLibraryInfoRoutesToStdout':True,'warnErrorAndThrowableRemainVisible':True,'globalFiltersAdded':False,'originalJarsOrProfilesModified':False,'runtimeAcceptance':'PENDING_TEST_COLD_START_AND_REPEATED_RELOAD','testFixtureNeverForDistribution':str(fixturejar)}
    write_json(test/'verification.json',result);print(json.dumps({k:result[k] for k in ['status','binarySha256','sourcesSha256','clientDiscovery','serverDiscovery']},indent=2))

if __name__=='__main__':main()
