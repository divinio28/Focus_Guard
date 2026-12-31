#!/usr/bin/env python3
"""Turns protection on and off many times, changing networks and sleeping in between.

    stress_test.py APK EVIDENCE_DIR [PACKAGE] [CYCLES]

The same needs as protection_test.py. Each cycle turns protection on, loses the network and
gets it back, puts the device to sleep and wakes it, checks what is refused and what passes,
then turns protection off and checks that the Internet is as before. It fails at the first
cycle where the Internet is missing, or where protection gave up although nothing was wrong.
"""

import subprocess
import sys
import time
from pathlib import Path

import smoke_test
from protection_test import (
    add_site,
    answer_dialogs,
    expect,
    has_text,
    network,
    scroll_to,
    tunnel_up,
)
from smoke_test import SmokeError, adb, app_text, tap, wait_for


def one_cycle(number, working):
    scroll_to(app_text("protection_turn_on"), down=False)
    tap(app_text("protection_turn_on"))
    answer_dialogs(working)
    if not tunnel_up():
        raise SmokeError("no VPN although the app says it filters")
    expect([f"a{number}.neverssl.com"], False, "a listed site is refused")

    network(False)
    time.sleep(5)
    network(True)
    adb("shell", "input", "keyevent", "SLEEP")
    time.sleep(12)
    adb("shell", "input", "keyevent", "WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    # Long enough for a check of the filter to wrongly give it up.
    time.sleep(12)

    expect(["example.com"], True, "other sites pass")
    expect([f"b{number}.neverssl.com"], False, "the site is still refused")
    if not tunnel_up():
        raise SmokeError("protection stopped by itself")

    scroll_to(app_text("protection_turn_off"), down=False)
    tap(app_text("protection_turn_off"))
    wait_for(app_text("protection_off_title"))
    if tunnel_up():
        raise SmokeError("the VPN stayed up after protection was turned off")
    expect(["example.org"], True, "the Internet is there once protection is off")


def run(apk, package, cycles):
    smoke_test.wait_for_boot()
    faults = smoke_test.app_faults(package)
    network(True)
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("shell", "logcat -b crash -c >/dev/null 2>&1; true")
    adb("install", apk)
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    tap(app_text("nav_protection"))
    add_site("protection_block_field", "protection_block_add", "neverssl.com")
    checked = has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")

    for number in range(1, cycles + 1):
        started = time.monotonic()
        one_cycle(number, working)
        print(f"cycle {number}/{cycles} passed in {time.monotonic() - started:.0f} s", flush=True)

    if package in adb("logcat", "-d", "-b", "crash"):
        raise SmokeError("the app crashed: see logcat.txt")
    smoke_test.check_no_new_faults(package, faults)


def main():
    if len(sys.argv) not in (3, 4, 5):
        print(__doc__, file=sys.stderr)
        return 2
    apk, evidence = sys.argv[1], Path(sys.argv[2])
    package = sys.argv[3] if len(sys.argv) > 3 else smoke_test.PACKAGE
    cycles = int(sys.argv[4]) if len(sys.argv) > 4 else 50
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        run(apk, package, cycles)
        passed = True
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )
    print(f"{cycles} cycles passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
