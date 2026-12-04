package com.onpath.app.cells

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `StoreLayout.Faults` lives in production code (core) for the store's crash tests; arming it from the app would make
 * real joins fail or "crash" (captain 2026-12-04). Nothing under app/src/main may call arm / armFailure / observe.
 */
class FaultsNotInAppTest {
    @Test fun theAppNeverArmsFaults() {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val bad = Regex("""Faults\s*\.\s*(arm|armFailure|observe)\b""")
        val hits = main.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .flatMap { f -> f.readLines().withIndex().filter { bad.containsMatchIn(it.value) }.map { "${f.path}:${it.index + 1}: ${it.value.trim()}" } }
            .toList()
        assertTrue("checked folder has sources: ${main.absolutePath}", main.walkTopDown().any { it.extension == "kt" })
        assertTrue("Faults armed from app code:\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
