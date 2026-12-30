package com.onpath.app.recording

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import com.onpath.app.data.Prefs
import com.onpath.app.debug.Problems
import com.onpath.app.domain.tour.BatteryEstimate
import com.onpath.app.domain.tour.BatterySave
import com.onpath.app.domain.tour.BatteryWarnings
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The battery during a navigated tour (owner, R-10): while a tour follows a route, every battery change goes
 * into a [BatteryEstimate] (a receiver of ACTION_BATTERY_CHANGED – Android sends it at each 1 % step); the estimate's state
 * is [now]. Outside a navigated tour nothing is registered. [question] = the warning that waits for its answer
 * ([BatteryWarnings]); when it opens, [BatteryNote] tells a phone in the pocket. Never throws: a failure leaves the tour as it is, reported.
 */
object BatteryWatch {
    /** What the question needs: the tour, the level now and the use per hour (null = no estimate yet). */
    data class Now(val tourId: Long?, val level: Int?, val usePerHour: Double?, val charging: Boolean = false)

    private val _now = MutableStateFlow(Now(null, null, null))
    val now: StateFlow<Now> = _now

    /** The open battery warning of the running tour; [toGoS] null = the time to go is not known, [saving] = „Akku sparen“ is on. */
    data class Question(val tourId: Long, val stage: BatteryWarnings.Stage, val level: Int, val toGoS: Double?, val saving: Boolean)

    private val _question = MutableStateFlow<Question?>(null)
    val question: StateFlow<Question?> = _question
    // [warnings], [kept] and [warnedTour] are touched on the main thread only, so they need no lock: [look] runs in [attach]'s
    // Dispatchers.Main scope, [answer] and [setSaving] in a click or a manifest receiver's onReceive.
    private var warnings = BatteryWarnings()
    private var kept = BatteryWarnings.State()
    private var warnedTour: Long? = null
    private var app: Context? = null

    /** The warning of [tour] is read ([saveOff] = „Sparen ausschalten“: saving goes off for this tour, the same as the switch in ⚙). Twice does no harm. */
    @androidx.annotation.MainThread
    fun answer(tour: Long, saveOff: Boolean) {
        val app = app ?: return
        if (tour != BatterySave.runningTour && tour != BatterySave.mark) { BatteryNote.clear(app); return } // an old tour's notification
        take(tour)
        if (saveOff) { store(null); warnings.switched(false) }
        warnings.answer()
        keep()
        close(app)
        Problems.trace("battery", "Battery warning answered${if (saveOff) ": saving off" else ""}")
    }

    /** One look at the tour and the battery: opens, updates or closes the warning; saving goes on with it. */
    private fun look(app: Context, n: Now, s: RecState?, mark: Long?) {
        try {
            val tour = n.tourId?.takeIf { s?.tourId == it }
            if (tour == null) { close(app); return }
            take(tour)
            val toGoS = s?.time?.toGoS
            val step = warnings.update(n.level, n.charging, n.usePerHour, toGoS, BatterySave.effective(mark, tour), arrived = s?.arrived == true)
            step.save?.let { store(if (it) tour else null) }
            keep()
            val stage = warnings.open
            if (stage == null || n.level == null) { close(app); return }
            val q = Question(tour, stage, n.level, toGoS, BatterySave.effective(BatterySave.mark, tour))
            _question.value = q
            if (step.opened == null) return
            Problems.trace("battery", "Battery warning (${step.opened}): ${n.level} %, ${n.usePerHour?.let { "%.1f".format(java.util.Locale.ROOT, it) } ?: "assumed"} %/h, ${toGoS?.let { "${(it / 60).toInt()} min to go" } ?: "time to go not known"}")
            BatteryNote.show(app, q)
        } catch (e: Exception) {
            Problems.warn("battery", "Battery warning skipped", e)
        }
    }

    /** The warnings of [tour], as stored when it is another one than before (a restart, a new tour). */
    private fun take(tour: Long) {
        if (tour == warnedTour) return
        warnedTour = tour
        kept = prefs?.batteryWarnings(tour) ?: BatteryWarnings.State()
        warnings = BatteryWarnings(kept)
    }

    /** Stores what the tour keeps, when it changed. */
    private fun keep() {
        val tour = warnedTour ?: return
        if (warnings.state == kept) return
        kept = warnings.state
        try { prefs?.setBatteryWarnings(tour, kept) } catch (e: Exception) { Problems.warn("battery", "Battery warnings not stored", e) }
    }

