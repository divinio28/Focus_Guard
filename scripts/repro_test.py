#!/usr/bin/env python3
"""Cuts an app and stops, again and again, until the relay stops answering.

    repro_test.py APK EVIDENCE_DIR PACKAGE [CYCLES]

The APK has to be built with -Pfocusguard.appCut=true, and the emulator has to allow
`adb root`. At the first silence that lasts it saves what the relay's thread is doing and its counts,
the threads of the app and the VPN's interface. None of them names a site.
"""

import subprocess
import sys
import tempfile
import time
from pathlib import Path

import apps_cut_test as apps
import protection_test
import smoke_test
from smoke_test import SmokeError, adb, app_text, tap, wait_for

# A name that doesn't exist is answered at once. Longer than this, nothing is answering.
SILENCE_SECONDS = 5
LASTING_SECONDS = 30


def answered_in_time():
    started = time.monotonic()
    protection_test.resolves(f"n{time.monotonic_ns()}.example.com")
    return time.monotonic() - started < SILENCE_SECONDS


def capture(evidence, package):
    pid = adb("shell", f"pidof {package}; true").strip()
    commands = {
        "relay.txt": f"dumpsys activity service {package}/org.focusguard.app.protection"
        ".ProtectionVpnService",
        "threads.txt": f"ps -A -T -o PID,TID,STAT,WCHAN,NAME | grep -E 'PID| {pid} |^ *{pid} '",
        "stacks.txt": f"debuggerd -b {pid}",
        "tun.txt": "ip -s link show tun0; ip route show table all | grep tun",
        "files.txt": f"ls -l /proc/{pid}/fd",
    }
    for name, command in commands.items():
        smoke_test.save(evidence, name, lambda: adb("shell", f"{command} 2>&1; true", binary=True))
    # Again a moment later: counts that did not move show what is stuck.
    time.sleep(3)
    smoke_test.save(
        evidence,
        "relay-later.txt",
        lambda: adb("shell", commands["relay.txt"], binary=True),
    )


def gave_up():
    return "stopped answering" in adb("shell", "dumpsys notification --noredact")


def check(evidence, package, what):
    """A lookup lost as one VPN takes over from the other is tried again by Android a few
    seconds later: only a silence that lasts, or one FOCUS GUARD gave up on, counts."""
    if answered_in_time() and not gave_up():
        return
    # Saved at once, before the watch removes the VPN.
    capture(evidence, package)
    started = time.monotonic()
    while time.monotonic() - started < LASTING_SECONDS:
        if gave_up():
            raise SmokeError(f"FOCUS GUARD gave the filter up {what}")
        if answered_in_time():
            print(f"slow {what}: answered {time.monotonic() - started:.0f} s later", flush=True)
            return
    raise SmokeError(f"silence {what}")


def run(apk, evidence, package, cycles, folder):
    smoke_test.wait_for_boot()
    adb("root")
    adb("wait-for-device")
    protection_test.network(True)
    for name in (package, apps.PROBE):
        subprocess.run(["adb", "uninstall", name], capture_output=True, timeout=180)
    adb("install", apk)
    adb("install", str(apps.build_probe(folder)))
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    tap(app_text("nav_protection"))
    working = app_text("protection_active_title")
    tap(app_text("protection_turn_on"))
    protection_test.answer_dialogs(working)
    choose = app_text("apps_choose").replace("%1$d", "0")
    protection_test.scroll_to(choose)
    tap(choose)
    apps.scroll_list_to("Probe")
    tap("Probe")
    tap(app_text("apps_done"))

    for number in range(1, cycles + 1):
        protection_test.scroll_to(app_text("apps_cut_now"))
        tap(app_text("apps_cut_now"))
        tap(app_text("protection_continue"))
        check(evidence, package, f"just after cutting, cycle {number}")
        time.sleep(3)
        check(evidence, package, f"while cut, cycle {number}")
        protection_test.scroll_to(app_text("apps_stop"), down=False)
        tap(app_text("apps_stop"))
        check(evidence, package, f"after stopping, cycle {number}")
        print(f"cycle {number}/{cycles} passed", flush=True)


def main():
    if len(sys.argv) not in (4, 5):
        print(__doc__, file=sys.stderr)
        return 2
    apk, evidence, package = sys.argv[1], Path(sys.argv[2]), sys.argv[3]
    cycles = int(sys.argv[4]) if len(sys.argv) == 5 else 200
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        with tempfile.TemporaryDirectory() as folder:
            run(apk, evidence, package, cycles, Path(folder))
        passed = True
    except (SmokeError, subprocess.SubprocessError) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )
    print(f"{cycles} cycles passed: no silence.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
