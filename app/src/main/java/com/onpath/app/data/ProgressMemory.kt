package com.onpath.app.data

import android.content.Context

const val FILE_PROGRESS = "onpath_progress"

@Volatile private var app: ProgressMemory? = null

/** The app's one memory (the loading window, the sign beside and the notification read the same shares). */
fun progressMemoryOf(context: Context): ProgressMemory = app ?: synchronized(ProgressMemory) {
    app ?: StoredProgressMemory(SharedPrefsStore(context.applicationContext.getSharedPreferences(FILE_PROGRESS, Context.MODE_PRIVATE)))
        .also { app = it }
}
