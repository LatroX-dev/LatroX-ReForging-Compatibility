"""Check repository navigation and the historical source ZIP layout."""
import json
import re
import unittest

import build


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
            if name.startswith('BUILD-'):
                self.assertEqual(build.source_path(name), build.ROOT / 'archive/builds' / name)
            elif name.startswith('REVISION-'):
                self.assertEqual(build.source_path(name), build.ROOT / 'archive/revisions' / name)
            elif name.startswith('src/'):
                self.assertEqual(build.source_path(name), build.ROOT / name)
            else:
                self.assertIn(name, build.SOURCE_PATHS)
        self.assertTrue(build.SOURCE_PATHS.keys() <= set(names))
