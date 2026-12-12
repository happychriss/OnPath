package com.onpath.app.navigation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale
import com.onpath.strings.*

/** The spoken sentences (docs/design/voice-guidance.md §3) in English and German. */
class VoiceTextTest {
    private val saved = Locale.getDefault()
    @After fun back() = Locale.setDefault(saved)

    private fun de(block: () -> Unit) { Locale.setDefault(Locale.GERMANY); block() }

    @Test fun english() {
        assertEquals("In 100 meters, turn left.", VoiceText.of(Phrase.Junction(110.0, Turn.LEFT)))
        assertEquals("Now turn sharp right.", VoiceText.of(Phrase.Junction(20.0, Turn.SHARP_RIGHT)))
        assertEquals("In 50 meters, turn left onto the track, then turn right.",
            VoiceText.of(Phrase.Junction(60.0, Turn.LEFT, onto = WayKind.TRACK, then = Turn.RIGHT)))
        assertEquals("In 100 meters, turn right, then 3 kilometers straight on.",
            VoiceText.of(Phrase.Junction(100.0, Turn.RIGHT, straightM = 3_040.0)))
        assertEquals("In 150 meters, at the roundabout take the second exit.", VoiceText.of(Phrase.Junction(160.0, Turn.ROUNDABOUT, exit = 2)))
        assertEquals("Off we go. 12 kilometers to Lana, about 50 minutes.", VoiceText.of(Phrase.Start(12_200.0, 2_950.0, "Lana")))
        assertEquals("Gasthof Hochmuth reached. On to Algund, 4 kilometers.",
            VoiceText.of(Phrase.StopReached("Gasthof Hochmuth", 2, "Algund", 4_020.0)))
        assertEquals("Stop 3 reached.", VoiceText.of(Phrase.StopReached(null, 3, null, null)))
        assertEquals("Stop 6 reached. Please turn around.", VoiceText.of(Phrase.StopReached(null, 6, null, null, turnRound = true)))
        assertEquals("Stop 6 reached. Please turn around, then turn right.",
            VoiceText.of(Phrase.StopReached(null, 6, null, null, turnRound = true, then = Phrase.Junction(0.0, Turn.RIGHT))))
    }

    @Test fun german() = de {
        assertEquals("In 100 Metern links.", VoiceText.of(Phrase.Junction(110.0, Turn.LEFT)))
        assertEquals("Gleich scharf rechts.", VoiceText.of(Phrase.Junction(20.0, Turn.SHARP_RIGHT)))
        assertEquals("In 50 Metern links auf den Feldweg, danach gleich rechts.",
            VoiceText.of(Phrase.Junction(60.0, Turn.LEFT, onto = WayKind.TRACK, then = Turn.RIGHT)))
        assertEquals("In 100 Metern rechts auf den Radweg.", VoiceText.of(Phrase.Junction(100.0, Turn.RIGHT, onto = WayKind.CYCLEWAY)))
        // the plain „Weg“ says nothing more (Chriss 2026-12-10): the turn alone
        assertEquals("In 100 Metern links.", VoiceText.of(Phrase.Junction(100.0, Turn.LEFT, onto = WayKind.WAY)))
        assertEquals("In 100 Metern rechts, dann 3 Kilometer geradeaus.", VoiceText.of(Phrase.Junction(100.0, Turn.RIGHT, straightM = 3_040.0)))
        assertEquals("In 1,5 Kilometern links halten.", VoiceText.of(Phrase.Junction(1_480.0, Turn.KEEP_LEFT)))
        assertEquals("In 150 Metern im Kreisverkehr die zweite Ausfahrt.", VoiceText.of(Phrase.Junction(160.0, Turn.ROUNDABOUT, exit = 2)))
        assertEquals("Los geht's. 12 Kilometer bis Lana, etwa 50 Minuten.", VoiceText.of(Phrase.Start(12_200.0, 2_950.0, "Lana")))
        assertEquals("Los geht's. 1,5 Kilometer, etwa eine Stunde 20 Minuten.", VoiceText.of(Phrase.Start(1_500.0, 4_700.0, null)))
        assertEquals("Neue Route. In 200 Metern rechts.", VoiceText.of(Phrase.NewRoute(Phrase.Junction(210.0, Turn.RIGHT))))
        assertEquals("Neue Route. Bitte umdrehen.", VoiceText.of(Phrase.NewRoute(null, turnRound = true)))
        assertEquals("Stopp 4 erreicht. Bitte umdrehen, dann gleich rechts.",
            VoiceText.of(Phrase.StopReached(null, 4, null, null, turnRound = true, then = Phrase.Junction(0.0, Turn.RIGHT))))
        assertEquals("Gasthof Hochmuth erreicht. Weiter nach Algund, 4 Kilometer.",
            VoiceText.of(Phrase.StopReached("Gasthof Hochmuth", 2, "Algund", 4_020.0)))
        assertEquals("Kein Ziel mehr vor dir. Bitte aufs Handy schauen.", VoiceText.of(Phrase.NoDestination))
        assertEquals("Ziel erreicht.", VoiceText.of(Phrase.Arrived))
    }

