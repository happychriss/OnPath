package com.onpath.app.setup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first start with the app language's offline voice missing (Chriss 2026-12-12): the voice page comes right after the
 * location and leads to the end – load, the sample sentence by itself once, „Hast du den Satz gehört?“.
 */
class FirstStartVoiceTest {
    private val located = PhoneState(sdk = 35, manufacturer = "Google", location = LocationGrant.PRECISE)
    private val missing = located.copy(voice = VoiceStatus.MISSING)
    private val loaded = located.copy(voice = VoiceStatus.READY)

    private fun voicePage() = SetupGuide.of(Purpose.FIRST_SETUP, PhoneState(sdk = 35, manufacturer = "Google"), voiceOn = true)!!
        .refresh(missing, voiceOn = true).also { assertEquals("right after the location", CheckId.VOICE, it.current) }

    /** The page went away as soon as the voice was there, unheard. */
    @Test fun theLoadedVoiceIsNotTheEndTheAnswerIs() {
        val back = voicePage().refresh(loaded, voiceOn = true)
        assertEquals("the voice is there: the page stays for the sentence", CheckId.VOICE, back.current)
        assertEquals("the number stays", 2, back.shownCount); assertEquals(2, back.shownNumber)
        val heard = loaded.copy(voiceHeard = Felt.YES)
        val yes = back.vibrationPlayed().vibrationAnswer(Felt.YES).refresh(heard, voiceOn = true)
        assertTrue(yes.finished)
        assertEquals(SetupGuide.End.ALL_SET, yes.end(heard))
        assertFalse("no voice question before a tour", CheckId.VOICE in PhoneCheck.steps(Purpose.BEFORE_TOUR, heard, voiceOn = true))
    }

    @Test fun notHeardStaysWithTheHintsLaterGoesOn() {
        val quiet = loaded.copy(voiceHeard = Felt.NO)
        val no = voicePage().refresh(loaded, voiceOn = true).vibrationPlayed().vibrationAnswer(Felt.NO).refresh(quiet, voiceOn = true)
        assertEquals(CheckId.VOICE, no.current)
        assertTrue(no.putOff().refresh(quiet, voiceOn = true).finished)
        assertEquals("not loaded: Later goes on as before", SetupGuide.End.SOME_LATER, voicePage().putOff().end(missing))
    }

    /** „Nein“, louder, tested again: asked again – before, the page had no way left to say „Ja“ (emulator, 2026-12-12). */
    @Test fun testedAgainAfterNoAsksAgain() {
        val again = voicePage().refresh(loaded, voiceOn = true).vibrationPlayed().vibrationAnswer(Felt.NO).vibrationPlayed()
        assertEquals(Felt.UNKNOWN, again.vibrationAnswer); assertTrue(again.vibrationPlayed)
    }

    /** An answer from an earlier time (a backup) is not an answer for the voice just loaded. */
    @Test fun anOldYesDoesNotSkipTheSentence() =
        assertEquals(CheckId.VOICE, voicePage().refresh(loaded.copy(voiceHeard = Felt.YES), voiceOn = true).current)

    @Test fun theSampleIsSaidOnceAndOnlyWithTheVoiceThere() {
        val g = voicePage()
        assertFalse("nothing to speak with", g.sampleDue(missing))
        assertFalse("only an online voice", g.sampleDue(located.copy(voice = VoiceStatus.ONLINE)))
        val back = g.refresh(loaded, voiceOn = true)
        assertTrue(back.sampleDue(loaded))
        assertFalse("once", back.sampleSaid().sampleDue(loaded))
        assertFalse("the test was tapped already", back.vibrationPlayed().sampleDue(loaded))
        assertFalse("Settings: the user taps Test", SetupGuide.single(CheckId.VOICE).sampleDue(loaded))
    }

    @Test fun aVoiceThatIsThereShowsNoPage() {
        assertNull(SetupGuide.of(Purpose.FIRST_SETUP, loaded, voiceOn = true))
        assertTrue(SetupGuide.of(Purpose.FIRST_SETUP, PhoneState(sdk = 35, manufacturer = "Google"), voiceOn = true)!!
            .refresh(loaded, voiceOn = true).finished)
    }

    /** A slow phone: the quiet voice check answers when the location is already done. */
    @Test fun aVoiceCheckLaterThanTheLocationStillBringsThePage() {
        val end = SetupGuide.of(Purpose.FIRST_SETUP, PhoneState(sdk = 35, manufacturer = "Google"), voiceOn = true)!!.refresh(located, voiceOn = true)
        assertTrue(end.finished)
        assertEquals(CheckId.VOICE, end.refresh(missing, voiceOn = true).current)
    }
}
