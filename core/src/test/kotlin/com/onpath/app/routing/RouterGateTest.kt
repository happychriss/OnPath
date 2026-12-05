package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock

/**
 * Rule 1 of "the route is not ready" (docs/team/items/2026-12-04-route-not-ready.md; S10 field case 0.18.19: the background
 * routing of an 877-km trip from the browser held the router, the user's route waited ~23 s): the user goes first at the
 * router ([RouterGate]). The engine here is the real gate with its own lock, a background search that runs until it is
 * cancelled (one 280-km leg took 4 minutes on the S10) and a user search that notes when it got the router.
 */
class RouterGateTest {
    private val a = GeoPoint(48.137, 11.575)
    private val b = GeoPoint(48.300, 11.400)
    private val c = GeoPoint(48.500, 11.200)

    private class Engine(val gate: RouterGate) : RoutingEngine {
        private val lock = ReentrantLock()
        /** A background leg in [slow] runs until cancelled (max 30 s); others answer at once. */
        @Volatile var slow: (List<GeoPoint>) -> Boolean = { true }
        val backgroundInside = CountDownLatch(1)
        @Volatile var userGotRouterNs = 0L
        /** A user request waits here while the test holds it. */
        @Volatile var userHold: CountDownLatch? = null
        val userInside = CountDownLatch(1)

        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int): RouteResult =
            route(waypoints, activity, sacLimit, RouteLimits(30_000))

        override fun route(waypoints: List<GeoPoint>, activity: Activity, sacLimit: Int, limits: RouteLimits): RouteResult =
            gate.run(limits, { ms -> if (ms == null) { lock.lock(); true } else lock.tryLock(ms, TimeUnit.MILLISECONDS) }, lock::unlock) {
                if (limits.background) {
                    if (slow(waypoints)) {
                        backgroundInside.countDown()
                        val until = System.currentTimeMillis() + 30_000
                        while (limits.cancel?.isCancelled != true && System.currentTimeMillis() < until) Thread.sleep(5)
                        if (limits.cancel?.isCancelled == true) throw RoutingException(RouterRules.CANCELLED)
                    }
                } else {
                    userGotRouterNs = System.nanoTime()
                    userInside.countDown()
                    userHold?.await(30, TimeUnit.SECONDS)
                }
                RouteResult(waypoints, 1000.0, 0.0, 0.0, 600.0, matched = waypoints)
            }
    }

    @Test fun aUserRouteStartsWithinOneSecondWhileALongBackgroundRunComputes() {
        val eng = Engine(RouterGate())
        val legs = LegCache()
        eng.slow = { it.first() == b } // leg ① → ② done at once, leg ② → ③ is the long one
        val bgCancel = RouteCancel()
        val bgOutcome = AtomicReference<Any?>()
        val bg = Thread {
            bgOutcome.set(try { Planner(eng.inBackground(), bgCancel, legs = legs).plan(listOf(a, b, c), Activity.BIKE_TOURING, 2) } catch (e: Exception) { e })
        }.apply { start() }
        assertTrue("the background run is routing", eng.backgroundInside.await(10, TimeUnit.SECONDS))

        val asked = System.nanoTime()
        eng.route(listOf(a, c), Activity.HIKE, 2, RouteLimits(30_000))
        val waitedMs = (eng.userGotRouterNs - asked) / 1_000_000
        assertTrue("the user's route got the router after $waitedMs ms", waitedMs <= 1_000)

        bg.join(10_000)
        assertFalse(bg.isAlive)
        // the background run stopped as for a cancel: no straight lines stored as a result, the finished leg kept
        val e = bgOutcome.get()
        assertTrue("background ended with $e", e is RoutingException && e.kind == RoutingException.Kind.CANCELLED)
        assertTrue(bgCancel.isCancelled)
        assertNotNull("the finished leg survives the cancel", legs.lookup(a, b, Activity.BIKE_TOURING, 2))
    }

    @Test fun backgroundNeverWaitsWhileAUserRouteRunsAndGivesWay() {
        val eng = Engine(RouterGate())
        eng.userHold = CountDownLatch(1)
        val user = Thread { eng.route(listOf(a, b), Activity.HIKE, 2, RouteLimits(30_000)) }.apply { start() }
        assertTrue(eng.userInside.await(10, TimeUnit.SECONDS))
        val cancel = RouteCancel()
        val t0 = System.nanoTime()
        val e = runCatching { eng.route(listOf(b, c), Activity.HIKE, 2, RouteLimits(5_000, cancel, background = true)) }.exceptionOrNull()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue("gave way after $ms ms, no 5-s wait", ms < 500)
        assertEquals(RoutingException.Kind.BUSY, (e as RoutingException).kind)
        assertTrue("its owner sees a cancel", cancel.isCancelled)
        eng.userHold!!.countDown(); user.join(10_000)
    }

    @Test fun backgroundNeverWaitsForAnotherBackgroundSearch() {
        val eng = Engine(RouterGate())
        val first = RouteCancel()
        val t = Thread { runCatching { eng.route(listOf(a, b), Activity.HIKE, 2, RouteLimits(30_000, first, background = true)) } }.apply { start() }
        assertTrue(eng.backgroundInside.await(10, TimeUnit.SECONDS))
        val second = RouteCancel()
        val t0 = System.nanoTime()
        val e = runCatching { eng.route(listOf(b, c), Activity.HIKE, 2, RouteLimits(5_000, second, background = true)) }.exceptionOrNull()
        assertTrue((System.nanoTime() - t0) / 1_000_000 < 500)
        assertEquals(RoutingException.Kind.BUSY, (e as RoutingException).kind)
        assertFalse("the running one goes on", first.isCancelled)
        first.cancel(); t.join(10_000)
    }

    @Test fun theRouterIsFreeForBackgroundWorkOnlyAQuietMomentAfterTheLastUserRoute() {
        var now = 1_000_000L
        val gate = RouterGate { now }
        val eng = Engine(gate)
        assertTrue(gate.free)
        eng.route(listOf(a, b), Activity.HIKE, 2, RouteLimits(30_000))
        assertFalse("between two legs of a plan run", gate.free)
        now += RouterGate.QUIET_MS
        assertTrue(gate.free)
    }
}
