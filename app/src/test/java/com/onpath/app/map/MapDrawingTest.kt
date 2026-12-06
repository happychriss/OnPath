package com.onpath.app.map

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The emulator tests without map drawing (owner 2026-12-06): the blank map acts only when a test asked for it, and never
 * in a build that is not a debug build – a phone of a user always draws the map.
 */
class MapDrawingTest {
    @Test fun offByDefault() {
        assertFalse("nothing in the app turns the map drawing off", MapDrawing.off)
        assertFalse(MapDrawing.blank)
    }

    @Test fun neverOutsideADebugBuild() {
        assertFalse("a release build ignores the test switch", MapDrawing.active(off = true, debugBuild = false))
        assertFalse(MapDrawing.active(off = false, debugBuild = true))
        assertTrue(MapDrawing.active(off = true, debugBuild = true))
    }

    @Test fun theBlankStyleHasOnlyTheBackground() {
        val style = JSONObject(MapDrawing.BLANK_STYLE)
        assertEquals(8, style.getInt("version"))
        assertEquals("no source: no tiles, no hillshade, no overview to draw", 0, style.getJSONObject("sources").length())
        val layers = style.getJSONArray("layers")
        assertEquals(1, layers.length())
        assertEquals("background", layers.getJSONObject(0).getString("type"))
    }
}
