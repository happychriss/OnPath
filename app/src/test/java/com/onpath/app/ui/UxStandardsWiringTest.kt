package com.onpath.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** UX standards (captain 2026-12-11): a save problem is the red HINWEIS box, not a dialog. */
class UxStandardsWiringTest {
    private fun src(p: String) = File("src/main/java/com/onpath/app/ui/$p").readText()

    @Test fun aSaveProblemGoesToTheRedBox() {
        val s = src("RouteDialogs.kt")
        assertTrue(s.contains("vm.notices.errorCard = msg; vm.save.problem = null"))
        assertFalse("no dialog of its own", s.contains("onDismissRequest = { vm.save.problem = null }"))
    }
}
