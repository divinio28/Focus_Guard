"""Tests for release.py and verify_apk.py."""

import hashlib
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import release
import verify_apk

FINGERPRINT = "ab" * 32
CHANGELOG = """# Changelog

## [Unreleased]

## [{version}] - 2027-01-02

### English

- A change.

### Français

- Un changement.

## [0.0.1] - 2026-01-01

- Old.
"""


class CheckTest(unittest.TestCase):
    """Uses a copy of the real build files, so a change in their format is noticed."""

    def setUp(self):
        # TemporaryDirectory can delete Git's read-only files on Windows, rmtree cannot.
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        for path in (release.GRADLE, release.CATALOG, "Cargo.toml"):
            (self.root / path).parent.mkdir(parents=True, exist_ok=True)
            shutil.copy(release.ROOT / path, self.root / path)
        self.write(release.CERTIFICATE, FINGERPRINT)
        gradle = (self.root / release.GRADLE).read_text()
        self.version = release.find(r'versionName = "(.+)"', gradle, "versionName")
        self.tag = f"v{self.version}"
        self.write("CHANGELOG.md", CHANGELOG.format(version=self.version))
        self.git("init", "-q")

    def write(self, path, text):
        (self.root / path).parent.mkdir(parents=True, exist_ok=True)
        (self.root / path).write_text(text, encoding="utf-8")

    def replace(self, path, old, new):
        text = (self.root / path).read_text(encoding="utf-8")
        self.assertIn(old, text)
        self.write(path, text.replace(old, new))

    def git(self, *args):
        identity = ["-c", "user.name=t", "-c", "user.email=t@example.com"]
        off = ["-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false"]
        subprocess.run(["git", *identity, *off, *args], cwd=self.root, check=True)

    def assert_refused(self, message, tag=None):
        with self.assertRaisesRegex(release.ReleaseError, message):
            release.check(self.root, tag or self.tag)

    def test_accepts_a_complete_release(self):
        self.assertEqual(release.check(self.root, self.tag), self.version)

    def test_refuses_bad_tags(self):
        for tag in ("1.2.3", "v1.2", "v01.2.3", "v1.2.3-", "v1.2.3-01", "v1.2.3;ls", "v1.2.3\n"):
            self.assert_refused("is not a tag", tag)
        for tag in ("v1.2.3", "v1.2.3-beta.1", "v10.0.0-rc-1"):
            self.assertEqual(release.parse_tag(tag), tag[1:])

    def test_refuses_different_versions(self):
        self.assert_refused("versionName is", "v99.0.0")
        self.replace("Cargo.toml", f'version = "{self.version}"', 'version = "9.9.9"')
        self.assert_refused("Cargo.toml version is 9.9.9")

    def test_refuses_an_incomplete_changelog(self):
        self.replace("CHANGELOG.md", "- Un changement.", "")
        self.assert_refused("no entries under 'Français'")
        self.write("CHANGELOG.md", "## [Unreleased]\n")
        self.assert_refused("no dated section")

    def test_refuses_a_missing_or_invalid_certificate(self):
        self.write(release.CERTIFICATE, "TODO")
        self.assert_refused("one SHA-256 fingerprint")
        (self.root / release.CERTIFICATE).unlink()
        self.assert_refused("is missing")

    def test_accepts_the_format_keytool_prints(self):
        self.write(release.CERTIFICATE, ":".join(["AB"] * 32) + "\n")
        self.assertEqual(release.certificate(self.root), FINGERPRINT)

    def test_refuses_a_reused_version_code(self):
        self.git("add", ".")
        self.git("commit", "-qm", "release")
        self.git("tag", "v0.0.1")
        self.assert_refused("must be above")
        code = release.version_code((self.root / release.GRADLE).read_text())
        self.replace(release.GRADLE, f"versionCode = {code}", f"versionCode = {code + 1}")
        release.check(self.root, self.tag)

    def test_notes_contain_what_users_need(self):
        apk = self.root / f"focus-guard-{self.tag}.apk"
        apk.write_bytes(b"apk")
        notes = release.notes(self.root, self.tag, apk)
        checksum = hashlib.sha256(b"apk").hexdigest()
        for text in (checksum, FINGERPRINT, apk.name, "Android 8.0", *release.ABIS,
                     "A change.", "Un changement.", "Official", "officielle"):
            self.assertIn(text, notes)
        self.assertNotIn("Old.", notes)
        self.assertIn("- [ ] Manual checks", notes)


class VerifyApkTest(unittest.TestCase):
    PACKAGE = "io.github.divinio28.focusguard"
    BADGING = f"""package: name='{PACKAGE}' versionCode='1' versionName='1.0.0' compileSdkVersion='36'
minSdkVersion:'26'
uses-permission: name='{PACKAGE}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION'
"""

    def badging(self, text):
        return verify_apk.check_badging(text, self.PACKAGE, "1.0.0")

    def test_identity_and_permissions(self):
        self.assertEqual(self.badging(self.BADGING), [])
        for extra, problem in (
            ("uses-permission: name='android.permission.READ_CONTACTS'", "android.permission.READ_CONTACTS"),
            ("uses-permission-sdk-23: name='android.permission.CAMERA'", "android.permission.CAMERA"),
            ("application-debuggable", "debuggable"),
        ):
            self.assertIn(problem, " ".join(self.badging(self.BADGING + extra + "\n")))
        self.assertTrue(self.badging(self.BADGING.replace("1.0.0", "1.0.1")))
        self.assertTrue(self.badging(self.BADGING.replace(f"name='{self.PACKAGE}'", "name='x'")))

    def test_signers(self):
        line = "Signer #1 certificate SHA-256 digest: "
        self.assertEqual(verify_apk.check_signers(line + FINGERPRINT, FINGERPRINT), [])
        self.assertTrue(verify_apk.check_signers("", FINGERPRINT))
        self.assertTrue(verify_apk.check_signers(line + "cd" * 32, FINGERPRINT))
        both = f"{line}{FINGERPRINT}\n{line}{'cd' * 32}"
        self.assertTrue(verify_apk.check_signers(both, FINGERPRINT))

    @staticmethod
    def elf(alignment):
        header = bytearray(64)
        header[:5] = b"\x7fELF\x02"
        struct.pack_into("<Q", header, 32, 64)
        struct.pack_into("<HH", header, 54, 56, 1)
        return bytes(header) + struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 0, 0, alignment)

    def libraries(self, contents):
        with tempfile.TemporaryDirectory() as folder:
            apk = Path(folder) / "app.apk"
            with zipfile.ZipFile(apk, "w") as archive:
                for name, data in contents.items():
                    archive.writestr(name, data)
            return verify_apk.check_libraries(apk)

    def test_libraries(self):
        good = {
            f"lib/{abi}/{library}": self.elf(16384)
            for abi in release.ABIS for library in verify_apk.LIBRARIES
        }
        self.assertEqual(self.libraries(good), [])
        name = "lib/arm64-v8a/libfocus_ffi.so"
        self.assertIn("16 KB", self.libraries({**good, name: self.elf(4096)})[0])
        del good[name]
        self.assertEqual(self.libraries(good), [f"{name} is missing"])


if __name__ == "__main__":
    unittest.main()
