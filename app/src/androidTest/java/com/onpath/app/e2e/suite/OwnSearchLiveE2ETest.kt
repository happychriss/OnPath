package com.onpath.app.e2e.suite

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.search.OwnSearch
import com.onpath.app.search.OwnSearchProvider
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Helper branch only (never merge): what the real service answers, read by the app. Red on purpose: only a red run shows its text. */
@RunWith(AndroidJUnit4::class)
class OwnSearchLiveE2ETest {
    @Test fun answers() {
        val p = OwnSearchProvider("OnPath-test", OwnSearch.url()!!, 10_000)
        val out = listOf("Bozen", "Meraan", "Meran", "Restaurant Olive Hilden", "Mittelstraße 40 Hilden").map { q ->
            val t = System.currentTimeMillis()
            val r = try { p.search(q, 51.17, 6.93, 10).take(4).joinToString(" | ") { "${it.name};${it.kind};${it.sub};${it.cc};${it.address};${it.exact};${it.alt}" } } catch (e: Exception) { e.toString() }
            "$q (${System.currentTimeMillis() - t} ms) = $r"
        }
        fail("LIVE " + out.joinToString(" ## "))
    }
}
