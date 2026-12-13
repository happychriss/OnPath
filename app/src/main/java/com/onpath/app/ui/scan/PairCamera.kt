package com.onpath.app.ui.scan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.onpath.app.debug.Problems
import com.onpath.app.routing.PlanLinks
import com.onpath.app.ui.AppViewModel

/**
 * [PairScan] in the activity: Android's permission dialog, the scanner ([PairScanActivity]) and the phone's camera app.
 * Created with the activity (a field), so an answer arrives also after Android rebuilt it meanwhile.
 */
class PairCamera(private val activity: ComponentActivity, private val vm: () -> AppViewModel) : PairScan.Ports {
    private val scan = PairScan(this)
    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { scan.answered(it) }
    private val scanner = activity.registerForActivityResult(PairScanActivity.Contract) { scan.ended(it) }

    fun open() = scan.tapped()

    override fun hasCamera() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    override fun cameraAllowed() =
        ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    override fun askPermission() = permission.launch(Manifest.permission.CAMERA)
    override fun openScanner() {
        Problems.trace("sync", "Pairing scanner opened")
        scanner.launch(Unit)
    }

    /** The camera app reads the code too; its link comes back through the plan-link filter (PlanLinks, `#pair=`). */
    override fun openCameraApp() = vm().openPairCamera { activity.startActivity(Intent(it)) }
    override fun receive(found: PlanLinks.Found) = vm().links.receive(found, "scanned")
}