    private fun close(app: Context) {
        if (_question.value == null) return
        _question.value = null
        BatteryNote.clear(app)
    }

    /** „Akku sparen“'s mark ([com.onpath.app.domain.tour.BatterySave.mark]) for the screens. */
    private val _saveMark = MutableStateFlow<Long?>(null)
    val saveMark: StateFlow<Long?> = _saveMark
    private var prefs: Prefs? = null

    /** The switch by hand: for the running tour, or the next one (owner). Off on a tour = it does not come on by itself again there. */
    @androidx.annotation.MainThread
    fun setSaving(on: Boolean) {
        val running = BatterySave.runningTour
        store(BatterySave.switchTo(on, running))
        if (running != null && running == warnedTour) { warnings.switched(on); keep() }
    }

    private fun store(mark: Long?) {
        BatterySave.mark = mark
        _saveMark.value = mark
        try { prefs?.batterySaveMark = mark } catch (e: Exception) { Problems.warn("battery", "Akku sparen not stored", e) }
        Problems.trace("battery", "Akku sparen: ${mark?.let { if (it == com.onpath.app.domain.tour.BatterySave.NEXT) "next tour" else "tour $it" } ?: "off"}")
    }

    private var estimate = BatteryEstimate()
    private var receiver: BroadcastReceiver? = null
    /** The level last written to the event trace (one line per 1 % step). */
    private var tracedPct = -1
    private var tracedPlugged = false

    fun attach(app: Context) {
        this.app = app
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CoroutineExceptionHandler { _, e ->
            Problems.warn("battery", "Battery estimate: the tour is not followed any more", e)
        })
        // „Akku sparen“ holds for one tour (owner): stored mark; the running tour binds and ends it – the
        // app's first, empty state is no end (a restart mid-tour finds the same id, R-07)
        try { prefs = Prefs(app); BatterySave.mark = prefs?.batterySaveMark } catch (e: Exception) { Problems.warn("battery", "Akku sparen not read; off", e) }
        _saveMark.value = BatterySave.mark
        var prev: Long? = null
        scope.launch { RecordingService.state.map { it?.tourId }.distinctUntilChanged().collect { now ->
            BatterySave.runningTour = now
            val m = BatterySave.mark
            val next = BatterySave.afterTourChange(m, prev, now)
            if (next != m) store(next)
            prev = now
        } }
        scope.launch {
            RecordingService.state.map { s -> s?.takeIf { it.nav != null }?.tourId }.distinctUntilChanged().collect { tour ->
                stop(app)
                if (tour != null) start(app, tour)
            }
        }
        scope.launch {
            combine(_now, RecordingService.state, _saveMark) { n, s, m -> Triple(n, s, m) }.collect { (n, s, m) -> look(app, n, s, m) }
        }
    }

    private fun start(app: Context, tour: Long) {
        estimate = BatteryEstimate()
        tracedPct = -1
        _now.value = Now(tour, null, null)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) = read(i, tour)
        }
        try {
            // the sticky broadcast answers at once with the level now; then one call per change
            read(app.registerReceiver(r, IntentFilter(Intent.ACTION_BATTERY_CHANGED)), tour)
            receiver = r
        } catch (e: Exception) {
            Problems.warn("battery", "Battery level not readable – no estimate for this tour", e)
        }
    }

    private fun stop(app: Context) {
        receiver?.let { r -> try { app.unregisterReceiver(r) } catch (e: Exception) { Problems.warn("battery", "Battery receiver not removed", e) } }
        receiver = null
        _now.value = Now(null, null, null)
    }

    internal fun read(i: Intent?, tour: Long) {
        try {
            val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level < 0 || scale <= 0) return
            val plugged = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val pct = level * 100 / scale
            estimate.level(SystemClock.elapsedRealtime(), pct, charging = plugged)
            if (pct != tracedPct || plugged != tracedPlugged) {
                tracedPct = pct; tracedPlugged = plugged
                Problems.trace("battery", "Battery $pct %${if (plugged) ", charging" else ""}")
            }
            _now.value = Now(tour, estimate.level, estimate.usePerHour(), charging = plugged)
        } catch (e: Exception) {
            Problems.warn("battery", "Battery reading skipped", e)
        }
    }
}
