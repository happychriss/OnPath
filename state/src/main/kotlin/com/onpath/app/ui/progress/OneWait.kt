package com.onpath.app.ui.progress

import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.ui.MapLoadUi
import com.onpath.strings.*

/**
 * The ONE owner of the wait sign on the Plan map (item route-not-ready, rule 3; owner's variant A): while the user
 * waits for a plan or a day – its maps, its routing data, its route – this decides alone what shows: nothing, the pill, or
 * one box; the offline chip is silent meanwhile. Before, the map box, the route box and the chip each decided for
 * themselves – two boxes on top of each other, a route box that vanished for 5 s at every new run, a map box that closed at
 * „downloaded“ and came back for the route (S10, 0.18.19).
 *
 * The rules (OneWaitTest): (1) one sign at a time – box, pill and chip exclude each other; (2) a sign shown stays at least
 * [MIN_SHOW_MS]; (3) the wait is one flow while maps load or a run is on, with gaps under [GAP_MS] – a new routing run
 * resets nothing; once open, the box stays until the flow ends; a held spot measured on the paths ([In.measuring]) begins
 * the wait its route goes on with, one sign from the hold to the route (Chriss 2026-12-29), and a measure that ends without a run
 * (the question stop / goal, a place's menu) ends it at once; (4) the map part is done only when the map window is gone
 * (everything joined, [com.onpath.app.ui.MapWait]); (5) the box's steps only go forward – an earlier row is never empty
 * while a later one runs; (6) one title: until the map server has answered for one of the areas (builds it, or has it) the box
 * waits, [ANSWER_MS] at most – it never opens as „Karte für deine Gegend“ and turns into the build window (owner / captain;
 * the planner's loadoverlay.ts ANSWER_WAIT_MS); not beside a route or a day: its box comes at once (owner);
 * a map's box that said the server builds keeps that title to its end, also while the built area downloads
 * ([BuildTitle], captain) – a day's box has its own words again
 * then. The faces' limits are [WaitForm]'s. Pure (time passed in), main thread.
 *
 * The box for a day of a trip or a route that needs maps ([Content.FLOW]): „Tag 1 wird vorbereitet“ (a plain route: „Karten
 * entlang der Route“), one bar in two pieces that never goes back, exactly two steps „Karte laden · Route berechnen“ (owner) – preparing, downloading, routing data and the join into the
 * map store all count to „Karte laden“, done only once everything is joined (rule 4). Maps alone ([Content.MAP]) keep their
 * window, its steps the same words: „Karte laden“ (+ „Route berechnen“ once a run is on); a route alone ([Content.ROUTE]) its own.
 */
