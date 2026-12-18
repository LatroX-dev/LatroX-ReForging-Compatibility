"""Build the reviewed own-code delta over immutable Companion 1.0.3-r5. No profile writes."""
from pathlib import Path
import argparse, hashlib, io, json, subprocess, tomllib, zipfile

BASE_BINARY_SHA = '79ee4f503a132c17f134b23eb5b084086a7b1193bb88cff24a54e05a1fc0e55f'
BASE_SOURCE_SHA = '4a9819ff40b7d3dd0c61027efc0ae08f7dbe90354233c16fed46576a5bc2fde3'
IRIS_HASHES = {
    'early/java/net/latrox/reforging/iris/IrisBridgeTemplate.java': '94293b9084aba43b05cdf9dceeb65b96866a6663037cbe9d5d959230e2c86c28',
    'early/java/net/latrox/reforging/iris/IrisPipelineProvider.java': 'cbef610dd3a3c59252a908ca39171e36c1b5c8aab59abc265789b76fa265df87',
    'early/resources/reforging-iris-template.bin': '8683dbb68064c6d032d71b5c521bee521bfd8ececf03f30f99f75fe919f22a96',
}
def sha(raw): return hashlib.sha256(raw).hexdigest()
def unpack(raw):
    with zipfile.ZipFile(io.BytesIO(raw)) as z:
        names=z.namelist(); assert len(names)==len(set(names)) and z.testzip() is None
        assert all(not n.startswith('/') and '..' not in Path(n).parts for n in names)
        return {n:z.read(n) for n in names if not n.endswith('/')}
