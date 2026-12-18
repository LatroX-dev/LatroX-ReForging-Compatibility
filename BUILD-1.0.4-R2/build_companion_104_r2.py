"""Add the reviewed FTB waypoint persistence provider to immutable 1.0.4-r1; no profile writes."""
from pathlib import Path
import argparse,json
from build_companion_104 import sha,unpack,pack,jsonraw,run,delta

BASE_JAR_SHA='1bbbc9406b7e14a8ee9ce66055e282470adcfcf6b34889f0ea5a9bb1197c9cf2'
BASE_SOURCE_SHA='74406c322d32e40066699dd6266d08001d022d428ec211c4cba9b1474bf5503a'
PROVIDER='net.latrox.reforging.ftbwaypoints.WaypointPersistenceProvider'
SERVICE='META-INF/services/net.neoforged.neoforgespi.transformation.ClassProcessorProvider'

def main():
    parser=argparse.ArgumentParser(description=__doc__);parser.add_argument('--workspace',type=Path,required=True);parser.add_argument('--output',type=Path,required=True)
    a=parser.parse_args();root=a.workspace.resolve();scope=root/'installation/gameplay-fixes-20261030';out=a.output.resolve()
    assert out.is_relative_to(scope) and out!=scope and not out.exists(), 'Use a fresh candidate output directory'
    handoff=json.loads((scope/'ftb-waypoint-r2-inputs.json').read_text());assert handoff['readyForAssembly'] is True
    overlay=scope/'corpse-beam/ftb-waypoint-persistence'
    for row in handoff['files']:
        p=overlay/row['path'];assert p.resolve().is_relative_to(overlay.resolve());assert sha(p.read_bytes())==row['sha256'],row['path']
    base=scope/'bundle-1.0.4-r1';jarraw=(base/'reforging-compatibility-26.1.2-1.0.4.jar').read_bytes();srcraw=(base/'reforging-compatibility-26.1.2-1.0.4-sources.zip').read_bytes()
    assert sha(jarraw)==BASE_JAR_SHA and sha(srcraw)==BASE_SOURCE_SHA
    binary=unpack(jarraw);sources=unpack(srcraw);oldbinary=dict(binary);oldsources=dict(sources)
    nested=json.loads(binary['META-INF/jarjar/metadata.json'])['jars'][0]['path'];runtime=unpack(binary[nested])
    out.mkdir(parents=True);build=out/'build';build.mkdir();classes=build/'classes';classes.mkdir()
    paths=json.loads((base/'classpaths.json').read_text());(out/'classpaths.json').write_bytes(jsonraw(paths))
    jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'
    production=sorted((overlay/'src/early/java').rglob('*.java'));assert len(production)==1 and production[0].name=='WaypointPersistenceProvider.java'
    earlycp=[p for p in paths['early'] if Path(p).is_file()]
    run(jdk,build,'compile-waypoints','javac',['--release','25','-g:none','-proc:none','-cp',';'.join(earlycp),'-d',classes,*production])
    compiled={p.relative_to(classes).as_posix():p.read_bytes() for p in classes.rglob('*.class')}
    assert compiled and all(n.startswith('net/latrox/reforging/ftbwaypoints/') for n in compiled)
    assert PROVIDER.replace('.','/')+'.class' in compiled and not (binary.keys()&compiled.keys());binary.update(compiled)
    assert {n:sha(v) for n,v in compiled.items()}==handoff['compiledProductionHashes'], 'Regenerated provider differs from the native-tested handoff'
    oldproviders=[x.strip() for x in binary[SERVICE].decode().splitlines() if x.strip() and not x.startswith('#')]
    assert len(oldproviders)==20 and PROVIDER not in oldproviders
    binary[SERVICE]=binary[SERVICE].rstrip()+b'\n'+PROVIDER.encode()+b'\n'
    notice='META-INF/NOTICE-ReForging-1.0.4-Waypoint-Persistence.txt'
    binary[notice]=b'Own MIT-licensed addition to LatroX ReForging Compatibility 1.0.4: guarded FTB Chunks client shutdown ordering preserves the existing loaded waypoint state until queued region saves have flushed. Original third-party archives remain untouched. Previous implementation classes, dependency metadata, runtime archive, resources and notices remain byte-identical to the reviewed 1.0.4-r1.\n'
    sources['src/early/resources/'+SERVICE]=binary[SERVICE];sources['src/early/resources/'+notice]=binary[notice]
    index=json.loads(sources['source-manifest.json']);assert index['version']=='1.0.4' and index['sourceCount']==106 and index['components']==35
    for p in production:
        path='src/early/java/'+p.relative_to(overlay/'src/early/java').as_posix();sources[path]=p.read_bytes()
        index['sources'].append({'component':'ftb-waypoint-persistence','layer':'early','archivePath':path,'sha256':sha(sources[path])})
    index['sourceCount']=len(index['sources']);index['components']=len(set(x['component'] for x in index['sources']))
    assert index['sourceCount']==107 and index['components']==36
    index['licenses'].append({'layer':'early','path':notice,'sha256':sha(binary[notice])})
    index['compatibilityRevision104']['waypointPersistenceRevision']={'baseBinarySha256':BASE_JAR_SHA,'baseSourcesSha256':BASE_SOURCE_SHA,'provider':PROVIDER,'guardPolicy':handoff['guardPolicy'],'reviewedInputFiles':handoff['files'],'versionUnchanged':'Unpublished candidate revision within1.0.4; independent runtime component versions preserved.'}
    sources['source-manifest.json']=jsonraw(index)
    for name in ['build_companion_104_r2.py','validate_companion_104_r2.py','build_companion_104.py']:
        sources['BUILD-1.0.4-R2/'+name]=(scope/name).read_bytes()
    sources['BUILD-1.0.4-R2/ftb-waypoint-r2-inputs.json']=(scope/'ftb-waypoint-r2-inputs.json').read_bytes()
    for row in handoff['files']:
        path=row['path']
        if not path.startswith('src/'):
            assert not path.endswith(('.class','.jar'))
            sources['BUILD-1.0.4-R2/ftb-waypoint-persistence/'+path]=(overlay/path).read_bytes()
    sources['BUILD-1.0.4-R2/README.txt']=b'Run build_companion_104_r2.py --workspace <workspace> --output <fresh path under gameplay-fixes-20261030>. Requires immutable1.0.4-r1, locked reviewed FTB waypoint overlay and JDK25/native early libraries. Only new own early provider classes and service/notice entries are added. All pre-existing classfiles, runtime JAR, dependency metadata and resources are preserved. validate_companion_104_r2.py exercises the final candidate provider and native discovery. No profile mutation.\n'
    assert all(binary[n]==v for n,v in oldbinary.items() if n!=SERVICE)
    assert all(sources[n]==v for n,v in oldsources.items() if n not in ['source-manifest.json','src/early/resources/'+SERVICE])
    for row in index['sources']:assert sha(sources[row['archivePath']])==row['sha256']
    for row in index['licenses']:assert sha((binary if row['layer']=='early' else runtime)[row['path']])==row['sha256']
    assert not any(n.endswith(('.jar','.class')) for n in sources)
    assert not any('/tests/' in n or 'Test' in n for n in compiled)
    jar=out/'reforging-compatibility-26.1.2-1.0.4.jar';src=out/'reforging-compatibility-26.1.2-1.0.4-sources.zip'
    jar.write_bytes(pack(binary));src.write_bytes(pack(sources))
    report={'status':'BUILT_TARGETED_NATIVE_VALIDATION_PENDING','version':'1.0.4','revision':'r2','binary':{'path':str(jar),'sha256':sha(jar.read_bytes())},'sources':{'path':str(src),'sha256':sha(src.read_bytes())},'baseBinarySha256':BASE_JAR_SHA,'baseSourcesSha256':BASE_SOURCE_SHA,'delta':{'early':delta(oldbinary,binary),'sources':delta(oldsources,sources)},'newProvider':PROVIDER,'providerCount':21,'sourceCount':107,'components':36,'nestedRuntimeSha256':sha(binary[nested]),'nestedRuntimePreservedByteForByte':True,'allPreExistingProductionClassesPreserved':True,'allPriorServicesPreserved':True,'profilesModified':False,'originalJarsModified':False,'liveAcceptance':'PENDING_ROOT'}
    (out/'build-report.json').write_bytes(jsonraw(report));print(json.dumps({k:report[k] for k in ['status','binary','sources','providerCount']},indent=2))

if __name__=='__main__':main()
