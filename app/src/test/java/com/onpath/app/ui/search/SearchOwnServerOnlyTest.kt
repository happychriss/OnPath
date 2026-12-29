package com.onpath.app.ui.search

import com.onpath.app.net.Http
import com.onpath.app.net.HttpDriver
import com.onpath.app.net.HttpRequest
import com.onpath.app.net.HttpResponse
import com.onpath.app.search.AreaPlan
import com.onpath.app.search.OwnSearch
import com.onpath.app.search.SearchStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Owner 2026-12-27: a search sends nothing to a foreign server – typed, submitted and pasted, with our search answering,
 * finding nothing and down, in Europe and outside it, in any script. The release asks our production address, „OnPath Test“ the test one.
 */
class SearchOwnServerOnlyTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun aSearchAsksOnlyOurOwnServer() {
        val asked = CopyOnWriteArrayList<String>()
        var down = false
        val real = Http.driver
        val main = Executors.newSingleThreadExecutor()
        val scope = CoroutineScope(SupervisorJob() + main.asCoroutineDispatcher())
        val data = tmp.newFolder()
        fun session(applicationId: String, at: Pair<Double, Double>) = SearchSession(scope, data, tmp.newFolder(), SearchStore(object : android.content.ContextWrapper(null) {
            override fun getSharedPreferences(name: String?, mode: Int): android.content.SharedPreferences? = null
        }), OwnSearch.provider(OwnSearch.url(applicationId)), areaPlan = { AreaPlan.of(data) }, openIndex = com.onpath.app.search.JdbcSearchDb.opener,
            context = { SearchContext(at.first, at.second, null) })
        fun SearchSession.run(step: SearchSession.() -> Unit) {
            main.submit { step() }.get()
            val end = System.currentTimeMillis() + 10_000
            while (main.submit<Boolean> { ui.searching }.get()) { if (System.currentTimeMillis() > end) throw AssertionError("the search did not end: ${ui.query}"); Thread.sleep(5) }
        }
        Http.driver = object : HttpDriver {
            override fun request(req: HttpRequest): HttpResponse {
                asked += URI(req.url).host
                if (down) throw IOException("refused")
                return HttpResponse(200, emptyMap(), """{"type":"FeatureCollection","features":[],"coverage":[]}""".toByteArray())
            }
            override fun resolve(base: String, loc: String): String? = null
        }
        try {
            for (app in listOf("com.onpath.app.test", "com.onpath.app")) for (at in if (app.endsWith(".test")) listOf(51.17 to 6.94, 35.68 to 139.76, -22.9 to -43.2) else listOf(51.17 to 6.94)) for (isDown in listOf(false, true)) {
                down = isDown
                val s = session(app, at)
                asked.clear()
                s.run { onQuery("Restaurant Olive Hilden") }
                s.run { submit() }
                s.run { onPaste("東京タワー") }
                assertTrue("our own search is asked", asked.isNotEmpty())
                assertEquals("$app, $at, down $isDown", setOf(if (app.endsWith(".test")) "search-test.free-your-pictures.org" else "search.onpath.earth"), asked.toSet())
                assertEquals("„Quellen“ opens the page of the server that was asked", "https://${asked.first()}/sources", OwnSearch.sourcesUrl(app))
            }
        } finally { Http.driver = real; scope.cancel(); main.shutdown() }
    }
}
