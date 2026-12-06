"""tools/ci/pick_checks.py – the table of changed files → what CI runs. A mistake there lets real bugs through, so every
rule has its row; when in doubt the answer is full, never less."""
import unittest

import pick_checks as p

SHARED = {"app/src/main/java/com/onpath/app/routing/BRouterEngine.kt",
          "app/src/test/java/com/onpath/app/routing/PlanCodeTest.kt"}
SMOKES = {"phonelink-smoke": {"link"}, "routes-smoke": {"lang"}, "ui-smoke": {"ui-live"}, "sheet-smoke": {"sheet"}}


def pick(*files):
    r = p.select(list(files), shared=SHARED, smokes=SMOKES)
    return r["unit"], r["web"], r["docs"], r["release"]


class Table(unittest.TestCase):
    def test_rows(self):
        rows = [
            # (files, unit, web, docs, release)
            (["docs/team/board.md"], "none", "none", 1, 0),
            (["README.md"], "none", "none", 1, 0),
            (["web/app/src/main.ts"], "none", "full", 0, 0),
            (["web/app/test/phonelink-smoke.mjs"], "none", "groups:link", 0, 0),
            (["web/app/test/phonelink-smoke.mjs", "web/app/test/routes-smoke.mjs"], "none", "groups:lang,link", 0, 0),
            (["web/app/test/serve.mjs"], "none", "full", 0, 0),                 # a helper every smoke uses
            (["web/app/test/search-smoke.mjs"], "none", "full", 0, 0),          # not in web.yml's matrix: full
            (["web/app/test/phonelink-smoke.mjs", "web/app/src/main.ts"], "none", "full", 0, 0),
            (["app/src/main/java/com/onpath/app/ui/MapHost.kt"], "gate", "none", 0, 0),
            (["app/src/main/java/com/onpath/app/routing/BRouterEngine.kt"], "gate", "full", 0, 0),
            (["app/src/test/java/com/onpath/app/routing/PlanCodeTest.kt"], "gate", "full", 0, 0),
            (["app/src/androidTest/java/com/onpath/app/e2e/E2EBase.kt"], "gate", "none", 0, 0),
            (["core/src/main/kotlin/com/onpath/app/cells/MapCells.kt"], "full", "full", 0, 0),
            (["state/src/main/kotlin/x.kt"], "full", "full", 0, 0),
            (["strings/src/commonMain/composeResources/values/strings_maps.xml"], "full", "full", 0, 0),
            (["web/parity.json"], "full", "full", 0, 0),
            (["web/strings/de.json"], "full", "full", 0, 0),
            (["build.gradle.kts"], "full", "full", 0, 0),
            (["gradle/libs.versions.toml"], "full", "full", 0, 0),
            ([".github/workflows/web.yml"], "full", "full", 0, 0),
            (["tools/ci/train.sh"], "full", "full", 0, 0),
            (["app/src/main/assets/style/onpath.json"], "full", "full", 0, 0),
            (["tools/cells/build_cell.sh"], "full", "full", 0, 0),              # unknown: full
            (["something/new.txt"], "full", "full", 0, 0),
            (["app/build.gradle.kts"], "full", "full", 0, 1),
            (["docs/release-notes/v0.19.0.md"], "full", "full", 0, 1),
            ([".github/workflows/release.yml"], "full", "full", 0, 1),
            (["docs/team/board.md", "app/src/main/java/com/onpath/app/ui/MapHost.kt"], "gate", "none", 1, 0),
            (["docs/team/board.md", "web/app/test/ui-smoke.mjs"], "none", "groups:ui-live", 1, 0),
        ]
        for files, unit, web, docs, release in rows:
            with self.subTest(files=files):
                self.assertEqual((unit, web, docs, release), pick(*files))

    def test_never_less_than_full_for_a_full_file(self):
        # a full file among many small ones keeps everything full
        self.assertEqual(("full", "full"), pick("web/app/test/ui-smoke.mjs", "app/src/main/java/a.kt", "core/x.kt")[:2])

    def test_the_map_server_rollout_is_said(self):
        for f in ("tools/cloud/job_build.py", "tools/cells/build_cell.sh", "tools/make_style.py"):
            self.assertIn("test map server", p.select([f], shared=SHARED, smokes=SMOKES)["warn"], f)
        self.assertEqual("", p.select(["tools/dev/push_cell.sh"], shared=SHARED, smokes=SMOKES)["warn"])

    def test_nothing_changed(self):
        self.assertEqual(("none", "none", 0, 0), pick())


class TheRealFiles(unittest.TestCase):
    """The lists the script reads from the repository: web.yml's smoke steps and app/web-shared-files.txt."""
    def test_every_matrix_smoke_has_a_group(self):
        g = p.smoke_groups()
        for name in ("phonelink-smoke", "routes-smoke", "ui-smoke", "robust-smoke", "cells-smoke"):
            self.assertIn(name, g)
        # the map-store smokes run only on the laptop: a change to them is full, not „no group“
        for name in ("search-smoke", "kept-smoke", "poipin-smoke"):
            self.assertNotIn(name, g)

    def test_shared_files_are_paths_in_the_repository(self):
        shared = p.shared_app_files()
        self.assertTrue(shared)
        missing = [f for f in shared if not (p.ROOT / f).is_file() and f.startswith("app/src/main/")]
        self.assertEqual([], missing)


class Wobblers(unittest.TestCase):
    def test_the_list_reads_and_holds_no_class_1_test(self):
        for pat, f in p.wobblers():
            self.assertTrue((p.ROOT / f).is_file(), f"{f} does not exist")
            self.assertIsNone(p.CLASS_1.search(f), f"class 1 never runs again by itself: {f}")
            self.assertIsNone(p.CLASS_1.search(pat), f"class 1 never runs again by itself: {pat}")

    def test_class_1_is_recognised(self):
        for f in ("core/src/test/kotlin/com/onpath/app/recording/TrackWriterTest.kt",
                  "app/src/test/java/com/onpath/app/plansync/X.kt", "core/src/test/kotlin/com/onpath/app/sync/Y.kt",
                  "app/src/test/java/com/onpath/app/data/TourDbMigrationTest.kt", "core/src/x/backup/B.kt"):
            self.assertIsNotNone(p.CLASS_1.search(f), f)
        self.assertIsNone(p.CLASS_1.search("core/src/test/kotlin/com/onpath/app/testkit/RealLifeTest.kt"))


if __name__ == "__main__":
    unittest.main()
