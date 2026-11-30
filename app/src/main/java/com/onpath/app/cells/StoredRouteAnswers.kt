package com.onpath.app.cells

import android.content.Context

/** [RouteAnswers] in its own preferences file (Pixel 7, 2026-11-30: asked again after a restart). */
class StoredRouteAnswers(private val context: Context) : RouteAnswers {
    override var stored: String?
        get() = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, null)
        set(v) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, v).apply()

    private companion object {
        const val FILE = "route-map-answer"
        const val KEY = "answer"
    }
}
