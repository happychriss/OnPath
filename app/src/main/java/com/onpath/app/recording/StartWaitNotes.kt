package com.onpath.app.recording

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.onpath.app.MainActivity
import com.onpath.app.R
import com.onpath.app.debug.Problems
import com.onpath.strings.*

/** The two notifications of a start that waits for the route's maps ([RecordingClient.waitForMaps]). */
object StartWaitNotes {
    internal const val NO_MAPS_ID = 48

    /** The service's own notification while the start waits: the track is recorded, maps are missing. No button – the box in the app has them. */
    fun waiting(ctx: Context): Notification = builder(ctx, RecordingService.CHANNEL_REC, Txt.s(Res.string.nav_notif_wait_title))
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    /** The tour started behind the lock screen although maps are missing: said once, until the user has seen it or the tour ends. */
    fun startedWithoutMaps(ctx: Context) = try {
        manager(ctx).notify(NO_MAPS_ID, builder(ctx, RecordingService.CHANNEL_NAV, Txt.s(Res.string.nav_notif_no_maps_title))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true)
            .build())
    } catch (e: Exception) {
        Problems.warn("recording", "\"Tour started without all maps\" notification could not be shown", e)
    }

    fun clear(ctx: Context) = manager(ctx).cancel(NO_MAPS_ID)

    private fun manager(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun builder(ctx: Context, channel: String, title: String): NotificationCompat.Builder {
        val text = Txt.s(Res.string.plan_maps_not_all)
        return NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }
}
