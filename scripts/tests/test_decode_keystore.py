"""Runs decode_keystore.sh on a throwaway keystore."""

import base64
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent.parent / "decode_keystore.sh"
BASH = shutil.which("bash")
KEYTOOL = shutil.which("keytool")


@unittest.skipUnless(BASH and KEYTOOL, "needs bash and keytool")
class DecodeKeystoreTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.folder = tempfile.TemporaryDirectory()
        keystore = Path(cls.folder.name) / "throwaway.p12"
        subprocess.run(
            [KEYTOOL, "-genkeypair", "-keystore", str(keystore), "-storetype", "PKCS12",
             "-storepass", "throwaway", "-alias", "throwaway", "-keyalg", "RSA",
             "-keysize", "2048", "-validity", "1", "-dname", "CN=throwaway"],
            check=True,
            capture_output=True,
        )
        cls.keystore = keystore.read_bytes()
        cls.encoded = base64.b64encode(cls.keystore).decode()

    @classmethod
    def tearDownClass(cls):
        cls.folder.cleanup()

    def decode(self, value):
        output = Path(self.folder.name) / "decoded.p12"
        output.unlink(missing_ok=True)
        result = subprocess.run(
            [BASH, SCRIPT.as_posix(), output.as_posix()],
            env={**os.environ, "KEYSTORE_BASE64": value},
            capture_output=True,
            text=True,
        )
        return result, output.read_bytes() if output.exists() else None

    def test_line_endings_and_spaces_are_dropped(self):
        wrapped = "\r\n".join(
            self.encoded[i : i + 76] for i in range(0, len(self.encoded), 76)
        )
        for name, value in (
            ("no line ending", self.encoded),
            ("CRLF", self.encoded + "\r\n"),
            ("LF", self.encoded + "\n"),
            ("wrapped with CRLF", wrapped + "\r\n"),
            ("spaces", f"  {self.encoded}  "),
        ):
            result, decoded = self.decode(value)
            self.assertEqual(0, result.returncode, name)
            self.assertEqual(self.keystore, decoded, name)
            self.assertEqual("", result.stdout + result.stderr, name)

    def test_a_bad_value_names_the_secret_without_showing_it(self):
        for value in ("not*base64*at*all", self.encoded[:100] + "!", "", "\r\n"):
            result, decoded = self.decode(value)
            output = result.stdout + result.stderr
            self.assertNotEqual(0, result.returncode, repr(value[:20]))
            self.assertIn("RELEASE_KEYSTORE_BASE64", output)
            self.assertIsNone(decoded)
            if value.strip():
                self.assertNotIn(value[:12], output)


if __name__ == "__main__":
    unittest.main()
