package com.onpath.app.routing

import com.onpath.app.backup.BackupCodec
import com.onpath.app.backup.BackupMeta
import com.onpath.app.data.AppSettings
import com.onpath.app.data.KeyValueStore
import com.onpath.app.data.SettingKeys
import com.onpath.app.data.StoredSettings
import com.onpath.app.data.Tour
import com.onpath.app.data.TourJson
import com.onpath.app.data.TourKind
import com.onpath.app.data.TourPlan
import com.onpath.app.gpx.GpxWaypoint
import com.onpath.app.navigation.NavKind
import com.onpath.app.navigation.NavSession
import com.onpath.app.navigation.NavSessionStore
import com.onpath.app.plansync.RouteItems
import com.onpath.app.sync.SyncFormat
import com.onpath.app.sync.SyncItem
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where a plan's routing value leaves the app or an older app may read it: the old place holds only what every app since 0.18.19
 * knows (level + „Fähren meiden“), the „Wegwahl“ stands beside it ([WayChoice.code]). A value with the new bits there would be
 * unknown to an older app, and the plan would lose „Fähren meiden“.
 */
class WayChoiceStorageTest {
    /** Standard, „Fähren meiden“, more nature. */
    private val v = 1 + MarkedTrails.NO_FERRIES + WayChoice.NATURE
    private val points = listOf(GeoPoint(46.6717, 11.15), GeoPoint(46.6879, 11.1111))
    private val stops = points.map { GpxWaypoint(it.lat, it.lon, null) }
    private val tour = Tour(1, TourKind.PLANNED, "Tour", 1L, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, "done", stops, uuid = "u", trails = v)

    @Test fun tag8OfThePlanCodeHoldsFive() {
        val code = PlanCode.encode(SharedPlan(points, Activity.HIKE, trails = v))
        assertEquals(5, PlanCode.decode(code, knownTags = 8)!!.trails)
        assertEquals(v, PlanCode.decode(code)!!.trails)
    }

    @Test fun aSyncedPlanIsReadAsFiveByAnOlderApp() {
        val item = SyncItem("A".repeat(22), 1L, "A".repeat(11), plan = RouteItems.planOf(tour))
        val code = SyncFormat.decode(SyncFormat.encode(item))!!.plan!!
        assertEquals(5, PlanCode.decode(code, knownTags = 11)!!.trails)
        assertEquals(v, PlanCode.decode(code)!!.trails)
    }

    @Test fun theRecordsOnThePhoneHoldFiveAndTheChoiceBeside() {
        val backup = BackupCodec.toJson(BackupMeta.of(tour, emptyList()))
        assertEquals(5, backup.getInt("trails")); assertEquals(v, BackupCodec.fromJson(backup)!!.trails)
        val plan = TourPlan(name = "Tour", activity = "HIKE", sac = 2, waypoints = stops, trails = v).toJson()
        assertEquals(5, plan.getInt("trails")); assertEquals(v, TourPlan.fromJson(plan)!!.trails)
        val session = NavSessionStore.toJson(NavSession.start(NavKind.PLAN, "Tour", Activity.HIKE, 2, points, trails = v))
        assertEquals(5, session.getInt("trails")); assertEquals(v, NavSessionStore.fromJson(session)!!.trails)
        // none known stays none
        assertEquals(null, NavSessionStore.fromJson(NavSessionStore.toJson(NavSession.start(NavKind.PLAN, "Tour", Activity.HIKE, 2, points)))!!.trails)
    }

