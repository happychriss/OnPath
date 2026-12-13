package com.onpath.app.ui.scan

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.onpath.app.routing.Activity
import com.onpath.app.routing.GeoPoint
import com.onpath.app.routing.PlanLinks
import com.onpath.app.routing.SharedPlan
import com.onpath.app.sync.PairCode
import com.onpath.app.sync.SyncKeys
import com.onpath.app.ui.NoticePlace
import com.onpath.app.ui.PairEntry
import com.onpath.app.ui.sync.PlanLinkFlow
import com.onpath.app.ui.sync.PlanLinkHost
import com.onpath.strings.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OnPath's own QR scanner behind „Kamera öffnen“ (C16): a code read by it takes exactly the deep link's way, anything else is
 * refused with a text, and without the camera permission the phone's camera app opens as before.
 */
class PairScanTest {

    private class LinkHost : PlanLinkHost {
        val log = ArrayList<String>()
        override fun backToMap() { log += "back to the map" }
        override fun sayError(text: String, place: NoticePlace) { log += "$place: $text" }
        override fun receivePairing(secret: ByteArray, via: String) { log += "ask: ${SyncKeys(secret).check}" }
        override fun openSyncSettings() { log += "browser sync page" }
        override suspend fun startModeKnown() {}
        override fun navigating() = false
        override fun planPoints() = emptyList<GeoPoint>()
        override fun savedPoints(): List<GeoPoint>? = null
        override fun open(plan: SharedPlan, via: String) { log += "plan of ${plan.points.size}" }
        override fun share(link: String, title: String?) {}
        override var storedLinkPoints: List<GeoPoint>? = null
    }

    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    @After fun end() = scope.cancel()

    private val secret = ByteArray(PairCode.SECRET_BYTES) { (it * 7 + 3).toByte() }
    private val link = PairCode.link(PlanLinks.LINK_BASE, secret)
    private val broken = link.dropLast(20)
    private val foreign = listOf("https://example.org/menu", "WIFI:S:Cafe;T:WPA;P:secret;;", "", "pair=abc",
        PlanLinks.BASE, // the planner page itself
        PairCode.link("https://evil.example/p/", secret), // a pairing code of another address: the deep link never reaches OnPath
        PairCode.link("https://plan-test.onpath.earth/p/", secret)) // the test planner's code in the real app

    /** What the deep link (MainActivity.handleIntent: PlanLinks.fromIntent → PlanLinkFlow.receive) does with [uri]. */
    private fun opened(uri: String): List<String> {
        val h = LinkHost()
        PlanLinkFlow(h, scope).receive(PlanLinks.fromIntent(PlanLinks.Via.OPENED, uri, null, null, false)!!, "opened")
        return h.log
    }

    /** What the scanner does with [text]. */
    private fun scanned(text: String): List<String> {
        val h = LinkHost(); val p = Phone(h)
        p.scan.ended(PairScan.End.Read(text))
        return h.log
    }

    private inner class Phone(h: LinkHost = LinkHost(), val camera: Boolean = true, var allowed: Boolean = true) : PairScan.Ports {
        val log = ArrayList<String>()
        val links = PlanLinkFlow(h, scope)
        override fun hasCamera() = camera
        override fun cameraAllowed() = allowed
        override fun askPermission() { log += "ask permission" }
        override fun openScanner() { log += "scanner" }
        override fun openCameraApp() { PairEntry.openCamera({ log += it }, { log += "no camera app" }) }
        override fun receive(found: PlanLinks.Found) = links.receive(found, "scanned")
        val scan = PairScan(this)
    }

    /** The picture of a QR code as the camera delivers it: bright ground, rows padded to [pad] bytes more than the width. */
    private fun picture(text: String, size: Int = 480, pad: Int = 32): Triple<ByteArray, Int, Int> {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val stride = size + pad
        return Triple(ByteArray(stride * size) { i -> val x = i % stride; if (x < size && m[x, i / stride]) 20 else 230.toByte() }, stride, size)
    }

