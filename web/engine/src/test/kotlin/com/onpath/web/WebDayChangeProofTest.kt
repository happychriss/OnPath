package com.onpath.web

import com.onpath.app.domain.plan.DayFollow
import com.onpath.app.plansync.RouteItems
import com.onpath.app.routing.Activity
import com.onpath.app.routing.DayLine
import com.onpath.app.routing.NightMark
import com.onpath.app.routing.PlanCode
import com.onpath.app.routing.PlanDays
import com.onpath.app.routing.WaypointInsertion
import com.onpath.app.sync.PlanOverview
import com.onpath.app.sync.SyncLedger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * The proof of „the day is the unit“ end to end (captain 2026-12-05; owner 09:42–09:45): a 3-day trip routed and saved by the
 * planner (its Save: [WebDays.planCode] with the numbers, [WebSync.saveRouted] with field 13) → the phone's readers get numbers
 * and a line piece for ALL days → day 2 changed on the phone ([DayFollow.writeBack] + [DayFollow.pinIfChanged], its code
 * without numbers, saved through the ledger) → the item has no numbers and no piece only for day 2, its two ends are blue
 * (Übernachtungen, tag 9 empty), and the planner ([syncItemDerived], what the page reads) shows days 1 and 3 unchanged –
 * the same numbers, the same pieces. A real run on E10_N45.rd5 (ONPATH_SEGMENTS, else ~/onpath-routing/segments); skipped
 * otherwise.
 */
class WebDayChangeProofTest {
    private val repo = File("../..").canonicalFile
    private val root = Files.createTempDirectory("webdaychange").toFile()
    private val segments = File(System.getenv("ONPATH_SEGMENTS") ?: (System.getProperty("user.home") + "/onpath-routing/segments"))
    private val pts = "46.671000,11.159000;46.690000,11.400000;46.716000,11.657000" // Meran → Brixen
    private val web = "QkJCQkJCQkI"
    private val phone = "UFFSU1RVVlc"
    private val id = "AAAAAAAAAAAAAAAAAAAAAA"

    @After fun tidy() { root.deleteRecursively() }

    @Test fun aDayChangedOnThePhoneTouchesOnlyThatDayFromSaveToPlanner() {
        assumeTrue("no E10_N45.rd5 in $segments", File(segments, "E10_N45.rd5").isFile)
        Engine.init(root.path)
        File(root, "segments").mkdirs()
        Files.createSymbolicLink(File(root, "segments/E10_N45.rd5").toPath(), File(segments, "E10_N45.rd5").toPath())
        repo.resolve("app/src/main/assets/brouter").copyRecursively(File(root, "assets/brouter"))
        Engine.plan(pts, "BIKE_TOURING", 2)

        // 1. the planner's Save: code with the numbers (tag 11), item with the day pieces (field 13)
        val code = WebDays.planCode(pts, "BIKE_TOURING", 2, "", "", "Meran – Brixen", "d\t3", facts = true)
        val ledger1 = WebSync.saveRouted(SyncLedger.empty().write(), id, code, "Meran – Brixen", 1_000.0, web)
        val item1 = SyncLedger.read(ledger1).get(id)!!
        assertNotNull("field 13 written", item1.overview)

        // 2. the phone's readers: numbers and a piece for every day
        val content = RouteItems.planContent(item1)!!
        assertEquals(3, content.dayFacts!!.size)
        assertTrue("numbers for all days: ${content.dayFacts}", content.dayFacts!!.all { it != null && it.distanceM > 0 && it.timeS > 0 })
        val pieces1 = PlanOverview.readDays(item1.plan, item1.overview)!!.second
        assertTrue("a piece for all days", pieces1.size == 3 && pieces1.all { it != null && it.isNotEmpty() })
        assertEquals(3, content.multiDay!!.facts!!.count { it != null })

        // 3. the phone changes day 2: a point put in halfway, saved over the trip
        val whole = PlanCode.decode(item1.plan!!)!!.copy(dayFacts = null)
        assertEquals("two grey ends, no night", 2, whole.openEnds!!.size)
        assertTrue(whole.nights.isEmpty())
        val linePts = Engine.lastPlanPoints(Engine.parsePoints(pts), Activity.BIKE_TOURING, 2)!!
        val line = DayLine.of(linePts, Activity.BIKE_TOURING, WebPace.factors(Activity.BIKE_TOURING))
        val at = WaypointInsertion.routeIndices(whole.points, linePts)
        val days = PlanDays.of(line, at, 3, whole.limits, whole.nights, whole.openEnds)
        val day2 = DayFollow.part(whole, days, at, linePts, 2, 2)!!
        assertNotNull("day 2 starts at a grey end", day2.startAdded); assertNotNull("and ends at one", day2.endAdded)
        val mid = linePts[(days.days[0].end!!.lineIndex + days.days[1].end!!.lineIndex) / 2]
        val edited = listOf(day2.points.first(), mid) + day2.points.drop(1)
        val (w0, p0) = DayFollow.writeBack(whole, day2, edited, emptySet(), { null }, { null })
        val (w, _) = DayFollow.pinIfChanged(item1.plan, PlanCode.encode(w0), w0, p0)!!
        val phoneCode = PlanCode.encode(w)
        assertNull("the phone never writes numbers", PlanCode.decode(phoneCode)!!.dayFacts)
        val ledger2 = SyncLedger.read(ledger1).also { it.save(id, phoneCode, "Meran – Brixen", 2_000L, phone) }.write()
        val item2 = SyncLedger.read(ledger2).get(id)!!

        // 4. what arrives: only day 2 without numbers and piece, its two ends blue, N equal, tag 9 empty
        val back = PlanCode.decode(item2.plan!!)!!
        assertEquals("N stays", 3, back.days)
        assertEquals("both ends of day 2 are Übernachtungen", 2, back.nights.size)
        assertTrue(back.nights.values.all { it == NightMark.OVERNIGHT })
        assertTrue("no grey end left (tag 9 − 2)", back.openEnds.isNullOrEmpty())
        val f1 = content.dayFacts!!
        assertEquals(listOf(f1[0], null, f1[2]), back.dayFacts)
        val pieces2 = PlanOverview.readDays(item2.plan, item2.overview)!!.second
        assertEquals("days 1 and 3 keep their pieces exactly", listOf(pieces1[0], null, pieces1[2]), pieces2)
        val k1 = PlanCode.dayKeys(item1.plan!!)!!; val k2 = PlanCode.dayKeys(item2.plan!!)!!
        assertEquals(listOf(k1[0], k1[2]), listOf(k2[0], k2[2]))
        assertNotEquals(k1[1], k2[1])

        // 5. the planner's view of the item (what the page reads): days 1 and 3 as before
        val before = syncItemDerived(ledger1, id)
        val after = syncItemDerived(ledger2, id)
        fun facts(j: String) = Regex("\\{\"m\":[^}]*\\}|null").findAll(j.substringAfter("\"facts\":[").substringBefore("],\"overview\"")).map { it.value }.toList()
        fun hashes(j: String) = j.substringAfter("\"hash\":[").substringBefore("]").split(",")
        assertEquals(3, facts(before).size)
        assertTrue(facts(before).none { it == "null" })
        assertEquals(listOf(facts(before)[0], "null", facts(before)[2]), facts(after))
        assertEquals(listOf(hashes(before)[0], "null", hashes(before)[2]), hashes(after))
        assertTrue("the planner sees the two blue nights: $after", after.contains("\"ends\":0"))
    }
}
