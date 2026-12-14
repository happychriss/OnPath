package com.onpath.app.ui.suggest

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * The round-trip card's small button top right says what happens (tester feedback, owner 2026-12-13 punkt 7: „Use this“
 * did not read as a button): DE „Im Plan öffnen“, EN „Open in Plan“ – the planner shows the same key (suggest.ts).
 */
class TakeWordTest {
    private fun word(dir: String): String {
        val xml = File("../strings/src/commonMain/composeResources/$dir/strings_suggest.xml").readText()
        return Regex("""<string name="suggest_ui_take">([^<]*)</string>""").find(xml)!!.groupValues[1]
    }

    @Test fun saysItOpensInPlan() {
        assertEquals("Open in Plan", word("values"))
        assertEquals("Im Plan öffnen", word("values-de"))
    }
}
