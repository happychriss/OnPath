package com.onpath.app.ui.progress

import com.onpath.app.data.ProgressMemory
import com.onpath.app.debug.Problems
import com.onpath.app.domain.OneBar
import com.onpath.app.domain.RouteShares
import com.onpath.app.domain.TimeLeft
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import com.onpath.app.routing.PlanPointRow
import com.onpath.app.routing.RouteCost
import com.onpath.strings.*

/**
 * The route's wait window (owner, „realistischer … transparenter“): the legs + „prüfen“ as steps (at most 3
 * shown), how long it runs, and a bar in pieces – one per leg routed, the running one filling slowly (owner
 * evening, „Schritt-Balken“) – no percent: how long a route takes cannot be measured beforehand (2–5× apart on long
 * ones), a number crept to 99 % and stood there. [elapsedS] counts from the start of the wait, across a second try with
 * more time; [afterMap]: the map for the place was just loaded in its own window – „Karte geladen ✓“ is the first row, so
 * it reads as one way on, not a new start.
 */
data class RouteWaitUi(val percent: Int, val steps: List<WaitStep>, val secondsLeft: Int?, val late: Boolean = false,
                       val elapsedS: Int = 0, val afterMap: Boolean = false,
                       /** The run's search estimate on this phone ([RouteEstimate], app only); shown above 5 s: „· etwa 1–2 min“. */
                       val estimateS: Double? = null,
                       /** The bar's pieces: the plan's legs as the router reports them (visible legs; support points inside one leg make it fill evenly, not more pieces). */
                       val pieces: Int = 1,
                       /** The pieces finished (legs routed; while „prüfen“ runs all but the last: full only once the route is there). */
                       val piecesDone: Int = 0,
                       /**
                        * The part of the whole bar that is really done (0..1): finished legs + the router's own share of the
                        * running one, never quite its end; < 0 = nothing is measured (the running leg, „prüfen“: it then
                        * shows Android's calm indeterminate bar). Never the time-driven [percent] (review step 6, finding 1).
                        */
                       val pieceFill: Float = -1f) {
    val window: WaitWindowUi get() = WaitWindowUi(WaitSign.ROUTE, Txt.s(Res.string.wait_title_route), percent,
        if (afterMap) WaitSteps.shown(listOf(WaitStep(Txt.s(Res.string.wait_step_map_loaded), WaitStepState.DONE, null)) + steps) else steps,
        line, pieces = pieces.coerceAtLeast(1), piecesDone = piecesDone, pieceFill = pieceFill, barLabel = barLabel)

    /** The run's estimate when it is worth saying (above [com.onpath.app.routing.RouteCost.SHOW_IN_WAIT_ABOVE_S]). */
    private val shownEstimateS: Double? get() =
        estimateS?.takeIf { it > RouteCost.SHOW_IN_WAIT_ABOVE_S && !it.isInfinite() && !it.isNaN() }

    /**
     * The time left at the bar's right end (captain, the owner's Fassung C everywhere – it was „läuft seit 0:42
     * · etwa 1–2 min“ in the sentence): the estimate's upper end ([com.onpath.app.routing.RouteCost.RANGE_HIGH], the „2“
     * of „1–2 min“) less the time it runs; null without an estimate or once past it.
     */
    val barLeftS: Int? get() = shownEstimateS?.let { (it * RouteCost.RANGE_HIGH).toInt() - elapsedS }?.takeIf { it > 0 }

    /** „2 Min.“ ([barLeftS]). */
    val barLabel: String? get() = barLeftS?.let(TimeLeft::barLabel)

    /** No running number (Fassung C): nothing while the estimate holds or none is known, „dauert etwas länger…“ past it. */
    val line: String? get() = if (shownEstimateS != null && barLeftS == null) TimeLeft.LATE else null
}

/**
 * The search estimate of the plan run [gen] ([com.onpath.app.routing.LongRule.runS]): set where the app starts a run, read by
 * the route's wait window (its call site passes no estimate). Main thread only; null = none (the planner sets none).
 */
object RouteEstimate {
    var gen: Int = -1
    var seconds: Double? = null
    fun set(gen: Int, seconds: Double?) { this.gen = gen; this.seconds = seconds }
    fun of(gen: Int): Double? = seconds.takeIf { this.gen == gen }
}

