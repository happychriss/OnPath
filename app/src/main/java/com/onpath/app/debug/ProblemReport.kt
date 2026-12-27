package com.onpath.app.debug

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.onpath.app.ui.OnPathLinks

/**
 * Settings → Diagnostics → „Send problem report“, the finished export on its way. In „OnPath Test“ a mail to us, filled in like
 * „An OnPath senden“ (Chriss 2026-12-27: the address was empty); everywhere else, and without a mail app, Android's share sheet.
 */
object ProblemReport {
    const val SUBJECT = "[OnPath Test] Diagnose"

    /** Opens the mail or the share sheet for [zip]; throws when the phone has neither. The user sends it there. */
    fun send(activity: Activity, zip: Uri, name: String, test: Boolean = BuildName.isTest) {
        if (test) try {
            activity.startActivity(mail(zip, "", BuildName.line(activity))); return
        } catch (e: ActivityNotFoundException) {
            Problems.warn("ui", "No mail app for the problem report; the share sheet instead", e)
        }
        val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, zip)
            .putExtra(Intent.EXTRA_SUBJECT, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(send, "Send diagnostics"))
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
