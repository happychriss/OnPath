package com.onpath.web

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files

/**
 * The engine tests that route on real BRouter data (code audit WD9, 2026-12-15): one place for where the data is and how a
 * test root gets it – the rd5 file linked into `segments/`, the app's profiles copied into `assets/brouter/`. The data:
 * ONPATH_SEGMENTS, else the CI job's $GITHUB_WORKSPACE/segments (web.yml downloads E10_N45 and E5_N50 before the tests),
 * else ~/onpath-routing/segments (CLAUDE.md; the planner's smokes use the same, web/app/test/harness.mjs). A test whose
 * file is not there is skipped.
 */
internal object RoutedEngine {
    val repo: File = File("../..").canonicalFile
    val segments = File(System.getenv("ONPATH_SEGMENTS")
        ?: System.getenv("GITHUB_WORKSPACE")?.let { "$it/segments" }
        ?: (System.getProperty("user.home") + "/onpath-routing/segments"))

    /** Skips the test when [rd5] is not in [segments]. */
    fun need(rd5: String = "E10_N45.rd5") = assumeTrue("no $rd5 in $segments", File(segments, rd5).isFile)

    /** [root]/segments/[rd5] → the real file, [root]/assets/brouter = the app's profiles. */
    fun link(root: File, rd5: String = "E10_N45.rd5") {
        File(root, "segments").mkdirs()
        Files.createSymbolicLink(File(root, "segments/$rd5").toPath(), File(segments, rd5).toPath())
        repo.resolve("app/src/main/assets/brouter").copyRecursively(File(root, "assets/brouter"))
    }

    /** The usual start: skipped without [rd5], the engine on [root], the data linked. */
    fun start(root: File, rd5: String = "E10_N45.rd5") {
        need(rd5)
        Engine.init(root.path)
        link(root, rd5)
    }
}
