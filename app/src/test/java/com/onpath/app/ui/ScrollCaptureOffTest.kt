package com.onpath.app.ui

import android.app.Application
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Monkey run 2026-12-05: a system long screenshot ("Capture more") crashed Compose's scroll capture
 * (`LayoutNode should be attached to an owner`) while a menu closed. The app window opts out of scroll capture.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScrollCaptureOffTest {
    @Test fun windowRootExcludesItselfAndItsViewsFromScrollCapture() {
        val root = View(RuntimeEnvironment.getApplication())
        ScrollCaptureOff.apply(root)
        assertEquals(View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS, root.scrollCaptureHint and View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS)
    }
}
