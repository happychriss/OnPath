package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The parameters the router (planning, re-routing and the tour suggestions) is run with, per activity. */
class RouterKeyValuesTest {
    private fun kv(a: Activity, sac: Int = 2, trails: Int = MarkedTrails.STANDARD) = RouterRules.keyValues(a, sac, trails)

    @Test fun everyActivityGetsTheSharedParameters() {
        for (a in Activity.values()) {
            val m = kv(a)
            assertEquals("4", m["turnInstructionMode"])
            assertEquals("1", m["correctMisplacedViaPoints"])
            assertEquals("1", m["processUnusedTags"])
            assertEquals("0", m["use_dynamic_range"])
            assertEquals("1000", m["waypointCatchingRange"])
            assertEquals(RouterRules.viaCorrectionM(a).toInt().toString(), m["correctMisplacedViaPointsDistance"])
        }
    }

    @Test fun electricBikesCarryPowerSpeedAndMass() {
        assertEquals(listOf("180", "25", "110"), kv(Activity.EBIKE).let { listOf(it["bikerPower"], it["maxSpeed"], it["totalMass"]) })
        assertEquals(listOf("180", "25", "115"), kv(Activity.EMTB).let { listOf(it["bikerPower"], it["maxSpeed"], it["totalMass"]) })
        assertFalse(kv(Activity.BIKE_TOURING).containsKey("bikerPower"))
    }

    @Test fun hikingCarriesTheSacLimitAndPrefersAtMostT3() {
        assertEquals("2" to "2", kv(Activity.HIKE, 2).let { it["SAC_scale_limit"] to it["SAC_scale_preferred"] })
        assertEquals("5" to "3", kv(Activity.HIKE, 5).let { it["SAC_scale_limit"] to it["SAC_scale_preferred"] })
        assertEquals("5" to "3", kv(Activity.HIKE, 9).let { it["SAC_scale_limit"] to it["SAC_scale_preferred"] })
        assertEquals("1", kv(Activity.HIKE, 0)["SAC_scale_limit"])
        assertFalse(kv(Activity.MTB).containsKey("SAC_scale_limit"))
    }

    @Test fun markedTrailsParametersAreIncluded() {
        for (a in Activity.values()) for (t in 0..2) assertEquals(MarkedTrails.keyValues(a, t), kv(a, 2, t).filterKeys { it in MarkedTrails.keyValues(a, t).keys })
    }
}
