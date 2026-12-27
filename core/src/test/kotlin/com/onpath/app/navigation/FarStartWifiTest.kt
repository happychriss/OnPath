package com.onpath.app.navigation

import com.onpath.app.navigation.Trace.fix
import com.onpath.app.navigation.Trace.line
import com.onpath.app.navigation.Trace.pt
import com.onpath.app.routing.Activity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * „Zu weit zum Hinführen“ already on the Wi-Fi position (Chriss 2026-11-29 20:57 / 21:58: 476 km from the route, indoors, no
 * box): only when the start is too far even at the outer edge of the accuracy. The fix still never reaches the recording
 * service; the answer does, so GPS does not ask again.
 */
class FarStartWifiTest {
    private val route = line(0.0 to 0.0, 2_700.0 to 0.0)
    private fun session(a: Activity) = NavSession.start(NavKind.PLAN, "t", a, 2, route, listOf(pt(0.0, 0.0), pt(2_700.0, 0.0)))
    private fun state(a: Activity) = Navigator(session(a)).state
    private fun wifi(accM: Int) = Provisional.Fix(Provisional.Source.WIFI, accM)
    private fun ask(m: Double, a: Activity, accM: Int = 80) = FarLead.onProvisional(state(a), pt(-m, 0.0), wifi(accM))

    @Test fun farAwayOnWifiShowsTheBoxWithoutHinfuehren() {
        val p = ask(476_000.0, Activity.HIKE)!!
        assertTrue(p.tooFar)
        assertEquals(476_000.0, p.distanceM, 2_000.0)
        assertEquals(90.0, p.bearingDeg, 5.0)
        // once shown it stands (Chriss 2026-12-27): ±400 m or no new position (no provisional fix), then GPS on a phone lying still
        val hint = FarHint(); val s = state(Activity.HIKE); val at = pt(-476_000.0, 0.0)
        val first = hint.shown(1, s, at, wifi(80)) as NavPrompt.FarStart
        assertEquals("the last known number", first, hint.shown(1, s, null, null))
        assertEquals("another place counts", 300_000.0, (hint.shown(1, s, pt(-300_000.0, 0.0), null) as NavPrompt.FarStart).distanceM, 2_000.0)
        // it goes: at the start, near enough for the service's question, another route, the tour's end
        assertNull(hint.shown(1, s.copy(session = s.session!!.copy(reached = true)), null, null))
        assertNull("stays gone", hint.shown(1, s, null, null))
        hint.shown(1, s, at, wifi(80)); assertNull(hint.shown(1, s, pt(-20_000.0, 0.0), null))
        // the same tour's route read again (a new token, Chriss' phone 12:09: GPS lost, lying still): it stands; one that starts here: gone
        fun again(x: Double) = s.copy(session = NavSession.start(NavKind.PLAN, "t", Activity.HIKE, 2, line(x to 0.0, x + 2_700.0 to 0.0), emptyList()).copy(token = 99))
        hint.shown(1, s, at, wifi(80)); assertEquals(first, hint.shown(1, again(0.0), null, null))
        assertNull(hint.shown(1, again(-476_000.0), null, null))
        hint.shown(1, s, at, wifi(80)); hint.shown(null, null, null, null); assertNull(hint.shown(2, s, null, null))
    }

    /** At the edge (30 km on foot, 80 km by bike): not while the start may be near enough inside the accuracy circle. */
    @Test fun atTheLimitTheAccuracyDecides() {
        for ((a, max) in listOf(Activity.HIKE to 30_000.0, Activity.BIKE_TOURING to 80_000.0, Activity.MTB to 80_000.0)) {
            // the flat test plane is a little off the great circle here: measure, then place it 100 m beyond the limit
            val x = (max + 100.0) * max / com.onpath.app.data.Geo.distance(pt(-max, 0.0), route.first())
            val over = (com.onpath.app.data.Geo.distance(pt(-x, 0.0), route.first()) - max).toInt()
            assertTrue("the place lies just beyond the limit: $over", over in 90..110)
            assertNull("$a: inside the circle it may still be near enough", ask(x, a, over + 5))
            assertNotNull("$a: too far at the outer edge too", ask(x, a, over - 5))
            assertNull("$a: nearer than the limit", ask(max - 500.0, a, 20))
        }
    }

    /** Near enough = „Hinführen“ is possible: that question waits for GPS as before. */
    @Test fun nearerWaitsForGps() = assertNull(ask(20_000.0, Activity.HIKE))

    @Test fun onlyWhileTheRouteWasNeverReachedAndNothingElseIsAsked() {
        val s = state(Activity.HIKE)
        assertNull("no provisional position", FarLead.onProvisional(s, pt(-476_000.0, 0.0), null))
        assertNull("no place", FarLead.onProvisional(s, null, wifi(80)))
        assertNull("reached", FarLead.onProvisional(s.copy(session = s.session!!.copy(reached = true)), pt(-476_000.0, 0.0), wifi(80)))
        assertNull("a question is open", FarLead.onProvisional(s.copy(prompt = NavPrompt.Searching), pt(-476_000.0, 0.0), wifi(80)))
        assertNull("no route", FarLead.onProvisional(null, pt(-476_000.0, 0.0), wifi(80)))
    }

    /** „Ohne Route weiter“ on the Wi-Fi box: gone, and GPS does not ask the same again. */
    @Test fun theAnswerHoldsWhenGpsComes() {
        val nav = Navigator(session(Activity.HIKE))
        val hint = FarHint()
        hint.shown(1, nav.state, pt(-476_000.0, 0.0), wifi(80))
        val p = hint.shown(1, nav.state, null, null) as NavPrompt.FarStart // the standing one, GPS there meanwhile
        nav.justRecord(p.id)
        assertNull("answered: the standing hint goes too", hint.shown(1, nav.state, null, null))
        assertNull("answered: the box goes", FarLead.onProvisional(nav.state, pt(-476_000.0, 0.0), wifi(80)))
        (0 until 40).forEach { nav.onFix(fix(-476_000.0, 0.0, it * 1000L)) }
        assertNull("GPS asks nothing", nav.prompt)
    }

    /** A stale tap (another question's id, or no far start any more) changes nothing. */
    @Test fun aStaleAnswerChangesNothing() {
        val nav = Navigator(session(Activity.HIKE))
        nav.justRecord(7)
        (0 until 40).forEach { nav.onFix(fix(-476_000.0, 0.0, it * 1000L)) }
        val p = nav.prompt as NavPrompt.FarStart
        nav.justRecord(FarLead.PROVISIONAL_ID)   // the GPS box came in the same moment: the tap meant the same question
        assertNull(nav.prompt)
        assertTrue(p.id != FarLead.PROVISIONAL_ID)
    }
}
