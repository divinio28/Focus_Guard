#!/usr/bin/env python3
"""Fails if a text file of the repository holds an emoji, naming the file and the line.

    check_no_emoji.py [ROOT]

Punctuation, accents, plain arrows and box-drawing characters are fine. Emoji written
as escapes (`&#x...;`, `\\u....`) are found too, as the app would show them all the same.
"""

import re
import subprocess
import sys
from pathlib import Path

# The pictographs that Unicode can show as emoji. Plain arrows (U+2190 to U+21FF),
# box drawing (U+2500 to U+257F) and the signs (c), (r), TM, "!!" and "!?" are left out.
RANGES = """
2139 231A-231B 2328 23CF 23E9-23F3 23F8-23FA 24C2 25AA-25AB 25B6 25C0 25FB-25FE
2600-2604 260E 2611 2614-2615 2618 261D 2620 2622-2623 2626 262A 262E-262F 2638-263A
2640 2642 2648-2653 265F-2660 2663 2665-2666 2668 267B 267E-267F 2692-2697 2699
269B-269C 26A0-26A1 26A7 26AA-26AB 26B0-26B1 26BD-26BE 26C4-26C5 26C8 26CE-26CF 26D1
26D3-26D4 26E9-26EA 26F0-26F5 26F7-26FA 26FD 2702 2705 2708-270D 270F 2712 2714 2716
271D 2721 2728 2733-2734 2744 2747 274C 274E 2753-2755 2757 2763-2764 2795-2797 27A1
27B0 27BF 2934-2935 2B05-2B07 2B1B-2B1C 2B50 2B55 3030 303D 3297 3299
20E3 FE0F 1F000-1FAFF E0020-E007F
"""

EMOJI = re.compile(
    "["
    + "".join(
        "-".join(chr(int(bound, 16)) for bound in part.split("-")) for part in RANGES.split()
    )
    + "]"
)

# A character written by its number: XML and HTML references, and escapes in code.
ESCAPE = re.compile(
    r"&#x([0-9A-Fa-f]{2,6});|&#([0-9]{2,7});"
    r"|\\u\{([0-9A-Fa-f]{2,6})\}|\\U([0-9A-Fa-f]{8})"
    r"|\\u([Dd][89ABab][0-9A-Fa-f]{2})\\u([Dd][C-Fc-f][0-9A-Fa-f]{2})"
    r"|\\u([0-9A-Fa-f]{4})"
)


def escaped(match):
    """The character an escape stands for, or nothing if there is no such character."""
    xml_hex, xml_decimal, braced, long, high, low, short = match.groups()
    if high:
        code = 0x10000 + ((int(high, 16) - 0xD800) << 10) + (int(low, 16) - 0xDC00)
    elif xml_decimal:
        code = int(xml_decimal)
    else:
        code = int(xml_hex or braced or long or short, 16)
    return chr(code) if code <= 0x10FFFF else ""


def decode(data):
    """The text of a file, or None if it is not a text file."""
    if data.startswith((b"\xff\xfe", b"\xfe\xff")):
        return data.decode("utf-16", errors="replace")
    if b"\x00" in data:
        return None
    return data.decode("utf-8", errors="replace")


def find(text):
    """The (line number, code point) of each emoji in a text."""
    for number, line in enumerate(text.split("\n"), 1):
        found = EMOJI.findall(line)
        for match in ESCAPE.finditer(line):
            found += EMOJI.findall(escaped(match))
        for character in found:
            yield number, f"U+{ord(character):04X}"


def tracked(root):
    listing = subprocess.run(
        ["git", "-C", str(root), "ls-files", "-z"], check=True, capture_output=True
    ).stdout
    return [name for name in listing.decode("utf-8").split("\0") if name]


def check(root, names):
    """One message for each emoji in the named files, and in their names."""
    problems = []
    for name in names:
        problems += [f"{name!a}: emoji {code} in the file name" for _, code in find(name)]
        path = root / name
        if not path.is_file():
            continue
        text = decode(path.read_bytes())
        if text is None:
            continue
        problems += [f"{name}:{line}: emoji {code}" for line, code in find(text)]
    return problems


def main():
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent
    problems = check(root, tracked(root))
    for problem in problems:
        print(f"error: {problem}", file=sys.stderr)
    if problems:
        print("Use words, or the app's vector icons, instead.", file=sys.stderr)
        return 1
    print("No emoji in the repository.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
