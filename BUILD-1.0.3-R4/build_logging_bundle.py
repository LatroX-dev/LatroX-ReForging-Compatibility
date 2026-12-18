"""Build an isolated unpublished Companion 1.0.3 revision from r3 and reviewed INFO-only overlays."""
from pathlib import Path
import argparse, json, re
from build_bundle import unpack, pack, sha, run, write_json, verified_file

BASE_SHA = '40938dfc4cd37993e610b062b9ac35622c7086f50d9899f68e3adb231cd9bd5e'
SOURCES_SHA = '7d7fd313bf0a55bc5362c26ecbce75f602c64504f706332a25104ccf8add809f'
PATTERN = re.compile(r'System\.getLogger\(("[^"\n]+")\)\.log\(System\.Logger\.Level\.INFO,')

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--workspace',required=True,type=Path)
    parser.add_argument('--output',required=True,type=Path)
    parser.add_argument('--metadata-handoff',type=Path)
    args=parser.parse_args();root=args.workspace.resolve();out=args.output.resolve()
    scope=root/'installation/reload-fixes-20261030'
    assert out.is_relative_to(scope) and out!=scope and not out.exists()
    base=scope/'bundle-1.0.3-r3';logging=scope/'logging'
    binary_path=base/'reforging-compatibility-26.1.2-1.0.3.jar'
    sources_path=base/'reforging-compatibility-26.1.2-1.0.3-sources.zip'
    binary=unpack(verified_file(binary_path,BASE_SHA));sources=unpack(verified_file(sources_path,SOURCES_SHA))
    original_binary=dict(binary);original_sources=dict(sources)
    meta=json.loads(binary['META-INF/jarjar/metadata.json']);nested=meta['jars'][0]['path']
    runtime=unpack(binary[nested]);original_runtime=dict(runtime)
    review=json.loads((logging/'verification.json').read_text())
    assert review['status']=='PASS_EXACT_INFO_BACKEND_ONLY_DELTA_NATIVE_JPMS_ROUTING_RUNTIME_PENDING'
    assert review['baseSourceSha256']==SOURCES_SHA and review['changedFiles']==19 and review['changedSites']==19
    updates={}
    for row in review['sources']:
        name=row['archivePath'];old=verified_file(Path(row['path']),row['sha256'])
        assert sha(sources[name])==row['originalSha256']
        expected,count=PATTERN.subn(r'org.slf4j.LoggerFactory.getLogger(\1).info(',sources[name].decode('utf-8-sig'))
        assert count==1 and old==expected.encode(),name
        assert row['levelBefore']==row['levelAfter']=='INFO'
        updates[name]=old
    assert len(updates)==19 and sum(n.startswith('src/early/') for n in updates)==17
    metadata_evidence=None
    if args.metadata_handoff:
        # Optional native update pins must arrive as a separately reviewed exact delta.
        handoff=json.loads(args.metadata_handoff.read_text())
        assert handoff['status']=='PASS_REVIEWED_COMPANION_METADATA_DELTA'
        descriptor=runtime['META-INF/neoforge.mods.toml']
        assert sha(descriptor)==handoff['beforeSha256']
        for row in handoff['replacements']:
            old,new=row['before'].encode(),row['after'].encode()
            assert descriptor.count(old)==row['expectedCount']
            descriptor=descriptor.replace(old,new)
        assert sha(descriptor)==handoff['afterSha256']
        runtime['META-INF/neoforge.mods.toml']=descriptor
        sources['src/runtime/resources/META-INF/neoforge.mods.toml']=descriptor
        metadata_evidence={'path':str(args.metadata_handoff.resolve()),'sha256':sha(args.metadata_handoff.read_bytes())}
    out.mkdir(parents=True);tree=out/'source';tree.mkdir()
    for n,data in updates.items():
        p=tree/n;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(data)
    runtime_base=out/'base-runtime.jar';runtime_base.write_bytes(binary[nested])
    classpaths=json.loads((base/'classpaths.json').read_text())
    jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'
    expected_classes={(r['layer'],r['archivePath']):r['sha256'] for r in review['compiledFiles']}
    logger_allowlist=json.loads(Path(__file__).with_name('logger-class-allowlist.json').read_text())
    logger_classes=set(logger_allowlist['classes']);assert len(logger_classes)==19
    compiled=[];changes=[]
    for layer,entries in [('early',binary),('runtime',runtime)]:
        classdir=out/(layer+'-classes');classdir.mkdir()
        cp=[str(binary_path),str(runtime_base),*classpaths[layer]]
        java=[tree/n for n in updates if n.startswith('src/'+layer+'/')]
        run(jdk,out,'compile-'+layer,'javac.exe',['--release','25','-proc:none','-g:none','-cp',';'.join(cp),'-d',classdir,*java])
        for p in sorted(classdir.rglob('*.class')):
            n=p.relative_to(classdir).as_posix();data=p.read_bytes()
            assert (layer,n) in expected_classes and sha(data)==expected_classes[(layer,n)],n
            assert n in entries and n.startswith('net/latrox/reforging/')
            compiled.append({'layer':layer,'entry':n,'sha256':sha(data)})
            if n in logger_classes:
                assert b'org/slf4j/LoggerFactory' in data and b'org/slf4j/LoggerFactory' not in entries[n]
                assert entries[n]!=data
                changes.append({'layer':layer,'entry':n,'beforeSha256':sha(entries[n]),'afterSha256':sha(data)})
                entries[n]=data
            else:
                # Preserve existing outer/record/synthetic classes even where javac
                # changes nonsemantic metadata while recompiling a nested class.
                assert b'org/slf4j/LoggerFactory' not in data
    assert len(compiled)==35 and len(changes)==19,(len(compiled),len(changes))
    binary[nested]=pack(runtime)
    index=json.loads(sources['source-manifest.json']);assert index['sourceCount']==104
    for n,data in updates.items():
        sources[n]=data;row=next(x for x in index['sources'] if x['archivePath']==n);row['sha256']=sha(data)
    index['compatibilityRevision103']['loggingRevision']={'sites':19,'scope':'Only successful own INFO calls use SLF4J instead of JDK System.Logger. Same text, categories, levels, conditions and failures. No log suppression.'}
    index['compatibilityRevision103']['scope']='Ordered EMI reload search update and live-atlas Alexs Mobs color sampling. Earlier fix behavior remains; exactly nineteen own INFO-bearing classes use SLF4J, and all other prior classfiles are preserved.'
    if metadata_evidence:index['compatibilityRevision103']['metadataRevision']={'evidenceSha256':metadata_evidence['sha256']}
    sources['source-manifest.json']=(json.dumps(index,indent=2)+'\n').encode()
    sources['REVISION-1.0.3.txt']=b'1.0.3 adds an exact-guarded EMI reload callsite redirect and a client-only Alexs Mobs texture-ID-safe live-atlas color fix. Existing fix behavior and attribution are preserved. Nineteen own INFO-bearing classes use native SLF4J logging; other prior classfiles stay unchanged. This source collection has104 implementation Java files plus isolated own tests/build sources, with no original mod JARs. Native tests and actual game acceptance are separate.\n'
    sources['REVISION-1.0.3-LOGGING.txt']=b'Unpublished1.0.3 revision: nineteen own successful INFO calls now use native SLF4J routing instead of JDK System.Logger stderr. No levels, texts, conditions, warnings, errors, exception paths, third-party logging or global handlers are altered. The r3 atlas lookup correction and EMI queue semantics remain. This is a delta build over the exact r3 artifact; runtime acceptance is separate.\n'
    sources['BUILD-1.0.3-R4/build_logging_bundle.py']=Path(__file__).read_bytes()
    sources['BUILD-1.0.3-R4/test_logging_bundle.py']=Path(__file__).with_name('test_logging_bundle.py').read_bytes()
    sources['BUILD-1.0.3-R4/build_bundle.py']=Path(__file__).with_name('build_bundle.py').read_bytes()
    sources['BUILD-1.0.3-R4/logger-class-allowlist.json']=Path(__file__).with_name('logger-class-allowlist.json').read_bytes()
    for p in sorted((logging/'tests').glob('*.java')):sources['BUILD-1.0.3-R4/tests/'+p.name]=p.read_bytes()
    sources['BUILD-1.0.3-R4/README.txt']=b'Run build_logging_bundle.py --workspace <reviewed workspace> --output <fresh directory under installation/reload-fixes-20261030>, optionally --metadata-handoff <reviewed exact descriptor delta>. Requires immutable r3 binary/source archives, native JDK25/dependencies and the reviewed logging source overlay. No original dependency JAR is redistributed. All nineteen changed Java files compile in their original layers; other classfiles are retained. Original build entrypoint remains included for the earlier seven-source delta. Test-only logger probes must never enter the production JAR.\n'
    changed_keys={(r['layer'],r['entry']) for r in changes}
    for n,data in original_binary.items():
        if n!=nested and ('early',n) not in changed_keys:assert binary[n]==data,n
    for n,data in original_runtime.items():
        if ('runtime',n) not in changed_keys and not(metadata_evidence and n=='META-INF/neoforge.mods.toml'):assert runtime[n]==data,n
    assert set(binary)==set(original_binary) and set(runtime)==set(original_runtime)
    for n,data in original_sources.items():
        if (n.endswith('.java') and n.startswith('src/') and n not in updates) or 'license' in n.lower() or 'notice' in n.lower():assert sources[n]==data,n
    for row in index['sources']:assert sha(sources[row['archivePath']])==row['sha256']
    assert not any(n.endswith(('.class','.jar')) for n in sources)
    artifact=out/'reforging-compatibility-26.1.2-1.0.3.jar';sourcezip=out/'reforging-compatibility-26.1.2-1.0.3-sources.zip'
    artifact.write_bytes(pack(binary));sourcezip.write_bytes(pack(sources))
    for n,data in sources.items():
        if n.startswith('src/'):
            p=tree/n;p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(data)
    write_json(out/'classpaths.json',classpaths)
    result={'status':'BUILT_INFO_BACKEND_DELTA_NATIVE_REGRESSION_PENDING','version':'1.0.3','revision':'r4','baselineBinarySha256':BASE_SHA,'baselineSourcesSha256':SOURCES_SHA,'binary':{'path':str(artifact),'sha256':sha(artifact.read_bytes())},'sources':{'path':str(sourcezip),'sha256':sha(sourcezip.read_bytes())},'implementationSources':104,'changedSources':19,'compiledClasses':compiled,'changedClasses':changes,'sourceChanges':review['sources'],'metadataHandoff':metadata_evidence,'serviceDescriptorsUnchanged':True,'runtimeModIdsUnchanged':True,'allOtherEntriesUnchanged':True,'noticesUnchanged':True,'thirdPartyLoggingChanged':False,'profilesModified':False,'verificationInput':{'path':str(logging/'verification.json'),'sha256':sha((logging/'verification.json').read_bytes())},'runtimeAcceptance':'PENDING_TEST_COLD_START_AND_RELOAD'}
    write_json(out/'build-report.json',result)
    verified_file(binary_path,BASE_SHA);verified_file(sources_path,SOURCES_SHA)
    print(json.dumps({k:result[k] for k in ['status','binary','sources']},indent=2))

if __name__=='__main__':main()
