@file:JvmName("WebApiKt") // one facade with WebApi.kt: the page's exports stay top-level names of the module
@file:JvmMultifileClass
package com.onpath.web

import com.onpath.app.data.Format
import com.onpath.app.debug.Problems
import com.onpath.app.search.Place
import com.onpath.app.search.SavedPlaces
import com.onpath.app.poi.Poi
import com.onpath.app.search.SearchHit
import com.onpath.app.search.SearchLines
import com.onpath.app.ui.plan.KeptPlacesHost
import com.onpath.app.ui.plan.KeptPlacesSlice
import com.onpath.app.ui.plan.PlacesStore
import org.teavm.jso.JSExport

/**
 * Kept places in the planner (owner 2026-11-15, „Orte merken“, F-PLAN-14; docs/design/web-planner.md): the app's
 * own rules ([SavedPlaces], shared code) over what the page keeps in this browser (web/app/src/keptplaces.ts).
 *
 * A place travels between page and engine as ONE line – the app's SearchStore line (id, name, kind, sub, lat, lon,
 * ele, address, source, town, village, shared; tab-separated, 6 decimals), mirrored here because SearchStore is
 * Android code. The page stores these lines untouched, so a later phone ⇄ browser sync can carry them as the phone
 * stores them. Lists of places = lines joined with "\n"; home = one line or "".
 */
object WebKept {
    /** The app's SearchStore.MAX_RECENT (owner 2026-11-15: 20). */
    const val MAX_RECENT = SearchLines.MAX_RECENT

    /** The app's SearchLines.encode (shared core – String.format(Locale.ROOT, "%.6f") checked in the Wasm: gpx-engine.mjs). */
    fun encode(p: Place): String = SearchLines.encode(p)

    /** The app's SearchLines.decode: null for a line it cannot read. */
    fun decode(l: String): Place? = SearchLines.decode(l)

    private fun places(lines: String): List<Place> = lines.split('\n').filter { it.isNotBlank() }.mapNotNull { l ->
        decode(l) ?: null.also { Problems.warn("search", "A kept place could not be read – left out") }
    }

    private fun saved(home: String, favourites: String) = SavedPlaces(home = home.takeIf { it.isNotBlank() }?.let(::decode), favourites = places(favourites))

    /** Is [code] a favourite / the home place (the menu's „★ Gemerkt“ / „Zuhause entfernen“)? JSON {favourite, home}. */
    fun state(home: String, favourites: String, code: String): String {
        val p = decode(code) ?: return "{\"favourite\":false,\"home\":false}"
        val s = saved(home, favourites)
        return "{\"favourite\":" + s.isFavourite(p) + ",\"home\":" + s.isHome(p) + "}"
    }

    /**
     * One change ([op]: keep, unkeep, setHome, clearHome) made by the app's own [KeptPlacesSlice] on what is kept now –
     * the target state (setFavourite / setHome): keep / unkeep (every copy of it goes), setHome replaces the old home,
     * clearHome removes it. A row drawn before another tab or the sync made the same change changes nothing (the
     * slice's own rule). JSON {home, favourites}.
     */
    fun apply(home: String, favourites: String, op: String, code: String): String {
        val now = saved(home, favourites)
        val p = decode(code)
        val s = if (p == null && op != "clearHome") now else {
            val store = PageStore(now)
            val slice = KeptPlacesSlice(store, object : KeptPlacesHost {
                // the page hands the place itself (address, kind) – the slice's Poi path is the app's, not asked here
                override fun searchMark(): Place? = p
                override fun isCandidate(poi: Poi) = false
            })
            when (op) {
                "keep" -> p?.let { slice.setFavourite(it, true) }
                "unkeep" -> p?.let { slice.setFavourite(it, false) }
                "setHome" -> p?.let { slice.setHome(it) }
                "clearHome" -> slice.setHome(null)
            }
            store.places
        }
        return "{\"home\":" + (s.home?.let { str(encode(it)) } ?: "null") + ",\"favourites\":" +
            s.favourites.joinToString(",", "[", "]") { str(encode(it)) } + "}"
    }

    /**
     * [PlacesStore] for one call of the app's [KeptPlacesSlice]: what the page keeps now, changed in memory; the page
     * stores the result itself (keptplaces.ts: localStorage, one change after the other) and its store's change event is
     * what backs it up and sends it to the paired phone (sync.ts) – the two notices are the page's, nothing here.
     */
    private class PageStore(var places: SavedPlaces) : PlacesStore {
        override fun saved() = places
        override fun update(change: (SavedPlaces) -> SavedPlaces): SavedPlaces = change(places).also { places = it }
        override fun backupChanged() {} // expected: the page's store event (keptplaces.ts emit)
        override fun syncChanged() {} // expected: the page's store event → the next sync round (sync.ts keptPlaces)
    }

