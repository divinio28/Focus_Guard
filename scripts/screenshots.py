#!/usr/bin/env python3
"""Takes the screenshots of the README and the user guides, in English and in French.

    screenshots.py APK [PACKAGE]

It needs an emulator in English, Android 13 or later, with Internet access. It installs the APK
afresh, uses the app as a person would, and writes docs/images/en and docs/images/fr. The focus
sessions shown in Progress are real ones of one minute. The status bar is put in Android's demo
mode: fixed time, full battery, no notification. The only site shown is example.com.
"""

import subprocess
import sys
import time

import smoke_test
from protection_test import close_keyboard, tunnel_up, type_text
from smoke_test import ROOT, SmokeError, adb, app_text, tap, wait_for

IMAGES = ROOT / "docs/images"
MAX_BYTES = 200_000
FOLDERS = {"en": "values", "fr": "values-fr"}
LOCALES = {"en": "en-US", "fr": "fr-FR"}
SHORT_SESSIONS = 2
SHOWN_MINUTES = 25
# The application id being shown, set for each language.
PACKAGE_NAME = []


def words(name, language):
    return app_text(name, FOLDERS[language])


def demo(command, *extras):
    adb("shell", "am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command", command,
        *extras)


def clean_status_bar():
    adb("shell", "settings", "put", "global", "sysui_demo_allowed", "1")
    demo("enter")
    demo("clock", "-e", "hhmm", "1000")
    demo("battery", "-e", "level", "100", "-e", "plugged", "false")
    demo("network", "-e", "wifi", "show", "-e", "level", "4", "-e", "fully", "true")
    demo("network", "-e", "mobile", "hide")
    demo("notifications", "-e", "visible", "false")


def size():
    return map(int, adb("shell", "wm", "size").split()[-1].split("x"))


