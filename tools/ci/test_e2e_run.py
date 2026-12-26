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
    [ -e red ] && fail="<failure>java.lang.AssertionError: timeout: the pin
    	at org.junit.Assert.fail(Assert.java:89)
    	at com.onpath.app.e2e.X.t(X.kt:380)</failure>"
    echo "<testsuite><testcase classname='${cls:-all}' name='t'>${fail:-}</testcase></testsuite>" > "$out/r.xml"
    echo "$@" >> calls.txt
    [ -z "${fail:-}" ]
    """)
ADB = textwrap.dedent("""\
    #!/usr/bin/env bash
    [ "$2" = -d ] || exit 0
    echo "12-25 04:00:00.0  1  1 I OnPath  : [plan] of the test before"
    echo "12-25 04:00:01.0  1  1 I TestRunner: started: t(a.CorePlanE2ETest)"
    echo "12-25 04:00:02.0  1  1 I OnPath  : [plan] Pin chip tapped"
    echo "12-25 04:00:02.1  1  1 E EGL_emulation: noise"
    echo "12-25 04:00:02.2  1  1 D AndroidRuntime: Shutting down VM"
    echo "12-25 04:00:02.3  1  1 E AndroidRuntime: FATAL EXCEPTION: main"
    echo "12-25 04:00:03.0  1  1 I TestRunner: finished: t(a.CorePlanE2ETest)"
    echo "12-25 04:00:04.0  1  1 I OnPath  : [plan] of the test after"
    """)


class E2eRun(unittest.TestCase):
    def start(self, tests, shard="0", red=False):
        d = Path(tempfile.mkdtemp())
        for name, text in (("gradlew", FAKE), ("adb", ADB)):
            (d / name).write_text(text); os.chmod(d / name, 0o755)
        if red: (d / "red").touch()
        env = dict(os.environ, PATH=f"{d}:{os.environ['PATH']}")
        return d, subprocess.run(["bash", str(SCRIPT), tests, shard], cwd=d, env=env, capture_output=True, text=True)

    def run_in(self, tests, shard="0"):
        d, r = self.start(tests, shard)
        classes = sorted({line.split("classname='")[1].split("'")[0]
                          for f in glob.glob(f"{d}/e2e-out/results/**/*.xml", recursive=True) for line in open(f)})
        self.assertNotIn("E2E red", r.stdout)
        return r.returncode, classes, (d / "calls.txt").read_text().splitlines()

    def test_a_list_runs_every_class_and_keeps_every_report(self):
        rc, classes, calls = self.run_in("a.StartSmokeE2ETest, a.CorePlanE2ETest")
        self.assertEqual(0, rc)
        self.assertEqual(["a.CorePlanE2ETest", "a.StartSmokeE2ETest"], classes)
        self.assertEqual(2, len(calls))

    def test_a_mixed_list_leaves_the_first_map_classes_to_their_own_job(self):
        rc, classes, calls = self.run_in("a.CorePlanE2ETest,com.x.NewcomerE2ETest,com.x.FirstMapDownloadE2ETest#m")
        self.assertEqual((0, ["a.CorePlanE2ETest"], 1), (rc, classes, len(calls)))
        d, r = self.start("com.x.NewcomerE2ETest")
        self.assertEqual(0, r.returncode)
        self.assertFalse((d / "calls.txt").exists(), "only first-map classes: nothing runs here")
        self.assertIn("first-map job", r.stdout)

    def test_a_red_run_says_the_method_its_failure_and_the_apps_log_of_that_method(self):
        d, r = self.start("a.CorePlanE2ETest", red=True)
        self.assertEqual(1, r.returncode)
        said = r.stdout[r.stdout.index("::group::E2E red: 1 "):]
        for text in ("a.CorePlanE2ETest#t", "timeout: the pin", "X.kt:380", "Pin chip tapped", "FATAL EXCEPTION"): self.assertIn(text, said)
        for text in ("EGL_emulation", "Shutting down VM", "of the test before", "of the test after"): self.assertNotIn(text, said)
        # the first-map job (its log is public, its build has the map key): the failure text, none of the app's lines
        said = subprocess.run(["python3", str(SCRIPT.parent / "e2e_failures.py"), "--texts", f"{d}/e2e-out/results", f"{d}/none"],
                              capture_output=True, text=True).stdout
        for text in ("E2E red: 1 ", "a.CorePlanE2ETest#t", "timeout: the pin", "X.kt:380"): self.assertIn(text, said)
        self.assertNotIn("Pin chip tapped", said)

    def test_no_list_runs_the_shard_once(self):
        rc, classes, calls = self.run_in("", "3")
        self.assertEqual((0, ["all"], 1), (rc, classes, len(calls)))
        self.assertIn("shardIndex=3", calls[0])


if __name__ == "__main__":
    unittest.main()
