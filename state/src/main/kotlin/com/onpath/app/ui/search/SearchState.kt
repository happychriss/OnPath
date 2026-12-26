package com.onpath.app.ui.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.search.AddressFile
import com.onpath.app.search.OnlineRanking
import com.onpath.app.search.Place
import com.onpath.app.search.SavedPlaces
import com.onpath.app.search.SearchHit
import com.onpath.app.search.SearchKinds
import com.onpath.app.search.SearchMerge
import com.onpath.app.search.SearchQuery
import com.onpath.app.search.SearchRanking
import com.onpath.app.search.SearchText
import com.onpath.app.search.TownList

/** Where the user is and what is planned – read when a search runs. */
data class SearchContext(val refLat: Double, val refLon: Double, val route: List<GeoPoint>?)

enum class OnlineState { IDLE, LOADING, DONE, FAILED }

/**
 * The one end line when a finished search found nothing ([SearchUi.nothingFound]; owner „wenn nichts gefunden,
 * weder in den karten noch online als meldung“) – the same on app and planner.
 */
enum class NothingFound {
    /** Only a category, no text: nothing of that kind in the map (search_nothing_of_kind). */
    OF_KIND,
    /** Map and online both answered, both empty: „Nichts gefunden – weder in der Karte noch online.“ (search_nothing_anywhere). */
    ANYWHERE,
    /**
     * The map had nothing and online did not answer (offline, failed, 6 s timeout) or did not run (under 3 letters, no
     * provider): „In der Karte nichts gefunden.“ (search_nothing_on_map, owner) – no line about online.
     */
    ON_MAP,
}

/** Everything the search view shows (plain data, also used by the screenshot tests). */
data class SearchUi(
    val query: String = "",
    val category: SearchKinds.Category? = null,
    val hits: List<SearchHit> = emptyList(),
    val online: List<SearchHit> = emptyList(),
    val onlineState: OnlineState = OnlineState.IDLE,
    /** No offline index yet and the first one is being built ("Preparing offline search…"); never during a rebuild. */
    val indexing: Boolean = false,
    /** „Zuletzt gesucht“ without the places shown above it ([SavedPlaces.start]). */
    val recent: List<SearchHit> = emptyList(),
    /** „⌂ Zuhause“ on top of the empty search (owner); null = none set (the row is absent). */
    val home: SearchHit? = null,
    /** „★ Favoriten“: at most [SavedPlaces.SHOWN_FAVOURITES] until „Alle Favoriten ›“ ([moreFavourites] > 0). */
    val favourites: List<SearchHit> = emptyList(),
    val moreFavourites: Int = 0,
    /**
     * Favourites whose ★ was tapped off in this open search (owner): their rows stay, the star empty, until
     * the search is left; a second tap keeps them again ([SearchState.favouriteTapped]).
     */
    val unstarred: List<Place> = emptyList(),
    val hasRoute: Boolean = false,
    /**
     * The list on screen, kept by [SearchState]: ranked once per text ([shownFor]); later answers for the same text
     * (online, a re-indexed map) only add rows below ([SearchRanking.keepShown]). Null: ranked from [hits] + [online].
     */
    val shown: List<SearchHit>? = null,
    /** The text (normalised) and category [shown] was ranked for. */
    val shownFor: String? = null,
    /** The [key] whose offline answer is there ([SearchState.offlineDone]); another key = the offline search still runs. */
    val offlineFor: String? = null,
    /** Map rows that fit only a part of the text ([SearchHit.part]), kept back while the online search has not answered. */
    val held: List<SearchHit> = emptyList(),
    /** The box above the list, before the first online search: what it sends (search_online_note) with OK ([SearchState.onlineNoteOk]). */
    val onlineNote: Boolean = false,
) {
    val active: Boolean get() = query.isNotBlank() || category != null

    /** What one ranked list is for: the normalised text and the category (a space or case change is the same text). */
    val key: String get() = SearchText.normalize(query) + "|" + (category?.name ?: "")

    /**
     * The spinner in place of the 🔍 (owner: „einfach nur den kreisel, für beide suchen“): from the first
     * letter until the offline search for this text has answered AND the online one (3+ letters, a provider) has ended –
     * answered, failed or timed out. „Nothing found“ shows only when this is false. The planner shows the same.
     */
    val searching: Boolean get() = active && (offlineFor != key || onlineState == OnlineState.LOADING)

    /** Offline and online results as ONE list, best first. */
    val results: List<SearchHit> get() = shown ?: SearchRanking.mix(hits, online)

    /**
     * The end line under an empty list – null while [searching], while the first index is built, with rows, or with
     * nothing typed. Rows from the map with online down show no line at all (the rows say it).
     */
    val nothingFound: NothingFound? get() = when {
        !active || searching || indexing || results.isNotEmpty() -> null
        query.isBlank() -> NothingFound.OF_KIND
        onlineState == OnlineState.DONE -> NothingFound.ANYWHERE
        else -> NothingFound.ON_MAP
    }

    /**
     * The online search did not answer this text (an error or its 6 s timeout) – the grey line „Die Online-Suche antwortet
     * gerade nicht – gezeigt werden Städte und Orte aus deinen Karten.“ (search_online_down) under the list, with rows or without
     * (captain: Photon was down and the list silently held only the map's rows). The planner shows the same.
     */
    val onlineDown: Boolean get() = active && !searching && !indexing && onlineState == OnlineState.FAILED

    /** „Weiter online suchen“ stands above the rows: the online search is down and no row fits every typed word. */
    val askOnlineFirst: Boolean get() = onlineDown && results.all { it.part }

    /** The row's ★ is filled: [p] was not tapped off in this open search. */
    fun starred(p: Place): Boolean = unstarred.none { SavedPlaces.same(it, p) }
}

