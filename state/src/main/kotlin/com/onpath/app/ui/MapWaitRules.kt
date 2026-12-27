package com.onpath.app.ui

import com.onpath.app.cells.CellId
import com.onpath.app.cells.CellJob
import com.onpath.app.cells.CellState
import com.onpath.app.cells.CellWhy
import com.onpath.app.domain.LoadStep
import com.onpath.app.domain.TimeLeft
import com.onpath.app.domain.WaitStep
import com.onpath.app.domain.WaitStepState
import com.onpath.app.domain.WaitSteps
import com.onpath.app.ui.progress.WaitLoads
import com.onpath.app.ui.progress.WaitSign
import com.onpath.app.ui.progress.WaitWindowUi
import com.onpath.strings.*

/**
 * The wait window while the user waits for the map of a place (owner „ich muss warten“): the first map
 * of their area, a point set / searched / tapped where there is no detailed map, a route computed while the visible map
 * has none ([MapLoadWait]), routing data. One frame: "Karte für deine Gegend", ONE bar 0–100 over all steps with its
 * number – each step its learned share ([StepShares]), never back, never standing ([OneBar]) –, at most 3 step rows
 * „vorbereitet · lädt Karte + Routendaten · einfügen“ (missing routing data is part of the loading step, never a 4th
 * row), the time left once it can be estimated, Cancel. Closes by itself only when everything is there; Cancel hides it, the
 * loading goes on (owner). Background loads (the map for here when the app opens, route corridor, on tour, newer versions)
 * show a small sign instead (Plan: top right, [MapBackground]).
 */
