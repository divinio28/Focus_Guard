#!/usr/bin/env python3
"""Release bookkeeping. Uses only the standard library.

    release.py check TAG    Fails unless versions, changelog and signing are ready.
    release.py notes TAG APK    Prints the notes for a draft release.
"""

import argparse
import hashlib
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GRADLE = "apps/android/app/build.gradle.kts"
CATALOG = "apps/android/gradle/libs.versions.toml"
CERTIFICATE = "releases/signing-certificate.sha256"
ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"]
ANDROID_NAMES = {26: "8.0", 27: "8.1", 28: "9", 29: "10", 30: "11", 31: "12"}
# https://semver.org, without build metadata, which has no use in an APK name.
_NUMBER = r"(?:0|[1-9]\d*)"
_LABEL = rf"(?:{_NUMBER}|\d*[a-zA-Z-][0-9a-zA-Z-]*)"
TAG = re.compile(rf"v({_NUMBER}\.{_NUMBER}\.{_NUMBER}(?:-{_LABEL}(?:\.{_LABEL})*)?)")


class ReleaseError(Exception):
    """Something that must be fixed before releasing."""


def find(pattern, text, what):
    match = re.search(pattern, text, flags=re.M)
    if not match:
        raise ReleaseError(f"cannot find {what}")
    return match.group(1)


def parse_tag(tag):
    match = TAG.fullmatch(tag)
    if not match:
        raise ReleaseError(f"'{tag}' is not a tag like v1.2.3 or v1.2.3-beta.1")
    return match.group(1)


def version_code(gradle):
    return int(find(r"^\s*versionCode = (\d+)", gradle, "versionCode"))


def changelog_section(version, changelog):
    """Returns the text under '## [version] - YYYY-MM-DD'."""
    heading = rf"^## \[{re.escape(version)}\] - \d{{4}}-\d{{2}}-\d{{2}}$\n"
    match = re.search(heading + r"(.*?)(?=^## |\Z)", changelog, flags=re.M | re.S)
    if not match:
        raise ReleaseError(f"CHANGELOG.md has no dated section for {version}")
    section = match.group(1).strip()
    for language in ("English", "Français"):
        body = re.search(rf"^### {language}$(.*?)(?=^### |\Z)", section, flags=re.M | re.S)
        if not body or not re.search(r"^- \S", body.group(1), flags=re.M):
            raise ReleaseError(f"the changelog for {version} has no entries under '{language}'")
    return section


def certificate(root):
    path = root / CERTIFICATE
    if not path.exists():
        raise ReleaseError(f"{CERTIFICATE} is missing: see docs/release-process.md")
    fingerprint = path.read_text(encoding="utf-8").strip().replace(":", "").lower()
    if not re.fullmatch(r"[0-9a-f]{64}", fingerprint):
        raise ReleaseError(f"{CERTIFICATE} must contain one SHA-256 fingerprint")
    return fingerprint


def previous_version_codes(root, tag):
    """Reads versionCode from every other release tag. Needs the full Git history."""

    def git(*args):
        result = subprocess.run(["git", *args], cwd=root, capture_output=True, text=True)
        if result.returncode != 0:
            raise ReleaseError(f"git {args[0]} failed: {result.stderr.strip()}")
        return result.stdout

    codes = {}
    for other in git("tag", "--list", "v*").split():
        if other != tag and TAG.fullmatch(other):
            codes[other] = version_code(git("show", f"{other}:{GRADLE}"))
    return codes


def check(root, tag):
    version = parse_tag(tag)
    gradle = (root / GRADLE).read_text(encoding="utf-8")
    found = {
        "versionName": find(r'^\s*versionName = "(.+)"', gradle, "versionName"),
        "Cargo.toml version": find(
            r'^version = "(.+)"', (root / "Cargo.toml").read_text(encoding="utf-8"), "the Cargo version"
        ),
    }
    for name, value in found.items():
        if value != version:
            raise ReleaseError(f"{name} is {value}, but the tag says {version}")
    code = version_code(gradle)
    for other, used in previous_version_codes(root, tag).items():
        if used >= code:
            raise ReleaseError(f"versionCode {code} must be above {used}, used by {other}")
    changelog_section(version, (root / "CHANGELOG.md").read_text(encoding="utf-8"))
    certificate(root)
    return version


def notes(root, tag, apk):
    version = parse_tag(tag)
    changes = changelog_section(version, (root / "CHANGELOG.md").read_text(encoding="utf-8"))
    api = int(find(r'^minSdk = "(\d+)"', (root / CATALOG).read_text(encoding="utf-8"), "minSdk"))
    if api not in ANDROID_NAMES:
        raise ReleaseError(f"add the Android name of API {api} to ANDROID_NAMES")
    android = f"Android {ANDROID_NAMES[api]} (API {api})"
    checksum = hashlib.sha256(apk.read_bytes()).hexdigest()
    abis = ", ".join(f"`{abi}`" for abi in ABIS)
    return f"""\
**Official FOCUS GUARD build / Version officielle de FOCUS GUARD**

{changes}

## Install / Installer

**English.** Requires {android} or later. Download `{apk.name}` below, open it on your phone, and allow your browser or file manager to install apps when Android asks. To update, install the new version over the old one.

**Français.** Nécessite {android} ou une version ultérieure. Téléchargez `{apk.name}` ci-dessous, ouvrez le fichier sur votre téléphone et autorisez votre navigateur ou gestionnaire de fichiers à installer des applications quand Android le demande. Pour une mise à jour, installez la nouvelle version par-dessus l'ancienne.

## Check the file / Vérifier le fichier

| | |
| --- | --- |
| CPU / Processeurs | {abis} |
| APK SHA-256 | `{checksum}` |
| Certificate / Certificat SHA-256 | `{certificate(root)}` |

## Validation

- [x] Rust and Kotlin tests, signature, permissions, architectures (automatic / automatique)
- [x] Install, launch and focus session on emulators (automatic / automatique)
- [ ] Manual checks on a real device / Vérifications manuelles sur un appareil réel: _device, Android version, tester_
- [ ] No known critical defect / Aucun défaut critique connu
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check").add_argument("tag")
    notes_parser = commands.add_parser("notes")
    notes_parser.add_argument("tag")
    notes_parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    try:
        if args.command == "check":
            print(f"Ready to build {check(ROOT, args.tag)}.")
        else:
            print(notes(ROOT, args.tag, args.apk))
    except ReleaseError as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
