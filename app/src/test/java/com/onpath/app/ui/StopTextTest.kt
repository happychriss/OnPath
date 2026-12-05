package com.onpath.app.ui

import com.onpath.app.navigation.NavPrompt
import com.onpath.app.navigation.NavText
import com.onpath.app.navigation.Rerouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.onpath.app.domain.tour.StopAhead

/**
 * Owner 2026-11-03: the map's numbered circle instead of the word "Stopp" in buttons and the turn card; a re-route that
 * would leave out a stop asks "Über ③" (primary) / "③ auslassen" – never "Yes" alone.
 */
class StopTextTest {
    @Test fun tokensBecomeCirclesAndTalkBackHearsTheWord() {
        val parts = StopTokens.parts("Über {3} und {g5} ab {s1}")
        assertEquals(listOf("Über ", StopTokens.Token(StopTokens.Kind.STOP, 3), " und ",
            StopTokens.Token(StopTokens.Kind.GOAL, 5), " ab ", StopTokens.Token(StopTokens.Kind.START, 1)), parts)
        assertEquals("Via stop 3", StopTokens.plain("Via {3}"))
        assertEquals("plain text stays plain", listOf("Neue Route"), StopTokens.parts("Neue Route"))
        assertFalse(StopTokens.has("Neue Route {x}"))
        assertTrue(StopTokens.has(StopTokens.stop(12)))
    }

}
