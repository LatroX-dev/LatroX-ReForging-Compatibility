#!/usr/bin/env python3
"""Compile the separate Companion 1.0.14 development overlay; no tests or profile writes."""
from pathlib import Path
import argparse,hashlib,io,json,os,subprocess,sys,zipfile
SCOPE=Path(__file__).resolve().parent
ROOT=SCOPE.parents[2]
VERSION='1.0.14'
BASE=ROOT/'.local-build/release-0.8.0/companion-final'
BINARY_SHA='f16326e85d0c4ac7174aaa577fe0732df2feab72636bf2c7345121c1f4cb257c'
SOURCES_SHA='afcac5e2ebeee2454b2e25cef1823b66071b1ec8a5f89fc0378aad51ef8c5178'
CLASSPATH=ROOT/'.local-build/release-0.6.0/companion110-candidate5/classpaths.json'
CLASSPATH_SHA='1e0a9eedd0c7f137e016abe6c1809b4d7aeaa152f8ac3f07b280ede180aea4de'
SOURCES=(
 'src/early/java/net/latrox/reforging/viewertransform/ViewerCompatProvider.java',
 'src/early/java/net/latrox/reforging/hextalerecipes/HextaleRecipeVisibilityProvider.java',
 'src/early/java/net/latrox/reforging/thaumaddons/ThaumaturgeAddonProvider.java')
CLASSES={
 'net/latrox/reforging/viewertransform/ViewerCompatProvider.class',
 'net/latrox/reforging/viewertransform/ViewerCompatProvider$Processor.class',
 'net/latrox/reforging/hextalerecipes/HextaleRecipeVisibilityProvider.class',
 'net/latrox/reforging/hextalerecipes/HextaleRecipeVisibilityProvider$Processor.class',
 'net/latrox/reforging/thaumaddons/ThaumaturgeAddonProvider.class',
 'net/latrox/reforging/thaumaddons/ThaumaturgeAddonProvider$Call.class',
 'net/latrox/reforging/thaumaddons/ThaumaturgeAddonProvider$Processor.class'}
def sha(b):return hashlib.sha256(b).hexdigest()
def require(v,s):
 if not v:raise RuntimeError(s)
def verified(p,h):
 b=p.read_bytes();require(sha(b)==h,'Changed input: '+p.name);return b
def unpack(b):
 with zipfile.ZipFile(io.BytesIO(b)) as z:return {n:z.read(n) for n in z.namelist() if not n.endswith('/')}
