package com.onpath.app.e2e

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanLinks
import com.onpath.app.ui.UiEvent
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.msg_plan_link_unreadable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CORE FEATURE C15 (A-005): a plan link from the web planner (the phone's camera reads the QR code and opens the link)
 * reaches the running app as a VIEW intent and becomes the plan; a broken one is said and changes nothing; unsaved
 * changes ask first; Share plan writes a link that opens the same plan again.
 */
@RunWith(AndroidJUnit4::class)
class CorePlanLinkE2ETest : E2EBase() {
    /** The frozen version-1 code (PlanCodeTest.formatVersion1IsFrozen): Hike T3, 2 points, point 2 "Vellau", pinned. */
    private val frozenLink = PlanLinks.LINK_BASE + "#p=AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU" // the app's path /p/ (2026-11-28)

    @Before fun setUp() = launch()

    /** What the camera does: VIEW with the link, to OnPath (singleTask → onNewIntent of the running app). */
    private fun open(link: String) {
        scenario.onActivity { a ->
            a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(a.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        pause(500, "the link's activity opens")
    }

    private fun points(): List<GeoPoint> { var p = emptyList<GeoPoint>(); scenario.onActivity { p = vm(it).plan.points.toList() }; return p }

    @Test fun linkBecomesThePlan() {
        open(frozenLink)
        waitUntil("plan from the link – ${state()}") { waypointCount() == 2 }
        scenario.onActivity { a ->
            val vm = vm(a)
            assertEquals(Activity.HIKE, vm.planRoute.activity)
            assertEquals(3, vm.planRoute.sac)
            assertEquals(setOf(1), vm.plan.pinnedIndices())
            // the pinned, named point keeps its place exactly (never snapped)
            assertEquals(GeoPoint(46.6879, 11.1111), vm.plan.points[1])
            assertEquals("Vellau", vm.searchFlow.stopName(vm.plan.points[1]))
            assertNull("a link is not a saved route", vm.plan.savedName)
            assertNull(vm.notices.errorCard)
        }
    }

    /** A broken link shared as text (no browser to hand it to): said with the light error card, the plan unchanged. */
    @Test fun brokenLinkIsSaidAndChangesNothing() {
        startPlanWithTwoPoints()
        val before = points()
        scenario.onActivity { a ->
            a.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, frozenLink.dropLast(9))
                .setPackage(a.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        waitUntil("error card") { var m: String? = null; scenario.onActivity { m = vm(it).errorCard }; m != null }
        scenario.onActivity { a ->
            // no place for it (the link came from outside): the light error card
            assertEquals(Txt.s(Res.string.msg_plan_link_unreadable), vm(a).errorCard)
        }
        assertEquals(before, points())
    }

    /**
     * Owner's Pixel 2026-11-28: a planner link OnPath can't use, OPENED (camera / tap) – the planner page, a cut-off code –
     * goes on to the browser (PlanLinks.toBrowser, PlannerInBrowser): no error card, the plan unchanged.
     */
    @Test fun anOpenedLinkWithoutAPlanGoesToTheBrowserNotAnError() {
        startPlanWithTwoPoints()
        val before = points()
        open(frozenLink.dropLast(9))
        open(PlanLinks.LINK_BASE)
        pause(1_500, "nothing may appear")
        // the planner page „/“ and old „/#p=“ links are not OnPath's any more (owner 2026-11-28 14:44): the browser's
        scenario.onActivity { a ->
            for (u in listOf(PlanLinks.BASE, PlanLinks.BASE + "#p=" + frozenLink.substringAfter("#p=")))
                assertNull(u, Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(a.packageName)
                    .resolveActivity(a.packageManager))
        }
        scenario.onActivity { assertNull("no error card", vm(it).errorCard) }
        assertEquals(before, points())
    }

    /** Owner 2026-11-06 ("Zuletzt"): a link replaces an unsaved plan without a question – the old one goes under Zuletzt. */
    @Test fun unsavedPlanGoesUnderZuletzt() {
        startPlanWithTwoPoints()
        pause(1_500, "the plan is routed and snapped")
        val before = points()
        open(frozenLink)
        waitUntil("replaced by the link's plan, no question") { points().getOrNull(1) == GeoPoint(46.6879, 11.1111) }
        scenario.onActivity { assertEquals(Activity.HIKE, vm(it).planRoute.activity) }
        waitUntil("the old plan is under Zuletzt") { drafts().any { it.waypoints.size == before.size } }
        cleanDrafts()
    }

    private fun drafts(): List<com.onpath.app.data.Tour> =
        com.onpath.app.data.TourDb.get(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).listTours().filter { it.draft }
    private fun cleanDrafts() { val db = com.onpath.app.data.TourDb.get(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
        drafts().forEach { db.deleteTour(it.id) } }

    /** The next QR code replaces a link plan silently; a changed one goes under Zuletzt (owner 2026-11-06). */
    @Test fun secondLinkReplacesAnUnchangedLinkPlanWithoutAsking() {
        val second = PlanLinks.link(com.onpath.app.routing.SharedPlan(
            listOf(GeoPoint(46.68012, 11.1264), GeoPoint(46.6879, 11.1111), GeoPoint(46.6923, 11.0986)), Activity.MTB,
            pinned = setOf(0, 1, 2)))
        open(frozenLink)
        waitUntil("first link's plan") { waypointCount() == 2 }
        pause(1_500, "routed and snapped, still unchanged")
        open(second)
        waitUntil("second link's plan, no question – ${state()}") { waypointCount() == 3 }
        scenario.onActivity { assertEquals(Activity.MTB, vm(it).planRoute.activity) }
        // changed on the phone → the next link replaces it too, the changed plan is kept under Zuletzt
        pause(1_500, "the second plan is routed and snapped")
        scenario.onActivity { vm(it).planEdit.deletePointFromList(2) }
        waitUntil("point deleted") { waypointCount() == 2 }
        open(frozenLink)
        waitUntil("first link's plan again, no question – ${state()}") { points().getOrNull(1) == GeoPoint(46.6879, 11.1111) }
        waitUntil("the changed plan is under Zuletzt") { drafts().isNotEmpty() }
        cleanDrafts()
    }

    /** A link's plan, saved and shared from My routes (⋮ → Share plan), is the same plan again: points, activity, pin, name, title. */
    @Test fun sharedLinkOpensTheSamePlan() {
        open(frozenLink)
        waitUntil("plan from the link") { waypointCount() == 2 }
        val name = "Waalweg E2E ${System.currentTimeMillis() % 100_000}"
        scenario.onActivity { vm(it).save.saveRoute(name) }
        waitUntil("the plan is saved", 10_000) { var s = true; scenario.onActivity { s = vm(it).plan.unsaved }; !s }
        val db = com.onpath.app.data.TourDb.get(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext)
        val saved = db.listTours().single { it.name == name }
        var link: String? = null
        try {
            scenario.onActivity { a ->
                val vm = vm(a)
                vm.routesGo.shareRoute(saved)
                val chooser = vm.events.filterIsInstance<UiEvent.Share>().last().intent
                @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
                link = send.getStringExtra(Intent.EXTRA_TEXT)
                vm.events.removeAll { it is UiEvent.Share } // the share sheet is not opened in the test
            }
        } finally { db.deleteTour(saved.id) }
        val plan = (PlanLinks.fromLink(link) as PlanLinks.Found.Plan).plan
        assertEquals(points().map { GeoPoint(it.lat, it.lon) }.size, plan.points.size)
        assertEquals(Activity.HIKE, plan.activity)
        assertEquals(3, plan.sac)
        assertEquals(setOf(1), plan.pinned)
        assertEquals(mapOf(1 to "Vellau"), plan.names)
        assertEquals("the saved name comes along", name, plan.title)
    }
}
