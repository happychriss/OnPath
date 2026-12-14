#!/usr/bin/env python3
"""Tests of device.sh's phone guard: python3 tools/dev/test_device_sh.py (stdlib unittest; a fake adb, temp dirs only).

Captain 2026-12-04: with two phones on USB `adb -d` failed silently and the „no install while a tour records“ guard let
everything through, and it asked the Pixel, not the target. Now every phone is addressed by its serial, the guard asks that
serial and refuses when it cannot ask; a serial listed in ~/.config/onpath/device-never.txt is never used.
"""
import os
import stat
import subprocess
import tempfile
import time
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SH = os.path.join(HERE, "device.sh")

FAKE_ADB = """#!/usr/bin/env bash
echo "$*" >> "$FAKE_LOG"
case "$*" in
  start-server*) exit 0 ;;
  devices*) printf 'List of devices attached\n%b' "$FAKE_DEVICES"; exit 0 ;;
  *"dumpsys activity services"*)
    s=""; [ "$1" = -s ] && s=$2
    [ "$s" = "$FAKE_FAIL" ] && exit 1
    echo "ACTIVITY MANAGER SERVICES (dumpsys activity services)"
    [ "$s" = "$FAKE_RECORDING" ] && echo "  * ServiceRecord{1 u0 com.onpath.app/.recording.RecordingService}"
    exit 0 ;;
  *) exit 0 ;;
esac
"""