/** What [SearchState] asks of the app (the kept places and recent picks, the offline index): the app implements it, the planner too. */
interface SearchPorts {
    /** Zuhause and the favourites (never throws; an unreadable file reads as none). */
    fun saved(): SavedPlaces
    /** „Zuletzt gesucht“, newest first. */
    fun recent(): List<Place>
    /** A place picked: it goes to the top of „Zuletzt gesucht“. */
    fun addRecent(p: Place)
    fun clearRecent()
    /** The offline index's copy of the place with this id (full details), or null (no index yet / not in it). */
    fun indexedPlace(id: String): Place?
    /** The user has read what the online search sends; until then nothing goes online (the planner has no such note). */
    fun onlineNoteRead(): Boolean = true
    fun setOnlineNoteRead() {}
}

/** One search run, as plain data: what [SearchState.begin] decided, handed to the stages after it (it may cross a message border). */
class Search(
    /** The run's number; a newer run makes the answers of this one stale. */
    val gen: Int,
    /** What the ranked list is for ([SearchState.keyOf]). */
    val key: String,
    val query: String,
    val q: SearchQuery,
    /** The trimmed text. */
    val text: String,
    /** The online provider is asked for this one (there is one, its note is read, and 3+ letters). */
    val useOnline: Boolean,
    val kinds: Set<String>?,
    /** Online rows on screen (an earlier text), to carry over when they still match. */
    val before: List<Place>,
    val ctx: SearchContext,
) {
    /** The address files are searched (a street / address may be meant). */
    val wantsAddresses: Boolean get() = kinds == null || "street" in kinds || "address" in kinds
}

/** The online provider's answer, ranked: [places] around ([lat], [lon]) with the [towns] named in the query. */
class OnlineAnswer(val places: List<Place>, val towns: Set<String>, val lat: Double, val lon: Double)

/**
 * State and decisions of the search view: what is on screen ([ui]), the empty search's lists, and a run as stages –
 * [begin] (plain data), the offline answer ([offlineKeep], [carried], [offlineDone]), the online answer
 * ([onlineLoading], [searchCentre], [onlineAnswer], [onlineDone]). The work between the stages (the index, the address
 * files, the provider, threads, the 350 ms wait, cancelling) is the driver's: [SearchSession] in the app (coroutines),
 * the planner's worker. Android-free and without coroutines. Index, saved places and recent ones come through
 * [SearchPorts]. The web-ready cut of `SearchSession` (docs/design/web-ready-status.md).
 */
