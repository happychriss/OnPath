package com.onpath.app.testkit

import com.onpath.app.data.Geo
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouteResult
import com.onpath.app.routing.RoutingEngine
import com.onpath.app.routing.RoutingException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The routing engine of the JVM test kit (docs: backlog "Code audit 2026-11-12", (b) a harness for state holders):
 * a route is the straight way through the waypoints in order, a point every [stepM] metres, the length as walked –
 * the same request always gives the same line, so tests can compare lines. What a state holder needs to be tested
 * against is switchable per test:
 * - [calls] – every request in order (how often and for what was routed);
 * - [fail] – a request that finds no route (throws [RoutingException] with the text it returns);
 * - [hold] / [release] – requests wait inside the engine until released: "a route is still running while …";
 * - [detour] – a leg that is that much longer than the straight way (a bulge to its left);
 * - [gate] – every request goes through this [RouterGate] with the engine's own lock, as BRouter's do (rule 1: the user first).
 * Thread-safe; blocking like the real engine, so it runs on whatever executor the code under test routes on
 * ([ManualExecutor] for a fixed order).
 */
class FakeRoutingEngine(private val stepM: Double = 10.0) : RoutingEngine {
    data class Call(val waypoints: List<GeoPoint>, val activity: Activity, val sac: Int)

    val calls: MutableList<Call> = Collections.synchronizedList(ArrayList())
    /** Not null for a request = no route, with this message. */
    @Volatile var fail: (Call) -> String? = { null }
    /** Factor ≥ 1 for a leg (from, to). */
    @Volatile var detour: (GeoPoint, GeoPoint) -> Double = { _, _ -> 1.0 }

    /** Not null: every request runs through this gate with [lock], like BRouterEngine's. */
    @Volatile var gate: com.onpath.app.routing.RouterGate? = null
    private val lock = java.util.concurrent.locks.ReentrantLock()

    @Volatile private var held: CountDownLatch? = null
    /** Which requests [hold] holds (default: all). */
    @Volatile var holds: (Call) -> Boolean = { true }
    @Volatile private var waiting = CountDownLatch(0)

    /** From now on every request waits inside the engine until [release]. */
    fun hold() { held = CountDownLatch(1); waiting = CountDownLatch(1) }

    /** Lets the held requests (and all later ones) through. */
    fun release() { held?.countDown(); held = null }

    /** Waits until a request is held inside the engine (it has been counted in [calls]); false = none came in time. */
    fun awaitHeld(timeoutMs: Long = 10_000): Boolean = waiting.await(timeoutMs, TimeUnit.MILLISECONDS)

    override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
        route(waypoints, activity, sacLimit, RouteLimits(30_000))

    override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult =
        if (life != null) lifeRoute(waypoints, activity, sacLimit, limits)
        else gate?.run(limits, { ms -> if (ms == null) { lock.lock(); true } else lock.tryLock(ms, TimeUnit.MILLISECONDS) }, lock::unlock) {
            routeNow(waypoints, activity, sacLimit, limits)
        } ?: routeNow(waypoints, activity, sacLimit, limits)

    // ---------------- real life (RealLife, test review 2026-12-05): one lock, time per km, a cancel that takes time ----------------

    private class Life(val clock: VirtualClock, val msPerKm: Long, val cancelMs: Long, val stepMs: Long, val realMsPerStep: Long)
    @Volatile private var life: Life? = null
    /** Every request in real-life mode, in order of their end: when it came, got the router, ended (virtual ms). */
    val visits: MutableList<RouterVisit> = Collections.synchronizedList(ArrayList())
    /** Not null for a request = it fails with this real failure kind (after its search time). */
    @Volatile var failWith: (Call) -> RouterFailure? = { null }

    /**
     * From now on this engine behaves like BRouterEngine on a phone: ONE lock for all requests (through [gate] when set, as
     * the app's engine; without it the plain lock of BRouterEngine before rule 1 – a request with a time limit waits at most
     * that long, then BUSY); a search takes [msPerKm] virtual ms per km of straight line, in steps of [stepMs] (each step
     * advances [clock] and sleeps [realMsPerStep] real ms, so other threads come in between); a cancel is seen between two
     * steps and ends the search [cancelMs] later. Visits are logged in [visits]. [fail] / [failWith] / [detour] still apply.
     */
    fun realLife(clock: VirtualClock, msPerKm: Long = 860, cancelMs: Long = 200, stepMs: Long = 100, realMsPerStep: Long = 1) {
        life = Life(clock, msPerKm, cancelMs, stepMs, realMsPerStep)
    }

