"""e2e_run.sh with a fake gradlew: a class list runs one class per test run, and every run's JUnit XML is kept
(the real runner clears its results folder on each run and runs only the first class of a comma list)."""
import glob, os, subprocess, tempfile, textwrap, unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "e2e_run.sh"
FAKE = textwrap.dedent("""\
    #!/usr/bin/env bash
    # like the real runner: clears its results, runs only the first class of a comma list
    out=app/build/outputs/androidTest-results/connected; rm -rf "$out"; mkdir -p "$out"
    for a in "$@"; do case "$a" in -Pandroid.testInstrumentationRunnerArguments.class=*) cls="${a#*=}"; cls="${cls%%,*}";; esac; done
    echo "<testsuite><testcase classname='${cls:-all}' name='t'/></testsuite>" > "$out/r.xml"
    echo "$@" >> calls.txt
    """)


class E2eRun(unittest.TestCase):
    def run_in(self, tests, shard="0"):
        d = tempfile.mkdtemp()
        (Path(d) / "gradlew").write_text(FAKE); os.chmod(Path(d) / "gradlew", 0o755)
        r = subprocess.run(["bash", str(SCRIPT), tests, shard], cwd=d, capture_output=True, text=True)
        classes = sorted({line.split("classname='")[1].split("'")[0]
                          for f in glob.glob(f"{d}/e2e-out/results/**/*.xml", recursive=True) for line in open(f)})
        return r.returncode, classes, (Path(d) / "calls.txt").read_text().splitlines()

    def test_a_list_runs_every_class_and_keeps_every_report(self):
        rc, classes, calls = self.run_in("a.StartSmokeE2ETest, a.CorePlanE2ETest")
        self.assertEqual(0, rc)
        self.assertEqual(["a.CorePlanE2ETest", "a.StartSmokeE2ETest"], classes)
        self.assertEqual(2, len(calls))

    def test_a_mixed_list_leaves_the_first_map_classes_to_their_own_job(self):
        rc, classes, calls = self.run_in("a.CorePlanE2ETest,com.x.NewcomerE2ETest,com.x.FirstMapDownloadE2ETest#m")
        self.assertEqual((0, ["a.CorePlanE2ETest"], 1), (rc, classes, len(calls)))

    def test_only_first_map_classes_run_nothing_here(self):
        d = tempfile.mkdtemp()
        (Path(d) / "gradlew").write_text(FAKE); os.chmod(Path(d) / "gradlew", 0o755)
        r = subprocess.run(["bash", str(SCRIPT), "com.x.NewcomerE2ETest", "0"], cwd=d, capture_output=True, text=True)
        self.assertEqual(0, r.returncode)
        self.assertFalse((Path(d) / "calls.txt").exists())
        self.assertIn("first-map job", r.stdout)

    def test_no_list_runs_the_shard_once(self):
        rc, classes, calls = self.run_in("", "3")
        self.assertEqual((0, ["all"], 1), (rc, classes, len(calls)))
        self.assertIn("shardIndex=3", calls[0])


if __name__ == "__main__":
    unittest.main()