/**
 * The map wait and the route wait one after the other (search → „Hierhin“ → route): the map window's end, so the route's
 * window can say „Karte geladen ✓“ instead of starting anew (owner). Uptime ms; -1 = none.
 */
object WaitChain {
    /** The route window follows the map's within this long. */
    const val FOLLOWS_MS = 10_000L
    var mapDoneAt: Long = -1L // main thread only (the map window and the route window tick there)
    fun follows(routeStartMs: Long): Boolean = mapDoneAt >= 0 && routeStartMs - mapDoneAt in 0..FOLLOWS_MS
}

/**
 * Route calculation is form A too (owner „besser eher zu A als den Benutzer zu verunsichern“): the legs the
 * router works on are the steps – each the same share, its own progress the router's search ([com.onpath.app.domain.WaitBar])
 * –, „prüfen“ (times, warnings, what reaches a stop) the last step with its learned share ([RouteShares]). The ONE bar
 * never goes back and never stands ([OneBar]). Fed about every second while the plan screen is up, also when the run is
 * quick and no window shows: each run's measured times teach the check's share. Pure (time passed in), unit-tested.
 */
class RouteWait(private val memory: ProgressMemory) {
    private var bar = OneBar()
    private var startMs = -1L
    private var checkFromMs = -1L
    private var sawShare = false
    private var gen: Int? = null
    /** When this wait began – kept across a new run that follows within [GOES_ON_MS] (a second try with more time). */
    private var waitStartMs = -1L
    private var lastEndMs = -1L
    private var afterMap = false

    /**
     * [routing]: a run is on; [progress] = legs done / legs to route (null = not known yet); [share] = the legs' share
     * 0..1 ([com.onpath.app.domain.WaitBar], null = not known, or every leg routed); [labels] = the legs' names when known.
     * [gen] = the run's generation (RouteRun.gen): a new run while one is on (an edit, an activity change, routing data
     * arriving – routing stays on) starts afresh, the old one teaches nothing. Null = no run.
     */
    fun update(routing: Boolean, progress: Pair<Int, Int>?, share: Float?, labels: List<String>?, now: Long, gen: Int): RouteWaitUi? {
        if (!routing) { finish(now); return null }
        if (this.gen != gen) { reset(); this.gen = gen }
        if (startMs < 0) {
            startMs = now
            // one wait goes on: a new run soon after the last (the time limit's „Weiter warten“, routing data arriving)
            if (waitStartMs < 0 || lastEndMs < 0 || now - lastEndMs > GOES_ON_MS) { waitStartMs = now; afterMap = WaitChain.follows(now) }
        }
        if (share != null) sawShare = true
        val total = (progress?.second ?: 0).coerceAtLeast(1)
        val done = (progress?.first ?: 0).coerceIn(0, total)
        val checking = (progress != null && progress.second > 0 && progress.first >= progress.second) || (share == null && sawShare)
        if (checking && checkFromMs < 0) checkFromMs = now
        val check = memory.routeCheck
        val legs = 1 - check
        val legsFrac = if (checking) 1.0 else (share?.toDouble() ?: (done.toDouble() / total)).coerceIn(0.0, 1.0)
        val raw = legs * legsFrac
        val stepEnd = if (checking) 1.0 else legs * (done + 1) / total
        // the step's own time left: the legs' pace so far for the rest of this leg; the check by its share of the legs' time
        val gone = now - startMs
        val stepLeftMs = if (checking) {
            val legsMs = (checkFromMs - startMs).coerceAtLeast(0)
            val expected = legsMs * check / legs
            maxOf(expected - (now - checkFromMs), expected / 2).toLong()
        } else if (legsFrac > 0.02) ((gone / legsFrac) * ((done + 1.0) / total - legsFrac)).toLong().coerceAtLeast(0) else null
        val pct = bar.next(raw, stepEnd, stepLeftMs, now, stepStart = if (checking) legs else legs * done / total)
        val names = labels?.takeIf { it.size == total } ?: (1..total).map { Txt.s(Res.string.wait_leg, it) }
        val rows = names.map { it to null } + ((if (checking) Txt.s(Res.string.wait_step_checking) else Txt.s(Res.string.wait_step_check)) to null)
        // a time only while the router measures (its share within the legs, or the check with its learned share): a leg it
        // reports nothing of promises none – the bar creeps on, the time is not read off the creep (owner,
        // „noch etwa 5 Sekunden“ and then minutes); the planner's WebWait has the same rule
        val left = if (checking || share != null) TimeLeft.seconds(bar.measured, gone, null) else null
        return RouteWaitUi(pct, WaitSteps.of(rows, if (checking) total else done), left, bar.late,
            elapsedS = ((now - waitStartMs) / 1000).toInt(), afterMap = afterMap, estimateS = RouteEstimate.of(gen), pieces = total,
            piecesDone = if (checking) total - 1 else done,
            // real progress only: finished legs + the router's share of the running one, open at its end until the leg is
            // there; „prüfen“ measures nothing – the last piece runs, the bar is full only with the route (captain 2026-12-26)
            pieceFill = if (checking || share == null) -1f else (share * total).coerceIn(done.toFloat(), done + LEG_OPEN) / total)
    }