def pack(entries):
    out=io.BytesIO()
    with zipfile.ZipFile(out,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=9) as z:
        for name,raw in sorted(entries.items()):
            info=zipfile.ZipInfo(name,(2026,10,31,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED
            info.external_attr=0o100644<<16;z.writestr(info,raw,compresslevel=9)
    return out.getvalue()
def jsonraw(value): return (json.dumps(value,indent=2)+'\n').encode()
def run(jdk,out,name,tool,args):
    argfile=out/(name+'.args');argfile.write_text('\n'.join('"'+str(a).replace('\\','/').replace('"','\\"')+'"' for a in args),encoding='utf8')
    p=subprocess.run([str(jdk/(tool+'.exe')),'@'+str(argfile)],cwd=out,capture_output=True,text=True,encoding='utf8',errors='replace')
    (out/(name+'.log')).write_text(p.stdout+p.stderr,encoding='utf8')
    if p.returncode:raise RuntimeError(name+': '+(p.stdout+p.stderr)[-9000:])
def delta(old,new):
    return {'changed':[n for n in sorted(old.keys()&new.keys()) if old[n]!=new[n]],
            'added':sorted(new.keys()-old.keys()),'removed':sorted(old.keys()-new.keys())}

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workspace',type=Path,required=True);parser.add_argument('--output',type=Path,required=True)
    a=parser.parse_args();root=a.workspace.resolve();scope=root/'installation/gameplay-fixes-20261030';out=a.output.resolve()
    assert out.is_relative_to(scope) and out!=scope and not out.exists(), 'Use a fresh output directory under gameplay-fixes-20261030'
    base=root/'installation/reload-fixes-20261030/bundle-1.0.3-r5-approved'
    raw=(base/'reforging-compatibility-26.1.2-1.0.3.jar').read_bytes();assert sha(raw)==BASE_BINARY_SHA
    srcraw=(base/'reforging-compatibility-26.1.2-1.0.3-sources.zip').read_bytes();assert sha(srcraw)==BASE_SOURCE_SHA
    binary=unpack(raw);sources=unpack(srcraw);oldbinary=dict(binary);oldsources=dict(sources)
    jarjar=json.loads(binary['META-INF/jarjar/metadata.json']);assert len(jarjar['jars'])==1
    nested=jarjar['jars'][0]['path'];runtime=unpack(binary[nested]);oldruntime=dict(runtime)
    iris=scope/'iris-amendments';portal=scope/'thaumaturge/portal-fix'
    handoff=json.loads((iris/'targeted-build.json').read_text());assert handoff['status']=='TARGETED_NATIVE_TESTS_PASSED'
    assert {x['path']:x['sha256'] for x in handoff['overlayFiles']}==IRIS_HASHES
    for name,digest in IRIS_HASHES.items():assert sha((iris/'src'/name).read_bytes())==digest
    portalreport=json.loads((portal/'validation/result.json').read_text());assert portalreport['status']=='PASS_ISOLATED_NATIVE_MIXIN_BOTH_SIDES'
    native=Path(portalreport['nativeJar']);assert sha(native.read_bytes())==portalreport['nativeJarSha256']
    out.mkdir(parents=True);build=out/'build';build.mkdir();jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'
    paths=json.loads((base/'classpaths.json').read_text());(out/'classpaths.json').write_bytes(jsonraw(paths))
    iris_cp=[p for p in json.loads((iris/'classpath.json').read_text()) if Path(p).is_file()]
    ic=build/'iris';ic.mkdir();pc=build/'portal';pc.mkdir()
    run(jdk,build,'compile-iris','javac',['--release','25','-g','-proc:none','-cp',';'.join(iris_cp),'-d',ic,*sorted((iris/'src/early/java').rglob('*.java'))])
    template=(ic/'net/latrox/reforging/iris/IrisBridgeTemplate.class').read_bytes()
    assert sha(template)==IRIS_HASHES['early/resources/reforging-iris-template.bin'], 'Regenerated template differs from reviewed native-tested template'
    expected_iris={'net/latrox/reforging/iris/IrisPipelineProvider.class','net/latrox/reforging/iris/IrisPipelineProvider$Processor.class'}
    compiled={p.relative_to(ic).as_posix():p.read_bytes() for p in ic.rglob('*.class')}
    assert set(compiled)==expected_iris|{'net/latrox/reforging/iris/IrisBridgeTemplate.class'}
    for n in expected_iris:assert n in binary;binary[n]=compiled[n]
    binary['reforging-iris-template.bin']=template
    portal_cp=list(dict.fromkeys([str(native),*[p for p in paths['early']+paths['runtime'] if Path(p).exists()]]))
    run(jdk,build,'compile-portal','javac',['--release','25','-g:none','-proc:none','-cp',';'.join(portal_cp),'-d',pc,*sorted((portal/'src/runtime/java').rglob('*.java'))])
    pclasses={p.relative_to(pc).as_posix():p.read_bytes() for p in pc.rglob('*.class')}
    assert set(pclasses)=={'net/latrox/reforging/encounters/CrimsonPortalMixinPlugin.class','net/latrox/reforging/encounters/mixin/LesserCrimsonPortalMixin.class'}
    assert not (pclasses.keys()&runtime.keys());runtime.update(pclasses)
    mixin='reforging_crimson_encounters.mixins.json';runtime[mixin]=(portal/'src/runtime/resources'/mixin).read_bytes()
    descriptor='META-INF/neoforge.mods.toml';before=runtime[descriptor]
    runtime[descriptor]=before.rstrip()+b'\n\n[[mixins]]\nconfig="reforging_crimson_encounters.mixins.json"\n'
    oldmeta=tomllib.loads(before.decode());newmeta=tomllib.loads(runtime[descriptor].decode())
    oldmeta.setdefault('mixins',[]).append({'config':mixin});assert oldmeta==newmeta
    assert len(newmeta['mods'])==13 and len(newmeta['mixins'])==5
    assert sum(map(len,newmeta['dependencies'].values()))==54
    # Independent runtime component versions and reviewed dependency ranges are retained.
    manifest='META-INF/MANIFEST.MF';assert binary[manifest].count(b'Implementation-Version: 1.0.3')==1
    binary[manifest]=binary[manifest].replace(b'Implementation-Version: 1.0.3',b'Implementation-Version: 1.0.4')
    item=jarjar['jars'][0];assert item['version']=={'range':'[1.0.3]','artifactVersion':'1.0.3'}
    item['version']={'range':'[1.0.4]','artifactVersion':'1.0.4'};newnested=nested.replace('1.0.3.jar','1.0.4.jar');assert newnested!=nested
    item['path']=newnested;binary['META-INF/jarjar/metadata.json']=jsonraw(jarjar)
    notice='META-INF/NOTICE-ReForging-1.0.4.txt'
    binary[notice]=b'LatroX ReForging Compatibility 1.0.4. Own-code changes: guarded Amendments emissive pipeline integration with Iris, and guarded Lesser Crimson Portal proximity, group limit and reinforcement interval. Original third-party archives and all prior component notices are preserved. Greater portals and unrelated mechanics are unchanged. Own implementation remains MIT licensed.\n'
    binary.pop(nested);binary[newnested]=pack(runtime)
    for name in IRIS_HASHES:sources['src/'+name]=(iris/'src'/name).read_bytes()
    for p in sorted((portal/'src').rglob('*')):
        if p.is_file():sources['src/'+p.relative_to(portal/'src').as_posix()]=p.read_bytes()
    for key in [manifest,'META-INF/jarjar/metadata.json',notice]:sources['src/early/resources/'+key]=binary[key]
    sources['src/runtime/resources/'+descriptor]=runtime[descriptor]
    index=json.loads(sources['source-manifest.json']);assert index['version']=='1.0.3' and index['sourceCount']==104
    for row in index['sources']:row['sha256']=sha(sources[row['archivePath']])
    for p in sorted((portal/'src/runtime/java').rglob('*.java')):
        archive='src/runtime/java/'+p.relative_to(portal/'src/runtime/java').as_posix()
        index['sources'].append({'component':'crimson-encounters','layer':'runtime','archivePath':archive,'sha256':sha(sources[archive])})
    index['version']='1.0.4';index['sourceCount']=len(index['sources']);index['components']=len(set(r['component'] for r in index['sources']))
    assert index['sourceCount']==106 and index['components']==35
    index['licenses'].append({'layer':'early','path':notice,'sha256':sha(binary[notice])})
    index['compatibilityRevision104']={'baselineBinarySha256':BASE_BINARY_SHA,'baselineSourcesSha256':BASE_SOURCE_SHA,'irisOverlayHashes':IRIS_HASHES,'newCommonMixin':mixin,'lesserPortalOriginalClassSha256':portalreport['originalTargetClassSha256'],'lesserPortalSettings':{'playerRadius':12,'difficultyCaps':[1,2,3],'summonDelayTicks':[200,399]},'originalThirdPartyArchivesModified':False,'priorRuntimeIdsVersionsDependenciesPreserved':True}
    sources['source-manifest.json']=jsonraw(index)
    for name in ['build_companion_104.py','validate_companion_104.py']:
        sources['BUILD-1.0.4/'+name]=Path(__file__).with_name(name).read_bytes()
    for group,folder in [('portal',portal/'tests'),('iris',iris/'tests')]:
        for p in folder.rglob('*.java'):sources['BUILD-1.0.4/tests/'+group+'/'+p.relative_to(folder).as_posix()]=p.read_bytes()
    sources['BUILD-1.0.4/README.txt']=b'Reproduce with build_companion_104.py --workspace <workspace> --output <fresh directory under installation/gameplay-fixes-20261030>. Requires immutable 1.0.3-r5 archives, reviewed Iris/portal overlays, local native dependencies and JDK25. The builder regenerates all changed production classfiles and the Iris template. Run validate_companion_104.py on the resulting candidate. Tests/stubs are not production files. No profile or original mod archive is modified.\n'
    allowed_early=expected_iris|{manifest,'META-INF/jarjar/metadata.json','reforging-iris-template.bin',nested}
    assert all(binary[n]==v for n,v in oldbinary.items() if n not in allowed_early)
    assert all(runtime[n]==v for n,v in oldruntime.items() if n!=descriptor)
    for row in index['sources']:assert sha(sources[row['archivePath']])==row['sha256']
    for row in index['licenses']:assert sha((binary if row['layer']=='early' else runtime)[row['path']])==row['sha256']
    assert not any(n.endswith(('.jar','.class')) for n in sources)
    assert not any('Validate' in n or '/tests/' in n or n.startswith(('NativeMixinService','NativeProperties')) for n in binary.keys()|runtime.keys())
    jar=out/'reforging-compatibility-26.1.2-1.0.4.jar';src=out/'reforging-compatibility-26.1.2-1.0.4-sources.zip'
    jar.write_bytes(pack(binary));src.write_bytes(pack(sources))
    report={'status':'BUILT_NATIVE_VALIDATION_PENDING','version':'1.0.4','binary':{'path':str(jar),'sha256':sha(jar.read_bytes())},'sources':{'path':str(src),'sha256':sha(src.read_bytes())},'baseBinarySha256':BASE_BINARY_SHA,'baseSourcesSha256':BASE_SOURCE_SHA,'delta':{'early':delta(oldbinary,binary),'runtime':delta(oldruntime,runtime),'sources':delta(oldsources,sources)},'sourceCount':106,'components':35,'sourceComponentCountCorrected':{'baselineRecorded':33,'baselineActual':34,'candidateActual':35},'existingRuntimeModIdsVersionsDependenciesPreserved':True,'existingServicesAndLicensesPreserved':True,'regeneratedIrisTemplateSha256':sha(template),'profilesModified':False,'originalJarsModified':False,'liveAcceptance':'PENDING_ROOT'}
    (out/'build-report.json').write_bytes(jsonraw(report));print(json.dumps({k:report[k] for k in ['status','binary','sources','sourceCount']},indent=2))

if __name__=='__main__':main()
