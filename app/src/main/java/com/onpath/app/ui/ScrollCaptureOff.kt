package com.onpath.app.ui

import android.os.Build
import android.view.View

/** Switches the system's scroll capture ("long screenshot") off for a window; see the test for why. */
object ScrollCaptureOff {
    fun apply(root: View) {
        // View.setScrollCaptureHint: API 31. Excluding the root skips every view below it, Compose's callback included.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) root.scrollCaptureHint = View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS
    }
}