data class MapLoadUi(
    /** What happens: the running step (PREPARING / LOADING / FINISHING) or why it waits / failed. */
    val kind: Kind,
    /** 0..100 over all steps by their learned time ([OneBar]), for the time left – never drawn: the bar shows [loaded]. 100 = everything is there. */
    val percent: Int,
    /** Estimated seconds left; null = not estimable yet (no line). */
    val secondsLeft: Int?,
    /** Failure: plain reason. */
    val reason: String? = null,
    val retryable: Boolean = false,
    /** How many regions (map cells – never called that on screen) the window waits for; 0 = only routing data. */
    val regions: Int = 1,
    /** How much all of it is, region packages and routing data too ([LoadAmount]); null = nothing to say. */
    val amount: LoadAmount? = null,
    /** Routing data loads too: part of the loading step („lädt Karte + Routendaten“). */
    val routing: Boolean = false,
    /** Of [regions]: already on the phone. */
    val regionsDone: Int = 0,
    /** The step the wait is in when it pauses (offline, Wi-Fi) – its rows stay where they were; null = by [kind]. */
    val at: LoadStep? = null,
    /** The running step is past its own estimate ([OneBar.late]): "dauert etwas länger…" instead of a frozen number. */
    val late: Boolean = false,
    /** The wait is for the user's own area (first map, own position); false = a searched / set / tapped place (owner: Madrid is not „deine Gegend“). */
    val here: Boolean = true,
    /** The phone's very first map: the window comes up as a sheet that says why OnPath loads it and what is sent ([com.onpath.app.ui.progress.FirstMapWhy]); „OK“ closes it, „Abbrechen“ stops the load. */
    val firstMap: Boolean = false,
    /** A place's map nothing else needs: the window has „Abbrechen“ too ([MapLoadWait.stoppable]). */
    val stoppable: Boolean = false,
    /** The server builds the map for this place first (queued / building): the window says so (owner, Hinweistext 12). */
    val building: Boolean = false,
    /** A day of a multi-day trip: the other days' maps follow in the background (MD-11, owner) – its own line says so. */
    val multiDay: Boolean = false,
    /** Of [regions]: could not be loaded – neither done nor counted ([count]). */
    val failed: Int = 0,
    /** With several areas: the steps finished for all of them (a batch is joined while more load); null = those before [step]. */
    val done: Set<LoadStep>? = null,
    /** Loads over mobile data now: the window says so and leads to the setting (owner). */
    val mobile: Boolean = false,
    /** The areas lie along a route („Karten entlang der Route“, owner). */
    val route: Boolean = false,
    /** Why a route waits (night answer, the owner chooses the sentence); shown while its maps load. */
    val why: String? = null,
    /** Map areas are missing (a place, a point, a tap, a route, the first map at the start), not only routing data: the box comes without the pill before it ([com.onpath.app.ui.progress.WaitForm]). */
    val asked: Boolean = false,
    /** Of [regions]: the server still builds them (queued / building) – the build notice counts them (owner, wording B). */
    val buildingAreas: Int = 0,
    /** The server's time left for the last of [buildingAreas] (seconds); null = not said for each of them – „ein paar Minuten“. */
    val buildEtaS: Int? = null,
    /**
     * Why the server holds the areas in its queue (the doorman's `wait`, map-hosting.md): "hour", "day", "off" – of
     * several the longest hold (off > day > hour); null = no limit holds them. "day" / "off" pause the window ([serverHold]).
     */
    val serverWait: String? = null,
    /** When that limit makes room (the doorman's `retry_at`, epoch ms; of several the latest); null = not known. */
    val retryAtMs: Long? = null,
    /** The phone's offset from UTC at [retryAtMs] (minutes): its local clock time in [serverHold]. */
    val retryZoneMin: Int = 0,
    /** No open area has the map server's answer yet: whether it builds them is not known – the box waits for it ([com.onpath.app.ui.progress.OneWait.ANSWER_MS]). */
    val unanswered: Boolean = false,
    /** What the bar showed at most in this wait: it never goes back when more loads join in. */
    val loadedMin: Int = 0,
) {
    /**
     * The bar: the megabytes here of all, as its line says them ([count]) – measured, never moved by time.
     * Null = nothing is measured: the server prepares, or all bytes are here and are joined in – the calm bar runs. 100 only at the end.
     */
    val loaded: Int? get() = when {
        percent >= 100 -> 100
        amount == null || amount.got <= 0 || amount.exact && amount.got >= amount.known -> null
        else -> amount.percent?.coerceAtLeast(loadedMin)
    }

    /**
     * A limit of the map server holds the areas and no build can start (the doorman's `wait` "day" / "off", Chriss
     * 17:27–17:32): the paused window – grey bar, his words as its line; null = none holds them (at "hour" the
     * build window with the server's time). Only while the wait runs: offline, Wi-Fi, a server error, a failure say theirs.
     */
    val serverHold: String? get() = if (kind == Kind.PREPARING || kind == Kind.LOADING || kind == Kind.FINISHING)
        serverHoldOf(serverWait, retryAtMs, retryZoneMin) else null

    /**
     * FINISHING: everything is downloaded and is joined into the map / written into the routing file. SERVER: online, the
     * map server is busy or failed – retried by itself, [reason] says it („Der Kartenserver ist ausgelastet …“).
     */
    enum class Kind { PREPARING, LOADING, FINISHING, OFFLINE, SERVER, WIFI, FAILED }

    val title: String get() = when {
        kind == Kind.FAILED && regionsDone > 0 && failed > 0 -> Txt.p(Res.plurals.maps_areas_failed_of, failed, failed, regions)
        kind == Kind.FAILED -> Txt.s(if (here) Res.string.maps_load_failed else Res.string.maps_load_failed_place)
        route && regions > 1 -> Txt.s(Res.string.wait_title_map_route)
        regions == 0 -> Txt.s(Res.string.wait_title_routing)
        else -> Txt.s(if (here) Res.string.wait_title_map else Res.string.wait_title_map_place)
    }

    /** Offline / waiting for Wi-Fi: the bar stands grey and the line says why. */
    val paused: Boolean get() = kind == Kind.OFFLINE || kind == Kind.WIFI || kind == Kind.SERVER || serverHold != null

    /** The running step (the step rows' ● and where the bar's part ends). */
    val step: LoadStep get() = at ?: when (kind) {
        Kind.PREPARING -> LoadStep.PREPARE
        Kind.FINISHING -> LoadStep.JOIN
        else -> LoadStep.DOWNLOAD
    }

    /** The line under the bar: why it waits / what failed / „dauert etwas länger…“ – never the time left ([barLabel]). */
    val line: String? get() = serverHold ?: when (kind) {
        Kind.OFFLINE -> OFFLINE_TEXT
        Kind.SERVER -> reason
        Kind.WIFI -> WIFI_TEXT
        Kind.FAILED -> reason
        else -> if (late) TimeLeft.LATE else null
    }

    /**
     * The seconds the bar's label says (owner, Fassung C): while the wait runs – the countdown of the whole
     * wait ([secondsLeft]); before it, while the server builds, the server's own time for the build ([buildEtaS]).
     * Null = none (paused, failed, not estimable, past it).
     */
    val barSeconds: Int? get() = when {
        kind != Kind.PREPARING && kind != Kind.LOADING && kind != Kind.FINISHING || paused -> null
        else -> barSecondsOf(secondsLeft, newBuild, buildEtaS, late)
    }

    /** „Noch ca. 7 Min.“ beside the title – the only running number of the window ([barSeconds]); while the server builds always a word ([TimeLeft.buildLabel]). */
    val barLabel: String? get() = barLabelOf(barSeconds, newBuild, late)

    /**
     * The step rows: „vorbereitet · lädt Karte + Routendaten · einfügen“ (routing data only: „lädt Routendaten ·
     * einfügen“) – never more than 3 ([WaitSteps]).
     */
    val steps: List<WaitStep> get() {
        val load = when {
            regions == 0 -> Txt.s(Res.string.wait_step_loading_routing)
            routing -> Txt.s(Res.string.wait_step_loading_map_routing)
            else -> Txt.s(Res.string.wait_step_loading_map)
        }
        val now = step
        fun past(s: LoadStep) = done?.contains(s) ?: (now > s)
        fun label(s: LoadStep): Pair<String, String?> = when (s) {
            LoadStep.PREPARE -> (if (now == s) LoadPhase.PREPARING.text else if (past(s)) Txt.s(Res.string.wait_step_prepared)
                else Txt.s(Res.string.wait_step_prepare)) to null
            LoadStep.DOWNLOAD -> if (now == s) load to LoadPhase.LOADING.text
                else (if (past(s)) Txt.s(Res.string.wait_step_loaded) else Txt.s(Res.string.wait_step_load)) to null
            LoadStep.JOIN -> (if (now == s) LoadPhase.FINISHING.text else Txt.s(Res.string.wait_step_join)) to null
        }
        val all = if (regions == 0) listOf(LoadStep.DOWNLOAD, LoadStep.JOIN) else LoadStep.entries
        val rows = WaitSteps.of(all.map(::label), all.indexOf(now))
        // a row before the running one is never empty (owner's variant A: „fast fertig“ showed ○ ○ ●)
        return if (done == null) rows else rows.mapIndexed { i, r ->
            if (all[i] == now) r else r.copy(state = if (all[i] < now || past(all[i])) WaitStepState.DONE else WaitStepState.LATER) }
    }

    /** „290 von 470 MB“, never the areas beside it; a size not known yet: [LoadAmount]. */
    val count: String? get() = if (kind == Kind.FAILED) null else amount?.text

    /** What loads, for the window's „Warum …?“; null = nothing does (failed). */
    val loads: WaitLoads? get() = when {
        kind == Kind.FAILED -> null
        regions == 0 -> WaitLoads.ROUTING
        multiDay || route && regions > 1 -> WaitLoads.MAPS
        else -> WaitLoads.MAP
    }

    /** The window's look ([WaitWindowView]). */
    val window: WaitWindowUi get() = WaitWindowUi(
        when (kind) { Kind.FAILED -> WaitSign.FAILED; Kind.OFFLINE -> WaitSign.OFFLINE; else -> WaitSign.MAP },
        // while the server builds: title, the one text, the bar, how much it is – no step rows (owner)
        if (newBuild) BUILD_TITLE else title, loaded ?: loadedMin, if (kind == Kind.FAILED || newBuild) emptyList() else steps, line.takeIf { !newBuild }, paused = paused,
        bar = kind != Kind.FAILED,
        note = if (newBuild) buildText else listOfNotNull(if (multiDay && kind != Kind.FAILED) MULTIDAY_TEXT else null, buildNote,
            why?.takeIf { route && regions > 1 && !multiDay && kind != Kind.FAILED && !paused })
            .joinToString(" ").ifEmpty { null }, count = count,
        hint = if (kind != Kind.FAILED && regions > 1 && failed > 0) Txt.p(Res.plurals.maps_areas_failed, failed, failed) else null,
        mobileLine = if (mobile && (kind == Kind.PREPARING || kind == Kind.LOADING || kind == Kind.FINISHING)) Txt.s(Res.string.maps_on_mobile_now) else null,
        barLabel = barLabel, loads = loads, pieces = if (loaded == null && !paused) 1 else 0, pieceFill = -1f)

    /**
     * The build notice from the first picture, in every running step (owner „das weiß man doch vorher“): one
     * area – the sentence of the single map; several – „Für 1 von 4 Kartenbereichen … ein paar Minuten“ (the time at the bar).
     */
    val buildNote: String? get() = if (!building || paused || kind == Kind.FAILED) null else buildNoteOf(regions, buildingAreas)

    /**
     * The server builds at least one area now (queued / building – an area only refreshed is „ready“ and served at once,
     * never this): the window says so in its own title and one text (owner, picture nachher2).
     * The route flow shows the same window, a day included ([com.onpath.app.ui.progress.OneWait], owner).
     */
    val newBuild: Boolean get() = buildNote != null

    /** [newBuild]'s one sentence – the same while the time left falls or rises; the time stands at the bar ([barLabel]). */
    val buildText: String? get() = if (newBuild) BUILD_NEW_TEXT else null

    companion object {
        /** The doorman's `wait` reasons, the longest hold first ([serverWait]). */
        private val SERVER_WAITS = listOf("off", "day", "hour")

        /**
         * [serverWait] and [retryAtMs] of the areas a limit holds (each its doorman `wait` and `retry_at`, epoch ms): the
         * longest hold (off > day > hour), of it the latest time – the app's MapWait and the planner's WebWait alike.
         */
        fun serverWaitOf(held: List<Pair<String, Long?>>): Pair<String?, Long?> {
            val wait = SERVER_WAITS.firstOrNull { w -> held.any { it.first == w } } ?: held.firstOrNull()?.first
            return wait to held.filter { it.first == wait }.mapNotNull { it.second }.maxOrNull()
        }

        /** The doorman's `wait` reasons no build starts at ([serverHold]): the window pauses, its bar stands. */
        fun holds(wait: String?): Boolean = wait == "day" || wait == "off"

        /** [barSeconds] of a wait that runs: the countdown [left], before it the server's own time while it builds; none past it. The planner asks it too (WebWait). */
        fun barSecondsOf(left: Int?, building: Boolean, buildEtaS: Int?, late: Boolean): Int? =
            if (late) null else left ?: buildEtaS?.takeIf { building && it > 0 }

        /** [barLabel] for these [seconds]: while the server builds always a word. The planner asks it too (WebWait). */
        fun barLabelOf(seconds: Int?, building: Boolean, late: Boolean): String? =
            if (building) TimeLeft.buildLabel(seconds, late) else seconds?.let(TimeLeft::barLabel)

        /**
         * [serverHold]'s words – the planner's WebWait says the same: "day" „Kartenserver hat sein Tageslimit erreicht –
         * weiter ab 9:14 Uhr. …“ with [retryAtMs]'s clock time at [zoneMin] (the device's UTC offset then, minutes; on a later
         * day the time only), "off" (or "day" without a time) „Neue Gebiete werden gerade nicht gebaut – …“; else null.
         */
        fun serverHoldOf(wait: String?, retryAtMs: Long?, zoneMin: Int): String? = when {
            wait == "day" && retryAtMs != null -> Txt.s(Res.string.maps_server_day_limit, clockOf(retryAtMs, zoneMin))
            holds(wait) -> Txt.s(Res.string.maps_server_builds_off)
            else -> null
        }

        /** „9:14“: [ms]'s local clock time (H:mm, the minute begun – like the 429 quota's time) at [zoneMin] minutes from UTC. */
        fun clockOf(ms: Long, zoneMin: Int): String {
            val m = ((ms / 60_000L + zoneMin) % 1440 + 1440) % 1440
            return "${m / 60}:${(m % 60).toString().padStart(2, '0')}"
        }

        /**
         * „Das dauert einmalig ein paar Minuten, danach geht das Laden für alle wesentlich schneller.“ – never a number (owner, Fassung C:
         * the time left stands at the bar's right end, [barLabel]); the planner's WebWait says the same.
         */
        val BUILD_NEW_TEXT: String get() = Txt.s(Res.string.maps_build_new_few)
        /** „Detailkarten für diese Gegend“ */
        val BUILD_TITLE: String get() = Txt.s(Res.string.maps_build_new_title)
        /** [buildNote]'s words – no time in them (owner, Fassung C: the time stands at the bar). */
        fun buildNoteOf(regions: Int, buildingAreas: Int): String =
            if (regions <= 1) BUILD_TEXT else Txt.s(Res.string.maps_build_areas_few, buildingAreas.coerceIn(1, regions), regions)
        val OFFLINE_TEXT: String get() = Txt.s(Res.string.maps_offline_text)
        val WIFI_TEXT: String get() = Txt.s(Res.string.maps_wifi_text)
        /** „Für diese Gegend gibt es noch keine OnPath-Karte. Das Erstellen dauert ein paar Minuten.“ */
        val BUILD_TEXT: String get() = Txt.s(Res.string.maps_here_ask_detail)
        /** „Die übrigen Karten laden, während du weitermachst.“ (MD-11, owner) */
        val MULTIDAY_TEXT: String get() = Txt.s(Res.string.multiday_maps_rest)
        /** One-time load over mobile data while "Maps only on Wi-Fi" waits (window and question box; setting unchanged). */
        val LOAD_ON_MOBILE: String get() = Txt.s(Res.string.maps_load_on_mobile)
    }
}

