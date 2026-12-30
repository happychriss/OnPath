package com.onpath.app.e2e.suite

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import com.onpath.app.data.Geo
import com.onpath.app.net.Http
import com.onpath.app.net.HttpDriver
import com.onpath.app.net.HttpRequest
import com.onpath.app.net.HttpResponse
import com.onpath.app.search.OwnSearch
import com.onpath.app.search.SearchHit
import com.onpath.app.search.SearchKinds
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_cancel
import com.onpath.strings.plan_hint_first_point_question
import com.onpath.strings.search_online_down
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The place search as on the evening it failed (Chriss): the online search refuses the connection. „Meran“ and „Bozen“ must
 * stand on top at once (the town list in the app), with the line that it does not answer under the hits.
 * „Laurinstraße 5“ is found in the loaded map's own addresses (addresses.sqlite, tools/extract_addresses.py).
 * Then it is back: „Restaurant Olive Hilden“ typed in Meran finds the restaurant.
 *
 * No request leaves the phone: [LocalAnswers] takes the place of [Http.driver] for the step. Olive's answer is REBUILT in our
 * search's format (see the file's `_note`). Real taps and the real search page; the view model is only read, to wait and check.
 */
class SearchPlacesSteps(private val h: com.onpath.app.e2e.E2EBase.Hands) {

    /** On the empty plan: the four searches, then „Cancel“ – the plan is as before. */
    fun townsAndRestaurantOnTop() {
        val before = h.waypointCount()
        val net = LocalAnswers()
        val real = Http.driver
        Http.driver = net
        try {
            open()
            townWithTheServiceDown("Meran", 46.6713536, 11.1646348)
            townWithTheServiceDown("Bozen", 46.4984781, 11.3547399)
            addressWithTheServiceDown("Laurinstraße 5", 46.67513, 11.14856)
            net.up = true
            restaurant("Restaurant Olive Hilden", "Restaurant Olive", 51.1655, 6.9395)
            h.clickText(Txt.s(Res.string.common_cancel))
            h.waitUntil("the search closed") { !h.read { it.searchOpen } }
        } finally {
            Http.driver = real
        }
        assertEquals("the plan is untouched by the search", before, h.waypointCount())
        assertEquals("requests to a foreign server", emptyList<String>(), net.unknown.toList())
        Log.i("ONPATH_STEP", "townsAndRestaurantOnTop ok")
    }

    private fun open() {
        val ask = Txt.s(Res.string.plan_hint_first_point_question)
        val field = h.findFresh(By.desc(ask), 10_000)
        assertNotNull("the search field „$ask“ – ${h.seenDescriptions()}", field)
        field!!.click()
        h.waitUntil("the search page", onTimeout = { h.state() }) { h.read { it.searchOpen } }
    }

    private fun townWithTheServiceDown(name: String, lat: Double, lon: Double) {
        type(name)
        onTop("„$name“ on top while the service is down", name, lat, lon, TOWN_M) { it.place.sub in SearchKinds.SETTLEMENTS }
        h.shot("search-$name-1-down")
        scrollTo(Txt.s(Res.string.search_online_down))
    }

    private fun addressWithTheServiceDown(address: String, lat: Double, lon: Double) {
        type(address)
        onTop("„$address“ on top while the service is down", address, lat, lon, HOUSE_M) { it.place.kind == "address" }
        val p = h.read { it.search.ui.results.first().place }
        Log.i("ONPATH_STEP", "address row: ${p.name} | second ${p.second} | line ${p.address}") // tells which file format it came from
        h.shot("search-address-down")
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

    /** Short swipes over the hits until [text] stands on the screen. */
    private fun scrollTo(text: String) {
        val w = h.device.displayWidth; val y = h.device.displayHeight
        repeat(MAX_SWIPES) {
            if (h.findFresh(By.text(text), 300) != null) return
            h.device.swipe(w / 2, (y * 0.50).toInt(), w / 2, (y * 0.26).toInt(), 12)
        }
        assertNotNull("„$text“ under the hits", h.findFresh(By.text(text), 2_000))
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

    /** OnPath's own search, answered on the phone: it refuses until [up]. */
    private class LocalAnswers : HttpDriver {
        @Volatile var up = false
        /** Every request to another server (it fails, it never goes out). */
        val unknown = CopyOnWriteArrayList<String>()

        override fun request(req: HttpRequest): HttpResponse {
            val q = Regex("[?&]q=([^&]*)").find(req.url)?.let { URLDecoder.decode(it.groupValues[1], "UTF-8") }.orEmpty()
            if (!req.url.startsWith(OwnSearch.url())) { unknown += req.url; throw IOException("test: no local answer for ${req.url}") }
            return when {
                !up -> throw IOException("test: connection refused")
                q == "Restaurant Olive Hilden" -> ok("olive-hilden-rebuilt")
                else -> HttpResponse(200, emptyMap(), """{"type":"FeatureCollection","features":[]}""".toByteArray())
            }
        }

        override fun resolve(base: String, loc: String): String? = null

        private fun ok(file: String) = HttpResponse(200, emptyMap(),
            InstrumentationRegistry.getInstrumentation().context.assets.open("search/$file.json").use { it.readBytes() })
    }

    private companion object {
        /** A town's row lies at most this far from its centre (captain). */
        const val TOWN_M = 2_000.0
        /** A house of the map moves at most this much when it is mapped anew. */
        const val HOUSE_M = 100.0
        /** Enough for the longest list the search shows. */
        const val MAX_SWIPES = 20
    }
}
