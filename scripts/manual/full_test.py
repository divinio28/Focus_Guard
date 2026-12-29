#!/usr/bin/env python3
"""Adult list, cut during a focus session with the screen off, end notification, history.

    full_test.py APK EVIDENCE_DIR

Needs what apps_cut_test.py needs. It removes the debug app and its data first. Run by
hand: it waits for a whole focus session, so it is not part of CI.
"""

import re
import sys
import tempfile
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import apps_cut_test as apps
import protection_test
import smoke_test
from smoke_test import adb, app_text, tap, wait_for

PACKAGE = "io.github.divinio28.focusguard.debug"


def switch_beside(label):
    """The whole line of a switch toggles it."""
    protection_test.scroll_to(label)
    tap(label)
    time.sleep(2)


def main():
    apk, evidence = sys.argv[1], Path(sys.argv[2])
    evidence.mkdir(parents=True, exist_ok=True)

    def shot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    with tempfile.TemporaryDirectory() as folder:
        smoke_test.wait_for_boot()
        adb("logcat", "-b", "crash", "-c")
        for name in (PACKAGE, apps.PROBE):
            apps.subprocess.run(["adb", "uninstall", name], capture_output=True, timeout=180)
        adb("install", apk)
        adb("install", str(apps.build_probe(Path(folder))))
        probe = lambda: apps.probe_answer(PACKAGE)
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{smoke_test.ACTIVITY}")
        wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
        tap(app_text("intro_skip"))
        tap(app_text("nav_protection"))
        tap(app_text("protection_turn_on"))
        protection_test.answer_dialogs(app_text("protection_active_title"))
        switch_beside(app_text("protection_adult_title"))
        protection_test.expect(["pornhub.com"], False, "the adult list refuses a listed address")
        protection_test.expect(["example.org"], True, "other sites pass with the adult list on")
        shot("1-adult")

        choose = app_text("apps_choose").replace("%1$d", "0")
        protection_test.scroll_to(choose)
        tap(choose)
        apps.scroll_list_to("Probe")
        tap("Probe")
        tap(app_text("apps_done"))
        switch_beside(app_text("apps_during_focus"))
        if protection_test.shown(app_text("protection_continue")):
            tap(app_text("protection_continue"))
        apps.expect_answer(probe, True, "no session: the chosen app has the Internet")

        tap(app_text("nav_focus"))
        for _ in range(6):
            tap(app_text("focus_shorter"))
        shot("2-duration")
        tap(app_text("focus_start"))
        wait_for(app_text("focus_pause"))
        started = time.monotonic()
        adb("shell", "input", "keyevent", "SLEEP")
        apps.expect_answer(probe, False, "screen off, session running: the chosen app is cut")
        # The shortest session is at most five minutes.
        while time.monotonic() < started + 330:
            time.sleep(15)
        adb("shell", "input", "keyevent", "SLEEP")
        apps.expect_answer(probe, True, "screen off, session over: the app has the Internet again")
        records = adb("shell", "dumpsys", "notification", "--noredact")
        posted = [l for l in records.splitlines() if "NotificationRecord" in l and PACKAGE in l]
        print("notifications:", [re.search(r"id=\d+.*?channel=(\S+)", l)[1]
                                 if "channel=" in l else l.strip()[:90] for l in posted])
        print("titles:", sorted(set(re.findall(r"android\.title=\w+ \(([^)]*)\)", records))))
        protection_test.expect(["pornhub.com"], False, "the adult list is still applied")

        adb("shell", "input", "keyevent", "WAKEUP")
        adb("shell", "wm", "dismiss-keyguard")
        adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/{smoke_test.ACTIVITY}")
        tap(app_text("nav_progress"))
        time.sleep(2)
        shot("3-progress")
        if protection_test.shown(app_text("progress_empty")):
            raise smoke_test.SmokeError("the finished session is not in the history")
        print("ok: the finished session is in the history")
        if PACKAGE in adb("logcat", "-d", "-b", "crash"):
            raise smoke_test.SmokeError("the app crashed")
        print("ok: no crash")


if __name__ == "__main__":
    main()
