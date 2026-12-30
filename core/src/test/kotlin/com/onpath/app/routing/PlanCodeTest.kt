package com.onpath.app.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The plan code shared by app and web planner (QR code, link): round trips, limits, damaged input. */
class PlanCodeTest {
    private val meran = GeoPoint(46.67170, 11.15000)
    private val algund = GeoPoint(46.68012, 11.12640)
    private val vellau = GeoPoint(46.68790, 11.11110)

    private fun near(a: GeoPoint, b: GeoPoint) = abs(a.lat - b.lat) < 6e-6 && abs(a.lon - b.lon) < 6e-6

    @Test fun roundTripKeepsEverything() {
        val plan = SharedPlan(
            points = listOf(meran, algund, vellau), activity = Activity.HIKE, sac = 4,
            pinned = setOf(2), names = mapOf(2 to "Gasthaus Vellau", 0 to "Meran"), title = "Waalweg ü ß ✓",
        )
        val back = PlanCode.decode(PlanCode.encode(plan))!!
        assertEquals(3, back.points.size)
        plan.points.zip(back.points).forEach { (a, b) -> assertTrue("$a vs $b", near(a, b)) }
        assertEquals(Activity.HIKE, back.activity)
        assertEquals(4, back.sac)
        assertEquals(setOf(2), back.pinned)
        assertEquals(mapOf(2 to "Gasthaus Vellau", 0 to "Meran"), back.names)
        assertEquals("Waalweg ü ß ✓", back.title)
    }

    @Test fun formatVersion1IsFrozen() {
        // the same text the web planner's browser test expects (web/app/test/share-smoke.mjs): app and browser agree,
        // and codes in QR codes and links already shared keep opening
        val plan = SharedPlan(listOf(GeoPoint(46.6717, 11.15), GeoPoint(46.6879, 11.1111)), Activity.HIKE, 3,
            pinned = setOf(1), names = mapOf(1 to "Vellau"), title = "Waalweg")
        assertEquals("AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU", PlanCode.encode(plan))
        assertEquals(plan.copy(points = plan.points), PlanCode.decode("AQUDAsTcuQTwjYgBqBnjPAIBB1dhYWx3ZWcCBwFWZWxsYXU"))
    }

    @Test fun everyActivitySurvives() {
        for (a in Activity.entries) {
            val back = PlanCode.decode(PlanCode.encode(SharedPlan(listOf(meran, algund), a)))!!
            assertEquals(a, back.activity)
        }
    }

    @Test fun activityCodesAreFixed() {
        // stored codes must never change: BIKE_TOURING = 0 … HIKE = 5 (byte 2 of the code)
        val code = PlanCode.encode(SharedPlan(listOf(meran), Activity.HIKE))
        assertTrue(code.startsWith("AQUC")) // bytes 1, 5, 2
    }

    @Test fun roundTripPlanStaysARoundTrip() {
        val loop = listOf(meran, algund, vellau, meran)
        val back = PlanCode.decode(PlanCode.encode(SharedPlan(loop, Activity.MTB)))!!
        assertEquals(back.points.first(), back.points.last())
        assertTrue(PlanEdits.isRoundTrip(back.points))
    }

    @Test fun codeIsShortEnoughForAQrCode() {
        val pts = (0 until 20).map { GeoPoint(46.6 + it * 0.004, 11.1 + it * 0.003) }
        val code = PlanCode.encode(SharedPlan(pts, Activity.BIKE_TREKKING))
        assertTrue("${code.length} chars", code.length < 140)
    }

    @Test fun worksAcrossTheWorld() {
        val pts = listOf(GeoPoint(-33.86, 151.21), GeoPoint(64.14, -21.94), GeoPoint(0.0, 0.0), GeoPoint(-90.0, 180.0))
        val back = PlanCode.decode(PlanCode.encode(SharedPlan(pts, Activity.EBIKE)))!!
        pts.zip(back.points).forEach { (a, b) -> assertTrue("$a vs $b", near(a, b)) }
    }

    @Test fun parseFindsTheCodeInLinksAndText() {
        val plan = SharedPlan(listOf(meran, vellau), Activity.BIKE_TOURING)
        val code = PlanCode.encode(plan)
        for (text in listOf(
            "https://planer.example.org/#p=$code",
            PlanCode.link("https://planer.example.org/?x=1#old", plan),
            "https://planer.example.org/?a=1&p=$code",
            "p=$code",
            "  $code\n",
        )) assertNotNull(text, PlanCode.parse(text))
    }

    @Test fun linkKeepsThePlanAfterTheHash() {
        val link = PlanCode.link("https://planer.example.org/index.html#something", SharedPlan(listOf(meran), Activity.HIKE))
        assertTrue(link, link.startsWith("https://planer.example.org/index.html#p="))
    }

