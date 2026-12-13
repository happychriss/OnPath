package com.onpath.app.ui.scan

import com.onpath.app.debug.Problems
import com.onpath.app.routing.PlanLinks

/**
 * „Kamera öffnen“ in the pairing window (C16, Chriss 2026-12-13: one way for all phones – Samsung's camera app only offers the
 * browser for the code): OnPath's own scanner. The camera permission is asked at the tap; refused, no camera or a scanner
 * that cannot start → the phone's camera app ([Ports.openCameraApp]). Android-free, PairScanTest; the wiring: [PairCamera].
 */
class PairScan(private val ports: Ports) {
    interface Ports {
        fun hasCamera(): Boolean
        fun cameraAllowed(): Boolean
        /** Android's permission dialog; its answer comes to [answered]. */
        fun askPermission()
        /** The scanner; its end comes to [ended]. */
        fun openScanner()
        fun openCameraApp()
        /** The deep link's way on (PlanLinkFlow.receive). */
        fun receive(found: PlanLinks.Found)
    }

    /** How the scanner closed. */
    sealed interface End {
        data class Read(val text: String) : End
        data object Closed : End
        /** The camera did not start (logged there). */
        data object Failed : End
    }

    fun tapped() = when {
        !ports.hasCamera() -> ports.openCameraApp()
        ports.cameraAllowed() -> ports.openScanner()
        else -> ports.askPermission()
    }

    fun answered(allowed: Boolean) {
        if (allowed) return ports.openScanner()
        Problems.info("sync", "Camera permission not given – the phone's camera app instead of the scanner")
        ports.openCameraApp()
    }

    fun ended(end: End) {
        when (end) {
            is End.Read -> read(end.text)?.let(ports::receive)
            End.Closed -> {}
            End.Failed -> ports.openCameraApp()
        }
    }

    companion object {
        /**
         * What a scanned [text] is, by the deep link's own reader ([PlanLinks.fromIntent]) and for the same links: only this
         * app's planner address, as the manifest's link filter. Null = not a code for OnPath (the scanner says so and stays).
         */
        fun read(text: String): PlanLinks.Found? =
            if (!PlanLinks.isPlannerLink(text)) null
            else PlanLinks.fromIntent(PlanLinks.Via.OPENED, text, null, null, hasStream = false).takeIf { it != PlanLinks.Found.Broken }
    }
}
