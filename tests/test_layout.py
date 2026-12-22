"""Check repository navigation and the standalone source ZIP layout."""
import json
import re
import unittest

import build
from tests import java


class LayoutTests(unittest.TestCase):
    def test_documentation_links(self):
        pages = [build.ROOT / 'README.md', build.ROOT / 'CHANGELOG.md',
                 build.ROOT / 'archive/README.md', *(build.ROOT / 'docs').rglob('*.md')]
        for page in pages:
            for href in re.findall(r'\]\(([^)]+)\)', page.read_text(encoding='utf-8')):
                if href.startswith(('https://', '#')):
                    continue
                with self.subTest(page=page.name, href=href):
                    path = (page.parent / href.split('#')[0]).resolve()
                    self.assertTrue(path.is_relative_to(build.ROOT))
                    self.assertTrue(path.exists())
                    # Check case on case-insensitive file systems too.
                    for part in path.relative_to(build.ROOT).parts[::-1]:
                        self.assertIn(part, {entry.name for entry in path.parent.iterdir()})
                        path = path.parent

    def test_historical_and_active_files_are_separate(self):
        self.assertFalse(list(build.ROOT.glob('BUILD-*')))
        self.assertFalse(list(build.ROOT.glob('REVISION-*')))
        self.assertFalse((build.ROOT / 'README.txt').exists())
        names = json.loads((build.SUPPORT / 'sources.json').read_text())
        for name in names:
            self.assertEqual(build.source_path(name), build.ROOT / name)
        self.assertTrue(build.SOURCE_PATHS <= set(names))
        for version, name in (*java.CASES, java.CONDITIONS):
            fixture = name.rsplit('.', 1)[-1] + '.java'
            self.assertIn(f'archive/builds/BUILD-{version}/tests/{fixture}', names)
        self.assertNotIn('SHA256SUMS', names)
        for item in ('build-support/sources.json', 'build-support/release.json',
                     'build-support/source-manifest.json', 'build-support/libraries.json'):
            self.assertIn(item, names)