    /**
     * Chriss 2026-11-29 20:20 / 21:58: „Gleich leicht links, danach gleich leicht links“ is said as one – exactly two equal
     * turns close together; two different ones, a way named after one of them, a roundabout: today's sentence.
     */
    @Test fun twoEqualTurnsAreSaidAsOne() {
        val twice = Phrase.Junction(20.0, Turn.SLIGHT_LEFT, then = Turn.SLIGHT_LEFT)
        assertEquals("Now bear left twice.", VoiceText.of(twice))
        assertEquals("In 50 meters, turn right twice.", VoiceText.of(Phrase.Junction(60.0, Turn.RIGHT, then = Turn.RIGHT)))
        de {
            assertEquals("Gleich zweimal leicht links.", VoiceText.of(twice))
            assertEquals("In 50 Metern zweimal rechts.", VoiceText.of(Phrase.Junction(60.0, Turn.RIGHT, then = Turn.RIGHT)))
            assertEquals("Gleich zweimal links halten.", VoiceText.of(Phrase.Junction(20.0, Turn.KEEP_LEFT, then = Turn.KEEP_LEFT)))
            assertEquals("Gleich leicht links, danach gleich links.",
                VoiceText.of(Phrase.Junction(20.0, Turn.SLIGHT_LEFT, then = Turn.LEFT)))
            assertEquals("Gleich links auf den Feldweg, danach gleich links.",
                VoiceText.of(Phrase.Junction(20.0, Turn.LEFT, onto = WayKind.TRACK, then = Turn.LEFT)))
            assertEquals("Gleich zweimal links.",
                VoiceText.of(Phrase.Junction(20.0, Turn.LEFT, then = Turn.LEFT, thenOnto = WayKind.WAY)))
            assertEquals("Gleich im Kreisverkehr die zweite Ausfahrt, danach gleich im Kreisverkehr die zweite Ausfahrt.",
                VoiceText.of(Phrase.Junction(20.0, Turn.ROUNDABOUT, exit = 2, then = Turn.ROUNDABOUT, thenExit = 2)))
        }
    }

    /** Off the route (owner 2026-11-21): the side of the route and the metres; plain when either is unknown. */
    @Test fun offTheRouteWithSideAndMetres() {
        assertEquals("Off the route. The route is on your right, 40 meters.", VoiceText.of(Phrase.OffRoute(RouteSide.RIGHT, 38.0)))
        assertEquals("Off the route. The route is on your left, 130 meters.", VoiceText.of(Phrase.OffRoute(RouteSide.LEFT, 131.0)))
        assertEquals("Off the route. The route is ahead of you, 10 meters.", VoiceText.of(Phrase.OffRoute(RouteSide.AHEAD, 3.0)))
        assertEquals("Off the route. The route is behind you, 2.5 kilometers.", VoiceText.of(Phrase.OffRoute(RouteSide.BEHIND, 2_540.0)))
        assertEquals("Off the route. Please look at your phone.", VoiceText.of(Phrase.OffRoute()))
        assertEquals("Off the route. Please look at your phone.", VoiceText.of(Phrase.OffRoute(RouteSide.LEFT, null)))
        de {
            assertEquals("Abseits der Route. Die Route liegt rechts, 40 Meter.", VoiceText.of(Phrase.OffRoute(RouteSide.RIGHT, 38.0)))
            assertEquals("Abseits der Route. Die Route liegt links, 130 Meter.", VoiceText.of(Phrase.OffRoute(RouteSide.LEFT, 131.0)))
            assertEquals("Abseits der Route. Die Route liegt vor dir, 10 Meter.", VoiceText.of(Phrase.OffRoute(RouteSide.AHEAD, 3.0)))
            assertEquals("Abseits der Route. Die Route liegt hinter dir, 2,5 Kilometer.", VoiceText.of(Phrase.OffRoute(RouteSide.BEHIND, 2_540.0)))
            assertEquals("Abseits der Route. Bitte aufs Handy schauen.", VoiceText.of(Phrase.OffRoute()))
        }
    }