    /** No column of its own: `trails` holds five, the choice goes with the waypoints, where an older app skips the key. */
    @Test fun theDatabaseHoldsFiveAndTheChoiceWithTheWaypoints() {
        val db = com.onpath.app.testkit.JdbcTours()
        fun row(table: String, where: String) = db.db.createStatement().use { s ->
            s.executeQuery("SELECT trails FROM $table WHERE $where").use { it.next(); it.getInt(1) } }
        val id = db.insertTour(TourKind.PLANNED, "Tour", "HIKE", 2, waypoints = stops, trails = v)
        assertEquals(5, row("tours", "id=$id")); assertEquals(v, db.getTour(id)!!.trails); assertEquals(stops, db.getTour(id)!!.waypoints)
        assertEquals(true, db.replacePlanned(id, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, emptyList(), stops, trails = 2 + WayChoice.LESS_ASPHALT))
        assertEquals(2, row("tours", "id=$id")); assertEquals(18, db.getTour(id)!!.trails)
        // stored again without a word about it (the phone routed a synced plan): the level and the choice stay
        assertEquals(true, db.replacePlanned(id, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, emptyList(), stops))
        assertEquals(18, db.getTour(id)!!.trails)
        // saved again without a choice: gone
        assertEquals(true, db.replacePlanned(id, "HIKE", 2, 1.0, 0.0, 0.0, 1.0, emptyList(), stops, trails = 5))
        assertEquals(5, db.getTour(id)!!.trails)
        db.setTourPlan(id, TourPlan(name = "Tour", activity = "HIKE", sac = 2, waypoints = stops, trails = v))
        assertEquals(5, row("tour_plan", "tour_id=$id")); assertEquals(v, db.getTourPlan(id)!!.trails)
        // a plan without a choice is written as before, byte for byte
        assertEquals("""[{"lat":46.6717,"lon":11.15},{"lat":46.6879,"lon":11.1111}]""".let(::keys), keys(TourJson.waypointsToJson(stops)))
    }

    private fun keys(json: String) = org.json.JSONArray(json).let { a -> (0 until a.length()).map { a.getJSONObject(it).toMap() } }

    @Test fun theOpenPlanAndTheDevicesOwnSetting() {
        val kept = HashMap<String, Any?>()
        val editor = object : KeyValueStore.Editor {
            private fun set(k: String, x: Any?) = apply { kept[k] = x }
            override fun putString(key: String, value: String?) = set(key, value)
            override fun putStringSet(key: String, value: Set<String>?) = set(key, value)
            override fun putInt(key: String, value: Int) = set(key, value)
            override fun putLong(key: String, value: Long) = set(key, value)
            override fun putFloat(key: String, value: Float) = set(key, value)
            override fun putBoolean(key: String, value: Boolean) = set(key, value)
            override fun remove(key: String) = apply { kept.remove(key) }
            override fun apply() = Unit
        }
        val store = object : KeyValueStore {
            override fun contains(key: String) = key in kept
            override fun getString(key: String, default: String?) = kept[key] as String? ?: default
            override fun getStringSet(key: String, default: Set<String>?) = default
            override fun getInt(key: String, default: Int) = kept[key] as Int? ?: default
            override fun getLong(key: String, default: Long) = default
            override fun getFloat(key: String, default: Float) = default
            override fun getBoolean(key: String, default: Boolean) = default
            override fun edit() = editor
        }
        StoredSettings.setPlanTrails(store, v)
        assertEquals("what 0.18.25 reads after a step back", 5, kept[SettingKeys.PLAN_TRAILS])
        assertEquals(v, StoredSettings.planTrails(store))
        StoredSettings.setPlanTrails(store, 5)
        assertEquals("a plan without a choice leaves none behind", 5, StoredSettings.planTrails(store))
        StoredSettings.setPlanTrails(store, null)
        assertEquals(null, StoredSettings.planTrails(store))
        // Settings → „Wanderrouten folgen“ is a level alone: a plan's bits never get into the device's setting
        assertEquals(MarkedTrails.STANDARD, AppSettings.markedTrailsOf(v))
    }

    @Test fun theTwoPartsMakeTheValueAgain() {
        for (x in (0 until 64).filter(MarkedTrails::isValid)) assertEquals(x, WayChoice.join(MarkedTrails.plain(x), WayChoice.code(x)))
        assertEquals("not known", null, WayChoice.join(null, 1))
        assertEquals("less and more at once = none", 5, WayChoice.join(5, 6))
        assertEquals("a newer app's bit is ignored", v, WayChoice.join(5, 9))
    }
}
