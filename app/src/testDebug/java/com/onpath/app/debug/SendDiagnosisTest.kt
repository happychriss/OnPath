package com.onpath.app.debug

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.onpath.app.ui.OnPathLinks
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** „OnPath Test“: a shared screenshot goes with the diagnostics into one mail. PlayVariantTest is the other side. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // as the other Robolectric tests in this JVM (Paparazzi)
class SendDiagnosisTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun aSharedScreenshotGoesWithTheDiagnosticsIntoOneMail() {
        val app: Application = RuntimeEnvironment.getApplication()
        assertEquals("Android offers it for a screenshot", listOf(SendDiagnosisActivity::class.java.name), DiagnosisEntries.shareTargets(app, "image/png"))
        assertTrue("and at the app's icon", DiagnosisEntries.shortcuts(app))

        val zip = tmp.newFile("onpath-diagnostics-1.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("events.log")); it.write("log".toByteArray()); it.closeEntry() }
        SendDiagnosis.addPicture(zip, "image/png", "picture".byteInputStream())
        ZipFile(zip).use { z ->
            assertEquals(mapOf("events.log" to "log", "screen.png" to "picture"),
                z.entries().asSequence().associate { it.name to z.getInputStream(it).reader().readText() })
        }
        assertEquals("nothing left beside it", listOf(zip), tmp.root.listFiles()!!.toList())

        val uri = Uri.parse("content://com.onpath.app.test.files/export/${zip.name}")
        val mail = SendDiagnosis.mail(uri, " the map stays grey ", "build line")
        assertArrayEquals(arrayOf(OnPathLinks.MAIL), mail.getStringArrayExtra(Intent.EXTRA_EMAIL))
        assertEquals("the map stays grey\n\nbuild line", mail.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(uri, mail.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("only mail apps", "mailto:", mail.selector!!.dataString)
        assertNull("with a type Android finds no mail app", mail.type)
        assertTrue("the mail app may read it", mail.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }
}
