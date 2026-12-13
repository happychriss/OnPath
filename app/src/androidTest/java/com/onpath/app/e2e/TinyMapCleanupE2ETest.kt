package com.onpath.app.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.JUnitCore
import org.junit.runner.Result
import org.junit.runner.RunWith
import org.junit.runners.BlockJUnit4ClassRunner
import org.junit.runners.model.FrameworkMethod
import java.io.File

/**
 * The tests' placeholder map ([E2EBase.writeTinyMapPackage]: one empty tile over the whole world) never stays on the
 * phone. Field 2026-12-13, Chriss' Pixel 7: an E2E run had left it, the app took every place as covered and loaded no map,
 * without a word. Each case runs a small E2EBase test of its own inside (no app start), also a red one – in a folder of its
 * own, never in the app's: the phone may hold real maps and a real download queue (captain 2026-12-13).
 */
@RunWith(AndroidJUnit4::class)
class TinyMapCleanupE2ETest {
    /** No @Test in here: the runner of the whole suite must not pick these up, only [run] does. */
    class Inner : E2EBase() {
        override val dataDir: File get() = InstrumentationRegistry.getInstrumentation().targetContext
            .let { File(it.externalCacheDir ?: it.cacheDir, "tiny-map-test") } // external: the shell copies the routing data there
        val dir: File get() = dataDir
        fun write() { dir.mkdirs(); writeTinyMapPackage(dir) }
        fun green() = write()
        fun red() { write(); throw AssertionError("red on purpose") }
        fun startsClean() { assertEquals("placeholder files at the start of a test", emptyList<String>(), left(dir)) }
        fun nothing() {}
    }

    private val dir = Inner().dir

    @Before @After fun empty() { dir.deleteRecursively() }

    @Test fun goneAfterAGreenTest() {
        assertTrue(run("green").wasSuccessful())
        assertEquals(emptyList<String>(), left(dir))
    }

    @Test fun goneAfterARedTest() {
        val r = run("red")
        assertEquals("only the red on purpose", listOf("red on purpose"), r.failures.map { it.message })
        assertEquals(emptyList<String>(), left(dir))
    }

    /** A run that was killed never reached its end: the next test starts without its placeholder. */
    @Test fun goneAtTheStartAfterAKilledRun() {
        Inner().write()
        assertTrue("the placeholder is there", "base.pmtiles" in left(dir))
        val r = run("startsClean")
        assertTrue(r.failures.joinToString { it.message.orEmpty() }, r.wasSuccessful())
    }

    /** Only the placeholder goes: a real map package, its routing data and downloaded areas stay. */
    @Test fun aRealMapStays() {
        val files = listOf("base.pmtiles", "routes.geojson", "segments/E10_N45.rd5", "cells/requests.json").map { File(dir, it) }
        files.forEach { it.parentFile!!.mkdirs(); it.writeBytes(ByteArray(5_000)) }
        assertTrue(run("nothing").wasSuccessful())
        files.forEach { assertTrue("$it stays", it.isFile) }
    }

    private fun run(method: String): Result = JUnitCore().run(object : BlockJUnit4ClassRunner(Inner::class.java) {
        override fun computeTestMethods() = listOf(FrameworkMethod(Inner::class.java.getMethod(method)))
    }).also { assertFalse("the inner test ran", it.runCount == 0) }

    private companion object {
        fun left(dir: File): List<String> =
            listOf("base.pmtiles", "terrain.pmtiles", "routes.geojson", "trails.geojson", "segments/E10_N45.rd5").filter { File(dir, it).exists() }
    }
}
