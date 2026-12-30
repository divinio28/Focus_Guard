"""Tests of the helpers that drive the app, without a device."""

import sys
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import protection_test
from smoke_test import SmokeError


class TypeTextTest(unittest.TestCase):
    def typing(self, seen):
        """Runs type_text with a screen that shows the text on the tries given by [seen]."""
        with (
            mock.patch.object(protection_test, "tap") as tap,
            mock.patch.object(protection_test, "adb"),
            mock.patch.object(protection_test, "shown", side_effect=seen),
            mock.patch.object(protection_test.time, "sleep"),
        ):
            protection_test.type_text("Site to block", "example.org")
        return tap.call_count

    def test_taps_the_field_again_after_a_lost_tap(self):
        self.assertEqual(self.typing([False, True]), 2)

    def test_gives_up_when_the_text_never_shows(self):
        with self.assertRaises(SmokeError):
            self.typing([False, False, False])


if __name__ == "__main__":
    unittest.main()
