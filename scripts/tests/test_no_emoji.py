"""The emoji check: what it refuses, what it lets through, and where it says so."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import check_no_emoji  # noqa: E402

# Written by their numbers, so that this file holds no emoji itself.
ROCKET = chr(0x1F680)
CHECK_MARK = chr(0x2705)
RED_HEART = chr(0x2764) + chr(0xFE0F)


def lines(text):
    return [number for number, _ in check_no_emoji.find(text)]


class NoEmojiTest(unittest.TestCase):
    def test_emoji_are_found_on_their_line(self):
        for emoji in (ROCKET, CHECK_MARK, RED_HEART, "1" + chr(0x20E3)):
            with self.subTest(emoji=ascii(emoji)):
                self.assertEqual(set(lines(f"first\nsecond {emoji}\n")), {2})

    def test_punctuation_accents_arrows_and_tables_are_allowed(self):
        allowed = [
            "Élève, ça va ? Œuvre, naïf.",
            "« guillemets » “quotes” – — … • · °",
            "".join(map(chr, range(0x2190, 0x2200))),
            "".join(map(chr, range(0x2500, 0x2580))),
            "© ® ™ " + chr(0x2212) + chr(0x2713) + chr(0x2717) + chr(0x203C),
        ]
        self.assertEqual(lines("\n".join(allowed)), [])

    def test_emoji_written_as_escapes_are_found(self):
        # Put together here, or the check would find them in this file.
        written = ("&#" + "x1F680;", "&#" + "128640;")
        written += tuple(
            "\\" + rest
            for rest in ("u{1F680}", "U0001F680", "uD83D" + "\\" + "uDE80", "u2705")
        )
        for escape in written:
            with self.subTest(escape=escape):
                self.assertEqual(lines(f'name = "{escape}"'), [1])

    def test_other_escapes_are_allowed(self):
        self.assertEqual(lines("&#8217; &amp; \\u00A0 \\u2192 \\u{e9} &#x110000;"), [])

    def test_names_the_file_and_the_line(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            (root / "notes.md").write_text(f"fine\n\n{ROCKET}\n", encoding="utf-8")
            (root / "wide.txt").write_text(f"{ROCKET}\n", encoding="utf-16")
            (root / "image.bin").write_bytes(b"\x00" + ROCKET.encode())
            problems = check_no_emoji.check(root, ["notes.md", "wide.txt", "image.bin", "gone"])
        self.assertEqual(
            problems, ["notes.md:3: emoji U+1F680", "wide.txt:1: emoji U+1F680"]
        )

    def test_the_repository_holds_none(self):
        script = Path(check_no_emoji.__file__)
        result = subprocess.run([sys.executable, str(script)], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)


if __name__ == "__main__":
    unittest.main()
