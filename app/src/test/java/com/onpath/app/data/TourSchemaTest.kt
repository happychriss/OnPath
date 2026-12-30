package com.onpath.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Connection
import java.sql.DriverManager

/**
 * Tour database upgrades (sqlite-jdbc on the JVM): 2 → 4 and 3 → 4 add `points.acc` (3) and `tours.rides` (4); every
 * tour and point stays. Runs the same steps as [TourDb.onUpgrade] (skip a column already there).
 */
class TourSchemaTest {
    private fun db(): Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

    private fun Connection.exec(sql: String) = createStatement().use { it.execute(sql) }
    private fun Connection.columns(table: String): List<String> =
        createStatement().use { s -> s.executeQuery("PRAGMA table_info($table)").use { r -> buildList { while (r.next()) add(r.getString("name")) } } }
    private fun Connection.count(sql: String): Int = createStatement().use { s -> s.executeQuery(sql).use { r -> r.next(); r.getInt(1) } }

    private fun Connection.upgrade(from: Int) {
        // the order of TourDb.onUpgrade: missing tables first, then the columns (skipping one already there)
        TourSchema.tablesFrom(from).forEach { exec(it) }
        TourSchema.stepsFrom(from).forEach { if (it.column !in columns(it.table)) exec(it.sql) }
    }

    private fun Connection.tables(): List<String> =
        createStatement().use { s -> s.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { r -> buildList { while (r.next()) add(r.getString(1)) } } }

    /** [TourDb.setTourPlan]: the same statement and arguments. */
    private fun Connection.setPlan(tourId: Long, p: TourPlan) = prepareStatement(TourSchema.PLAN_UPSERT).use { st ->
        TourSchema.planArgs(tourId, p).forEachIndexed { i, v -> st.setObject(i + 1, v) }
        st.executeUpdate()
    }
    private fun Connection.planWaypoints(tourId: Long): String? = createStatement().use { s ->
        s.executeQuery("SELECT waypoints FROM tour_plan WHERE tour_id=$tourId").use { r -> if (r.next()) r.getString(1) else null }
    }
    private val plan = TourPlan("Waalweg", "HIKE", 2, listOf(com.onpath.app.gpx.GpxWaypoint(46.67, 11.13, "Algund"),
        com.onpath.app.gpx.GpxWaypoint(46.68, 11.15, null)), setOf(1),
        listOf(com.onpath.app.gpx.TrackPoint(46.67, 11.13, 400.0), com.onpath.app.gpx.TrackPoint(46.68, 11.15, 410.0)), 4200.0)

    /** Version 2; [acc] / [rides] = the columns a version 3 had. */
    private fun Connection.oldSchema(acc: Boolean = false, rides: Boolean = false) {
        exec("""CREATE TABLE tours(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL,
            created INTEGER NOT NULL, activity TEXT, sac INTEGER NOT NULL DEFAULT 3, distance REAL NOT NULL DEFAULT 0,
            ascent REAL NOT NULL DEFAULT 0, descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0,
            state TEXT NOT NULL DEFAULT 'done', waypoints TEXT, uuid TEXT, pinned TEXT, deleted_at INTEGER${if (rides) ", rides TEXT" else ""})""")
        exec("""CREATE TABLE points(tour_id INTEGER NOT NULL, seq INTEGER NOT NULL, seg INTEGER NOT NULL,
            lat REAL NOT NULL, lon REAL NOT NULL, ele REAL, time INTEGER${if (acc) ", acc REAL" else ""})""")
        exec("INSERT INTO tours(kind, name, created, distance, uuid) VALUES ('RECORDED', 'Waalweg', 1, 5230.5, 'u1')")
        for (i in 0 until 50) exec("INSERT INTO points(tour_id, seq, seg, lat, lon, ele, time) VALUES (1, $i, 0, 46.6, 11.1, 600, ${1000L * i})")
    }

