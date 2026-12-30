package com.onpath.app.recording

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.onpath.app.MainActivity
import com.onpath.app.R
import com.onpath.app.data.Format
import com.onpath.app.debug.Problems
import com.onpath.strings.*

/**
 * The battery warning outside Navigate (owner 2026-12-30, R-10): a notification with vibration for the phone in the pocket; „Sparen ausschalten“
 * works there too, on the lock screen as well ([BatteryAnswerReceiver]); a tap opens the app, where the box waits. On screen the box asks, so the notification is quiet then ([TourChannels.forQuestion]).
 */
object BatteryNote {
    internal const val ID = 49

    /** „Akku 8 %, noch etwa 15 min.“ and that OnPath saves ([saving]) – for the box and the notification. */
    fun text(level: Int, toGoS: Double?, saving: Boolean): String {
        val numbers = if (toGoS != null && toGoS > 0) Txt.s(Res.string.nav_battery_to_go, level, Format.durationShort(toGoS)) else Txt.s(Res.string.nav_battery_level, level)
        return if (saving) numbers + " " + Txt.s(Res.string.nav_battery_line) else numbers
    }

    fun show(ctx: Context, q: BatteryWatch.Question) {
        Cues.vibrate(ctx, RecordingService.OFF_ROUTE_VIBRATION, "battery")
        try {
            val text = text(q.level, q.toGoS, q.saving)
            val channel = TourChannels.forQuestion(AppVisibility.visible)
            manager(ctx).notify(ID, NotificationCompat.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(Txt.s(Res.string.nav_battery_title))
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(if (channel == TourChannels.QUESTION) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                .apply { if (q.saving) addAction(0, Txt.s(Res.string.nav_battery_save_off), BatteryAnswerReceiver.saveOff(ctx, q.tourId)) }
                .build())
        } catch (e: Exception) {
            Problems.warn("battery", "Battery notification could not be shown", e)
        }
    }

    fun clear(ctx: Context) = try { manager(ctx).cancel(ID) } catch (e: Exception) { Problems.warn("battery", "Battery notification not removed", e) }

    private fun manager(ctx: Context) = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
}
