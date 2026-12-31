"""Runs smoke_test.py against a simulated device."""

import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock
from xml.sax.saxutils import quoteattr

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import smoke_test
from smoke_test import SmokeError, app_text


class FakeDevice:
    """Shows one screen at a time. A tap on a known text leads to another screen."""

    def __init__(
        self,
        french_works=True,
        crash="",
        asks_notifications=True,
        not_responding=None,
        system_log="",
        reports="",
    ):
        t = app_text
        french = "french" if french_works else "settings"
        self.crash = crash
        self.system_log = system_log
        self.reports = reports  # What Android keeps about crashes and stalls.
        self.installed = False
        self.screen = None
        self.not_responding = not_responding  # Title of a window covering the app.
        self.calls = []
        self.screens = {
            "intro": {t("intro_skip"): "home"},
            "question": {t("notification_not_now"): "running"},
            "history": {t("progress_last_days"): None, t("delete"): None,
                        t("nav_settings"): "settings"},
            "home": {t("home_tagline"): None, t("nav_focus"): "focus",
                     t("sos_button"): "sos", t("habits_open"): "habits"},
            "sos": {t("sos_stop"): "home"},
            "habits": {t("habits_close"): "home"},
            "focus": {t("focus_start"): "question" if asks_notifications else "running"},
            "running": {t("focus_status_running"): None, t("focus_pause"): "paused",
                        t("focus_end"): "ended"},
            "paused": {t("focus_status_paused"): None, t("focus_resume"): "running"},
            "ended": {t("focus_ended_title"): None, t("nav_progress"): "history"},
            "settings": {t("language_french"): french},
            "french": {t("settings_language", "values-fr"): None},
        }

    def adb(self, *args, binary=False):
        self.calls.append(args)
        if args[:3] == ("shell", "getprop", "sys.boot_completed"):
            return "1\n"
        if args[:3] == ("shell", "pm", "path"):
            return "package:/system/framework/framework-res.apk\n"
        if args[:3] == ("shell", "wm", "size"):
            return "Physical size: 1080x2400\n"
        if args[:2] == ("exec-out", "cat") and self.not_responding:
            screen = (
                "<hierarchy>"
                f'<node resource-id="android:id/alertTitle" text={quoteattr(self.not_responding)}'
                ' bounds="[0,0][200,80]"/>'
                '<node resource-id="android:id/aerr_wait" text="Wait" bounds="[0,900][200,980]"/>'
                "</hierarchy>"
            )
            return screen.encode() if binary else screen
        if args[:3] == ("shell", "input", "tap") and self.not_responding:
            self.not_responding = None
            return ""
        if args[0] == "install":
            self.installed = True
        if args[:3] == ("shell", "dumpsys", "dropbox"):
            return self.reports if self.installed and args[-1] == "data_app_anr" else ""
        if args[:3] == ("shell", "am", "start"):
            self.screen = "intro"
        elif args[:2] == ("exec-out", "cat"):
            nodes = "".join(
                f'<node text={quoteattr(text)} bounds="[0,{i * 100}][200,{i * 100 + 80}]"/>'
                for i, text in enumerate(self.screens[self.screen])
            )
            screen = f"<hierarchy>{nodes}</hierarchy>"
            return screen.encode() if binary else screen
        elif args[:3] == ("shell", "input", "tap"):
            target = list(self.screens[self.screen].values())[int(args[4]) // 100]
            self.screen = target or self.screen
        elif args[:2] == ("logcat", "-d"):
            log = self.system_log if args[-1] == "system" else self.crash
            return log.encode() if binary else log
        return b"png" if binary else ""


class SmokeTest(unittest.TestCase):
    def run_on(self, device):
        with (
            tempfile.TemporaryDirectory() as folder,
            mock.patch.object(smoke_test, "adb", device.adb),
            mock.patch.object(smoke_test, "TIMEOUT_SECONDS", 0.05),
            mock.patch.object(smoke_test, "START_TIMEOUT_SECONDS", 0.5),
            mock.patch.object(smoke_test.time, "sleep"),
            mock.patch("builtins.print"),
        ):
            smoke_test.run("app.apk", Path(folder))
            return sorted(path.name for path in Path(folder).iterdir())

    def test_passes_when_everything_works(self):
        self.assertEqual(len(self.run_on(FakeDevice())), 5)

    def test_passes_before_android_13_which_asks_nothing(self):
        self.assertEqual(len(self.run_on(FakeDevice(asks_notifications=False))), 5)

    def test_fails_when_a_screen_does_not_appear(self):
        with self.assertRaisesRegex(SmokeError, "did not appear"):
            self.run_on(FakeDevice(french_works=False))

    def test_fails_after_a_crash(self):
        with self.assertRaisesRegex(SmokeError, "crashed"):
            self.run_on(FakeDevice(crash=f"Process: {smoke_test.PACKAGE}, PID: 1"))

    def test_waits_for_the_device_before_installing(self):
        device = FakeDevice()
        self.run_on(device)
        commands = [args[:2] for args in device.calls]
        self.assertLess(commands.index(("shell", "getprop")), commands.index(("install", "app.apk")))

    def run_main(self, device, folder):
        with (
            mock.patch.object(smoke_test, "adb", device.adb),
            mock.patch.object(smoke_test, "TIMEOUT_SECONDS", 0.05),
            mock.patch.object(smoke_test, "START_TIMEOUT_SECONDS", 0.5),
            mock.patch.object(smoke_test.time, "sleep"),
            mock.patch.object(smoke_test.sys, "argv", ["smoke_test.py", "app.apk", folder]),
            mock.patch("builtins.print"),
        ):
            return smoke_test.main()

    def test_closes_and_notes_a_system_window_that_is_not_responding(self):
        with tempfile.TemporaryDirectory() as folder:
            device = FakeDevice(not_responding="Pixel Launcher isn't responding")
            self.assertEqual(0, self.run_main(device, folder))
            self.assertIn("Pixel Launcher", (Path(folder) / "notes.txt").read_text("utf-8"))

    def test_fails_when_the_app_is_not_responding(self):
        with self.assertRaisesRegex(SmokeError, "not responding"):
            self.run_on(FakeDevice(not_responding="FOCUS GUARD isn't responding"))

    def test_fails_when_the_log_shows_the_app_stopped_responding(self):
        with self.assertRaisesRegex(SmokeError, "stopped responding"):
            self.run_on(FakeDevice(system_log=f"E ActivityManager: ANR in {smoke_test.PACKAGE}"))

    def test_hides_the_windows_of_stalled_system_apps(self):
        device = FakeDevice()
        self.run_on(device)
        hidden = ("shell", "settings", "put", "global", "hide_error_dialogs", "1")
        self.assertIn(hidden, device.calls)

    def test_fails_when_a_hidden_window_would_have_named_the_app(self):
        report = f"2026-01-01 data_app_anr (text)\nProcess: {smoke_test.PACKAGE}\n"
        with self.assertRaisesRegex(SmokeError, "report"):
            self.run_on(FakeDevice(reports=report))

    def test_ignores_reports_about_other_apps(self):
        report = f"2026-01-01 data_app_anr (text)\nProcess: {smoke_test.PACKAGE}.other\n"
        self.assertEqual(len(self.run_on(FakeDevice(reports=report))), 5)

    def test_saves_the_screen_and_the_log_after_a_failure(self):
        with tempfile.TemporaryDirectory() as folder:
            self.assertEqual(1, self.run_main(FakeDevice(french_works=False), folder))
            saved = {path.name for path in Path(folder).iterdir()}
            self.assertLessEqual({"failure.png", "failure.xml", "logcat.txt"}, saved)
            self.assertIn(b"<hierarchy>", (Path(folder) / "failure.xml").read_bytes())


if __name__ == "__main__":
    unittest.main()
