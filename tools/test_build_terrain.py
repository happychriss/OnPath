"""build_terrain.usable_cpus: the Pool size from the container's CPU quota (captain 2026-12-05, cpu_count trap).
Run: python3 -m unittest tools/test_build_terrain.py"""
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_terrain  # noqa: E402


class UsableCpus(unittest.TestCase):
    def cg(self, files):
        d = tempfile.mkdtemp()
        for name, text in files.items():
            os.makedirs(os.path.dirname(os.path.join(d, name)), exist_ok=True)
            with open(os.path.join(d, name), "w") as f:
                f.write(text)
        return d

    def os_n(self):
        return len(os.sched_getaffinity(0)) if hasattr(os, "sched_getaffinity") else os.cpu_count()

    def test_v2_quota_of_two(self):
        q, n, size = build_terrain.usable_cpus(self.cg({"cpu.max": "200000 100000\n"}))
        self.assertEqual((q, size), (2, min(2, self.os_n())))

    def test_v2_half_a_cpu_rounds_up_to_one(self):
        self.assertEqual(build_terrain.usable_cpus(self.cg({"cpu.max": "50000 100000\n"}))[0], 1)

    def test_v2_no_quota(self):
        q, n, size = build_terrain.usable_cpus(self.cg({"cpu.max": "max 100000\n"}))
        self.assertEqual((q, size), (None, self.os_n()))

    def test_v1_quota(self):
        d = self.cg({"cpu/cpu.cfs_quota_us": "800000\n", "cpu/cpu.cfs_period_us": "100000\n"})
        self.assertEqual(build_terrain.usable_cpus(d)[0], 8)

    def test_v1_unlimited_and_no_files(self):
        self.assertIsNone(build_terrain.usable_cpus(self.cg({"cpu/cpu.cfs_quota_us": "-1\n",
                                                               "cpu/cpu.cfs_period_us": "100000\n"}))[0])
        self.assertEqual(build_terrain.usable_cpus(tempfile.mkdtemp())[2], self.os_n())


if __name__ == "__main__":
    unittest.main()
