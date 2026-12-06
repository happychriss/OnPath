package com.onpath.app.ui

import com.onpath.strings.XmlStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.io.File

/**
 * The pairing window's step 2 names the planner's header button (owner 2026-12-06 13:12, „Knopfname berichtigt“): the app's
 * sync_planner_to_phone must say exactly what the planner's button says (web/strings web_to_phone) in every language –
 * the planner's texts are not compiled into the app, so this test keeps the two equal.
 */
class PairWindowTextTest {
    private val app = File("../strings/src/commonMain/composeResources")
    private val web = File("../web/strings")

    @Test fun stepTwoNamesThePlannersButton() {
        val folders = web.listFiles { f -> f.isDirectory && f.name.startsWith("values") }!!.map { it.name }.sorted()
        assertEquals("English and German at least", true, folders.containsAll(listOf("values", "values-de")))
        for (folder in folders) {
            val planner = XmlStrings.read(File(web, folder)).strings["web_to_phone"]
            val phone = XmlStrings.read(File(app, folder)).strings["sync_planner_to_phone"]
            assertNotNull("$folder: the planner's web_to_phone", planner)
            assertEquals("$folder: the app's step 2 names the planner's button", planner, phone)
        }
    }
}
