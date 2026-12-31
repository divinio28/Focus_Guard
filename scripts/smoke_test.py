#!/usr/bin/env python3
"""Installs an APK on the connected device and uses it like a person would.

    smoke_test.py APK EVIDENCE_DIR

Skips the introduction, runs a focus session, which goes through the Rust library,
finds it in the history, then switches the app to French. It needs a device in English
with a fresh install, normally an emulator. Screenshots and logs go to EVIDENCE_DIR;
after a failure, so does what the screen showed.

A slow emulator may report that one of its own apps isn't responding. Those windows are
hidden once the device has started, and one that still shows is closed and noted. A crash
of FOCUS GUARD, or FOCUS GUARD not responding, fails the test: Android's own reports are
read at the end, so a hidden window changes nothing.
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
# The emulator is still busy when the app first opens.
START_TIMEOUT_SECONDS = 180
NOTES = []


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


def node_text(screen, resource_id):
    for node in ET.fromstring(screen).iter("node"):
        if node.get("resource-id") == resource_id:
            return node.get("text") or ""
    return None


def close_not_responding(screen):
    """Closes a "not responding" window about another app. True if there was one."""
    if node_text(screen, "android:id/aerr_wait") is None:
        return False
    title = node_text(screen, "android:id/alertTitle") or ""
    if app_text("app_name") in title:
        raise SmokeError(f"the app is not responding: {title}")
    note = f"closed a window that isn't about the app: {title}"
    NOTES.append(note)
    print(f"note: {note}")
    for node in ET.fromstring(screen).iter("node"):
        if node.get("resource-id") == "android:id/aerr_wait":
            left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
            adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
    return True


def wait_for_boot():
    """Waits until Android has started and can install an app."""
    adb("wait-for-device")
    deadline = time.monotonic() + START_TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        try:
            if (
                adb("shell", "getprop", "sys.boot_completed").strip() == "1"
                and adb("shell", "getprop", "init.svc.bootanim").strip() != "running"
                and adb("shell", "pm", "path", "android").startswith("package:")
            ):
                # The system's own apps may stall on a slow emulator and cover the app.
                adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
                return
        except SmokeError:
            pass
        time.sleep(1)
    raise SmokeError("the device did not finish starting")


FAULT_REPORTS = ("data_app_crash", "data_app_native_crash", "data_app_anr")


def app_faults(package):
    """How many crashes and "not responding" reports Android keeps about the app."""
    count = 0
    for kind in FAULT_REPORTS:
        report = adb("shell", "dumpsys", "dropbox", "--print", kind)
        count += len(re.findall(rf"^Process: {re.escape(package)}(?::\S+)?\r?$", report, re.M))
    return count


def check_no_new_faults(package, before):
    """Fails if the app crashed or stopped responding, whether or not a window said so."""
    new = app_faults(package) - before
    if new > 0:
        raise SmokeError(f"{new} crash or not responding report(s) about the app: see logcat.txt")


def read_screen():
    """Returns the screen as XML, or None while it is still changing."""
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/focus-guard-screen.xml")
        screen = adb("exec-out", "cat", "/sdcard/focus-guard-screen.xml")
        ET.fromstring(screen)
        return screen
    except (SmokeError, ET.ParseError):
        return None


def wait_for(text, timeout=None):
    deadline = time.monotonic() + (timeout or TIMEOUT_SECONDS)
    while time.monotonic() < deadline:
        screen = read_screen()
        if screen and close_not_responding(screen):
            time.sleep(1)
            continue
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
        if screen and close_not_responding(screen):
            time.sleep(1)
            continue
        for text in (first, second):
            if screen and center(screen, text):
                return text
        time.sleep(1)
    raise SmokeError(f"neither '{first}' nor '{second}' appeared")


def tap(text):
    x, y = wait_for(text)
    adb("shell", "input", "tap", str(x), str(y))


def scroll_down_to(text):
    """Swipes in the middle of the screen, clear of the buttons fixed at the bottom."""
    width, height = map(int, adb("shell", "wm", "size").split()[-1].split("x"))
    x, start, end = str(width // 2), str(height * 60 // 100), str(height * 30 // 100)
    for _ in range(8):
        screen = read_screen()
        if screen and close_not_responding(screen):
            continue
        if screen and center(screen, text):
            return
        adb("shell", "input", "swipe", x, start, x, end, "300")
        time.sleep(1)
    raise SmokeError(f"could not scroll to '{text}'")


def run(apk, evidence):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    NOTES.clear()
    wait_for_boot()
    faults = app_faults(PACKAGE)
    adb("logcat", "-b", "crash", "-c")
    adb("install", apk)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{ACTIVITY}")
    wait_for(app_text("intro_skip"), START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    wait_for(app_text("home_tagline"))
    screenshot("1-home")

    tap(app_text("sos_button"))
    wait_for(app_text("sos_stop"))
    tap(app_text("sos_stop"))
    scroll_down_to(app_text("habits_open"))
    tap(app_text("habits_open"))
    wait_for(app_text("habits_close"))
    tap(app_text("habits_close"))
    wait_for(app_text("sos_button"))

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
    if f"ANR in {PACKAGE}" in adb("logcat", "-d", "-b", "system"):
        raise SmokeError("the app stopped responding: see logcat.txt")
    check_no_new_faults(PACKAGE, faults)


def save(evidence, name, read):
    """Writes what read() returns. Collecting evidence never hides the real failure."""
    try:
        (evidence / name).write_bytes(read())
    except (SmokeError, subprocess.TimeoutExpired, OSError) as error:
        print(f"could not save {name}: {error}", file=sys.stderr)


def save_screen(evidence):
    """What the screen shows when the test fails."""

    def hierarchy():
        adb("shell", "rm", "-f", "/sdcard/focus-guard-screen.xml")  # Not an older one.
        adb("shell", "uiautomator", "dump", "/sdcard/focus-guard-screen.xml")
        return adb("exec-out", "cat", "/sdcard/focus-guard-screen.xml", binary=True)

    save(evidence, "failure.png", lambda: adb("exec-out", "screencap", "-p", binary=True))
    save(evidence, "failure.xml", hierarchy)


def main():
    if len(sys.argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    evidence = Path(sys.argv[2])
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        run(sys.argv[1], evidence)
        passed = True
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            save_screen(evidence)
        if NOTES:
            (evidence / "notes.txt").write_text("\n".join(NOTES) + "\n", encoding="utf-8")
        save(evidence, "logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True))
    print("The app installs, runs a session, changes language and does not crash.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
