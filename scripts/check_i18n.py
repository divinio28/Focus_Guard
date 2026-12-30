#!/usr/bin/env python3
"""Checks that French and English stay in step. Uses only the standard library.

- Both string files have the same entries, placeholders and plural forms.
- Every string is used, and no user-facing text is written in Kotlin.
- Each translated document has the same headings structure as its counterpart.
- The links and images of those documents lead to files of the repository that exist.
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "apps/android/app/src/main"
DOCUMENTS = [
    ("README.md", "README.fr.md"),
    ("CONTRIBUTING.md", "CONTRIBUTING.fr.md"),
    ("SECURITY.md", "SECURITY.fr.md"),
    ("docs/user-guide.md", "docs/guide-utilisation.fr.md"),
]
# A Markdown link or image, or the address of an HTML one.
LINK = re.compile(r'\]\(([^)\s]+)\)|(?:src|href)="([^"]+)"')
PLURALS = {"en": {"one", "other"}, "fr": {"one", "many", "other"}}
# With its flags, such as the grouping of thousands: both languages must ask for the same.
PLACEHOLDER = re.compile(r"%(?:\d+\$)?[-,0-9]*[a-zA-Z]")
# Text passed directly to a composable or an accessibility label.
HARDCODED = re.compile(
    r'(?:\bText\(\s*(?:text\s*=\s*)?|\btext\s*=\s*|contentDescription\s*=\s*)"[^"$]*[^\W\d_]{2}'
)


def load(path):
    """Returns {name: {form: text}} and the names marked as not translatable."""
    entries, fixed = {}, set()
    for node in ET.parse(path).getroot():
        name = node.get("name")
        if node.tag == "string":
            entries[name] = {"": node.text or ""}
        elif node.tag == "plurals":
            entries[name] = {item.get("quantity"): item.text or "" for item in node}
        if node.get("translatable") == "false":
            fixed.add(name)
    return entries, fixed


def check_strings(problems):
    english, fixed = load(APP / "res/values/strings.xml")
    french, _ = load(APP / "res/values-fr/strings.xml")
    expected = set(english) - fixed
    for name in sorted(expected - set(french)):
        problems.append(f"values-fr is missing '{name}'")
    for name in sorted(set(french) - expected):
        problems.append(f"values-fr has unexpected '{name}'")
    for name in sorted(expected & set(french)):
        placeholders = set()
        for language, forms in (("en", english[name]), ("fr", french[name])):
            if "" not in forms and set(forms) != PLURALS[language]:
                problems.append(f"{language} '{name}' needs plural forms {sorted(PLURALS[language])}")
            for text in forms.values():
                if not text.strip():
                    problems.append(f"{language} '{name}' is empty")
                placeholders.add(tuple(sorted(PLACEHOLDER.findall(text))))
        if len(placeholders) > 1:
            problems.append(f"'{name}' uses different placeholders across languages or forms")
    return set(english)


def check_sources(names, problems):
    used = set()
    for path in sorted((APP / "kotlin").rglob("*.kt")):
        source = path.read_text(encoding="utf-8")
        used |= set(re.findall(r"R\.(?:string|plurals)\.(\w+)", source))
        for match in HARDCODED.finditer(source):
            line = source.count("\n", 0, match.start()) + 1
            problems.append(f"{path.relative_to(ROOT)}:{line} has hardcoded text")
    used |= set(re.findall(r"@string/(\w+)", (APP / "AndroidManifest.xml").read_text()))
    for name in sorted(names - used):
        problems.append(f"string '{name}' is never used")


def headings(path):
    text = re.sub(r"```.*?```", "", path.read_text(encoding="utf-8"), flags=re.S)
    return [len(marks) for marks in re.findall(r"^(#+) ", text, flags=re.M)]


def check_links(path, problems):
    for match in LINK.finditer(path.read_text(encoding="utf-8")):
        target = (match[1] or match[2]).split("#")[0]
        if target and "://" not in target and not target.startswith("mailto:"):
            if not (path.parent / target).exists():
                name = path.relative_to(ROOT).as_posix()
                problems.append(f"{name} points to '{target}', which does not exist")


def check_documents(problems):
    for pair in DOCUMENTS:
        english, french = (ROOT / name for name in pair)
        if not (english.exists() and french.exists()):
            problems.append(f"{pair[0]} and {pair[1]} must both exist")
            continue
        if headings(english) != headings(french):
            problems.append(f"{pair[0]} and {pair[1]} have different sections")
        check_links(english, problems)
        check_links(french, problems)


def main():
    problems = []
    names = check_strings(problems)
    check_sources(names, problems)
    check_documents(problems)
    for problem in problems:
        print(f"error: {problem}")
    if problems:
        return 1
    print(f"French and English match: {len(names)} strings, {len(DOCUMENTS)} documents.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
