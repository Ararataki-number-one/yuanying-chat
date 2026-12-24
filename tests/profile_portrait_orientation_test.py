"""The adaptive workspace and browser rotate, while utility screens stay portrait."""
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


def activities(module):
    manifest = ET.parse(ROOT / module / "src/main/AndroidManifest.xml")
    return {a.get(ANDROID + "name"): a for a in manifest.findall("application/activity")
            if a.get(TOOLS + "node") != "remove"}


class PortraitOrientationTest(unittest.TestCase):
    def test_workspace_and_browser_follow_user_rotation(self):
        base, feature = activities("app"), activities("chromium")
        adaptive = {"local.pocketchat." + name for name in
                    ("WindowHomeActivity", "DownloadCenterActivity", "AppSettingsActivity", "ExtensionsActivity",
                     "EnvironmentConfigBackupActivity", "NetworkImportActivity", "MainActivity", "BrowserActivity")}
        adaptive.update(f"local.pocketchat.BrowserActivity$Profile{n}" for n in range(1, 8))
        fixed = {"local.pocketchat.BrandLaunchActivity"}
        fixed.update(f"local.pocketchat.ProfileActivity{n}" for n in range(1, 8))
        self.assertLessEqual(adaptive | fixed, set(base))
        self.assertIn("local.pocketchat.CefriumBrowserActivity", feature)
        for name, activity in {**base, **feature}.items():
            with self.subTest(component=name):
                orientation = "user" if name in adaptive else "portrait"
                self.assertEqual(activity.get(ANDROID + "screenOrientation"), orientation)

    def test_translucent_orientation_has_one_android_12_default(self):
        resources = ROOT / "app/src/main/res"
        xml = ET.parse(resources / "values/window_orientation.xml")
        value = xml.findtext("integer[@name='transparent_activity_orientation']")
        self.assertEqual(int(value), 1)
        self.assertFalse((resources / "values-v27/window_orientation.xml").exists())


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