def pack(rows):
 o=io.BytesIO()
 with zipfile.ZipFile(o,'w',zipfile.ZIP_DEFLATED,compresslevel=9) as z:
  for n,b in sorted(rows.items()):
   info=zipfile.ZipInfo(n,(2026,10,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;info.external_attr=0o644<<16
   z.writestr(info,b)
 return o.getvalue()
def jb(x):return (json.dumps(x,indent=2,ensure_ascii=False)+'\n').encode()
def main():
 ap=argparse.ArgumentParser(description=__doc__);ap.add_argument('--output',type=Path,required=True);ap.add_argument('--java-home',type=Path,required=True);ap.add_argument('--libraries',type=Path,default=ROOT/'private/build-libraries');a=ap.parse_args()
 out=a.output.resolve();require(out.is_relative_to(ROOT/'.local-build') and not out.exists(),'Output must be a new .local-build directory')
 binary=unpack(verified(BASE/'reforging-compatibility-26.1.2-1.0.13.jar',BINARY_SHA));previous=dict(binary)
 sources=unpack(verified(BASE/'reforging-compatibility-26.1.2-1.0.13-sources.zip',SOURCES_SHA))
 cp=json.loads(verified(CLASSPATH,CLASSPATH_SHA))['early'];known=json.loads(sources['BUILD-1.0.13/compile-inputs.json']);inputs={}
 cp=[a.libraries.resolve()/Path(p).name for p in cp]
 for p in cp:inputs[p.name]=sha(verified(p,known[p.name]))
 actual={p.relative_to(SCOPE).as_posix() for p in (SCOPE/'src').rglob('*.java')};require(actual==set(SOURCES),'Unexpected Java source scope')
 out.mkdir(parents=True);classes=out/'build/classes';classes.mkdir(parents=True)
 args=['--release','25','-g:none','-proc:none','-cp',os.pathsep.join(map(str,cp)),'-d',str(classes),*[str(SCOPE/n) for n in SOURCES]]
 run=subprocess.run([str(a.java_home/'bin/javac'),*args],capture_output=True,text=True)
 (out/'compile.log').write_text(run.stdout+run.stderr);require(run.returncode==0,'javac failed; see compile.log')
 compiled={p.relative_to(classes).as_posix():p.read_bytes() for p in classes.rglob('*.class')};require(set(compiled)==CLASSES,'Compiled class scope mismatch');require(CLASSES<=binary.keys(),'Missing baseline classes');binary.update(compiled)
 metadata='META-INF/jarjar/metadata.json';jij=json.loads(binary[metadata]);require(len(jij['jars'])==1,'Unexpected nested artifacts')
 jar=jij['jars'][0];old=jar['path'];new='META-INF/jarjar/reforging-compatibility-runtime-1.0.14.jar';runtime=binary.pop(old);binary[new]=runtime
 jar['path']=new;jar['version']={'range':'[1.0.14]','artifactVersion':'1.0.14'};binary[metadata]=jb(jij);sources['src/early/resources/'+metadata]=binary[metadata]
 mf='META-INF/MANIFEST.MF';require(binary[mf].count(b'Implementation-Version: 1.0.13')==1,'Unexpected version manifest');binary[mf]=binary[mf].replace(b'Implementation-Version: 1.0.13',b'Implementation-Version: 1.0.14');sources['src/early/resources/'+mf]=binary[mf]
 notice='META-INF/NOTICE-ReForging-1.0.14.txt';binary[notice]=b'Own MIT-licensed compatibility update for Hextale 1.10 recipe visibility native Applied Thaumaturge 1.1 APIs, and valid absent entity loot tables in JER. Original upstream archives remain unchanged. Exact class hashes and call-shape checks remain active.\n';sources['src/early/resources/'+notice]=binary[notice]
 index=json.loads(sources['source-manifest.json']);byname={r['archivePath']:r for r in index['sources']}
 for n in SOURCES:
  require(sha(sources[n])==byname[n]['sha256'],'Baseline source index mismatch');sources[n]=(SCOPE/n).read_bytes();byname[n]['sha256']=sha(sources[n])
 for r in index['sources']:require(sha(sources[r['archivePath']])==r['sha256'],'Source hash mismatch')
 index['version']=VERSION;index['licenses'].append({'layer':'early','path':notice,'sha256':sha(binary[notice])})
 index['compatibilityRevision114']={'baseBinarySha256':BINARY_SHA,'baseSourcesSha256':SOURCES_SHA,'changedSources':list(SOURCES),'compiledClasses':{n:sha(b) for n,b in compiled.items()},'originalModArchivesModified':False,'runtimeJarPreserved':True,'questEditorLockChanged':False,'validation':'Candidate 2 adds the narrowly guarded JER absent-loot-table fix. Native acceptance is recorded separately.'}
 sources['source-manifest.json']=jb(index);sources['README.txt']=sources['README.txt'].replace(b'ReForging Companion 1.0.13',b'ReForging Companion 1.0.14',1)
 for n in ['build_companion114.py','README.md','integration.json']:sources['BUILD-1.0.14/'+n]=(SCOPE/n).read_bytes()
 sources['BUILD-1.0.14/compile-inputs.json']=jb(inputs)
 allowed=CLASSES|{metadata,mf,old,new,notice};require(all(binary.get(n)==b for n,b in previous.items() if n not in allowed),'Unexpected production byte changes');require(binary[new]==previous[old],'Runtime bytes changed')
 jarout=out/'reforging-compatibility-26.1.2-1.0.14.jar';srcout=out/'reforging-compatibility-26.1.2-1.0.14-sources.zip';jarout.write_bytes(pack(binary));srcout.write_bytes(pack(sources))
 report={'status':'DEVELOPMENT_BUILT_UNTESTED','version':VERSION,'binary':str(jarout),'binarySha256':sha(jarout.read_bytes()),'sources':str(srcout),'sourcesSha256':sha(srcout.read_bytes()),'baseBinarySha256':BINARY_SHA,'baseSourcesSha256':SOURCES_SHA,'compiledClasses':{n:sha(b) for n,b in compiled.items()},'runtimeJarPreserved':True,'questEditorLockChanged':False,'sourceCount':len(index['sources']),'metadataChanged':False,'testsRun':False,'gameLaunched':False,'profilesModified':False,'published':False}
 (out/'build-report.json').write_bytes(jb(report));print(json.dumps(report,indent=2))
if __name__=='__main__':main()
