package com.onpath.app.debug

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.onpath.app.ui.OnPathLinks
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** „OnPath Test“ only: what [SendDiagnosisActivity] sends – the diagnostics export with the picture in it, as one mail. */
object SendDiagnosis {
    const val SUBJECT = "[OnPath Test] Diagnose"

    /** Adds [picture] to the export as `screen.<type>`; one attachment, whatever the mail app does with two. */
    fun addPicture(zip: File, mimeType: String?, picture: InputStream) {
        val out = File(zip.path + ".part")
        try {
            ZipFile(zip).use { old ->
                ZipOutputStream(out.outputStream().buffered()).use { z ->
                    for (e in old.entries()) {
                        z.putNextEntry(ZipEntry(e.name)); old.getInputStream(e).use { it.copyTo(z) }; z.closeEntry()
                    }
                    z.putNextEntry(ZipEntry("screen." + extension(mimeType))); picture.copyTo(z); z.closeEntry()
                }
            }
            check(out.renameTo(zip)) { "the export could not be replaced" }
        } finally {
            out.delete()
        }
    }

    private fun extension(mimeType: String?) = when (mimeType) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }

    /**
     * The mail, filled in; Android offers only apps that take a mailto: link. No type: Android matches it against that
     * link too, and no mail app would fit – the mail app asks the file itself.
     */
    fun mail(attachment: Uri, note: String, build: String): Intent =
        Intent(Intent.ACTION_SEND)
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(OnPathLinks.MAIL))
            .putExtra(Intent.EXTRA_SUBJECT, SUBJECT)
            .putExtra(Intent.EXTRA_TEXT, listOf(note.trim(), build).filter { it.isNotEmpty() }.joinToString("\n\n"))
            .putExtra(Intent.EXTRA_STREAM, attachment)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply {
                clipData = ClipData.newRawUri(null, attachment) // the read permission goes with the clip
                selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            }
}
