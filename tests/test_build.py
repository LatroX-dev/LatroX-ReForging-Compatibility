"""Offline release checks. No external dependencies or Minecraft installation required."""
import io
import json
from pathlib import Path
import tempfile
import tomllib
import unittest
from unittest.mock import patch
import zipfile

import build


class ReleaseTests(unittest.TestCase):
    def test_artifact_names(self):
        text = f'{build.jar_digest()}  {build.NAME}.jar\n' + '1' * 64 + f'  {build.NAME}-sources.zip\n'
        self.assertEqual(build.checksums(text)[build.NAME + '.jar'], build.jar_digest())
        line = text.splitlines()[0]
        for invalid in ['', line, text + line, 'z' + text[1:], text.replace(build.NAME, '../other')]:
            with self.subTest(case=invalid[:12]), self.assertRaises(ValueError):
                build.checksums(invalid)

    def test_detached_checksums(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(build, 'ROOT', Path(folder)):
            with self.assertRaisesRegex(ValueError, 'Supply SHA256SUMS'):
                build.release_checksums()
            source = Path(folder) / 'source.zip'
            source.write_bytes(b'original')
            expected = build.release_checksums(source)
            self.assertEqual(expected[build.NAME + '-sources.zip'], build.digest(b'original'))
            checksum_file = Path(folder) / 'SHA256SUMS'
            checksum_file.write_text(''.join(f'{sha}  {name}\n' for name, sha in expected.items()))
            self.assertEqual(build.release_checksums(), expected)
            source.write_bytes(b'wrong')
            with self.assertRaisesRegex(ValueError, 'Source ZIP differs'):
                build.release_checksums(source)
            checksum_file.write_text(checksum_file.read_text().replace(build.jar_digest(), '0' * 64))
            with self.assertRaisesRegex(ValueError, 'Binary checksum differs'):
                build.release_checksums()

    def test_missing_and_modified_libraries(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            lib = json.loads((build.SUPPORT / 'libraries.json').read_text())[0]['name']
            for content in (None, b'wrong file with the expected name'):
                if content is not None:
                    (root / lib).write_bytes(content)
                with self.subTest(content=content), self.assertRaises(ValueError) as error:
                    build.libraries([root], root)
                self.assertIn(lib, str(error.exception).splitlines())

    def test_unsafe_or_unknown_paths(self):
        for name in ('', '.', '..', '/src/test', 'src/../LICENSE', 'src//example',
                     'src/./example', 'src/test/', r'src\..\LICENSE', 'C:/src/test',
                     'BUILD-1.0.33/../../build.py', 'REVISION-1/README.txt',
                     'SHA256SUMS', 'archive/.env', 'src/unused.JAR', 'tests/a.zip', '.git/config',
                     'archive/builds/BUILD-1.0.33/rebuild.py', 'archive/distribution-readme.txt',
                     'tests/extra.class', 'tests/__pycache__/file.pyc', 'libraries/minecraft.jar'):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, 'Unsafe|Unknown'):
                build.source_path(name)

    def test_missing_and_duplicate_members(self):
        with self.assertRaisesRegex(ValueError, 'Missing'):
            build.source_files(['src/missing.java'])
        with self.assertRaisesRegex(ValueError, 'Repeated'):
            build.source_files(['README.md', 'README.md'])

    def test_redirected_file(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder).resolve()
            (root / 'src').mkdir()
            target = root / 'other.txt'
            target.write_bytes(b'other')
            try:
                (root / 'src/redirect').symlink_to(target)
            except OSError as error:
                self.skipTest(f'Symlinks unavailable: {error}')
            with patch.object(build, 'ROOT', root), self.assertRaisesRegex(ValueError, 'redirected'):
                build.source_path('src/redirect')

    def test_compiled_files_with_alternate_extensions(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder).resolve()
            (root / 'src').mkdir()
            with patch.object(build, 'ROOT', root):
                for content in (b'\xca\xfe\xba\xbe', b'PK\x03\x04'):
                    (root / 'src/template.bin').write_bytes(content)
                    with self.assertRaisesRegex(ValueError, 'Compiled class or embedded archive'):
                        build.source_files(['src/template.bin'])

    def test_local_metadata_excluded(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name in ('META-INF/mods.toml', 'Main.java', '._Main.java', '.DS_Store',
                         'META-INF/.DS_Store', 'META-INF/._mods.toml', '__pycache__/file.pyc'):
                path = root / name
                path.parent.mkdir(exist_ok=True)
                path.write_bytes(b'data')
            self.assertEqual(build.read_tree(root, '*'), {'META-INF/mods.toml': b'data',
                                                         'Main.java': b'data'})
            self.assertEqual(list(build.tree_files(root, '*.java')), [root / 'Main.java'])

    def test_implementation_edits_are_detected(self):
        names = json.loads((build.SUPPORT / 'sources.json').read_text())
        files = build.source_files(names)
        name = next(n for n in files if n.startswith('src/') and n.endswith('.java'))
        files[name] += b'\n'
        with patch.object(build, 'source_files', return_value=files):
            with self.assertRaisesRegex(ValueError, 'Implementation sources differ'):
                build.source_archive()
            del files[name]
            with self.assertRaisesRegex(ValueError, 'Implementation sources differ'):
                build.source_archive()

    def test_complete_source_tree(self):
        data = build.source_archive()
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            self.assertIsNone(archive.testzip())
            names = json.loads((build.SUPPORT / 'sources.json').read_text())
            self.assertEqual(archive.namelist(), sorted(set(names)))
            self.assertFalse(any(n.endswith(('.class', '.jar', '.zip')) for n in archive.namelist()))
            manifest = json.loads(archive.read('build-support/source-manifest.json'))
            self.assertEqual(manifest['components'], len({item['component'] for item in manifest['sources']}))
            self.assertEqual(manifest['licenseSha256'], build.digest(archive.read('LICENSE')))
            for entry in manifest['licenses']:
                filename = 'src/' + entry['layer'] + '/resources/' + entry['path']
                self.assertEqual(build.digest(archive.read(filename)), entry['sha256'], filename)
            mapped = {build.source_path(name) for name in names}
            self.assertEqual(len(mapped), len(names))
            for directory in build.SOURCE_DIRS:
                for path in build.tree_files(build.ROOT / directory):
                    self.assertIn(path, mapped)

    def test_license_integrity(self):
        files = build.source_files(json.loads((build.SUPPORT / 'sources.json').read_text()))
        entry = json.loads(files['build-support/source-manifest.json'])['licenses'][0]
        del files['src/' + entry['layer'] + '/resources/' + entry['path']]
        with patch.object(build, 'source_files', return_value=files):
            with self.assertRaisesRegex(ValueError, 'License or notice mismatch'):
                build.source_archive()

    def test_revision_inventory(self):
        manifest = json.loads((build.SUPPORT / 'source-manifest.json').read_text())
        contract = manifest['buildContract']
        self.assertEqual(contract['rebuild'], 'build.py')
        self.assertEqual(contract['classpath'], 'build-support/libraries.json')
        self.assertEqual(contract['debug'], 'build-support/release.json')
        revision = manifest[contract['revision']]
        self.assertEqual(revision['runtime'], 'META-INF/jarjar/reforging-compatibility-runtime-'
                         + build.PLAN['version'] + '.jar')
        self.assertEqual(revision['sha256'], build.jar_digest())
        for layer in ('early', 'runtime'):
            entries = revision['entries'][layer]
            for name, sha in revision['compiledClasses'][layer].items():
                self.assertEqual(sha, entries[name], name)
            for name in revision['changedResources']:
                prefix = f'src/{layer}/resources/'
                if name.startswith(prefix):
                    self.assertEqual(entries[name.removeprefix(prefix)],
                                     build.digest(build.source_path(name).read_bytes()), name)

    def test_loader_metadata(self):
        meta = build.SRC / 'early/resources/META-INF/jarjar/metadata.json'
        [nested] = json.loads(meta.read_text())['jars']
        self.assertEqual(nested['version']['artifactVersion'], build.PLAN['version'])
        self.assertEqual(nested['version']['range'], '[' + build.PLAN['version'] + ']')
        self.assertEqual(nested['path'], 'META-INF/jarjar/reforging-compatibility-runtime-'
                         + build.PLAN['version'] + '.jar')
        mixins = json.loads((build.SRC / 'runtime/resources/reforging_resource_compat.mixins.json').read_text())
        for name in ('ServerOreCaneMixin', 'LithiumOreCaneMixin', 'OreCaneAgeMixin'):
            self.assertEqual(mixins['mixins'].count(name), 1)

    def test_primary_component_matches_outer_version(self):
        manifest = (build.SRC / 'early/resources/META-INF/MANIFEST.MF').read_text()
        versions = [line.removeprefix('Implementation-Version: ') for line in manifest.splitlines()
                    if line.startswith('Implementation-Version: ')]
        self.assertEqual(versions, [build.PLAN['version']])
        metadata = build.SRC / 'runtime/resources/META-INF/neoforge.mods.toml'
        mods = tomllib.loads(metadata.read_text(encoding='utf-8'))['mods']
        primary = [mod['version'] for mod in mods if mod['modId'] == 'reforging_animal_compat']
        self.assertEqual(primary, versions)
        backpack = [mod['version'] for mod in mods if mod['modId'] == 'reforging_tb_compat']
        self.assertEqual(backpack, ['1.0.33'])


if __name__ == '__main__':
    unittest.main()
