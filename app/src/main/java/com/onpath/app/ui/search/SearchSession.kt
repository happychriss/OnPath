package com.onpath.app.ui.search

import com.onpath.app.data.Geo
import com.onpath.app.debug.Problems
import com.onpath.app.search.AddressDb
import com.onpath.app.search.AreaPlan
import com.onpath.app.search.OfflineIndex
import com.onpath.app.search.PlaceGeocoder
import com.onpath.app.search.SearchAreas
import com.onpath.app.search.AddressIndex
import com.onpath.app.search.AddressQuery
import com.onpath.app.search.AndroidAddressDb
import com.onpath.app.search.AndroidSearchDb
import com.onpath.app.search.PlaceIndex
import com.onpath.app.search.SearchDb
import com.onpath.app.search.OnlineNote
import com.onpath.app.search.OnlineRanking
import com.onpath.app.search.SearchText
import com.onpath.app.search.Place
import com.onpath.app.search.SearchHit
import com.onpath.app.search.SavedPlaces
import com.onpath.app.search.SearchKinds
import com.onpath.app.search.SearchProvider
import com.onpath.app.search.SearchQuery
import com.onpath.app.search.SearchRanking
import com.onpath.app.search.SearchStore
import com.onpath.app.search.SharedPlaceFinder
import com.onpath.app.search.SharedPlaceLookup
import com.onpath.app.search.SharedTown
import com.onpath.app.search.TownList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * State and background work of the search view. Offline search runs on every keystroke (off the main
 * thread, newer queries supersede older ones); the online provider is asked after 350 ms without typing,
 * only for 3+ letters, and fails silently (offline, timeout).
 */
