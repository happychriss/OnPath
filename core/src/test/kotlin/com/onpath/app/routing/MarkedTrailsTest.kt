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
        assertEquals("a broken level fingerprints as Standard", fps[1], RoutingFingerprint.of(read, trails = 9))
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
}

