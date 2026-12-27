package com.onpath.app.ui.common

import com.onpath.app.testkit.sourceFile
import org.junit.Assert.assertEquals
import org.junit.Test

/** ui-style.md rule 20: in the middle, with a red button, stands only what cannot be taken back, and the ride question
 * (no red main button; Chriss 2026-12-27); every other question comes from below. */
class FloatMiddleTest {
    @Test fun onlyWhatCannotBeTakenBackStandsInTheMiddle() {
        val found = sourceFile("MainActivity.kt").parentFile!!.walk().filter { it.extension == "kt" }.sortedBy { it.name }
            .flatMap { f -> val t = f.readText(); Regex("middle = true").findAll(t).map { f.name to ("FloatTone.DELETE" in t.substring(maxOf(0, it.range.first - 700), it.range.first)) } }.toList()
        assertEquals(listOf("BackupScreens.kt" to true, "OfflineMapsSection.kt" to true, "RideQuestion.kt" to false, "SyncSettings.kt" to true), found)
    }
}
