package com.onpath.app.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.plansync.DbTourStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Favourites (owner 2026-11-13) on the real database: the sync's store sets and clears the star, the recycle bin keeps
 * it; the line key of the map pictures follows the stored points (TourDb.lineKey); a newer version overwrites a plan or a
 * track in place (TourDb.replacePlanned, replaceImported).
 */
@RunWith(AndroidJUnit4::class)
class DbTourStoreStarTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "star-test.db"

    @After fun tearDown() { ctx.deleteDatabase(name) }

    @Test fun theSyncStoreStarsAndTheBinKeepsIt() {
        val db = TourDb(ctx, name)
        try {
            val store = DbTourStore(ctx, db) { com.onpath.app.time.Factors() }
            val line = listOf(TrackPoint(46.67, 11.16), TrackPoint(46.68, 11.17))
            val id = db.insertTour(TourKind.PLANNED, "Waalweg", "HIKE", 2, 1000.0, 10.0, 10.0, 600.0, listOf(line),
                listOf(GpxWaypoint(46.67, 11.16, null), GpxWaypoint(46.68, 11.17, null)))
            val t = db.getTour(id)!!
            assertFalse(t.favourite)
            store.setFavourite(t, true)
            assertTrue(db.getTour(id)!!.favourite)
            store.toBin(db.getTour(id)!!)
            assertTrue("the bin keeps the star", db.listDeleted().single { it.id == id }.favourite)
            store.fromBin(db.getTour(id)!!)
            store.setFavourite(db.getTour(id)!!, false)
            assertFalse(db.getTour(id)!!.favourite)
            // the map pictures' line key: the stored points, none for a tour without
            val k = db.lineKey(id)!!
            assertTrue(k.startsWith("2:"))
            db.replacePlanned(id, "HIKE", 2, 900.0, 0.0, 0.0, 500.0, listOf(line + TrackPoint(46.69, 11.18)), emptyList())
            assertTrue(db.lineKey(id)!!.startsWith("3:"))
            assertEquals(null, db.lineKey(9999))
            assertNull(db.lineKey(db.insertTour(TourKind.PLANNED, "Empty", "HIKE", 2, 0.0, 0.0, 0.0, 0.0, emptyList())))
            // a newer version from the browser overwrites line and numbers in place; name and uuid stay; the other kind is never touched
            val track = db.insertTour(TourKind.IMPORTED, "Track", "HIKE", 2, 1000.0, 10.0, 10.0, 600.0, listOf(line, line))
            val newer = listOf(line.reversed(), listOf(TrackPoint(46.70, 11.19)))
            fun kept(id: Long) = db.getTour(id)!!.let { it.name to it.uuid }
            for ((own, other, replace) in listOf(
                Triple(id, track) { i: Long -> db.replacePlanned(i, "BIKE_TOURING", 1, 77.0, 1.0, 2.0, 3.0, newer, emptyList()) },
                Triple(track, id) { i: Long -> db.replaceImported(i, "BIKE_TOURING", 1, 77.0, 1.0, 2.0, 3.0, newer, emptyList()) })) {
                val before = kept(own); val otherTour = db.getTour(other); val otherLine = db.loadSegments(other)
                assertTrue(replace(own))
                assertEquals(newer, db.loadSegments(own))
                assertEquals(77.0, db.getTour(own)!!.distanceM, 0.0)
                assertEquals(before, kept(own))
                assertFalse("the other kind", replace(other))
                assertFalse("no such tour", replace(9999))
                assertEquals(otherTour, db.getTour(other)); assertEquals(otherLine, db.loadSegments(other))
                assertNull(db.lineKey(9999))
            }
            // in the recycle bin: a plan stays as it was, a track still takes the newer version
            store.toBin(db.getTour(id)!!); store.toBin(db.getTour(track)!!)
            assertFalse(db.replacePlanned(id, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, listOf(line), emptyList()))
            assertEquals(newer, db.loadSegments(id))
            assertTrue(db.replaceImported(track, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, listOf(line), emptyList()))
            assertEquals(listOf(line), db.loadSegments(track))
        } finally { db.close() }
    }
}
