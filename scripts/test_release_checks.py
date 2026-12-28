import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from release_checks import metadata, signed_metadata, verify_download, sha256, write_checksum


class MetadataTest(unittest.TestCase):
    def test_signed_apk_manifest_binds_version_source_and_both_digests(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "app").mkdir()
            (root / ".github").mkdir()
            (root / "app/build.gradle.kts").write_text('versionName = "1.2.3"', encoding="utf-8")
            (root / "CHANGELOG.md").write_text("## v1.2.3 (2026-01-01)", encoding="utf-8")
            (root / "version.json").write_text(json.dumps({
                "version": "1.2.3", "apk": "MyTVB-v1.2.3-release.apk"
            }), encoding="utf-8")
            path = root / ".github/signed-apk.json"
            valid = {"repository": "example/app", "version": "1.2.3", "source": "a" * 40,
                     "sha256": "b" * 64, "certificate_sha256": "c" * 64}
            path.write_text(json.dumps(valid), encoding="utf-8")
            self.assertEqual(signed_metadata(root, "example/app"), ("a" * 40, "b" * 64, "c" * 64))
            with self.assertRaises(ValueError):
                signed_metadata(root, "other/app")
            for key, value in (("version", "1.2.4"), ("source", "HEAD"), ("sha256", "b" * 63),
                               ("certificate_sha256", None), ("sha256", "b" * 64 + "\nother=1")):
                with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                    path.write_text(json.dumps({**valid, key: value}), encoding="utf-8")
                    signed_metadata(root)

    def test_sidecar_uses_exact_filename_bytes_and_two_spaces(self):
        with TemporaryDirectory() as tmp:
            apk = Path(tmp) / "sample.apk"
            apk.write_bytes(b"\x00a\r\nb")
            with self.assertRaises(ValueError):
                write_checksum(apk, "other.apk")
            write_checksum(apk, apk.name)
            self.assertEqual(apk.with_name("sample.apk.sha256").read_bytes(),
                             sha256(apk).encode("ascii") + b"  sample.apk\n")

    def test_origin_must_match_signed_ci_output_even_when_its_own_digest_matches(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            remote, local = root / "release.apk", root / "built.apk"
            remote.write_bytes(b"x" * 1048576)
            (root / "release.apk.sha256").write_text(sha256(remote) + "  release.apk\n", encoding="ascii")
            local.write_bytes(remote.read_bytes())
            verify_download(root, remote.name, local)
            local.write_bytes(b"y" * 1048576)
            with self.assertRaises(ValueError):
                verify_download(root, remote.name, local)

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
