package com.onpath.web

import com.onpath.app.data.Geo
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanCode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * „Übernachtung hier“ on the route (owner 2026-11-19): the night's point lies ON the routed line, so the route cannot
 * change – the leg is cut there ([LegSplit]), nothing is routed, the line, distance, climb and time stay identical. A
 * point beside the line (a hotel away from the route) is routed as before. A real run on E10_N45.rd5 where it is on this
 * computer (ONPATH_SEGMENTS, else ~/Projects/work/onpath-data/segments); skipped otherwise.
 */
class WebLegSplitTest {
    private val repo = File("../..").canonicalFile
    private val root = Files.createTempDirectory("weblegsplit").toFile()
    private val segments = File(System.getenv("ONPATH_SEGMENTS") ?: (System.getProperty("user.home") + "/Projects/work/onpath-data/segments"))
    // the Meraner Höhenweg (WebPlanTotalsTest): its first four points, Wandern T3
    private val hoehenweg = "AQUDDPiLugSE8YcBogbZH94K8yedLO898Q7VHK0ZuUWwL99M6GK6N7AHsFyWPLJgDOyUAauSAdlUAAABEU1lcmFuZXIgSMO2aGVud2VnAhEAR2FzdGhvZiBIb2NobXV0aAIKAUxlaXRlcmFsbQINAkhvY2hnYW5naGF1cwILA0dpZ2dlbGJlcmcCCgRIb2NoZm9yY2gCCwVVbnRlcnN0ZWxsAg4GS2F0aGFyaW5hYmVyZwIHB0Vpc2hvZgIRCFN0ZXR0aW5lciBIw7x0dGUCCQlQZmVsZGVycwIGClVsZmFzAhELR2FzdGhvZiBIb2NobXV0aA"

    @After fun tidy() { root.deleteRecursively() }

