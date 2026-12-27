package com.onpath.app.debug

import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** „OnPath Test“ only: what [SendDiagnosisActivity] sends – the diagnostics export with the picture in it, as one mail ([ProblemReport.mail]). */
object SendDiagnosis {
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
}