    private fun lifeRoute(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits?): RouteResult {
        val l = life!!
        val call = Call(waypoints.toList(), activity, sacLimit)
        val km = straightKm(waypoints)
        val arrived = l.clock.now
        var started: Long? = null
        // the end is read as the router is let go, not when this thread logs the visit: in between the next request may
        // already search and advance the clock (red under load, run 48398260586 – the search seemed to end 100 ms after
        // the user got the router)
        var ended: Long? = null
        val release: () -> Unit = { ended = l.clock.now; lock.unlock() }
        fun visit(outcome: String) { visits += RouterVisit(call, limits.isBackground(), km, arrived, started, ended ?: l.clock.now, outcome) }
        // the lock wait in virtual time: real ms waited are counted by whoever holds the lock (it advances the clock)
        val take: (Long?) -> Boolean = { ms -> if (ms == null) { lock.lock(); true } else lock.tryLock(ms * l.realMsPerStep / l.stepMs.coerceAtLeast(1) + 1, TimeUnit.MILLISECONDS) }
        val work: () -> RouteResult = {
            started = l.clock.now
            search(l, km, limits)
            failWith(call)?.let { calls += call; throw it.exception(activity) }
            routeNow(waypoints, activity, sacLimit, limits ?: RouteLimits(30_000))
        }
        try {
            val r = gate?.run(limits, take, release, work) ?: run {
                // BRouterEngine before rule 1: lock (no limit) or tryLock(limit) → BUSY, timed out
                if (!take(limits?.timeoutMs)) throw RoutingException(com.onpath.app.routing.RouterGate.busyText(), timedOut = true)
                try { work() } finally { release() }
            }
            visit("ok"); return r
        } catch (e: RoutingException) {
            visit(when (e.kind) { RoutingException.Kind.BUSY -> "busy"; RoutingException.Kind.CANCELLED -> "cancelled"; else -> "failed: ${e.kind}" })
            throw e
        }
    }

    /** The search itself: [km] × msPerKm virtual ms in steps; a cancel ends it cancelMs after it is seen. */
    private fun search(l: Life, km: Double, limits: RouteLimits?) {
        var left = (km * l.msPerKm).toLong()
        var stopIn = -1L
        while (left > 0) {
            val step = minOf(l.stepMs, left)
            l.clock.advance(step); left -= step
            if (l.realMsPerStep > 0) Thread.sleep(l.realMsPerStep)
            if (stopIn < 0 && limits?.cancel?.isCancelled == true) stopIn = l.cancelMs
            if (stopIn >= 0) { stopIn -= step; if (stopIn <= 0) throw RoutingException(com.onpath.app.routing.RouterRules.CANCELLED) }
        }
        if (limits?.cancel?.isCancelled == true) throw RoutingException(com.onpath.app.routing.RouterRules.CANCELLED)
    }

    private fun routeNow(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult {
        val call = Call(waypoints.toList(), activity, sacLimit)
        calls += call
        held?.takeIf { holds(call) }?.let { g ->
            waiting.countDown()
            if (gate == null) {
                if (!g.await(60, TimeUnit.SECONDS)) throw RoutingException("FakeRoutingEngine: held for a minute and never released")
            } else {
                // with a gate it searches like BRouter: a cancel ends the held request at once (terminate())
                val until = System.currentTimeMillis() + 60_000
                while (!g.await(10, TimeUnit.MILLISECONDS)) {
                    if (limits.cancel?.isCancelled == true) throw RoutingException(com.onpath.app.routing.RouterRules.CANCELLED)
                    if (System.currentTimeMillis() > until) throw RoutingException("FakeRoutingEngine: held for a minute and never released")
                }
            }
        }
        if (limits.cancel?.isCancelled == true) throw RoutingException("cancelled")
        fail(call)?.let { throw RoutingException(it) }
        if (waypoints.size < 2) throw RoutingException("FakeRoutingEngine: a route needs two points")
        val pts = ArrayList<GeoPoint>()
        for (i in 0 until waypoints.size - 1) {
            val a = waypoints[i]; val b = waypoints[i + 1]
            val f = detour(a, b)
            if (f > 1.0) {
                val k = kotlin.math.sqrt(f * f - 1) / 2
                val lonToLat = kotlin.math.cos(Math.toRadians(a.lat))
                val mid = GeoPoint((a.lat + b.lat) / 2 - (b.lon - a.lon) * k * lonToLat, (a.lon + b.lon) / 2 + (b.lat - a.lat) * k / lonToLat)
                straight(a, mid, pts); straight(mid, b, pts)
            } else straight(a, b, pts)
        }
        pts += waypoints.last()
        val d = Geo.length(pts)
        return RouteResult(pts, d, 0.0, 0.0, d / 1.2, matched = waypoints.toList())
    }

    private fun straight(a: GeoPoint, b: GeoPoint, out: MutableList<GeoPoint>) {
        val n = maxOf(1, (Geo.distance(a, b) / stepM).toInt())
        for (k in 0 until n) out += GeoPoint(a.lat + (b.lat - a.lat) * k / n, a.lon + (b.lon - a.lon) * k / n)
    }
}
