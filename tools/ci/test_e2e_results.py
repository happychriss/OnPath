"""e2e_results: a skipped test is said and never counts as passed (2026-11-30: FirstMapDownloadE2ETest was skipped in every
GitHub run since 2026-11-20 and reported green). Run: cd tools/ci && python3 -m unittest test_e2e_results"""
import os, tempfile, unittest
from e2e_results import read, report

CASE = '<testcase classname="com.onpath.app.e2e.%s" name="%s">%s</testcase>'
SKIP = "<failure>org.junit.AssumptionViolatedException: needs a map key\n\tat org.junit.Assume</failure>"
FAIL = "<failure>java.lang.AssertionError: wrong</failure>"


class E2EResultsTest(unittest.TestCase):
    def out(self, *cases):
        d = tempfile.mkdtemp()
        os.makedirs(d + "/e2e-report-0")
        with open(d + "/e2e-report-0/TEST-a.xml", "w") as f:
            f.write("<testsuites><testsuite>%s</testsuite></testsuites>" % "".join(CASE % c for c in cases))
        return d

    def run_(self, requested, *cases):
        lines, code = report(read(self.out(*cases)), requested)
        return "\n".join(lines), code

    def test_all_run_is_green(self):
        text, code = self.run_("com.onpath.app.e2e.A", ("A", "x", ""), ("A", "y", ""))
        self.assertEqual(0, code)
        self.assertIn("2 run, 0 failed, 0 skipped", text)

    def test_a_requested_test_that_was_skipped_is_red_and_named_with_its_reason(self):
        text, code = self.run_("com.onpath.app.e2e.A", ("A", "x", SKIP))
        self.assertEqual(3, code)
        self.assertIn("0 run, 0 failed, 1 skipped", text)
        self.assertIn("A#x", text)
        self.assertIn("needs a map key", text)

    def test_a_requested_test_skipped_beside_green_ones_is_red_too(self):
        self.assertEqual(3, self.run_("com.onpath.app.e2e.A", ("A", "x", ""), ("A", "y", SKIP))[1])
        self.assertEqual(3, self.run_("com.onpath.app.e2e.A,com.onpath.app.e2e.B", ("A", "x", ""), ("B", "y", SKIP))[1])

    def test_a_requested_method_only_counts_itself(self):
        self.assertEqual(0, self.run_("com.onpath.app.e2e.A#x", ("A", "x", ""), ("A", "y", SKIP))[1])
        self.assertEqual(3, self.run_("com.onpath.app.e2e.A#y", ("A", "x", ""), ("A", "y", SKIP))[1])

    def test_the_full_run_names_what_it_skipped_and_stays_green(self):
        text, code = self.run_("", ("A", "x", ""), ("Tool", "t", SKIP), ("B", "s", "<skipped/>"))
        self.assertEqual(0, code)
        self.assertIn("1 run, 0 failed, 2 skipped", text)
        self.assertIn("Tool#t", text)

    def test_nothing_run_at_all_is_red(self):
        self.assertEqual(3, self.run_("", ("A", "x", SKIP))[1])
        self.assertEqual(3, self.run_("com.onpath.app.e2e.A")[1])

    def test_a_requested_class_that_is_missing_is_red(self):
        self.assertEqual(3, self.run_("com.onpath.app.e2e.Gone", ("A", "x", ""))[1])

    def test_a_failure_is_red(self):
        text, code = self.run_("", ("A", "x", FAIL), ("A", "y", ""))
        self.assertEqual(1, code)
        self.assertIn("2 run, 1 failed, 0 skipped", text)


if __name__ == "__main__":
    unittest.main()
