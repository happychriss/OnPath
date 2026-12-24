package com.onpath.web

import com.onpath.app.suggest.Candidate
import com.onpath.app.suggest.Character
import com.onpath.app.suggest.Land
import com.onpath.app.suggest.SuggestAbout
import com.onpath.app.suggest.SuggestPills
import com.onpath.app.routing.Activity
import com.onpath.app.suggest.SuggestSettings
import com.onpath.app.suggest.Wish
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.suggest_note_flat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Round-trip suggestions through the web engine's entry (WebSuggest – `suggest` in WebApi): the two steps the page uses
 * (`need`, then `run`), the wish JSON, the cards' pills (sketch 7) and – where the routing data and the suggest files are
 * on this computer (E5_N50.rd5, the Hilden cells; skipped otherwise, as the app's NetReaderTest) – a real run of the
 * app's TourSuggester on them.
 */
class WebSuggestTest {
    private val repo = File("../..").canonicalFile
    private val root = Files.createTempDirectory("websuggest").toFile()
    private val home = System.getProperty("user.home")
    private val cells = File(System.getenv("SUGGEST_FILES") ?: "$home/onpath-suggest-poc/suggest-file/cells-c2")
    private val hilden = """{"lat":51.168,"lon":6.9395,"activity":"HIKE","sac":2,"hours":2,"ascent":400,"ziel":[]}"""

    @After fun tidy() { root.deleteRecursively(); Txt.setLanguage("en") }

    /**
     * The planner's − / + scales (web/app/src/suggest.ts, written out there) are the shared SuggestAbout's: the limits, the
     * steps and the first + on „egal“, per activity (owner 2026-12-13: time, length and ascent the same in app and planner).
     */
    @Test fun thePlannersScalesAreTheSharedOnes() {
        val ts = repo.resolve("web/app/src/suggest.ts").readText()
        fun num(name: String): Double = Regex("""\b$name = (-?[0-9.]+)""").find(ts)?.groupValues?.get(1)?.toDouble()
            ?: throw AssertionError("suggest.ts has no $name")
        assertEquals(SuggestAbout.H_MIN, num("H_MIN"), 0.0)
        assertEquals(SuggestAbout.H_MAX, num("H_MAX"), 0.0)
        assertEquals(SuggestAbout.H_STEP, num("H_STEP"), 0.0)
        assertEquals(SuggestAbout.HOURS_START, num("HOURS_START"), 0.0)
        assertEquals(SuggestAbout.UP_MAX, num("UP_MAX"), 0.0)
        assertEquals(SuggestAbout.UP_STEP, num("UP_STEP"), 0.0)
        assertEquals("FLAT", SuggestAbout.FLAT, num("FLAT"), 0.0)
        // kmStart = (a: Activity) => isHike(a) ? 8 : a === 'MTB' || a === 'EMTB' ? 25 : 35 – the others: isHike(a) ? foot : wheels
        val start = Regex("""kmStart = \(a: Activity\) => isHike\(a\) \? ([0-9.]+) : a === 'MTB' \|\| a === 'EMTB' \? ([0-9.]+) : ([0-9.]+);""")
            .find(ts)?.groupValues?.drop(1)?.map { it.toDouble() } ?: throw AssertionError("suggest.ts: kmStart not in its known form")
        fun footWheels(name: String): List<Double> = Regex("""$name = \(a: Activity\) => isHike\(a\) \? ([0-9.]+) : ([0-9.]+);""")
            .find(ts)?.groupValues?.drop(1)?.map { it.toDouble() } ?: throw AssertionError("suggest.ts: $name not in its known form")
        val (step, least, most) = listOf("kmStep", "kmMin", "kmMax").map(::footWheels)
        for (a in Activity.entries) {
            val foot = a == Activity.HIKE
            val mtb = a == Activity.MTB || a == Activity.EMTB
            assertEquals("kmStart $a", SuggestAbout.kmStart(a), if (foot) start[0] else if (mtb) start[1] else start[2], 0.0)
            assertEquals("kmStep $a", SuggestAbout.kmStep(a), if (foot) step[0] else step[1], 0.0)
            assertEquals("kmMin $a", SuggestAbout.kmMin(a), if (foot) least[0] else least[1], 0.0)
            assertEquals("kmMax $a", SuggestAbout.kmMax(a), if (foot) most[0] else most[1], 0.0)
        }
    }

    private fun withSettings() {
        Engine.init(root.path)
        File(root, "assets/suggest").mkdirs()
        repo.resolve("tools/suggest-poc/settings.json").copyTo(File(root, WebSuggest.SETTINGS), overwrite = true)
    }

    @Test fun withoutTheSettingsNothingIsAskedFor() {
        Engine.init(root.path)
        assertEquals("""{"parts":[],"cells":[],"settings":false}""", WebSuggest.call("need", hilden))
        assertTrue(WebSuggest.call("run", hilden).startsWith("{\"error\":"))
        assertTrue(WebSuggest.call("other", hilden).startsWith("{\"error\":"))
    }

    @Test fun needNamesTheRoutingPartsAndTheCellsInReach() {
        withSettings()
        val json = WebSuggest.call("need", hilden)
        assertTrue(json, json.contains("[\"E5_N50.rd5\","))
        val S = SuggestSettings.parse(File(root, WebSuggest.SETTINGS).readText())
        val w = WebSuggest.parseWish(S, hilden).wish
        val r = Character(w, S).radius(S)
        for (c in Land.cellsFor(6.9395, 51.168, r)) assertTrue("cell ${c[0]}/${c[1]} in $json", json.contains("[${c[0]},${c[1]}]"))
        assertTrue(json.endsWith("\"settings\":true}"))
    }

    @Test fun theWishReadsThePlannersActivityAndTheOneValues() {
        withSettings()
        val S = SuggestSettings.parse(File(root, WebSuggest.SETTINGS).readText())
        val a = WebSuggest.parseWish(S, """{"lat":51.1,"lon":6.8,"activity":"BIKE_TREKKING","sac":3,"hours":3,"ascent":0,"ziel":["wasser","gipfel","nix"]}""")
        assertEquals("gravel", a.wish.activity)
        // „etwa 3 h“: the shared span (SuggestAbout, as the app's SuggestWish.ask)
        assertEquals(2.25, a.wish.hours[0], 0.0); assertEquals(3.75, a.wish.hours[1], 0.0)
        assertEquals("„egal“", null, a.wish.ascent)
        assertEquals(listOf("gipfel", "wasser"), a.wish.ziel) // the settings' order, unknown kinds left out
        val h = WebSuggest.parseWish(S, hilden)
        assertEquals("hike", h.wish.activity); assertEquals(2, h.wish.tLevel)
        assertEquals(1.5, h.wish.hours[0], 0.0); assertEquals(2.5, h.wish.hours[1], 0.0)
        assertEquals(500.0, h.wish.ascentHi!!, 0.0) // „etwa 400 m“ = 300–500 m
        assertEquals(null, WebSuggest.parseWish(S, """{"lat":51.1,"lon":6.8,"activity":"HIKE","sac":2,"hours":2,"ascent":null,"ziel":[]}""").wish.ascent)
        assertEquals("„egal“: no ascent limit", true, a.wish.anyUp)
        // a length instead of a time („etwa 8 km“): the shared span, measured in km
        val l = WebSuggest.parseWish(S, """{"lat":51.1,"lon":6.8,"activity":"HIKE","sac":2,"hours":0,"km":8,"ascent":0,"ziel":[]}""")
        assertEquals(listOf(6.0, 10.0), l.wish.km!!.toList())
        assertTrue(Character(l.wish, S).byKm)
        assertEquals("without km: a time", null, h.wish.km)
        // neither: no search, an error the page can show
        val neither = """{"lat":51.1,"lon":6.8,"activity":"HIKE","sac":2,"hours":0,"km":0,"ascent":0,"ziel":[]}"""
        assertTrue(WebSuggest.call("run", neither).startsWith("{\"error\":"))
        assertEquals("mtb", WebSuggest.methodActivity(com.onpath.app.routing.Activity.EMTB))
        assertEquals("bike", WebSuggest.methodActivity(com.onpath.app.routing.Activity.EBIKE))
    }

    private fun cand(axes: DoubleArray, ascent: Int = 100, hours: Double = 2.5, road: Int = 0, town: Int = 0, cross: Int = 0,
                     ground: IntArray = intArrayOf(10, 20, 60, 10), track: Int = 0): Candidate {
        val c = Candidate(IntArray(0), IntArray(0), 10_000.0, ascent.toDouble(), hours, 0.0, 0.0, cross)
        axes.copyInto(c.axes)
        c.numbers = Candidate.Numbers(10.0, hours, ascent, 50, 20, town, 0, road, 0, 0.0, 0, 0.0, ground, 0, cross, 0, 0,
            emptyList(), emptyList(), emptyList(), 0.0, emptyList(), trackPct = track)
        return c
    }

    @Test fun pillsAsSketch7() {
        withSettings()
        Txt.setLanguage("de")
        val S = SuggestSettings.parse(File(root, WebSuggest.SETTINGS).readText())
        val ch = Character(Wish.of(S, 6.9, 51.1, "hike", 2, doubleArrayOf(2.0, 3.0), ascent = arrayOf(null, 400.0)), S)
        val best = cand(doubleArrayOf(0.95, 0.9, 0.9, 0.9, 1.0))
        val mid = cand(doubleArrayOf(0.7, 0.7, 0.7, 0.7, 1.0))
        val weak = cand(doubleArrayOf(0.4, 0.5, 0.5, 0.45, 1.0), ascent = 520, hours = 3.6, road = 450, town = 35, cross = 1,
            ground = intArrayOf(70, 10, 10, 10))
        val list = listOf(best, mid, weak)
        val pb = SuggestPills.pills(best, list, ch)
        assertEquals(2, pb.size) // only the two strongest strengths
        assertTrue(pb.all { it.cls.startsWith("g") })
        assertEquals("grün", pb[0].text) // the farthest above the mean first
        assertTrue(SuggestPills.pills(mid, list, ch).isEmpty()) // in the middle of the list: nothing stands out
        val pw = SuggestPills.pills(weak, list, ch)
        assertEquals(listOf("↑ 520 m – mehr als geplant", "36 min länger als geplant"), pw.map { it.text }) // a missed wish first
        assertTrue(pw.all { it.cls.startsWith("y") })
        assertEquals("y2", pw[0].cls) // 120 m over: clear (50 … 150)
        // alike on every axis: no pills at all
        val same = listOf(cand(doubleArrayOf(0.8, 0.8, 0.8, 0.8, 1.0)), cand(doubleArrayOf(0.82, 0.79, 0.8, 0.81, 1.0)))
        assertTrue(SuggestPills.pills(same[0], same, ch).isEmpty())
        // a weak Weg says why: here the asphalt
        val paved = cand(doubleArrayOf(0.8, 0.8, 0.3, 0.8, 1.0), ground = intArrayOf(80, 10, 5, 5))
        val ok = listOf(paved, cand(doubleArrayOf(0.8, 0.8, 0.9, 0.8, 1.0)), cand(doubleArrayOf(0.8, 0.8, 0.85, 0.8, 1.0)))
        assertEquals(listOf("viel Asphalt"), SuggestPills.pills(paved, ok, ch).map { it.text })
    }

    @Test fun aRealRunGivesCardsWithLoops() {
        RoutedEngine.need("E5_N50.rd5")
        assumeTrue("no Hilden suggest files in $cells", File(cells, "10-531-341/suggest.bin").isFile)
        withSettings()
        Txt.setLanguage("de")
        RoutedEngine.link(root, "E5_N50.rd5")
        for (d in cells.listFiles()!!.filter { it.name.startsWith("10-") }) {
            File(root, "suggest/${d.name}").mkdirs()
            Files.createSymbolicLink(File(root, "suggest/${d.name}/suggest.bin").toPath(), File(d, "suggest.bin").toPath())
        }
        val json = WebSuggest.call("run", hilden)
        assertFalse(json, json.startsWith("{\"error\""))
        val cards = Regex("\\{\"id\":").findAll(json).count()
        assertTrue(json.take(400), cards in 1..5)
        assertTrue(json.contains("\"coords\":[[51."))
        assertTrue(json.contains("\"mapUpdating\":false"))
        for (m in Regex("\"pills\":\\[([^\\]]*)]").findAll(json)) {
            val p = m.groupValues[1]
            assertTrue(p, Regex("\"c\":\"g").findAll(p).count() <= 2 && Regex("\"c\":\"y").findAll(p).count() <= 2)
        }
    }

    /**
     * „möglichst eben“ on real data (owner 2026-12-20; Hilden – the Neandertal's slopes nearby): every card stays within
     * the flat limits (≤ flat_m_per_km of the longest wished way), or the run says that nothing that flat was found and
     * shows the flattest. The flat-land run (Niederrhein) is a manual check with that region's files.
     */
    @Test fun aFlatWishOnRealData() {
        RoutedEngine.need("E5_N50.rd5")
        assumeTrue("no Hilden suggest files in $cells", File(cells, "10-531-341/suggest.bin").isFile)
        withSettings()
        Txt.setLanguage("de")
        RoutedEngine.link(root, "E5_N50.rd5")
        for (d in cells.listFiles()!!.filter { it.name.startsWith("10-") }) {
            File(root, "suggest/${d.name}").mkdirs()
            Files.createSymbolicLink(File(root, "suggest/${d.name}/suggest.bin").toPath(), File(d, "suggest.bin").toPath())
        }
        val flat = """{"lat":51.168,"lon":6.9395,"activity":"HIKE","sac":2,"hours":0,"km":8,"ascent":-1,"ziel":[]}"""
        val json = WebSuggest.call("run", flat)
        assertFalse(json, json.startsWith("{\"error\""))
        val S = SuggestSettings.parse(File(root, WebSuggest.SETTINGS).readText())
        val cap = Character(WebSuggest.parseWish(S, flat).wish, S).upCap
        // a card's ascent is a number; the run's range "ascent":[…] is not
        val all = Regex("\"ascent\":(\\d+)").findAll(json).map { it.groupValues[1].toInt() }.toList()
        assertTrue(json.take(400), all.isNotEmpty())
        assertTrue("every card ≤ $cap m, or the note that nothing is that flat: $all\n${json.take(600)}",
            all.all { it <= cap } || json.contains(Txt.s(Res.string.suggest_note_flat)))
        println("flat wish at Hilden, 8 km: cap $cap m, cards ↑ $all")
    }
}
