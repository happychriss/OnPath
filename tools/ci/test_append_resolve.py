"""append_resolve.py in a scratch repository: only items where both sides only appended are resolved."""
import subprocess, tempfile, unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "append_resolve.py"
ITEM = "docs/team/items/2026-12-06-x.md"
BASE = "# X\nStatus: open\n\n| when | what |\n| 1 | a |\n"


class AppendResolve(unittest.TestCase):
    def merge(self, path, main_text, branch_text):
        """Base → main and branch edit `path`; returns (script exit, file after, git status)."""
        d = tempfile.mkdtemp()
        g = lambda *a: subprocess.run(["git", *a], cwd=d, capture_output=True, text=True)
        g("init", "-q", "-b", "main"); g("config", "user.email", "t@t"); g("config", "user.name", "t")
        f = Path(d) / path; f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(BASE); g("add", "-A"); g("commit", "-qm", "base")
        g("checkout", "-qb", "branch"); f.write_text(branch_text); g("commit", "-qam", "branch")
        g("checkout", "-q", "main"); f.write_text(main_text); g("commit", "-qam", "main")
        self.assertNotEqual(0, g("merge", "-q", "--no-edit", "branch").returncode, "the plain merge must conflict")
        r = subprocess.run(["python3", str(SCRIPT)], cwd=d, capture_output=True, text=True)
        return r.returncode, f.read_text(), r.stdout, g("diff", "--name-only", "--diff-filter=U").stdout.split()

    def test_both_only_appended_main_first_then_the_branch(self):
        rc, text, out, unmerged = self.merge(ITEM, BASE + "| 2 | main |\n", BASE + "| 2 | branch |\n")
        self.assertEqual(0, rc)
        self.assertEqual(BASE + "| 2 | main |\n| 2 | branch |\n", text)
        self.assertIn(f"auto-resolved append-only conflict in {ITEM}", out)
        self.assertEqual([], unmerged)

    def test_an_edit_in_the_middle_stays_a_conflict(self):
        rc, text, _, unmerged = self.merge(ITEM, BASE.replace("open", "done") + "| 2 | main |\n", BASE + "| 2 | branch |\n")
        self.assertEqual(1, rc)
        self.assertIn("<<<<<<<", text)
        self.assertEqual([ITEM], unmerged)

    def test_a_file_outside_the_items_stays_a_conflict(self):
        other = "docs/team/testing.md"
        rc, text, _, unmerged = self.merge(other, BASE + "| 2 | main |\n", BASE + "| 2 | branch |\n")
        self.assertEqual(1, rc)
        self.assertEqual([other], unmerged)


if __name__ == "__main__":
    unittest.main()