/** Sizes of map regions for the question before a tap's download, and for the windows. Pure. */
object MapLoads {
    /** "2 regions · 18 MB" (the tap question). */
    fun askText(regions: Int, amount: LoadAmount): String = Txt.p(Res.plurals.maps_ask_text, regions, regions, amount.text ?: "")

    /** Size of a region when the server has not said it yet – only for the bar's shares, never shown ([LoadAmount]). */
    const val ESTIMATED_REGION_BYTES = 9L * 1_048_576

    /** Known size of a region (installed, downloading, waiting for Wi-Fi), else null. */
    fun knownBytes(s: CellState?, installed: Long?): Long? = installed
        ?: (s as? CellState.Downloading)?.totalBytes?.takeIf { it > 0 }
        ?: (s as? CellState.WaitingForWifi)?.bytes
}

/**
 * When the user waits for a map job in the modal. Pure, unit-tested.
 *
 * Field bug (owner, fresh install): the location granted in the phone setup gave the first fix, the map for
 * here started loading (T3) and – the empty world map counting as "the view has no detailed map" – the modal opened
 * over the setup guide: the user had to wait inside the onboarding. The map for here (opening the app, the first start
 * too) loads in the background only; and no modal ever covers the phone setup.
 */
object MapLoadWait {
    /**
     * [job] opens / joins the modal: the user's own point / search / tap ([CellJob.own]), or a job loaded while the
     * visible map has no detailed map – but never the map for here ([CellWhy.HERE]: the user only opened the app).
     */
    fun waits(job: CellJob, viewWithoutDetail: Boolean): Boolean =
        job.own != null || (viewWithoutDetail && job.why != CellWhy.HERE)

    /**
     * „Abbrechen“ may stop [job]'s load: a searched or tapped place while no plan and no tour ([touring],
     * also one that waits for its maps to start) is there. A
     * route's maps are never stopped here – the way would run over a hole; there „OK“ is the way out.
     */
    fun stoppable(job: CellJob?, planned: Boolean, touring: Boolean): Boolean =
        job?.own != null && (job.why == CellWhy.SEARCHED || job.why == CellWhy.TAPPED) && !planned && !touring

    /** Of [job] the areas the modal waits for: at a point its own area, the neighbours come behind it; a route's all. */
    fun areas(job: CellJob, onPhone: (CellId) -> Boolean): Set<CellId> = job.own?.let { if (onPhone(it)) emptySet() else setOf(it) } ?: job.cells.toSet()

    /** The modal to show: none while the phone setup (welcome page / guide) is open – the map loads on behind it. */
    fun shown(ui: MapLoadUi?, setupOpen: Boolean): MapLoadUi? = if (setupOpen) null else ui
}
