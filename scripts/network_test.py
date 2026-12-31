#!/usr/bin/env python3
"""Puts protection on slow and unstable networks and counts how often it gives up.

    network_test.py APK EVIDENCE_DIR [PACKAGE]

It needs what protection_test.py needs, and an emulator whose adbd can run as root with netem
(a "google_apis" image): latency, loss, 2G and outages are put on its network interfaces. None
of these profiles is a fault of the filter, so every removal of the VPN counts as unjustified.
One removal is a known limit on outages of 2 minutes, as long as protection comes back by
itself and says it only once. The exit code is 1 for any other removal or a second warning,
and 2 if the network could not be shaped.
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
    shown,
    tunnel_up,
)
from smoke_test import SmokeError, adb, app_text, tap, wait_for

SECONDS = 180
# Delay and loss are put on what the device sends: a delay adds that much to each exchange.
PROFILES = [
    ("latency 2 s", "delay 2000ms 200ms"),
    ("latency 5 s", "delay 5000ms 300ms"),
    ("loss 20 %", "delay 200ms loss 20%"),
    ("loss 30 %", "delay 200ms loss 30%"),
    ("2G", "delay 800ms 300ms loss 2% rate 50kbit"),
]
# Cut for so long, then back for as long, again and again.
OUTAGES = [("outages of 30 s", 30), ("outages of 2 min", 120)]
KNOWN_LIMITS = {"outages of 2 min": 1}
# The app's notification identifiers: "protection stopped or replaced", and "paused".
OTHER_ALERT, PAUSED_ALERT = 3, 5


class Inconclusive(Exception):
    pass


def shell(command):
    return adb("shell", f"{command} 2>&1; true")


def interfaces():
    names = []
    for line in shell("ip -o link show up").splitlines():
        parts = line.split(": ")
        if len(parts) > 1:
            name = parts[1].split("@")[0]
            if name.startswith(("wlan", "eth", "radio", "rmnet")):
                names.append(name)
    if not names:
        raise Inconclusive("no network interface to shape")
    return names


def shape(rule):
    for name in interfaces():
        if rule is None:
            shell(f"tc qdisc del dev {name} root")
            continue
        out = shell(f"tc qdisc replace dev {name} root netem {rule}")
        if "netem" not in shell(f"tc qdisc show dev {name}"):
            raise Inconclusive(f"netem is not available on {name}: {out.strip()}")


def become_root():
    """Restarts adbd as root, which some images need a few tries for."""
    for _ in range(12):
        subprocess.run(["adb", "root"], capture_output=True, timeout=60)
        time.sleep(5)
        subprocess.run(["adb", "wait-for-device"], timeout=120)
        answer = subprocess.run(["adb", "shell", "id"], capture_output=True, timeout=60)
        if b"uid=0" in answer.stdout:
            return
    raise Inconclusive("adbd would not run as root")


def skip_introduction():
    """Taps until the introduction is gone: a window about another app can swallow a tap."""
    wait_for(app_text("intro_skip"), smoke_test.START_TIMEOUT_SECONDS)
    for _ in range(5):
        if shown(app_text("intro_skip")):
            tap(app_text("intro_skip"))
            time.sleep(3)
        elif shown(app_text("nav_protection")):
            return
    raise SmokeError("the introduction would not close")


def lookups(seconds):
    """Names never asked before, two a second, as a person browsing would."""
    stamp = int(time.time())
    script = (
        f"end=$(($(date +%s)+{seconds})); i=0; "
        "while [ $(date +%s) -lt $end ]; do i=$((i+1)); "
        f"ping -c1 -W1 n$i-{stamp}.example.com >/dev/null 2>&1 & sleep 0.5; done; wait"
    )
    return subprocess.Popen(
        ["adb", "shell", script], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL
    )


def measure(rule, outage=None):
    """Returns how many times the VPN went away while the network was bad."""
    removals = 0
    up = True
    seconds = SECONDS if outage is None else max(SECONDS, 2 * outage)
    traffic = lookups(seconds)
    start = time.monotonic()
    broken = None
    try:
        if outage is None:
            shape(rule)
        while time.monotonic() - start < seconds:
            if outage is not None:
                cut = int((time.monotonic() - start) // outage) % 2 == 0
                if cut != broken:
                    shape("loss 100%" if cut else None)
                    broken = cut
            now = tunnel_up()
            if up and not now:
                removals += 1
                print(f"  removed after {time.monotonic() - start:.0f} s", flush=True)
            up = now
            time.sleep(3)
    finally:
        shape(None)
        traffic.kill()
        traffic.wait()
    return removals


def alerts(package, identifier):
    """How many times the app posted this notification since the log was last cleared."""
    events = adb("logcat", "-d", "-b", "events")
    posted = f",{package},{identifier},"
    return sum("notification_enqueue" in line and posted in line for line in events.splitlines())


def check_warnings(package, removals):
    other, paused = alerts(package, OTHER_ALERT), alerts(package, PAUSED_ALERT)
    if other or paused != min(removals, 1):
        raise SmokeError(
            f"{removals} removal(s) gave {paused} 'paused' and {other} other notification(s)"
        )


def settle():
    """Protection on again, on a good network, before the next profile."""
    deadline = time.monotonic() + 90
    while not tunnel_up():
        if time.monotonic() > deadline:
            raise SmokeError("protection did not come back on a good network")
        time.sleep(5)
    time.sleep(20)


def run(apk, package):
    smoke_test.wait_for_boot()
    become_root()
    smoke_test.wait_for_boot()
    faults = smoke_test.app_faults(package)
    shape("delay 1ms")
    shape(None)
    network(True)
    subprocess.run(["adb", "uninstall", package], capture_output=True, timeout=180)
    adb("shell", "logcat -b crash -c >/dev/null 2>&1; true")
    adb("install", apk)
    adb("shell", "am", "start", "-W", "-n", f"{package}/{smoke_test.ACTIVITY}")
    skip_introduction()
    tap(app_text("nav_protection"))
    add_site("protection_block_field", "protection_block_add", "neverssl.com")
    checked = has_text("protection_active_title")
    working = app_text("protection_active_title" if checked else "protection_running_title")

    def turn_on():
        tap(app_text("protection_turn_on"))
        answer_dialogs(working)
        if not tunnel_up():
            raise SmokeError("no VPN although the app says it filters")

    turn_on()
    expect(["a.neverssl.com"], False, "a listed site is refused")
    results = []
    cases = [(name, rule, None) for name, rule in PROFILES]
    cases += [(name, None, seconds) for name, seconds in OUTAGES]
    for name, rule, outage in cases:
        print(f"profile: {name}", flush=True)
        adb("shell", "logcat -b events -c >/dev/null 2>&1; true")
        results.append((name, measure(rule, outage)))
        print(f"{name}: {results[-1][1]} unjustified removal(s)", flush=True)
        # A removed VPN comes back by itself after half a minute.
        settle()
        check_warnings(package, results[-1][1])
    expect(["example.org"], True, "the Internet is there afterwards")
    expect(["b.neverssl.com"], False, "the listed site is still refused")
    if package in adb("logcat", "-d", "-b", "crash"):
        raise SmokeError("the app crashed: see logcat.txt")
    smoke_test.check_no_new_faults(package, faults)
    return results


def main():
    if len(sys.argv) not in (3, 4):
        print(__doc__, file=sys.stderr)
        return 2
    apk, evidence = sys.argv[1], Path(sys.argv[2])
    package = sys.argv[3] if len(sys.argv) > 3 else smoke_test.PACKAGE
    evidence.mkdir(parents=True, exist_ok=True)
    passed = False
    try:
        results = run(apk, package)
        total = sum(count for _, count in results)
        table = "".join(f"{name}: {count}\n" for name, count in results)
        table += f"total unjustified removals: {total}\n"
        (evidence / "removals.txt").write_text(table, encoding="utf-8")
        print(table)
        passed = all(count <= KNOWN_LIMITS.get(name, 0) for name, count in results)
        return 0 if passed else 1
    except Inconclusive as error:
        print(f"inconclusive: {error}", file=sys.stderr)
        return 2
    except (SmokeError, subprocess.TimeoutExpired) as error:
        print(f"error: {error}", file=sys.stderr)
        return 1
    finally:
        if not passed:
            smoke_test.save_screen(evidence)
        smoke_test.save(
            evidence, "logcat.txt", lambda: adb("logcat", "-d", "-b", "all", binary=True)
        )


if __name__ == "__main__":
    sys.exit(main())
