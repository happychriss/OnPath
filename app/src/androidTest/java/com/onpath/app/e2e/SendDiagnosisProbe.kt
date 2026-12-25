package com.onpath.app.e2e

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.onpath.app.R
import com.onpath.app.debug.SendDiagnosisActivity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

/** Helper branch only: pictures of the share entry and the page, and the export with the map behind it. */
class SendDiagnosisProbe : E2EBase() {
    @Test fun shareAScreenshot() {
        launch()
        android.util.Log.i("OnPathProbe", "gmail off: " + device.executeShellCommand("pm disable-user --user 0 com.google.android.gm"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        val png = File(dir, "shot.png")
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 90, png.outputStream())
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", png)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val label = ctx.getString(R.string.send_diagnosis)
        val entry = device.wait(Until.findObject(By.textContains(label)), 15_000)
        e2ePause(1500, "the sheet settles"); shot("1-share")
        if (entry != null) entry.click()
        else { device.pressBack(); ctx.startActivity(Intent(send).setClass(ctx, SendDiagnosisActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        val next = device.wait(Until.findObject(By.text(ctx.getString(R.string.send_diagnosis_next))), 15_000)
        e2ePause(1000, "the page settles"); shot("2-page")
        assertNotNull("page", next)
        val t0 = System.currentTimeMillis(); next.click()
        waitUntil("a zip with the picture", 30_000) {
            dir.listFiles { f -> f.name.endsWith(".zip") }!!.any { f -> try { ZipFile(f).use { it.getEntry("screen.png") != null } } catch (_: Exception) { false } }
        }
        println("PROBE zip after ${System.currentTimeMillis() - t0} ms")
        android.util.Log.i("OnPathProbe", "zip after ${System.currentTimeMillis() - t0} ms")
        e2ePause(4000, "the mail app opens"); shot("3-mail")
        assertTrue("the mail app got the zip", device.wait(Until.hasObject(By.textContains("screen.png")), 5_000))
        val zip = dir.listFiles { f -> f.name.endsWith(".zip") }!!.single()
        ZipFile(zip).use { z ->
            val names = z.entries().asSequence().map { it.name }.toList()
            android.util.Log.i("OnPathProbe", "zip ${zip.length()} bytes: $names")
            val o = JSONObject(z.getInputStream(z.getEntry("diagnostics.json")).reader().readText())
            assertTrue("live map part: ${o.get("map")}", o.getJSONObject("map").has("camera") && o.getJSONObject("map").has("renderedPerLayer"))
            assertTrue("app state: ${o.get("state")}", o.getJSONObject("state").has("mode"))
            assertNotNull(BitmapFactory.decodeStream(z.getInputStream(z.getEntry("screen.png"))))
        }
    }
}
