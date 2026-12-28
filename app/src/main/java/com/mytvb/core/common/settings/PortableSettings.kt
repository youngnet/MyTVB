package com.mytvb.core.common.settings

import android.content.Context
import com.mytvb.core.common.log.DeviceProfile
import android.content.SharedPreferences
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** This file is the complete allow-list for Auto Backup. Never mirror arbitrary input keys. */
internal class PortableSettings(private val prefs: SharedPreferences) : DataMigration<Preferences> {
    companion object {
        private val strings = setOf("default_video_quality", "subtitle_default_mode", "subtitle_preferred_lan")
        private val ints = setOf("theme", "imageQualityLevel")
        private const val READY = "portable_initialized"
        private val ready = androidx.datastore.preferences.core.booleanPreferencesKey(READY)
        private val obsolete = stringPreferencesKey("danmaku_lite_engine")
        fun open(context: Context) = context.getSharedPreferences("portable_settings", Context.MODE_PRIVATE)
    }

    private var removedObsolete = false

    fun mirror(key: String, value: Any?) {
        if (key !in strings && key !in ints) return
        val editor = prefs.edit()
        when {
            value == null -> editor.remove(key)
            key in strings && value is String -> editor.putString(key, value)
            key in ints && value is Int -> editor.putInt(key, value)
            else -> return
        }
        editor.apply()
    }

    override suspend fun shouldMigrate(currentData: Preferences) =
        ready !in currentData || obsolete in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        val result = currentData.toMutablePreferences()
        if (obsolete in currentData) {
            result.remove(obsolete)
            removedObsolete = true
            DeviceProfile.requested(DeviceProfile.Source.LEGACY, DeviceProfile.Write.REMOVE)
        }
        if (ready !in currentData) {
            val local = currentData.asMap().mapKeys { it.key.name }
            val backup = prefs.all
            for (key in strings + ints) {
                if (key in local) mirror(key, local[key])
                else when (val value = backup[key]) {
                    is String -> if (key in strings) result[stringPreferencesKey(key)] = value
                    is Int -> if (key in ints) result[intPreferencesKey(key)] = value
                }
            }
            result[ready] = true
        }
        return result
    }

    override suspend fun cleanUp() {
        // DataStore invokes cleanUp only after committing the migration transaction.
        if (removedObsolete) {
            DeviceProfile.migrationCommitted()
            removedObsolete = false
        }
    }
}
