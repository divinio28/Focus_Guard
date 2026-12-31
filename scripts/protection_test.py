#!/usr/bin/env python3
"""Turns protection on, on the connected device, and checks what gets blocked.

    protection_test.py APK EVIDENCE_DIR [PACKAGE]

It needs an emulator in English with Internet access, Android 8 or later. It installs the APK
afresh, so it removes the app and its data first. PACKAGE is the application id of the APK,
when it is not the release one. It looks names up with `ping`, whose first line shows whether
the name resolved.
"""

import subprocess
import sys
import time
from pathlib import Path

import smoke_test
from smoke_test import SmokeError, adb, app_text, tap, wait_for


def has_text(name):
    try:
        app_text(name)
    except SmokeError:
        return False
    return True


def resolves(name):
    """Whether Android finds an address for a name. Reaching it is not needed."""
    output = subprocess.run(
        ["adb", "shell", f"ping -c1 -W3 {name} 2>&1; true"], capture_output=True, timeout=60
    ).stdout.decode(errors="replace")
    if output.startswith("PING "):
        return True
    if "unknown host" in output:
        return False
    raise SmokeError(f"cannot tell whether {name} resolves:\n{output}")


def expect(names, resolved, why):
    for name in names:
        # Longer than a check needs: the network of a fresh emulator takes a while.
        deadline = time.monotonic() + 60
        while True:
            try:
                if resolves(name) is resolved:
                    break
                failure = f"{why}: {name} should {'' if resolved else 'not '}resolve"
            except SmokeError as error:
                failure = str(error)
            if time.monotonic() > deadline:
                raise SmokeError(failure)
            time.sleep(2)
    print(f"ok: {why}")


def tunnel_up():
    # Listing every link is refused to the shell on recent versions; asking for one is not.
    return "inet " in adb("shell", "ip addr show tun0 2>&1; true")


def shown(text):
    screen = smoke_test.read_screen()
    # A window about another app would hide the text for as long as it stays.
    while screen and smoke_test.close_not_responding(screen):
        time.sleep(1)
        screen = smoke_test.read_screen()
    return bool(screen) and smoke_test.center(screen, text) is not None


def scroll_to(text, down=True):
    """Swipes until a text is on screen."""
    for _ in range(12):
        if shown(text):
            return
        start, end = ("900", "400") if down else ("400", "900")
        adb("shell", "input", "swipe", "360", start, "360", end, "300")
        time.sleep(1)
    raise SmokeError(f"could not scroll to '{text}'")


def type_text(field, text):
    """Types into a field, and again if a slow emulator dropped the tap or a letter."""
    for _ in range(3):
        # A dropped tap leaves the field without the focus: each try taps it again.
        tap(field)
        adb("shell", "input", "text", text)
        time.sleep(1)
        if shown(text):
            return
        adb("shell", "input", "keyevent", "KEYCODE_MOVE_END", *["KEYCODE_DEL"] * (len(text) + 2))
        time.sleep(1)
    raise SmokeError(f"could not type '{text}'")


def add_site(field, button, site):
    scroll_to(app_text(button))
    type_text(app_text(field), site)
    close_keyboard()
    tap(app_text(button))
    # The running filter takes the new list a moment later, and Android would keep for
    # minutes an address found before that.
    time.sleep(3)


def close_keyboard():
    """Closes the keyboard if it is open. Going back without one would leave the app."""
    for _ in range(10):
        if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
            adb("shell", "input", "keyevent", "BACK")
            break
        time.sleep(0.5)
    time.sleep(1)


def answer_dialogs(until):
    """Accepts what Android and the app ask, until a text shows up."""
    deadline = time.monotonic() + 90
    buttons = [app_text("protection_continue"), "OK", "Allow", "ALLOW"]
    while time.monotonic() < deadline:
        screen = smoke_test.read_screen()
        if not screen or smoke_test.close_not_responding(screen):
            continue
        if smoke_test.center(screen, until):
            print(f"found: {until}")
            return
        for button in buttons:
            position = smoke_test.center(screen, button)
            if position:
                adb("shell", "input", "tap", str(position[0]), str(position[1]))
                break
        else:
            # A field that kept the focus may have pushed the state out of sight: go back up.
            width, height = map(int, adb("shell", "wm", "size").split()[-1].split("x"))
            x, top, bottom = str(width // 2), str(height * 40 // 100), str(height * 70 // 100)
            adb("shell", "input", "swipe", x, top, x, bottom, "300")
        time.sleep(1)
    raise SmokeError(f"'{until}' did not appear")


def network(enabled):
    """Turns the radios on or off. Some images refuse, so the caller checks what happened."""
    for radio in ("wifi", "data"):
        state = "enable" if enabled else "disable"
        adb("shell", f"svc {radio} {state} >/dev/null 2>&1; true")


def cut_off():
    return "unreachable" in adb("shell", "ping -c1 -W2 1.1.1.1 2>&1; true")


def run(apk, evidence, package):
    def screenshot(name):
        (evidence / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

    smoke_test.wait_for_boot()
    faults = smoke_test.app_faults(package)
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk").strip())
    # From Android 9 a private DNS server can be chosen, which changes what is possible.
    if sdk >= 28:
        adb("shell", "settings", "put", "global", "private_dns_mode", "opportunistic")
    network(True)
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("shell", "logcat -b crash -c >/dev/null 2>&1; true")  # Refused by some images.
    adb("install", apk)
    expect(["example.org", "example.com"], True, "the device has Internet")

    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    tap(app_text("intro_skip"))
    tap(app_text("nav_protection"))
    add_site("protection_block_field", "protection_block_add", "neverssl.com")

    checked = has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")
    scroll_to(app_text("protection_turn_on"), down=False)
    tap(app_text("protection_turn_on"))
    answer_dialogs(working)
    screenshot("1-on")
    if not tunnel_up():
        raise SmokeError("no VPN although the app says it filters")
    expect(["neverssl.com", "www.neverssl.com"], False, "a listed site is refused")
    expect(["example.com", "iana.org"], True, "other sites pass")

    add_site("protection_block_field", "protection_block_add", "example.net")
    expect(["www.example.net"], False, "a site added while filtering is refused")

    network(False)
    time.sleep(8)
    lost = cut_off()
    network(True)
    time.sleep(8)
    if lost:
        scroll_to(working, down=False)
        expect(["a.neverssl.com"], False, "filtering survives losing the network")
        expect(["www.iana.org"], True, "Internet is back after losing the network")
    else:
        print("skipped: this device would not let its network be cut")

    if checked and sdk >= 28:
        adb("shell", "settings", "put", "global", "private_dns_specifier", "dns.google")
        adb("shell", "settings", "put", "global", "private_dns_mode", "hostname")
        try:
            wait_for(app_text("protection_strict_title"))
            screenshot("2-strict-private-dns")
            if tunnel_up():
                raise SmokeError("the VPN stayed up under strict private DNS")
            expect(["b.neverssl.com"], True, "strict private DNS does not cut the Internet")
        finally:
            adb("shell", "settings", "put", "global", "private_dns_mode", "opportunistic")
        wait_for(working)
        expect(["c.neverssl.com"], False, "filtering resumes without strict private DNS")

    tap(app_text("protection_turn_off"))
    wait_for(app_text("protection_off_title"))
    screenshot("3-off")
    if tunnel_up():
        raise SmokeError("the VPN stayed up after protection was turned off")
    expect(["d.neverssl.com"], True, "nothing is refused once protection is off")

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
        run(apk, evidence, package)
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
    print("Protection filters what is listed, and only that.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
