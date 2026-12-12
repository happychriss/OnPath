package com.onpath.app.testkit

import com.onpath.app.cells.CellState
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouteLimits
import com.onpath.app.routing.RouterGate
import com.onpath.app.routing.RoutingException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

/** The fakes as bad as real life behave as the real things do (test review 2026-12-05 (b)). */
class RealLifeTest {
    private val a = GeoPoint(48.00, 11.00)
    private fun north(km: Double) = GeoPoint(48.00 + km / 111.2, 11.00)

    @Test fun aSearchTakesItsTimePerKm() {
        val life = RealLife(msPerKm = 860)
        life.router.route(listOf(a, north(10.0)), Activity.BIKE_TOURING, 2, RouteLimits(60_000))
        val v = life.router.visits.single()
        assertEquals("10 km × 860 ms", 8_600.0, (v.endedMs - v.startedMs!!).toDouble(), 150.0)
        assertEquals(0L, v.waitedMs)
    }

    /** Rule 1 (RouterGate, as BRouterEngine on main): the user's request takes the router from a long background search. */
    @Test fun withTheGateTheUserWaitsOnlyForTheCancel() {
        val life = RealLife(msPerKm = 860, cancelMs = 200)
        life.router.gate = RouterGate { life.clock.now }
        val bgCancel = RouteCancel()
        var bgError: RoutingException? = null
        val bg = thread {
            try { life.router.route(listOf(a, north(300.0)), Activity.BIKE_TOURING, 2, RouteLimits(120_000, bgCancel, background = true)) }
            catch (e: RoutingException) { bgError = e }
        }
        while (life.clock.now < 5_000) Thread.sleep(1) // the background search runs
        life.router.route(listOf(a, north(2.0)), Activity.BIKE_TOURING, 2, RouteLimits(30_000))
        bg.join()
        val user = life.router.visits.first { !it.background }
        assertTrue("the user stood ${user.waitedMs} ms at the router's door", user.waitedMs <= 200 + 100)
        assertEquals(RoutingException.Kind.CANCELLED, bgError!!.kind)
    }

    /** Before rule 1 (v0.18.19): one plain lock – the user waits for the whole background search (the 63 s of 04.12.). */
    @Test fun withoutTheGateTheUserWaitsForTheWholeBackgroundSearch() {
        val life = RealLife(msPerKm = 860)
        val bg = thread { life.router.route(listOf(a, north(30.0)), Activity.BIKE_TOURING, 2, RouteLimits(120_000, background = true)) }
        while (life.clock.now < 1_000) Thread.sleep(1)
        life.router.route(listOf(a, north(2.0)), Activity.BIKE_TOURING, 2, RouteLimits(120_000))
        bg.join()
        val user = life.router.visits.first { !it.background }
        val search = life.router.visits.first { it.background }
        // on the virtual clock, not on when this thread woke up: under CI load it may arrive later than 1 000 ms (red once,
        // run 47696202818) – what counts is that it came while the search ran and got the router only when the search ended
        assertTrue("the user came at ${user.arrivedMs} ms, while the search ran (until ${search.endedMs})", user.arrivedMs < search.endedMs)
        assertTrue("the user got the router at ${user.startedMs} ms, only after the whole search (${search.endedMs})", user.startedMs!! >= search.endedMs)
        assertEquals("waited ${user.waitedMs} ms – the rest of the search", search.endedMs - user.arrivedMs, user.waitedMs)
        assertEquals("the search ran its whole 30 km", 30 * 860.0, (search.endedMs - search.startedMs!!).toDouble(), 100.0)
    }

    @Test fun everyFailureKindIsTheRealOne() {
        val life = RealLife(msPerKm = 10)
        fun kind(f: RouterFailure): RoutingException {
            life.router.failWith = { f }
            return try { life.router.route(listOf(a, north(1.0)), Activity.BIKE_TOURING, 2, RouteLimits(30_000)); error("no failure") }
            catch (e: RoutingException) { e }
        }
        assertTrue(kind(RouterFailure.NO_WAY).isNoRoute)
        assertTrue(kind(RouterFailure.NOT_MAPPED).isNoRoute)
        assertEquals(RoutingException.Kind.NO_DATA, kind(RouterFailure.NO_DATA).kind)
        assertEquals(RoutingException.Kind.TOO_COMPLEX, kind(RouterFailure.MEMORY).kind)
        assertFalse(kind(RouterFailure.TOO_LONG).isNoRoute)
        assertFalse(kind(RouterFailure.UNEXPECTED).isNoRoute)
        assertEquals(RoutingException.Kind.UNAVAILABLE, kind(RouterFailure.ENGINE).kind)
        assertEquals(RoutingException.Kind.BUSY, kind(RouterFailure.BUSY).kind)
        assertTrue(kind(RouterFailure.TIMEOUT).timedOut)
    }

    @Test fun mapsTakeMinutesToBuildAndSecondsToJoin() {
        val life = RealLife()
        val m = life.maps
        m.request((1..10).map { "10-1-$it" })
        assertTrue(m.state("10-1-1") is CellState.Building)
        assertTrue("three build at once, the fourth waits", m.state("10-1-4") is CellState.Queued)
        life.clock.advance(m.buildMs + 1)
        assertTrue(m.state("10-1-1") is CellState.Downloading)
        assertTrue(m.state("10-1-4") is CellState.Building)
        life.clock.advance(m.downloadMs + m.joinMs)
        assertEquals(CellState.Ready("v1"), m.state("10-1-1"))
        assertEquals("10 areas, 3 at once: 4 rounds of 8 min, then download and join", 4 * m.buildMs + m.downloadMs + m.joinMs, m.allReadyAt())
        assertEquals(CellState.None, m.state("10-9-9"))
    }

    @Test fun indoorsThereIsOnlyTheNetworksPosition() {
        val life = RealLife()
        assertEquals(null, life.location.fix)
        val f = life.location.at(48.1, 11.5)
        assertFalse(life.location.gpsFix)
        assertEquals("network", f.provider); assertEquals(200f, f.accuracyM, 0f)
    }
}
