"""Reproduce the metadata-only r5 Companion over immutable r4-final; no profiles are modified."""
from pathlib import Path
import argparse,json,tomllib
from build_bundle import unpack,pack,sha,verified_file,write_json

BASE_SHA='863708c4d1054825d899338f3bf4ced15b1b3e0e234d4a1cb173785eede5c2aa'
SOURCE_SHA='65c70a9c91d4578cf487d0a07c204966767c6cd75ec79db248a6e7d62ec1fa01'
OLD='[1.10.1.56]'
NEW='[1.10.1.56,1.11)'

def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--workspace',type=Path,required=True);p.add_argument('--output',type=Path,required=True);a=p.parse_args()
 root=a.workspace.resolve();scope=root/'installation/reload-fixes-20261030';out=a.output.resolve()
 assert out.is_relative_to(scope) and out!=scope and not out.exists()
 base=scope/'bundle-1.0.3-r4-final'
 binary=unpack(verified_file(base/'reforging-compatibility-26.1.2-1.0.3.jar',BASE_SHA))
 sources=unpack(verified_file(base/'reforging-compatibility-26.1.2-1.0.3-sources.zip',SOURCE_SHA))
 oldbinary=dict(binary);oldsources=dict(sources)
 nested=json.loads(binary['META-INF/jarjar/metadata.json'])['jars'][0]['path'];runtime=unpack(binary[nested]);oldruntime=dict(runtime)
 key='META-INF/neoforge.mods.toml';sourcekey='src/runtime/resources/'+key;before=runtime[key]
 assert sources[sourcekey]==before
 oldblock=b'[[dependencies.reforging_viewer_runtime]]\nmodId="jeresources"\ntype="required"\nversionRange="'+OLD.encode()+b'"'
 assert before.count(oldblock)==1
 after=before.replace(oldblock,oldblock.replace(OLD.encode(),NEW.encode()))
 oldparsed=tomllib.loads(before.decode());newparsed=tomllib.loads(after.decode())
 olddep=next(x for x in oldparsed['dependencies']['reforging_viewer_runtime'] if x['modId']=='jeresources')
 assert olddep['versionRange']==OLD;olddep['versionRange']=NEW;assert oldparsed==newparsed
 runtime[key]=after;sources[sourcekey]=after;binary[nested]=pack(runtime)
 index=json.loads(sources['source-manifest.json']);assert index['sourceCount']==104
 index['compatibilityRevision103']['jerMetadataRevision']={'oldRange':OLD,'newRange':NEW,'reason':'Permit JER 1.10 maintenance versions from the proven minimum; existing exact original class SHA guards remain unchanged.'}
 sources['source-manifest.json']=(json.dumps(index,indent=2)+'\n').encode()
 sources['REVISION-1.0.3-JER-RANGE.txt']=(f'Metadata-only r5 over immutable r4-final. JER range {OLD} becomes {NEW}. All implementation sources and all production classes are byte-identical to r4. The two transformed JER classes retain exact SHA-256 guards; changed upstream target classes still fail explicitly for review. Native current dependency and discovery tests are separate from actual game acceptance.\n').encode()
 for name in ['build_metadata_r5.py','test_metadata_r5.py','build_bundle.py']:
  sources['BUILD-1.0.3-R5/'+name]=Path(__file__).with_name(name).read_bytes()
 sources['BUILD-1.0.3-R5/tests/NativeBundleDiscoveryR5.java']=Path(__file__).with_name('tests').joinpath('NativeBundleDiscoveryR5.java').read_bytes()
 sources['BUILD-1.0.3-R5/tests/JerNativeGuardTest.java']=Path(__file__).with_name('tests').joinpath('JerNativeGuardTest.java').read_bytes()
 sources['BUILD-1.0.3-R5/README.txt']=b'Run build_metadata_r5.py --workspace <reviewed workspace> --output <fresh path under installation/reload-fixes-20261030>. Requires immutable r4-final archives and own build_bundle.py ZIP helpers. This revision compiles no classes: every production class and implementation source is preserved. Run test_metadata_r5.py against current installed originals for native dependency/discovery and JER checks. Test files are not included in the production JAR.\n'
 assert set(binary)==set(oldbinary) and set(runtime)==set(oldruntime)
 assert all(binary[n]==v for n,v in oldbinary.items() if n!=nested)
 assert all(runtime[n]==v for n,v in oldruntime.items() if n!=key)
 assert all(sources[n]==v for n,v in oldsources.items() if n not in [sourcekey,'source-manifest.json'])
 assert not any(n.endswith(('.jar','.class')) for n in sources)
 for row in index['sources']:assert sha(sources[row['archivePath']])==row['sha256']
 out.mkdir(parents=True)
 jar=out/'reforging-compatibility-26.1.2-1.0.3.jar';src=out/'reforging-compatibility-26.1.2-1.0.3-sources.zip'
 jar.write_bytes(pack(binary));src.write_bytes(pack(sources))
 write_json(out/'classpaths.json',json.loads((base/'classpaths.json').read_text()))
 result={'status':'BUILT_METADATA_ONLY_NATIVE_DEPENDENCY_CHECK_PENDING','revision':'r5','version':'1.0.3','binary':{'path':str(jar),'sha256':sha(jar.read_bytes())},'sources':{'path':str(src),'sha256':sha(src.read_bytes())},'baseBinarySha256':BASE_SHA,'baseSourcesSha256':SOURCE_SHA,'descriptor':{'beforeSha256':sha(before),'afterSha256':sha(after),'owner':'reforging_viewer_runtime','dependency':'jeresources','oldRange':OLD,'newRange':NEW},'allProductionClassesAndImplementationSourcesPreserved':True,'allOtherResourcesPreserved':True,'profilesModified':False,'actualRuntimeAcceptance':'PENDING_ROOT_TEST'}
 write_json(out/'build-report.json',result);print(json.dumps(result,indent=2))

if __name__=='__main__':main()