    @Test fun damagedInputIsNullNeverACrash() {
        val code = PlanCode.encode(SharedPlan(listOf(meran, algund, vellau), Activity.HIKE, names = mapOf(1 to "Algund")))
        for (cut in 1 until code.length) PlanCode.decode(code.substring(0, cut)) // must not throw
        for (text in listOf("", "   ", "hello world", "https://example.org/", "p=", "p=!!!!", "#p=A", "AAAA", "_____"))
            assertNull(text, PlanCode.parse(text))
        assertNull(PlanCode.parse("x".repeat(20_000)))
        // D1 (shared Wire reader): the point count 2 as a 10-byte varint (0x82, 0x80×8, 0x00) – longer than the 9 bytes a
        // varint may take – is a damaged code: null, reported with BrokenBytes as the cause
        val two = java.util.Base64.getUrlDecoder().decode(PlanCode.encode(SharedPlan(listOf(meran, algund), Activity.HIKE)))
        assertEquals("version, activity, SAC, then the count 2", 2, two[3].toInt())
        val long = two.copyOf(3) + byteArrayOf(0x82.toByte()) + ByteArray(8) { 0x80.toByte() } + byteArrayOf(0) + two.copyOfRange(4, two.size)
        com.onpath.app.debug.Problems.clear()
        assertNull(PlanCode.decode(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(long)))
        assertTrue("reported with BrokenBytes: ${com.onpath.app.debug.Problems.snapshot()}", com.onpath.app.debug.Problems.snapshot().any {
            it.area == "plan" && it.message.startsWith("Plan code not readable") && it.detail.orEmpty().contains("BrokenBytes")
        })
        // the reader checks the end itself (the Wasm build need not raise an index exception): BrokenBytes, nothing else
        assertTrue(runCatching { com.onpath.app.wire.Wire.In(ByteArray(0)).byte() }.exceptionOrNull() is com.onpath.app.wire.BrokenBytes)
    }

    @Test fun newerVersionIsRefused() {
        val code = PlanCode.encode(SharedPlan(listOf(meran), Activity.HIKE))
        assertNull(PlanCode.decode("Ag" + code.drop(2))) // version byte 2
    }

    /** Field bug 2026-10-31: a bike plan link with T level 0 was "Plan-Link nicht lesbar". */
    @Test fun levelZeroReadsAsT2ForBikesButNotForAHike() {
        fun withLevel0(a: Activity): String {
            val bytes = java.util.Base64.getUrlDecoder().decode(PlanCode.encode(SharedPlan(listOf(meran, algund), a)))
            bytes[2] = 0 // version, activity, SAC
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
        for (a in Activity.entries.filter { it != Activity.HIKE }) {
            val back = PlanCode.decode(withLevel0(a))!!
            assertEquals(a, back.activity)
            assertEquals(2, back.sac)
        }
        assertNull(PlanCode.decode(withLevel0(Activity.HIKE)))
    }

    @Test fun unknownFieldsAreSkipped() {
        // a newer app may add fields: tag 9, length 3 after a valid plan
        val plain = SharedPlan(listOf(meran, algund), Activity.MTB, title = "T")
        val bytes = java.util.Base64.getUrlDecoder().decode(PlanCode.encode(plain)) + byteArrayOf(9, 3, 1, 2, 3)
        val code = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        assertEquals("T", PlanCode.decode(code)!!.title)
    }

    @Test fun matchesTheJdkBase64() {
        val plan = SharedPlan(listOf(meran, algund, vellau), Activity.HIKE, names = mapOf(1 to "Algund ö"), title = "x")
        val code = PlanCode.encode(plan)
        val bytes = java.util.Base64.getUrlDecoder().decode(code)
        assertEquals(code, java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))
    }

    @Test fun limitsAreKept() {
        val many = (0 until PlanCode.MAX_POINTS).map { GeoPoint(46.0 + it * 1e-3, 11.0) }
        val longName = "N".repeat(300)
        val back = PlanCode.decode(PlanCode.encode(SharedPlan(many, Activity.HIKE, names = mapOf(0 to longName, 950 to "kept"))))!!
        assertEquals(PlanCode.MAX_POINTS, back.points.size)
        assertEquals(PlanCode.MAX_NAME, back.names[0]!!.length)
        assertEquals("kept", back.names[950])
    }

