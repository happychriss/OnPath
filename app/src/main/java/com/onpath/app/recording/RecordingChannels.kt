package com.onpath.app.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.onpath.strings.*

/** The tour's notification channels ([TourChannels] says which one is used when). */
object RecordingChannels {
    fun create(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(RecordingService.CHANNEL_REC, Txt.s(Res.string.nav_channel_recording), TourChannels.recordingSpec.importance).apply {
                description = Txt.s(Res.string.nav_channel_recording_desc)
            }
        )
        // following a route: on the lock screen (importance DEFAULT, Android 14+ hides silent ones there) but
        // never a sound, buzz, light or heads-up popup – TourChannels.navigationSpec
        val nav = TourChannels.navigationSpec
        nm.createNotificationChannel(
            NotificationChannel(nav.id, Txt.s(Res.string.nav_channel_navigation), nav.importance).apply {
                description = Txt.s(Res.string.nav_channel_navigation_desc)
                if (!nav.sound) setSound(null, null)
                enableVibration(nav.vibration)
                if (!nav.vibration) vibrationPattern = null
                enableLights(nav.lights)
                if (nav.lockScreenPublic) lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(RecordingService.CHANNEL_NAV, Txt.s(Res.string.nav_channel_off_route), NotificationManager.IMPORTANCE_HIGH).apply {
                description = Txt.s(Res.string.nav_channel_off_route_desc)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }
}