    /** The run ended: its legs' and check's times teach the check's share; the next run starts afresh. */
    private fun finish(now: Long) {
        if (startMs < 0) return
        lastEndMs = now
        if (checkFromMs > startMs) try {
            memory.routeCheck = RouteShares.learn(memory.routeCheck, checkFromMs - startMs, now - checkFromMs)
        } catch (e: Exception) { Problems.warn("routing", "Route wait: the check's share not learned", e) }
        reset()
    }

    private fun reset() { bar = OneBar(); startMs = -1L; checkFromMs = -1L; sawShare = false }

    companion object {
        /** A new run this soon after the last continues the same wait (its time goes on). */
        const val GOES_ON_MS = 60_000L
        /** A leg still searched fills its piece at most this far. */
        const val LEG_OPEN = 0.96f

        /**
         * The legs' names "Algund → Leiter Alm" from the Points list [rows] when the router works on every leg of the
         * [points] (none from the cache: [total] = points − 1); else null (they are counted: "Abschnitt 2").
         */
        fun legLabels(rows: List<PlanPointRow>, points: Int, total: Int?): List<String>? {
            if (total == null || total != points - 1 || points < 2) return null
            val byIndex = rows.associateBy { it.planIndex }
            // a round trip's closing point is no row: its name is the start's
            fun name(i: Int) = (byIndex[i] ?: if (i == points - 1) byIndex[0] else null)?.name?.takeIf { it.isNotBlank() }
            return (0 until total).map { i -> "${name(i) ?: return null} → ${name(i + 1) ?: return null}" }
        }
    }
}

/** What the wait window waits for – its sign: the map (cloud), a route (route sign), offline (cloud crossed), failed (⚠). */
enum class WaitSign { MAP, ROUTE, OFFLINE, FAILED }

/**
 * Form A ("ich muss warten", owner): one window over the map, always the same frame – title with the time left beside it
 * ([barLabel]), ONE bar 0–100 over all steps (never back, never standing – [com.onpath.app.domain.OneBar]), one status line
 * ([status]), why it waits ([line]), a question that folds out why it loads, the buttons. [steps] are what the wait knows; the
 * window shows only the running one, and only without a size. [paused]: the bar stands grey (offline, waiting for Wi-Fi);
 * [bar] false: no bar (failed).
 */
