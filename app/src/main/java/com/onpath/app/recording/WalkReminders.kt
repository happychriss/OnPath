package com.onpath.app.recording

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.onpath.app.MainActivity
import com.onpath.app.R
import com.onpath.app.debug.Problems
import com.onpath.strings.Res
import com.onpath.strings.Txt
import com.onpath.strings.common_resume
import com.onpath.strings.nav_plan_walk_go
import com.onpath.strings.nav_plan_walk_text
import com.onpath.strings.nav_rec_paused_moving
import com.onpath.strings.nav_rec_paused_title

/**
 * The two „du bist unterwegs“ reminders of a tour, one vibration and one notification each, never acting by themselves:
 * walked off while paused ([PauseWatch], Resume) and walked on in Plan with the screen off ([PlanWalkWatch], Chriss 2026-12-03:
 * „Weiter geht’s“ opens the app in Navigate as the plan sheet's button does). The service decides when; this posts.
 */
object WalkReminders {
    /** The app opened from the Plan reminder's button: back to Navigate ([MainActivity] → the plan's „Weiter geht’s“). */
    const val EXTRA_BACK_TO_NAV = "com.onpath.app.BACK_TO_NAV"
    internal const val PLAN_WALK_ID = 47
    /** The reminders' own group (captain 2026-12-04): never bundled with the tour notification, so sentence and button show at once. */
    const val GROUP = "com.onpath.app.WALK_REMINDER"
    /** From this Android version the reminder is its own group summary (Android 16 bundles sparse groups). */
    const val SUMMARY_FROM_SDK = 36

    /**
     * The app opened from the Plan reminder's „Weiter geht’s“ ([EXTRA_BACK_TO_NAV]): back to Navigate as the plan sheet's button
     * does (a paused recording goes on). True when [intent] was that one.
     */
    fun backToNavigation(intent: Intent, vm: com.onpath.app.ui.AppViewModel): Boolean {
        if (!intent.getBooleanExtra(EXTRA_BACK_TO_NAV, false)) return false
        intent.removeExtra(EXTRA_BACK_TO_NAV) // handled once
        val rec = vm.recState.value ?: return true // the tour ended meanwhile: the app just opens
        if (rec.paused) vm.tourEnd.pauseRecording(false)
        vm.tourSession.continueNavigation()
        Problems.info("recording", "Back to the navigation from the Plan reminder")
        return true
    }

    /** The screen is off (the Plan reminder only comes then). */
    fun screenOff(ctx: Context): Boolean = !(ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    /** Paused but walking away: ask (Resume in the notification); never resumes by itself. */
    fun pausedWalkOff(ctx: Context, nm: NotificationManager, open: PendingIntent, resume: PendingIntent) = post(ctx, nm,
        RecordingService.PAUSE_ALERT_ID, Txt.s(Res.string.nav_rec_paused_title), Txt.s(Res.string.nav_rec_paused_moving), open,
        Txt.s(Res.string.common_resume), resume, "Paused-but-moving reminder", "Moved ${PauseWatch.MOVE_M.toInt()} m while paused – asked to resume")

    /** In Plan with the screen off, walked on: „Du bist unterwegs – zurück zur Navigation?“ · „Weiter geht’s“. */
    fun planWalk(ctx: Context, nm: NotificationManager) {
        val back = PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java).putExtra(EXTRA_BACK_TO_NAV, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // a tap on the reminder itself answers it too (Android 16 bundles it with the tour notification: its button shows only
        // after the row is expanded, its sentence always – emulator round 2026-12-04)
        post(ctx, nm, PLAN_WALK_ID, Txt.s(Res.string.nav_plan_walk_text), null, back, Txt.s(Res.string.nav_plan_walk_go), back,
            "Plan walk reminder", "Walked ${PlanWalkWatch.MOVE_M.toInt()} m in Plan with the screen off – asked to go back to the navigation")
    }

    /**
     * One reminder as Android shows it: heads-up channel, ongoing until answered, on the lock screen, its sentence as the big
     * text and its one button.
     */
    internal fun notification(ctx: Context, title: String, text: String?, open: PendingIntent, button: String, action: PendingIntent) =
        NotificationCompat.Builder(ctx, RecordingService.CHANNEL_NAV)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .apply { text?.let { setStyle(NotificationCompat.BigTextStyle().bigText(it)) } }
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            // a group of its own: older Androids bundle only an app's ungrouped notifications; Android 16 also one-child groups
            // without a summary, so there the reminder is its own summary (seen on the emulator, API 36, 2026-12-04)
            .setGroup(GROUP).setGroupSummary(android.os.Build.VERSION.SDK_INT >= SUMMARY_FROM_SDK)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, button, action)
            .apply { text?.let { setContentText(it) } }
            .build()

    private fun post(ctx: Context, nm: NotificationManager, id: Int, title: String, text: String?, open: PendingIntent,
                     button: String, action: PendingIntent, what: String, line: String) {
        Cues.vibrate(ctx, RecordingService.OFF_ROUTE_VIBRATION, what)
        try {
            nm.notify(id, notification(ctx, title, text, open, button, action))
        } catch (e: SecurityException) {
            Problems.warn("recording", "$what refused (notification permission?)", e)
        }
        Problems.info("recording", line)
    }
}
