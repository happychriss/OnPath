package com.onpath.app.navigation

import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.JunctionCue
import com.onpath.app.routing.WayAttrs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale
import kotlin.math.abs

/**
 * „Straßennamen ansagen“ (captain 2026-12-09, Developer tools, default off): with the switch on a turn says the name of
 * the street it goes onto – „rechts in die Laurinstraße“; without a name (or with the switch off) the sentence of today.
 * A roundabout never gets a name; the crossing announcement (e) is not part of this.
 */
class StreetNamesVoiceTest {
    private val saved = Locale.getDefault()
    @After fun back() = Locale.setDefault(saved)

    /** 400 m north on Hauptstraße, a [cue] at 400 m, then 400 m east on Laurinstraße (both roads). */
    private fun lShape(cue: JunctionCue = JunctionCue.RIGHT, exit: Int = 0): List<GeoPoint> {
        val pts = ArrayList<GeoPoint>()
        var lat = 51.1690; var lon = 6.9250
        fun leg(deg: Double, m: Int) {
            val r = Math.toRadians(deg)
            repeat(m) {
                pts[pts.size - 1] = pts.last().copy(way = WayAttrs("quiet_road", "asphalt"))
                lat += kotlin.math.cos(r) / 111_320.0
                lon += kotlin.math.sin(r) / (111_320.0 * kotlin.math.cos(Math.toRadians(lat)))
                pts += GeoPoint(lat, lon)
            }
        }
        pts += GeoPoint(lat, lon)
        leg(0.0, 400)
        pts[pts.size - 1] = pts.last().copy(turn = cue, exit = exit)
        leg(90.0, 400)
        return pts
    }

    /** The map's names: north-south = Hauptstraße, east-west = Laurinstraße. */
    private val map = StreetNameSource { _, _, bearing ->
        val b = ((bearing % 180) + 180) % 180
        when { abs(b - 90) < 20 -> "Laurinstraße"; b < 20 || b > 160 -> "Hauptstraße"; else -> null }
    }

    private fun junctions(line: List<GeoPoint>, names: StreetNameSource?): List<Phrase.Junction> {
        val g = VoiceGuide()
        var t = 0L
        return (0..160).mapNotNull { k ->
            t += 1000
            g.update(VoiceGuide.Input(t, line, 1, k * 5.0, onRoute = true, speedMps = 5.0, bike = true, names = names))
        }.filterIsInstance<Phrase.Junction>()
    }

    @Test fun theTurnNamesTheStreetItGoesOnto() {
        val said = junctions(lShape(), map)
        assertEquals(listOf("Laurinstraße", "Laurinstraße"), said.map { it.name })   // early + now on the bike
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Gleich rechts in die Laurinstraße.", VoiceText.of(said.last()))
        Locale.setDefault(Locale.UK)
        assertEquals("Now turn right onto Laurinstraße.", VoiceText.of(said.last()))
    }

    @Test fun switchOffSaysTodaysSentence() {
        val said = junctions(lShape(), null)
        assertEquals(listOf(null, null), said.map { it.name })
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Gleich rechts.", VoiceText.of(said.last()))
    }

    @Test fun aRoundaboutHasNoName() {
        val said = junctions(lShape(JunctionCue.ROUNDABOUT, exit = 2), map)
        assertEquals(listOf(null, null), said.map { it.name })
    }

    /** A turn that stays on the same street (it bends at a crossing): no name – "rechts in die Hauptstraße" on it is odd. */
    @Test fun theSameStreetIsNotNamed() {
        val said = junctions(lShape(), StreetNameSource { _, _, _ -> "Hauptstraße" })
        assertEquals(listOf(null, null), said.map { it.name })
    }

    /** A source that fails is no reason to miss a turn: the turn is said without the name. */
    @Test fun aFailingSourceStillSaysTheTurn() {
        val said = junctions(lShape(), StreetNameSource { _, _, _ -> throw IllegalStateException("tile broken") })
        assertEquals(2, said.size)
        assertNull(said.last().name)
    }

