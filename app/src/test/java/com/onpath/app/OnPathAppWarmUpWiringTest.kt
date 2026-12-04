package com.onpath.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The text tables load at app start off the main thread (StartupWarmUpTest; S10 2026-12-04, 1.7 s SettingsPage.<clinit>). */
class OnPathAppWarmUpWiringTest {
    private val onCreate = File("src/main/java/com/onpath/app/OnPathApp.kt").readText()
        .substringAfter("override fun onCreate()").substringBefore("\n    }\n")

    @Test fun theWarmUpStartsInOnCreateAfterTheProblemLog() {
        val warm = onCreate.indexOf("StartupWarmUp.start()")
        assertTrue("started in onCreate", warm > 0)
        assertTrue("after Problems.init: a failure has somewhere to go", warm > onCreate.indexOf("Problems.init(filesDir)"))
        assertTrue("only start() – never warm() on the main thread", !onCreate.contains("StartupWarmUp.warm()"))
    }
}
