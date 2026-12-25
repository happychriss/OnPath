"""ship_needed.sh: which green main commits become a test build + test planner (after-train.yml). Runs against a scratch
repository with a `gh` that answers how many release runs the commit has."""
import os, shutil, subprocess, tempfile, unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent


class ShipNeededTest(unittest.TestCase):
    def setUp(self):
        self.work = Path(tempfile.mkdtemp()); self.addCleanup(shutil.rmtree, self.work)
        bin_ = self.work / ".bin"; bin_.mkdir()
        (bin_ / "gh").write_text('#!/bin/sh\n[ "$RELEASE_RUNS" = broken ] && exit 1\necho "$RELEASE_RUNS"\n')
        os.chmod(bin_ / "gh", 0o755)
        self.env = dict(os.environ, PATH=f"{bin_}:{os.environ['PATH']}", GITHUB_REPOSITORY="o/r", RELEASE_RUNS="0",
                        GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@t", GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@t")
        self.git("init", "-q", "-b", "main")
        self.version("1.0.0"); self.git("tag", "v1.0.0")
        self.commit("app/src/main/a.kt"); self.git("tag", "test-aaa")

    def git(self, *a):
        subprocess.run(["git", *a], cwd=self.work, env=self.env, check=True, capture_output=True)

    def commit(self, path, text=None):
        f = self.work / path; f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text or (f.read_text() if f.exists() else "") + "x\n")
        self.git("add", path); self.git("commit", "-qm", path)

    def version(self, v):
        self.commit("app/build.gradle.kts", f'val v = x ?: "{v}"\n')

    def ships(self, runs="0"):
        r = subprocess.run(["bash", str(HERE / "ship_needed.sh"), "HEAD"], cwd=self.work,
                           env=dict(self.env, RELEASE_RUNS=runs), capture_output=True, text=True)
        return r.returncode, r.stdout + r.stderr

    def test_code_of_the_app_or_the_planner_ships(self):
        for path in ["app/src/main/b.kt", "core/src/main/kotlin/c.kt", "strings/de.xml", "web/app/src/m.ts",
                     "web/host/src/w.ts", "gradle/libs.versions.toml", "settings.gradle.kts"]:
            with self.subTest(path):
                self.commit(path); self.assertEqual(self.ships()[0], 0, self.ships()[1])
                self.git("tag", "test-" + path.replace("/", "-"))
                self.assertEqual(self.ships()[0], 1, self.ships()[1])

    def test_workflows_docs_and_tests_alone_do_not(self):
        for path in [".github/workflows/web.yml", "tools/ci/x.sh", "docs/a.md", "app/src/test/java/T.kt",
                     "app/src/androidTest/T.kt", "core/src/testkit/T.kt", "web/app/test/s.mjs", "web/test/cases.json"]:
            self.commit(path)
        code, said = self.ships()
        self.assertEqual(code, 1, said); self.assertIn("test-aaa", said)

    def test_a_workflow_merge_on_top_of_an_unshipped_train_ships_the_train(self):
        self.commit("app/src/main/b.kt"); self.commit(".github/workflows/web.yml")
        self.assertEqual(self.ships()[0], 0, self.ships()[1])

    def test_a_release_ships_itself_and_counts_as_shipped(self):
        self.version("1.1.0")
        self.assertEqual(self.ships(runs="1")[0], 1)
        self.commit("app/src/main/fix.kt")  # the release failed, a train with its fix follows
        self.assertEqual(self.ships(runs="0")[0], 0)
        self.git("tag", "v1.1.0")
        self.assertEqual(self.ships()[0], 1)

    def test_a_failed_check_is_neither_yes_nor_no(self):
        self.version("1.1.0")
        self.assertEqual(self.ships(runs="broken")[0], 2)


if __name__ == "__main__":
    unittest.main()
