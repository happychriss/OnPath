package com.onpath.web

import com.onpath.app.routing.Activity
import com.onpath.app.routing.MarkedTrails
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.SharedPlan
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A plan carries its „Markierten Wegen folgen“ level (Chriss 2026-11-29 21:43, thread „Tag 4 auf dem Handy
 * richtigstellen“: München → Venedig gave 605 km in the browser on „Mehr“ and 610 km on the phone on „Standard“ – the
 * opening device's setting decided the line). PlanCode tag 8: the page reads it on open and routes with it (main.ts
 * planTrails), this browser's setting only for a new plan; a code the page writes carries the plan's level, an old plan's none.
 */
class WebPlanTrailsTest {
    private val pts = "46.600000,11.200000;46.650000,11.200000;46.700000,11.200000"
    private val plain = PlanCode.encode(SharedPlan(Engine.parsePoints(pts), Activity.BIKE_TOURING, 2, emptySet(), emptyMap(), "München – Venedig"))

    @After fun tidy() { Engine.setMarkedTrails(MarkedTrails.STANDARD) }

    @Test fun theOpenedPlanSaysItsLevel() {
        assertTrue(Engine.planParse("p=$plain"), Engine.planParse("p=$plain").contains("\"trails\":null"))
        for (level in 0..2) {
            val code = PlanCode.encode(PlanCode.decode(plain)!!.copy(trails = level))
            val json = Engine.planParse("p=$code")
            assertTrue(json, json.contains("\"trails\":$level"))
        }
    }

    @Test fun everyCodeThePageWritesCarriesThePlansLevel() {
        for (level in 0..2) {
            assertEquals(level, PlanCode.decode(Engine.planCode(pts, "BIKE_TOURING", 2, "", "", "x", "", level))!!.trails)
            assertEquals(level, PlanCode.decode(WebDays.planCode(pts, "BIKE_TOURING", 2, "", "", "x", "d\t2", "", level, ""))!!.trails)
        }
    }

    @Test fun anOldPlansCodeComesBackWithoutALevel() {
        // saved before the field (the phone's DB null): never filled in with this browser's – the same code comes back
        Engine.setMarkedTrails(MarkedTrails.MORE)
        assertEquals(plain, Engine.planCode(pts, "BIKE_TOURING", 2, "", "", "München – Venedig", "", -1))
        assertNull(PlanCode.decode(WebDays.planCode(pts, "BIKE_TOURING", 2, "", "", "x", "d\t2", "", -1, ""))!!.trails)
    }

    @Test fun aStoredTripSharedFromMeineTourenKeepsItsDayEnds() {
        // not routed here: the ends it came with go along as they are (planParse "ends" → encode)
        val trip = PlanCode.decode(plain)!!.copy(days = 2, openEnds = listOf(com.onpath.app.routing.OpenEnd(0, 46.62, 11.2)))
        val json = Engine.planParse("p=" + PlanCode.encode(trip))
        val ends = Regex("\"ends\":\"([^\"]*)\"").find(json)!!.groupValues[1]
        val back = PlanCode.decode(WebDays.planCode("47.000000,11.000000;47.050000,11.000000;47.100000,11.000000", "BIKE_TOURING", 2, "", "", "x",
            "d\t2", "", 1, ends))!!
        assertEquals(trip.openEnds, back.openEnds)
        assertNull(PlanCode.decode(WebDays.planCode(pts, "BIKE_TOURING", 2, "", "", "x", "d\t2", "", 1, "broken"))!!.openEnds)
    }
}
