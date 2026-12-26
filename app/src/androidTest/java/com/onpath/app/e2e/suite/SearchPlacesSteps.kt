package com.onpath.app.e2e.suite

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Geo
import com.onpath.app.net.Http
import com.onpath.app.net.HttpDriver
import com.onpath.app.net.HttpRequest
import com.onpath.app.net.HttpResponse
import com.onpath.app.search.SearchHit
import com.onpath.app.search.SearchKinds
import com.onpath.app.ui.search.OnlineState
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.common_ok
import com.onpath.strings.plan_hint_first_point_question
import com.onpath.strings.search_online_again
import com.onpath.strings.search_online_down
import com.onpath.strings.search_online_note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The place search as on the evening it failed (Chriss 2026-12-23): Photon refuses the connection. „Meran“ and „Bozen“ must
 * stand on top at once (the town list in the app), and still after a tap on „Weiter online suchen“ (the stand-in's answer).
 * Then Photon is back: „Restaurant Olive Hilden“ typed in Meran finds the restaurant.
 *
 * No request leaves the phone: [LocalAnswers] takes the place of [Http.driver] for the step. Meran and Bozen are Nominatim's
 * recorded answers (the same files as app/src/test/resources/nominatim), Olive's is REBUILT in Photon's format (see the
 * file's `_note`). Real taps and the real search page; the view model is only read, to wait and check.
 */
class SearchPlacesSteps(private val h: com.onpath.app.e2e.E2EBase.Hands) {

    /** On the empty plan: the three searches, then „Cancel“ – the plan is as before. */
    fun townsAndRestaurantOnTop() {
        val before = h.waypointCount()
        val net = LocalAnswers()
        val real = Http.driver
        Http.driver = net
        try {
            open(net)
            townWithTheServiceDown(net, "Meran", 46.6713536, 11.1646348)
            townWithTheServiceDown(net, "Bozen", 46.4984781, 11.3547399)
            net.photonUp = true
            restaurant("Restaurant Olive Hilden", "Restaurant Olive", 51.1655, 6.9395)
            h.clickText(Txt.s(Res.string.common_cancel))
            h.waitUntil("the search closed") { !h.read { it.searchOpen } }
        } finally {
            Http.driver = real
        }
        assertEquals("the plan is untouched by the search", before, h.waypointCount())
        assertEquals("requests to a service without a local answer", emptyList<String>(), net.unknown.toList())
        assertEquals("the stand-in is asked only on the tap, once per town", listOf("Meran", "Bozen"), net.standInAsked.toList())
        Log.i("ONPATH_STEP", "townsAndRestaurantOnTop ok")
    }

    /** The search page; on a fresh install its note first: nothing goes online before OK. */
    private fun open(net: LocalAnswers) {
        val ask = Txt.s(Res.string.plan_hint_first_point_question)
        val field = h.findFresh(By.desc(ask), 10_000)
        assertNotNull("the search field „$ask“ – ${h.seenDescriptions()}", field)
        field!!.click()
        h.waitUntil("the search page", onTimeout = { h.state() }) { h.read { it.searchOpen } }
        if (!h.read { it.search.ui.onlineNote }) return
        assertNotNull("the note about the online search", h.findFresh(By.text(Txt.s(Res.string.search_online_note)), 5_000))
        type("Meran")
        h.shot("search-0-note")
        assertEquals("requests before OK", 0, net.asked.get())
        h.clickText(Txt.s(Res.string.common_ok))
        h.waitUntil("the note is gone") { !h.read { it.search.ui.onlineNote } }
    }

    private fun townWithTheServiceDown(net: LocalAnswers, name: String, lat: Double, lon: Double) {
        type(name)
        onTop("„$name“ on top while the service is down", name, lat, lon, TOWN_M) { it.place.sub in SearchKinds.SETTLEMENTS }
        h.shot("search-$name-1-down")
        // the row stands fixed under the list: seen without scrolling, also with a loaded map's long list
        assertNotNull("„search online again“ without scrolling", h.findFresh(By.text(Txt.s(Res.string.search_online_again)), 5_000))
        // the line is the list's last entry: the end of the list can be reached, the row stays
        scrollTo(Txt.s(Res.string.search_online_down), down = true)
        assertNotNull("the row stays while scrolling", h.findFresh(By.text(Txt.s(Res.string.search_online_again)), 2_000))
        h.shot("search-$name-1b-row")
        h.clickText(Txt.s(Res.string.search_online_again))
        h.waitUntil("the stand-in's answer for „$name“", 20_000, onTimeout = { seen() }) {
            // the town of the loaded map stays the one row: the answer adds nothing to see, only the line and the row go
            h.read { vm -> vm.search.ui.onlineState == OnlineState.DONE } && net.standInAsked.lastOrNull() == name
        }
        scrollTo(h.read { it.search.ui.results.first() }.place.title(), down = false)
        onTop("„$name“ on top after the stand-in answered", name, lat, lon, TOWN_M) { it.place.sub in SearchKinds.SETTLEMENTS }
        h.shot("search-$name-2-answered")
    }

    private fun restaurant(query: String, name: String, lat: Double, lon: Double) {
        type(query)
        // also above the map's street „s.Oliver · Schlaneid“, which fits only a part of the words (run 20261224-000138)
        onTop("„$name“ on top for „$query“", name, lat, lon, 50.0) { it.place.kind == "restaurant" }
        h.shot("search-olive")
    }

    /** The text into the page's field, as one input; waits until both searches ended. */
    private fun type(text: String) {
        val field = h.findFresh(By.clazz("android.widget.EditText"), 5_000)
        assertNotNull("the search page's field", field)
        field!!.text = text
        h.waitUntil("the search for „$text“ ended", 30_000, onTimeout = { seen() }) { h.read { vm -> vm.search.ui.let { it.query == text && !it.searching } } }
    }

    /** Short swipes over the hits until [text] stands on the screen ([down]) / until the list no longer moves up. */
    private fun scrollTo(text: String, down: Boolean) {
        val w = h.device.displayWidth; val y = h.device.displayHeight
        val (from, to) = if (down) (y * 0.50).toInt() to (y * 0.26).toInt() else (y * 0.26).toInt() to (y * 0.50).toInt()
        repeat(MAX_SWIPES) {
            if (down && h.findFresh(By.text(text), 300) != null) return
            h.device.swipe(w / 2, from, w / 2, to, 12)
        }
        if (down) assertNotNull("„$text“ under the hits", h.findFresh(By.text(text), 2_000))
    }

    /** The first row is [name] within [withinM] of the place, of the right kind – and the person sees it. */
    private fun onTop(what: String, name: String, lat: Double, lon: Double, withinM: Double, kind: (SearchHit) -> Boolean) {
        val top = h.read { it.search.ui.results.firstOrNull() }
        val ok = top != null && kind(top) && (listOfNotNull(top.place.name) + top.place.alt).any { it.equals(name, ignoreCase = true) } &&
            Geo.distance(top.place.lat, top.place.lon, lat, lon) <= withinM
        if (!ok) h.shot("fail-search")
        assertTrue("$what – ${seen()}", ok)
        assertNotNull("$what: its row „${top!!.place.title()}“ on the screen", h.findFresh(By.text(top.place.title()), 5_000))
    }

    private fun seen(): String = h.read { vm ->
        vm.search.ui.let { u -> "„${u.query}“, online ${u.onlineState}: " + u.results.take(4).joinToString { "${it.place.title()} (${it.place.sub ?: it.place.kind}, ${it.place.lat}, ${it.place.lon})" } }
    }

    /** The two services, answered on the phone: Photon refuses until [photonUp], the stand-in has its recorded answers. */
    private class LocalAnswers : HttpDriver {
        @Volatile var photonUp = false
        /** Every request. */
        val asked = java.util.concurrent.atomic.AtomicInteger()
        /** What the stand-in was asked for, and every request nobody answers here (it fails, it never goes out). */
        val standInAsked = CopyOnWriteArrayList<String>()
        val unknown = CopyOnWriteArrayList<String>()

        override fun request(req: HttpRequest): HttpResponse {
            asked.incrementAndGet()
            val q = Regex("[?&]q=([^&]*)").find(req.url)?.let { URLDecoder.decode(it.groupValues[1], "UTF-8") }.orEmpty()
            return when {
                // OnPath's own search („OnPath Test“ asks it first) is down too: Photon's turn by itself
                com.onpath.app.search.OwnSearch.url()?.let { it in req.url } == true -> throw IOException("test: connection refused")
                "photon.komoot.io" in req.url && !photonUp -> throw IOException("test: connection refused")
                // the normal request finds the restaurant; „places only“ and „parks only“ find nothing
                "photon.komoot.io" in req.url && "&layer=" !in req.url && "&osm_tag=" !in req.url && q == "Restaurant Olive Hilden" -> ok("olive-hilden-rebuilt")
                "photon.komoot.io" in req.url -> HttpResponse(200, emptyMap(), """{"type":"FeatureCollection","features":[]}""".toByteArray())
                "nominatim.openstreetmap.org" in req.url && (q == "Meran" || q == "Bozen") -> { standInAsked += q; ok("${q.lowercase()}-hilden") }
                else -> { unknown += req.url; throw IOException("test: no local answer for ${req.url}") }
            }
        }

        override fun resolve(base: String, loc: String): String? = null

        private fun ok(file: String) = HttpResponse(200, emptyMap(),
            InstrumentationRegistry.getInstrumentation().context.assets.open("search/$file.json").use { it.readBytes() })
    }

    private companion object {
        /** A town's row lies at most this far from its centre (captain 2026-12-23). */
        const val TOWN_M = 2_000.0
        /** Enough for the longest list the search shows. */
        const val MAX_SWIPES = 20
    }
}
