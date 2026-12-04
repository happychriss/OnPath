package com.onpath.app.recording

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.annotation.SQLiteMode

/**
 * The two „du bist unterwegs“ reminders must be seen at once when the phone comes out of the pocket after the vibration
 * (captain 2026-12-04, emulator round: the Plan reminder sank under the recording notification – Android grouped both and
 * showed only the title, the button after two expands). Each is a notification of its own group – never bundled with the
 * tour notification by the app (own row on the lock screen; Android 16's unlocked shade still lists both under „OnPath“) –,
 * on the heads-up channel, with its one button and its sentence as the big text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@LooperMode(LooperMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) // native SQLite would load a native runtime that breaks Paparazzi (layoutlib) in the same test JVM
class WalkRemindersTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private fun pi(code: Int) = PendingIntent.getActivity(app, code, Intent(), PendingIntent.FLAG_IMMUTABLE)

    private fun check(n: Notification, title: String, text: String?, button: String) {
        assertEquals("its own group, never bundled with the tour notification", WalkReminders.GROUP, n.group)
        assertNotEquals("the tour notification has no group: the reminder is not in its bundle", null, n.group)
        assertEquals("the heads-up channel (importance high)", RecordingService.CHANNEL_NAV, n.channelId)
        assertEquals(NotificationCompat.PRIORITY_HIGH, @Suppress("DEPRECATION") n.priority)
        assertEquals(title, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals("its own summary from Android 16 on (it bundles one-child groups), a plain group before",
            android.os.Build.VERSION.SDK_INT >= WalkReminders.SUMMARY_FROM_SDK, n.flags and Notification.FLAG_GROUP_SUMMARY != 0)
        // the second line as big text, shown whole; a one-line reminder has none (the emulator showed its title twice)
        assertEquals(text, n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        assertEquals(1, n.actions.size)
        assertEquals(button, n.actions[0].title.toString())
        assertTrue("ongoing until answered", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(Notification.VISIBILITY_PUBLIC, n.visibility)
    }

    @Test fun thePlanReminderStandsAloneWithItsButton() =
        check(WalkReminders.notification(app, "Du bist unterwegs – zurück zur Navigation?", null, pi(1), "Weiter geht’s", pi(2)),
            "Du bist unterwegs – zurück zur Navigation?", null, "Weiter geht’s")

    @Test fun thePauseReminderStandsAloneWithItsButton() =
        check(WalkReminders.notification(app, "Angehalten", "Du bist unterwegs – weiter?", pi(1), "Weiter", pi(2)), "Angehalten",
            "Du bist unterwegs – weiter?", "Weiter")
}
