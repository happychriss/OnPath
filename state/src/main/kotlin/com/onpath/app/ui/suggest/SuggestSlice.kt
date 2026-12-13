package com.onpath.app.ui.suggest

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onpath.app.debug.Problems
import com.onpath.app.debug.launchSafe
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.suggest.SuggestAbout
import com.onpath.app.suggest.SuggestAsk
import com.onpath.app.suggest.SuggestCard
import com.onpath.app.suggest.SuggestCards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.yield

/**
 * The wish as the wish sheet edits it: where, the activity (+ T level), the time, the length and the metres up as one
 * value each („etwa 2 h“, „etwa 8 km“, „etwa 400 m“, 0 = „egal“; owner 2026-12-13, set with − / +), the Ziel kinds. Time
 * and length exclude each other: setting one makes the other „egal“. Steps and the span the search uses around the
 * values are the shared rule [SuggestAbout] – the planner's (web/app/src/suggest.ts → WebSuggest) is the same.
 */
data class SuggestWish(
    val at: GeoPoint,
    val activity: Activity,
    val sac: Int,
    /** 0 = „egal“ */
    val hours: Double = 0.0,
    /** 0 = „egal“ */
    val km: Double = 0.0,
    /** 0 = „egal“ */
    val ascent: Double = 0.0,
    val ziel: Set<String> = emptySet(),
) {
    /** A search needs the time or the length (owner: „Länge oder Zeit festlegen“). */
    val valid: Boolean get() = SuggestAbout.valid(hours, km)

    /** One tap on the time's − / +. */
    fun stepHours(dir: Int): SuggestWish { val h = SuggestAbout.stepHours(hours, dir); return copy(hours = h, km = if (h > 0.0) 0.0 else km) }
    /** One tap on the length's − / +. */
    fun stepKm(dir: Int): SuggestWish { val k = SuggestAbout.stepKm(km, dir, activity); return copy(km = k, hours = if (k > 0.0) 0.0 else hours) }
    /** One tap on the ascent's − / +. */
    fun stepAscent(dir: Int): SuggestWish = copy(ascent = SuggestAbout.stepAscent(ascent, dir))
    /** Another activity: a length of the other scale (on foot ↔ on wheels) becomes the usual one. */
    fun withActivity(a: Activity): SuggestWish = copy(activity = a, km = SuggestAbout.kmFor(km, activity, a))

    /** The method's question ([SuggestAsk]): the span around each value ([SuggestAbout]). */
    fun ask(): SuggestAsk = SuggestAsk.about(at.lat, at.lon, activity, sac, hours, km, ascent, ZIEL.filter { it in ziel })

    companion object {
        /** The Ziel chips in their order (the method's names – `Wish.ziel`). */
        val ZIEL = listOf("gipfel", "wasser", "aussicht", "einkehr", "kultur")

        /** The sheet at first: time, length and ascent all „egal“ (owner 2026-12-13). */
        fun of(at: GeoPoint, activity: Activity, sac: Int): SuggestWish = SuggestWish(at, activity, sac)
    }
}

/** What the suggestion panel in the plan sheet shows. */
enum class SuggestPhase {
    /** The method runs (or the cells' suggest files are fetched): „Runden werden gesucht …“ */
    WAIT,
    /** The routing data in reach loads first. */
    LOADING,
    /** The cards (none found: the notes say why). */
    CARDS,
    /** Nothing could be done: „Gerade keine Vorschläge möglich …“ */
    FAILED,
}

/**
 * What the slice needs from the app (Android, the view model). [AppSuggestHost] is the app's; the tests give a fake.
 */
