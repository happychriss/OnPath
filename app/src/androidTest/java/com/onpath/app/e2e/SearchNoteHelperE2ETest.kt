package com.onpath.app.e2e

import androidx.test.platform.app.InstrumentationRegistry
import com.onpath.app.e2e.suite.SearchPlacesSteps
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Helper only, never to main: the full suite's search step alone, on a fresh search (the suite's values are not on GitHub). */
class SearchNoteHelperE2ETest : E2EBase() {
    @Test fun searchStepWithTheNote() {
        val sp = InstrumentationRegistry.getInstrumentation().targetContext.getSharedPreferences("onpath-search", 0)
        launch(beforeLaunch = { sp.edit().clear().commit() })
        assertFalse("the note is still to come", sp.getBoolean("online_note_read", false))
        SearchPlacesSteps(hands).townsAndRestaurantOnTop()
        assertTrue("the note was read", sp.getBoolean("online_note_read", false))
    }
}
