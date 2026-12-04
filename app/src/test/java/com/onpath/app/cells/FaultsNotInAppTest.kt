package com.onpath.app.cells

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * `StoreLayout.Faults` lives in production code (core) for the store's crash tests; arming it from the app would make
 * real joins fail or "crash" (captain 2026-12-04). Nothing under app/src/main may call arm / armFailure / observe, nor
 * import Faults or its members (a bare `arm(…)` after an import is a call too).
 */
class FaultsNotInAppTest {
    private val call = Regex("""Faults\s*\.\s*(arm\w*|observe|failRestore)\b""")
    /** `import …Faults`, `import …Faults.arm`, `import …Faults.*`, `import …StoreLayout.*` (brings Faults), with or without `as`. */
    private val import = Regex("""^\s*import\s+[\w.]*(\bFaults\b|\bStoreLayout\s*\.\s*\*)""")

    private fun hits(main: File): List<String> = main.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
        .flatMap { f ->
            f.readLines().withIndex().filter { call.containsMatchIn(it.value) || import.containsMatchIn(it.value) }
                .map { "${f.path}:${it.index + 1}: ${it.value.trim()}" }
        }.toList()

    @Test fun theAppNeverArmsFaults() {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        assertTrue("checked folder has sources: ${main.absolutePath}", main.walkTopDown().any { it.extension == "kt" })
        val found = hits(main)
        assertTrue("Faults armed or imported in app code:\n" + found.joinToString("\n"), found.isEmpty())
    }

    /** The check itself bites on a call and on every import form. */
    @Test fun theCheckFindsCallsAndImports() {
        val dir = java.nio.file.Files.createTempDirectory("faults").toFile()
        try {
            val lines = listOf(
                "StoreLayout.Faults.arm(\"x\")",
                "StoreLayout.Faults.armError(\"x\")",
                "StoreLayout.Faults.failRestore = true",
                "import com.onpath.app.cells.StoreLayout.Faults",
                "import com.onpath.app.cells.StoreLayout.Faults.arm",
                "import com.onpath.app.cells.StoreLayout.Faults.*",
                "import com.onpath.app.cells.StoreLayout.*",
                "import com.onpath.app.cells.StoreLayout.Faults as F",
            )
            lines.forEachIndexed { i, l -> File(dir, "F$i.kt").writeText("package x\n$l\n") }
            File(dir, "Ok.kt").writeText("package x\nimport com.onpath.app.cells.StoreLayout\nval n = StoreLayout.fileOf(java.io.File(\"a\"), \"data-000001\", \"b\")\n")
            assertEquals(lines.size, hits(dir).size)
        } finally { dir.deleteRecursively() }
    }
}
