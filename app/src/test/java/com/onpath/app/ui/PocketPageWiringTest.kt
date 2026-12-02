package com.onpath.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Chriss 2026-11-29 (C): which pages over Navigate let the proximity lock go – the one place that decides it. */
class PocketPageWiringTest {
    @Test fun everyPageOverNavigateCounts() {
        val screen = File("src/main/java/com/onpath/app/ui/MapScreen.kt").readText()
        assertTrue(screen.contains("page = vm.settingsSlice.showSettings || vm.routes.open || vm.setup.setupOpen)"))
        assertTrue(File("src/main/java/com/onpath/app/ui/PocketScreen.kt").readText().contains("PocketLogic.guards(on, resumed, inPocket, page)"))
    }
}
