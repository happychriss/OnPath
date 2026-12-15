package com.onpath.app.data

/**
 * The port under the app's stored settings: a small key-value store as Android's SharedPreferences are (only what
 * [StoredSettings] and the app's `Prefs` use). Android is one driver (`SharedPrefsStore`), a map in a test another; an
 * iPhone app brings its own. A stored value of the wrong type may throw [ClassCastException] on a read (as Android's do):
 * the readers catch it and report it (Problems).
 */
interface KeyValueStore {
    fun contains(key: String): Boolean
    fun getString(key: String, default: String?): String?
    fun getStringSet(key: String, default: Set<String>?): Set<String>?
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getFloat(key: String, default: Float): Float
    fun getBoolean(key: String, default: Boolean): Boolean

    /** A batch of writes, in call order; nothing is stored before [Editor.apply]. */
    fun edit(): Editor

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}
