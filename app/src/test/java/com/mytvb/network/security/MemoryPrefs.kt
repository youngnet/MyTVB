package com.mytvb.network.security

import android.content.SharedPreferences

internal class MemoryPrefs : SharedPreferences {
    var commits = 0
    var writable = true
    val store = LinkedHashMap<String, Any>()

    override fun getAll(): Map<String, *> = store
    override fun getString(key: String, defValue: String?): String? = store[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST") // 测试内存版 SharedPreferences，元素类型由写入方保证
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = store[key] as? Set<String> ?: defValues
    override fun getBoolean(key: String, defValue: Boolean): Boolean = store[key] as? Boolean ?: defValue
    override fun getInt(key: String, defValue: Int): Int = store[key] as? Int ?: defValue
    override fun getLong(key: String, defValue: Long): Long = store[key] as? Long ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = store[key] as? Float ?: defValue
    override fun contains(key: String): Boolean = store.containsKey(key)
    override fun edit(): SharedPreferences.Editor = Editor()
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()

        override fun putString(key: String, value: String?) = apply2(key, value)
        override fun putStringSet(key: String, values: Set<String>?) = apply2(key, values)
        override fun putInt(key: String, value: Int) = apply2(key, value)
        override fun putLong(key: String, value: Long) = apply2(key, value)
        override fun putFloat(key: String, value: Float) = apply2(key, value)
        override fun putBoolean(key: String, value: Boolean) = apply2(key, value)
        override fun remove(key: String): SharedPreferences.Editor {
            pending[key] = REMOVE
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            store.clear()
            return this
        }

        override fun commit(): Boolean {
            if (!writable) return false
            apply()
            return true
        }

        override fun apply() {
            commits++
            pending.forEach { (key, value) ->
                if (value === REMOVE || value == null) store.remove(key) else store[key] = value
            }
            pending.clear()
        }

        private fun apply2(key: String, value: Any?): SharedPreferences.Editor {
            pending[key] = value
            return this
        }
    }

    private companion object {
        private val REMOVE = Any()
    }
}
