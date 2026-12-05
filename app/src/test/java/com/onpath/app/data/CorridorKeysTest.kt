package com.onpath.app.data

import com.onpath.app.routing.GeoPoint
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

/**
 * S10 2026-12-04: 675 ms on the main thread in `Rd5Parts.forBox ← RoutingTiles.forLine ← MapDataFlow.loadTourMaps`. The trip's
 * corridor walk runs on a background dispatcher now ([CorridorKeys.offMain]; wiring: TripMapsWiringTest).
 */
class CorridorKeysTest {
    private val day = listOf(GeoPoint(46.4, 11.2), GeoPoint(46.6, 11.5))
    private val trip = day + listOf(GeoPoint(47.3, 12.4), GeoPoint(47.9, 13.1))

    @Test fun theKeysOfEachLineInOrderWalkedOnTheGivenThread() {
        val pool = Executors.newSingleThreadExecutor { Thread(it, "corridor-test") }
        try {
            val inner = pool.asCoroutineDispatcher()
            var dispatched = 0
            val d = object : kotlinx.coroutines.CoroutineDispatcher() {
                override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) { dispatched++; inner.dispatch(context, block) }
            }
            val keys = runBlocking { CorridorKeys.offMain(listOf(day, trip), 10_000.0, d) }
            assertTrue("walked on the given dispatcher, not the caller's thread", dispatched > 0)
            assertEquals(listOf(RoutingTiles.forLine(day, 10_000.0), RoutingTiles.forLine(trip, 10_000.0)), keys)
            assertTrue("the trip reaches beyond the day", keys!![1].size > keys[0].size)
        } finally { pool.shutdown() }
    }

    @Test fun aFailedWalkAsksForNothing() {
        val broken = object : AbstractList<GeoPoint>() {
            override val size = 2
            override fun get(index: Int): GeoPoint = throw IllegalStateException("broken line")
        }
        assertNull(runBlocking { CorridorKeys.offMain(listOf(day, broken), 10_000.0) })
    }
}
