#!/usr/bin/env python3
"""Restarts the connected device and checks what FOCUS GUARD does on its own.

    reboot_test.py APK EVIDENCE_DIR [PACKAGE]

Three cases: protection left on with the VPN agreement, left on without it, and turned off.
The same needs as protection_test.py, and a debug build, to read the saved session. It installs
the APK afresh, so it removes the app and its data first. A case whose starting state can't be
reached is reported as inconclusive (exit code 3), never as passed.
"""

import re
import subprocess
import sys
import time
from pathlib import Path

import protection_test
import smoke_test
from smoke_test import SmokeError, adb, app_text, tap, wait_for

BLOCKED = "neverssl.com"


class Inconclusive(SmokeError):
    """The state a check starts from could not be reached, so it says nothing."""


def shell(command):
    return adb("shell", f"{command} 2>&1; true")


def until(condition, seconds):
    deadline = time.monotonic() + seconds
    while not condition():
        if time.monotonic() > deadline:
            return False
        time.sleep(3)
    return True


def filtering():
    return protection_test.tunnel_up() and not protection_test.resolves(BLOCKED)


def stopped_notifications(package):
    """How many times the notification about a start without the filter is shown."""
    listed = shell("dumpsys notification --noredact")
    # The text is listed again as the long form of the notification: count the short one only.
    body = re.escape(app_text("protection_boot_stopped"))
    return len(re.findall(rf"android\.text=\w+ \({body}\)", listed))


def boot_count():
    """Grows at every start. Empty while the device can't answer."""
    result = subprocess.run(
        ["adb", "shell", "settings get global boot_count"], capture_output=True, timeout=60
    )
    count = result.stdout.decode().strip()
    return count if result.returncode == 0 and count.isdigit() else ""


def restart():
    """Restarts as the power menu does, or as close to it as the device allows.

    `adb reboot` cuts Android short: what it had not yet written, such as the VPN agreement
    just given or withdrawn, would be lost. Before Android 11 the shell may not ask for a
    proper restart, so what matters is written to disk first.
    """
    before = boot_count()
    shell("cmd appops write-settings")
    # The connection may drop before the command returns.
    subprocess.run(["adb", "shell", "svc power reboot"], capture_output=True, timeout=120)

    def restarted():
        return boot_count() not in ("", before)

    if not until(restarted, 60):
        # Refused, without a word in adb's output.
        shell("sync")
        adb("reboot")
        if not until(restarted, 180):
            raise Inconclusive("the device did not restart")
    smoke_test.wait_for_boot()
    shell("input keyevent WAKEUP")
    shell("wm dismiss-keyguard")


def open_app(package):
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")


def session_paused_by_restart(package):
    saved = shell(f"run-as {package} cat shared_prefs/current_session.xml")
    return 'name="pausedByRestart" value="true"' in saved


def run(apk, evidence, package):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    smoke_test.wait_for_boot()
    faults = smoke_test.app_faults(package)
    sdk = int(shell("getprop ro.build.version.sdk").strip())
    if sdk >= 28:
        shell("settings put global private_dns_mode opportunistic")
    protection_test.network(True)
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("install", apk)
    shell(f"pm grant {package} android.permission.POST_NOTIFICATIONS")
    if not until(lambda: protection_test.resolves(BLOCKED), 60):
        raise Inconclusive(f"{BLOCKED} does not resolve even without protection")

    open_app(package)
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    tap(app_text("nav_protection"))
    protection_test.add_site("protection_block_field", "protection_block_add", BLOCKED)
    checked = protection_test.has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")
    protection_test.scroll_to(app_text("protection_turn_on"), down=False)
    tap(app_text("protection_turn_on"))
    protection_test.answer_dialogs(working)

    # Left on, with the agreement.
    if not until(filtering, 60):
        raise Inconclusive("protection was not filtering before the first restart")
    restart()
    if not until(filtering, 240):
        raise SmokeError("protection did not come back after a restart")
    if stopped_notifications(package):
        raise SmokeError("a stopped notification, although protection came back")
    print("ok: left on with the agreement, protection comes back")

    # Left on, without the agreement.
    shell(f"appops set {package} ACTIVATE_VPN deny")
    if "deny" not in shell(f"appops get {package} ACTIVATE_VPN"):
        raise Inconclusive("the VPN agreement could not be withdrawn")
    restart()
    if not until(lambda: stopped_notifications(package) > 0, 240):
        raise SmokeError("nothing says that protection stopped")
    screenshot("boot-without-agreement")
    if protection_test.tunnel_up():
        raise SmokeError("a VPN without the agreement")
    # The periodic check must not say it again.
    shell(f"cmd jobscheduler run -f {package} 1")
    time.sleep(10)
    if stopped_notifications(package) != 1:
        raise SmokeError(f"{stopped_notifications(package)} notifications instead of one")
    print("ok: left on without the agreement, one notification and no VPN")

    # Turned off, with a focus session running.
    shell(f"appops set {package} ACTIVATE_VPN allow")
    open_app(package)
    tap(app_text("nav_protection"))
    if not until(filtering, 60):
        raise Inconclusive("protection could not be brought back before turning it off")
    protection_test.scroll_to(app_text("protection_turn_off"), down=False)
    tap(app_text("protection_turn_off"))
    wait_for(app_text("protection_off_title"))
    if protection_test.tunnel_up():
        raise Inconclusive("protection did not turn off")
    tap(app_text("nav_focus"))
    tap(app_text("focus_start"))
    wait_for(app_text("focus_pause"))
    time.sleep(5)
    if session_paused_by_restart(package):
        raise Inconclusive("the session was already marked as paused")
    restart()
    # The pause shows that the app did run at this start, so the silence means something.
    if not until(lambda: session_paused_by_restart(package), 240):
        raise SmokeError("the running session was not paused at the start of the phone")
    time.sleep(30)
    if protection_test.tunnel_up():
        raise SmokeError("a VPN although protection was turned off")
    if stopped_notifications(package):
        raise SmokeError("a notification although protection was turned off")
    if not protection_test.resolves(BLOCKED):
        raise SmokeError(f"{BLOCKED} is refused although protection is off")
    print("ok: turned off, nothing starts and nothing is shown; the session is paused")
    open_app(package)
    tap(app_text("nav_focus"))
    wait_for(app_text("focus_paused_after_restart"))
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
        run(apk, evidence, package)
        passed = True
    except Inconclusive as error:
        print(f"inconclusive: {error}", file=sys.stderr)
        return 3
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "reboot-logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )
    print("After a restart, FOCUS GUARD does what the user had left, and nothing more.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
