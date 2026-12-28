package com.mytvb.network.security

import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** New values stay in memory until the whole edit can be committed as ciphertext.
 * Each group has its own retry so a locked keystore never delays an explicit removal. */
internal class EncryptedFields(
    private val prefs: SharedPreferences,
    private val seal: (String) -> String? = SessionStorageCipher::encrypt,
    private val open: (String) -> String = SessionStorageCipher::decrypt,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private data class Edit(val fields: Map<String, String?>, val longs: Map<String, Long?>)
    private val pending = mutableMapOf<String, Edit>()
    private val retries = mutableMapOf<String, Job>()

    @Synchronized fun read(key: String): String? {
        for (edit in pending.values) if (key in edit.fields) return edit.fields[key]
        val raw = prefs.getString(key, null) ?: return null
        return open(raw).takeIf { it.isNotEmpty() }
    }

    @Synchronized fun number(key: String): Long {
        for (edit in pending.values) if (key in edit.longs) return edit.longs[key] ?: 0L
        return prefs.getLong(key, 0L)
    }

    @Synchronized fun save(
        group: String, fields: Map<String, String?>, longs: Map<String, Long?> = emptyMap()
    ): Boolean {
        // An upgrade may have queued a single key before login replaces the whole token pair.
        val superseded = pending.filter { (id, old) ->
            id == group || old.fields.keys.any { it in fields } || old.longs.keys.any { it in longs }
        }
        for (id in superseded.keys) {
            retries.remove(id)?.cancel()
            pending.remove(id)
        }
        val edit = Edit(fields, longs)
        pending[group] = edit
        if (flush(group, edit)) return true
        retries[group] = scope.launch {
            for (wait in listOf(1_000L, 5_000L, 30_000L)) {
                delay(wait)
                if (flush(group, edit)) return@launch
            }
        }
        return false
    }

    @Synchronized private fun flush(group: String, edit: Edit): Boolean {
        if (pending[group] !== edit) return true
        val editor = prefs.edit()
        for ((key, value) in edit.fields) {
            if (value.isNullOrEmpty()) editor.remove(key)
            else editor.putString(key, seal(value) ?: return false)
        }
        for ((key, value) in edit.longs) {
            if (value == null) editor.remove(key) else editor.putLong(key, value)
        }
        if (!editor.commit()) return false
        pending.remove(group)
        retries.remove(group)
        return true
    }

    @Synchronized fun upgradeLegacy(vararg keys: String) {
        for (key in keys) {
            val raw = prefs.getString(key, null) ?: continue
            if (!raw.startsWith("v1:")) save(key, mapOf(key to raw))
        }
    }

    @Synchronized fun hasPending() = pending.isNotEmpty()

    @Synchronized fun cancelPending() {
        retries.values.forEach { it.cancel() }
        retries.clear()
        pending.clear()
    }
}
