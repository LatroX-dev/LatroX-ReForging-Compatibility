"""Read current original metadata; test all54 own ranges through native FML discovery."""
from pathlib import Path
import argparse,io,json,re,tomllib,zipfile
from build_bundle import unpack,sha,write_json,run

def main():
 p=argparse.ArgumentParser(description=__doc__);p.add_argument('--workspace',type=Path,required=True);p.add_argument('--candidate',type=Path,required=True);a=p.parse_args()
 root=a.workspace.resolve();out=a.candidate.resolve();scope=root/'installation/reload-fixes-20261030';assert out.is_relative_to(scope)
 profile=Path(r"C:\MinecraftDeveloper\curseforge\minecraft\Instances\LatroX's Xtreme Tech ReForging")
 report=json.loads((out/'build-report.json').read_text());jar=Path(report['binary']['path']);src=Path(report['sources']['path'])
 assert sha(jar.read_bytes())==report['binary']['sha256'];assert sha(src.read_bytes())==report['sources']['sha256']
 outer=unpack(jar.read_bytes());nested=json.loads(outer['META-INF/jarjar/metadata.json'])['jars'][0]['path'];runtime=unpack(outer[nested]);meta=tomllib.loads(runtime['META-INF/neoforge.mods.toml'].decode())
 deps=[d['modId'] for rows in meta['dependencies'].values() for d in rows];assert len(deps)==54
 needed=set(deps);versions={'minecraft':'26.1.2','neoforge':'26.1.2.124'};origins={};unparsed=[];allmods=[];jers=[];selectedDepth={};nestedAlternatives=[]
 test=out/'tests';test.mkdir();classes=test/'classes';classes.mkdir()
 def scan(raw,origin,depth=0):
  assert depth<8
  with zipfile.ZipFile(io.BytesIO(raw)) as z:
   names=z.namelist();manifest={}
   if 'META-INF/MANIFEST.MF' in names:
    text=z.read('META-INF/MANIFEST.MF').decode('utf-8','replace');text=re.sub(r'\r?\n ', '',text)
    manifest=dict(x.split(': ',1) for x in text.splitlines() if ': ' in x)
   if 'META-INF/neoforge.mods.toml' in names:
    try:t=tomllib.loads(z.read('META-INF/neoforge.mods.toml').decode('utf-8-sig'))
    except Exception as ex:unparsed.append({'origin':origin,'reason':str(ex)});t={}
    for m in t.get('mods',[]):
     modid=m['modId'];v=m.get('version','1');v=v.replace('${file.jarVersion}',manifest.get('Implementation-Version','UNRESOLVED_VERSION'))
     if modid in needed:
      assert '$' not in v and v!='UNRESOLVED_VERSION',(origin,modid,v)
      if modid in selectedDepth and versions[modid]!=v:
       assert depth!=selectedDepth[modid],('Ambiguous same-level original version requires native selection review',modid,versions[modid],v)
       nestedAlternatives.append({'modId':modid,'origin':origin,'version':v,'depth':depth,'selectedVersion':versions[modid] if selectedDepth[modid]<depth else v,'reason':'Explicit top-level installed mod supersedes its older jar-in-jar dependency.'})
      if modid not in selectedDepth or depth<selectedDepth[modid]:versions[modid]=v;selectedDepth[modid]=depth
      origins.setdefault(modid,[]).append({'origin':origin,'archiveSha256':sha(raw),'version':v,'depth':depth})
     if modid=='jeresources':jers.append((origin,raw))
   if 'META-INF/jarjar/metadata.json' in names:
    for j in json.loads(z.read('META-INF/jarjar/metadata.json')).get('jars',[]):
     if j['path'] in names:scan(z.read(j['path']),origin+'!/'+j['path'],depth+1)
 for f in sorted((profile/'mods').glob('*.jar')):
  if f.name.startswith('reforging-compatibility-'):continue
  raw=f.read_bytes();allmods.append({'fileName':f.name,'sha256':sha(raw),'size':len(raw)});scan(raw,str(f))
 assert needed<=set(versions),sorted(needed-set(versions));assert len(jers)==1
 # Launchpad reads Fruitful Fun's actual Fabric metadata, not its placeholder
 # NeoForge TOML. Bind all relevant versions to the actual current FML discovery.
 nativeLog=(profile/'logs/latest.log').read_bytes();nativeText=nativeLog.decode('utf-8','replace')
 nativeVersions={m.group(2):m.group(1) for m in re.finditer(r'^\s+.+ ([^\s]+) \(([a-z0-9_]+)\)\s*$',nativeText,re.M)}
 assert needed<=set(nativeVersions),sorted(needed-set(nativeVersions))
 adaptations=[]
 for modid in needed:
  if versions[modid]!=nativeVersions[modid]:
   assert modid=='fruitfulfun' and versions[modid]=='26.1.1+neoforge' and nativeVersions[modid]=='1'
   assert 'Ignoring invalid version for mod fruitfulfun' in nativeText
   adaptations.append({'modId':modid,'placeholderVersion':versions[modid],'nativeDiscoveredVersion':nativeVersions[modid],'reason':'Original Launchpad Fabric metadata reader uses native fallback version1; observed current FML discovery, not inferred from placeholder TOML.'})
   versions[modid]=nativeVersions[modid]
 (test/'native-current-discovery.log').write_bytes(nativeLog)
 write_json(test/'current-original-metadata.json',{'profile':str(profile),'originals':allmods,'requiredVersions':versions,'origins':origins,'nestedAlternatives':nestedAlternatives,'unparsedUnrelatedMetadata':unparsed,'nativeDiscoveryLogSha256':sha(nativeLog),'nativeVersionAdaptations':adaptations})
 tsv=test/'current-versions.tsv';tsv.write_text(''.join(k+'\t'+v+'\n' for k,v in sorted(versions.items())),encoding='utf-8')
 paths=json.loads((out/'classpaths.json').read_text());early=paths['early'];jdk=root/'installation/runtime/jdk-25.0.5.0.2+1/bin'
 tests=Path(__file__).with_name('tests');cp=';'.join([str(jar),*early])
 run(jdk,test,'compile','javac.exe',['--release','25','-g:none','-proc:none','-cp',cp,'-d',classes,tests/'NativeBundleDiscoveryR5.java',tests/'JerNativeGuardTest.java'])
 nativecp=';'.join([str(classes),*early])
 for side in ['CLIENT','DEDICATED_SERVER']:
  run(jdk,test,'discovery-'+side.lower(),'java.exe',['-Xverify:all','-cp',nativecp,'NativeBundleDiscoveryR5',jar,test/('sandbox-'+side),test/('discovery-'+side+'.json'),side,tsv])
 run(jdk,test,'jer-native','java.exe',['-Xverify:all','-cp',';'.join([str(classes),str(jar),*early]),'JerNativeGuardTest',jers[0][0]])
 expected={'jeresources/util/VillagersHelper.class':'25a73c33f6d7032505f9a7938092292fd50a2e7b2cdd197f4615071c5181ce25','jeresources/collection/TradeList.class':'949f3678d48d91dd4af24389f5c061ad648349d02b93b6dcdc65a7dee01d7452'}
 with zipfile.ZipFile(io.BytesIO(jers[0][1])) as z:hashes={n:sha(z.read(n)) for n in expected}
 assert hashes==expected
 # No concurrent profile mutations are hidden by the read-only audit snapshot.
 assert all(sha((profile/'mods'/r['fileName']).read_bytes())==r['sha256'] for r in allmods)
 result={'status':'PASS_R5_METADATA_ONLY_CURRENT_54_DEPENDENCIES_NATIVE_CLIENT_SERVER_DISCOVERY_AND_JER_GUARDS','binarySha256':report['binary']['sha256'],'sourcesSha256':report['sources']['sha256'],'nativeClient':json.loads((test/'discovery-CLIENT.json').read_text()),'nativeServer':json.loads((test/'discovery-DEDICATED_SERVER.json').read_text()),'currentJERVersion':versions['jeresources'],'currentJERArchiveSha256':sha(jers[0][1]),'nativeJERTransformChecks':8,'unchangedJERTargetHashes':hashes,'originalInventoryEvidence':{'path':str(test/'current-original-metadata.json'),'sha256':sha((test/'current-original-metadata.json').read_bytes())},'scope':'Actual native FML parses Companion descriptor and checks every own dependency using its VersionRange against current original archive metadata; this is not a full modpack boot. Original mod dependencies remain separate.','profilesModified':False,'actualGameAcceptance':'PENDING_ROOT_TEST'}
 write_json(test/'verification.json',result);print(json.dumps({k:result[k] for k in ['status','binarySha256','sourcesSha256','currentJERVersion']},indent=2))

if __name__=='__main__':main()
