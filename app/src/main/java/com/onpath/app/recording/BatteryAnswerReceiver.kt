package com.onpath.app.recording

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.onpath.app.debug.Problems

/**
 * „Sparen ausschalten“ on the battery notification ([BatteryNote]): works without opening the app, on the lock screen too. Not
 * exported: only the app's own PendingIntent reaches it. Never throws; when it fails the warning stays open.
 */
class BatteryAnswerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (intent.action != SAVE_OFF) return
            val tour = intent.getLongExtra(TOUR, -1L)
            if (tour >= 0) BatteryWatch.answer(tour, saveOff = true)
        } catch (e: Exception) {
            Problems.warn("battery", "\"Turn off saving\" on the notification not taken", e)
        }
    }

    companion object {
        private const val SAVE_OFF = "com.onpath.app.BATTERY_SAVE_OFF"
        private const val TOUR = "tour"

        fun saveOff(ctx: Context, tour: Long): PendingIntent = PendingIntent.getBroadcast(ctx, 0,
            Intent(ctx, BatteryAnswerReceiver::class.java).setAction(SAVE_OFF).putExtra(TOUR, tour),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
