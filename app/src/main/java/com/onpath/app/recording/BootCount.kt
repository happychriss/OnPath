package com.onpath.app.recording

import android.content.Context
import android.provider.Settings
import com.onpath.app.debug.Problems

/** How often this phone was started (Android counts it): another number = it was off since. Null = not readable. */
internal fun bootCount(context: Context): Int? = try {
    Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)
} catch (e: Exception) {
    Problems.warn("recording", "The phone's start count is not readable; a lost navigation file is looked for after every restart", e)
    null
}