    /** Where the goal is (owner 2026-11-07: "Das Ziel ist rechts von dir", "Ziel in 50 m, schräg rechts"). */
    @Test fun theGoalsSide() {
        assertEquals("You have arrived. The destination is on your right.", VoiceText.of(Phrase.ArrivedSide(GoalSide.RIGHT)))
        assertEquals("You have arrived. The destination is ahead on your left.", VoiceText.of(Phrase.ArrivedSide(GoalSide.HALF_LEFT)))
        assertEquals("Destination in 50 meters, ahead to the right.", VoiceText.of(Phrase.GoalAhead(60.0, GoalSide.HALF_RIGHT)))
        assertEquals("Destination in 100 meters.", VoiceText.of(Phrase.GoalAhead(110.0, null)))
        de {
            assertEquals("Ziel erreicht. Das Ziel ist rechts von dir.", VoiceText.of(Phrase.ArrivedSide(GoalSide.RIGHT)))
            assertEquals("Ziel erreicht. Das Ziel ist links von dir.", VoiceText.of(Phrase.ArrivedSide(GoalSide.LEFT)))
            assertEquals("Ziel erreicht. Das Ziel ist schräg rechts vor dir.", VoiceText.of(Phrase.ArrivedSide(GoalSide.HALF_RIGHT)))
            assertEquals("Ziel erreicht. Das Ziel ist hinter dir.", VoiceText.of(Phrase.ArrivedSide(GoalSide.BEHIND)))
            assertEquals("Ziel in 50 Metern, schräg rechts.", VoiceText.of(Phrase.GoalAhead(60.0, GoalSide.HALF_RIGHT)))
            assertEquals("Ziel in 100 Metern, links.", VoiceText.of(Phrase.GoalAhead(100.0, GoalSide.LEFT)))
        }
    }

    @Test fun roundedDistancesOneCanPicture() {
        assertEquals(listOf(50, 50, 100, 150, 200, 300, 500, 800),
            listOf(30.0, 70.0, 110.0, 160.0, 240.0, 330.0, 600.0, 820.0).map { VoiceText.roundAhead(it) })
    }

    /** Long straight stretches (Chriss 2026-12-07): from 2 km whole kilometres, below to 500 m. */
    @Test fun longStraightStretches() {
        assertEquals("Off we go. 12 kilometers to Lana, about 50 minutes. Go straight on for 9 kilometers.",
            VoiceText.of(Phrase.Start(12_200.0, 2_950.0, "Lana", straightM = 9_300.0)))
        assertEquals("New route. Go straight on for 3 kilometers.", VoiceText.of(Phrase.NewRoute(null, straightM = 2_900.0)))
        assertEquals("Back on the route. Go straight on for 2 kilometers.", VoiceText.of(Phrase.BackOnRoute(2_200.0)))
        de {
            assertEquals("Los geht's. 12 Kilometer bis Lana, etwa 50 Minuten. Zuerst 9 Kilometer geradeaus.",
                VoiceText.of(Phrase.Start(12_200.0, 2_950.0, "Lana", straightM = 9_300.0)))
            assertEquals("Weiter geht's. 5 Kilometer. Zuerst 2 Kilometer geradeaus.",
                VoiceText.of(Phrase.Start(5_000.0, null, null, carryOn = true, straightM = 2_100.0)))
            assertEquals("Neue Route. Zuerst 3 Kilometer geradeaus.", VoiceText.of(Phrase.NewRoute(null, straightM = 2_900.0)))
            assertEquals("Wieder auf der Route. Zuerst 2 Kilometer geradeaus.", VoiceText.of(Phrase.BackOnRoute(2_200.0)))
            assertEquals("Wieder auf der Route.", VoiceText.of(Phrase.BackOnRoute()))
            assertEquals("Neue Route. Zuerst ein Kilometer geradeaus.", VoiceText.of(Phrase.NewRoute(null, straightM = 1_100.0)))
            assertEquals("Neue Route. Zuerst 1,5 Kilometer geradeaus.", VoiceText.of(Phrase.NewRoute(null, straightM = 1_600.0)))
        }
    }
}
