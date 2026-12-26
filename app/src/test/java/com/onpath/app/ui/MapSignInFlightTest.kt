package com.onpath.app.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.cash.paparazzi.SnapshotHandler
import com.onpath.app.ui.progress.WaitMotion
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The loading sign while the map flies far (F-PLAN-33): its ring is gone, its words stay, and the ring is back after the flight. */
class MapSignInFlightTest {
    private object NoImages : SnapshotHandler {
        override fun newFrameHandler(snapshot: app.cash.paparazzi.Snapshot, frameCount: Int, fps: Int) =
            java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
                arrayOf(SnapshotHandler.FrameHandler::class.java)) { _, _, _ -> null } as SnapshotHandler.FrameHandler
        override fun close() = Unit
    }

    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, snapshotHandler = NoImages)

    private fun all(n: SemanticsNode): List<SemanticsNode> = listOf(n) + n.children.flatMap { all(it) }

    /** What the user sees of the sign: its words, and whether a ring is there. */
    private fun seen(root: RootForTest): Pair<List<String>, Boolean> {
        val nodes = all(root.semanticsOwner.unmergedRootSemanticsNode)
        return nodes.flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } } to
            nodes.any { it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null }
    }

    @Test fun theRingIsGoneInTheFlightAndTheWordsStay() {
        val label = MapBackground.Label("Umgebung", MapBackground.Look.GREEN, turning = true, opens = true)
        val shown = ArrayList<Pair<List<String>, Boolean>>()
        paparazzi.gif("flight", 0, 500, 60) {
            val root = LocalView.current as RootForTest
            LaunchedEffect(Unit) {
                try {
                    for (flies in listOf(false, true, false)) {
                        WaitMotion.mapFlies = flies
                        repeat(3) { withFrameNanos { } } // composed and laid out
                        shown += seen(root)
                    }
                } finally { WaitMotion.mapFlies = false }
            }
            OnPathTheme { MapBackgroundLabel(label, {}) }
        }
        val words = listOf("Umgebung")
        assertEquals("before, in and after the flight: words, ring", listOf(words to true, words to false, words to true), shown.toList())
    }
}
