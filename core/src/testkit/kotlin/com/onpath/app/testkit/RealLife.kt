package com.onpath.app.testkit

import com.onpath.app.cells.CellState
import com.onpath.app.data.Geo
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RoutingException
import com.onpath.strings.*
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

/**
 * Test fakes as bad as real life (test review 2026-12-05 „Tests auf das Wesentliche“ (b), Chriss: first the fakes, then flow 1):
 * a router with ONE lock that needs time per km, a position that is only the network's (±200 m, never a GPS fix), maps that
 * take minutes to build and seconds to join. All on one [VirtualClock] – nothing waits for real longer than [realMsPerStep]
 * per router step. Off by default: a test switches it on with `RealLife()` and hands [router] / [location] / [maps] to its ports;
 * every existing test keeps its fast, well-behaved fakes.
 */
class RealLife(
    /** Router: virtual ms of search per km of straight line (the S10 needed ~4 min for 280 km ≈ 860 ms/km). */
    msPerKm: Long = 860,
    /** Router: a cancel ends the search only after this long (BRouter's terminate() is seen between two search rounds). */
    cancelMs: Long = 200,
) {
    val clock = VirtualClock()
    val router = FakeRoutingEngine().apply { realLife(clock, msPerKm = msPerKm, cancelMs = cancelMs) }
    val location = NetworkOnlyLocation(clock)
    val maps = SlowMaps(clock)
}

/** Virtual milliseconds, advanced by the fakes (the router while it searches) or by the test ([advance]). Thread-safe. */
class VirtualClock {
    private val ms = AtomicLong(0)
    val now: Long get() = ms.get()
    fun advance(byMs: Long): Long = ms.addAndGet(byMs.coerceAtLeast(0))
}

/**
 * What the real router did with one request in [FakeRoutingEngine.realLife] mode: when it came ([arrivedMs]), when it got the
 * router ([startedMs], null = never), when it ended and how ([endedMs], [outcome]: "ok", "busy", "cancelled", "failed: …").
 * [waitedMs] = the time it stood at the router's door – what the user feels before „Route wird berechnet“ moves.
 */
data class RouterVisit(val call: FakeRoutingEngine.Call, val background: Boolean, val km: Double, val arrivedMs: Long,
                       val startedMs: Long?, val endedMs: Long, val outcome: String) {
    val waitedMs: Long get() = (startedMs ?: endedMs) - arrivedMs
}

/** The router's real failure kinds, as BRouterEngine says them (RoutingException.Kind reads the same texts). */
enum class RouterFailure { NO_WAY, NOT_MAPPED, NO_DATA, MEMORY, TOO_LONG, UNEXPECTED, ENGINE, BUSY, TIMEOUT }

/** The exception BRouterEngine throws for [f] (its texts, so Kind / isNoRoute read them as on a phone). */
fun RouterFailure.exception(activity: Activity): RoutingException = when (this) {
    RouterFailure.NO_WAY -> RoutingException(Txt.s(Res.string.plan_err_no_route_for, activity.label))
    RouterFailure.NOT_MAPPED -> RoutingException(Txt.s(Res.string.plan_err_not_mapped,
        Txt.s(Res.string.plan_err_start_point), 1000, activity.label))
    RouterFailure.NO_DATA -> RoutingException(Txt.s(Res.string.plan_err_no_data))
    RouterFailure.MEMORY -> RoutingException(Txt.s(Res.string.plan_err_memory))
    RouterFailure.TOO_LONG -> RoutingException(Txt.s(Res.string.plan_err_too_long))
    RouterFailure.UNEXPECTED -> RoutingException(Txt.s(Res.string.plan_err_unexpected))
    RouterFailure.ENGINE -> RoutingException(Txt.s(Res.string.plan_err_engine))
    RouterFailure.BUSY -> RoutingException(Txt.s(Res.string.plan_err_busy), timedOut = true)
    RouterFailure.TIMEOUT -> RoutingException(Txt.s(Res.string.plan_err_timeout, 90), timedOut = true)
}

