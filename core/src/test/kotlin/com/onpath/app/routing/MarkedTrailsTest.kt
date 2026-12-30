package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** „Markierten Wegen folgen“ (owner 2026-11-27): the BRouter parameters per activity and level, and the fingerprint. */
class MarkedTrailsTest {
    private fun kv(a: Activity, l: Int) = MarkedTrails.keyValues(a, l)

    @Test fun hikePrefersHikingRoutes() {
        assertEquals(mapOf("hiking_routes_preference" to "0.2"), kv(Activity.HIKE, MarkedTrails.LESS))
        assertEquals(mapOf("hiking_routes_preference" to "0.5"), kv(Activity.HIKE, MarkedTrails.STANDARD))
        assertEquals(mapOf("hiking_routes_preference" to "1.0"), kv(Activity.HIKE, MarkedTrails.MORE))
    }

    @Test fun mtbAndEmtbPreferCycleRoutes() {
        for (a in listOf(Activity.MTB, Activity.EMTB)) {
            assertEquals(listOf("0.2", "0.4", "1.0"), (0..2).map { kv(a, it)["cycleroutes_pref"] })
            assertEquals(1, kv(a, MarkedTrails.MORE).size)
        }
    }

    /** touring.brf / trekking.brf: a boolean, passed as a number (BRouter parses every key-value with Float.parseFloat). */
    @Test fun touringAndTrekkingStickToCycleRoutesOnlyAtMore() {
        for (a in listOf(Activity.BIKE_TOURING, Activity.EBIKE, Activity.BIKE_TREKKING)) {
            assertEquals(listOf("0", "0", "1"), (0..2).map { kv(a, it)["stick_to_cycleroutes"] })
        }
        Activity.entries.forEach { a -> (0..2).forEach { l -> kv(a, l).values.forEach { it.toFloat() } } }
    }

    @Test fun anUnknownLevelIsStandard() {
        assertEquals(kv(Activity.HIKE, MarkedTrails.STANDARD), kv(Activity.HIKE, 7))
        assertEquals(MarkedTrails.STANDARD, MarkedTrails.of(-1))
    }

    @Test fun theFingerprintChangesWithTheLevel() {
        val read: (String) -> ByteArray = { n -> "profile $n".encodeToByteArray() }
        val fps = (0..2).map { RoutingFingerprint.of(read, trails = it) }
        assertEquals("three levels, three fingerprints", 3, fps.toSet().size)
        assertEquals("the default is Standard", RoutingFingerprint.of(read), fps[MarkedTrails.STANDARD])
        assertNotEquals(fps[0], fps[2])
        assertEquals("a broken level fingerprints as Standard", fps[1], RoutingFingerprint.of(read, trails = 11))
    }

    /** „Fähren meiden“ (Chriss 2026-12-08): the level + NO_FERRIES, one value; every profile gets allow_ferries 0, the level stays. */
    @Test fun avoidingFerriesIsTheLevelPlusFour() {
        for (l in 0..2) {
            val v = MarkedTrails.withFerriesAvoided(l, true)
            assertEquals(l + MarkedTrails.NO_FERRIES, v)
            assertEquals(l, MarkedTrails.level(v)); assertEquals(true, MarkedTrails.avoidsFerries(v)); assertEquals(false, MarkedTrails.avoidsFerries(l))
            assertEquals(l, MarkedTrails.withFerriesAvoided(v, false))
            for (a in Activity.entries) {
                assertEquals("0", kv(a, v)["allow_ferries"])
                assertEquals(kv(a, l), kv(a, v) - "allow_ferries")
                assertEquals(null, kv(a, l)["allow_ferries"])
            }
        }
        assertEquals(MarkedTrails.STANDARD, MarkedTrails.of(3)); assertEquals(MarkedTrails.STANDARD, MarkedTrails.of(7))
        val read: (String) -> ByteArray = { n -> "profile $n".encodeToByteArray() }
        assertNotEquals("another route, another fingerprint", RoutingFingerprint.of(read, trails = 1), RoutingFingerprint.of(read, trails = 5))
        // the plan carries it (PlanCode tag 8); an old reader takes 4…6 as unknown
        val plan = SharedPlan(listOf(GeoPoint(52.7, 5.29), GeoPoint(52.88, 5.36)), Activity.BIKE_TOURING, trails = 5)
        assertEquals(5, PlanCode.decode(PlanCode.encode(plan))!!.trails)
    }