interface SuggestHost {
    /**
     * One run of the method ([com.onpath.app.suggest.app.SuggestRunner.suggest]); a newer call cancels this one.
     * [lapped] hears each of its phases as it ends (key, seconds; any thread) – the wait window's steps.
     */
    suspend fun suggest(ask: SuggestAsk, lapped: (String, Double) -> Unit): SuggestCards
    /** Starts loading these rd5 parts (RoutingDataLoader.ensure); returns the ones still missing. */
    fun ensureRouting(parts: List<String>): List<String>
    /** Of these rd5 parts the ones not on the phone yet. */
    fun missingRouting(parts: List<String>): List<String>
    /** Fetches the suggest files of these zoom-10 cells (off the main thread); true = at least one arrived. */
    suspend fun fetchCells(cells: List<IntArray>): Boolean
    /** The camera shows [points] (following stops first). */
    fun fit(points: List<GeoPoint>)
    /** The loop as a normal plan (TrackToPlan, a round trip) with this activity; [done] true once the plan replaced the old one. */
    fun take(points: List<GeoPoint>, activity: Activity, sac: Int, done: (Boolean) -> Unit)
    /**
     * What makes the plan this plan now – its edits and its profile (activity, T level, …); compared by equals. After a
     * take, Back in the plan goes to the cards only while it is the same as just after the take (owner 2026-12-13).
     * null = not known: no way back.
     */
    fun planMark(): Any? = null
}

/**
 * Round-trip suggestions on the phone (docs/design/tour-suggestions.md §7, stage 4 UI – the planner's
 * web/app/src/suggest.ts is the model): „Rundtour von hier“ → the wish sheet ([wishOpen]) → OK → one run per wish
 * (routing data in reach loaded first; the cells' suggest files fetched when missing, then one run again) → the cards
 * in the plan sheet ([phase]) → a tap shows that card's loop on the map ([loop], only that one) → „Übernehmen“ = a normal
 * plan. Holds only light cards ([SuggestCard]: a line, numbers, words), never a run's network or place.
 *
 * On for everyone since 2026-11-18 (owner); the developer switch „Tourvorschläge“ ([on], Settings → Diagnostics →
 * Developer tools) turns it off.
 * Main thread; the work runs in [SuggestHost.suggest] (the runner: a background thread, one run at a time).
 */