/** Kilometres of straight line through [waypoints] (what the fake's search time is counted on). */
internal fun straightKm(waypoints: List<GeoPoint>): Double = waypoints.zipWithNext().sumOf { (a, b) -> Geo.distance(a, b) } / 1000.0

/** The background flag of [limits] (null limits = a user request, as BRouterEngine reads it). */
internal fun RouteLimits?.isBackground(): Boolean = this?.background == true

/**
 * A position as a phone indoors gives it (test review flow 2: „drinnen, nur WLAN-Position, Ziel setzen“): only the network
 * provider, accuracy about ±200 m, never a GPS fix ([gpsFix] stays false). [fix] null = no position yet. The test moves it
 * with [at]; [history] keeps what was given, on the [clock].
 */
class NetworkOnlyLocation(private val clock: VirtualClock) {
    data class Fix(val lat: Double, val lon: Double, val accuracyM: Float, val provider: String, val atMs: Long)

    @Volatile var fix: Fix? = null
        private set
    /** Never: the point of this fake. */
    val gpsFix: Boolean get() = false
    val history: MutableList<Fix> = Collections.synchronizedList(ArrayList())

    /** The network says the phone is near [lat] / [lon] (within [accuracyM]). */
    fun at(lat: Double, lon: Double, accuracyM: Float = 200f): Fix =
        Fix(lat, lon, accuracyM, "network", clock.now).also { fix = it; history += it }
}

/**
 * Map areas as the doorman builds them (test review: „Karten, die Minuten zum Bauen brauchen“): an asked area is queued, then
 * building for [buildMs] (the steps a real build reports), then ready on the server; downloading takes [downloadMs] and joining
 * [joinMs] on the phone. At most [parallel] areas build at once, the rest wait in the queue – as the test server's 3–4 builds.
 * Everything on the [clock]; [state] answers the [CellState] the phone's code sees at that moment.
 */
class SlowMaps(private val clock: VirtualClock, val buildMs: Long = 8 * 60_000L, val downloadMs: Long = 20_000L,
               val joinMs: Long = 5_000L, val parallel: Int = 3) {
    private val asked = LinkedHashMap<String, Long>()

    /** The phone asks for [ids] now (an id asked before keeps its place). */
    @Synchronized fun request(ids: Collection<String>) { ids.forEach { asked.putIfAbsent(it, clock.now) } }

    /** When each asked area starts building: [parallel] slots, in asking order, each area on the first slot free. */
    @Synchronized private fun schedule(): Map<String, Long> {
        val free = LongArray(parallel)
        val out = LinkedHashMap<String, Long>()
        for ((id, at) in asked) {
            val k = free.indices.minByOrNull { free[it] }!!
            val start = maxOf(at, free[k])
            out[id] = start; free[k] = start + buildMs
        }
        return out
    }

    @Synchronized private fun buildStart(id: String): Long? = schedule()[id]

    /** The state of [id] at the clock's now, as MapCells reports it. */
    @Synchronized fun state(id: String): CellState {
        val start = buildStart(id) ?: return CellState.None
        val now = clock.now
        val built = start + buildMs
        return when {
            now < start -> CellState.Queued(schedule().values.count { it <= start } - parallel, ((built - now) / 1000).toInt())
            now < built -> {
                val p = (now - start).toDouble() / buildMs
                CellState.Building(STEPS[(p * STEPS.size).toInt().coerceIn(0, STEPS.lastIndex)], p, ((built - now) / 1000).toInt())
            }
            now < built + downloadMs -> CellState.Downloading(now - built, downloadMs)
            now < built + downloadMs + joinMs -> CellState.Installing
            else -> CellState.Ready("v1")
        }
    }

    /** Virtual ms until every asked area is ready on the phone (null: nothing asked). */
    @Synchronized fun allReadyAt(): Long? = asked.keys.maxOfOrNull { buildStart(it)!! + buildMs + downloadMs + joinMs }

    companion object {
        /** The steps a real build reports (doorman status, 05.12. New York → Boston). */
        val STEPS = listOf("download", "cut", "base", "terrain", "overlays", "pois", "addresses", "suggest", "upload")
    }
}