class OneWait {
    /** What is waited for this tick. */
    data class In(
        /** The map window's picture (null = no map waited for, or everything joined). */
        val map: MapLoadUi? = null,
        /** The route's window while a run is on (null = no run). */
        val route: RouteWaitUi? = null,
        /** A held spot is measured on the paths, before its point is set: the route's wait already, only without its window. */
        val measuring: Boolean = false,
        /** A question is open: it goes first, no sign beside it. */
        val question: Boolean = false,
        /** The day of a multi-day trip that is opened (its number), null = none. */
        val day: Int? = null,
        /** The phone setup, Settings or the open search stand over the map: nothing shows, the wait is kept – while something still loads. */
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
    /** When a map or a route was last waited for (not only kept by [In.blocked]). */
    private var lastWait = -1L
    private var sawMap = false
    private var sawRoute = false
    private var measured = false
    private var multiDay = false
    private var day: Int? = null
    private var hidden = false
    private var boxed = false
    private var flow = false
    private var phase = 0
    private var fill = 0f
    private var lastMap: MapLoadUi? = null
    private var lastRoute: RouteWaitUi? = null
    private var lastContent: Content? = null
    private var shown = Shown.NONE
    private var shownAt = -1L
    /** Since when no area waited for has the server's answer (rule 6); -1 = not so now. */
    private var askedAt = -1L
    /** The map's box said the server builds an area: it keeps that title to the end of this wait (rule 6). */
    private val buildTitle = BuildTitle()

    /** A wait is on (or its last picture still stands): the caller keeps ticking. */
    val busy: Boolean get() = start >= 0 || shown.sign != Sign.NONE

    /** „OK“: the box goes for this wait; loading and routing go on, the chip takes over. */
    fun toBackground() { hidden = true }

    /** „Abbrechen“ / „Schließen“: the wait is over, its box goes at once (nothing of it is held). */
    fun stop() { end(); shown = Shown.NONE; shownAt = -1L }

    fun next(i: In, now: Long): Shown {
        val waits = i.map != null || i.route != null || i.measuring
        // the measure is over and no run follows it: its question or menu is there, nothing of the wait is held
        val measureOnly = measured && !waits
        measured = i.measuring
        if (measureOnly) { stop(); return shown }
        if (waits) lastWait = now
        // all there while something stood over the map: the wait is over, no box with its last picture after it
        if (i.blocked && !waits && start >= 0 && now - lastWait > GAP_MS) { stop(); return shown }
        val on = waits || (i.blocked && start >= 0)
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
        // the user's own act (the button, the setup, Settings or the search opened) closes it at once – rule 2 is for what the app does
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
            i.route != null || i.measuring -> Content.ROUTE // after a place's map: the route's window goes on from it („Karte geladen ✓“, WaitChain)
            else -> lastContent ?: if (sawMap) Content.MAP else Content.ROUTE
        }
        lastContent = content
        val form = when {
            // the gap after the last run / the end: the box shows its last picture – a route's only briefly (it is simply done)
            // – and so is a map's that was held until the map had drawn it, with no route behind it
            !on -> if (boxed && (content != Content.ROUTE && !(lastMap?.drawing == true && !sawRoute) || now - lastOn < ROUTE_HOLD_MS)) WaitForm.BOX else WaitForm.NOTHING
            boxed || failed -> WaitForm.BOX
            !flow && i.route == null && unanswered(map, now) -> WaitForm.NOTHING
            // no window of its own: the box comes with the run
            i.measuring && map == null && i.route == null -> WaitForm.of(minOf(now - start, WaitForm.BOX_MS - 1))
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
        phase = 0; fill = 0f; lastMap = null; lastRoute = null; lastContent = null; askedAt = -1L; buildTitle.end()
    }

    private fun pillText(map: MapLoadUi?, day: Int?): String = when {
        map != null && day != null -> Txt.s(Res.string.wait_title_day, day)
        map != null -> map.title
        else -> Txt.s(Res.string.wait_title_route)
    }

    /** The flow's box: maps (with their join) → route, a piece each, never back, the rows only forward (rules 4, 5). */
    private fun flowWindow(map: MapLoadUi?, route: RouteWaitUi?, day: Int?, on: Boolean): WaitWindowUi {
        // rule 4: the map part is done only when its window is gone – everything joined (MapWait ends only then); the join
        // counts to „Karte laden“ (owner), so its tick waits for it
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
        // one piece per row – how long the maps take beside the route nobody knows, so no share of one bar is made up for them
        // (captain 2026-12-26): the maps' piece is their one bar (Chriss 2026-12-27), a route that measures nothing runs calmly
        val part = if (phase == 0) map?.let { it.percent / 100f } else route?.pieceFill?.takeIf { it >= 0f }
        fill = maxOf(fill, if (allDone) 1f else (phase + (part ?: 0f)) / 2)
        val paused = map?.paused == true
        // the server builds an area: the route flow says so like the map window (owner) – a day too (16:51), its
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
        return WaitWindowUi(WaitSign.MAP, title, (fill * 100).toInt(), if (built) emptyList() else steps, line, paused = paused,
            pieces = 2, piecesDone = if (allDone) 2 else phase, pieceFill = if (allDone || paused || part != null) fill else -1f,
            // the map window's sentences as they are: the rest in the background, then the build notice (server builds an area)
            note = if (built) map?.buildText else
                listOfNotNull(if (multiDay) MapLoadUi.MULTIDAY_TEXT else null, map?.buildNote).joinToString(" ").ifEmpty { null },
            count = map?.count?.takeIf { !allDone }, hint = mapWin?.hint, mobileLine = mapWin?.mobileLine,
            // the time left at the bar's right end (owner, Fassung C): the map part's, then the route's estimate
            barLabel = (if (map != null) map.barLabel else route?.barLabel)?.takeIf { !allDone },
            loads = WaitLoads.MAPS, loading = map != null, busy = map?.drawing == true)
    }

    /** The two rows of every map wait in the box (owner): „Karte laden · Route berechnen“. */
    private fun twoRows() = listOf(Txt.s(Res.string.wait_step_load_map), Txt.s(Res.string.wait_step_route))

    /**
     * A map alone (a place, the first map, routing data): its own window, its rows „Karte laden“ – running until everything is
     * joined (the window is gone then) – and „Route berechnen“ once a run was seen in this wait; a failure keeps its face.
     */
    private fun mapWindow(m: MapLoadUi): WaitWindowUi {
        if (m.firstMap) return FirstMapWhy.window(m).let { w -> if (m.kind == MapLoadUi.Kind.FAILED) w else w.copy(title = buildTitle.of(m)) }
        val w = m.window
        val title = buildTitle.of(m)
        // the server builds the area: title, one text, the bar – no step rows (owner, nachher2)
        if (m.kind == MapLoadUi.Kind.FAILED || m.newBuild) return w
        val rows = twoRows().take(if (sawRoute) 2 else 1)
        return w.copy(title = title,
            steps = rows.mapIndexed { i, label -> WaitStep(label, if (i == 0) WaitStepState.NOW else WaitStepState.LATER) })
    }

    companion object {
        /** No sign goes again sooner (rule 2). */
        const val MIN_SHOW_MS = 1_000L
        /** A run that follows the last within this long is the same wait (rule 3); the box's last picture stands this long. */
        const val GAP_MS = 1_500L
        /** A route's box after its run: it stands this long more (a new run soon after keeps it), then goes – the route is done. */
        const val ROUTE_HOLD_MS = 600L
        /** The box waits this long at most for the map server's first answer (rule 6; captain: 3 s – longer without any sign is too long). */
        const val ANSWER_MS = 3_000L
    }
}
