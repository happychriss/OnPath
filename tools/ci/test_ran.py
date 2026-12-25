"""ran.sh / already_green.sh against a fake `gh`: a push run that skipped (job "already green") never counts as the
green run of a commit, a partial run never counts, and a push skips only when unit AND web ran in full."""
import json, os, re, subprocess, tempfile, textwrap, unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
SHA = "a" * 40

FAKE_GH = textwrap.dedent("""\
    #!/usr/bin/env python3
    import json, os, subprocess, sys
    data = json.load(open(os.environ["FAKE_GH_DATA"]))
    url, jq = sys.argv[2], sys.argv[sys.argv.index("--jq") + 1]
    path = url.split("?")[0].split("/actions/", 1)[1]
    body = data.get(path, {"workflow_runs": [], "jobs": []})
    sys.stdout.write(subprocess.run(["jq", "-r", jq], input=json.dumps(body), capture_output=True, text=True).stdout)
    """)


def run(i, title, at, concl="success"):
    return {"id": i, "conclusion": concl, "display_title": title, "created_at": at}


def jobs(*pairs):
    return {"jobs": [{"id": n, "name": name, "conclusion": c} for n, (name, c) in enumerate(pairs)]}


SKIP = jobs(("already green", "success"), ("unit", "skipped"), ("web-build", "skipped"))
# as web.yml really ends a skipped push run: its "results" job runs always() and succeeds (run 47786879709)
SKIP_WEB = jobs(("already green", "success"), ("web-build", "skipped"), ("jvm", "skipped"), ("results", "success"),
                ("warm-cache", "success"))
RAN = jobs(("already green", "skipped"), ("unit", "success"), ("web-build", "success"))