    private fun Connection.assertUpgraded() {
        // 13 → 14 (Chriss 2026-12-06): an Entwurf's saved route; every existing row NULL
        assertTrue("draft_of" in columns("tours"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE name='Waalweg' AND draft_of IS NULL"))
        assertTrue("rides" in columns("tours"))
        // 4 → 5 (Zuletzt): every existing tour stays saved
        assertTrue("draft" in columns("tours"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE name='Waalweg' AND draft=0"))
        assertTrue("acc" in columns("points"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE name='Waalweg' AND distance=5230.5 AND uuid='u1' AND rides IS NULL"))
        assertEquals(50, count("SELECT COUNT(*) FROM points WHERE tour_id=1 AND acc IS NULL"))
        // 5 → 6: the table of the followed plans; the old tour has none
        assertTrue("tour_plan" in tables())
        assertEquals(0, count("SELECT ${TourSchema.HAS_PLAN} FROM tours WHERE id=1"))
        // 6 → 7: the difficulty at saving – an old tour has none (null = not known), a new one can store it
        assertTrue("difficulty" in columns("tours"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE id=1 AND difficulty IS NULL"))
        exec("INSERT INTO tours(kind, name, created, difficulty) VALUES ('PLANNED', 'Neu', 2, 'MODERATE')")
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE name='Neu' AND difficulty='MODERATE'"))
        exec("DELETE FROM tours WHERE name='Neu'")
        // 7 → 8 (owner 2026-11-13): starred in My routes – every existing tour is not, a star sticks, the bin keeps it
        assertTrue("favourite" in columns("tours"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE id=1 AND favourite=0"))
        exec("UPDATE tours SET favourite=1, deleted_at=5 WHERE id=1")
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE id=1 AND favourite=1 AND deleted_at=5"))
        exec("UPDATE tours SET favourite=0, deleted_at=NULL WHERE id=1")
        // 8 → 9 (multi-day tours): every existing tour is a normal route (no days)
        assertTrue("days" in columns("tours"))
        assertEquals(1, count("SELECT COUNT(*) FROM tours WHERE id=1 AND days IS NULL"))
        exec("UPDATE tours SET rides='{}' WHERE id=1")
        exec("INSERT INTO points(tour_id, seq, seg, lat, lon, ele, time, acc) VALUES (1, 50, 0, 46.6, 11.1, 600, 50000, 12.5)")
        assertEquals(1, count("SELECT COUNT(*) FROM points WHERE acc=12.5"))
    }

    @Test fun upgradeFrom2KeepsEveryTourAndPoint() {
        db().use { c -> c.oldSchema(); c.upgrade(2); c.assertUpgraded() }
    }

    @Test fun upgradeFrom3KeepsEveryTourAndPoint() {
        db().use { c -> c.oldSchema(acc = true); c.upgrade(3); c.assertUpgraded() }
    }

    /** A test build of the ride branch wrote version 3 with `rides` but without `acc`. */
    @Test fun upgradeFromRideBranch3AddsAccuracy() {
        db().use { c -> c.oldSchema(rides = true); c.upgrade(3); c.assertUpgraded() }
    }

    /** A version 4 database (rides + acc) gets the draft column; its tours stay saved. */
    @Test fun upgradeFrom4AddsDraft() {
        db().use { c -> c.oldSchema(acc = true, rides = true); c.upgrade(4); c.assertUpgraded() }
    }

    /** A version 5 database (Zuletzt) gets the plan copies' table; every tour and point stays. */
    @Test fun upgradeFrom5AddsTheFollowedPlans() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT); c.upgrade(5); c.assertUpgraded()
            c.upgrade(5) // twice (a half-done upgrade): nothing breaks
        }
    }

    /**
     * A version 6 database (the followed plans) gets `tours.difficulty` (owner 2026-11-12); every tour, point and plan copy
     * stays, the old rows read null; twice (a half-done upgrade) breaks nothing.
     */
    @Test fun upgradeFrom6AddsDifficulty() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT); c.exec(TourSchema.CREATE_PLAN)
            c.setPlan(7, plan) // a plan copy of another tour: it stays
            assertTrue("difficulty" !in c.columns("tours"))
            c.upgrade(6); c.assertUpgraded()
            c.upgrade(6)
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=7"))
        }
    }

    /**
     * A version 7 database (difficulty) gets `tours.favourite` (owner 2026-11-13): every tour, point and plan copy stays,
     * every row reads 0 (no star); twice (a half-done upgrade) breaks nothing and loses no row.
     */
    @Test fun upgradeFrom7AddsFavourite() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT); c.exec(TourSchema.CREATE_PLAN)
            c.exec(TourSchema.ADD_DIFFICULTY)
            c.exec("INSERT INTO tours(kind, name, created, uuid, draft, difficulty) VALUES ('PLANNED', 'Vigiljoch', 3, 'u2', 1, 'EASY')")
            c.setPlan(7, plan) // a plan copy of another tour: it stays
            assertTrue("favourite" !in c.columns("tours"))
            c.upgrade(7)
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours WHERE favourite=0"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE uuid='u2' AND draft=1 AND difficulty='EASY'"))
            c.assertUpgraded()
            c.upgrade(7)
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours"))
            assertEquals(51, c.count("SELECT COUNT(*) FROM points WHERE tour_id=1")) // 50 + the one assertUpgraded adds
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=7"))
        }
    }

    /**
     * A version 8 database (favourites) gets `tours.days` (multi-day tours, stage 4): every tour, point and plan copy stays,
     * every row reads no days (a normal route); a multi-day route written after the upgrade reads its days back – N, limits,
     * the night marks with their hotel and the description; twice (a half-done upgrade) breaks nothing.
     */
    @Test fun upgradeFrom8AddsDays() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT); c.exec(TourSchema.CREATE_PLAN)
            c.exec(TourSchema.ADD_DIFFICULTY); c.exec(TourSchema.ADD_FAVOURITE)
            c.exec("INSERT INTO tours(kind, name, created, uuid, favourite) VALUES ('PLANNED', 'Brenner', 3, 'u2', 1)")
            assertTrue("days" !in c.columns("tours"))
            c.upgrade(8)
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours WHERE days IS NULL"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE uuid='u2' AND favourite=1"))
            c.assertUpgraded()
            c.upgrade(8)
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours"))
            val days = MultiDay(3, com.onpath.app.routing.DayLimits(300, null), mapOf(1 to com.onpath.app.routing.NightMark.OVERNIGHT,
                2 to com.onpath.app.routing.NightMark(com.onpath.app.routing.Hotel("Gasthof Post", "Dorf 1", "https://b.example/p"))),
                "Drei Tage\nmit Zeilen")
            c.prepareStatement("UPDATE tours SET days=? WHERE uuid='u2'").use { it.setString(1, days.toJson()); it.executeUpdate() }
            val back = c.createStatement().use { s -> s.executeQuery("SELECT days FROM tours WHERE uuid='u2'").use { r -> r.next(); r.getString(1) } }
            assertEquals(days, MultiDay.fromJson(back))
            // unreadable text: no days, never a crash
            assertEquals(null, MultiDay.fromJson("{broken"))
            assertEquals(null, MultiDay.fromJson("""{"days": 0}"""))
            assertEquals(null, MultiDay.fromJson(null))
        }
    }

    /**
     * A version 9 database (multi-day days) gets `tours.anchors` and `tour_plan.anchors` (detour stitch, docs/design/detour-stitch.md
     * §3): every tour, track, plan copy and point stays as it was, every anchors cell is NULL (none); twice (a half-done upgrade)
     * breaks nothing; a version 5 database (no plan table yet) gets the table with the column and no failing step.
     */
    @Test fun upgradeFrom9AddsAnchorsAndLosesNothing() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT)
            c.exec(TourSchema.ADD_DIFFICULTY); c.exec(TourSchema.ADD_FAVOURITE); c.exec(TourSchema.ADD_DAYS)
            c.exec("""CREATE TABLE tour_plan(tour_id INTEGER PRIMARY KEY, name TEXT, activity TEXT NOT NULL, sac INTEGER NOT NULL,
                waypoints TEXT NOT NULL, pinned TEXT, line TEXT, distance REAL NOT NULL DEFAULT 0, ascent REAL NOT NULL DEFAULT 0,
                descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0, source_uuid TEXT, updated INTEGER NOT NULL)""")
            c.exec("INSERT INTO tours(kind, name, created, uuid, waypoints, days) VALUES ('PLANNED', 'Brenner', 3, 'u2', '[]', '{}')")
            c.exec("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, updated) VALUES (1, 'Waalweg', 'HIKE', 2, '[]', 9)")
            assertTrue("anchors" !in c.columns("tours")); assertTrue("anchors" !in c.columns("tour_plan"))
            c.upgrade(9)
            assertTrue("anchors" in c.columns("tours")); assertTrue("anchors" in c.columns("tour_plan"))
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours WHERE anchors IS NULL"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=1 AND anchors IS NULL AND name='Waalweg' AND updated=9"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE uuid='u2' AND days='{}'"))
            assertEquals(50, c.count("SELECT COUNT(*) FROM points WHERE tour_id=1"))
            c.upgrade(9)
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan"))
        }
        // a version 5 database without tour_plan: the table comes with the column
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT); c.upgrade(5)
            assertTrue("anchors" in c.columns("tour_plan")); assertTrue("anchors" in c.columns("tours"))
        }
        // a version 5 database that kept its tour_plan (a downgrade does): the old-shaped table gets the column, rows stay
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT)
            c.exec("""CREATE TABLE tour_plan(tour_id INTEGER PRIMARY KEY, name TEXT, activity TEXT NOT NULL, sac INTEGER NOT NULL,
                waypoints TEXT NOT NULL, pinned TEXT, line TEXT, distance REAL NOT NULL DEFAULT 0, ascent REAL NOT NULL DEFAULT 0,
                descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0, source_uuid TEXT, updated INTEGER NOT NULL)""")
            c.exec("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, updated) VALUES (1, 'Waalweg', 'HIKE', 2, '[]', 9)")
            c.upgrade(5)
            assertTrue("anchors" in c.columns("tour_plan")); assertTrue("anchors" in c.columns("tours"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=1 AND anchors IS NULL AND updated=9"))
            c.upgrade(5) // twice: nothing breaks
        }
        // the onOpen check (TourDb.addColumn over stepsFrom(9)) finds both columns of a version-10 database that lost one
        assertEquals(listOf("tours.anchors", "tour_plan.anchors", "tour_plan.day", "tours.trails", "tour_plan.trails", "points.way", "tours.draft_of", "tours.ways", "tour_plan.ways"), TourSchema.stepsFrom(9).map { "${it.table}.${it.column}" })
    }

    /**
     * 10 → 11 (owner 2026-11-27): `tour_plan.day` – a version-10 database keeps every tour, point and plan copy as it was; the
     * old copies read no day (the tour rode no day of a multi-day route), a new copy with a day shows as the tour's
     * plan_uuid / plan_day; a copy without a day never does.
     */
    @Test fun upgradeFrom10AddsThePlanDayAndLosesNothing() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true); c.exec(TourSchema.ADD_DRAFT)
            c.exec(TourSchema.ADD_DIFFICULTY); c.exec(TourSchema.ADD_FAVOURITE); c.exec(TourSchema.ADD_DAYS); c.exec(TourSchema.ADD_ANCHORS)
            c.exec("""CREATE TABLE tour_plan(tour_id INTEGER PRIMARY KEY, name TEXT, activity TEXT NOT NULL, sac INTEGER NOT NULL,
                waypoints TEXT NOT NULL, pinned TEXT, line TEXT, distance REAL NOT NULL DEFAULT 0, ascent REAL NOT NULL DEFAULT 0,
                descent REAL NOT NULL DEFAULT 0, duration REAL NOT NULL DEFAULT 0, source_uuid TEXT, updated INTEGER NOT NULL, anchors TEXT)""")
            c.exec("INSERT INTO tours(kind, name, created, uuid, waypoints, days, anchors) VALUES ('PLANNED', 'Von Hilden nach München', 3, 'u2', '[]', 'D8', '[]')")
            c.exec("INSERT INTO tour_plan(tour_id, name, activity, sac, waypoints, line, distance, source_uuid, updated, anchors) " +
                "VALUES (1, 'Waalweg', 'HIKE', 2, '[1]', '[2]', 12.5, 'u2', 9, '[3]')")
            assertTrue("day" !in c.columns("tour_plan"))
            c.upgrade(10)
            assertTrue("day" in c.columns("tour_plan"))
            // every row as it was, the new field null
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE id=1 AND name='Waalweg' AND distance=5230.5 AND uuid='u1'"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE uuid='u2' AND days='D8' AND anchors='[]'"))
            assertEquals(50, c.count("SELECT COUNT(*) FROM points WHERE tour_id=1"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=1 AND name='Waalweg' AND waypoints='[1]' AND line='[2]' " +
                "AND distance=12.5 AND source_uuid='u2' AND updated=9 AND anchors='[3]' AND day IS NULL"))
            assertEquals(2, c.count("SELECT COUNT(*) FROM (SELECT ${TourSchema.PLAN_DAY} FROM tours) WHERE plan_uuid IS NULL AND plan_day IS NULL"))
            // a copy with a day: the tour rode that day of route u2
            c.setPlan(1, plan.copy(sourceUuid = "u2", day = 3))
            assertEquals(1, c.count("SELECT COUNT(*) FROM (SELECT id, ${TourSchema.PLAN_DAY} FROM tours) WHERE id=1 AND plan_uuid='u2' AND plan_day=3"))
            // a copy of a whole route (a source, no day): no day
            c.setPlan(1, plan.copy(sourceUuid = "u2", day = null))
            assertEquals(1, c.count("SELECT COUNT(*) FROM (SELECT id, ${TourSchema.PLAN_DAY} FROM tours) WHERE id=1 AND plan_uuid IS NULL AND plan_day IS NULL"))
            // a day without a source is not written
            c.setPlan(1, plan.copy(sourceUuid = null, day = 2))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=1 AND day IS NULL"))
            c.upgrade(10) // twice: nothing breaks
            assertEquals(2, c.count("SELECT COUNT(*) FROM tours"))
        }
    }

    /**
     * Owner 2026-11-07: the copy is a copy – the planned route deleted (or changed) later, the tour still has the plan it
     * followed; a newer version replaces the older (the last version counts); the tour removed for good takes it along.
     */
    @Test fun theFollowedPlanIsACopyThatOutlivesThePlannedRoute() {
        db().use { c ->
            TourSchema.CREATE.forEach { c.exec(it) }
            c.exec("INSERT INTO tours(id, kind, name, created) VALUES (1, 'PLANNED', 'Waalweg', 1)")
            c.exec("INSERT INTO tours(id, kind, name, created) VALUES (2, 'RECORDED', 'Tour', 2)")
            c.setPlan(2, plan)
            c.setPlan(2, plan.copy(waypoints = plan.waypoints + com.onpath.app.gpx.GpxWaypoint(46.69, 11.17, "Meran")))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE tour_id=2"))
            assertTrue("the last version", c.planWaypoints(2)!!.contains("Meran"))
            assertEquals(1, c.count("SELECT ${TourSchema.HAS_PLAN} FROM tours WHERE id=2"))
            assertEquals(0, c.count("SELECT ${TourSchema.HAS_PLAN} FROM tours WHERE id=1"))
            // the planned route deleted for good (TourDb.deleteTour)
            c.exec("DELETE FROM points WHERE tour_id=1"); c.exec("DELETE FROM tours WHERE id=1")
            c.prepareStatement(TourSchema.PLAN_DELETE).use { it.setLong(1, 1); it.executeUpdate() }
            assertTrue(c.planWaypoints(2)!!.contains("Algund"))
            // the tour removed for good: its copy goes with it
            c.exec("DELETE FROM tours WHERE id=2")
            c.prepareStatement(TourSchema.PLAN_DELETE).use { it.setLong(1, 2); it.executeUpdate() }
            assertEquals(0, c.count("SELECT COUNT(*) FROM tour_plan"))
        }
    }

    @Test fun freshDatabaseHasTheColumns() {
        db().use { c ->
            TourSchema.CREATE.forEach { c.exec(it) }
            assertTrue("rides" in c.columns("tours"))
            assertTrue("acc" in c.columns("points"))
            assertTrue("draft" in c.columns("tours"))
            assertTrue("tour_plan" in c.tables())
            assertTrue("difficulty" in c.columns("tours"))
            assertTrue("favourite" in c.columns("tours"))
            assertTrue("days" in c.columns("tours"))
            assertEquals(16, TourSchema.VERSION)
            assertTrue("deleted_tours" in c.tables())
            assertTrue("way" in c.columns("points"))
            assertTrue("draft_of" in c.columns("tours"))
            assertTrue("ways" in c.columns("tours")); assertTrue("ways" in c.columns("tour_plan"))
            assertTrue("day" in c.columns("tour_plan"))
            assertTrue("anchors" in c.columns("tours"))
            assertTrue("anchors" in c.columns("tour_plan"))
            assertEquals(TourSchema.VERSION, TourDb.VERSION)
        }
    }

    /**
     * Review recording M7: a corrupt database replaced by an empty one mid-tour – the tour's row is put back under the
     * SAME id (the service keeps writing points with it), points already written for it are replaced.
     */
    @Test fun aRecordingIsPutBackUnderItsId() {
        db().use { c ->
            TourSchema.CREATE.forEach { c.exec(it) }
            // the fresh database: points of tour 42 arrived, no tour row
            for (i in 0 until 3) c.exec("INSERT INTO points(tour_id, seq, seg, lat, lon) VALUES (42, $i, 0, 46.6, 11.1)")
            assertEquals(0, c.count("SELECT COUNT(*) FROM tours WHERE id=42"))
            // TourDb.rescueRecording: delete its points, insert the row with the id, all points from memory
            c.exec("DELETE FROM points WHERE tour_id=42")
            c.exec("INSERT INTO tours(id, kind, name, created, uuid, pinned, waypoints, sac, state) VALUES (42, 'RECORDED', 'Tour', 1, 'u', '[]', '[]', 2, 'active')")
            for (i in 0 until 10) c.exec("INSERT INTO points(tour_id, seq, seg, lat, lon) VALUES (42, $i, ${i / 5}, 46.6, 11.1)")
            assertEquals(10, c.count("SELECT COUNT(*) FROM points p JOIN tours t ON t.id = p.tour_id WHERE t.id=42"))
            // a later new tour does not take the id
            c.exec("INSERT INTO tours(kind, name, created) VALUES ('PLANNED', 'Next', 2)")
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE id > 42"))
        }
    }

    /**
     * A synced multi-day plan is stored, then routed and stored again by callers that do not know its days (the view
     * model's routing of synced plans): replacePlanned keeps the days unless told to clear them (a plan from the browser
     * that is no multi-day tour any more – DbTourStore.replacePlan).
     */
    @Test fun replacingAPlannedRouteNeverWipesItsDaysUnasked() {
        val db = java.io.File("src/main/java/com/onpath/app/data/TourDb.kt").readText()
        assertTrue(db.substringAfter("fun replacePlanned(").substringBefore("\n    }\n")
            .contains("if (days != null) put(\"days\", days.toJson()) else if (clearDays) putNull(\"days\")"))
        val store = java.io.File("src/main/java/com/onpath/app/plansync/DbTourStore.kt").readText()
        assertTrue(store.contains("clearDays = plan.days == null"))
    }

    /** The service checks the row with every stats save and on the end of the tour. */
    @Test fun theServiceRescuesWhenTheRowIsGone() {
        val svc = java.io.File("src/main/java/com/onpath/app/recording/RecordingService.kt").readText()
        assertTrue(svc.contains("gone = db.updateStats(") && svc.contains("db.rescueRecording(tourId"))
        assertTrue(svc.substringAfter("private fun tick()").substringBefore("\n    }\n").contains("saveStats(\"active\")"))
        assertTrue(svc.substringAfter("private fun finish(").substringBefore("\n    }\n").contains("saveStats(\"done\")"))
    }

    /** 15 → 16: „Wegwahl“ beside the level – no plan from before has one; the `trails` column holds what an older app reads („Fähren meiden“ too). */
    @Test fun upgradeFrom15AddsTheWayChoiceBesideTheLevel() {
        db().use { c ->
            TourSchema.CREATE.forEach { c.exec(it) }
            for (t in listOf("tours", "tour_plan")) c.exec("ALTER TABLE $t DROP COLUMN ways")
            c.exec("INSERT INTO tours(kind, name, created, trails) VALUES ('PLANNED', 'Alt', 2, 5)")
            c.upgrade(15); c.upgrade(15)
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE name='Alt' AND trails=5 AND ways IS NULL"))
            c.setPlan(1, plan.copy(trails = 8 + 4 + 1))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE trails=5 AND ways=1"))
        }
    }

    /** 11 → 12: the level of plans from before stays unknown – a filled value would go out with the sync as an edit of every plan. */
    @Test fun upgradeFrom11LeavesTheMarkedTrailsLevelOfThePlansUnknown() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true)
            c.upgrade(4); c.setPlan(1, plan)
            for (t in listOf("tours", "tour_plan")) c.exec("ALTER TABLE $t DROP COLUMN trails")
            c.exec("INSERT INTO tours(kind, name, created) VALUES ('PLANNED', 'Alt', 2)")
            c.upgrade(11); c.upgrade(11)
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE name='Alt' AND trails IS NULL"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE trails IS NULL AND name='Waalweg'"))
            assertEquals(50, c.count("SELECT COUNT(*) FROM points WHERE tour_id=1"))
        }
    }

    /**
     * 12 → 13 (Chriss 2026-12-02 22:08): `points.way` – what the way of a routed line is like, so the phone times a stored day as
     * the planner does. Every tour and point stays; the points from before have no way (timed as before, until routed again).
     */
    @Test fun upgradeFrom12AddsTheWayOfAPointAndLosesNothing() {
        db().use { c ->
            c.oldSchema(acc = true, rides = true)
            c.upgrade(4); c.setPlan(1, plan)
            c.exec("ALTER TABLE points DROP COLUMN way")
            c.upgrade(12); c.upgrade(12)
            assertTrue("way" in c.columns("points"))
            assertEquals(50, c.count("SELECT COUNT(*) FROM points WHERE tour_id=1 AND way IS NULL AND ele=600"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tours WHERE name='Waalweg' AND distance=5230.5 AND uuid='u1'"))
            assertEquals(1, c.count("SELECT COUNT(*) FROM tour_plan WHERE name='Waalweg'"))
        }
    }
}
