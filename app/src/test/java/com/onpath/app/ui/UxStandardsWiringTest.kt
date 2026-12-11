package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** UX standards (captain 2026-12-11): 48 dp to touch for sign-only buttons; a save problem is the red HINWEIS box, not a dialog. */
class UxStandardsWiringTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/ui/$p").readText()

    @Test fun closeAndClearAreBigEnoughToTouch() {
        assertTrue(src("ActivityPicker.kt").contains("IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp))"))
        assertTrue(src("search/SearchScreen.kt").contains("IconButton(onClick = actions.onClear, modifier = Modifier.size(48.dp))"))
    }

    @Test fun aSaveProblemGoesToTheRedBox() {
        val s = src("RouteDialogs.kt")
        assertTrue(s.contains("vm.notices.errorCard = msg; vm.save.problem = null"))
        assertFalse("no dialog of its own", s.contains("onDismissRequest = { vm.save.problem = null }"))
    }
}
