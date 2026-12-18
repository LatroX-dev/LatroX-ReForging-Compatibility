"""Offline release checks. No external dependencies or Minecraft installation required."""
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import build


class ReleaseTests(unittest.TestCase):
    def test_artifact_names(self):
        text = (build.ROOT / 'SHA256SUMS').read_text()
        line = text.splitlines()[0]
        for invalid in ['', line, text + line, 'z' + text[1:], text.replace(build.NAME, '../other')]:
            with self.subTest(case=invalid[:12]), self.assertRaises(ValueError):
                build.checksums(invalid)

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
                     'build.py', 'archive/distribution-readme.txt', '.git/config'):
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, 'Unsafe|Unknown'):
                build.source_path(name)

    def test_missing_and_duplicate_members(self):
        with self.assertRaisesRegex(ValueError, 'Missing'):
            build.source_files(['src/missing.java'])
        with self.assertRaisesRegex(ValueError, 'Repeated'):
            build.source_files(['README.txt', 'README.txt'])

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
            manifest = json.loads(archive.read('source-manifest.json'))
            for entry in manifest['licenses']:
                filename = 'src/' + entry['layer'] + '/resources/' + entry['path']
                self.assertEqual(build.digest(archive.read(filename)), entry['sha256'], filename)
            mapped = {build.source_path(name) for name in names}
            self.assertEqual(len(mapped), len(names))
            for directory in ('src', 'archive/builds', 'archive/revisions'):
                for path in build.tree_files(build.ROOT / directory):
                    self.assertIn(path, mapped)

    def test_loader_metadata(self):
        meta = build.SRC / 'early/resources/META-INF/jarjar/metadata.json'
        [nested] = json.loads(meta.read_text())['jars']
        self.assertEqual(nested['version']['artifactVersion'], build.PLAN['version'])
        self.assertEqual(nested['path'], 'META-INF/jarjar/reforging-compatibility-runtime-'
                         + build.PLAN['version'] + '.jar')


if __name__ == '__main__':
    unittest.main()
