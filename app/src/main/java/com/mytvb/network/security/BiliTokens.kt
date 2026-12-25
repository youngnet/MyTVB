package com.mytvb.network.security

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal object BiliTokens {
    const val KEY_REFRESH_TOKEN = "bili_refresh_token"
    const val KEY_APP_ACCESS_TOKEN = "app_access_token"
    const val KEY_APP_REFRESH_TOKEN = "app_refresh_token"
    const val KEY_APP_TOKEN_EXPIRES_AT = "app_token_expires_at"

    fun open(context: Context): SharedPreferences =
        context.getSharedPreferences("bili_tokens", Context.MODE_PRIVATE)
}

/** 在普通设置首次读取前搬迁原始密文。目标提交成功才移除源，进程中断后不得覆盖新会话。 */
internal class BiliTokenMigration(private val target: SharedPreferences) : DataMigration<Preferences> {
    private val tokens = listOf(
        BiliTokens.KEY_REFRESH_TOKEN, BiliTokens.KEY_APP_ACCESS_TOKEN, BiliTokens.KEY_APP_REFRESH_TOKEN
    ).map(::stringPreferencesKey)
    private val expiry = longPreferencesKey(BiliTokens.KEY_APP_TOKEN_EXPIRES_AT)

    override suspend fun shouldMigrate(currentData: Preferences) =
        tokens.any { it in currentData } || expiry in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!target.getBoolean("migrated", false)) {
            val editor = target.edit()
            tokens.forEach { key -> currentData[key]?.let { editor.putString(key.name, it) } }
            currentData[expiry]?.let { editor.putLong(expiry.name, it) }
            editor.putBoolean("migrated", true)
            if (!editor.commit()) return currentData
        }
        return currentData.toMutablePreferences().apply {
            tokens.forEach { remove(it) }
            remove(expiry)
        }
    }

    override suspend fun cleanUp() = Unit
}