class SuggestSlice(private val scope: CoroutineScope, var host: SuggestHost, on: Boolean = true,
                   private val onSwitch: (Boolean) -> Unit = {}) {
    /** The developer switch (on by default): the menus offer „Rundtour von hier“ only while it is on. */
    var on by mutableStateOf(on)
        private set

    /** The wish (the sheet edits it; kept for „Wunsch ändern“ while the cards show). */
    var wish: SuggestWish?
        get() = wishState
        set(w) { wishState = w; if (w == null || w.valid) sizeMissing = false }
    private var wishState by mutableStateOf<SuggestWish?>(null)
    /** OK was tapped with time and length „egal“: the sheet stays and says „Länge oder Zeit festlegen“ until one is set. */
    var sizeMissing by mutableStateOf(false)
        private set
    /** The wish sheet is open. */
    var wishOpen by mutableStateOf(false)
        private set
    /** The panel in the plan sheet; null = none (the plan sheet as usual). */
    var phase by mutableStateOf<SuggestPhase?>(null)
        private set
    var cards by mutableStateOf<List<SuggestCard>>(emptyList())
        private set
    /** The run's notes („Die Karte wird hier gerade aktualisiert …“). */
    var notes by mutableStateOf<List<String>>(emptyList())
        private set
    /** The chosen card (its loop is on the map), -1 = none. */
    var chosen by mutableIntStateOf(-1)
        private set
    /** The chosen card's loop as points – the one line on the map (owner 2026-11-17: no faint others). */
    var loop by mutableStateOf<List<GeoPoint>?>(null)
        private set
    /** „Übernehmen“ is turning the loop into a plan. */
    var taking by mutableStateOf(false)
        private set

    /** The panel or the sheet shows: the plan sheet makes room for it. */
    val active: Boolean get() = phase != null || wishOpen

    /**
     * The search runs (owner 2026-11-19: form A, the wait window over the map with „Abbrechen“): the map takes no tap or
     * hold meanwhile – nothing cancels the search or moves its start but „Abbrechen“.
     */
    val searching: Boolean get() = phase == SuggestPhase.WAIT || phase == SuggestPhase.LOADING

    /** The method's phases that ended in this wish's runs so far (key, seconds), in order – the wait window's steps. */
    val laps: List<Pair<String, Double>> get() = lapLog.toList()
    private val lapLog = java.util.concurrent.CopyOnWriteArrayList<Pair<String, Double>>()

    private var job: Job? = null

    fun switch(value: Boolean) {
        on = value
        onSwitch(value)
        if (!value) close()
        Problems.info("suggest", "Tour suggestions (test) ${if (value) "on" else "off"}")
    }

    /**
     * „Rundtour von hier“ at [at]: the wish sheet, pre-set from the plan's activity – or the last wish at the same spot.
     * Not while a search runs: its start stays (only „Abbrechen“ ends it).
     */
    fun open(at: GeoPoint, activity: Activity, sac: Int) {
        if (searching) { Problems.trace("suggest", "Round trip from here ignored: a search runs"); return }
        val last = wish
        wish = if (last != null && last.at == at) last else SuggestWish.of(at, activity, sac)
        sizeMissing = false
        wishOpen = true
        Problems.trace("suggest", "Wish sheet opened")
    }

    /** „Wunsch ändern“: the sheet again with the last wish (the cards stay under it until OK). */
    fun change() { if (wish != null) wishOpen = true }

    /** Abbrechen in the sheet: closes it; cards shown before stay. */
    fun cancelWish() {
        wishOpen = false
        sizeMissing = false
        if (phase == null) wish = null
    }

    /** OK in the sheet: one run for this wish (a running one stops); without a time or a length the sheet says so. */
    fun ok() {
        val w = wish ?: return
        if (!w.valid) { sizeMissing = true; Problems.trace("suggest", "OK without time or length: the sheet asks for one"); return }
        wishOpen = false
        run(w)
    }

    /** A tap on a card: its loop on the map, the camera fits it. */
    fun choose(i: Int) {
        val c = cards.getOrNull(i) ?: return
        chosen = i
        val pts = c.points()
        loop = pts
        host.fit(pts)
    }

    /** The camera fits the chosen loop again (the panel's height settled: the room above it is known only then). */
    fun refit() { loop?.let(host::fit) }

    /** „Übernehmen“: the chosen loop as a normal plan; the suggestions close once the plan is there. */
    fun take(i: Int) {
        val c = cards.getOrNull(i) ?: return
        val w = wish ?: return
        if (taking) return
        taking = true
        val mine = ++takeNo
        Problems.trace("suggest", "Card ${i + 1} taken: ${c.km} km")
        host.take(c.points(), w.activity, w.sac) { ok ->
            // closed meanwhile (✕ / Back, maybe a new search since): this answer is not for what shows now
            if (mine != takeNo) return@take
            taking = false
            if (ok) {
                val k = Kept(cards, notes, i, null)
                close()
                kept = k
                // the plan's mark once the take's own change is in (TrackToPlanState changes the plan just after done(true))
                scope.launchSafe("suggest", "Mark of the taken plan") {
                    yield()
                    if (kept === k) kept = Kept(k.cards, k.notes, k.chosen, host.planMark())
                }
            }
        }
    }
    /** Counts every „Übernehmen“ and every [close]: a take's late answer knows whether it is still the one waited for. */
    private var takeNo = 0

    /** ✕ / Back / a new plan: everything goes, a running search stops. */
    fun close() {
        job?.cancel(); job = null
        takeNo++
        phase = null; wishOpen = false; sizeMissing = false; taking = false
        kept = null; over = null
        cards = emptyList(); notes = emptyList(); chosen = -1; loop = null
        lapLog.clear()
    }

    /**
     * „Abbrechen“ in the wait window: the search stops (its coroutine is cancelled – the method ends at its next phase,
     * the result is dropped) and the map is as before; the wish stays for the next „Rundtour von hier“ at the same spot.
     */
    fun cancel() {
        if (!searching) return
        Problems.trace("suggest", "Search cancelled (${phase?.name?.lowercase()}, ${lapLog.size} phases done)")
        close()
    }

    /**
     * Back (owner Chriss 2026-12-13: „Zurück geht immer genau einen Schritt zurück“): on the cards (or the failed line)
     * = „Wunsch ändern“ – the wish sheet with the last values; in the wish sheet = everything closes (never back to the
     * cards: Back there is the step out). The search's wait takes no Back (its window: „Abbrechen“ is the one way out).
     */
    fun back() {
        when {
            wishOpen -> { Problems.trace("suggest", "Back in the wish sheet: suggestions closed"); close() }
            searching -> Unit
            phase != null && wish != null -> { Problems.trace("suggest", "Back on the cards: the wish again"); change() }
            else -> close()
        }
    }

    /** The cards of the last „Übernehmen“, kept for Back in the plan while the plan is the taken one ([mark]). */
    private class Kept(val cards: List<SuggestCard>, val notes: List<String>, val chosen: Int, val mark: Any?)
    private var kept by mutableStateOf<Kept?>(null)
    /** The cards came back over the taken plan ([backToCards]): this plan's mark; they close once the plan changes. */
    private var over: Any? = null

    /** Back in the plan goes to the cards of the take: nothing else shows and the plan is still the one taken. */
    fun canGoBack(mark: Any?): Boolean {
        val k = kept ?: return false
        return phase == null && !wishOpen && k.mark != null && k.mark == mark
    }

    /** Back in the plan after „Übernehmen“: the same cards again, the taken one chosen – no new search. */
    fun backToCards(mark: Any?): Boolean {
        if (!canGoBack(mark)) return false
        val k = kept!!
        kept = null
        over = mark
        cards = k.cards; notes = k.notes; phase = SuggestPhase.CARDS
        Problems.trace("suggest", "Back in the plan: the ${k.cards.size} cards again, no new search")
        choose(k.chosen)
        return true
    }

    /**
     * The plan now ([planned]: it has points, [mark]: [SuggestHost.planMark]) while the panel shows: a plan begun meanwhile
     * gives the sheet back (a point set on the map); over the taken plan ([backToCards]) only a change of it does.
     */
    fun planNow(planned: Boolean, mark: Any?) {
        if (phase == null || taking) return
        val under = over
        if (if (under != null) mark != under else planned) close()
    }

    private fun run(w: SuggestWish) {
        job?.cancel()
        phase = SuggestPhase.WAIT
        cards = emptyList(); notes = emptyList(); chosen = -1; loop = null
        lapLog.clear()
        val ask = w.ask()
        job = scope.launchSafe("suggest", "Tour suggestions run") {
            val r = try {
                answer(ask)
            } catch (e: CancellationException) {
                throw e // a newer wish or ✕
            } catch (e: Exception) {
                // robust first: a failed run is a line in the panel, never a crash
                Problems.error("suggest", "Tour suggestions failed", e)
                null
            }
            if (r == null || r.routingToLoad.isNotEmpty()) { phase = SuggestPhase.FAILED; return@launchSafe }
            cards = r.cards
            notes = r.notes
            phase = SuggestPhase.CARDS
            Problems.trace("suggest", "${r.cards.size} cards shown" + if (r.mapUpdating) " (map being updated here)" else "")
            if (r.cards.isNotEmpty()) choose(0)
        }
    }

    /** One wish: routing data first (wait for it), then the run; missing suggest files fetched and the run once again. */
    private suspend fun answer(ask: SuggestAsk): SuggestCards {
        val me = currentCoroutineContext()[Job]
        // a cancelled run may still end a phase on the runner's thread: only this search's laps count
        val lapped: (String, Double) -> Unit = { k, sec -> if (me?.isActive != false) lapLog.add(k to sec) }
        var r = host.suggest(ask, lapped)
        if (r.routingToLoad.isNotEmpty()) {
            phase = SuggestPhase.LOADING
            host.ensureRouting(r.routingToLoad)
            var waited = 0L
            while (host.missingRouting(r.routingToLoad).isNotEmpty()) {
                if (waited >= ROUTING_WAIT_MS) {
                    Problems.warn("suggest", "Routing data for the suggestions did not arrive in ${ROUTING_WAIT_MS / 1000} s")
                    return r
                }
                delay(POLL_MS); waited += POLL_MS
            }
            phase = SuggestPhase.WAIT
            r = host.suggest(ask, lapped)
        }
        if (r.cellsToFetch.isNotEmpty() && host.fetchCells(r.cellsToFetch)) r = host.suggest(ask, lapped)
        return r
    }

    companion object {
        /** How often the wait for routing data looks whether it arrived. */
        const val POLL_MS = 1_000L
        /** The longest wait for routing data before the panel says it failed (the download goes on). */
        const val ROUTING_WAIT_MS = 180_000L
    }
}
