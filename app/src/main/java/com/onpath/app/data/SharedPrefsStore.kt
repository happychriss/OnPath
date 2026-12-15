package com.onpath.app.data

import android.content.SharedPreferences

/** Android's driver of the [KeyValueStore] port: the app's SharedPreferences (file "onpath"); nothing else in it. */
internal class SharedPrefsStore(private val sp: SharedPreferences) : KeyValueStore {
    override fun contains(key: String) = sp.contains(key)
    override fun getString(key: String, default: String?): String? = sp.getString(key, default)
    override fun getStringSet(key: String, default: Set<String>?): Set<String>? = sp.getStringSet(key, default)
    override fun getInt(key: String, default: Int) = sp.getInt(key, default)
    override fun getLong(key: String, default: Long) = sp.getLong(key, default)
    override fun getFloat(key: String, default: Float) = sp.getFloat(key, default)
    override fun getBoolean(key: String, default: Boolean) = sp.getBoolean(key, default)

    override fun edit(): KeyValueStore.Editor = object : KeyValueStore.Editor {
        private val e = sp.edit()
        override fun putString(key: String, value: String?) = apply { e.putString(key, value) }
        override fun putStringSet(key: String, value: Set<String>?) = apply { e.putStringSet(key, value?.toMutableSet()) }
        override fun putInt(key: String, value: Int) = apply { e.putInt(key, value) }
        override fun putLong(key: String, value: Long) = apply { e.putLong(key, value) }
        override fun putFloat(key: String, value: Float) = apply { e.putFloat(key, value) }
        override fun putBoolean(key: String, value: Boolean) = apply { e.putBoolean(key, value) }
        override fun remove(key: String) = apply { e.remove(key) }
        override fun apply() = e.apply()
    }
}
