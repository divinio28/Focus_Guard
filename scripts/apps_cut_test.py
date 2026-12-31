#!/usr/bin/env python3
"""Cuts one app off the network, on the connected device, and checks who is cut.

    apps_cut_test.py APK EVIDENCE_DIR [PACKAGE]

The same needs as protection_test.py, plus the Android SDK (ANDROID_HOME) and `keytool`,
to build the small app that gets cut. Its signing key is made for the run and thrown away.
It installs the APK afresh, so it removes the app and its data first.
"""

import os
import secrets
import subprocess
import sys
import tempfile
import time
import zipfile
from pathlib import Path

import protection_test
import smoke_test
from smoke_test import SmokeError, adb, app_text, tap, wait_for

PROBE = "test.probe"
SOURCES = Path(__file__).with_name("probe")


class Inconclusive(SmokeError):
    """The probe had no Internet to begin with, so cutting it would prove nothing."""


def tool(path):
    """A tool of the Android SDK; some are scripts with another suffix on Windows."""
    for suffix in ("", ".exe", ".bat"):
        if path.with_name(path.name + suffix).is_file():
            return str(path.with_name(path.name + suffix))
    raise SmokeError(f"{path} is missing")


def build_probe(folder):
    sdk = Path(os.environ["ANDROID_HOME"])
    build_tools = max((sdk / "build-tools").iterdir(), key=lambda p: version_key(p.name))
    platform = max(sdk.glob("platforms/*/android.jar"), key=lambda p: p.stat().st_mtime)
    key, unaligned, apk = folder / "key", folder / "unaligned.apk", folder / "probe.apk"
    java = os.environ.get("JAVA_HOME")
    keytool = str(Path(java, "bin", "keytool")) if java else "keytool"
    javac = str(Path(java, "bin", "javac")) if java else "javac"
    classes = folder / "classes"
    # Protects a key that is deleted with the folder it is in.
    password = secrets.token_hex(8)
    commands = [
        [keytool, "-genkeypair", "-keystore", key, "-storepass", password, "-keypass", password,
         "-alias", "probe", "-keyalg", "RSA", "-validity", "1", "-dname", "CN=probe"],
        [javac, "--release", "8", "-classpath", platform, "-d", classes, SOURCES / "Main.java"],
        [tool(build_tools / "d8"), "--min-api", "26", "--lib", platform, "--output", folder,
         classes / "test" / "probe" / "Main.class"],
        [tool(build_tools / "aapt2"), "link", "-I", platform, "--manifest",
         SOURCES / "AndroidManifest.xml", "-o", unaligned],
    ]
    sign = [tool(build_tools / "apksigner"), "sign", "--ks", key, "--ks-pass",
            f"pass:{password}", apk]
    for command in commands:
        run_tool(command)
    with zipfile.ZipFile(unaligned, "a") as archive:
        archive.write(folder / "classes.dex", "classes.dex")
    run_tool([tool(build_tools / "zipalign"), "4", unaligned, apk])
    run_tool(sign)
    return apk


def run_tool(command):
    subprocess.run(command, check=True, capture_output=True, timeout=180)


def version_key(name):
    return [int(part) if part.isdigit() else 0 for part in name.split(".")]


def shell_answer():
    """What a web server answers to the shell, which is never cut. Empty if nothing."""
    # The input stays open for a moment: closing it at once makes nc drop the answer.
    script = (
        "(printf 'GET / HTTP/1.0\\r\\nHost: example.com\\r\\n\\r\\n'; sleep 4)"
        " | timeout 10 nc example.com 80 2>&1 | head -1"
    )
    return adb("shell", script).strip()


def probe_answer(package):
    """Starts the probe afresh, waits for what it got, and comes back to the app."""
    number = str(time.monotonic_ns())
    adb("shell", "am", "start", "-S", "-n", f"{PROBE}/.Main", "--es", "n", number)
    line = ""
    # Looking a name up may take most of a minute before it gives up: starting the probe
    # again before that would never let it answer.
    deadline = time.monotonic() + 60
    while not line and time.monotonic() < deadline:
        time.sleep(1)
        for entry in adb("logcat", "-d", "-s", "FocusProbe").splitlines():
            if f"#{number} " in entry:
                line = entry.split(f"#{number} ", 1)[1].strip()
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    return line


def expect_answer(ask, reached, why):
    deadline = time.monotonic() + 150
    while True:
        line = ask()
        if line.startswith("HTTP/") if reached else "ConnectException" in line:
            print(f"ok: {why}")
            return
        if time.monotonic() > deadline:
            raise SmokeError(f"{why}: got '{line}'")
        time.sleep(2)


def scroll_list_to(text):
    """Swipes a list in the middle of the screen until a text shows up."""
    width, height = map(int, adb("shell", "wm", "size").split()[-1].split("x"))
    x = str(width // 2)
    for _ in range(20):
        if protection_test.shown(text):
            return
        adb("shell", "input", "swipe", x, str(height * 62 // 100), x, str(height * 40 // 100),
            "400")
        time.sleep(1)
    raise SmokeError(f"could not find '{text}' in the list")


def run(apk, evidence, package, folder):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    smoke_test.wait_for_boot()
    faults = smoke_test.app_faults(package)
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
    protection_test.network(True)
    for name in (package, PROBE):
        subprocess.run(["adb", "uninstall", name], capture_output=True, timeout=180)
    adb("install", apk)

    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    tap(app_text("nav_protection"))

    if sdk < 29:
        protection_test.scroll_to(app_text("apps_needs_android_10"))
        screenshot("apps-unavailable")
        print("ok: before Android 10 the screen says why apps can't be cut")
        return

    adb("install", str(build_probe(folder)))
    probe = lambda: probe_answer(package)
    try:
        expect_answer(probe, True, "the probe reaches the Internet before the cut")
    except SmokeError as error:
        raise Inconclusive(str(error)) from error
    checked = protection_test.has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")
    tap(app_text("protection_turn_on"))
    protection_test.answer_dialogs(working)

    choose = app_text("apps_choose").replace("%1$d", "0")
    protection_test.scroll_to(choose)
    tap(choose)
    scroll_list_to("Probe")
    tap("Probe")
    tap(app_text("apps_done"))
    protection_test.scroll_to(app_text("apps_cut_now"))
    tap(app_text("apps_cut_now"))
    tap(app_text("protection_continue"))
    protection_test.scroll_to(app_text("apps_cutting"))
    screenshot("apps-cut")

    expect_answer(probe, False, "the chosen app is cut")
    expect_answer(shell_answer, True, "other apps keep the Internet")
    protection_test.expect(["example.org"], True, "names still resolve during the cut")

    protection_test.scroll_to(app_text("apps_stop"), down=False)
    tap(app_text("apps_stop"))
    expect_answer(probe, True, "the app gets the Internet back when the cut stops")
    if package in adb("logcat", "-d", "-b", "crash"):
        raise SmokeError("the app crashed: see logcat.txt")
    smoke_test.check_no_new_faults(package, faults)


def main():
    if len(sys.argv) not in (3, 4):
        print(__doc__, file=sys.stderr)
        return 2
    apk, evidence = sys.argv[1], Path(sys.argv[2])
    package = sys.argv[3] if len(sys.argv) == 4 else smoke_test.PACKAGE
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        with tempfile.TemporaryDirectory() as folder:
            run(apk, evidence, package, Path(folder))
        passed = True
    except Inconclusive as error:
        print(f"inconclusive: {error}", file=sys.stderr)
        return 3
    except (SmokeError, subprocess.SubprocessError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "apps-logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )
    print("Cutting apps cuts what was chosen, and only that.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