data class WaitWindowUi(
    val sign: WaitSign,
    val title: String,
    /** 0..100 over all steps. */
    val percent: Int,
    val steps: List<WaitStep>,
    /** Why it waits / what failed / „dauert etwas länger…“ – never the time left ([barLabel]); null = nothing. */
    val line: String?,
    val paused: Boolean = false,
    val bar: Boolean = true,
    /** A sentence under the title, e.g. why it takes minutes (the server builds the map first); null = none. */
    val note: String? = null,
    /**
     * > 0: the bar in pieces without a number (the route, owner: „ein Stück pro fertigem Abschnitt, keine Prozent“)
     * – one piece per leg routed, filled by real progress only ([pieceFill], [filledPieces]); 0: one plain bar (map loads).
     */
    val pieces: Int = 0,
    /** With [pieces]: the pieces finished – real legs routed, never estimated. */
    val piecesDone: Int = 0,
    /**
     * With [pieces]: the part of the bar really done (0..1) – finished legs + the router's own share of the running one, 1
     * only once the route is there; < 0 = nothing is measured (the running leg, „prüfen“): no creep, Android's calm indeterminate bar
     * in that piece (owner / VISION: never a made-up progress). Never the time-driven [percent].
     */
    val pieceFill: Float = 1f,
    /** What is counted: „28 von 45 Kartenbereichen · 290 von 470 MB“; null = nothing. Its own row under the steps. */
    val count: String? = null,
    /** Under [count]: „1 Kartenbereich konnte nicht geladen werden“; null = none. */
    val hint: String? = null,
    /** „Mobilfunk“ – with the link „Ändern“ beside it; null = none. */
    val mobileLine: String? = null,
    /**
     * The time left at the right end of the bar, „7 Min.“ ([com.onpath.app.domain.TimeLeft.barLabel]) – the one place a
     * running number stands (owner, Fassung C: no sentence of the window carries one); null = none.
     */
    val barLabel: String? = null,
    /** A question that folds out its answer („Warum lädt OnPath die Karte?“ – the first map's sheet, [FirstMapWhy]); null = none. */
    val question: String? = null,
    val answer: String? = null,
    /** Small above the buttons: what „OK“ keeps going; null = none. */
    val goesOn: String? = null,
    /** What loads: the window asks and answers why ([WaitLoads], [FirstMapWhy.folded]); null = nothing to ask (a route, a failure). */
    val loads: WaitLoads? = null,
    /** With [loads]: it still loads now – false once all is there and only the route is left: „OK“ keeps nothing loading. */
    val loading: Boolean = true,
) {
    /** The one status line: how much it is, else the running step's words (owner 2026-12-26: no step rows). */
    val status: String? get() = count ?: steps.takeIf { it.size > 1 }?.firstOrNull { it.state == WaitStepState.NOW }?.label
    /** The router reports real progress for the running piece. */
    val measured: Boolean get() = pieceFill >= 0f
    /** How many pieces are filled, the running one partly: [pieceFill] of [shownPieces] while measured, else the finished ones – never fewer than [doneShown]. */
    val filledPieces: Float get() = if (measured) maxOf(doneShown.toFloat(), shownPieces * pieceFill) else doneShown.toFloat()
    /** The finished pieces as drawn (more legs than [MAX_PIECES] share a piece). */
    val doneShown: Int get() = if (pieces <= 0) 0 else (piecesDone.coerceIn(0, pieces) * shownPieces / pieces)
    /** The piece that shows the indeterminate bar; null = none (measured, or every piece done). */
    val runningPiece: Int? get() = doneShown.takeIf { !measured && pieces > 0 && it < shownPieces }
    /** The pieces drawn: at most [MAX_PIECES] (more legs than that share a piece – never a hairline). */
    val shownPieces: Int get() = pieces.coerceIn(0, MAX_PIECES)

    companion object {
        const val MAX_PIECES = 20
    }
}

/** What a wait window loads: its question that folds out, the answer, and what „OK“ keeps going (owner 2026-12-26). */
enum class WaitLoads {
    MAP, MAPS, ROUTING;

    val ask: String get() = Txt.s(when (this) {
        MAP -> Res.string.maps_first_ask_why; MAPS -> Res.string.maps_ask_why_many; ROUTING -> Res.string.maps_ask_why_routing })
    val why: String get() = Txt.s(when (this) {
        MAP -> Res.string.maps_why_one; MAPS -> Res.string.plan_maps_loading_why; ROUTING -> Res.string.maps_why_routing })
    val goesOn: String get() = Txt.s(when (this) {
        MAP -> Res.string.maps_first_goes_on; MAPS -> Res.string.maps_goes_on_many; ROUTING -> Res.string.maps_goes_on_routing })
}

/** A button of the window: a verb ("Abbrechen", "Erneut versuchen"). */
class WaitButton(val label: String, /** The one filled button; false = a text button. */ val main: Boolean = true, val onClick: () -> Unit)

/** One load in the details: its name and where it stands ("fertig", "lädt", "wird vorbereitet", "fast fertig"). */
data class BesideRow(val name: String, val state: String)