class T(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        bin_dir = os.path.join(self.tmp, "bin")
        os.makedirs(bin_dir)
        adb = os.path.join(bin_dir, "adb")
        with open(adb, "w") as f:
            f.write(FAKE_ADB)
        os.chmod(adb, os.stat(adb).st_mode | stat.S_IEXEC)
        self.home = os.path.join(self.tmp, "home")
        os.makedirs(os.path.join(self.home, ".config", "onpath"))
        with open(os.path.join(self.home, ".config", "onpath", "device-never.txt"), "w") as f:
            f.write("# the owner's own phone\nNEVER1\n")
        self.log = os.path.join(self.tmp, "adb.log")
        self.env = dict(os.environ, PATH=bin_dir + os.pathsep + os.environ["PATH"], HOME=self.home,
                        WORK=os.path.join(self.tmp, "work"), FAKE_LOG=self.log, FAKE_FAIL="", FAKE_RECORDING="", FAKE_DEVICES="")
        for k in ("ANDROID_SERIAL", "ANDROID_TMP", "ONPATH_DEVICE_HELD", "ONPATH_EMU_AVD", "ONPATH_EMU_PORT"):
            self.env.pop(k, None)

    def run_sh(self, *args, **env):
        e = dict(self.env, **env)
        p = subprocess.run(["bash", SH, *args], env=e, capture_output=True, text=True, timeout=30)
        return p.returncode, p.stdout + p.stderr

    def asked(self):
        if not os.path.exists(self.log):
            return ""
        with open(self.log) as f:
            return f.read()

    def test_usb_install_asks_that_serial(self):
        rc, out = self.run_sh("usb", "--serial", "SAM1", "--", "adb", "-s", "SAM1", "install", "x.apk")
        self.assertEqual(0, rc, out)
        self.assertIn("-s SAM1 shell dumpsys activity services com.onpath.app", self.asked())
        self.assertNotIn(" -d ", " " + self.asked())

    def test_recording_refuses_the_install(self):
        rc, out = self.run_sh("usb", "--serial", "SAM1", "--", "adb", "-s", "SAM1", "install", "x.apk", FAKE_RECORDING="SAM1")
        self.assertEqual(3, rc, out)
        self.assertIn("recording", out)

    def test_a_failed_check_refuses_instead_of_letting_it_through(self):
        rc, out = self.run_sh("usb", "--serial", "SAM1", "--", "adb", "-s", "SAM1", "install", "x.apk", FAKE_FAIL="SAM1")
        self.assertEqual(3, rc, out)
        self.assertIn("could not", out)

    def test_the_never_serial_is_refused_on_every_target(self):
        rc, out = self.run_sh("usb", "--serial", "NEVER1", "--", "adb", "-s", "NEVER1", "shell", "ls")
        self.assertEqual(3, rc, out)
        rc, out = self.run_sh("pixel", "--", "adb", "-s", "NEVER1", "shell", "ls")
        self.assertEqual(3, rc, out)
        self.assertNotIn("NEVER1 shell ls", self.asked())

    def test_a_command_for_another_serial_than_the_target_is_refused(self):
        rc, out = self.run_sh("usb", "--serial", "SAM1", "--", "adb", "-s", "OTHER", "install", "x.apk")
        self.assertEqual(3, rc, out)

    def test_usb_needs_a_serial(self):
        rc, _ = self.run_sh("usb", "--", "adb", "devices")
        self.assertEqual(2, rc)

    def pixel_file(self, serial):
        with open(os.path.join(self.home, ".config", "onpath", "device-pixel.txt"), "w") as f:
            f.write("# the test Pixel\n" + serial + "\n")

    def test_pixel_takes_its_serial_from_the_config_and_hands_it_on(self):
        # captain 2026-12-04: `device.sh pixel -- adb install -r …` (working-agreement) and installDebug keep working
        self.pixel_file("PIX7")
        out_file = os.path.join(self.tmp, "serial.txt")
        rc, out = self.run_sh("pixel", "--", "bash", "-c", "echo $ANDROID_SERIAL > " + out_file + "; adb install -r x.apk")
        self.assertEqual(0, rc, out)
        self.assertIn("-s PIX7 shell dumpsys activity services", self.asked())
        self.assertEqual("PIX7", open(out_file).read().strip())

    def test_pixel_without_its_file_and_serial_refuses_and_says_how(self):
        rc, out = self.run_sh("pixel", "--", "adb", "install", "-r", "x.apk")
        self.assertEqual(3, rc, out)
        self.assertIn("device-pixel.txt", out)

    def test_usb_hands_its_serial_on(self):
        out_file = os.path.join(self.tmp, "serial.txt")
        rc, out = self.run_sh("usb", "--serial", "SAM1", "--", "bash", "-c", "echo $ANDROID_SERIAL > " + out_file)
        self.assertEqual(0, rc, out)
        self.assertEqual("SAM1", open(out_file).read().strip())

    def test_an_android_serial_from_the_environment_counts(self):
        rc, out = self.run_sh("pixel", "--", "adb", "shell", "ls", ANDROID_SERIAL="NEVER1")
        self.assertEqual(3, rc, out)
        self.pixel_file("PIX7")
        rc, out = self.run_sh("pixel", "--", "adb", "install", "x.apk", ANDROID_SERIAL="OTHER")
        self.assertEqual(3, rc, "the environment names another phone than the Pixel: " + out)

    def test_pixel_install_asks_the_commands_serial_not_minus_d(self):
        rc, out = self.run_sh("pixel", "--", "adb", "-s", "PIX7", "install", "x.apk", FAKE_RECORDING="OTHER")
        self.assertEqual(0, rc, out)
        self.assertIn("-s PIX7 shell dumpsys activity services", self.asked())
        rc, out = self.run_sh("pixel", "--", "adb", "-s", "PIX7", "install", "x.apk", FAKE_FAIL="PIX7")
        self.assertEqual(3, rc, out)


    def test_each_serial_has_its_own_lock(self):
        self.run_sh("usb", "--serial", "SAM1", "--", "true")
        self.assertTrue(os.path.exists(os.path.join(self.tmp, "work", "usb-SAM1.lock")))

    # two emulators side by side (owner 2026-12-12), each its own lock, AVD and port
    def emu(self, dev, **env):
        out_file = os.path.join(self.tmp, dev + ".txt")
        rc, out = self.run_sh(dev, "--", "bash", "-c",
                              "echo $ONPATH_DEVICE_HELD $ONPATH_EMU_AVD $ONPATH_EMU_PORT $ANDROID_SERIAL > " + out_file, **env)
        self.assertEqual(0, rc, out)
        with open(out_file) as f:
            return f.read().split()

    def test_each_emulator_hands_on_its_own_avd_port_and_serial(self):
        self.assertEqual(["emulator", "Rundgang", "5590", "emulator-5590"], self.emu("emulator"))
        self.assertEqual(["emulator2", "Rundgang2", "5592", "emulator-5592"], self.emu("emulator2"))

    def test_the_first_target_takes_a_running_emulator_but_never_the_second_ones(self):
        both = "PIX7\\tdevice\\nemulator-5592\\tdevice\\nemulator-5600\\tdevice\\n"
        self.assertEqual("emulator-5600", self.emu("emulator", FAKE_DEVICES=both)[3])
        self.assertEqual("emulator-5592", self.emu("emulator2", FAKE_DEVICES=both)[3])
        self.assertEqual("emulator-5590", self.emu("emulator", FAKE_DEVICES="emulator-5592\\tdevice\\n")[3])

    def test_an_emulator_target_refuses_the_other_ones_serial(self):
        self.assertEqual(3, self.run_sh("emulator", "--", "adb", "-s", "emulator-5592", "shell", "ls")[0])
        self.assertEqual(3, self.run_sh("emulator2", "--", "adb", "-s", "emulator-5590", "shell", "ls")[0])
        self.assertEqual(0, self.run_sh("emulator", "--", "adb", "-s", "emulator-5600", "install", "x.apk")[0])
        self.assertEqual(0, self.run_sh("emulator2", "--", "adb", "-s", "emulator-5592", "install", "x.apk")[0])

    def test_both_emulators_run_at_once_and_status_shows_both(self):
        go = os.path.join(self.tmp, "go")
        hold = subprocess.Popen(["bash", SH, "emulator", "--", "bash", "-c", "touch " + go + "; read x"], env=self.env,
                                stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, text=True)
        try:
            for _ in range(100):
                if os.path.exists(go):
                    break
                time.sleep(0.1)
            self.assertEqual(75, self.run_sh("emulator", "--try", "--", "true")[0])
            rc, out = self.run_sh("emulator2", "--try", "--", "bash", SH, "status")
            self.assertEqual(0, rc, out)
            self.assertIn("emulator: busy", out)
            self.assertIn("emulator2: busy", out)
            self.assertIn("emulator2: free", self.run_sh("status")[1])
        finally:
            hold.communicate("\n", timeout=10)

    def test_a_gradle_slot_less_for_each_running_emulator(self):
        slot = os.path.join(HERE, "gradle_slot.sh")
        count = ["bash", "-c", "source " + slot + "; _gradle_slot_count"]
        env = {"ONPATH_GRADLE_SLOTS": "5"}
        self.assertEqual("4", self.run_sh("emulator2", "--", *count, **env)[1].strip())
        self.assertEqual("3", self.run_sh("emulator", "--", "bash", SH, "emulator2", "--", *count, **env)[1].strip())


if __name__ == "__main__":
    unittest.main()
