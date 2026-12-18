"""Validate the final assembled Companion bytes with native isolated harnesses; no profile writes."""
from pathlib import Path
import argparse, json, shutil, subprocess, sys
from build_companion_104 import unpack, sha, jsonraw, run

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--workspace',type=Path,required=True);parser.add_argument('--candidate',type=Path,required=True)
    a=parser.parse_args();root=a.workspace.resolve();out=a.candidate.resolve();scope=root/'installation/gameplay-fixes-20261030'
    assert out.is_relative_to(scope)
    report=json.loads((out/'build-report.json').read_text());jar=Path(report['binary']['path']);src=Path(report['sources']['path'])
    assert sha(jar.read_bytes())==report['binary']['sha256'] and sha(src.read_bytes())==report['sources']['sha256']
    outer=unpack(jar.read_bytes());sources=unpack(src.read_bytes());nested=json.loads(outer['META-INF/jarjar/metadata.json'])['jars'][0]['path']
    tests=out/'tests';tests.mkdir();runtime=tests/'candidate-runtime.jar';runtime.write_bytes(outer[nested])
    jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin';cp=json.loads((out/'classpaths.json').read_text())
    portal=scope/'thaumaturge/portal-fix';pdata=json.loads((portal/'validation/result.json').read_text());native=Path(pdata['nativeJar'])
    assert sha(native.read_bytes())==pdata['nativeJarSha256']
    # Compile only test support. Production classes and mixin JSON are loaded from the assembled nested JAR.
    pt=tests/'portal';pt.mkdir();pc=pt/'classes';pc.mkdir();support=[]
    for name in ['NativeMixinService.java','NativeProperties.java']:
        p=pt/name;p.write_bytes(sources['BUILD-1.0.3/tests/'+name]);support.append(p)
    pcp=list(dict.fromkeys([str(native),*[p for p in cp['early']+cp['runtime'] if Path(p).is_file() and not Path(p).name.startswith('reforging-compatibility-')]]))
    testsrc=[]
    for name,raw in sources.items():
        if name.startswith('BUILD-1.0.4/tests/portal/') and name.endswith('.java'):
            p=pt/Path(name).name;p.write_bytes(raw);testsrc.append(p)
    run(jdk,pt,'compile','javac',['--release','25','-g:none','-proc:none','-cp',';'.join([str(runtime),*pcp]),'-d',pc,*support,*testsrc])
    services=pc/'META-INF/services';services.mkdir(parents=True)
    (services/'org.spongepowered.asm.service.IMixinService').write_text('NativeMixinService\n')
    (services/'org.spongepowered.asm.service.IGlobalPropertyService').write_text('NativeProperties\n')
    prun=';'.join([str(pc),str(runtime),*pcp])
    for side in ['CLIENT','SERVER']:run(jdk,pt,side.lower(),'java',['-Xverify:all','-ea','-cp',prun,'ValidateCrimsonPortal',side,pt])
    data=portal.parent/'overrides/config/paxi/datapacks/reforging-thaumaturge-encounters/data/thaumaturge/thaumaturge/obelisk_site/cult_ritual.json'
    run(jdk,pt,'data-codecs','java',['-Xverify:all','-ea','-cp',prun,'com.leclowndu93150.thaumaturge.content.eldritch.altar.ValidateEncounterData',data])
    # Iris provider is loaded from the assembled outer JAR. The executable helper is the candidate's generated template bytes.
    original_iris=scope/'iris-amendments';it=tests/'iris';it.mkdir();ic=it/'tests/classes';ic.mkdir(parents=True);(it/'build').mkdir()
    helper=ic/'net/latrox/reforging/iris/IrisBridgeTemplate.class';helper.parent.mkdir(parents=True);helper.write_bytes(outer['reforging-iris-template.bin'])
    icp=[p for p in json.loads((original_iris/'classpath.json').read_text()) if Path(p).is_file() and not Path(p).name.startswith('reforging-compatibility-')]
    testsrc=[]
    for name,raw in sources.items():
        prefix='BUILD-1.0.4/tests/iris/'
        if name.startswith(prefix) and name.endswith('.java'):
            p=it/'tests'/name.removeprefix(prefix);p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(raw);testsrc.append(p)
    run(jdk,it,'compile','javac',['--release','25','-g:none','-proc:none','-cp',';'.join([str(ic),str(jar),*icp]),'-d',ic,*testsrc])
    irisjar=next(Path(p) for p in icp if Path(p).name.startswith('iris-neoforge-'))
    upstream=unpack(irisjar.read_bytes())['net/irisshaders/iris/pipeline/IrisPipelines.class']
    assert sha(upstream)=='cfc6ea9ec80f8ec9ae0f6cefaeca1ae62986dc1a984ca4edaea3b8cb4e5a5980'
    (it/'build/IrisPipelines.class').write_bytes(upstream)
    irun=';'.join([str(ic),str(jar),*icp])
    run(jdk,it,'iris-native','java',['-Xverify:all','--enable-native-access=ALL-UNNAMED','-cp',irun,'NativeIrisTests',it])
    run(jdk,it,'amendments-native','java',['-Xverify:all','--enable-native-access=ALL-UNNAMED','-cp',irun,'AmendmentsIrisTest',it])
    # Reuse the accepted r5 FML-discovery/current-original dependency harness. Only expected mixin count and output scope change.
    runner=tests/'discovery-runner';runner.mkdir();(runner/'tests').mkdir()
    text=sources['BUILD-1.0.3-R5/test_metadata_r5.py'].decode()
    old="scope=root/'installation/reload-fixes-20261030';assert out.is_relative_to(scope)"
    assert text.count(old)==1;text=text.replace(old,"scope=root/'installation/gameplay-fixes-20261030';assert out.is_relative_to(scope)")
    assert text.count("test=out/'tests';test.mkdir()") == 1;text=text.replace("test=out/'tests';test.mkdir()","test=out/'tests/native-discovery';test.mkdir()")
    (runner/'test_metadata_r5.py').write_text(text,encoding='utf8')
    (runner/'build_bundle.py').write_bytes(sources['BUILD-1.0.3-R5/build_bundle.py'])
    native_test=sources['BUILD-1.0.3-R5/tests/NativeBundleDiscoveryR5.java'].decode()
    old='require(runtime.getMixinConfigs().size()==4,"all four mixin configurations");'
    assert native_test.count(old)==1
    native_test=native_test.replace(old,'require(runtime.getMixinConfigs().size()==5,"all five mixin configurations");')
    (runner/'tests/NativeBundleDiscoveryR5.java').write_text(native_test,encoding='utf8')
    (runner/'tests/JerNativeGuardTest.java').write_bytes(sources['BUILD-1.0.3-R5/tests/JerNativeGuardTest.java'])
    result=subprocess.run([sys.executable,'-X','utf8','-B',str(runner/'test_metadata_r5.py'),'--workspace',str(root),'--candidate',str(out)],cwd=runner,capture_output=True,text=True,encoding='utf8',errors='replace')
    (tests/'native-discovery.log').write_text(result.stdout+result.stderr,encoding='utf8')
    if result.returncode:raise RuntimeError((result.stdout+result.stderr)[-10000:])
    discovery=json.loads((tests/'native-discovery/verification.json').read_text())
    result={'status':'PASS_ASSEMBLED_NATIVE_TARGETED_TESTS','binarySha256':sha(jar.read_bytes()),'sourcesSha256':sha(src.read_bytes()),'portalClient':(pt/'client.log').read_text(),'portalServer':(pt/'server.log').read_text(),'encounterData':(pt/'data-codecs.log').read_text(),'irisChecks':len(json.loads((it/'tests/results.json').read_text())['checks']),'amendmentsChecks':len(json.loads((it/'tests/amendments-results.json').read_text())['checks']),'fmlClientChecks':discovery['nativeClient']['checks'],'fmlServerChecks':discovery['nativeServer']['checks'],'currentDependencyChecks':discovery['nativeClient']['currentDependencyChecks'],'jerChecks':discovery['nativeJERTransformChecks'],'originalJarsModified':False,'profilesModified':False,'actualGameAcceptance':'PENDING_ROOT','scope':'Actual final candidate classfiles, generated Iris template, native Mixin CLIENT/SERVER transformation, native MC/Iris pipeline APIs, current original dependency ranges and native FML/JarJar discovery. No full game launch or visual acceptance.'}
    (out/'validation.json').write_bytes(jsonraw(result));print(json.dumps({k:v for k,v in result.items() if k not in ['portalClient','portalServer','encounterData']},indent=2))

if __name__=='__main__':main()
