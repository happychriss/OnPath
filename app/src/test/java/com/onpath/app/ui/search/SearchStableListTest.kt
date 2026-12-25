package com.onpath.app.ui.search

import com.onpath.app.search.AreaPlan
import com.onpath.app.search.OfflineIndex
import com.onpath.app.search.Place
import com.onpath.app.search.SearchProvider
import com.onpath.app.search.SearchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Field bug 0.13.2 (owner): typing "olive hilde…" showed the restaurant for a very short moment, then the list jumped to
 * a different one. The online answer (Photon) finds "Restaurant Olive" in Hilden; offline only loose matches ("Oliver
 * Schilder", "Olivenhain Wilde": a typo / a word inside a word) – the offline POI "Restaurant Olive" has no town words.
 *
 * Rule: for the same text, rows on screen never move or vanish – later answers (online, a re-indexed map) only add
 * rows below. A newer text is ranked afresh, and online rows of the older text that still match it stay in that list.
 */
class SearchStableListTest {
    @get:Rule val tmp = TemporaryFolder()

    private val hilden = 51.17 to 6.94

    private fun pois(dir: File, vararg names: String) {
        File(dir, OfflineIndex.POIS).writeText("""{"type":"FeatureCollection","features":[""" + names.mapIndexed { i, n ->
            """{"type":"Feature","geometry":{"type":"Point","coordinates":[${6.93 + i * 0.002},${51.16 + i * 0.001}]},"properties":{"id":"n$i","kind":"restaurant","name":"$n"}}"""
        }.joinToString(",") + "]}")
        File(dir, OfflineIndex.POIS).setLastModified(System.currentTimeMillis() + names.size * 10_000L)
    }

    /** Photon as seen for "olive h…" near Hilden: the restaurant first (a little slow, like the network). */
    private val photon = object : SearchProvider {
        override val attribution = "test"
        override fun search(query: String, lat: Double, lon: Double, limit: Int): List<Place> {
            Thread.sleep(80)
            return listOf(
                Place("o:N101", "Restaurant Olive", "restaurant", 51.1655, 6.9395, address = "Mittelstraße 1, 40721 Hilden",
                    source = Place.Source.ONLINE, cc = "DE", town = "Hilden"),
                Place("o:N102", "Hopmanns Olive", "restaurant", 51.20, 6.98, address = "Ziegeleiweg 2, 40699 Erkrath",
                    source = Place.Source.ONLINE, cc = "DE", town = "Erkrath"),
            )
        }
    }

    private fun waitFor(what: String, ms: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) { if (System.currentTimeMillis() > end) throw AssertionError("timeout: $what"); Thread.sleep(1) }
    }

    /**
     * Every distinct result list shown for [text] (polled every ms – each state lasts ≥ the 350 ms debounce). The list of
     * the text before, still on screen until the first answer for [text], is left out.
     */
    private class Recorder(private val s: SearchSession, private val text: String) {
        val seen = ArrayList<List<String?>>()
        private val before = s.ui.results.map { it.place.name }
        @Volatile private var on = true
        private val t = Thread {
            while (on) {
                val u = s.ui
                if (u.query == text) {
                    val names = u.results.map { it.place.name }
                    synchronized(seen) { if (seen.lastOrNull() != names && !(seen.isEmpty() && names == before)) seen += names }
                }
                Thread.sleep(1)
            }
        }.apply { isDaemon = true; start() }
        fun stop(): List<List<String?>> { on = false; t.join(); return synchronized(seen) { seen.toList() } }
    }

    /** Each list shown for one text starts with the rows of the one before (rows only added below). */
    private fun assertNoJump(lists: List<List<String?>>) {
        for ((a, b) in lists.zipWithNext())
            assertEquals("rows on screen moved or vanished: $a → $b (all: $lists)", a, b.take(a.size))
    }

    private fun session(scope: CoroutineScope, data: File, files: File, plan: () -> AreaPlan = { AreaPlan.of(data) }) =
        SearchSession(scope, data, files, SearchStore(object : android.content.ContextWrapper(null) {
            // no Android in a JVM test: recents are not used here
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), photon, areaPlan = plan, openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            context = { SearchContext(hilden.first, hilden.second, null) })

    private fun onlineDone(s: SearchSession, text: String) {
        waitFor("online answer for '$text'") { s.ui.query == text && s.ui.onlineState == OnlineState.LOADING }
        waitFor("online answer for '$text'") { s.ui.onlineState == OnlineState.DONE }
        Thread.sleep(50)
    }

    /**
     * The map's street that fits only „Laurin…“ waits for the online answer and stands below the restaurant; it waits at most
     * [SearchState.PART_WAIT_MS] (the test's clock), and not at all without a network or when the service fails. A street that
     * fits every word never waits.
     */
    private fun aPartlyFittingStreetWaits(scope: CoroutineScope) {
        val data = tmp.newFolder("streets")
        File(javaClass.getResource("/search/addresses-fixture.sqlite")!!.toURI()).copyTo(File(data, com.onpath.app.search.AddressIndex.FILE))
        val main = java.util.concurrent.Executors.newSingleThreadExecutor()
        fun open(answer: () -> List<Place>, net: Boolean, clock: CountDownLatch) = SearchSession(CoroutineScope(scope.coroutineContext + main.asCoroutineDispatcher()), data,
            tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
                override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
            }), object : SearchProvider {
                override val attribution = "test"
                override fun search(query: String, lat: Double, lon: Double, limit: Int) = answer()
            }, openAddresses = { com.onpath.app.search.JdbcAddressDb(it) }, areaPlan = { AreaPlan.of(data) }, openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            networkUp = { net }, wait = { ms -> assertEquals(SearchState.PART_WAIT_MS, ms); kotlinx.coroutines.runInterruptible(Dispatchers.IO) { clock.await() } },
            context = { SearchContext(46.67, 11.16, null) })
        val restaurant = listOf(Place("o:N101", "Restaurant Laurin", "restaurant", 51.1655, 6.9395, address = "Mittelstraße 1, 40721 Hilden", source = Place.Source.ONLINE, cc = "DE", town = "Hilden"))
        val text = "Restaurant Laurin Hilden"
        fun SearchSession.type(q: String) = main.submit { onQuery(q) }.get()
        fun SearchSession.ids() = ui.results.map { it.place.id.substringBefore(':') }
        val never = CountDownLatch(1)
        try {
            // online answers within the wait: nothing shown before it, then the restaurant, the street below
            val answer = CountDownLatch(1)
            open({ answer.await(); restaurant }, true, never).let { s ->
                s.type(text)
                waitFor("the street kept back") { s.ui.held.isNotEmpty() }
                assertTrue("only the spinner meanwhile", s.ui.results.isEmpty() && s.ui.searching && s.ui.nothingFound == null)
                answer.countDown()
                waitFor("online") { s.ui.onlineState == OnlineState.DONE }
                assertEquals("o", s.ids().first()); assertTrue("the street below: ${s.ids()}", "a" in s.ids().drop(1))
            }
            // later than the wait: the street shows, the restaurant goes below it (no row moves)
            val late = CountDownLatch(1); val clock = CountDownLatch(1)
            open({ late.await(); restaurant }, true, clock).let { s ->
                s.type(text)
                waitFor("the street kept back") { s.ui.held.isNotEmpty() }
                clock.countDown()
                waitFor("the street after the wait") { "a" in s.ids() }
                assertTrue("still searching", s.ui.searching)
                late.countDown()
                waitFor("online") { s.ui.onlineState == OnlineState.DONE }
                assertEquals("a", s.ids().first()); assertEquals("o", s.ids().last())
            }
            // the service fails / no network / every word fits: no wait
            open({ throw java.io.IOException("down") }, true, never).let { s -> s.type(text); waitFor("the street once the service failed") { "a" in s.ids() && s.ui.onlineDown } }
            val held = CountDownLatch(1)
            open({ held.await(); restaurant }, false, never).let { s -> s.type(text); waitFor("the street at once without a network") { "a" in s.ids() } }
            open({ held.await(); restaurant }, true, never).let { s -> s.type("Laurinstraße 5 Meran"); waitFor("a full match at once") { "a" in s.ids() }; assertTrue(s.ui.held.isEmpty()) }
            held.countDown()
        } finally { never.countDown(); main.shutdown() }
    }

    @Test fun typingOnKeepsTheRestaurantOnTop() {
        val data = tmp.newFolder("data")
        pois(data, "Restaurant Olive", "Oliver Schilder", "Olivenhain Wilde")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val s = session(scope, data, tmp.newFolder("files"))
        try {
            s.onQuery("olive hild")
            onlineDone(s, "olive hild")
            assertTrue(s.ui.results.any { it.place.name == "Restaurant Olive" })

            // one more letter: the online rows that still match stay; the fresh answer only adds below
            val rec = Recorder(s, "olive hilde")
            s.onQuery("olive hilde")
            onlineDone(s, "olive hilde")
            val lists = rec.stop()
            assertTrue("something shown: $lists", lists.isNotEmpty())
            assertNoJump(lists)
            // the exact name + town match is on top, from the first list for this text to the last
            assertEquals("Restaurant Olive", lists.first().first())
            assertEquals("Restaurant Olive", lists.last().first())
            aPartlyFittingStreetWaits(scope)
        } finally { scope.cancel() }
    }

    @Test fun indexSwapMidQueryOnlyAddsBelow() {
        val data = tmp.newFolder("data")
        pois(data, "Zoggler Hütte")
        val gate = AtomicReference(CountDownLatch(0))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val s = session(scope, data, tmp.newFolder("files"), plan = { gate.get().await(30, TimeUnit.SECONDS); AreaPlan.of(data) })
        try {
            s.onQuery("zog")
            waitFor("first index") { s.ui.hits.isNotEmpty() }

            // a map cell joins (the "Search words read" moment): the old index finds nothing for the text, online finds
            // the restaurant; then the new index answers with loose offline matches
            pois(data, "Zoggler Hütte", "Oliver Schilder", "Olivenhain Wilde")
            val slow = CountDownLatch(1); gate.set(slow)
            val rec = Recorder(s, "olive hilde")
            s.onQuery("olive hilde")
            onlineDone(s, "olive hilde")
            assertEquals("Restaurant Olive", s.ui.results.first().place.name)
            slow.countDown()
            waitFor("new index answers") { s.ui.results.any { it.place.name == "Oliver Schilder" } }
            onlineDone(s, "olive hilde")
            val lists = rec.stop()
            assertNoJump(lists)
            assertEquals("Restaurant Olive", lists.last().first())
        } finally { gate.set(CountDownLatch(0)); scope.cancel() }
    }
}
