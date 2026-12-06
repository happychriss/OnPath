package com.onpath.app.cells

import android.content.Context

/** [BrowserToursLoad.DayCount] in its own preferences file: the day's 40 areas hold over a restart of the app. */
class StoredBrowserToursDay(private val context: Context) : BrowserToursLoad.DayCount {
    override var stored: String?
        get() = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
        set(v) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, v).apply()

    private companion object {
        const val FILE = "browser-tours-maps"
        const val KEY = "day"
    }
}
