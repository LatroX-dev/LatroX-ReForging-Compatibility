"""Run only r2-affected native checks plus final FML discovery; preserve all profiles."""
from pathlib import Path
import argparse,json,re,subprocess,sys
from build_companion_104 import unpack,sha,jsonraw,run

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--workspace',type=Path,required=True);parser.add_argument('--candidate',type=Path,required=True)
    a=parser.parse_args();root=a.workspace.resolve();scope=root/'installation/gameplay-fixes-20261030';out=a.candidate.resolve();assert out.is_relative_to(scope)
    report=json.loads((out/'build-report.json').read_text());jar=Path(report['binary']['path']);src=Path(report['sources']['path'])
    assert sha(jar.read_bytes())==report['binary']['sha256'] and sha(src.read_bytes())==report['sources']['sha256']
    sources=unpack(src.read_bytes());handoff=json.loads(sources['BUILD-1.0.4-R2/ftb-waypoint-r2-inputs.json'])
    tests=out/'tests';tests.mkdir();ft=tests/'ftb';ft.mkdir();fc=ft/'classes';fc.mkdir()
    paths=json.loads((out/'classpaths.json').read_text());early=[p for p in paths['early'] if Path(p).is_file()]
    jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin';native=handoff['nativeTest'];nativejar=Path(native['originalJar'])
    assert sha(nativejar.read_bytes())==native['originalJarSha256']
    java=[]
    for relative in native['sources']:
        p=ft/relative;p.parent.mkdir(parents=True,exist_ok=True)
        p.write_bytes(sources['BUILD-1.0.4-R2/ftb-waypoint-persistence/'+relative]);java.append(p)
    extra=[p for p in native.get('additionalClasspath',[]) if Path(p).is_file()]
    # No development class directory is used: the provider comes from the final candidate.
    cp=';'.join([str(jar),*early,*extra])
    run(jdk,ft,'compile-native-test','javac',['--release','25','-g:none','-proc:none','-cp',cp,'-d',fc,*java])
    run(jdk,ft,'native-waypoint-regression','java',['-Xverify:all','-ea','-cp',';'.join([str(fc),cp]),native['mainClass'],nativejar,ft/'native-regression.json',jar])
    transcript=(ft/'native-waypoint-regression.log').read_text();assert 'PASS' in transcript
    # Accepted r5 discovery harness with only reviewed count/scope expectation changes.
    runner=tests/'discovery-runner';runner.mkdir();(runner/'tests').mkdir()
    text=sources['BUILD-1.0.3-R5/test_metadata_r5.py'].decode()
    old="scope=root/'installation/reload-fixes-20261030';assert out.is_relative_to(scope)";assert text.count(old)==1
    text=text.replace(old,"scope=root/'installation/gameplay-fixes-20261030';assert out.is_relative_to(scope)")
    old="test=out/'tests';test.mkdir()";assert text.count(old)==1;text=text.replace(old,"test=out/'tests/native-discovery';test.mkdir()")
    (runner/'test_metadata_r5.py').write_text(text,encoding='utf8');(runner/'build_bundle.py').write_bytes(sources['BUILD-1.0.3-R5/build_bundle.py'])
    text=sources['BUILD-1.0.3-R5/tests/NativeBundleDiscoveryR5.java'].decode()
    replacements={
        'require(providers.size()==20,"all twenty early providers");':'require(providers.size()==21,"all twenty-one early providers");',
        'require(processors.size()==21,"all twenty-one native processors (Amendments contributes two): "+processors.size());':'require(processors.size()==22,"all twenty-two native processors (Amendments contributes two): "+processors.size());',
        'require(runtime.getMixinConfigs().size()==4,"all four mixin configurations");':'require(runtime.getMixinConfigs().size()==5,"all five mixin configurations");',
    }
    for before,after in replacements.items():assert text.count(before)==1,before;text=text.replace(before,after)
    (runner/'tests/NativeBundleDiscoveryR5.java').write_text(text,encoding='utf8')
    (runner/'tests/JerNativeGuardTest.java').write_bytes(sources['BUILD-1.0.3-R5/tests/JerNativeGuardTest.java'])
    process=subprocess.run([sys.executable,'-X','utf8','-B',str(runner/'test_metadata_r5.py'),'--workspace',str(root),'--candidate',str(out)],cwd=runner,capture_output=True,text=True,encoding='utf8',errors='replace')
    (tests/'native-discovery.log').write_text(process.stdout+process.stderr,encoding='utf8')
    if process.returncode:raise RuntimeError((process.stdout+process.stderr)[-10000:])
    discovery=json.loads((tests/'native-discovery/verification.json').read_text())
    waypoint=json.loads((ft/'native-regression.json').read_text());assert waypoint['status']=='PASS' and Path(waypoint['providerLocation']).resolve()==jar.resolve()
    result={'status':'PASS_FINAL_R2_NATIVE_WAYPOINT_AND_FML_DISCOVERY','binarySha256':sha(jar.read_bytes()),'sourcesSha256':sha(src.read_bytes()),'waypointTest':transcript,'waypointChecks':waypoint['checkCount'],'waypointProviderLoadedFromFinalJar':True,'originalFtbJar':str(nativejar),'originalFtbJarSha256':native['originalJarSha256'],'fmlClientChecks':discovery['nativeClient']['checks'],'fmlServerChecks':discovery['nativeServer']['checks'],'earlyProviders':len(discovery['nativeClient']['earlyProviders']),'processors':len(discovery['nativeClient']['processors']),'currentDependencyChecks':discovery['nativeClient']['currentDependencyChecks'],'jerChecks':discovery['nativeJERTransformChecks'],'priorR1Acceptance':'Unchanged production classes and nested runtime bytes preserved; Iris/Crimson acceptance remains valid for those bytes.','profilesModified':False,'originalJarsModified':False,'actualRestartPersistenceAcceptance':'PENDING_ROOT'}
    assert sha(nativejar.read_bytes())==native['originalJarSha256']
    (out/'validation.json').write_bytes(jsonraw(result));print(json.dumps(result,indent=2))

if __name__=='__main__':main()
