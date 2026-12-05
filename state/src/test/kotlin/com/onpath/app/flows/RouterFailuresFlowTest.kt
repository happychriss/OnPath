package com.onpath.app.flows

import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.LegCache
import com.onpath.app.routing.NotRoutedRetry
import com.onpath.app.routing.RouteCancel
import com.onpath.app.routing.RouterRules
import com.onpath.app.testkit.ProblemsRule
import com.onpath.app.testkit.RealLife
import com.onpath.app.testkit.RouterFailure
import com.onpath.app.ui.plan.PlanRecalcState
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.plan_err_busy
import com.onpath.strings.plan_err_no_data
import com.onpath.strings.plan_leg_error
import com.onpath.strings.plan_leg_no_path
import com.onpath.strings.plan_leg_not_routed
import com.onpath.strings.plan_leg_took_too_long
import com.onpath.strings.plan_leg_too_long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Flow 5 of the test review 2026-12-05 („Tests auf das Wesentliche“ (b)): the router's failures as the user sees them. Every
 * failure kind the real router has ([RouterFailure], as BRouterEngine says it – no route, point not on a way, no routing data,
 * not enough memory, too long, unexpected, engine broken, busy, time limit – and a cancel) on the first leg of a plan, the
 * second leg fine. What the user gets is checked, nothing inside:
 * - the sentence on the plan sheet ([com.onpath.app.routing.PlannedRoute.error], words only from the strings),
 * - whether the leg is kept as „no way“ (never routed again by itself) or tried again once by itself and then offered
 *   „Route erneut berechnen“ ([NotRoutedRetry], the button),
 * - „kein Weg“ only where the router really said there is none.
 * The app (PlanRecalcSlice) and the planner page (WebApi.plan) both route through [PlanRecalcState.route] and hold one
 * [NotRoutedRetry]: this table is the shared code of both. The planner's page itself: noway-smoke (a real no way in the browser,
 * the silent try).
 */
class RouterFailuresFlowTest {
    @get:Rule val problems = ProblemsRule()

    private val saved = java.util.Locale.getDefault()
    @Before fun german() { java.util.Locale.setDefault(java.util.Locale.GERMANY) }
    @org.junit.After fun back() { java.util.Locale.setDefault(saved) }

    /** Meran → Lana → Bozen (made-up stops, ~10 km legs). */
    private val a = GeoPoint(46.6717, 11.1500)
    private val b = GeoPoint(46.6150, 11.1600)
    private val c = GeoPoint(46.4983, 11.3548)

    /** What the user sees after a plan run whose first leg fails with [fail] (null = a cancel of that leg's search). */
    private data class Seen(val sentence: String?, val keptAsNoWay: Boolean, val firstRun: NotRoutedRetry.Step, val secondRun: NotRoutedRetry.Step)

    private fun seen(fail: RouterFailure?): Seen {
        val life = RealLife(msPerKm = 10, cancelMs = 0)
        life.router.failWith = { call -> fail?.takeIf { call.waypoints.first() == a } }
        if (fail == null) life.router.fail = { call -> if (call.waypoints.first() == a) RouterRules.CANCELLED else null }
        val run = PlanRecalcState.Run(gen = 1, pts = listOf(a, b, c), pins = emptySet(), act = Activity.BIKE_TOURING, level = 2,
            rounds = 1, askAtLimit = false, f = com.onpath.app.time.Factors(), started = 0L, changeBefore = null, standBefore = null)
        val route = PlanRecalcState.route(run, life.router, LegCache(), RouteCancel(), { _, _ -> }).result.route
        val retry = NotRoutedRetry()
        val first = retry.after(route.notWorkedOut)
        val second = retry.after(route.notWorkedOut) // the silent try failed the same way
        return Seen(route.error, route.noRoute.isNotEmpty(), first, second)
    }

    private fun leg(why: String) = Txt.s(Res.string.plan_leg_error, 1, 2, why)

    private val noWay get() = Txt.s(Res.string.plan_leg_no_path)
    private val notRouted get() = Txt.s(Res.string.plan_leg_not_routed, 1, 2)
    private val NONE = NotRoutedRetry.Step.NONE