    /** A favourite row's ★ tapped on the page ([on] = kept again) – the app's SearchState.favouriteTapped. */
    fun starTapped(code: String, on: Boolean) { decode(code)?.let { WebSearch.favouriteTapped(it, on) } }

    /**
     * The app's SearchLines.addRecent on the page's lines: [code] first, the same place not twice, at most 20. [text] = what
     * was typed when it was picked; with the place's other names and country it finds the place again – these lines stay in
     * this browser (SearchLines.encodeRecent), a kept place's line never has them.
     */
    fun addRecent(recent: String, code: String, text: String = ""): String {
        val p = WebSearch.shownPlace(code) ?: decode(code) ?: return recent
        return SearchLines.addRecent(places(recent), p.copy(searched = text.trim().ifEmpty { null })).joinToString("\n") { SearchLines.encodeRecent(it) }
    }

    /** The page's kept places for the next search ([WebSearch.keep]). */
    fun forSearch(home: String, favourites: String, recent: String) = WebSearch.keep(saved(home, favourites), places(recent))

    /**
     * The empty search (the app's SearchState.startLists + SearchScreen.recentSection): Zuhause, the favourites (five
     * unless [all] – „Alle Favoriten ›“), „Zuletzt gesucht“ without the places shown above. Each row: the place's
     * search-row fields (WebSearch's hit), its [code] and the grey part of the one-line row (SearchScreen.compactLine:
     * kind · height · distance; Zuhause: the place's name · distance), distance from ([lat], [lon]).
     */
    fun start(home: String, favourites: String, recent: String, all: Boolean, lat: Double, lon: Double, fresh: Boolean = true): String {
        // the lists as the app's SearchState.startLists makes them (SavedPlaces.start, each row with its distance); a
        // favourite tapped off stays among them with an empty star until the search opens again ([fresh])
        val u = WebSearch.startLists(saved(home, favourites), places(recent), all, lat, lon, fresh)
        fun row(h: SearchHit, withTitle: Boolean = false): String {
            val p = h.place
            val line = buildList {
                add(if (withTitle) p.title() else p.kindInfo.label)
                if (!withTitle) p.ele?.let { add(Format.meters(it.toDouble())) }
                add(Format.distance(h.distanceM))
            }.joinToString(" · ")
            return WebSearch.hitJson(p, line).dropLast(1) + ",\"shared\":" + p.shared + "}"
        }
        return "{\"home\":" + (u.home?.let { row(it, true) } ?: "null") +
            ",\"favourites\":" + u.favourites.joinToString(",", "[", "]") { row(it).dropLast(1) + ",\"starred\":" + u.starred(it.place) + "}" } +
            ",\"more\":" + u.moreFavourites + ",\"recent\":" + u.recent.joinToString(",", "[", "]") { row(it) } + "}"
    }

    private fun str(v: String): String = buildString {
        append('"')
        for (c in v) when (c) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\t' -> append("\\t")
            else -> if (c < ' ') append(' ') else append(c)
        }
        append('"')
    }
}

// ---- exports for the page (TeaVM; the module's names, see WebApi.kt) ----
// kept places (WebKept.kt – the app's search/SavedPlaces, owner 2026-11-15 „Orte merken“) and „Zuletzt gesucht“
@JSExport fun keptState(home: String, favourites: String, code: String): String = WebKept.state(home, favourites, code)
/** A named route point's kept-place line (its „Merken“ in the point menu, owner 2026-11-26 – the app's Place.ofRoutePoint). */
@JSExport fun routePointCode(name: String, lat: Double, lon: Double): String =
    WebKept.encode(com.onpath.app.search.Place.ofRoutePoint(name, lat, lon))
@JSExport fun keptApply(home: String, favourites: String, op: String, code: String): String = WebKept.apply(home, favourites, op, code)
@JSExport fun keptStart(home: String, favourites: String, recent: String, all: Boolean, lat: Double, lon: Double, fresh: Boolean): String =
    WebKept.start(home, favourites, recent, all, lat, lon, fresh)
@JSExport fun keptStarTapped(code: String, on: Boolean): String { WebKept.starTapped(code, on); return "" }
@JSExport fun recentAdd(recent: String, code: String, text: String): String = WebKept.addRecent(recent, code, text)
@JSExport fun keptForSearch(home: String, favourites: String, recent: String): String { WebKept.forSearch(home, favourites, recent); return "" }
