package com.onpath.app.e2e

import android.os.Build
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onpath.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The real main window opts out of the system scroll capture (Compose's capture crashes while a menu closes). */
@RunWith(AndroidJUnit4::class)
class ScrollCaptureOffTest {
    @Test fun mainWindowExcludesScrollCapture() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        ActivityScenario.launch(MainActivity::class.java).use { sc ->
            sc.onActivity { a ->
                assertEquals(View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS,
                    a.window.decorView.scrollCaptureHint and View.SCROLL_CAPTURE_HINT_EXCLUDE_DESCENDANTS)
            }
        }
    }
}
