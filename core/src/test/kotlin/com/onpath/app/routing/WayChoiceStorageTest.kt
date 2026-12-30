package com.onpath.app.routing

import com.onpath.app.backup.BackupCodec
import com.onpath.app.backup.BackupMeta
import com.onpath.app.data.AppSettings
import com.onpath.app.data.KeyValueStore
import com.onpath.app.data.SettingKeys
import com.onpath.app.data.StoredSettings
import com.onpath.app.data.Tour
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
