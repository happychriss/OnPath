package com.onpath.app.ui.progress

import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The ONE owner of the wait sign on the Plan map (item 2026-12-04 route-not-ready, rule 3; owner's variant A): while the user
 * waits for a plan or a day – its maps, its routing data, its route – this decides alone what shows: nothing, the pill, or
 * one box; the offline chip is silent meanwhile. Before, the map box, the route box and the chip each decided for
 * themselves – two boxes on top of each other, a route box that vanished for 5 s at every new run, a map box that closed at
 * „downloaded“ and came back for the route (S10, 0.18.19).
 *
 * The rules (OneWaitTest): (1) one sign at a time – box, pill and chip exclude each other; (2) a sign shown stays at least
 * [MIN_SHOW_MS]; (3) the wait is one flow while maps load or a run is on, with gaps under [GAP_MS] – a new routing run
 * resets nothing; once open, the box stays until the flow ends; (4) the map part is done only when the map window is gone
 * (everything joined, [com.onpath.app.ui.MapWait]); (5) the box's steps only go forward – an earlier row is never empty
 * while a later one runs; (6) one title: until the map server has answered for one of the areas (builds it, or has it) the box
 * waits, [ANSWER_MS] at most – it never opens as „Karte für deine Gegend“ and turns into the build window (Chriss / captain
 * 2026-12-11; the planner's loadoverlay.ts ANSWER_WAIT_MS); not beside a route or a day: its box comes at once (Chriss
 * 2026-12-06); a map's box that said the server builds keeps that title to its end, also while the built area downloads
 * (captain 2026-12-13, the planner's loadoverlay.ts buildTitle) – a day's box has its own words again
 * then. The faces' limits are [WaitForm]'s. Pure (time passed in), main thread.
 *
 * The box for a day of a trip or a route that needs maps ([Content.FLOW]): „Tag 1 wird vorbereitet“ (a plain route: „Karten
 * entlang der Route“), ONE bar that never goes back, exactly two rows „Karte laden · Route berechnen“ (Chriss 2026-12-05:
 * „Im Prinzip reicht es doch Karte laden und Route berechnen.“) – preparing, downloading, routing data and the join into the
 * map store all count to „Karte laden“, ticked only once everything is joined (rule 4). Maps alone ([Content.MAP]) keep their
 * window, its rows the same words: „Karte laden“ (+ „Route berechnen“ once a run is on); a route alone ([Content.ROUTE]) its own.
 */
class OneWait {
    /** What is waited for this tick. */
    data class In(
        /** The map window's picture (null = no map waited for, or everything joined). */
        val map: MapLoadUi? = null,
        /** The route's window while a run is on (null = no run). */
        val route: RouteWaitUi? = null,
        /** A question is open: it goes first, no sign beside it. */
        val question: Boolean = false,
        /** The day of a multi-day trip that is opened (its number), null = none. */
        val day: Int? = null,
        /** The phone setup or Settings stand over the map: nothing shows, the wait is kept. */
        val blocked: Boolean = false,
    )

    enum class Sign { NONE, PILL, BOX }

    /** What the box holds: the map's own window, the route's own window, or the flow (maps → route). */
    enum class Content { MAP, ROUTE, FLOW }

    data class Shown(
        val sign: Sign,
        /** The box's content; null unless [sign] is [Sign.BOX]. */
        val window: WaitWindowUi? = null,
        /** The pill's words; null unless [sign] is [Sign.PILL]. */
        val pill: String? = null,
        val content: Content? = null,
        /** The map window behind it (its buttons: Wi-Fi, failed). */
        val map: MapLoadUi? = null,
        /** The offline chip stays silent: the user waits (and did not send it to the background). */
        val chipSilent: Boolean = false,
    ) {
        companion object { val NONE = Shown(Sign.NONE) }
    }

    private var start = -1L
    private var lastOn = -1L
    private var sawMap = false
    private var sawRoute = false
    private var multiDay = false
    private var day: Int? = null
    private var hidden = false
    private var boxed = false
    private var flow = false
    private var phase = 0
    private var pct = 0
    private var lastMap: MapLoadUi? = null
    private var lastRoute: RouteWaitUi? = null
    private var lastContent: Content? = null
    private var shown = Shown.NONE
    private var shownAt = -1L
    /** Since when no area waited for has the server's answer (rule 6); -1 = not so now. */
    private var askedAt = -1L
    /** The map's box said the server builds an area: it keeps that title to the end of this wait (rule 6). */
    private var buildTitle = false

    /** A wait is on (or its last picture still stands): the caller keeps ticking. */
    val busy: Boolean get() = start >= 0 || shown.sign != Sign.NONE

    /** „Im Hintergrund laden“: the box goes for this wait; loading and routing go on, the chip takes over. */
    fun toBackground() { hidden = true }

    /** „Abbrechen“ / „Schließen“: the wait is over, its box goes at once (nothing of it is held). */
    fun stop() { end(); shown = Shown.NONE; shownAt = -1L }

    fun next(i: In, now: Long): Shown {
        val on = i.map != null || i.route != null || (i.blocked && start >= 0)
        if (on) {
            if (start < 0 || now - lastOn > GAP_MS) begin(now)
            lastOn = now
            i.map?.let { sawMap = true; lastMap = it; if (it.multiDay) multiDay = true }
            if (i.route != null) { sawRoute = true; lastRoute = i.route }
            if (i.day != null) day = i.day
        } else if (start >= 0 && now - lastOn > GAP_MS) {
            end()
            return show(Shown.NONE, now)
        }
        if (start < 0) return show(Shown.NONE, now)
        val silent = !hidden
        // the user's own act (the button, the setup or Settings opened) closes it at once – rule 2 is for what the app does
        if (hidden || i.blocked) return show(Shown(Sign.NONE, chipSilent = silent), now, force = true)
        if (i.question) return show(Shown(Sign.NONE, chipSilent = true), now, force = true)
        val map = i.map
        val failed = map?.kind == MapLoadUi.Kind.FAILED
        // a day of a trip, or maps along a route: the flow's box (maps → join → route); a searched place stays the map's own window
        if (sawMap && (day != null || map?.route == true || multiDay)) flow = true
        val content = when {
            failed -> Content.MAP
            flow -> Content.FLOW
            map != null -> Content.MAP
            i.route != null -> Content.ROUTE // after a place's map: the route's window goes on from it („Karte geladen ✓“, WaitChain)
            else -> lastContent ?: if (sawMap) Content.MAP else Content.ROUTE
        }
        lastContent = content
        val form = when {
            // the gap after the last run / the end: the box shows its last picture – a route's only briefly (it is simply done)
            !on -> if (boxed && (content != Content.ROUTE || now - lastOn < ROUTE_HOLD_MS)) WaitForm.BOX else WaitForm.NOTHING
            boxed || failed -> WaitForm.BOX
            !flow && i.route == null && unanswered(map, now) -> WaitForm.NOTHING
            else -> WaitForm.of(now - start, paused = map?.paused == true, map = map?.asked == true)
        }
        val want = when (form) {
            WaitForm.BOX -> {
                boxed = true
                val w = when (content) {
                    Content.FLOW -> flowWindow(map, i.route, day, on)
                    Content.MAP -> (map ?: lastMap)?.let(::mapWindow)
                    Content.ROUTE -> (i.route ?: lastRoute)?.window
                }
                if (w == null) Shown(Sign.NONE, chipSilent = true) else Shown(Sign.BOX, w, null, content, map ?: lastMap, chipSilent = true)
            }
            WaitForm.LOOP -> Shown(Sign.PILL, pill = pillText(map, day), content = content, chipSilent = true)
            WaitForm.NOTHING -> Shown(Sign.NONE, chipSilent = true)
        }
        return show(want, now)
    }

    /** Rule 2: a sign shown goes (or steps down) only after [MIN_SHOW_MS]; a stronger one comes at once. */
    private fun show(want: Shown, now: Long, force: Boolean = false): Shown {
        val keep = !force && want.sign.ordinal < shown.sign.ordinal && shownAt >= 0 && now - shownAt < MIN_SHOW_MS
        val next = if (keep) shown.copy(chipSilent = shown.chipSilent || want.chipSilent) else want
        if (next.sign != shown.sign) shownAt = now
        shown = next
        return next
    }

    /** Rule 6: the server's answer is still to come, and not waited for longer than [ANSWER_MS]. */
    private fun unanswered(map: MapLoadUi?, now: Long): Boolean {
        if (map?.unanswered != true) { askedAt = -1L; return false }
        if (askedAt < 0) askedAt = now
        return now - askedAt < ANSWER_MS
    }

    private fun begin(now: Long) {
        end()
        start = now
    }

    private fun end() {
        start = -1L; lastOn = -1L; sawMap = false; sawRoute = false; multiDay = false; day = null; hidden = false; boxed = false; flow = false
        phase = 0; pct = 0; lastMap = null; lastRoute = null; lastContent = null; askedAt = -1L; buildTitle = false
    }

    private fun pillText(map: MapLoadUi?, day: Int?): String = when {
        map != null && day != null -> Txt.s(Res.string.wait_title_day, day)
        map != null -> map.title
        else -> Txt.s(Res.string.wait_title_route)
    }

    /** The flow's box: maps (with their join) → route, one bar that never goes back, the rows only forward (rules 4, 5). */
    private fun flowWindow(map: MapLoadUi?, route: RouteWaitUi?, day: Int?, on: Boolean): WaitWindowUi {
        // rule 4: the map part is done only when its window is gone – everything joined (MapWait ends only then); the join
        // counts to „Karte laden“ (Chriss 2026-12-05), so its tick waits for it
        val routeDone = sawRoute && route == null
        phase = maxOf(phase, if (map == null) 1 else 0) // rule 5: never back to an earlier row
        val allDone = phase >= 1 && (routeDone || !on && !sawRoute)
        val steps = twoRows().mapIndexed { i, label ->
            val state = when {
                i < phase -> WaitStepState.DONE
                i == 1 && routeDone -> WaitStepState.DONE
                i == phase -> if (allDone) WaitStepState.DONE else WaitStepState.NOW
                else -> WaitStepState.LATER
            }
            WaitStep(label, state)
        }
        val mapPct = (map?.percent ?: 100).coerceIn(0, 100)
        val routePct = when {
            route != null -> if (route.pieceFill >= 0f) (route.pieceFill * 100).toInt() else route.percent
            routeDone -> 100
            else -> 0
        }.coerceIn(0, 100)
        val raw = if (allDone) 100 else ((MAP_SHARE * mapPct + (1 - MAP_SHARE) * routePct).toInt()).coerceAtMost(99)
        pct = maxOf(pct, raw)
        // the server builds an area: the route flow says so like the map window (Chriss 2026-12-05) – a day too (16:51), its
        // „Tag N wird vorbereitet“ comes back once nothing is built any more
        val built = map?.newBuild == true && !allDone
        val title = if (built) MapLoadUi.BUILD_TITLE else day?.let { Txt.s(Res.string.wait_title_day, it) } ?: Txt.s(Res.string.wait_title_map_route)
        val line = when {
            allDone || built -> null
            map != null -> map.line
            route != null -> route.line
            else -> null
        }
        val mapWin = map?.window
        return WaitWindowUi(WaitSign.MAP, title, pct, if (built) emptyList() else steps, line, paused = map?.paused == true,
            // the map window's sentences as they are: the rest in the background, then the build notice (server builds an area)
            note = if (built) map?.buildText else
                listOfNotNull(if (multiDay) MapLoadUi.MULTIDAY_TEXT else null, map?.buildNote).joinToString(" ").ifEmpty { null },
            count = map?.count?.takeIf { !allDone && !built }, hint = mapWin?.hint, mobileLine = mapWin?.mobileLine,
            // the time left at the bar's right end (Chriss 2026-12-06, Fassung C): the map part's, then the route's estimate
            barLabel = (if (map != null) map.barLabel else route?.barLabel)?.takeIf { !allDone })
    }

    /** The two rows of every map wait in the box (Chriss 2026-12-05): „Karte laden · Route berechnen“. */
    private fun twoRows() = listOf(Txt.s(Res.string.wait_step_load_map), Txt.s(Res.string.wait_step_route))

    /**
     * A map alone (a place, the first map, routing data): its own window, its rows „Karte laden“ – running until everything is
     * joined (the window is gone then) – and „Route berechnen“ once a run was seen in this wait; a failure keeps its face.
     */
    private fun mapWindow(m: MapLoadUi): WaitWindowUi {
        val w = m.window
        if (m.kind == MapLoadUi.Kind.FAILED) return w
        // the server builds the area: title, one text, the bar – no step rows (Chriss 2026-12-05, nachher2)
        if (m.newBuild) { buildTitle = true; return w }
        // a limit of the server holds the areas: nothing is built, its window has its own title (as the planner's)
        if (m.serverHold != null) buildTitle = false
        val rows = twoRows().take(if (sawRoute) 2 else 1)
        return w.copy(title = if (buildTitle) MapLoadUi.BUILD_TITLE else w.title,
            steps = rows.mapIndexed { i, label -> WaitStep(label, if (i == 0) WaitStepState.NOW else WaitStepState.LATER) })
    }

    companion object {
        /** No sign goes again sooner (rule 2). */
        const val MIN_SHOW_MS = 1_000L
        /** A run that follows the last within this long is the same wait (rule 3); the box's last picture stands this long. */
        const val GAP_MS = 1_500L
        /** A route's box after its run: it stands this long more (a new run soon after keeps it), then goes – the route is done. */
        const val ROUTE_HOLD_MS = 600L
        /** The box waits this long at most for the map server's first answer (rule 6; captain 2026-12-12: 3 s – longer without any sign is too long). */
        const val ANSWER_MS = 3_000L
        /** The maps' part of the flow's bar (they take minutes, the day's route seconds). */
        private const val MAP_SHARE = 0.75
    }
}
