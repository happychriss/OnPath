"""train.sh build and land refuse a train that touches the release or how we ship (held_back()): run against a scratch
origin with a `gh` that fails when called, so a refused train never dispatches anything and nothing is pushed."""
import os, shutil, subprocess, tempfile, unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
HELD = ["app/build.gradle.kts", "docs/release-notes/0.19.0.md", ".github/workflows/release.yml",
        ".github/workflows/planner-ship.yml", ".github/workflows/prerelease.yml", ".github/workflows/after-train.yml",
        ".github/actions/setup/action.yml"]


class TrainGuardTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp()); self.addCleanup(shutil.rmtree, self.tmp)
        self.bin = self.tmp / "bin"; self.bin.mkdir()
        (self.bin / "gh").write_text("#!/bin/sh\necho gh called >&2\nexit 9\n"); os.chmod(self.bin / "gh", 0o755)
        self.env = dict(os.environ, PATH=f"{self.bin}:{os.environ['PATH']}", GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@t",
                        GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@t")
        self.git("init", "-q", "--bare", "-b", "main", str(self.tmp / "origin.git"), cwd=self.tmp)
        self.work = self.tmp / "work"
        self.git("clone", "-q", str(self.tmp / "origin.git"), str(self.work), cwd=self.tmp)
        (self.work / "tools/ci").mkdir(parents=True)
        shutil.copy(HERE / "train.sh", self.work / "tools/ci/train.sh")
        (self.work / "README").write_text("x\n")
        self.git("checkout", "-q", "-b", "main"); self.git("add", "-A"); self.git("commit", "-qm", "base")
        self.git("push", "-q", "origin", "main")

    def git(self, *a, cwd=None):
        return subprocess.run(["git", *a], cwd=cwd or self.work, env=self.env, check=True,
                              capture_output=True, text=True).stdout.strip()

    def branch(self, name, path):
        self.git("checkout", "-q", "-b", name, "origin/main")
        f = self.work / path; f.parent.mkdir(parents=True, exist_ok=True); f.write_text("change\n")
        self.git("add", "-A"); self.git("commit", "-qm", name); self.git("push", "-q", "origin", name)
        sha = self.git("rev-parse", "HEAD"); self.git("checkout", "-q", "main")
        return sha

    def train(self, *a):
        return subprocess.run(["bash", "tools/ci/train.sh", *a], cwd=self.work, env=self.env, capture_output=True, text=True)

    def test_build_refuses_each_held_file_and_pushes_nothing(self):
        for i, path in enumerate(HELD):
            with self.subTest(path):
                sha = self.branch(f"b{i}", path)
                r = self.train("build", f"b{i}@{sha}")
                self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
                self.assertIn("STOP", r.stderr); self.assertIn(path, r.stderr)
                self.assertNotIn("gh called", r.stderr)
                self.assertNotIn("train/", self.git("ls-remote", "--heads", "origin"))

    def test_land_refuses_a_train_pushed_by_hand(self):
        sha = self.branch("train/by-hand", ".github/workflows/planner-ship.yml")
        r = self.train("land", "train/by-hand")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn(".github/workflows/planner-ship.yml", r.stderr); self.assertNotIn("gh called", r.stderr)
        self.assertNotEqual(self.git("ls-remote", "origin", "refs/heads/main").split()[0], sha)

    def test_other_workflows_are_not_held(self):
        # a workflow PR outside the shipping ones (e.g. web.yml) is not the guard's business
        out = subprocess.run(["bash", "-c", f'source <(sed -n "/^HELD=/p" {HERE / "train.sh"}); '
                              'printf "%s\\n" .github/workflows/web.yml app/src/x.kt docs/release-notes.md | grep -E "$HELD" || true'],
                             capture_output=True, text=True).stdout
        self.assertEqual(out.strip(), "")


if __name__ == "__main__":
    unittest.main()
