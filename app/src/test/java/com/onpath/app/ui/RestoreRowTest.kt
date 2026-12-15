package com.onpath.app.ui

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Owner's Pixel 8, 2026-11-29 13:10: „OnPath-Sicherung gefunden“ opened on the first start and the first map's window covered
 * it. Chriss the same day (18:34, 18:40): no question at the start – a quiet row in the empty My routes, „Wiederherstellen“
 * or × for good; Settings → Backup stays the way back.
 */
class RestoreRowTest {
    private fun src(p: String) = sourceFile(p).readText()

    @Test fun nothingAboutABackupOpensAtTheStart() {
        assertFalse(src("MainActivity.kt").contains("RestoreOfferDialog"))
        assertFalse(src("ui/BackupScreens.kt").contains("fun RestoreOfferDialog("))
        assertFalse("no window to wait for any more", src("ui/BackupScreens.kt").contains("fun show(offer"))
    }

    @Test fun theWordsAreTheOwners() {
        fun de() = File("../strings/src/commonMain/composeResources/values-de/strings_backup.xml").readText()
        assertTrue(de().contains("<string name=\"backup_row_line\">Zum Wiederherstellen „Ordner verwenden“ und „Zulassen“ tippen.</string>"))
        for (gone in listOf("backup_offer_text", "backup_offer_new")) assertEquals(-1, de().indexOf(gone))
    }
}
