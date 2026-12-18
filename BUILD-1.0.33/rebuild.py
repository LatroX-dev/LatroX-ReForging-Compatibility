"""Rebuild the Companion change set with JDK 25, prior release and separate compile dependencies."""
import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile


def digest(b):
    return hashlib.sha256(b).hexdigest()


def read(data):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if len(archive.namelist()) != len(set(archive.namelist())):
            raise ValueError('Duplicate entry')
        return {key:archive.read(key) for key in archive.namelist()}


def pack(contents):
    target = io.BytesIO()
    with zipfile.ZipFile(target,'w') as archive:
        for name,value in sorted(contents.items()):
            entry = zipfile.ZipInfo(name,(2026,12,17,0,0,0))
            entry.compress_type = zipfile.ZIP_DEFLATED
            entry.external_attr = 0o644 << 16
            archive.writestr(entry,value)
    return target.getvalue()


def compile_layer(source, layer, binaries, revision, libraries, root, javac):
    previous = root/(layer+'.jar')
    previous.write_bytes(pack(binaries))
    classes = root/(layer+'-classes')
    classes.mkdir()
    sources = []
    for key in revision['changedSources']:
        if not key.startswith('src/'+layer+'/java/'):
            continue
        path = (root/key).resolve()
        if not path.is_relative_to(root) or path.suffix != '.java':
            raise ValueError(key)
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_bytes(source[key])
        sources.append(path)
    classpath = os.pathsep.join(map(str,[previous,*libraries]))
    subprocess.run([javac,'--release','25','-proc:none','-g:none','-cp',classpath,
                    '-d',classes,*sources],check=True,cwd=root)
    result = {f.relative_to(classes).as_posix():f.read_bytes() for f in classes.rglob('*.class')}
    if {key:digest(value) for key,value in result.items()} != revision['compiledClasses'][layer]:
        raise ValueError('Unexpected compiler output for '+layer)
    return result


def rebuild(source_zip, previous_jar, libraries, javac, target):
    source = read(source_zip.read_bytes())
    index = json.loads(source['source-manifest.json'])
    rev = index['compatibilityRevision133']
    for info in index['sources']:
        if digest(source[info['archivePath']]) != info['sha256']:
            raise ValueError(info['archivePath'])
    binary = previous_jar.read_bytes()
    if digest(binary) != rev['baseBinarySha256']:
        raise ValueError('Unexpected previous binary')
    outer = read(binary)
    runtime = read(outer.pop(rev['previousRuntime']))
    dependencies = json.loads(source['BUILD-1.0.33/classpath.json'])
    with tempfile.TemporaryDirectory(dir=target.parent) as tmp:
        folder = Path(tmp).resolve()
        for layer,files in [('early',outer),('runtime',runtime)]:
            cp = []
            for jar in dependencies[layer]:
                f = (libraries / jar['name']).resolve()
                if not f.is_relative_to(libraries.resolve()) or digest(f.read_bytes()) != jar['sha256']:
                    raise ValueError(jar['name'])
                cp.append(f)
            classes = compile_layer(source,layer,files,rev,cp,folder,javac)
            for key in rev['removedClasses'][layer]:
                files.pop(key)
            files.update(classes)
            prefix = 'src/'+layer+'/resources/'
            files.update({k[len(prefix):]:source[k] for k in rev['changedResources'] if k.startswith(prefix)})
            if {k:digest(v) for k,v in files.items()} != rev['entries'][layer]:
                raise ValueError('Unexpected archive contents for '+layer)
        outer[rev['runtime']] = pack(runtime)
        result = pack(outer)
        if digest(result) != rev['sha256']:
            raise ValueError('Archive differs. Check the Python and zlib versions in the build inventory.')
        with target.open('xb') as f:
            f.write(result)
        print(digest(result))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source_zip',type=Path)
    parser.add_argument('previous_jar',type=Path)
    parser.add_argument('libraries',type=Path)
    parser.add_argument('output',type=Path)
    parser.add_argument('--javac',default='javac')
    args=parser.parse_args()
    rebuild(args.source_zip,args.previous_jar,args.libraries,args.javac,args.output)
