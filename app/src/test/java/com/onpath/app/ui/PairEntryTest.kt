package com.onpath.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** „Kamera öffnen“ in the pairing window: the camera app, and what happens without one. */
class PairEntryTest {
    @Test fun cameraIntentFirst() {
        val started = mutableListOf<String>()
        var fellBack = false
        assertTrue(PairEntry.openCamera(start = { started += it }, fallback = { fellBack = true }))
        assertEquals(listOf(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), started)
        assertFalse(fellBack)
    }

    @Test fun noCameraAppFallsBack() {
        var fellBack: Exception? = null
        val opened = PairEntry.openCamera(start = { throw android.content.ActivityNotFoundException("no camera") },
            fallback = { fellBack = it })
        assertFalse(opened)
        assertTrue(fellBack is android.content.ActivityNotFoundException)
    }

}