    /** „Wegwahl“ (owner 2026-12-30): without a choice every parameter and the fingerprint are those of 0.18.25 (fixed here). */
    @Test fun withoutAWayChoiceNothingChanges() {
        for (a in Activity.entries) for (v in listOf(0, 1, 2, 4, 5, 6)) {
            val ways = setOf("consider_forest", "consider_noise", "consider_town", "path_preference", "Offroad_factor", "unpavedPenalty")
            assertEquals("$a $v", emptySet<String>(), kv(a, v).keys intersect ways)
            assertEquals("$a $v", if (v >= 4) 2 else 1, kv(a, v).size)
        }
        val read: (String) -> ByteArray = { n -> "profile $n".encodeToByteArray() }
        assertEquals(OLD_FINGERPRINTS, listOf(0, 1, 2, 4, 5, 6).map { RoutingFingerprint.of(read, brouter = "b", planner = 1, trails = it) })
    }

    @Test fun aWayChoiceAddsItsParametersWhereTheActivityOffersIt() {
        val nature = mapOf("consider_forest" to "1", "consider_noise" to "1", "consider_town" to "1")
        fun added(a: Activity, v: Int) = kv(a, v) - kv(a, MarkedTrails.STANDARD).keys
        val natureOn = WayChoice.withNature(MarkedTrails.STANDARD, true)
        val less = WayChoice.withAsphalt(MarkedTrails.STANDARD, MarkedTrails.LESS)
        val more = WayChoice.withAsphalt(MarkedTrails.STANDARD, MarkedTrails.MORE)
        assertEquals(setOf("path_preference"), added(Activity.HIKE, less).keys)
        assertEquals(setOf("Offroad_factor"), added(Activity.HIKE, more).keys)
        for (a in listOf(Activity.HIKE, Activity.BIKE_TOURING, Activity.EBIKE, Activity.BIKE_TREKKING)) assertEquals(nature, added(a, natureOn))
        for (a in listOf(Activity.BIKE_TOURING, Activity.EBIKE, Activity.BIKE_TREKKING)) {
            assertEquals(setOf("unpavedPenalty"), added(a, less).keys)
            assertEquals("not offered by bike: does nothing", emptyMap<String, String>(), added(a, more))
        }
        for (a in listOf(Activity.MTB, Activity.EMTB)) for (v in listOf(natureOn, less, more)) assertEquals(emptyMap<String, String>(), added(a, v))
        // BRouter parses every value as a number
        WayChoice.WEIGHTS.values.forEach { by -> by.values.forEach { it.values.forEach(String::toFloat) } }
    }

    /** One value: the level, „Fähren meiden“, asphalt and nature change independently of each other; another choice, another fingerprint. */
    @Test fun theChoicesLiveSideBySide() {
        val all = (0 until 64).filter(MarkedTrails::isValid)
        assertEquals("3 levels × ferries × nature × 3 asphalt", 36, all.size)
        val read: (String) -> ByteArray = { n -> "profile $n".encodeToByteArray() }
        assertEquals(36, all.map { RoutingFingerprint.of(read, trails = it) }.toSet().size)
        for (v in all) {
            fun parts(x: Int) = listOf(MarkedTrails.level(x), MarkedTrails.avoidsFerries(x), WayChoice.nature(x), WayChoice.asphalt(x))
            val p = parts(v)
            for (l in 0..2) {
                assertEquals(listOf(l) + p.drop(1), parts(MarkedTrails.withLevelOf(v, l)))
                assertEquals(p.take(3) + l, parts(WayChoice.withAsphalt(v, l)))
            }
            for (on in listOf(true, false)) {
                assertEquals(listOf(p[0], on, p[2], p[3]), parts(MarkedTrails.withFerriesAvoided(v, on)))
                assertEquals(listOf(p[0], p[1], on, p[3]), parts(WayChoice.withNature(v, on)))
            }
        }
        for (v in listOf(3, 7, 11, 48, 49, 64, -1)) assertEquals("$v is broken", MarkedTrails.STANDARD, MarkedTrails.of(v))
    }

    private companion object {
        /** RoutingFingerprint of 0.18.25 for the levels 0, 1, 2, 4, 5, 6 with the profiles above. */
        val OLD_FINGERPRINTS = listOf("r1-ca3dfd3875ba", "r1-31af3fbf9048", "r1-9dab0b539e6b", "r1-a03c84979d6c", "r1-be78d7594776", "r1-fba2c33ca4a0")
    }
}
