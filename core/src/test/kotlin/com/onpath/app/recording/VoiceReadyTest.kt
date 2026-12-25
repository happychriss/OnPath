package com.onpath.app.recording

import com.onpath.app.data.JunctionGuide
import com.onpath.app.recording.VoiceReady.No
import com.onpath.app.setup.Felt
import com.onpath.app.setup.VoiceStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner's Pixel 8, 2026-11-29: freshly installed, the voice READY, the test sentence never confirmed (nothing asks for it
 * since 2026-11-27) – no turn was ever spoken, every one vibrated. Chriss the same day: the voice speaks when it is ready;
 * any trouble with it or the media volume at 0 → vibration.
 */
class VoiceReadyTest {
    private fun why(guide: JunctionGuide = JunctionGuide.VOICE, heard: Felt = Felt.UNKNOWN, status: VoiceStatus = VoiceStatus.READY,
                    canSpeak: Boolean? = true, failed: Boolean = false, muted: Boolean = false) =
        VoiceReady.why(guide, heard, status, canSpeak, failed, muted)

    @Test fun aFreshPhoneWithAReadyVoiceSpeaksWithoutATestSentence() {
        assertNull(why())
        assertNull("the first announcement, the speech output not started yet", why(canSpeak = null))
        assertNull("not checked yet: it is started and found out", why(canSpeak = null, status = VoiceStatus.UNKNOWN))
        assertNull(why(heard = Felt.YES))
    }

    @Test fun aVoiceThatIsNotThereVibrates() {
        for (s in listOf(VoiceStatus.MISSING, VoiceStatus.NO_LANGUAGE, VoiceStatus.NO_ENGINE))
            assertEquals("$s", No.NO_VOICE, why(status = s, canSpeak = null))
        assertEquals(No.NO_VOICE, why(canSpeak = false))
        assertNull("loaded since the last check", why(status = VoiceStatus.MISSING, canSpeak = true))
        assertNull("a voice that needs the internet speaks until it fails", why(status = VoiceStatus.ONLINE, canSpeak = null))
    }

    @Test fun aSentenceThatCouldNotBePlayedVibrates() = assertEquals(No.FAILED, why(failed = true))

    @Test fun mediaVolumeZeroVibrates() = assertEquals(No.MUTED, why(muted = true))

    /** „Nicht gehört“ was answered in Settings → Phone setup: a voice the user does not hear is trouble with the voice. */
    @Test fun theAnswerNotHeardVibrates() = assertEquals(No.NOT_HEARD, why(heard = Felt.NO))

    @Test fun theSettingWins() {
        for (g in listOf(JunctionGuide.OFF, JunctionGuide.VIBRATION)) assertEquals(No.SETTING, why(guide = g, failed = true, muted = true))
    }

    /** The service asks this one rule; each outage is in the problem log ([VoiceOutage]), a failed sentence's turn is vibrated. */
    @Test fun theServiceUsesTheRule() {
        val svc = File("../app/src/main/java/com/onpath/app/recording/RecordingService.kt").readText()
        assertFalse("no confirmation of the test sentence is needed", svc.contains("voiceHeard == Felt.YES"))
        assertTrue(svc.contains("voiceOutage.speaks("))
        assertTrue("without the voice the turn is vibrated", svc.contains("guide == JunctionGuide.VIBRATION || (guide == JunctionGuide.VOICE && !voiceOn())"))
    }
}