class SearchSession(
    private val scope: CoroutineScope,
    private val dataDir: File,
    private val cacheDir: File,
    store: SearchStore,
    private val online: SearchProvider?,
    /** Opens an offline address file (addresses.sqlite); replaced in tests. */
    private val openAddresses: (File) -> AddressDb = { AndroidAddressDb(it) },
    /**
     * The map areas the index covers (installed cells of the current store generation, or the data folder). Asked on
     * open (and now and then while typing): a changed area is re-indexed in the background, the rest is reused.
     */
    private val areaPlan: () -> AreaPlan = { AreaPlan.of(dataDir) },
    /** Opens the offline index file (SQLite); replaced in tests. */
    private val openIndex: (File) -> SearchDb = { AndroidSearchDb(it) },
    /** The phone's address service – only for a shared place, after offline + online (A-020); replaced in tests. */
    private val geocoder: PlaceGeocoder = PlaceGeocoder.NONE,
    /**
     * The data folder's storage can be read (not for about a minute after a phone restart). Until
     * then the index is not built: the folder looks empty, and a build would drop every area from the index file.
     */
    private val storageReady: () -> Boolean = { true },
    /**
     * The stand-in when [online] does not answer (Nominatim, owner): asked only for a submitted search
     * ([submit]), never while typing.
     */
    private val fallback: SearchProvider? = null,
    /** The world's towns; read once, off the main thread. */
    private val towns: () -> TownList = { TownList.EMPTY },
    /** The phone has a network; without one no row waits for the online answer. */
    private val networkUp: () -> Boolean = { true },
    /** The clock of the wait for the online answer ([SearchState.PART_WAIT_MS]); replaced in tests. */
    private val wait: suspend (Long) -> Unit = { delay(it) },
    /** Until it is read, neither [online] nor [fallback] is asked, also not for a shared place; null = no note (tests).
     *  It is about the position: an [online] that sends none ([SearchProvider.sendsPosition]) has no note and is asked at once. */
    onlineNote: OnlineNote? = null,
    context: () -> SearchContext,
) : SearchState(AppPorts(store, onlineNote.takeIf { online?.sendsPosition == true }), online != null, context) {
    @Volatile private var addresses: AddressIndex? = null

    // the view model's scope ends with it: the address files close then ([close])
    init { scope.coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { close() } }

    /** Address files (re)opened when they changed; never throws. */
    @Synchronized private fun ensureAddresses(): AddressIndex {
        val sig = AddressIndex.signature(dataDir)
        addresses?.let { if (it.signature == sig) return it }
        addresses?.close()
        return AddressIndex.open(dataDir, openAddresses).also { addresses = it }
    }

    /** The session ends (its scope ends with the app's view model): the address files are closed. */
    @Synchronized fun close() {
        addresses?.close()
        addresses = null
    }

    /** The app's side of [SearchPorts]: the store, and the index the session holds (volatile: read off the main thread). */
    private class AppPorts(private val store: SearchStore, private val note: OnlineNote?) : SearchPorts {
        @Volatile var index: PlaceIndex? = null
        override fun saved(): SavedPlaces = store.saved()
        override fun recent(): List<Place> = store.recent()
        override fun addRecent(p: Place) { store.addRecent(p) }
        override fun clearRecent() { store.clearRecent() }
        override fun indexedPlace(id: String): Place? = index?.place(id)
        override fun onlineNoteRead(): Boolean = note?.read() ?: true
        override fun setOnlineNoteRead() { note?.setRead() }
    }

    private var index: PlaceIndex?
        get() = (ports as AppPorts).index
        set(v) { (ports as AppPorts).index = v }
    private val indexLock = Mutex()
    private var refreshJob: Job? = null
    @Volatile private var lastCheck = 0L
    private val areas: SearchAreas get() = areasFor(cacheDir, openIndex)
    private var offlineJob: Job? = null
    private var onlineJob: Job? = null
    private var partJob: Job? = null

    // the submitted search and the one whose online answer failed (by run generation), under [submitLock]: whichever
    // comes second (the search key, the failure) asks the [fallback]
    private val submitLock = Any()
    private var submittedGen = -1
    private var failedGen = -1
    @Volatile private var lastRun: Search? = null

    /**
     * Called when the view opens: a fresh, empty search (never the old text) with the recent places; (re)builds the
     * index if the data files changed.
     */
    fun onOpen() {
        val ctx = context()
        allFavourites = false
        ui = startLists(ui.copy(query = "", category = null, hasRoute = ctx.route != null, unstarred = emptyList(), onlineNote = onlineNoteOpen), ctx)
        run() // clears the old results and stops a search still on its way
        // the address files opened now (one per map cell, each reads its towns), not on the first letter
        scope.launch(Dispatchers.IO) {
            try { ensureAddresses() } catch (e: Exception) {
                Problems.warn("search", "Offline address files not opened in advance; opened when searching", e)
            }
        }
        scope.launch {
            val idx = ensureIndex(force = true)
            // the word index into memory now (once per process), so the first keystroke answers at once
            withContext(Dispatchers.IO) { idx.warmUp(); towns().find("warm up") }
            if (ui.active) run()
        }
    }

    /**
     * The map areas changed (a cell joined or left): bring the offline index up to date in the background, so the next
     * search (or route name) does not wait for it. Only the changed areas are read.
     */
    fun prepare() {
        scope.launch {
            try { rebuild() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                Problems.warn("search", "Offline search index not updated after a map change; updated when searching", e)
            }
        }
    }

    /** The offline index, built (off the main thread) when needed; for route names (search/RouteNamer). */
    suspend fun offlineIndex(): PlaceIndex = ensureIndex()

    /**
     * The index to answer with now. When there is one it answers at once, and a newer one is built in the background
     * if the map areas changed – no empty moment while a new map store generation is indexed. Only the very first time
     * (no index yet) this waits; the view then shows
     * "Preparing offline search…" ([SearchUi.indexing]).
     */
    private suspend fun ensureIndex(force: Boolean = false): PlaceIndex {
        val cur = (index ?: areas.latest)?.takeIf { !it.broken }
        if (cur != null) { index = cur; refresh(force); return cur }
        return rebuild()
    }

    /** Checks the map areas (at most every few seconds while typing) and rebuilds in the background when they changed. */
    private fun refresh(force: Boolean) {
        val now = System.currentTimeMillis()
        if (refreshJob?.isActive == true || (!force && now - lastCheck < RECHECK_MS)) return
        lastCheck = now
        refreshJob = scope.launch {
            val before = index
            val built = rebuild()
            // the old index found nothing for the text on screen: answer again with the new one (no rows move)
            if (built !== before && ui.active && ui.hits.isEmpty()) run()
        }
    }

    /** Builds the index for the current areas when it changed (only changed areas are read); swaps it in when ready. */
    private suspend fun rebuild(): PlaceIndex = indexLock.withLock {
        val cur = (index ?: areas.latest)?.takeIf { !it.broken }
        if (!withContext(Dispatchers.IO) { storageReady() }) {
            Problems.info("search", "Offline search index not built: storage not ready yet (built when it is)")
            return cur ?: OfflineIndex(emptyList(), "")
        }
        if (cur == null) ui = ui.copy(indexing = true)
        try {
            val plan = withContext(Dispatchers.IO) { areaPlan() }
            if (cur != null && cur.signature == plan.signature) { index = cur; return cur }
            // SearchAreas logs "Search index: +n areas −m areas in N ms"
            val built = withContext(Dispatchers.IO) { areas.build(plan) }
            index = built
            built
        } finally {
            if (cur == null) ui = ui.copy(indexing = false)
        }
    }

    /**
     * A shared place without a coordinate (no search view): by its address, else by its name in the shared town –
     * never a namesake elsewhere ([SharedPlaceLookup]: the rules, unit-tested). Offline first – good matches only (name
     * or street equal / starting with the text, tier ≥ 2) – then the online provider. Never throws.
     */
    suspend fun findShared(name: String?, address: String?, query: String?): SharedPlaceLookup.Result {
        val ctx = context()
        val idx = try { ensureIndex() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            Problems.warn("search", "Place index unavailable; shared place searched online only", e); null
        }
        // not before the note is read: the box "Place not clear" then leads to the search, where it stands
        val held = onlineNoteOpen
        val provider = online.takeUnless { held }
        val finder = object : SharedPlaceFinder {
            override fun offline(text: String): List<Place> = try {
                val q = SearchQuery(text, null, ctx.refLat, ctx.refLon, null, limit = 20) // room for the namesake in the shared town behind nearer ones
                val addr = ensureAddresses().search(AddressQuery.parse(text))
                (idx?.search(q, addr) ?: addr.map { SearchRanking.addressHit(it, q) }).filter { it.tier >= 2 }.map { it.place }
            } catch (e: Exception) {
                Problems.warn("search", "Offline search for a shared place failed", e); emptyList()
            }

            override fun online(text: String): List<Place> = if (provider == null) emptyList() else try {
                val addr = ensureAddresses()
                OnlineRanking.rank(provider.search(text, ctx.refLat, ctx.refLon), ctx.refLat, ctx.refLon,
                    addr.countryNear(ctx.refLat, ctx.refLon), OnlineRanking.queryTowns(text, addr.townsNamed(SearchText.tokens(text))))
            } catch (e: Exception) {
                Problems.info("search", "Online search for a shared place failed (offline or server unreachable)", e); emptyList()
            }

            override fun town(town: String, postcode: String?): SharedTown? {
                val named = try { ensureAddresses().townsNamed(SearchText.tokens(town)) } catch (e: Exception) {
                    Problems.warn("search", "Offline towns unreadable for a shared place", e); emptyList()
                }
                // one town of that name (or all its entries close together); namesakes elsewhere → ask online with the postcode
                val first = named.firstOrNull()
                if (first != null && named.all { Geo.distance(it.lat, it.lon, first.lat, first.lon) < 10_000 }) {
                    return SharedTown(first.lat, first.lon, named.flatMap { listOf(it.name) + it.alt }.distinct())
                }
                val o = online(listOfNotNull(postcode, town).joinToString(" ")).firstOrNull() ?: return null
                return SharedTown(o.lat, o.lon, listOfNotNull(o.town, o.name).distinct())
            }

            override fun geocode(text: String): List<Place> = try { geocoder.find(text) } catch (e: Exception) {
                Problems.info("search", "The phone's address service failed for a shared place", e); emptyList()
            }
        }
        return withContext(Dispatchers.IO) { SharedPlaceLookup(finder, onlineHeld = held).find(name, address, query) }
    }

    override fun run() {
        val s = begin()
        offlineJob?.cancel(); onlineJob?.cancel(); partJob?.cancel()
        if (s == null) return
        offlineJob = scope.launch {
            var net = true
            val (hits, carried) = try {
                val idx = ensureIndex()
                withContext(Dispatchers.IO) {
                    // a newer keystroke cancels this job: the address files not searched yet are skipped
                    val addr = if (s.wantsAddresses) ensureAddresses().search(AddressQuery.parse(s.query)) { !isActive } else emptyList()
                    ensureActive()
                    val hits = localHits(s, idx.search(s.q, addr), towns())
                    val keep = offlineKeep(s)
                    val carried = if (keep.isEmpty()) emptyList() else carried(s, hits, keep, ensureAddresses().townsNamed(SearchText.tokens(s.text)))
                    net = !s.useOnline || hits.none { it.part } || networkUp()
                    hits to carried
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                // an empty offline answer still ends the field's spinner ([SearchUi.searching]); online may still answer
                Problems.warn("search", "Offline search failed; shown without offline results", e)
                emptyList<SearchHit>() to emptyList()
            }
            offlineDone(s, hits, carried, net)
        }
        lastRun = s
        if (!s.useOnline) { onlineOff(); return }
        partJob = scope.launch { wait(PART_WAIT_MS); offlineJob?.join(); releaseHeld(s) }
        onlineJob = scope.launch {
            delay(DEBOUNCE_MS)
            if (!onlineLoading(s)) return@launch
            val asked = System.nanoTime()
            var res = ask(s, online!!, "Online search failed (offline or server unreachable)")
            // failed at once (a refused or broken connection): once more after a moment, by itself – a submitted search asks the stand-in
            if (res == null && System.nanoTime() - asked < QUICK_FAIL_MS * 1_000_000 && !submitted(s) && withContext(Dispatchers.IO) { networkUp() }) {
                delay(RETRY_MS)
                if (current(s) && !submitted(s)) res = ask(s, online, "Online search failed again", again = true)
            }
            if (!current(s)) return@launch
            offlineJob?.join()
            if (res == null) releaseHeld(s)
            if (res == null && fallback != null) {
                val now = synchronized(submitLock) { failedGen = s.gen; submittedGen == s.gen }
                if (now) { onlineDone(s, ask(s, fallback, "Stand-in online search failed too").takeIf { current(s) }); return@launch }
            }
            onlineDone(s, res)
        }
    }

    /** A text put in at once ([SearchState.pasted]): searched and submitted. */
    fun onPaste(q: String) { onQuery(q); submit() }

    private fun submitted(s: Search) = synchronized(submitLock) { submittedGen == s.gen }

    /**
     * The keyboard's search key (owner), the row „Weiter online suchen“ ([SearchUi.onlineDown]) or a pasted text: the list is
     * ranked afresh once ([rankAfresh]), and when the online search did not answer this text (or does not), the
     * stand-in ([fallback], Nominatim) is asked once – never while typing (its policy: one request a second).
     */
    fun submit() {
        val s = lastRun ?: return
        if (!current(s)) return
        rankAfresh(s)
        if (fallback == null || !s.useOnline) return
        val failed = synchronized(submitLock) { submittedGen = s.gen; failedGen == s.gen }
        // still asking (or answered): the online job asks the stand-in if it fails; the stand-in already on its way: once is enough
        if (!failed || ui.onlineState == OnlineState.LOADING) return
        onlineJob = scope.launch {
            if (!onlineLoading(s)) return@launch
            val res = ask(s, fallback, "Stand-in online search failed too")
            if (current(s)) onlineDone(s, res)
        }
    }

    /** One online provider for [s], ranked; null when it failed (logged as [what]). [again]: its main request alone. */
    private suspend fun ask(s: Search, provider: SearchProvider, what: String, again: Boolean = false): OnlineAnswer? = withContext(Dispatchers.IO) {
        // A town named in the query ("via Roma 3 Bolzano") centres the search there; the user's country
        // (from the nearest offline town) ranks first.
        val addr = ensureAddresses()
        val named = addr.townsNamed(SearchText.tokens(s.text))
        val (bLat, bLon) = searchCentre(s, named)
        try {
            val r = if (again) provider.searchAgain(s.text, bLat, bLon) else provider.search(s.text, bLat, bLon)
            onlineAnswer(s, r, bLat, bLon, addr.countryNear(s.ctx.refLat, s.ctx.refLon), named)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            Problems.info("search", what, e); null
        }
    }

    /** Written on the main thread, read on the IO one. */
    @Volatile override var onlineCentre: Pair<Double, Double>? = null

    companion object {
        /** While typing, the map areas are checked for changes at most this often (on open: always). */
        const val RECHECK_MS = 5_000L
        private val areaStores = HashMap<String, SearchAreas>()

        /** One [SearchAreas] per app folder for the whole process (one open index file). */
        @Synchronized fun areasFor(filesDir: File, opener: (File) -> SearchDb = { AndroidSearchDb(it) }): SearchAreas =
            areaStores.getOrPut(filesDir.path) {
                SearchAreas(File(filesDir, "search-areas"), opener = opener)
            }

        /** The [SearchAreas] of this app folder if a search created it already, else null (health line: never creates one). */
        @Synchronized fun peekAreas(filesDir: File): SearchAreas? = areaStores[filesDir.path]
    }
}
