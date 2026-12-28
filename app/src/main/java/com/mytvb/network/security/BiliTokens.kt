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

    const val VOUCHER = "gaia_vgate_v_voucher"
    const val VOUCHER_TIME = "gaia_vgate_v_voucher_saved_at_ms"
    const val LOGGED_OUT = "logged_out"
    fun open(context: Context): SharedPreferences =
        context.getSharedPreferences("bili_tokens", Context.MODE_PRIVATE)
}

/** 在普通设置首次读取前搬迁原始密文。目标提交成功才移除源，进程中断后不得覆盖新会话。 */
internal class BiliTokenMigration(
    private val target: SharedPreferences,
    private val seal: (String) -> String? = SessionStorageCipher::encrypt,
    private val open: (String) -> String = SessionStorageCipher::decrypt,
    private val hasLocalCopy: () -> Boolean = { false }
) : DataMigration<Preferences> {
    private val tokens = listOf(
        BiliTokens.KEY_REFRESH_TOKEN, BiliTokens.KEY_APP_ACCESS_TOKEN, BiliTokens.KEY_APP_REFRESH_TOKEN
    ).map(::stringPreferencesKey)
    private val voucher = stringPreferencesKey(BiliTokens.VOUCHER)
    private val voucherTime = stringPreferencesKey(BiliTokens.VOUCHER_TIME)
    private val expiry = longPreferencesKey(BiliTokens.KEY_APP_TOKEN_EXPIRES_AT)

    override suspend fun shouldMigrate(currentData: Preferences) =
        tokens.any { it in currentData } || expiry in currentData || voucher in currentData || voucherTime in currentData

    override suspend fun migrate(currentData: Preferences): Preferences {
        val hasTokens = tokens.any { it in currentData } || expiry in currentData
        val migrateTokens = hasTokens && !target.getBoolean("migrated", false)
        val migrateVoucher = (voucher in currentData || voucherTime in currentData) &&
            !target.getBoolean("voucher_migrated", false)
        if ((migrateTokens || migrateVoucher) && !target.getBoolean(BiliTokens.LOGGED_OUT, false)) {
            val strings = mutableMapOf<String, String>()
            val longs = mutableMapOf<String, Long>()
            val local by lazy {
                // The excluded session copy, or a credential readable with this device's key.
                hasLocalCopy() || tokens.any { key ->
                    val value = target.getString(key.name, null) ?: currentData[key]
                    value != null && value.startsWith("v1:") && open(value).isNotEmpty()
                } || currentData[androidx.datastore.preferences.core.stringSetPreferencesKey("cookies")]
                    .orEmpty().any { cookie ->
                        val value = cookie.substringBefore(';').substringAfter('=', "")
                        value.startsWith("v1:") && open(value).isNotEmpty()
                    }
            }
            if (migrateTokens) {
                for (key in tokens) {
                    val raw = currentData[key] ?: continue
                    if (raw.isEmpty() || target.contains(key.name)) continue
                    if (raw.startsWith("v1:")) strings[key.name] = raw
                    else if (local) strings[key.name] = seal(raw) ?: return currentData
                }
                if (BiliTokens.KEY_APP_ACCESS_TOKEN in strings) {
                    currentData[expiry]?.let { longs[expiry.name] = it }
                }
            }
            if (migrateVoucher) {
                val raw = currentData[voucher]
                if (!raw.isNullOrEmpty() && !target.contains(voucher.name) && local) {
                    strings[voucher.name] = seal(raw) ?: return currentData
                    longs[voucherTime.name] = currentData[voucherTime]?.toLongOrNull() ?: 0L
                }
            }
            val editor = target.edit()
            strings.forEach { (key, value) -> editor.putString(key, value) }
            longs.forEach { (key, value) -> editor.putLong(key, value) }
            if (migrateTokens) editor.putBoolean("migrated", true)
            if (migrateVoucher) editor.putBoolean("voucher_migrated", true)
            if (!editor.commit() ||
                strings.any { (key, value) -> target.getString(key, null) != value } ||
                longs.any { (key, value) -> target.getLong(key, -1L) != value }) return currentData
        }
        return currentData.toMutablePreferences().apply {
            tokens.forEach { remove(it) }
            remove(expiry)
            remove(voucher)
            remove(voucherTime)
        }
    }

    override suspend fun cleanUp() = Unit
}
