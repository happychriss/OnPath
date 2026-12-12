package com.onpath.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The eye hides a round-trip suggestion's loop like the planner (owner 2026-11-20/21): holding it shows the way under
 * the suggested loop. The planner's list is `SUGGEST_LAYERS` in web/app/src/suggest.ts (loop, its casing, the start
 * dot); the app draws the loop and its casing only (no start dot), and both are in [MapController.ROUTE_OVERLAY_LAYERS].
 */
class EyeHidesSuggestionTest {
    private val drawnByApp = listOf("${MapController.SRC_SUGGEST}-casing", MapController.SRC_SUGGEST)

    @Test fun theEyeHidesTheSuggestedLoopAndItsCasing() {
        for (id in drawnByApp) assertTrue("$id hidden by the eye", id in MapController.ROUTE_OVERLAY_LAYERS)
    }

    @Test fun sameLayersAsThePlannersEye() {
        val ts = listOf(File("../web/app/src/suggest.ts"), File("web/app/src/suggest.ts")).first { it.exists() }.readText()
        val list = Regex("""SUGGEST_LAYERS\s*=\s*\[([^\]]*)\]""").find(ts)!!.groupValues[1]
        val web = Regex("""'([^']+)'""").findAll(list).map { it.groupValues[1] }.toSet()
        // the planner's start dot has no app layer; every other planner layer must be one the app's eye hides
        assertEquals(setOf("suggest-loop-casing", "suggest-loop", "suggest-start"), web)
        assertEquals(web - "suggest-start", drawnByApp.toSet())
    }
}