    /**
     * Captain 2026-12-10 (Hilden): a turn onto a way said with a way word (Radweg, Feldweg, Pfad) keeps the word and the
     * name follows it – Chriss 2026-12-10 variant 2, no comma: „auf den Radweg Berliner Straße“, EN „onto the Berliner
     * Straße cycle path“. The plain „Weg“ says nothing more (Chriss): with a name the street form „in die …“, without one
     * the turn alone. Onto a real street: „in die …“ as before; the "danach" part alike.
     */
    @Test fun aWayWordKeepsItsWordAndTheNameFollows() {
        fun say(onto: WayKind?, name: String?) = VoiceText.of(Phrase.Junction(20.0, Turn.LEFT, onto = onto, name = name))
        Locale.setDefault(Locale.GERMANY)
        assertEquals("Gleich links auf den Radweg Berliner Straße.", say(WayKind.CYCLEWAY, "Berliner Straße"))
        assertEquals("Gleich links in die Heubesstraße.", say(WayKind.WAY, "Heubesstraße"))
        assertEquals("Gleich links.", say(WayKind.WAY, null))
        assertEquals("Gleich links.", say(WayKind.WAY, "Oerkhaus"))
        assertEquals("Gleich links auf den Feldweg Galgenberger Weg.", say(WayKind.TRACK, "Galgenberger Weg"))
        assertEquals("Gleich links auf den Pfad Hülsberg.", say(WayKind.PATH, "Hülsberg"))
        assertEquals("Gleich links in die Laurinstraße.", say(WayKind.ROAD, "Laurinstraße"))
        assertEquals("Gleich links in die Laurinstraße.", say(null, "Laurinstraße"))
        // a farm / house name with no known ending: not said, the way word as today
        assertEquals("Gleich links auf den Feldweg.", say(WayKind.TRACK, "Oerkhaus"))
        assertEquals("In 100 Metern rechts in die Laurinstraße, danach gleich links auf den Radweg Berliner Straße.",
            VoiceText.of(Phrase.Junction(100.0, Turn.RIGHT, name = "Laurinstraße", then = Turn.LEFT,
                thenOnto = WayKind.CYCLEWAY, thenName = "Berliner Straße")))
        Locale.setDefault(Locale.UK)
        assertEquals("Now turn left onto the Berliner Straße cycle path.", say(WayKind.CYCLEWAY, "Berliner Straße"))
        assertEquals("Now turn left onto the Galgenberger Weg track.", say(WayKind.TRACK, "Galgenberger Weg"))
        assertEquals("Now turn left onto Heubesstraße.", say(WayKind.WAY, "Heubesstraße"))
        assertEquals("Now turn left.", say(WayKind.WAY, null))
        assertEquals("Now turn left onto Laurinstraße.", say(WayKind.ROAD, "Laurinstraße"))
    }

    /** Hilden names (captain 2026-12-10): -heide „die“, -berg „den“; „Oerkhaus“ (a farm) no name. */
    @Test fun heideAndBerg() {
        Locale.setDefault(Locale.GERMANY)
        fun say(name: String) = VoiceText.of(Phrase.Junction(20.0, Turn.RIGHT, name = name))
        assertEquals("Gleich rechts in die Henkenheide.", say("Henkenheide"))
        assertEquals("Gleich rechts in den Hülsberg.", say("Hülsberg"))
        assertEquals("Gleich rechts.", say("Oerkhaus"))
    }

    @Test fun germanArticleByTheNamesEnding() {
        Locale.setDefault(Locale.GERMANY)
        fun say(name: String?) = VoiceText.of(Phrase.Junction(20.0, Turn.LEFT, onto = WayKind.ROAD, name = name))
        assertEquals("Gleich links in die Laurinstraße.", say("Laurinstraße"))
        assertEquals("Gleich links in die Mühlengasse.", say("Mühlengasse"))
        assertEquals("Gleich links in den Galgenberger Weg.", say("Galgenberger Weg"))
        assertEquals("Gleich links in den Hildener Ring.", say("Hildener Ring"))
        // no article known ("Am Bahndamm", "Kirchplatz"): the way word as today
        assertEquals("Gleich links auf die Straße.", say("Am Bahndamm"))
        assertEquals("Gleich links auf die Straße.", say("Kirchplatz"))
        assertEquals("Gleich links auf die Straße.", say(null))
        // the second turn names its own street
        assertEquals("In 100 Metern rechts in die Laurinstraße, danach gleich links in den Mühlenweg.",
            VoiceText.of(Phrase.Junction(100.0, Turn.RIGHT, name = "Laurinstraße", then = Turn.LEFT, thenName = "Mühlenweg")))
        // two equal turns with a name are two turns, not "zweimal"
        assertEquals("Gleich rechts, danach gleich rechts in die Laurinstraße.",
            VoiceText.of(Phrase.Junction(20.0, Turn.RIGHT, then = Turn.RIGHT, thenName = "Laurinstraße")))
    }
}
