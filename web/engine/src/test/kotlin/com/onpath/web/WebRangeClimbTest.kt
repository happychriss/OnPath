package com.onpath.web

import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLimits
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanDays
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A day's climb is one number (Pixel test 2026-12-05: the day row said ↑ 409 m, the day's profile ↑ 399 m): the big
 * profile's marked range ([WebPace.rangeStats]) counts climb along the whole line with the plan's 10 m filter, the way
 * the days are cut ([PlanDays], [DayLine.upM]) – never a filter started afresh at the range's start.
 */
class WebRangeClimbTest {
    /** 41 points 100 m apart going north, rising evenly 5 m per point (200 m in all). */
    private val line = List(41) { k -> GeoPoint(47.0 + k * 0.000899, 11.0, 500.0 + 5.0 * k) }

    private fun num(json: String, key: String) = Regex("\"$key\":(-?[0-9.]+)").find(json)!!.groupValues[1].toDouble()

    @Test fun aDaysProfileClimbsWhatItsRowSays() {
        val a = Activity.HIKE
        val dl = DayLine.of(line, a)
        // plan points: start, a middle point, finish; two days cut in the middle of the climb
        val pointAt = intArrayOf(0, 20, 40)
        val days = PlanDays.of(dl, pointAt, 2, DayLimits.NONE, emptyMap()).days
        assertEquals(2, days.size)
        for (d in days) {
            val json = WebPace.rangeJson(line, a, d.fromM, d.toM)
            assertEquals("day ${d.number} ascent: $json", d.ascentM, num(json, "upM"), 0.01)
            assertEquals("day ${d.number} descent: $json", d.descentM, num(json, "downM"), 0.01)
        }
        // the page gets the day's ends rounded to 0.1 m (WebDays.view): still the row's number
        val d2 = days[1]
        val json = WebPace.rangeJson(line, a, Math.round(d2.fromM * 10) / 10.0 + 0.04, Math.round(d2.toM * 10) / 10.0 - 0.04)
        assertEquals(json, d2.ascentM, num(json, "upM"), 0.0)
        // the days add up to the whole line's climb, and so does the whole range
        assertEquals(dl.upM.last(), num(WebPace.rangeJson(line, a, 0.0, dl.distM.last()), "upM"), 0.01)
    }

    @Test fun aRangeInsideASegmentTakesItsShare() {
        val a = Activity.HIKE
        val dl = DayLine.of(line, a)
        // half way between points 30 and 31: the climb up to there interpolated on the segment
        val m1 = (dl.distM[30] + dl.distM[31]) / 2
        val m0 = (dl.distM[10] + dl.distM[11]) / 2
        val json = WebPace.rangeJson(line, a, m0, m1)
        assertEquals(json, (dl.upM[30] + dl.upM[31]) / 2 - (dl.upM[10] + dl.upM[11]) / 2, num(json, "upM"), 0.01)
    }

    /** The finger on the profile says the same climb (Pixel 7 check 2026-12-05): the profile JSON's "up" ends at the line's climb. */
    @Test fun theProfilesUpEndsAtTheLinesClimb() {
        val noisy = line.mapIndexed { k, p -> p.copy(ele = p.ele!! + if (k % 2 == 0) 4.0 else -4.0) }
        val json = buildString { with(Engine) { profileJson(com.onpath.app.routing.ProfileData.of(noisy)) } }
        val up = Regex("\"up\":\\[([^\\]]*)\\]").find(json)!!.groupValues[1].split(",").map { it.toDouble() }
        assertEquals(json, com.onpath.app.routing.Planner.climb(noisy).first, up.last(), 0.05)
        assertEquals(0.0, up.first(), 0.0)
    }

    /** A way that ends without heights (a straight leg): the page gets the whole length beside the last height's place (crash in the app 2026-12-27). */
    @Test fun theProfilesTotalIsTheWholeWay() {
        val half = line.mapIndexed { k, p -> if (k > line.size / 2) p.copy(ele = null) else p }
        val json = buildString { with(Engine) { profileJson(com.onpath.app.routing.ProfileData.of(half)) } }
        val dist = Regex("\"dist\":\\[([^\\]]*)\\]").find(json)!!.groupValues[1].split(",").map { it.toDouble() }
        assertEquals(json, com.onpath.app.data.Geo.length(line), num(json, "total"), 0.1)
        assertEquals(json, com.onpath.app.data.Geo.length(line.take(line.size / 2 + 1)), dist.last(), 0.1)
    }
}
