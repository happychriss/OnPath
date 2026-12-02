package com.onpath.app.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chriss 2026-11-29 (12:39, „so machen wir es“ 19:18): notifications are asked once, before „Los geht's“; „Später“ says one
 * sentence, once; after that nothing about it – no card on a tour. Settings → Phone setup keeps it.
 */
class NotificationsOnceTest {
    private val off = PhoneState(sdk = 35, manufacturer = "Google", location = LocationGrant.PRECISE, notificationsOn = false)

    @Test fun askedBeforeTheFirstTour() = assertEquals(listOf(CheckId.NOTIFICATIONS), PhoneCheck.steps(Purpose.BEFORE_TOUR, off))

    @Test fun answeredOnceItNeverComesBeforeATourAgain() {
        val quiet = PhoneCheck.quietBeforeTour(emptySet(), setOf(CheckId.NOTIFICATIONS)) // no snooze: a lasting answer
        assertEquals(emptyList<CheckId>(), PhoneCheck.steps(Purpose.BEFORE_TOUR, off, snoozed = quiet))
        assertTrue(CheckId.NOTIFICATIONS in PhoneCheck.steps(Purpose.SETTINGS, off, snoozed = quiet))
        assertFalse("a required step stays", CheckId.LOCATION in PhoneCheck.quietBeforeTour(emptySet(), setOf(CheckId.LOCATION)))
    }

    @Test fun laterSaysTheSentenceOnceAndThenGoesOn() {
        val g = SetupGuide.of(Purpose.BEFORE_TOUR, off)!!
        assertNull(g.note)
        val said = g.putOff()
        assertEquals(CheckId.NOTIFICATIONS, said.note)
        assertEquals("still on its page", CheckId.NOTIFICATIONS, said.current)
        assertEquals("a new reading of the phone keeps it", CheckId.NOTIFICATIONS, said.refresh(off).note)
        val on = said.putOff()
        assertTrue(on.finished); assertNull(on.note)
    }

    @Test fun switchedOnWhileTheSentenceShowsGoesOnByItself() =
        assertTrue(SetupGuide.of(Purpose.BEFORE_TOUR, off)!!.putOff().refresh(off.copy(notificationsOn = true)).finished)

    @Test fun otherStepsAndSettingsSayNoSentence() {
        assertTrue(SetupGuide.single(CheckId.NOTIFICATIONS).putOff().finished)
        assertTrue(SetupGuide(Purpose.BEFORE_TOUR, listOf(CheckId.BATTERY)).putOff().finished)
    }

    /** Chriss 2026-11-29: missing voice data belongs to the phone setup – never before „Los geht's“. */
    @Test fun voiceDataIsNeverAskedBeforeATour() {
        for (v in VoiceStatus.entries) {
            val s = off.copy(notificationsOn = true, voice = v)
            assertFalse("$v", CheckId.VOICE in PhoneCheck.steps(Purpose.BEFORE_TOUR, s, voiceOn = true))
            assertFalse("$v", CheckId.VOICE in PhoneCheck.steps(Purpose.LOCATE, s, voiceOn = true))
        }
        assertTrue(CheckId.VOICE in PhoneCheck.steps(Purpose.FIRST_SETUP, off.copy(voice = VoiceStatus.MISSING), voiceOn = true))
    }
}
