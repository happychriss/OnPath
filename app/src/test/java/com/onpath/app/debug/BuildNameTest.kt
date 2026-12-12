package com.onpath.app.debug

import com.onpath.app.ui.TestPill
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** „OnPath Test“ and the Play app side by side (Chriss 2026-12-12): the pill, and the report's first line. */
class BuildNameTest {
    @Test fun theLineNamesTheApp() {
        assertEquals("OnPath Test · com.onpath.app.test · 0.18.20 (1820) · git 9122904cd · maps: test", BuildName.line("com.onpath.app.test", "0.18.20", 1820, "9122904cd", "test"))
        assertEquals("OnPath · com.onpath.app · 1.0.0 (10000) · git local · maps: production", BuildName.line("com.onpath.app", "1.0.0", 10000, "local", "production"))
    }

    @Test fun thePillOnlyInOnPathTest() {
        assertTrue(BuildName.isTest("com.onpath.app.test"))
        assertFalse("the Play app and the release", BuildName.isTest("com.onpath.app"))
        assertTrue(TestPill.shows(test = true, hidden = false))
        assertFalse("website pictures", TestPill.shows(test = true, hidden = true))
        assertFalse(TestPill.shows(test = false, hidden = false))
    }

    /** The line stands first in diagnostics.json: JSONObject keeps the order the keys were put in. */
    @Test fun theLineIsTheReportsFirst() {
        val src = File("src/main/java/com/onpath/app/debug/Diagnostics.kt").readText()
        assertTrue(Regex("""val report = JSONObject\(\)\s*(//[^\n]*\n\s*)?\.put\("build", BuildName\.line\(\)\)""").containsMatchIn(src))
    }

    /** The tool that takes the website's pictures hides the pill by the same name. */
    @Test fun theWebsiteToolHidesIt() = assertTrue(File("../tools/dev/website_shot.sh").readText().contains("files/${TestPill.HIDE}"))
}