    private fun decode(text: String): String? { val (y, stride, size) = picture(text); return QrDecoder().decode(y, stride, size, size) }

    @Test fun theBrowsersCodeIsReadFromThePictureAndTakesTheDeepLinksWay() {
        val text = decode(link)
        assertEquals(link, text)
        assertEquals(listOf("ask: ${SyncKeys(secret).check}"), opened(link))
        assertEquals(opened(link), scanned(text!!))
    }

    @Test fun aPlanCodeOpensThePlanAsTheLinkDoes() {
        val plan = PlanLinks.link(SharedPlan(listOf(GeoPoint(51.17, 6.93), GeoPoint(51.20, 6.77)), Activity.HIKE, 2))
        assertEquals(opened(plan), scanned(decode(plan)!!))
        assertEquals("plan of 2", scanned(plan).last())
    }

    @Test fun aCutOffPairingCodeIsRefusedWithTheSameText() {
        assertEquals(listOf("back to the map", "browser sync page", "SETTINGS: " + Txt.s(Res.string.sync_link_broken)), scanned(broken))
        assertEquals(opened(broken), scanned(broken))
    }

    /** The scanner stays open on them and says so ([PairScan.read] null); one that slips through changes nothing. */
    @Test fun foreignCodesAreRefused() {
        for (t in foreign) {
            assertNull(t, PairScan.read(t))
            assertEquals(t, emptyList<String>(), scanned(t))
        }
        assertTrue(Txt.s(Res.string.sync_scan_foreign).isNotBlank())
    }

    @Test fun noCodeInThePictureIsNull() {
        val d = QrDecoder()
        assertNull(d.decode(ByteArray(640 * 480) { 128.toByte() }, 640, 640, 480))
        assertNull("a buffer shorter than the picture", d.decode(ByteArray(10), 640, 640, 480))
        val (y, stride, size) = picture(link)
        assertEquals("the next picture is read again", link, d.decode(y, stride, size, size))
    }

    // ---------------- the permission ----------------

    private val cameraApp = PairEntry.CAMERA_ACTION

    @Test fun allowedOpensTheScanner() {
        val p = Phone(); p.scan.tapped()
        assertEquals(listOf("scanner"), p.log)
    }

    @Test fun theFirstTapAsksAndAYesOpensTheScanner() {
        val p = Phone(allowed = false); p.scan.tapped()
        assertEquals(listOf("ask permission"), p.log)
        p.scan.answered(true)
        assertEquals(listOf("ask permission", "scanner"), p.log)
    }

    @Test fun refusedFallsBackToTheCameraAppAsBefore() {
        val p = Phone(allowed = false); p.scan.tapped(); p.scan.answered(false)
        assertEquals(listOf("ask permission", cameraApp), p.log)
    }

    /** No camera: nothing is asked; the camera app's own way says „Keine Kamera-App gefunden“. */
    @Test fun withoutACameraNothingIsAsked() {
        val p = Phone(camera = false, allowed = false); p.scan.tapped()
        assertEquals(listOf(cameraApp), p.log)
    }

    @Test fun aScannerThatCannotStartFallsBackAndClosingItDoesNothing() {
        val p = Phone(); p.scan.ended(PairScan.End.Failed)
        assertEquals(listOf(cameraApp), p.log)
        p.scan.ended(PairScan.End.Closed)
        assertEquals(listOf(cameraApp), p.log)
    }

    /** Asked at the tap only, a phone without a camera keeps OnPath in the Play store, the scanner is not open to other apps. */
    @Test fun theManifestKeepsPhonesWithoutACamera() {
        val m = java.io.File("src/main/AndroidManifest.xml").readText()
        for (f in listOf("android.hardware.camera.any", "android.hardware.camera", "android.hardware.camera.autofocus"))
            assertTrue(f, Regex("""<uses-feature android:name="${Regex.escape(f)}" android:required="false" />""").containsMatchIn(m))
        assertTrue(Regex("""android:name="\.ui\.scan\.PairScanActivity"\s+android:exported="false"""").containsMatchIn(m))
    }
}
