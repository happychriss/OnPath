package com.onpath.web

import com.onpath.app.data.Geo
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.WaypointInsertion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The trip's open day ends travel with the plan (PlanCode tag 9, owner 2026-11-29 21:43, thread „Tag 4 auf dem Handy
 * richtigstellen“: the phone cut München → Venedig's days by its own line and times, day 4 started at another place). The
 * planner writes the ends it shows into every code it saves or shares; the phone takes them as they are. A real run on
 * E10_N45.rd5 where it is on this computer (ONPATH_SEGMENTS, else ~/Projects/work/onpath-data/segments); skipped otherwise.
 */
class WebOpenEndsTest {
    private val repo = File("../..").canonicalFile
    private val root = Files.createTempDirectory("webopenends").toFile()
    private val segments = File(System.getenv("ONPATH_SEGMENTS") ?: (System.getProperty("user.home") + "/Projects/work/onpath-data/segments"))
    private val pts = "46.671000,11.159000;46.690000,11.400000;46.716000,11.657000" // Meran → Brixen
    private val tour = "d\t3"

    @After fun tidy() { root.deleteRecursively() }

    @Test fun aCodeWithoutARoutedLineCarriesNoEnds() {
        Engine.init(root.path)
        assertNull(PlanCode.decode(WebDays.planCode("47.0,11.0;47.1,11.1", "HIKE", 2, "", "", "", tour))!!.openEnds)
    }

    @Test fun theCodeCarriesTheOpenEndsThePlannerShows() {
        assumeTrue("no E10_N45.rd5 in $segments", File(segments, "E10_N45.rd5").isFile)
        Engine.init(root.path)
        File(root, "segments").mkdirs()
        Files.createSymbolicLink(File(root, "segments/E10_N45.rd5").toPath(), File(segments, "E10_N45.rd5").toPath())
        repo.resolve("app/src/main/assets/brouter").copyRecursively(File(root, "assets/brouter"))
        val p = Engine.parsePoints(pts)
        Engine.plan(pts, "BIKE_TOURING", 2)
        val back = PlanCode.decode(WebDays.planCode(pts, "BIKE_TOURING", 2, "", "", "Meran – Brixen", tour))!!
        val ends = back.openEnds!!
        assertEquals(2, ends.size) // 3 days, no night marks: two open ends
        // the same ends the day list shows: PlanDays on the planner's own line
        val line = DayLine.of(Engine.lastPlanPoints(p, Activity.BIKE_TOURING, 2)!!, Activity.BIKE_TOURING, WebPace.factors(Activity.BIKE_TOURING))
        val at = WaypointInsertion.routeIndices(p, line.points)
        val shown = PlanDays.of(line, at, 3, back.limits, back.nights).proposals.sortedBy { it.lineIndex }
        for ((e, s) in ends.zip(shown)) assertTrue("$e vs ${s.point}", Geo.distance(s.point, com.onpath.app.routing.GeoPoint(e.lat, e.lon)) < 2.0)
        // the phone places them on the same line again: the same days
        val again = PlanDays.of(line, at, 3, back.limits, back.nights, ends).proposals.map { it.lineIndex }.sorted()
        assertEquals(shown.map { it.lineIndex }, again)
    }
}
