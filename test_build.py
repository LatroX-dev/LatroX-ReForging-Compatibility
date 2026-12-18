"""Offline release checks. No external dependencies or Minecraft installation required."""
import io
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

import build


class ReleaseTests(unittest.TestCase):
    def test_artifact_names(self):
        text = (build.ROOT / 'SHA256SUMS').read_text()
        line = text.splitlines()[0]
        for invalid in ['', line, text + line, 'z' + text[1:], text.replace(build.NAME, '../other')]:
            with self.subTest(case=invalid[:12]), self.assertRaises(ValueError):
                build.checksums(invalid)

    def test_no_missing_libraries_accepted(self):
        with tempfile.TemporaryDirectory() as folder:
            with self.assertRaisesRegex(ValueError, 'Missing or mismatched'):
                build.libraries([Path(folder)], Path(folder))

    def test_complete_source_tree(self):
        data = build.source_archive()
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            self.assertIsNone(archive.testzip())
            self.assertEqual(len(archive.namelist()), len(set(archive.namelist())))
            self.assertFalse(any(n.endswith(('.class', '.jar', '.zip')) for n in archive.namelist()))
            manifest = json.loads(archive.read('source-manifest.json'))
            for entry in manifest['licenses']:
                filename = 'src/' + entry['layer'] + '/resources/' + entry['path']
                self.assertEqual(build.digest(archive.read(filename)), entry['sha256'], filename)
            for path in (build.ROOT / 'src').rglob('*'):
                if path.is_file():
                    self.assertIn(path.relative_to(build.ROOT).as_posix(), archive.namelist())

    def test_loader_metadata(self):
        meta = build.SRC / 'early/resources/META-INF/jarjar/metadata.json'
        [nested] = json.loads(meta.read_text())['jars']
        self.assertEqual(nested['version']['artifactVersion'], build.PLAN['version'])
        self.assertEqual(nested['path'], 'META-INF/jarjar/reforging-compatibility-runtime-'
                         + build.PLAN['version'] + '.jar')


if __name__ == '__main__':
    unittest.main()
