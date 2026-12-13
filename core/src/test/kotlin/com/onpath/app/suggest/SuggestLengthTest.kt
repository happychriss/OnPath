package com.onpath.app.suggest

import com.onpath.app.routing.Activity
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.suggest_pill_longer_km
import com.onpath.strings.suggest_pill_shorter_km
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.cos

/**
 * A wished length is measured on the loop itself, never over the time (owner 2026-12-13): on a made-up network of steep
 * waves (200 m up or down every 500 m eastward) an 8 km loop takes far longer than 8 km on the flat – the whole search
 * runs on it, with a length and with the time that length would be on the flat.
 */
class SuggestLengthTest {
    private val settings = SuggestSettings.parse(File("../tools/suggest-poc/settings.json").readText())
    private val lat = 47.5
    private val lon = 11.2

    /** A square grid of paths, [step] m apart; [wave] = metres up and down again from one column to the next. */
    private fun net(radiusM: Double, wave: Double, step: Double = 500.0): WayNet {
        val b = WayNet.Builder()
        val kind = b.kinds.add(1f, 1f, "highway=path surface=ground")
        val half = (radiusM / step).toInt()
        val n = 2 * half + 1
        val dLat = step / 111_320.0
        val dLon = dLat / cos(Math.toRadians(lat))
        fun ele(x: Int) = if (Math.floorMod(x - half, 2) == 0) 800.0 else 800.0 + wave
        for (y in 0 until n) for (x in 0 until n)
            b.addNode(WayNet.ilon(lon + (x - half) * dLon), WayNet.ilat(lat + (y - half) * dLat), (ele(x) * 4).toInt().toShort())
        fun link(p: Int, q: Int, dz: Double) { b.addLink(p, q, step.toFloat(), kind, up = maxOf(0.0, dz).toFloat(), down = maxOf(0.0, -dz).toFloat()) }
        for (y in 0 until n) for (x in 0 until n) {
            if (x + 1 < n) link(y * n + x, y * n + x + 1, ele(x + 1) - ele(x))
            if (y + 1 < n) link(y * n + x, (y + 1) * n + x, 0.0)
        }
        return b.build(half * n + half)
    }

    private fun run(hours: Double, km: Double, ascent: Double, wave: Double): SuggestResult =
        TourSuggester.suggest(SuggestAsk.about(lat, lon, Activity.HIKE, 2, hours, km, ascent).wish(settings),
            { _, r -> net(r, wave) }, { _, _ -> null }, settings)

    @Test fun aLengthUphillIsNotGuessedFromTheTime() {
        val r = run(hours = 0.0, km = 8.0, ascent = 0.0, wave = 200.0)
        assertTrue("loops found", r.shown.isNotEmpty())
        for (c in r.shown) assertTrue("${c.m} m is about 8 km", c.m in 6_000.0..10_000.0)
        // the same 8 km read as a time on the flat (8 / 4.2 = 1.9 h) would have dropped them all
        val asTime = SuggestAbout.hours(8.0 / 4.2)
        val steep = r.shown.filter { it.hours > 1.1 * asTime[1] }
        assertTrue("uphill loops of that length stay: ${r.shown.map { it.hours }}", steep.isNotEmpty())
        assertTrue("„egal“ is no ascent filter (usual here: ${r.ch.usualUp} m): ${r.shown.map { it.up }}", r.shown.any { it.up > r.ch.usualUp })
        assertTrue("no card says it takes too long", SuggestCards.of(r).cards.none { c -> c.pills.any { " min" in it.text } })
    }

    @Test fun aTimeUphillGivesShorterLoopsThanTheSameTimeOnTheFlat() {
        fun longest(wave: Double) = run(hours = 2.0, km = 0.0, ascent = 0.0, wave = wave).shown.maxOf { it.m }
        assertTrue(longest(200.0) < longest(0.0))
    }

    @Test fun aLengthKeepsAnAscentThatIsWished() {
        val r = run(hours = 0.0, km = 8.0, ascent = 200.0, wave = 100.0)
        assertTrue(r.shown.isNotEmpty())
        for (c in r.shown) { assertTrue("${c.m} m", c.m in 4_200.0..11_000.0); assertTrue("${c.up} m up", c.up <= 250.0) }
    }

    /** A loop outside the wished length says by how many km (with a time it says the minutes). */
    @Test fun thePillNamesTheKilometres() {
        val before = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.GERMANY)
        try {
            val ch = Character(SuggestAsk.about(lat, lon, Activity.HIKE, 2, 0.0, 8.0, 0.0).wish(settings), settings)
            fun pills(km: Double) = SuggestPills.pills(cand(km), listOf(cand(km)), ch).map { it.text }
            assertEquals(listOf(Txt.s(Res.string.suggest_pill_longer_km, "1,0")), pills(11.0))
            assertEquals(listOf(Txt.s(Res.string.suggest_pill_shorter_km, "1,5")), pills(4.5))
            assertEquals(emptyList<String>(), pills(9.9))
        } finally { java.util.Locale.setDefault(before) }
    }

    private fun cand(km: Double) = Candidate(IntArray(0), IntArray(0), km * 1000, 1200.0, 6.0, 0.0, 0.0, 0).apply {
        numbers = Candidate.Numbers(km, 6.0, 1200, 50, 20, 0, 0, 0, 0, 0.0, 0, 0.0, intArrayOf(10, 20, 60, 10), 0, 0, 0, 0,
            emptyList(), emptyList(), emptyList(), 0.0, emptyList())
    }
}