    private fun num(json: String, key: String) = Regex("\"$key\":(-?[0-9.]+)").find(json)!!.groupValues[1].toDouble()
    private fun legs(key: String) = Regex("\"$key\":(\\d+)").find(Engine.lastLegs)!!.groupValues[1].toInt()
    private fun enc(p: List<GeoPoint>) = p.joinToString(";") { "${Engine.num(it.lat, 6)},${Engine.num(it.lon, 6)}" }
    private fun pointsOf(rule: String): List<GeoPoint> =
        Regex("\\[(-?[0-9.]+),(-?[0-9.]+)]").findAll(rule.substringAfter("\"points\":[").substringBefore("]],") + "]")
            .map { GeoPoint(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }.toList()

    private fun setUp(): Pair<List<GeoPoint>, com.onpath.app.routing.SharedPlan> {
        assumeTrue("no E10_N45.rd5 in $segments", File(segments, "E10_N45.rd5").isFile)
        Engine.init(root.path)
        File(root, "segments").mkdirs()
        Files.createSymbolicLink(File(root, "segments/E10_N45.rd5").toPath(), File(segments, "E10_N45.rd5").toPath())
        repo.resolve("app/src/main/assets/brouter").copyRecursively(File(root, "assets/brouter"))
        val plan = PlanCode.decode(hoehenweg)!!
        // the page's points: 6 decimals
        return Engine.parsePoints(enc(plan.points.take(4))) to plan
    }

    @Test fun aNightOnTheLineSplitsTheLegWithoutRouting() {
        val (pts, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        val before = Engine.plan(enc(pts), act, sac)
        assertEquals(3, legs("routed") + legs("cached")) // the store may hold them from another test of this JVM
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        // „Übernachtung hier“ in the middle of the second leg (a click on the route there)
        val a = line.indexOfFirst { Geo.distance(it, pts[1]) < 1.0 }.coerceAtLeast(0)
        val b = line.indexOfFirst { Geo.distance(it, pts[2]) < 1.0 }.let { if (it < 0) line.lastIndex else it }
        val spot = line[(a + b) / 2]
        val rule = WebDays.rule("addNight", enc(pts), act, sac, "", "", "d\t2", 0, spot.lat, spot.lon, "")
        val after = pointsOf(rule)
        assertEquals(rule, 5, after.size)
        val json = Engine.plan(enc(after), act, sac)
        assertEquals(Engine.lastLegs, 0, legs("routed"))
        for (k in listOf("distanceM", "ascentM", "descentM")) assertEquals(k, num(before, k), num(json, k), 0.01)
        val again = Engine.lastPlanPoints(after, plan.activity, plan.sac)!!
        assertEquals(line.size, again.size)
        assertTrue("the same line", line.indices.all { line[it] == again[it] })
        // the time of the whole plan and of the plan panel's rows (the model time on the same line)
        assertEquals(num(before, "timeS"), num(json, "timeS"), 0.5)
    }

    /**
     * Owner 2026-11-27 (Hilden – Venedig, a point set ON the route near Mannheim): the run head must not treat the two
     * halves of a known leg as legs still to route – no long-leg question, no estimate in the wait window; the plan then
     * takes both halves from the cut (nothing routed). Both ways a point gets on the line: a plain stop and a night.
     * The browser made slow (factor 30) so the leg of ~50 km straight counts as long here.
     */
    private fun onLineHead(spotAt: (List<GeoPoint>) -> GeoPoint, viaNight: Boolean) {
        assumeTrue("no E10_N45.rd5 in $segments", File(segments, "E10_N45.rd5").isFile)
        Engine.init(root.path)
        File(root, "segments").mkdirs()
        Files.createSymbolicLink(File(root, "segments/E10_N45.rd5").toPath(), File(segments, "E10_N45.rd5").toPath())
        repo.resolve("app/src/main/assets/brouter").copyRecursively(File(root, "assets/brouter"))
        Engine.historyImport("")
        Engine.costSet(30.0, Engine.BROWSER_MEMORY_MB)
        try {
            val ac = Engine.parsePoints("46.671000,11.159000;46.716000,11.657000") // Meran → Brixen, ~38 km straight
            Engine.plan(enc(ac), "HIKE", 2)
            val line = Engine.lastPlanPoints(ac, com.onpath.app.routing.Activity.HIKE, 2)!!
            val spot = spotAt(line)
            val after = if (viaNight) pointsOf(WebDays.rule("addNight", enc(ac), "HIKE", 2, "", "", "d\t2", 0, spot.lat, spot.lon, ""))
                else listOf(ac[0], spot, ac[1])
            assertEquals(3, after.size)
            val head = Engine.runHead(enc(after), "HIKE", 2, true)
            assertTrue("a point on the known line: routed at once, no question ($head)", head.contains("\"what\":\"ROUTE\""))
            val est = Regex("\"estimateS\":([\\d.]+)").find(head)?.groupValues?.get(1)?.toDouble() ?: 0.0
            assertTrue("no search estimate for the cut halves ($head)", est < 1.0)
            Engine.plan(enc(after), "HIKE", 2)
            assertEquals(Engine.lastLegs, 0, legs("routed"))
        } finally { Engine.costSet(Engine.BROWSER_FACTOR, Engine.BROWSER_MEMORY_MB) }
    }

    @Test fun aStopOnTheLineOfALongLegIsNotAskedNorRouted() = onLineHead({ it[it.size / 10] }, viaNight = false)

    @Test fun aNightOnTheLineOfALongLegIsNotAskedNorRouted() = onLineHead({ it[it.size / 10] }, viaNight = true)

    @Test fun aPointBesideTheLineIsRoutedAsBefore() {
        val (pts, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        Engine.plan(enc(pts), act, sac)
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        val a = line.indexOfFirst { Geo.distance(it, pts[1]) < 1.0 }.coerceAtLeast(0)
        val b = line.indexOfFirst { Geo.distance(it, pts[2]) < 1.0 }.let { if (it < 0) line.lastIndex else it }
        val spot = line[(a + b) / 2]
        // a hotel 300 m off the route: R1 + R3 – the point moves to the hotel, its two legs are routed
        val hotel = GeoPoint(spot.lat + 0.0027, spot.lon)
        val rule = WebDays.rule("setHotel", enc(pts), act, sac, "", "", "d\t2", -1, hotel.lat, hotel.lon,
            "Gasthof\t\t\t${spot.lat}\t${spot.lon}")
        val after = pointsOf(rule)
        assertEquals(rule, 5, after.size)
        Engine.plan(enc(after), act, sac)
        assertEquals(Engine.lastLegs, 2, legs("routed"))
        // a point a few metres beside the line: not on it, routed as a via (the router may take another way)
        val beside = after.toMutableList().also { it[2] = GeoPoint(spot.lat + 0.0001, spot.lon) }
        Engine.plan(enc(beside), act, sac)
        assertNotEquals(Engine.lastLegs, 0, legs("routed"))
    }

    // ---- an Übernachtung moved along its route (captain 2026-12-05, stage 1): joined and cut again, nothing routed ----

    /** The line point nearest [g] (a plan point beside the way: where its legs meet the line). */
    private fun at(line: List<GeoPoint>, g: GeoPoint) = line.indices.minByOrNull { Geo.distance(line[it], g) }!!
    private fun six(g: GeoPoint) = GeoPoint(Engine.num(g.lat, 6).toDouble(), Engine.num(g.lon, 6).toDouble())
    private fun moveNight(pts: List<GeoPoint>, act: String, sac: Int, tour: String, n: Int, drop: GeoPoint) =
        WebDays.rule("moveNight", enc(pts), act, sac, "", "", tour, n, drop.lat, drop.lon, "30")
    /** km of day [k] + day [k + 1] (from the days view) and the line's climb over the two days. */
    private fun twoDays(pts: List<GeoPoint>, plan: com.onpath.app.routing.SharedPlan, tour: String, k: Int): Pair<Double, Double> {
        val v = WebDays.view(enc(pts), plan.activity.name, plan.sac, "", "", tour)
        val from = Regex("\"fromM\":(-?[0-9.]+)").findAll(v).map { it.groupValues[1].toDouble() }.toList()
        val to = Regex("\"toM\":(-?[0-9.]+)").findAll(v).map { it.groupValues[1].toDouble() }.toList()
        val l = com.onpath.app.routing.DayLine.of(Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!, plan.activity, WebPace.factors(plan.activity))
        val a = l.distM.indexOfFirst { it >= from[k] - 0.01 }; val b = l.distM.indexOfFirst { it >= to[k + 1] - 0.01 }
        return (to[k + 1] - from[k]) to (l.upM[b] - l.upM[a])
    }

    /** (a) a night set on the route (addNight – its legs are the cut halves), then moved along the line: nothing routed. */
    @Test fun aNightMovedAlongTheLineRoutesNothing() {
        val (pts, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        val before = Engine.plan(enc(pts), act, sac)
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        val i1 = at(line, pts[1]); val i2 = at(line, pts[2])
        val spot = line[(i1 + i2) / 2]
        val night = pointsOf(WebDays.rule("addNight", enc(pts), act, sac, "", "", "d\t2", 0, spot.lat, spot.lon, ""))
        assertEquals(5, night.size)
        val tour = "d\t2\nn\t2\tO"
        Engine.plan(enc(night), act, sac)
        assertEquals(Engine.lastLegs, 0, legs("routed"))
        val days = twoDays(night, plan, tour, 0)
        // dragged with the mouse a few metres beside the line, a quarter into the first day
        val to = line[i1 + (i2 - i1) / 4]
        val rule = moveNight(night, act, sac, tour, 2, GeoPoint(to.lat + 0.00003, to.lon))
        val moved = pointsOf(rule)
        assertEquals(rule, 5, moved.size)
        assertTrue("the night still a night: $rule", rule.contains("\"nights\":{\"2\":{\"hotel\":null}}"))
        assertTrue("snapped onto a line point between its neighbours: ${moved[2]}",
            (i1 + 1 until i2).any { six(line[it]) == moved[2] } && Geo.distance(moved[2], to) < 10.0)
        assertEquals("only the night moved", night.filterIndexed { k, _ -> k != 2 }, moved.filterIndexed { k, _ -> k != 2 })
        val json = Engine.plan(enc(moved), act, sac)
        assertEquals(Engine.lastLegs, 0, legs("routed"))
        val again = Engine.lastPlanPoints(moved, plan.activity, plan.sac)!!
        assertEquals("the same line point for point", line, again)
        for (k in listOf("distanceM", "ascentM", "descentM")) assertEquals(k, num(before, k), num(json, k), 0.01)
        assertEquals(num(before, "timeS"), num(json, "timeS"), 0.5)
        // the two days around the night: the same km and climb together, only the border moved
        val daysAfter = twoDays(moved, plan, tour, 0)
        assertEquals(days.first, daysAfter.first, 0.5)
        assertEquals(days.second, daysAfter.second, 0.5)
        assertNotEquals(WebDays.view(enc(night), act, sac, "", "", tour), WebDays.view(enc(moved), act, sac, "", "", tour))
        // Undo: the old points – their legs are still known, nothing routed
        Engine.plan(enc(night), act, sac)
        assertEquals(Engine.lastLegs, 0, legs("routed"))
        assertEquals(line, Engine.lastPlanPoints(night, plan.activity, plan.sac))
    }

    /** (b) a night that was a plan point from the start (both its legs routed): joined first, then cut – nothing routed. */
    @Test fun aRoutedNightMovedAlongTheLineRoutesNothing() {
        val (raw, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        val tour = "d\t2\nn\t2\tO"
        // the night a plan point on the way (the hut's spot on the line), routed as its own point from the start
        Engine.plan(enc(raw), act, sac)
        val first = Engine.lastPlanPoints(raw, plan.activity, plan.sac)!!
        val pts = raw.toMutableList().also { p -> p[2] = six(first.minByOrNull { Geo.distance(it, raw[2]) }!!) }
        val before = Engine.plan(enc(pts), act, sac)
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        val i2 = at(line, pts[2]); val i3 = at(line, pts[3])
        assertTrue("night on its line", i2 > 0)
        val days = twoDays(pts, plan, tour, 0)
        // into the second day, a third of the way to the next point
        val to = line[i2 + (i3 - i2) / 3]
        val rule = moveNight(pts, act, sac, tour, 2, to)
        val moved = pointsOf(rule)
        assertEquals(rule, 4, moved.size)
        assertEquals(six(to), moved[2])
        val json = Engine.plan(enc(moved), act, sac)
        assertEquals(Engine.lastLegs, 0, legs("routed"))
        assertEquals("the same line point for point", line, Engine.lastPlanPoints(moved, plan.activity, plan.sac))
        for (k in listOf("distanceM", "ascentM", "descentM")) assertEquals(k, num(before, k), num(json, k), 0.05) // two legs added again: the last cent
        val daysAfter = twoDays(moved, plan, tour, 0)
        assertEquals(days.first, daysAfter.first, 0.5)
        assertEquals(days.second, daysAfter.second, 0.5)
    }

    /** A hotel and a plain point are no moved night: no rule – the page drags them as before and both legs are routed. */
    @Test fun aHotelOrAPlainPointDraggedIsRoutedAsBefore() {
        val (pts, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        Engine.plan(enc(pts), act, sac)
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        val i2 = at(line, pts[2]); val i3 = at(line, pts[3])
        val to = line[i2 + (i3 - i2) / 2] // not where another test moved a night to (one engine per JVM, its legs stay)
        assertEquals("a plain point", "null", moveNight(pts, act, sac, "d\t2", 2, to))
        assertEquals("no tour", "null", moveNight(pts, act, sac, "", 2, to))
        assertEquals("a hotel", "null", moveNight(pts, act, sac, "d\t2\nn\t2\tH\tGasthof", 2, to))
        Engine.plan(enc(pts.toMutableList().also { it[2] = to }), act, sac)
        assertEquals(Engine.lastLegs, 2, legs("routed"))
    }

    /** Past a neighbour, far beside the line: no rule – the page's plain drag routes it, as today. */
    @Test fun aNightMovedPastItsNeighbourOrOffTheLineIsRouted() {
        val (pts, plan) = setUp()
        val act = plan.activity.name; val sac = plan.sac
        val tour = "d\t2\nn\t2\tO"
        Engine.plan(enc(pts), act, sac)
        val line = Engine.lastPlanPoints(pts, plan.activity, plan.sac)!!
        val i0 = at(line, pts[0]); val i1 = at(line, pts[1])
        val past = line[i0 + (i1 - i0) / 2] // before the night's left neighbour
        assertEquals("past the neighbour", "null", moveNight(pts, act, sac, tour, 2, past))
        val i2 = at(line, pts[2]); val i3 = at(line, pts[3])
        val q = line[i2 + (i3 - i2) / 3]
        assertEquals("200 m beside the line", "null", moveNight(pts, act, sac, tour, 2, GeoPoint(q.lat + 0.0018, q.lon)))
        // the night on the hut (beside the way, its legs go up the spur and back – the plan trims that at the point; one
        // joined leg would keep it in the line): not joined
        assertEquals("the hut's spur", "null", moveNight(pts, act, sac, tour, 2, q))
        Engine.plan(enc(pts.toMutableList().also { it[2] = past }), act, sac)
        assertNotEquals(Engine.lastLegs, 0, legs("routed"))
    }

    /** Out and back on the same way (a hut at the end of a spur): two places on the line – never guessed. */
    @Test fun anOutAndBackIsNotSnapped() {
        val out = (0..20).map { GeoPoint(46.6 + it * 0.0002, 11.1) }
        val line = out + out.reversed().drop(1) + (1..20).map { GeoPoint(46.6, 11.1 + it * 0.0002) }
        val drop = GeoPoint(46.6 + 10 * 0.0002, 11.1 + 0.00002)
        assertEquals(-1, WebDays.snapAlong(line, 0, line.lastIndex, drop, 30.0))
        // the stretch on the way back alone: one place
        val one = WebDays.snapAlong(line, 0, line.lastIndex, GeoPoint(46.6, 11.1 + 10 * 0.0002), 30.0)
        assertEquals(40 + 10, one)
    }
}
