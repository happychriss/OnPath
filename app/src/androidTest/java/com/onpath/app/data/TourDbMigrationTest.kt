package com.onpath.app.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.gpx.TrackPoint
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.Hotel
import com.onpath.app.routing.NightMark
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Schema upgrades: 3 = `points.acc` (GPS accuracy per point), 4 = `tours.rides`, 5 = `tours.draft` (Zuletzt, 2026-11-06),
 * 6 = `tour_plan` (the plan a recorded tour followed, 2026-11-07), 7 = `tours.difficulty` (2026-11-12), 8 = `tours.favourite`
 * (2026-11-13: starred in My routes; every old tour 0, the recycle bin keeps the star), 9 = `tours.days` (multi-day tours,
 * stage 4: the days as JSON; every old tour null = a normal route). An existing version-2 … -8 database keeps every tour
 * and point; old points read back as unknown accuracy, new ones store it, the tour has no rides,
 * is no draft (a saved route stays saved), has no difficulty (null) and no days (null), a draft can be marked, a difficulty
 * and the days of a multi-day tour stored.
 */
@RunWith(AndroidJUnit4::class)
class TourDbMigrationTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "migration-test.db"

    @After fun tearDown() { ctx.deleteDatabase(name) }

    /** A version-2 database ([version] 3: with `points.acc`; 4: with `tours.rides` too). */
    private fun writeOld(version: Int) {
        ctx.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name), null).use { db ->
            db.execSQL("""CREATE TABLE tours(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL,
                created INTEGER NOT NULL, activity TEXT, sac INTEGER NOT NULL DEFAULT 3, distance REAL NOT NULL DEFAULT 0,
                ascent REAL NOT NULL DEFAULT 0, descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0,
                state TEXT NOT NULL DEFAULT 'done', waypoints TEXT, uuid TEXT, pinned TEXT, deleted_at INTEGER${if (version >= 4) ", rides TEXT" else ""}${if (version >= 5) ", draft INTEGER NOT NULL DEFAULT 0" else ""}${if (version >= 7) ", difficulty TEXT" else ""}${if (version >= 8) ", favourite INTEGER NOT NULL DEFAULT 0" else ""}${if (version >= 9) ", days TEXT" else ""}${if (version >= 10) ", anchors TEXT" else ""})""")
            db.execSQL("""CREATE TABLE points(tour_id INTEGER NOT NULL, seq INTEGER NOT NULL, seg INTEGER NOT NULL,
                lat REAL NOT NULL, lon REAL NOT NULL, ele REAL, time INTEGER${if (version >= 3) ", acc REAL" else ""})""")
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid) VALUES (1, 'RECORDED', 'Old', 0, 'active', 'u1')")
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid) VALUES (2, 'PLANNED', 'Saved route', 1, 'done', 'u2')")
            db.execSQL("INSERT INTO points(tour_id, seq, seg, lat, lon, ele, time) VALUES (1, 0, 0, 46.70, 11.22, 1500, 1000)")
            // the followed plans' table as it was before version 10: without `anchors` (version 10: with it, without `day`)
            if (version >= 6) db.execSQL("""CREATE TABLE tour_plan(tour_id INTEGER PRIMARY KEY, name TEXT, activity TEXT NOT NULL,
                sac INTEGER NOT NULL, waypoints TEXT NOT NULL, pinned TEXT, line TEXT, distance REAL NOT NULL DEFAULT 0,
                ascent REAL NOT NULL DEFAULT 0, descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0,
                source_uuid TEXT, updated INTEGER NOT NULL${if (version >= 10) ", anchors TEXT" else ""})""")
            db.version = version
        }
    }

    private fun checkUpgraded() {
        val tdb = TourDb(ctx, name)
        try {
            tdb.appendPoint(1, 1, 0, TrackPoint(46.701, 11.221, 1501.0, 2000), 12.5f)
            tdb.appendPoint(1, 2, 0, TrackPoint(46.702, 11.222, 1502.0, 3000))
            val acc = tdb.pointAccuracies(1)
            assertEquals(3, acc.size)
            assertNull(acc[0])
            assertEquals(12.5, acc[1]!!, 0.01)
            assertNull(acc[2])
            assertEquals(TourSchema.VERSION, tdb.readableDatabase.version)
            assertEquals(15, TourSchema.VERSION) // a new schema version gets its own case here (15: deleted_tours; 14: tours.draft_of, NULL for every existing row – checked below)
            val t = tdb.getTour(1)!!
            assertEquals("u1", t.uuid)
            assertNull(t.rides)
            assertTrue(tdb.setRides(1, null, 1.0, 2.0, 3.0, 4.0))
            // 5: tours.draft – an old saved route is no draft (never under Zuletzt, never pruned) and a draft can be marked
            val saved = tdb.listTours().single { it.id == 2L }
            assertEquals("Saved route", saved.name)
            assertFalse("an old saved route stays saved", saved.draft)
            // 14: tours.draft_of – no old row has an origin; an Entwurf written now keeps its saved route
            assertNull(saved.draftOf)
            val entwurf = tdb.insertTour(TourKind.PLANNED, "Entwurf", "HIKE", 3, 1.0, 0.0, 0.0, 1.0, emptyList(), draft = true, draftOf = 2L)
            assertEquals(2L, tdb.getTour(entwurf)!!.draftOf)
            // a plan's „Wegwahl“ (owner 2026-12-30) has no column: the level stays as an older app reads it, the choice goes with the waypoints
            val way = tdb.insertTour(TourKind.PLANNED, "Wegwahl", "HIKE", 3, 1.0, 0.0, 0.0, 1.0, emptyList(), waypoints = saved.waypoints.ifEmpty {
                listOf(com.onpath.app.gpx.GpxWaypoint(46.7, 11.22, null), com.onpath.app.gpx.GpxWaypoint(46.71, 11.23, null)) }, trails = 8 + 4 + 1)
            assertEquals(13, tdb.getTour(way)!!.trails)
            tdb.readableDatabase.rawQuery("SELECT trails FROM tours WHERE id = $way", null).use { c -> c.moveToFirst(); assertEquals(5, c.getInt(0)) }
            tdb.deleteTour(way)
            // 15: deleted_tours – empty after the update; only a tour deleted from the recycle bin leaves its note
            assertTrue(tdb.deletedForGood().isEmpty())
            val kept = tdb.getTour(entwurf)!!.uuid
            tdb.deleteTour(entwurf)
            assertTrue("removed from outside the bin: no note ($kept)", tdb.deletedForGood().isEmpty())
            val binned = tdb.insertTour(TourKind.PLANNED, "Binned", "HIKE", 3, 1.0, 0.0, 0.0, 1.0, emptyList(), uuid = "u-binned")
            tdb.setDeleted(binned, 1L)
            tdb.deleteTour(binned)
            assertEquals(setOf("u-binned"), tdb.deletedForGood())
            // 7: tours.difficulty – an old route has none; a new one stores it, an overwrite replaces it
            assertNull(saved.difficulty)
            val rated = tdb.insertTour(TourKind.PLANNED, "Rated", "HIKE", 3, 9600.0, 1350.0, 1350.0, 5.0, emptyList(), difficulty = "DIFFICULT")
            assertEquals("DIFFICULT", tdb.getTour(rated)!!.difficulty)
            assertTrue(tdb.replacePlanned(rated, "HIKE", 3, 4000.0, 200.0, 200.0, 1.0, emptyList(), emptyList(), difficulty = "EASY"))
            assertEquals("EASY", tdb.getTour(rated)!!.difficulty)
            tdb.deleteTour(rated)
            // 8: tours.favourite – no old tour is starred; a star sticks, survives the recycle bin and an overwrite
            assertFalse(saved.favourite); assertFalse(tdb.getTour(1)!!.favourite)
            assertTrue(tdb.setFavourite(2, true))
            assertTrue(tdb.getTour(2)!!.favourite)
            assertTrue(tdb.setDeleted(2, 500L)); assertTrue(tdb.listDeleted().single().favourite); assertTrue(tdb.setDeleted(2, null))
            assertTrue(tdb.replacePlanned(2, "HIKE", 3, 10.0, 0.0, 0.0, 1.0, emptyList(), emptyList()))
            assertTrue("an overwrite keeps the star", tdb.getTour(2)!!.favourite)
            assertTrue(tdb.getTour(tdb.insertTour(TourKind.PLANNED, "Starred", "HIKE", 2, 1.0, 0.0, 0.0, 1.0, emptyList(), favourite = true))!!.favourite)
            assertTrue(tdb.setFavourite(2, false))
            // 9: tours.days – no old tour has days (a normal route); a multi-day tour stores them, an overwrite without days
            // keeps them, the recycle bin keeps them, clearDays drops them
            assertNull(saved.days); assertNull(tdb.getTour(1)!!.days); assertNull(tdb.getTour(2)!!.days)
            val md = MultiDay(3, DayLimits(maxTimeMin = 360, maxAscentM = 1200),
                mapOf(4 to NightMark.OVERNIGHT, 9 to NightMark(Hotel("Hütte", "Weg 1", null))), "Drei Tage")
            val multi = tdb.insertTour(TourKind.PLANNED, "Multi", "HIKE", 3, 30_000.0, 2000.0, 2000.0, 12.0, emptyList(), days = md)
            assertEquals(md, tdb.getTour(multi)!!.days)
            assertTrue(tdb.replacePlanned(multi, "HIKE", 3, 31_000.0, 2000.0, 2000.0, 12.0, emptyList(), emptyList()))
            assertEquals("an overwrite without days keeps them", md, tdb.getTour(multi)!!.days)
            assertTrue(tdb.setDeleted(multi, 700L)); assertEquals(md, tdb.listDeleted().single().days); assertTrue(tdb.setDeleted(multi, null))
            assertTrue(tdb.replacePlanned(multi, "HIKE", 3, 31_000.0, 2000.0, 2000.0, 12.0, emptyList(), emptyList(), clearDays = true))
            assertNull(tdb.getTour(multi)!!.days)
            tdb.deleteTour(multi)
            assertTrue(tdb.setDraft(2, true))
            assertTrue(tdb.getTour(2)!!.draft)
            // a draft replaced under Zuletzt goes to the recycle bin and comes back (owner 2026-11-12, RoutesState.takePlace)
            assertTrue(tdb.setDeleted(2, 1_000L))
            assertEquals(listOf(2L), tdb.listDeleted().map { it.id })
            assertTrue("the bin keeps the draft mark", tdb.listDeleted().single().draft)
            assertTrue(tdb.listTours().none { it.id == 2L })
            assertTrue(tdb.setDeleted(2, null))
            assertTrue(tdb.listDeleted().isEmpty())
            assertTrue(tdb.listTours().single { it.id == 2L }.draft)
            assertEquals("a new draft row inserts on the upgraded schema", true,
                tdb.getTour(tdb.insertTour(TourKind.PLANNED, "Draft", "HIKE", 2, 1.0, 0.0, 0.0, 1.0, emptyList(), draft = true))!!.draft)
            // 6: the followed plan – an old tour has none; a copy is stored, replaced by a newer version, outlives the planned
            // route and goes with its tour
            assertFalse(tdb.getTour(1)!!.hasPlan)
            assertNull(tdb.getTourPlan(1))
            val plan = TourPlan("Saved route", "HIKE", 3, listOf(com.onpath.app.gpx.GpxWaypoint(46.70, 11.22, "Hütte"),
                com.onpath.app.gpx.GpxWaypoint(46.71, 11.23, null)), setOf(1),
                listOf(TrackPoint(46.70, 11.22, 1500.0), TrackPoint(46.71, 11.23, 1510.0)), 1200.0, sourceUuid = "u2")
            tdb.setTourPlan(1, plan)
            tdb.setTourPlan(1, plan.copy(sac = 4))
            assertEquals(plan.copy(sac = 4), tdb.getTourPlan(1))
            assertTrue(tdb.listTours().single { it.id == 1L }.hasPlan)
            // 10: anchors – no old row has any; a route and a plan copy store them, an overwrite writes what it holds
            assertTrue(tdb.getTour(1)!!.anchors.isEmpty()); assertTrue(tdb.getTour(2)!!.anchors.isEmpty())
            val anchors = mapOf(1 to com.onpath.app.routing.Anchors(listOf(com.onpath.app.routing.GeoPoint(46.705, 11.225))))
            val anchored = tdb.insertTour(TourKind.PLANNED, "Anchored", "HIKE", 3, 1.0, 0.0, 0.0, 1.0, emptyList(), plan.waypoints, anchors = anchors)
            assertEquals(anchors, tdb.getTour(anchored)!!.anchors)
            assertTrue(tdb.replacePlanned(anchored, "HIKE", 3, 1.0, 0.0, 0.0, 1.0, emptyList(), plan.waypoints))
            assertTrue("an overwrite without anchors clears them", tdb.getTour(anchored)!!.anchors.isEmpty())
            tdb.deleteTour(anchored)
            tdb.setTourPlan(1, plan.copy(sac = 4, anchors = anchors))
            assertEquals(anchors, tdb.getTourPlan(1)!!.anchors)
            assertEquals(1, tdb.setTourPlanActivity(1, "MTB", 3))
            assertEquals("MTB", tdb.getTourPlan(1)!!.activity)
            assertTrue("another profile: the copy's anchors go", tdb.getTourPlan(1)!!.anchors.isEmpty())
            // 11: tour_plan.day – no old copy has a day; a copy with one shows as the tour's planUuid / planDay
            assertNull(tdb.getTour(1)!!.planDay); assertNull(tdb.getTour(1)!!.planUuid)
            tdb.setTourPlan(1, plan.copy(sac = 4, day = 3))
            assertEquals(3, tdb.getTourPlan(1)!!.day)
            assertEquals("u2" to 3, tdb.listTours().single { it.id == 1L }.let { it.planUuid to it.planDay })
            tdb.setTourPlan(1, plan.copy(sac = 4))
            assertNull(tdb.getTour(1)!!.planDay)
            tdb.deleteTour(2)
            assertEquals("Hütte", tdb.getTourPlan(1)!!.waypoints[0].name)
            tdb.deleteTour(1)
            assertNull(tdb.getTourPlan(1))
        } finally { tdb.close() }
    }

    @Test fun version2DatabaseGetsAccuracyAndRidesAndKeepsPoints() { writeOld(2); checkUpgraded() }

    @Test fun version3DatabaseGetsRidesAndKeepsPoints() { writeOld(3); checkUpgraded() }

    @Test fun version4DatabaseGetsDraftsAndKeepsToursAndPoints() { writeOld(4); checkUpgraded() }

    @Test fun version5DatabaseGetsTheFollowedPlansAndKeepsToursAndPoints() { writeOld(5); checkUpgraded() }

    /** A downgrade keeps the plan table: a version-5 database that already has `tour_plan` (old shape) gets its `anchors` column, every plan copy stays. */
    @Test fun version5DatabaseThatKeptItsPlanTableGetsTheAnchorsColumnToo() {
        writeOld(6) // the old-shaped tour_plan is there …
        val wps = """[{"lat":46.7,"lon":11.22},{"lat":46.71,"lon":11.23}]"""
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid) VALUES (3, 'RECORDED', 'With plan', 2, 'done', 'u3')")
            db.execSQL("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, updated) VALUES (3, 'Plan', 'HIKE', 2, ?, 5)", arrayOf(wps))
            db.version = 5 // … but the database says 5
        }
        checkUpgraded() // its plan copies are written on tour 1, through the new column
        val tdb = TourDb(ctx, name)
        try {
            val kept = tdb.getTourPlan(3)!!
            assertEquals("Plan", kept.name); assertEquals(2, kept.waypoints.size); assertTrue(kept.anchors.isEmpty())
            tdb.setTourPlan(3, kept.copy(sac = 3))
            assertEquals(3, tdb.getTourPlan(3)!!.sac)
        } finally { tdb.close() }
    }

    /** A version-10 database that lost a column (a swallowed ALTER once): opening puts both back, a route write works. */
    @Test fun aVersion10DatabaseWithoutTheAnchorsColumnsGetsThemOnOpen() {
        writeOld(9)
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.version = 10 // the version was bumped, the columns never came
        }
        val tdb = TourDb(ctx, name)
        try {
            assertTrue(tdb.replacePlanned(2, "HIKE", 3, 10.0, 0.0, 0.0, 1.0, emptyList(), emptyList()))
            tdb.setTourPlan(1, TourPlan("P", "HIKE", 2, listOf(com.onpath.app.gpx.GpxWaypoint(46.7, 11.2, null), com.onpath.app.gpx.GpxWaypoint(46.8, 11.3, null))))
            assertTrue(tdb.getTourPlan(1)!!.anchors.isEmpty())
        } finally { tdb.close() }
    }

    @Test fun version6DatabaseGetsDifficultyAndKeepsToursAndPoints() { writeOld(6); checkUpgraded() }

    @Test fun version7DatabaseGetsFavouriteAndKeepsToursAndPoints() { writeOld(7); checkUpgraded() }

    @Test fun version8DatabaseGetsDaysAndKeepsToursPointsAndStars() {
        writeOld(8)
        // a starred version-8 route with a difficulty keeps both through the upgrade and reads as a normal route
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO tours(id, kind, name, created, uuid, difficulty, favourite) VALUES (3, 'PLANNED', 'Starred', 2, 'u3', 'MEDIUM', 1)")
            db.execSQL("INSERT INTO points(tour_id, seq, seg, lat, lon, ele, time) VALUES (3, 0, 0, 46.80, 11.30, 1600, NULL)")
            db.version = 8
        }
        checkUpgraded()
        val tdb = TourDb(ctx, name)
        try {
            val t = tdb.getTour(3)!!
            assertEquals("Starred", t.name); assertEquals("u3", t.uuid)
            assertTrue(t.favourite); assertEquals("MEDIUM", t.difficulty); assertNull(t.days); assertFalse(t.draft)
            assertEquals(1, tdb.pointAccuracies(3).size)
        } finally { tdb.close() }
    }

    @Test fun version9DatabaseGetsAnchorsAndKeepsToursDaysAndThePlanCopy() {
        writeOld(9)
        val days = """{"count":2}"""
        val wps = """[{"lat":46.7,"lon":11.22,"name":"Hütte"},{"lat":46.71,"lon":11.23}]"""
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid, favourite, days) VALUES (3, 'RECORDED', 'With plan', 2, 'done', 'u3', 1, ?)", arrayOf(days))
            db.execSQL("INSERT INTO points(tour_id, seq, seg, lat, lon, ele, time) VALUES (3, 0, 0, 46.80, 11.30, 1600, NULL)")
            db.execSQL("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, updated) VALUES (3, 'Plan', 'HIKE', 2, ?, 5)", arrayOf(wps))
            db.version = 9
        }
        checkUpgraded()
        val tdb = TourDb(ctx, name)
        try {
            val t = tdb.getTour(3)!!
            assertEquals("With plan", t.name); assertEquals("u3", t.uuid); assertTrue(t.favourite)
            assertTrue(t.hasPlan); assertTrue(t.anchors.isEmpty())
            assertEquals(1, tdb.pointAccuracies(3).size)
            val plan = tdb.getTourPlan(3)!!
            assertEquals("Plan", plan.name); assertEquals(2, plan.waypoints.size); assertTrue(plan.anchors.isEmpty())
            tdb.readableDatabase.rawQuery("SELECT days FROM tours WHERE id=3", null).use { c ->
                assertTrue(c.moveToFirst()); assertEquals("the stored days are untouched", days, c.getString(0))
            }
        } finally { tdb.close() }
    }

    @Test fun version10DatabaseGetsThePlanDayAndKeepsToursAndThePlanCopy() {
        writeOld(10)
        val wps = """[{"lat":46.7,"lon":11.22,"name":"Hütte"},{"lat":46.71,"lon":11.23}]"""
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid, favourite) VALUES (3, 'RECORDED', 'Rode a day', 2, 'done', 'u3', 1)")
            db.execSQL("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, source_uuid, updated) VALUES (3, 'Plan', 'HIKE', 2, ?, 'u2', 5)", arrayOf(wps))
            db.version = 10
        }
        checkUpgraded()
        val tdb = TourDb(ctx, name)
        try {
            val t = tdb.getTour(3)!!
            assertEquals("Rode a day", t.name); assertEquals("u3", t.uuid); assertTrue(t.favourite); assertTrue(t.hasPlan)
            assertNull("an old copy rode no day", t.planDay); assertNull(t.planUuid)
            val plan = tdb.getTourPlan(3)!!
            assertEquals("Plan", plan.name); assertEquals("u2", plan.sourceUuid); assertEquals(2, plan.waypoints.size); assertNull(plan.day)
        } finally { tdb.close() }
    }

    /** 11 → 12 (Chriss 2026-11-29): the level of the saved plans and plan copies stays unknown (null), nothing else changes. */
    @Test fun version11DatabaseGetsTheMarkedTrailsColumnEmpty() {
        writeOld(10)
        val wps = """[{"lat":46.7,"lon":11.22,"name":"Hütte"},{"lat":46.71,"lon":11.23}]"""
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE tour_plan ADD COLUMN day INTEGER")
            db.execSQL("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, source_uuid, updated, day) VALUES (1, 'Plan', 'HIKE', 2, ?, 'u2', 5, 3)", arrayOf(wps))
            db.version = 11
        }
        val tdb = TourDb(ctx, name)
        try {
            assertEquals(TourSchema.VERSION, tdb.readableDatabase.version)
            assertNull(tdb.getTour(2)!!.trails)
            assertNull("a recorded tour has none of its own", tdb.getTour(1)!!.trails)
            val plan = tdb.getTourPlan(1)!!
            assertNull(plan.trails); assertEquals(3, plan.day); assertEquals(2, plan.waypoints.size)
        } finally { tdb.close() }
    }

    /** 12 → 13 (Chriss 2026-12-02 22:08): `points.way` comes empty (null) for every existing point, nothing else changes. */
    @Test fun version12DatabaseGetsTheWayColumnEmptyAndVersion14TheDeleteNotes() {
        writeOld(10)
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE tour_plan ADD COLUMN day INTEGER")
            db.execSQL("ALTER TABLE tours ADD COLUMN trails INTEGER")
            db.execSQL("ALTER TABLE tour_plan ADD COLUMN trails INTEGER")
            db.version = 12
        }
        val tdb = TourDb(ctx, name)
        try {
            assertEquals(TourSchema.VERSION, tdb.readableDatabase.version)
            tdb.readableDatabase.rawQuery("SELECT way FROM points WHERE tour_id = 1", null).use { c ->
                assertEquals(1, c.count); c.moveToFirst(); assertTrue("an old point has no way", c.isNull(0))
            }
            assertEquals("u1", tdb.getTour(1)!!.uuid); assertEquals("Saved route", tdb.getTour(2)!!.name)
        } finally { tdb.close() }
        // 14 → 15 (release 0.18.23 has 14): the table of the delete notes comes empty, every tour – one in the recycle bin too – stays
        writeOld(10)
        SQLiteDatabase.openDatabase(ctx.getDatabasePath(name).path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            for (c in listOf("tour_plan ADD COLUMN day INTEGER", "tours ADD COLUMN trails INTEGER", "tour_plan ADD COLUMN trails INTEGER",
                "points ADD COLUMN way TEXT", "tours ADD COLUMN draft_of INTEGER")) db.execSQL("ALTER TABLE $c")
            db.execSQL("INSERT INTO tours(id, kind, name, created, state, uuid, deleted_at) VALUES (3, 'PLANNED', 'Binned', 2, 'done', 'u3', 5)")
            db.version = 14
        }
        val from14 = TourDb(ctx, name)
        try {
            assertEquals(TourSchema.VERSION, from14.readableDatabase.version)
            assertTrue(from14.deletedForGood().isEmpty())
            assertEquals(setOf("u1", "u2"), from14.listTours().mapTo(HashSet()) { it.uuid })
            assertEquals(listOf("u3"), from14.listDeleted().map { it.uuid })
        } finally { from14.close() }
    }
}