abstract class SearchState(
    protected val ports: SearchPorts,
    /** An online provider exists (online rows are asked for with 3+ letters). */
    private val hasOnline: Boolean,
    protected val context: () -> SearchContext,
) {
    companion object {
        /** How long the online provider waits after the last keystroke before it is asked (ms). */
        const val DEBOUNCE_MS = 350L
        /** How long after the keystroke a map row that fits only a part of the text waits for the online answer at most (ms). */
        const val PART_WAIT_MS = 2_000L
        /** The online search failed at once ([QUICK_FAIL_MS] at most): its main request goes out once more after this (ms). */
        const val RETRY_MS = 1_000L
        const val QUICK_FAIL_MS = 2_000L

        /**
         * The change from [before] to [after] put several words in at once: pasted (or dictated), not typed – such a text is
         * a submitted search. A keyboard's word completion puts in one word at a time.
         */
        fun pasted(before: String, after: String): Boolean {
            val head = before.commonPrefixWith(after)
            val tail = before.drop(head.length).commonSuffixWith(after.drop(head.length))
            return after.substring(head.length, after.length - tail.length).trim().contains(Regex("\\s"))
        }
    }

    var ui by mutableStateOf(SearchUi())
        protected set

    /** The number of the latest run; an answer for an older one is dropped. */
    protected var generation = 0

    /** The run whose list is ranked afresh once, when its online answer comes ([rankAfresh]). */
    private var freshGen = -1

    protected var allFavourites = false

    /** Where the last online search was centred (scores online rows kept for the next text); written / read on different threads in the app. */
    protected open var onlineCentre: Pair<Double, Double>? = null

    /** Starts the work for the current text (the driver's `run`): [begin], then the stages. */
    protected abstract fun run()

    fun onQuery(q: String) { ui = ui.copy(query = q); run() }

    fun onCategory(c: SearchKinds.Category?) { ui = ui.copy(category = if (ui.category == c) null else c); run() }

    fun clear() { ui = ui.copy(query = "", hits = emptyList(), online = emptyList(), onlineState = OnlineState.IDLE, offlineFor = null); run() }

    /** [p] goes to the top of „Zuletzt gesucht“; [text] = what was typed when it was picked, it finds the place again. */
    fun remember(p: Place, text: String = "") { ports.addRecent(p.copy(searched = text.trim().ifEmpty { null })) }

    fun clearRecent() { ports.clearRecent(); ui = ui.copy(recent = emptyList()) }

    /** An online search exists, but the user has not yet read what it sends: only the phone is searched. */
    protected val onlineNoteOpen: Boolean get() = hasOnline && !ports.onlineNoteRead()

    /** OK on the note: it never comes back, and a text typed meanwhile is searched online too (rows on screen stay). */
    fun onlineNoteOk() {
        ports.setOnlineNoteRead()
        ui = ui.copy(onlineNote = false)
        if (ui.active) run()
    }

    /** „Alle Favoriten ›“: every favourite place, until the search is opened again. */
    fun showAllFavourites() { allFavourites = true; ui = startLists(ui, context()) }

    /**
     * A favourite row's ★ tapped (owner): [on] = kept again, false = no longer. Only the star changes – the row
     * stays where it is until the search is left. The kept places themselves are changed by the caller (the app's
     * `KeptPlacesSlice.setFavourite`, which also tombstones the item in the sync ledger).
     */
    fun favouriteTapped(p: Place, on: Boolean) {
        val rest = ui.unstarred.filterNot { SavedPlaces.same(it, p) }
        ui = ui.copy(unstarred = if (on) rest else rest + p)
    }

    /**
     * Zuhause, the favourites and „Zuletzt gesucht“ of the empty search ([SavedPlaces.start]). Rows tapped off
     * ([SearchUi.unstarred]) keep their place among the rows shown before; the driver clears them when the search opens.
     */
    protected fun startLists(u: SearchUi, ctx: SearchContext): SearchUi {
        val saved = ports.saved()
        val s = saved.start(ports.recent(), allFavourites)
        fun hit(p: Place) = SearchHit(p, 0.0, 0, Geo.distance(ctx.refLat, ctx.refLon, p.lat, p.lon), false)
        val off = u.unstarred
        if (off.isEmpty()) return u.copy(home = s.home?.let(::hit), favourites = s.favourites.map(::hit),
            moreFavourites = s.moreFavourites, recent = s.recent.map(::hit))
        val before = u.favourites.map { it.place }.filter { p -> saved.isFavourite(p) || !u.starred(p) }
        val favs = before + s.favourites.filter { f -> before.none { SavedPlaces.same(it, f) } }
        return u.copy(home = s.home?.let(::hit), favourites = favs.map(::hit),
            moreFavourites = (saved.favourites.size - favs.count(u::starred)).coerceAtLeast(0),
            recent = s.recent.filter(u::starred).map(::hit))
    }

    /**
     * A result or recent entry picked: the offline copy (full details) when the index has it. A shown result is that
     * copy already; a recent one is one indexed lookup.
     */
    fun resolve(p: Place): Place = ui.hits.firstOrNull { it.place.id == p.id }?.place ?: ports.indexedPlace(p.id) ?: p

    /** What one ranked list is for ([SearchUi.key]). */
    protected fun keyOf(u: SearchUi) = u.key

    /** [next] as the list on screen: for the text already shown, rows on screen stay and new ones go below. */
    protected fun shownList(cur: SearchUi, key: String, next: List<SearchHit>, query: String? = null): List<SearchHit> {
        val shown = cur.shown
        return SearchRanking.goalsFirst(if (shown != null && cur.shownFor == key) SearchRanking.keepShown(shown, next) else next, query)
    }

    // ---------------- a run, as stages ----------------

    /**
     * The synchronous head of a run: a new generation; the list on screen stays until the answer for the new text is there
     * (old rows are not re-ranked meanwhile). Null = nothing to search (an empty search: the old results are cleared,
     * the driver stops the work still on its way); else the run as plain data.
     */
    fun begin(): Search? {
        val gen = ++generation
        val u = ui
        val ctx = context()
        if (!u.active) {
            ui = u.copy(hits = emptyList(), online = emptyList(), onlineState = OnlineState.IDLE, hasRoute = ctx.route != null,
                shown = null, shownFor = null, offlineFor = null, held = emptyList())
            return null
        }
        val text = u.query.trim()
        val useOnline = hasOnline && text.length >= 3 && ports.onlineNoteRead()
        // the online search counts from the keystroke on (its 350 ms wait too): the spinner never drops between the two
        // answers, and the online state of the text before never ends this one's ([SearchUi.searching])
        ui = u.copy(onlineState = if (useOnline) OnlineState.LOADING else OnlineState.IDLE, held = emptyList())
        return Search(gen, keyOf(u), u.query, SearchQuery(u.query, u.category, ctx.refLat, ctx.refLon, ctx.route), text,
            useOnline, u.category?.kinds,
            // online rows on screen (an earlier text) that still match this one stay in its list: typing on never loses them
            u.online.map { it.place }, ctx)
    }

    /** No online search for this run: the online state is idle (the driver calls it right after starting the offline work). */
    fun onlineOff() { ui = ui.copy(onlineState = OnlineState.IDLE) }

    /** The run is still the latest one. */
    fun current(s: Search): Boolean = s.gen == generation

    /** Offline stage: the online rows of the text before that still match this one (empty when no online search runs). */
    fun offlineKeep(s: Search): List<Place> =
        if (!s.useOnline) emptyList() else SearchRanking.stillMatching(s.before, s.text).filter { s.kinds == null || it.kind in s.kinds }

    /** Offline stage: [keep] as online hits, scored like the others ([towns]: the offline towns named in the text). */
    fun carried(s: Search, hits: List<SearchHit>, keep: List<Place>, towns: List<AddressFile.Town>): List<SearchHit> {
        val queryTowns = OnlineRanking.queryTowns(s.text, towns)
        val (cLat, cLon) = onlineCentre ?: (s.ctx.refLat to s.ctx.refLon)
        return SearchRanking.onlineHits(SearchMerge.onlineExtras(hits.map { it.place }, keep), s.q, queryTowns, cLat, cLon)
    }

    /**
     * Offline stage: everything the device knows for the text – the index's [hits], each bus stop once, the world's towns
     * named like it ([TownList]), and the places picked before and the favourites ([SearchRanking.withKept]).
     */
    fun localHits(s: Search, hits: List<SearchHit>, towns: TownList): List<SearchHit> {
        val once = SearchRanking.stopsOnce(hits)
        val all = if (s.kinds != null && "place" !in s.kinds) once
            else SearchRanking.withTowns(once, TownList.hits(towns.find(s.text), s.q), s.q.limit)
        val saved = ports.saved()
        return SearchRanking.withKept(all, ports.recent() + listOfNotNull(saved.home) + saved.favourites, s.q)
    }

    /**
     * The search was submitted (the search key, „Weiter online suchen“, a pasted text): its list is ranked afresh ONCE, by
     * [SearchRanking.ORDER] alone – now when the online answer is there already, else when it comes. Typing never does this
     * ([SearchRanking.keepShown]).
     */
    fun rankAfresh(s: Search) {
        if (s.gen != generation) return
        val cur = ui
        if (cur.onlineState != OnlineState.DONE) { freshGen = s.gen; return }
        if (cur.shownFor == s.key) ui = cur.copy(shown = SearchRanking.goalsFirst(SearchRanking.mix(cur.hits, cur.online), s.text), held = emptyList())
    }

    /**
     * The offline answer is there. False = a newer run came meanwhile (dropped). Rows that fit only a part of the text
     * ([SearchHit.part]) are kept back while the online search runs ([online] false = no network, nothing to wait for), so
     * the full match that comes online stands above them without any row moving („Restaurant Olive Hilden“ below a street
     * „s.Oliver“ near Meran; captain 2026-12-24). The driver calls [releaseHeld] after [PART_WAIT_MS].
     */
    fun offlineDone(s: Search, hits: List<SearchHit>, carried: List<SearchHit>, online: Boolean = true): Boolean {
        if (s.gen != generation) return false
        val cur = ui
        val onScreen = if (cur.shownFor == s.key) cur.shown.orEmpty().map { it.place.id }.toSet() else emptySet()
        val held = if (s.useOnline && online && cur.onlineState == OnlineState.LOADING) hits.filter { it.part && it.place.id !in onScreen } else emptyList()
        ui = cur.copy(hits = hits, online = carried, hasRoute = s.ctx.route != null, held = held,
            shown = shownList(cur, s.key, SearchRanking.mix(hits - held.toSet(), carried), s.text), shownFor = s.key, offlineFor = s.key)
        return true
    }

    /** The rows kept back ([SearchUi.held]) go below the list: the online search failed or takes too long. */
    fun releaseHeld(s: Search) {
        if (s.gen != generation || ui.held.isEmpty()) return
        ui = ui.copy(shown = ui.results + ui.held, held = emptyList())
    }

    /** The online wait is over: shows "loading". False = a newer run came meanwhile (stop). */
    fun onlineLoading(s: Search): Boolean {
        if (s.gen != generation) return false
        ui = ui.copy(onlineState = OnlineState.LOADING)
        return true
    }

    /**
     * Online stage: where to search – a town named in the query ("via Roma 3 Bolzano") centres the search there, else the
     * user's position; [named] = the offline towns named in the text.
     */
    fun searchCentre(s: Search, named: List<AddressFile.Town>): Pair<Double, Double> {
        val centre = named.minByOrNull { Geo.distance(s.ctx.refLat, s.ctx.refLon, it.lat, it.lon) }
        return if (centre != null) centre.lat to centre.lon else s.ctx.refLat to s.ctx.refLon
    }

    /** Online stage: the provider's [results] ranked (the user's country [userCc] first), the best 10. */
    fun onlineAnswer(s: Search, results: List<Place>, lat: Double, lon: Double, userCc: String?, named: List<AddressFile.Town>): OnlineAnswer {
        val towns = OnlineRanking.queryTowns(s.text, named)
        val ranked = OnlineRanking.rank(results, lat, lon, userCc, towns, s.text)
        // of a long answer the full matches stay; OnPath's own search is short and keeps its order
        val best = if (ranked.all { it.exact != null }) ranked else ranked.sortedBy { !SearchRanking.fullMatch(it, s.text) }
        return OnlineAnswer(best.take(10), towns, lat, lon)
    }

    /** The online answer (null = none: offline or the server unreachable) is there; the driver checked [current] and waited for the offline part. */
    fun onlineDone(s: Search, answer: OnlineAnswer?) {
        if (s.gen != generation) return
        val fresh = freshGen == s.gen
        freshGen = -1
        // no answer: the rows on screen stay (also online ones kept from the text before)
        if (answer == null) { releaseHeld(s); ui = ui.copy(onlineState = OnlineState.FAILED); return }
        onlineCentre = answer.lat to answer.lon
        val cur = ui
        val before = if (cur.shownFor == s.key) cur.hits else emptyList()
        // a town of the list that OpenStreetMap answered too is one row: OpenStreetMap's, with the list's other names
        val answered = answer.places.map { SearchMerge.withListNames(it, before.map { h -> h.place }) }
        val offline = before.filterNot { h -> SearchMerge.fromTownList(h.place) && answered.any { SearchMerge.sameTown(h.place, it) } }
        val extras = SearchMerge.onlineExtras(offline.map { it.place } + cur.online.map { it.place }, answered)
            .filter { s.kinds == null || it.kind in s.kinds }
        // scored like the offline hits, so both rank in one list
        val all = cur.online + SearchRanking.onlineHits(extras, s.q, answer.towns, answer.lat, answer.lon).map { h ->
            h.copy(people = before.firstOrNull { SearchMerge.fromTownList(it.place) && SearchMerge.sameTown(it.place, h.place) }?.people ?: 0)
        }
        ui = cur.copy(hits = if (cur.shownFor == s.key) offline else cur.hits, online = all, onlineState = OnlineState.DONE,
            shown = if (fresh) SearchRanking.goalsFirst(SearchRanking.mix(offline, all), s.text)
                else shownList(cur, s.key, SearchRanking.mix(offline - cur.held.toSet(), all), s.text) + cur.held, shownFor = s.key, held = emptyList())
    }
}