    /** The catalogue: every kind, the sentence the user reads, kept as no way or not, the silent try and the button. */
    @Test fun everyRouterFailureAsTheUserSeesIt() {
        val want = mapOf(
            // the router ran and said there is no way: „kein Weg“, kept – never routed again by itself, no button
            RouterFailure.NO_WAY to Seen(leg(noWay), true, NONE, NONE),
            RouterFailure.NOT_MAPPED to Seen(leg(noWay), true, NONE, NONE),
            // the routing data is not there yet: the map's sentence, nothing about the way
            RouterFailure.NO_DATA to Seen(Txt.s(Res.string.plan_err_no_data), false, NONE, NONE),
            // a memory limit / a leg too long: what helps (a point in between), never „kein Weg“
            RouterFailure.MEMORY to Seen(leg(Txt.s(Res.string.plan_leg_too_long)), false, NONE, NONE),
            RouterFailure.TOO_LONG to Seen(leg(Txt.s(Res.string.plan_leg_too_long)), false, NONE, NONE),
            // no answer about the way: one sentence, once more by itself, then „Route erneut berechnen“
            RouterFailure.UNEXPECTED to Seen(notRouted, false, NotRoutedRetry.Step.AGAIN, NotRoutedRetry.Step.ASK),
            RouterFailure.ENGINE to Seen(notRouted, false, NotRoutedRetry.Step.AGAIN, NotRoutedRetry.Step.ASK),
            // the router was busy with another route (captain 2026-12-05): its own sentence – never „dauerte zu lange“, never
            // „kein Weg“ –, no answer about the way: once more by itself when the router is free, then the button
            RouterFailure.BUSY to Seen(Txt.s(Res.string.plan_err_busy), false, NotRoutedRetry.Step.AGAIN, NotRoutedRetry.Step.ASK),
        )
        for ((f, w) in want) assertEquals("$f", w, seen(f))
    }

    /** „kein Weg“ only for a real router answer – for every other kind, the cancel too, never; and only those are kept as no way. */
    @Test fun noWayOnlyWhereTheRouterSaidSo() {
        val real = setOf(RouterFailure.NO_WAY, RouterFailure.NOT_MAPPED)
        for (f in RouterFailure.entries.map { it as RouterFailure? } + null) {
            val s = seen(f)
            val says = s.sentence?.contains(noWay) == true
            assertEquals("${f ?: "CANCEL"}: „kein Weg“ (${s.sentence})", f in real, says)
            if (f != null) assertEquals("${f}: kept as no way", f in real, s.keptAsNoWay)
            assertTrue("${f ?: "CANCEL"}: a sentence from the strings, never the router's own text (${s.sentence})",
                s.sentence == null || !s.sentence.contains("Exception") && !s.sentence.contains("FakeRoutingEngine"))
        }
    }

    /** A time limit and a busy router: the plan keeps straight lines for now and says so – nothing is kept as no way. */
    @Test fun aTimeLimitOrABusyRouterKeepsNothingAsNoWay() {
        for (f in listOf(RouterFailure.TIMEOUT)) {
            val s = seen(f)
            assertTrue("$f: a sentence (${s.sentence})", s.sentence != null && !s.sentence.contains(noWay))
            assertEquals("$f: not kept, not offered", Triple(false, NONE, NONE), Triple(s.keptAsNoWay, s.firstRun, s.secondRun))
        }
        assertTrue("the time limit says it took too long", seen(RouterFailure.TIMEOUT).sentence!!.contains(Txt.s(Res.string.plan_leg_took_too_long)))
        val busy = seen(RouterFailure.BUSY)
        assertTrue("a busy router never says it took too long (${busy.sentence})", busy.sentence?.contains(Txt.s(Res.string.plan_leg_took_too_long)) != true)
        assertEquals("a busy router is not kept as no way", false, busy.keptAsNoWay)
    }

    /** A cancel (a newer edit, the user's „Abbrechen“): no „kein Weg“, no silent try, no button. */
    @Test fun aCancelSaysNoWayNeverAndTriesNothingByItself() {
        val s = seen(null)
        assertTrue("never „kein Weg“ (${s.sentence})", s.sentence?.contains(noWay) != true)
        assertEquals(NONE to NONE, s.firstRun to s.secondRun)
    }
}
