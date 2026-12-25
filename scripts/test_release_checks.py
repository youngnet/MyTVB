import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from release_checks import metadata


class MetadataTest(unittest.TestCase):
    def test_each_mismatch_stops_the_build(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "app").mkdir()
            files = {
                "app/build.gradle.kts": 'versionName = "1.2.3"',
                "CHANGELOG.md": "## v1.2.3 (2026-01-01)\n\n## v1.2.2",
                "version.json": json.dumps({"version": "1.2.3", "apk": "MyTVB-v1.2.3-release.apk"}),
            }
            for name, content in files.items():
                (root / name).write_text(content, encoding="utf-8")
            self.assertEqual(metadata(root), ("1.2.3", "MyTVB-v1.2.3-release.apk"))
            for name, content in files.items():
                with self.subTest(name=name):
                    (root / name).write_text(content.replace("1.2.3", "1.2.2", 1), encoding="utf-8")
                    with self.assertRaises(ValueError):
                        metadata(root)
                    (root / name).write_text(content, encoding="utf-8")
            (root / "version.json").write_text(files["version.json"].replace(".apk", ".zip"), encoding="utf-8")
            with self.assertRaises(ValueError):
                metadata(root)
