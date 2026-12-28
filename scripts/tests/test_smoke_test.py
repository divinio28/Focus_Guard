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

    def __init__(self, french_works=True, crash="", asks_notifications=True):
        t = app_text
        french = "french" if french_works else "settings"
        self.crash = crash
        self.screen = None
        self.screens = {
            "intro": {t("intro_skip"): "home"},
            "question": {t("notification_not_now"): "running"},
            "history": {t("progress_last_days"): None, t("delete"): None,
                        t("nav_settings"): "settings"},
            "home": {t("home_tagline"): None, t("nav_focus"): "focus"},
            "focus": {t("focus_start"): "question" if asks_notifications else "running"},
            "running": {t("focus_status_running"): None, t("focus_pause"): "paused",
                        t("focus_end"): "ended"},
            "paused": {t("focus_status_paused"): None, t("focus_resume"): "running"},
            "ended": {t("focus_ended_title"): None, t("nav_progress"): "history"},
            "settings": {t("language_french"): french},
            "french": {t("settings_language", "values-fr"): None},
        }

    def adb(self, *args, binary=False):
        if args[:3] == ("shell", "am", "start"):
            self.screen = "intro"
        elif args[:2] == ("exec-out", "cat"):
            nodes = "".join(
                f'<node text={quoteattr(text)} bounds="[0,{i * 100}][200,{i * 100 + 80}]"/>'
                for i, text in enumerate(self.screens[self.screen])
            )
            return f"<hierarchy>{nodes}</hierarchy>"
        elif args[:3] == ("shell", "input", "tap"):
            target = list(self.screens[self.screen].values())[int(args[4]) // 100]
            self.screen = target or self.screen
        elif args[:2] == ("logcat", "-d"):
            return self.crash
        return b"png" if binary else ""


class SmokeTest(unittest.TestCase):
    def run_on(self, device):
        with (
            tempfile.TemporaryDirectory() as folder,
            mock.patch.object(smoke_test, "adb", device.adb),
            mock.patch.object(smoke_test, "TIMEOUT_SECONDS", 0.05),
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


if __name__ == "__main__":
    unittest.main()