    /**
     * A plan of [PlanCode.MAX_POINTS] points of a long ride (2.7 km apart, every 10th named) fits where it goes: the code
     * reads back (under the reader's text limit) and, as base64 inside a sync item, far below the mailbox's 32 KiB.
     */
    @Test fun aFullPlanFitsTheReaderAndASyncItem() {
        var lat = 52.0; var lon = 5.0
        val pts = (0 until PlanCode.MAX_POINTS).map { k -> lat += 0.017 * kotlin.math.sin(k * 0.7); lon += 0.021 * kotlin.math.cos(k * 0.3); GeoPoint(lat, lon) }
        val names = pts.indices.filter { it % 10 == 0 }.associateWith { "Ort Nummer $it am Weg" }
        val code = PlanCode.encode(SharedPlan(pts, Activity.BIKE_TOURING, 2, emptySet(), names, "Long ride"))
        assertEquals(PlanCode.MAX_POINTS, PlanCode.decode(code)!!.points.size)
        // the item carries the code as text, sealed (+16 bytes) and base64 (× 4/3): measured ~ code length × 1.4
        assertTrue("code ${code.length} chars", code.length * 4 / 3 + 1024 < 32 * 1024)
        println("1000 points: code ${code.length} chars")
        // 25 booked hotels with their long Booking links do not fit: the item is refused and the version before stays – a code
        // cut at the limit was stored and synced, and no side could open the tour any more
        val stops = (0..50).map { GeoPoint(48.1 - it * 0.045, 11.5 + it * 0.013) }
        val nights = (1..49 step 2).associateWith { NightMark(Hotel("Gasthof $it", "Dorfstraße $it, 6020 Innsbruck",
            "https://www.booking.com/hotel/at/gasthof-$it.de.html?label=".padEnd(PlanCode.MAX_LINK, 'x'))) }
        val trip = SharedPlan(stops, Activity.HIKE, 3, title = "München – Venedig", days = 26, nights = nights)
        val fits = PlanCode.encode(trip.copy(nights = nights.filterKeys { it < 20 }))
        val ledger = com.onpath.app.sync.SyncLedger.empty()
        val id = "A".repeat(22); val device = "A".repeat(11)
        ledger.save(id, fits, trip.title, 1L, device)
        ledger.save(id, PlanCode.encode(trip), trip.title, 2L, device)
        val kept = com.onpath.app.sync.SyncLedger.read(ledger.write()).get(id)!!.plan!!
        assertEquals("the stored tour still opens, as it was (${kept.length} chars)", PlanCode.parse(fits), PlanCode.parse(kept))
    }

    /** „Fähren meiden“ (Chriss 2026-12-08) rides in tag 8 as the marked-trails level + 4; an unknown value reads as none. */
    @Test fun avoidFerriesTravelsWithThePlan() {
        for (t in listOf(0, 1, 2, 4, 5, 6))
            assertEquals(t, PlanCode.decode(PlanCode.encode(SharedPlan(listOf(meran, algund), Activity.BIKE_TOURING, trails = t)))!!.trails)
        assertNull(PlanCode.decode(PlanCode.encode(SharedPlan(listOf(meran, algund), Activity.BIKE_TOURING, trails = 3)))!!.trails)
    }

    /** „Wegwahl“ (tag 12, owner 2026-12-30): travels with the plan; an app without the tag (0.18.25) keeps all else, a code without a choice is as before. */
    @Test fun theWayChoiceTravelsAndAnOlderAppKeepsTheRest() {
        val plain = SharedPlan(listOf(meran, algund, GeoPoint(46.70, 11.10)), Activity.BIKE_TOURING, 2, setOf(1), mapOf(1 to "Algund"), "Tour",
            days = 2, nights = mapOf(1 to NightMark(Hotel("Gasthof"))), description = "Text", trails = 6)
        for (v in (0 until 64).filter(MarkedTrails::isValid)) {
            val code = PlanCode.encode(plain.copy(trails = v))
            assertEquals(v, PlanCode.decode(code)!!.trails)
            // the older app: everything but the choice, „Fähren meiden“ and the level included
            assertEquals(PlanCode.decode(PlanCode.encode(plain.copy(trails = MarkedTrails.plain(v)))), PlanCode.decode(code, knownTags = 11))
        }
        assertEquals("a code without a choice is the one of 0.18.25", "AQACA8TcuQTwjYgBlA3vJIgfnykCAQRUb3VyAgcBQWxndW5kAwECBQsBAgEHR2FzdGhvZgYEVGV4dAgBBg", PlanCode.encode(plain))
    }

    @Test fun controlCharactersAreDropped() {
        val back = PlanCode.decode(PlanCode.encode(SharedPlan(listOf(meran), Activity.HIKE, title = "a\nb\u0000c", names = mapOf(0 to "  "))))!!
        assertEquals("abc", back.title)
        assertTrue(back.names.isEmpty())
    }

    /** A plan over [PlanCode.MAX_POINTS] is never cut silently (Chriss' 2706 km ride came back with its first 500 points). */
    @Test fun aPlanOverTheLimitIsNeverCutSilently() {
        val pts = (0 until PlanCode.MAX_POINTS + 100).map { GeoPoint(46.0 + it * 0.001, 11.0) }
        val plan = SharedPlan(pts, Activity.BIKE_TOURING, 2, emptySet(), emptyMap(), null)
        assertTrue(PlanCode.tooManyPoints(plan))
        val cut = runCatching { PlanCode.encode(plan) }
        assertTrue("encode refuses it instead of keeping the first ${PlanCode.MAX_POINTS}", cut.exceptionOrNull() is PlanCode.TooManyPoints)
        assertTrue(!PlanCode.tooManyPoints(plan.copy(points = pts.take(PlanCode.MAX_POINTS))))
    }
}

