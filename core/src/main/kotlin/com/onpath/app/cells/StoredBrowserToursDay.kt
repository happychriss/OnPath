package com.onpath.app.cells

import com.onpath.app.data.KeyValueStore

/** [BrowserToursLoad.DayCount] in its own preferences file: the day's 40 areas hold over a restart of the app. */
class StoredBrowserToursDay(private val store: KeyValueStore) : BrowserToursLoad.DayCount {
    override var stored: String?
        get() = store.getString(KEY, null)
        set(v) = store.edit().putString(KEY, v).apply()

    companion object {
        /** The preferences file the app's driver opens for this store. */
        const val FILE = "browser-tours-maps"
        private const val KEY = "day"
    }
}
