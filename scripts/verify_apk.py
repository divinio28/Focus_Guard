#!/usr/bin/env python3
"""Checks a signed release APK: signature, identity, permissions and native code.

    verify_apk.py APK --version 1.2.3 --build-tools $ANDROID_HOME/build-tools/36.0.0
"""

import argparse
import re
import shutil
import struct
import subprocess
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from release import ABIS, GRADLE, ROOT, ReleaseError, certificate, find

LIBRARIES = ["libfocus_ffi.so", "libjnidispatch.so"]
PAGE_16_KB = 16 * 1024

# Android permissions the app may request. Each one must be explained in
# docs/privacy/data.md. The first three serve the end-of-session alert, the next ones
# protection.
ALLOWED_PERMISSIONS = {
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.SCHEDULE_EXACT_ALARM",
    "android.permission.USE_EXACT_ALARM",
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    # Reminders about apps, only when the user turns them on.
    "android.permission.PACKAGE_USAGE_STATS",
    "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
}


def check_badging(badging, package, version):
    """Checks the output of `aapt2 dump badging`."""
    problems = []
    name = find(r"^package: name='([^']+)'", badging, "the package name")
    if name != package:
        problems.append(f"package is {name}, expected {package}")
    found = find(r"^package: .*versionName='([^']*)'", badging, "the version name")
    if found != version:
        problems.append(f"version is {found}, expected {version}")
    if re.search(r"^application-debuggable", badging, flags=re.M):
        problems.append("the APK is debuggable")
    requested = set(re.findall(r"^uses-permission[^:]*: name='([^']+)'", badging, flags=re.M))
    # AndroidX declares this one for the app itself. It gives access to nothing.
    own = f"{package}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
    for permission in sorted(requested - ALLOWED_PERMISSIONS - {own}):
        problems.append(f"unexpected permission {permission}")
    return problems


def check_signers(report, expected):
    """Checks the output of `apksigner verify --print-certs`."""
    signers = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", report))
    if signers != {expected}:
        return [f"signed by {sorted(signers) or 'nobody'}, expected {expected}"]
    return []


def load_alignment(library):
    """Returns the smallest alignment of the loadable segments of a 64-bit ELF file."""
    if library[:5] != b"\x7fELF\x02":
        raise ReleaseError("not a 64-bit ELF library")
    (offset,) = struct.unpack_from("<Q", library, 32)
    size, count = struct.unpack_from("<HH", library, 54)
    alignments = []
    for index in range(count):
        start = offset + index * size
        (kind,) = struct.unpack_from("<I", library, start)
        if kind == 1:  # PT_LOAD
            alignments.append(struct.unpack_from("<Q", library, start + 48)[0])
    if not alignments:
        raise ReleaseError("the library has no loadable segment")
    return min(alignments)


def check_libraries(apk):
    problems = []
    with zipfile.ZipFile(apk) as archive:
        names = set(archive.namelist())
        for abi in ABIS:
            for library in LIBRARIES:
                path = f"lib/{abi}/{library}"
                if path not in names:
                    problems.append(f"{path} is missing")
                elif "64" in abi and load_alignment(archive.read(path)) < PAGE_16_KB:
                    problems.append(f"{path} is not aligned for 16 KB pages")
    return problems


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build-tools", type=Path, required=True)
    args = parser.parse_args()

    def tool(name, *arguments):
        # which() also finds apksigner.bat and aapt2.exe on Windows.
        path = shutil.which(name, path=str(args.build_tools))
        if not path:
            raise ReleaseError(f"{name} is not in {args.build_tools}")
        result = subprocess.run([path, *arguments], capture_output=True, text=True)
        if result.returncode != 0:
            raise ReleaseError(f"{name} failed:\n{result.stdout}{result.stderr}")
        return result.stdout

    try:
        package = find(r'^\s*applicationId = "(.+)"', (ROOT / GRADLE).read_text(encoding="utf-8"), "applicationId")
        signers = tool("apksigner", "verify", "--print-certs", args.apk)
        problems = check_signers(signers, certificate(ROOT))
        problems += check_badging(tool("aapt2", "dump", "badging", args.apk), package, args.version)
        problems += check_libraries(args.apk)
        tool("zipalign", "-c", "-P", "16", "4", args.apk)
    except ReleaseError as error:
        problems = [str(error)]
    for problem in problems:
        print(f"error: {problem}", file=sys.stderr)
    if problems:
        return 1
    print(f"{args.apk.name}: signature, identity, permissions and native code are correct.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
