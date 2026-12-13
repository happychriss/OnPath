package com.onpath.app.ui.scan

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.onpath.app.data.AppLanguage
import com.onpath.app.debug.Problems
import com.onpath.app.ui.OnPathTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The pairing scanner: the camera's picture is looked through for a QR code in memory, picture by picture – none is stored
 * or sent. The first code for OnPath ([PairScan.read]) closes it with the text; any other one is named on the page.
 * An activity of its own, so the camera lives exactly as long as this page (a rotation rebuilds it).
 */
class PairScanActivity : ComponentActivity() {
    private var surface by mutableStateOf<SurfaceRequest?>(null)
    private var foreign by mutableStateOf(false)
    private lateinit var analysis: ExecutorService
    private var provider: ProcessCameraProvider? = null
    private var ended = false

    override fun onCreate(savedInstanceState: Bundle?) {
        // the app is light: dark bar icons also in dark mode, as in MainActivity
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        AppLanguage.apply(this)
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        analysis = Executors.newSingleThreadExecutor()
        setContent {
            OnPathTheme {
                PairScanScreen(foreign, onBack = ::finish) {
                    surface?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
        lifecycleScope.launch {
            try { startCamera() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed("start", e) }
        }
    }

    private suspend fun startCamera() {
        val cameras = ProcessCameraProvider.awaitInstance(this)
        provider = cameras
        val back = CameraSelector.DEFAULT_BACK_CAMERA
        val lens = if (cameras.hasCamera(back)) back else CameraSelector.DEFAULT_FRONT_CAMERA
        val preview = Preview.Builder().build().apply { setSurfaceProvider { surface = it } }
        val pictures = ImageAnalysis.Builder()
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build().apply { setAnalyzer(analysis, Pictures(::seen)) }
        val camera = cameras.bindToLifecycle(this, lens, preview, pictures)
        // in use by another app: CameraX tries again by itself; switched off or broken: the camera app instead
        camera.cameraInfo.cameraState.observe(this) { s ->
            s.error?.takeIf { it.type == CameraState.ErrorType.CRITICAL }?.let { failed("state ${it.code}", it.cause) }
        }
    }

    /** A QR code was read (analysis thread). */
    private fun seen(text: String) = runOnUiThread {
        when {
            ended -> {}
            PairScan.read(text) == null -> {
                if (!foreign) Problems.info("sync", "Pairing scanner: a code that is not OnPath's (${text.length} characters)")
                foreign = true
            }
            else -> end(Intent().putExtra(TEXT, text), RESULT_OK)
        }
    }

    private fun failed(what: String, e: Throwable?) {
        if (ended) return
        Problems.warn("sync", "Pairing scanner: the camera did not start ($what) – the phone's camera app instead", e)
        end(null, RESULT_FAILED)
    }

    private fun end(data: Intent?, code: Int) {
        ended = true
        setResult(code, data)
        finish()
    }

    override fun onDestroy() {
        provider?.unbindAll()
        analysis.shutdown()
        super.onDestroy()
    }

    /** Each picture's brightness plane through [QrDecoder]; the picture is released at once. */
    private class Pictures(private val found: (String) -> Unit) : ImageAnalysis.Analyzer {
        private val decoder = QrDecoder()
        private var bytes = ByteArray(0)
        private var said = false

        override fun analyze(image: ImageProxy) = image.use {
            try {
                val plane = it.planes[0]
                val n = plane.buffer.remaining()
                if (bytes.size != n) bytes = ByteArray(n)
                plane.buffer.get(bytes)
                decoder.decode(bytes, plane.rowStride, it.width, it.height)?.let(found)
            } catch (e: Exception) {
                // once: the pictures come many times a second
                if (!said) Problems.warn("sync", "Pairing scanner: a camera picture could not be read", e)
                said = true
            }
            Unit
        }
    }

    /** Opens the scanner; gives back how it ended. */
    object Contract : ActivityResultContract<Unit, PairScan.End>() {
        override fun createIntent(context: Context, input: Unit) = Intent(context, PairScanActivity::class.java)
        override fun parseResult(resultCode: Int, intent: Intent?): PairScan.End = when (resultCode) {
            RESULT_OK -> intent?.getStringExtra(TEXT)?.let { PairScan.End.Read(it) } ?: PairScan.End.Closed
            RESULT_FAILED -> PairScan.End.Failed
            else -> PairScan.End.Closed
        }
    }

    private companion object {
        const val TEXT = "text"
        const val RESULT_FAILED = RESULT_FIRST_USER
    }
}
