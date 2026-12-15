package com.onpath.app.cells

import com.onpath.app.data.KeyValueStore

/** [RouteAnswers] in its own preferences file (Pixel 7: asked again after a restart). */
class StoredRouteAnswers(private val store: KeyValueStore) : RouteAnswers {
    override var stored: String?
        get() = store.getString(KEY, null)
        set(v) = store.edit().putString(KEY, v).apply()

    companion object {
        /** The preferences file the app's driver opens for this store. */
        const val FILE = "route-map-answer"
        private const val KEY = "answer"
    }
}
