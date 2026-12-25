package com.onpath.app.e2e

import android.graphics.Point
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_ok
import com.onpath.strings.msg_route_back_no_position
import com.onpath.strings.plan_search_hint
import com.onpath.strings.plan_sheet_bigger
import com.onpath.strings.plan_sheet_smaller
import java.util.regex.Pattern
import kotlin.math.abs
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.onpath.app.routing.GeoPoint
import com.onpath.app.ui.PlanSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * CORE FEATURE C9: the full plan sheet is the point editor – opened only by the sheet's handle / a swipe up; delete
 * with ✕, reorder by holding ≡ and dragging, tap a row → the map shows the point, Undo on the map brings the old plan
 * back. Steps small → profile → points (the points are the sheet's last step, below the profile); way types are in the
 * route details only.
 */
@RunWith(AndroidJUnit4::class)
class CorePointsListE2ETest : E2EBase() {

    @Before fun setUp() = launch()

    private fun routing(): Boolean { var r = false; scenario.onActivity { r = vm(it).planRun.routing }; return r }
    private fun points(): List<GeoPoint> { var p = emptyList<GeoPoint>(); scenario.onActivity { p = vm(it).plan.points.toList() }; return p }
    private fun size(): PlanSize { var s = PlanSize.COMPACT; scenario.onActivity { s = vm(it).planEdit.planSize }; return s }

    private fun settle() {
        pause(300, "the edit's routing starts")
        waitUntil("route calculated", 30_000) { !routing() }
        pause(700, "snapping + camera settle")
    }

    /** Three points by holds, then the sheet at full size (handle taps: summary → profile → points). */
    private fun threePointsAndFullSheet() {
        startPlanWithTwoPoints()
        settle()
        val (w, h) = mapSize()
        hold(w * 0.5f, h * 0.22f)
        waitUntil("third point by a hold") { waypointCount() == 3 }
        settle()
        // the grab handle: summary → profile → full
        for (i in 0 until 4) {
            if (size() == PlanSize.FULL) break
            sheetHandle().click(); pause(500, "the sheet steps")
        }
        waitUntil("full sheet") { size() == PlanSize.FULL }
        // the rows' ✕ (content descriptions), looked for afresh each time: UiAutomator's cache can keep the tree
        // without the list although it is on screen
        if (findFresh(By.descStartsWith("Delete point"), 10_000) == null) {
            shot("no-points-section")
            var rec = false; scenario.onActivity { rec = vm(it).recState.value != null }
            throw AssertionError("Points section shown – tour running $rec – UiAutomator sees: ${seenDescriptions()} – ${state()}")
        }
        // profile first, then the points (one scrolling area)
        val profile = desc("Elevation profile").visibleBounds
        val firstRow = desc("Move point 1 (hold and drag)").visibleBounds
        assertTrue("profile above the points: $profile vs $firstRow", profile.bottom <= firstRow.top + 2)
    }

    /**
     * Like waitUntil (same 10 s), but a timeout says where the sheet is and what it did: the events list carries the
     * release line of the last swipe ("Sheet let go at … px (steps …) → step N", StepSheet).
     */
    private fun waitForSize(what: String, want: PlanSize) {
        waitUntil(what, 10_000, onTimeout = { shot("size-${want.name.lowercase()}"); "size ${size()} – ${state()}" }) { size() == want }
    }

    private fun desc(text: String) = findFresh(By.desc(text), 5_000)
        ?: run { shot("missing-${text.filter { it.isLetterOrDigit() }}"); throw AssertionError("\"$text\" not shown – ${state()}") }

    /**
     * The sheet's grab handle: it says what its tap does (owner 2026-11-06 23:42, `PlanPanel` handleLabel) – "Make the
     * panel bigger", on the largest step "… smaller" – read from the string resources, either one.
     */
    private fun sheetHandle(): androidx.test.uiautomator.UiObject2 {
        val labels = listOf(Txt.s(Res.string.plan_sheet_bigger), Txt.s(Res.string.plan_sheet_smaller))
        return findFresh(By.desc(Pattern.compile(labels.joinToString("|") { Pattern.quote(it) })), 5_000)
            ?: run { shot("missing-sheet-handle"); throw AssertionError("sheet handle ($labels) not shown – ${state()}") }
    }

    /**
     * Undo in the map's column. At the full sheet the column has no room and steps back (owner 2026-11-06, `ControlsPlacement`
     * – since then the points step shows no map buttons): one step smaller first, as a user would.
     */
    private fun undoOnTheMap() {
        if (size() == PlanSize.FULL) {
            sheetHandle().click()
            waitUntil("the sheet a step smaller") { size() != PlanSize.FULL }
        }
        desc("Undo").click()
    }

    @Test fun deleteTheSecondPointWithX() {
        threePointsAndFullSheet()
        val before = points()
        desc("Delete point 2").click()
        waitUntil("point 2 deleted from the list") { waypointCount() == 2 }
        assertFalse(points().contains(before[1]))
        // Undo on the map brings it back, in its place (no dialog)
        undoOnTheMap()
        waitUntil("undo restored point 2") { waypointCount() == 3 }
        assertEquals(before, points())
        nothingCoversTheOtherOnASmallPhone()
    }

    /**
     * Chriss 2026-12-25 („schau, dass wir nicht woanders auch solche Fälle haben“): a small display with a larger font, the
     * sheet at the points – a message's OK lay under the sheet, and a note on the map lay over the sheet's head and took the
     * taps of its buttons.
     */
    private fun nothingCoversTheOtherOnASmallPhone() {
        try {
            for (c in listOf("settings put system font_scale 1.3", "wm size 720x1280", "wm density 320")) device.executeShellCommand(c)
            pause(2_000, "the app is laid out again for the small display")
            val long = Txt.s(Res.string.msg_route_back_no_position)
            scenario.onActivity { vm(it).planEdit.planSize = PlanSize.FULL; vm(it).notices.errorCard = long }
            pause(1_200, "the sheet rises, the box shows")
            shot("small-box")
            val ok = findFresh(By.text(Txt.s(Res.string.common_ok)), 5_000) ?: throw AssertionError("the box's OK shown – ${state()}")
            device.click(ok.visibleCenter.x, ok.visibleCenter.y)
            waitUntil("OK closes the box, whatever the sheet's height") {
                var open = true; scenario.onActivity { open = vm(it).notices.errorCard != null }; !open
            }
            scenario.onActivity { vm(it).map.planGpsNote = com.onpath.app.ui.PlanGps.Note.ROUTE_BACK_NO_POSITION }
            assertNotNull("the note shows", findFresh(By.desc(long), 5_000))
            shot("small-note")
            val search = desc(Txt.s(Res.string.plan_search_hint)).visibleCenter
            device.click(search.x, search.y)
            waitUntil("the sheet's search button takes its tap beside the note") {
                var open = false; scenario.onActivity { open = vm(it).searchFlow.searchOpen }; open
            }
        } finally {
            for (c in listOf("settings put system font_scale 1.0", "wm size reset", "wm density reset")) device.executeShellCommand(c)
        }
    }

    /**
     * A slow, realistic finger: rests on ≡ of point 3 with a little wobble (like a real thumb), then moves up in small
     * steps to above point 1 and lets go. The wobble must not let the sheet / list steal the gesture; the sheet must
     * not move meanwhile.
     */
    @Test fun reorderByHoldingAndDraggingTheHandle() {
        threePointsAndFullSheet()
        val before = points()
        val from = desc("Move point 3 (hold and drag)").visibleCenter
        val to = desc("Move point 1 (hold and drag)").visibleCenter
        val path = ArrayList<Point>()
        repeat(12) { path += Point(from.x + (it % 3) - 1, from.y + (it % 2)) }  // ~0.4 s resting, wobbling 1–2 px
        val steps = 30
        for (k in 1..steps) path += Point(from.x, from.y + (to.y - 12 - from.y) * k / steps)
        repeat(6) { path += Point(from.x, to.y - 12) }  // a moment over the new place before letting go
        device.swipe(path.toTypedArray(), 6)  // 6 steps ≈ 30 ms per point
        waitUntil("reordered", 5_000) { points() != before }
        assertEquals("the sheet did not move while a row was dragged", PlanSize.FULL, size())
        settle()
        assertEquals("no point lost or added", 3, points().size)
        assertTrue("the dragged point is the new start: ${points()} vs $before",
            com.onpath.app.data.Geo.distance(points()[0], before[2]) < 1_000)
        undoOnTheMap()
        waitUntil("undo restored the order") { points().size == 3 &&
            com.onpath.app.data.Geo.distance(points()[0], before[0]) < 1_000 }
    }

    /** The newest "Sheet let go at …" line of the events trace (StepSheet's release, `SheetDrag.describe`), or null. */
    private fun lastRelease() = com.onpath.app.debug.Problems.events()
        .firstOrNull { it.area == "sheet" && it.message.startsWith("Sheet let go at") }

    /**
     * The sheet's step heights in px as the app has them now (rolled up / summary / profile / points), from its own
     * release line "Sheet let go at 770 px (steps 436 / 602 / 938 / 1682 px, 0 px/s) → step 2" – no fixed screen size
     * in the test. There is a line after every swipe, so call it after one.
     */
    private fun stepHeights(): List<Int> {
        val line = lastRelease()?.message ?: throw AssertionError("no \"Sheet let go at\" line yet – ${state()}")
        val steps = Regex("""\(steps ([0-9 /]+) px""").find(line)?.groupValues?.get(1)
            ?.split("/")?.map { it.trim().toInt() }
        assertTrue("four ascending step heights in \"$line\"",
            steps != null && steps.size == PlanSize.entries.size && steps.zipWithNext().all { (a, b) -> a < b })
        return steps!!
    }

    /**
     * The sheet follows a slow drag of its handle and settles at the nearest step (no jumping) – summary (where a plan
     * opens, owner 2026-10-31) → rolled up (swipe down) → summary → profile → points → profile.
     *
     * Swipe lengths come from the app's real step heights ([stepHeights]), not from the screen: the heights change
     * with the layout (2026-11-18: 436 / 602 / 938 / 1682 px, where the old fixed fractions of the map height let the
     * sheet go at 768–776 px, on the 770 px midpoint between summary and profile – red 2 of 3 runs). The sheet does not
     * move exactly with the injected finger: 0.69–0.80 of its travel on the CI emulator (4–15 frames/s), about 1.0 on
     * donald's. A swipe to a middle step must leave the sheet between the midpoint before that step and the midpoint
     * behind it; the finger travels to 60 % of that window, which fits any ratio from about 0.55 to 1.3. Swipes to an
     * end step go far (the sheet only rubber-bands there).
     */
    @Test fun swipeTheSheetHalfFullHalf() {
        startPlanWithTwoPoints()
        settle()
        // the first route leaves the sheet at the summary step, the plan row in view (owner 2026-11-08 evening, SheetRise)
        waitUntil("summary step") { size() == PlanSize.MINI }
        val (_, h) = mapSize()
        fun handle() = sheetHandle().visibleCenter
        /** Drags the handle [dy] px (down = positive), kept on the screen; returns after the sheet's release line. */
        fun dragHandle(dy: Int) {
            val before = lastRelease()
            val c = handle()
            val toY = (c.y + dy).coerceIn(device.displayHeight / 20, device.displayHeight * 19 / 20)
            val path = ArrayList<Point>()
            val steps = 25
            for (k in 0..steps) path += Point(c.x, c.y + (toY - c.y) * k / steps)
            repeat(4) { path += Point(c.x, toY) }  // stop before letting go: no fling, the distance decides
            device.swipe(path.toTypedArray(), 6)
            waitUntil("the sheet's release line after a swipe of $dy px") { lastRelease() !== before }
        }
        /**
         * Finger travel (px, down = positive) from the step [from] to its neighbour [to]: a middle step → 60 % into the
         * window between the two midpoints around it; an end step → 1.5 × the gap (rubber band).
         */
        fun travel(from: PlanSize, to: PlanSize): Int {
            val hs = stepHeights()
            val up = to.step > from.step
            val beyond = to.step + if (up) 1 else -1
            val gap = abs(hs[to.step] - hs[from.step])
            val d = if (beyond !in hs.indices) gap * 1.5f else {
                val near = gap / 2f                                                   // midpoint from ↔ to
                val far = gap + abs(hs[beyond] - hs[to.step]) / 2f                    // midpoint to ↔ the step behind it
                near + (far - near) * 0.6f
            }
            return if (up) -d.toInt() else d.toInt()
        }
        // rolled up: the lowest step, so a long swipe only rubber-bands (no step heights known yet: this release
        // writes the first line)
        dragHandle((h * 0.3f).toInt())
        waitForSize("rolled up after a swipe down", PlanSize.COLLAPSED)
        pause(600, "the sheet settles between swipes")
        // the summary again: past the midpoint to it, well before the midpoint summary ↔ profile
        dragHandle(travel(PlanSize.COLLAPSED, PlanSize.MINI))
        waitForSize("summary after a swipe up", PlanSize.MINI)
        pause(600, "the sheet settles between swipes")
        // first swipe up: the profile, not yet the points
        dragHandle(travel(PlanSize.MINI, PlanSize.COMPACT))
        waitForSize("profile step after the first swipe up", PlanSize.COMPACT)
        assertNotNull("profile shown", findFresh(By.desc("Elevation profile"), 5_000))
        assertTrue("no points list in the profile step", goneFresh(By.descStartsWith("Delete point"), 3_000))
        pause(600, "the sheet settles between swipes")
        // second swipe up: the points – the top step, so a long swipe only rubber-bands
        dragHandle(travel(PlanSize.COMPACT, PlanSize.FULL))
        waitForSize("full sheet after the second swipe up", PlanSize.FULL)
        if (findFresh(By.descStartsWith("Delete point"), 10_000) == null) {
            shot("no-points-full")
            throw AssertionError("points shown – UiAutomator sees: ${seenDescriptions()} – ${state()}")
        }
        pause(600, "the sheet settles between swipes")
        // swipe down to the profile: nearer to it than to the points (above the midpoint) and than to the summary
        dragHandle(travel(PlanSize.FULL, PlanSize.COMPACT))
        waitForSize("half sheet after a swipe down", PlanSize.COMPACT)
        // the list leaves with the sheet's animation: wait until it is gone (a single look can find a stale node)
        if (!goneFresh(By.descStartsWith("Delete point"), 8_000)) {
            shot("points-still-there")
            throw AssertionError("no points list in the half sheet – size ${size()} – ${state()}")
        }
    }

    @Test fun tapARowShowsThePointOnTheMap() {
        threePointsAndFullSheet()
        // move the map away first, so the tap must bring the point back into view
        val target = points()[1]
        onMap { m ->
            m.moveCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(
                org.maplibre.android.geometry.LatLng(target.lat + 0.05, target.lon + 0.05)))
        }
        pause(500, "the camera move lands")
        (findFresh(By.descStartsWith("Show point 2 on the map"), 5_000)
            ?: throw AssertionError("row of point 2 shown – UiAutomator sees: ${seenDescriptions()} – ${state()}")).click()
        waitUntil("half sheet after the tap") { size() == PlanSize.COMPACT }
        pause(1_200, "camera glide")
        var highlight: GeoPoint? = null
        scenario.onActivity { highlight = vm(it).highlight }
        assertEquals("point highlighted", target, highlight)
        val (x, y) = waypointOnScreen(1)
        val (w, h) = mapSize()
        assertTrue("point 2 on screen at ($x, $y) of $w x $h", x in 0f..w && y in 0f..h * 0.6f)
    }
}
