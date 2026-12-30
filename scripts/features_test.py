#!/usr/bin/env python3
"""Uses the app's features on the connected device, then checks that site blocking, the history
and the notifications still work.

    features_test.py APK EVIDENCE_DIR [PACKAGE]

The same needs as protection_test.py. It installs the APK afresh, so it removes the app and
its data first.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

import protection_test
import smoke_test
from protection_test import close_keyboard, expect, scroll_to, shown, type_text
from smoke_test import SmokeError, adb, app_text, tap, wait_for

BLOCKED = "neverssl.com"
NOTE = "calm"
COMMITMENT = "walk"
# Names of an app and its package: the first one installed is used.
REMINDED_APPS = (
    ("Chrome", "com.android.chrome"),
    ("Clock", "com.google.android.deskclock"),
    ("Clock", "com.android.deskclock"),
)
# The shortest session the app offers, and time for Android to ring.
SESSION_WAIT_SECONDS = 180


def open_app(package):
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")


def reopen(package):
    adb("shell", "am", "force-stop", package)
    open_app(package)


def turn_protection_on():
    tap(app_text("nav_protection"))
    protection_test.add_site("protection_block_field", "protection_block_add", BLOCKED)
    checked = protection_test.has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")
    scroll_to(app_text("protection_turn_on"), down=False)
    tap(app_text("protection_turn_on"))
    protection_test.answer_dialogs(working)


def tap_last(text):
    """Taps the last thing on screen with this text, such as the button of a dialog."""
    screen = smoke_test.read_screen() or ""
    found = [
        node
        for node in ET.fromstring(screen).iter("node")
        if text in (node.get("text"), node.get("content-desc"))
    ]
    if not found:
        raise SmokeError(f"'{text}' is not on screen")
    left, top, right, bottom = map(int, re.findall(r"-?\d+", found[-1].get("bounds")))
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def check_blocking():
    expect([BLOCKED], False, "a listed site is refused")
    expect(["example.com"], True, "other sites pass")


def open_sos():
    tap(app_text("nav_home"))
    tap(app_text("sos_button"))
    wait_for(app_text("sos_stop"))


def check_sos(package, screenshot):
    open_sos()
    screen = smoke_test.read_screen() or ""
    if not any(app_text(name) in screen for name in ("sos_inhale", "sos_exhale")):
        raise SmokeError("the pause shows no breathing")
    screenshot("sos")
    tap(app_text("sos_stop"))
    wait_for(app_text("sos_button"))

    open_sos()
    scroll_to(app_text("sos_note_field"))
    type_text(app_text("sos_note_field"), NOTE)
    close_keyboard()
    scroll_to(app_text("sos_note_keep"))
    tap(app_text("sos_note_keep"))
    scroll_to(app_text("sos_note_erase"))

    reopen(package)
    open_sos()
    scroll_to(NOTE)
    print("ok: the note is still there after the app was stopped")
    scroll_to(app_text("sos_note_erase"))
    tap(app_text("sos_note_erase"))
    time.sleep(2)
    if shown(NOTE):
        raise SmokeError("the erased note is still shown")
    adb("shell", "input", "keyevent", "BACK")
    wait_for(app_text("sos_button"))
    print("ok: the pause starts, stops, keeps a note and erases it")


def check_commitments(package, screenshot):
    def open_commitments():
        tap(app_text("nav_home"))
        scroll_to(app_text("habits_open"))
        tap(app_text("habits_open"))
        wait_for(app_text("habits_close"))

    open_commitments()
    scroll_to(app_text("habits_new"))
    type_text(app_text("habits_new"), COMMITMENT)
    close_keyboard()
    scroll_to(app_text("habits_add"))
    tap(app_text("habits_add"))
    scroll_to(app_text("habits_kept"), down=False)
    tap(app_text("habits_kept"))
    noted = app_text("habits_progress").replace("%1$d", "7").replace("%2$d", "1")
    noted = noted.replace("%3$d", "1")
    scroll_to(noted)
    screenshot("commitments")

    reopen(package)
    open_commitments()
    scroll_to(noted)
    print("ok: the commitment and its answer are still there after the app was stopped")
    scroll_to(app_text("habits_remove"))
    tap(app_text("habits_remove"))
    wait_for(app_text("cancel"))
    # The dialog's button, below the one of the card, which has the same word.
    tap_last(app_text("habits_remove"))
    time.sleep(2)
    if shown(COMMITMENT):
        raise SmokeError("the removed commitment is still shown")
    tap(app_text("habits_close"))
    wait_for(app_text("sos_button"))
    print("ok: a commitment is added, answered and removed")


def notifications():
    return adb("shell", "dumpsys notification --noredact 2>&1; true")


def wait_until(condition, seconds, failure):
    deadline = time.monotonic() + seconds
    while not condition():
        if time.monotonic() > deadline:
            raise SmokeError(failure)
        time.sleep(3)


def check_reminders(package, screenshot):
    """A reminder due at once, for an app every test image has."""
    installed = adb("shell", "pm", "list", "packages").split()
    label, other = next(
        (label, name) for label, name in REMINDED_APPS if f"package:{name}" in installed
    )
    adb("shell", "appops", "set", package, "GET_USAGE_STATS", "allow")

    def open_reminders():
        tap(app_text("nav_home"))
        scroll_to(app_text("reminders_open"))
        tap(app_text("reminders_open"))
        wait_for(app_text("habits_close"))

    open_reminders()
    tap(app_text("reminders_switch"))
    scroll_to(app_text("reminders_add"))
    tap(app_text("reminders_add"))
    scroll_in_list(label)
    tap(label)
    for _ in range(2):  # From 30 minutes down to none.
        tap(app_text("reminders_less"))
    tap(app_text("habits_save"))
    time.sleep(2)
    screenshot("reminders")
    watching = app_text("reminders_watch_title")
    wait_until(lambda: watching in notifications(), 60, "no notification says FOCUS GUARD watches")

    title = app_text("reminders_reminder_title").replace("%s", label)
    adb("shell", "monkey", "-p", other, "-c", "android.intent.category.LAUNCHER", "1")
    wait_until(lambda: title in notifications(), 90, f"no reminder about {label}")
    print("ok: a reminder is given for the chosen app, and the watch is visible")

    open_app(package)
    wait_for(app_text("habits_close"))
    scroll_to(app_text("reminders_switch"), down=False)
    tap(app_text("reminders_switch"))
    wait_until(lambda: watching not in notifications(), 30, "the watch goes on when turned off")
    tap(app_text("habits_close"))
    wait_for(app_text("sos_button"))
    print("ok: turned off, the watch stops")


def scroll_in_list(text):
    """Swipes inside the window that lists the apps, which is shorter than the screen."""
    for _ in range(20):
        if shown(text):
            return
        width, height = map(int, adb("shell", "wm", "size").split()[-1].split("x"))
        x = str(width // 2)
        adb("shell", "input", "swipe", x, str(height * 60 // 100), x, str(height * 45 // 100), "300")
        time.sleep(1)
    raise SmokeError(f"'{text}' is not in the list")


def check_large_landscape(screenshot):
    """The largest text of Android 8 to 13 is 1.3; 2.0 is the one of Android 14."""
    adb("shell", "settings", "put", "system", "font_scale", "2.0")
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    adb("shell", "settings", "put", "system", "user_rotation", "1")
    try:
        time.sleep(3)
        open_sos()
        screenshot("sos-large-landscape")
        tap(app_text("sos_stop"))
        wait_for(app_text("sos_button"))
        print("ok: the pause starts and stops in landscape with large text")
    finally:
        adb("shell", "settings", "put", "system", "user_rotation", "0")
        adb("shell", "settings", "put", "system", "font_scale", "1.0")
        time.sleep(3)


def check_session_and_history(package):
    tap(app_text("nav_focus"))
    for _ in range(20):
        tap(app_text("focus_shorter"))
    tap(app_text("focus_start"))
    time.sleep(2)
    if shown(app_text("notification_not_now")):
        tap(app_text("notification_not_now"))
    wait_for(app_text("focus_status_running"))
    deadline = time.monotonic() + SESSION_WAIT_SECONDS
    title = app_text("notification_title")
    while title not in adb("shell", "dumpsys notification --noredact 2>&1; true"):
        if time.monotonic() > deadline:
            raise SmokeError("no notification at the end of the session")
        time.sleep(5)
    print("ok: the end of the session is notified")

    reopen(package)
    tap(app_text("nav_progress"))
    wait_for(app_text("progress_sessions"))
    if shown(app_text("progress_empty")):
        raise SmokeError("the finished session is not in the history")
    scroll_to(app_text("progress_delete_all"))
    print("ok: the finished session is in the history")


def run(apk, evidence, package):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    smoke_test.wait_for_boot()
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
    if sdk >= 28:
        adb("shell", "settings", "put", "global", "private_dns_mode", "opportunistic")
    protection_test.network(True)
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("install", apk)
    if sdk >= 33:
        adb("shell", "pm", "grant", package, "android.permission.POST_NOTIFICATIONS")
    expect([BLOCKED, "example.com"], True, "the device has Internet")

    open_app(package)
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    turn_protection_on()
    check_blocking()

    check_sos(package, screenshot)
    check_commitments(package, screenshot)
    check_reminders(package, screenshot)
    check_large_landscape(screenshot)
    check_session_and_history(package)

    # The app was stopped on the way: protection has to be back, as after any such stop.
    open_app(package)
    check_blocking()


def main():
    if len(sys.argv) not in (3, 4):
        print(__doc__, file=sys.stderr)
        return 2
    apk, evidence = sys.argv[1], Path(sys.argv[2])
    package = sys.argv[3] if len(sys.argv) == 4 else smoke_test.PACKAGE
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        run(apk, evidence, package)
        passed = True
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "features-logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )
    print("The features work, and blocking, history and notifications still do.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