class RanTest(unittest.TestCase):
    def test_the_skip_job_has_the_name_ran_sh_filters(self):
        # GitHub names a job without `name:` by its id ("already-green"); the filter must match the shown name
        wanted = re.search(r'^SKIP_JOB="([^"]+)"', (HERE / "ran.sh").read_text(), re.M).group(1)
        for wf in ("unit.yml", "web.yml"):
            text = (HERE.parent.parent / ".github/workflows" / wf).read_text()
            job = re.search(r"^  already-green:\n((?:    .*\n|\n)+)", text, re.M)
            self.assertIsNotNone(job, wf)
            name = re.search(r"^    name: ([^#\n]+?)\s*(?:#.*)?$", job.group(1), re.M)
            self.assertEqual(name and name.group(1), wanted, wf)
            # the check job hangs on it and is shown by its id
            check = {"unit.yml": "unit", "web.yml": "web-build"}[wf]
            self.assertIn(f'"{check}"', re.search(r"^CHECK_JOBS=.*", (HERE / "ran.sh").read_text(), re.M).group(0))
            self.assertRegex(text, rf"(?m)^  {check}:\n    needs: already-green\n(?!    name:)")

    def sh(self, data, script, env_extra=None):
        with tempfile.TemporaryDirectory() as d:
            (Path(d) / "gh").write_text(FAKE_GH); os.chmod(Path(d) / "gh", 0o755)
            (Path(d) / "data.json").write_text(json.dumps(data))
            env = dict(os.environ, PATH=f"{d}:{os.environ['PATH']}", FAKE_GH_DATA=f"{d}/data.json",
                       REPO="o/r", GITHUB_REPOSITORY="o/r", **(env_extra or {}))
            return subprocess.run(["bash", "-c", script], cwd=HERE, env=env, capture_output=True, text=True)

    def test_a_skipped_push_run_is_passed_over_for_the_train_run(self):
        data = {"workflows/web.yml/runs": {"workflow_runs": [
                    run(3, "Web planner", "2026-12-06T22:30:00Z"),            # main push, skipped
                    run(2, "Web planner", "2026-12-06T22:18:00Z"),            # the train's full run
                    run(1, "Web planner [partial run]", "2026-12-06T22:10:00Z")]},
                "runs/3/jobs": SKIP, "runs/2/jobs": RAN, "runs/1/jobs": RAN}
        out = self.sh(data, f". ./ran.sh; full_green_runs web.yml {SHA}")
        self.assertEqual(out.stdout.split(), ["2"])

    def test_a_skipped_web_run_with_its_always_results_job_is_passed_over(self):
        # Planner ship run 47788293650 took the newer skipped run (no web-build) instead of the older green one
        data = {"workflows/web.yml/runs": {"workflow_runs": [
                    run(5, "Web planner", "2026-12-07T09:08:02Z"),            # main push, skipped, results ran
                    run(4, "Web planner", "2026-12-07T08:56:40Z")]},          # the train's full run
                "runs/5/jobs": SKIP_WEB, "runs/4/jobs": RAN}
        out = self.sh(data, f". ./ran.sh; full_green_runs web.yml {SHA}")
        self.assertEqual(out.stdout.split(), ["4"])

    def test_a_merged_pull_request_counts_its_own_push_run(self):
        # no train checked the merge commit: "already green" succeeds without a find and the checks run (51783342032)
        for wf, job in (("unit.yml", "unit"), ("web.yml", "web-build")):
            data = {f"workflows/{wf}/runs": {"workflow_runs": [run(8, "a push run", "2026-12-25T12:14:09Z")]},
                    "runs/8/jobs": jobs(("already green", "success"), (job, "success"), ("warm-cache", "success"))}
            self.assertEqual(self.sh(data, f". ./ran.sh; full_green_runs {wf} {SHA}").stdout.split(), ["8"], wf)

    def test_the_shipping_run_is_the_newest_green_run_that_holds_the_artifact(self):
        art = lambda *names: {"artifacts": [{"name": n, "expired": False} for n in names]}
        data = {"workflows/web.yml/runs": {"workflow_runs": [
                    run(7, "Web planner", "2026-12-07T09:08:02Z"),            # ran, but holds no web-build
                    run(6, "Web planner", "2026-12-07T08:56:40Z")]},
                "runs/7/jobs": RAN, "runs/6/jobs": RAN,
                "runs/7/artifacts": art("web-planner-results"), "runs/6/artifacts": art("web-planner-results", "web-build")}
        out = self.sh(data, f". ./ran.sh; shipping_run web.yml {SHA} web-build")
        self.assertEqual(out.stdout.split(), ["6"])
        out = self.sh(data, f". ./ran.sh; shipping_run web.yml {SHA}")
        self.assertEqual(out.stdout.split(), ["7"])

    def test_a_push_skips_only_when_unit_and_web_ran_in_full(self):
        both = {"workflows/unit.yml/runs": {"workflow_runs": [run(5, "Unit tests", "2026-12-06T22:18:00Z")]},
                "workflows/web.yml/runs": {"workflow_runs": [run(6, "Web planner", "2026-12-06T22:18:00Z")]},
                "runs/5/jobs": RAN, "runs/6/jobs": RAN}
        out = self.sh(both, f"./already_green.sh {SHA}", {"GITHUB_RUN_ID": "9"})
        self.assertEqual((out.returncode, out.stdout.strip()), (0, "unit run 5, web run 6"))

        partial_web = dict(both, **{"workflows/web.yml/runs": {"workflow_runs": [
            run(6, "Web planner [partial run]", "2026-12-06T22:18:00Z")]}})
        self.assertEqual(self.sh(partial_web, f"./already_green.sh {SHA}").returncode, 1)

        no_unit = dict(both, **{"workflows/unit.yml/runs": {"workflow_runs": []}})
        self.assertEqual(self.sh(no_unit, f"./already_green.sh {SHA}").returncode, 1)

    def test_the_asking_run_never_counts_itself(self):
        data = {"workflows/unit.yml/runs": {"workflow_runs": [run(5, "Unit tests", "2026-12-06T22:18:00Z")]},
                "workflows/web.yml/runs": {"workflow_runs": [run(6, "Web planner", "2026-12-06T22:18:00Z")]},
                "runs/5/jobs": RAN, "runs/6/jobs": RAN}
        self.assertEqual(self.sh(data, f"./already_green.sh {SHA}", {"GITHUB_RUN_ID": "6"}).returncode, 1)


if __name__ == "__main__":
    unittest.main()