def swipe(down):
    width, height = size()
    start, end = (height * 70 // 100, height * 35 // 100)
    if not down:
        start, end = end, start
    adb("shell", "input", "swipe", str(width // 2), str(start), str(width // 2), str(end), "400")
    time.sleep(1.5)


def on_screen(text):
    screen = smoke_test.read_screen()
    if screen and smoke_test.close_not_responding(screen):
        return False
    return bool(screen) and smoke_test.center(screen, text) is not None


def reach(text, down=True):
    for _ in range(12):
        if on_screen(text):
            return
        swipe(down)
    raise SmokeError(f"could not scroll to '{text}'")


def top():
    for _ in range(6):
        swipe(False)


def page(name, language):
    tap(words(name, language))
    time.sleep(1)


def shot(name, language):
    time.sleep(3)  # Animations and short messages are over.
    clean_status_bar()
    time.sleep(1)
    image = adb("exec-out", "screencap", "-p", binary=True)
    if len(image) > MAX_BYTES:
        raise SmokeError(f"{name}.png is {len(image)} bytes: make the screen smaller")
    folder = IMAGES / language
    folder.mkdir(parents=True, exist_ok=True)
    (folder / f"{name}.png").write_bytes(image)
    print(f"taken: {language}/{name}.png, {len(image) // 1000} KB")


def start_session(language, minutes=None):
    page("nav_focus", language)
    if on_screen(words("focus_new", language)):
        tap(words("focus_new", language))
    if minutes == 1:
        for _ in range(20):
            tap(words("focus_shorter", language))
    else:
        # The usual length, not what was chosen for the short sessions before.
        # The preset says "25 minutes" in both languages.
        tap(f"{SHOWN_MINUTES} minutes")
    tap(words("focus_start", language))
    time.sleep(2)
    if on_screen(words("notification_not_now", language)):
        tap(words("notification_not_now", language))
    wait_for(words("focus_status_running", language))


def turn_protection_on(language, consent=None):
    page("nav_protection", language)
    top()
    tap(words("protection_turn_on", language))
    if consent:
        wait_for(words("protection_continue", language))
        shot(consent, language)
    working = words("protection_active_title", language)
    buttons = [words("protection_continue", language), "OK", "Allow", "ALLOW"]
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        screen = smoke_test.read_screen()
        if not screen or smoke_test.close_not_responding(screen):
            continue
        if smoke_test.center(screen, working):
            return
        for button in buttons:
            position = smoke_test.center(screen, button)
            if position:
                adb("shell", "input", "tap", str(position[0]), str(position[1]))
                break
        time.sleep(1)
    raise SmokeError("protection did not become active")


def block_example(language):
    page("nav_protection", language)
    top()
    button = words("protection_block_add", language)
    reach(button)
    type_text(words("protection_block_field", language), "example.com")
    close_keyboard()
    tap(button)
    time.sleep(2)


def scrolled_shot(name, language, text):
    reach(words(text, language))
    shot(name, language)


def take_all(language):
    page("nav_settings", language)
    top()
    shot("settings", language)

    start_session(language)
    shot("session", language)

    # With a session running, as on any ordinary day.
    page("nav_home", language)
    top()
    shot("home", language)

    tap(words("sos_button", language))
    wait_for(words("sos_stop", language))
    shot("sos", language)
    tap(words("sos_stop", language))

    commitment = "Walk" if language == "en" else "Marcher"
    reach(words("habits_open", language))
    tap(words("habits_open", language))
    reach(words("habits_new", language))
    type_text(words("habits_new", language), commitment)
    close_keyboard()
    reach(words("habits_add", language))
    tap(words("habits_add", language))
    top()
    tap(words("habits_kept", language))
    shot("commitments", language)
    tap(words("habits_close", language))
    top()

    adb("shell", "appops", "set", PACKAGE_NAME[0], "GET_USAGE_STATS", "allow")
    reach(words("reminders_open", language))
    tap(words("reminders_open", language))
    tap(words("reminders_switch", language))
    reach(words("reminders_add", language))
    tap(words("reminders_add", language))
    reach("Chrome")
    tap("Chrome")
    tap(words("habits_save", language))
    top()
    shot("reminders", language)
    tap(words("reminders_switch", language))
    tap(words("habits_close", language))
    top()

    page("nav_focus", language)
    tap(words("focus_end", language))
    time.sleep(2)

    page("nav_progress", language)
    top()
    shot("progress", language)

    page("nav_protection", language)
    top()
    tap(words("protection_turn_off", language))
    wait_for(words("protection_off_title", language))
    shot("off", language)
    turn_protection_on(language)
    top()
    wait_for(words("protection_active_title", language))
    shot("protection", language)
    scrolled_shot("sites", language, "protection_allow_add")
    scrolled_shot("adult", language, "protection_import_choose")
    scrolled_shot("diagnosis", language, "diagnosis_copy")
    # A number of swipes does not always bring a long page back up: look for the button.
    reach(words("protection_turn_off", language), down=False)
    tap(words("protection_turn_off", language))
    top()
    wait_for(words("protection_off_title", language))


def one_language(apk, package, language):
    PACKAGE_NAME[:] = [package]
    """A fresh install each time, so that the first screens show again."""
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("install", apk)
    # Allowed up front, so that no screen says notifications are off. The app follows the
    # language Android gives it.
    adb("shell", f"pm grant {package} android.permission.POST_NOTIFICATIONS")
    adb("shell", "cmd", "locale", "set-app-locales", package, "--locales", LOCALES[language])
    clean_status_bar()
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    wait_for(words("intro_skip", language), smoke_test.START_TIMEOUT_SECONDS)
    shot("welcome", language)
    tap(words("intro_skip", language))

    for number in range(1, SHORT_SESSIONS + 1):
        start_session(language, minutes=1)
        wait_for(words("focus_completed_title", language), 150)
        print(f"session {number} of {SHORT_SESSIONS} completed")
    page("nav_progress", language)
    reach(words("goal_set", language))
    tap(words("goal_set", language))
    tap(words("save", language))

    block_example(language)
    turn_protection_on(language, consent="consent")
    take_all(language)


def run(apk, package):
    smoke_test.wait_for_boot()
    for language in FOLDERS:
        one_language(apk, package, language)
    demo("exit")


def main():
    if len(sys.argv) not in (2, 3):
        print(__doc__, file=sys.stderr)
        return 2
    try:
        run(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else smoke_test.PACKAGE)
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        smoke_test.save_screen(ROOT / "target")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
