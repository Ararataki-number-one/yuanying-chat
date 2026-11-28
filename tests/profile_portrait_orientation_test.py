"""The base and on-demand feature must agree on the phone orientation policy."""
from pathlib import Path
import sys
from types import SimpleNamespace
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / 'tools/gecko'))
import portrait_orientation as calibration

ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
RESOLUTION = "com.google.android.gms.common.api.GoogleApiActivity"


def activities(module):
    manifest = ET.parse(ROOT / module / "src/main/AndroidManifest.xml")
    return {a.get(ANDROID + "name"): a for a in manifest.findall("application/activity")
            if a.get(TOOLS + "node") != "remove"}


class PortraitOrientationTest(unittest.TestCase):
    def test_all_app_screens_and_engine_profiles_request_portrait(self):
        base, feature = activities("app"), activities("chromium")
        expected = {"local.pocketchat." + name for name in
                    ("BrandLaunchActivity", "WindowHomeActivity", "DownloadCenterActivity",
                     "AppSettingsActivity", "MainActivity", "BrowserActivity", "ChromiumModuleInstallActivity")}
        expected.update(f"local.pocketchat.ProfileActivity{n}" for n in range(1, 8))
        expected.update(f"local.pocketchat.BrowserActivity$Profile{n}" for n in range(1, 8))
        self.assertLessEqual(expected, set(base))
        self.assertIn("local.pocketchat.CefriumBrowserActivity", feature)
        for name, activity in {**base, **feature}.items():
            if name != RESOLUTION:
                with self.subTest(component=name):
                    self.assertEqual(activity.get(ANDROID + "screenOrientation"), "portrait")

    def test_translucent_sdk_resolution_follows_its_caller_on_oreo(self):
        resources = ROOT / "app/src/main/res"
        attr = activities("app")[RESOLUTION].get(ANDROID + "screenOrientation")
        self.assertEqual(attr, "@integer/transparent_activity_orientation")
        # API 26 cannot request a fixed orientation for a translucent activity.
        for folder, orientation in (("values", 3), ("values-v27", 1)):
            with self.subTest(folder=folder):
                xml = ET.parse(resources / folder / "window_orientation.xml")
                value = xml.findtext("integer[@name='transparent_activity_orientation']")
                self.assertEqual(int(value), orientation)


class RotationCalibrationTest(unittest.TestCase):
    """Exercise the actual host observer against a deterministic Android command model."""
    control = calibration.TEST_PACKAGE + '/' + calibration.CONTROL
    launcher = 'com.google.android.apps.nexuslauncher/.NexusLauncherActivity'

    def run_calibration(self, foregrounds, invalid=None):
        launches = []
        settings = {'user_rotation': '3', 'accelerometer_rotation': '1'}
        now = 0

        def sleep(seconds):
            nonlocal now
            now += seconds

        def adb(*args):
            if args == ('shell', 'wm help 2>&1 || :'):
                return '  user-rotation [free|lock]'
            if args[:2] == ('shell', 'settings'):
                if args[2] == 'get':
                    return settings[args[4]]
                settings[args[4]] = args[5]
                return ''
            if args[:3] == ('shell', 'wm', 'user-rotation'):
                settings['accelerometer_rotation'] = '0' if args[3] == 'lock' else '1'
                if args[3] == 'lock':
                    settings['user_rotation'] = args[4]
                return ''
            if args[:3] == ('shell', 'am', 'start'):
                self.assertEqual(args[3:], ('-W', '-n', self.control))
                launches.append(settings['user_rotation'])
                return ''
            if args[1].startswith('dumpsys activity activities'):
                current = foregrounds[min(len(launches), len(foregrounds)) - 1]
                return f'topResumedActivity=ActivityRecord{{1 u0 {current} t1}}' if current else ''
            if args[1].startswith('dumpsys activity top'):
                if invalid == 'missing-config':
                    return f'ACTIVITY {self.control}\n'
                sideways = settings['user_rotation'] == '1'
                landscape = not sideways if invalid == 'wrong-axis' else sideways and invalid != 'wrong-sideways'
                direction, width, height = ('land', 1920, 960) if landscape else ('port', 960, 1920)
                return f'ACTIVITY {self.control}\n mCurrentConfig={{ {direction} mBounds=Rect(0, 0 - {width}, {height}) }}'
            self.fail(f'Unmodeled command: {args}')

        clock = SimpleNamespace(monotonic=lambda: now, sleep=sleep)
        with patch.object(calibration, 'time', clock):
            try:
                with calibration.rotation_challenge(adb) as outcome:
                    pass
            except calibration.RotationObservationError as error:
                outcome = error
        self.assertEqual(settings, {'user_rotation': '3', 'accelerometer_rotation': '1'})
        return launches, outcome

    def test_only_missing_initial_control_can_relaunch_and_calibrate_both_axes(self):
        for foreground in (self.launcher, ''):
            with self.subTest(foreground=foreground):
                launches, receipt = self.run_calibration([foreground, self.control])
                self.assertEqual(launches, ['0', '0'])
                self.assertEqual(receipt['controlPortrait']['orientation'], 'portrait')
                self.assertEqual(receipt['controlLandscape']['orientation'], 'landscape')

    def test_observed_control_or_unexpected_foreground_cannot_trigger_relaunch(self):
        for foreground, invalid in ((self.control, 'wrong-axis'), (self.control, 'missing-config'),
                                    ('foreign.test/.ForeignActivity', None)):
            with self.subTest(foreground=foreground, invalid=invalid):
                launches, failure = self.run_calibration([foreground, self.control], invalid)
                self.assertEqual(launches, ['0'])
                self.assertIsInstance(failure, calibration.RotationObservationError)
                self.assertEqual(failure.saw_activity, foreground == self.control)

    def test_missing_control_is_relaunched_at_most_once(self):
        launches, failure = self.run_calibration([self.launcher])
        self.assertEqual(launches, ['0', '0'])
        self.assertIsInstance(failure, calibration.RotationObservationError)
        self.assertFalse(failure.saw_activity)

    def test_wrong_sideways_control_never_relaunches(self):
        launches, failure = self.run_calibration([self.control], 'wrong-sideways')
        self.assertEqual(launches, ['0'])
        self.assertIsInstance(failure, calibration.RotationObservationError)
        self.assertTrue(failure.saw_activity)
        self.assertIn('Expected landscape', str(failure))


if __name__ == "__main__":
    unittest.main()
