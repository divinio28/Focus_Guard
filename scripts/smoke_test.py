#!/usr/bin/env python3
"""Installs an APK on the connected device and uses it like a person would.

    smoke_test.py APK EVIDENCE_DIR

Skips the introduction, runs a focus session, which goes through the Rust library,
finds it in the history, then switches the app to French. It needs a device in English with a fresh install, normally an emulator.
Screenshots and logs go to EVIDENCE_DIR.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "apps/android/app/src/main/res"
ACTIVITY = "org.focusguard.app.MainActivity"
PACKAGE = "io.github.divinio28.focusguard"
TIMEOUT_SECONDS = 60


class SmokeError(Exception):
    """The app did not behave as expected."""


def adb(*args, binary=False):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=180)
    if result.returncode != 0:
        output = (result.stdout + result.stderr).decode(errors="replace")
        raise SmokeError(f"adb {' '.join(args)} failed:\n{output}")
    return result.stdout if binary else result.stdout.decode(errors="replace")


def app_text(name, folder="values"):
    """Reads a text from the app's resources, so the test follows wording changes."""
    for node in ET.parse(RES / folder / "strings.xml").getroot():
        if node.get("name") == name:
            return node.text.replace("\\'", "'").replace("\\u00A0", "\u00a0")
    raise SmokeError(f"no string named {name}")


def center(screen, text):
    """Finds a text or label on screen and returns the middle of its bounds."""
    for node in ET.fromstring(screen).iter("node"):
        if text in (node.get("text"), node.get("content-desc")):
            left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
            return (left + right) // 2, (top + bottom) // 2
    return None


def read_screen():
    """Returns the screen as XML, or None while it is still changing."""
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/focus-guard-screen.xml")
        screen = adb("exec-out", "cat", "/sdcard/focus-guard-screen.xml")
        ET.fromstring(screen)
        return screen
    except (SmokeError, ET.ParseError):
        return None


def wait_for(text):
    deadline = time.monotonic() + TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        screen = read_screen()
        position = center(screen, text) if screen else None
        if position:
            print(f"found: {text}")
            return position
        time.sleep(1)
    raise SmokeError(f"'{text}' did not appear")


def wait_for_either(first, second):
    """Waits for one of two texts and says which one showed up."""
    deadline = time.monotonic() + TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        screen = read_screen()
        for text in (first, second):
            if screen and center(screen, text):
                return text
        time.sleep(1)
    raise SmokeError(f"neither '{first}' nor '{second}' appeared")


def tap(text):
    x, y = wait_for(text)
    adb("shell", "input", "tap", str(x), str(y))


def run(apk, evidence):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    adb("logcat", "-b", "crash", "-c")
    adb("install", apk)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}")
    tap(app_text("intro_skip"))
    wait_for(app_text("home_tagline"))
    screenshot("1-home")

    tap(app_text("nav_focus"))
    tap(app_text("focus_start"))
    # Android 13 and later ask about notifications at the first session.
    question = app_text("notification_not_now")
    if wait_for_either(question, app_text("focus_status_running")) == question:
        tap(question)
    wait_for(app_text("focus_status_running"))
    screenshot("2-running")
    tap(app_text("focus_pause"))
    wait_for(app_text("focus_status_paused"))
    tap(app_text("focus_resume"))
    tap(app_text("focus_end"))
    wait_for(app_text("focus_ended_title"))
    screenshot("3-ended")

    # The session is in the history, read back from the database.
    tap(app_text("nav_progress"))
    wait_for(app_text("progress_last_days"))
    # The list starts below the fold on a small screen.
    adb("shell", "input", "swipe", "300", "1000", "300", "200", "300")
    wait_for(app_text("delete"))
    screenshot("4-history")

    tap(app_text("nav_settings"))
    tap(app_text("language_french"))
    wait_for(app_text("settings_language", "values-fr"))
    screenshot("5-french")

    adb("shell", "pidof", PACKAGE)  # Fails when the app is no longer running.
    if PACKAGE in adb("logcat", "-d", "-b", "crash"):
        raise SmokeError("the app crashed: see logcat.txt")


def main():
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    evidence = Path(sys.argv[2])
    evidence.mkdir(parents=True, exist_ok=True)
    try:
        run(sys.argv[1], evidence)
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        log = subprocess.run(["adb", "logcat", "-d", "-b", "all"], capture_output=True)
        (evidence / "logcat.txt").write_bytes(log.stdout)
    print("The app installs, runs a session, changes language and does not crash.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
