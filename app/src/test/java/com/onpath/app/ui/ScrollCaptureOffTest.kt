package com.onpath.app.ui

import android.app.Application
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * The app window opts out of the system scroll capture ("long screenshot"): Compose's capture throws
 * `LayoutNode should be attached to an owner` when a menu closes while it draws.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as the other Robolectric tests in this JVM (Paparazzi)
class ScrollCaptureOffTest {
    @Test fun windowRootExcludesItselfAndItsViewsFromScrollCapture() {
        val root = View(RuntimeEnvironment.getApplication())
        ScrollCaptureOff.apply(root)
        assertEquals(View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS, root.scrollCaptureHint and View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS)
    }
}
