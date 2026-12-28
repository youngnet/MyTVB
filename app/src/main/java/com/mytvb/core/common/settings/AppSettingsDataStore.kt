package com.mytvb.core.common.settings

import android.content.Context
import com.mytvb.MyBLBLApplication
import com.mytvb.network.security.BiliTokenMigration
import com.mytvb.network.security.BiliTokens
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import android.os.SystemClock
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.log.DeviceProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException

private val Context.appDataStore by preferencesDataStore(
    name = "app_settings",
    produceMigrations = { context ->
        if (MyBLBLApplication.isWebProcess()) emptyList()
        else listOf(
            BiliTokenMigration(BiliTokens.open(context), hasLocalCopy = {
                context.getSharedPreferences("network_session_store", Context.MODE_PRIVATE)
                    .getStringSet("protected_cookie_backup", null).orEmpty().isNotEmpty()
            }),
            PortableSettings(PortableSettings.open(context))
        )
    }
)

class AppSettingsDataStore internal constructor(
    private val context: Context,
    openStore: () -> DataStore<Preferences>
) {
    constructor(context: Context) : this(context, { context.appDataStore })

    private val dataStore by lazy(openStore)
    private val portable by lazy { PortableSettings(PortableSettings.open(context)) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = ConcurrentHashMap<String, Any>()
    private val cacheLock = Any()
    private val editedBeforeLoad = mutableSetOf<String>()
    @Volatile private var cacheReady = false
    private var loading: Deferred<Unit>? = null

    companion object {
        private const val TAG = "AppSettingsDataStore"
    }

    // 预热、首个页面和挂起读取共享一次首读。等待不能持有 cacheLock。
    private fun loadIfNeeded(): Deferred<Unit>? {
        if (cacheReady) return null
        return synchronized(cacheLock) {
            if (cacheReady) return null
            loading?.takeUnless { it.isCancelled } ?: scope.async {
                val startMs = SystemClock.elapsedRealtime()
                val snapshot = dataStore.data.first().asMap()
                synchronized(cacheLock) {
                    // 首读拿到旧快照后，用户可能已经修改或删除了某项。
                    snapshot.forEach { (key, value) ->
                        if (key.name !in editedBeforeLoad) cache[key.name] = value
                    }
                    editedBeforeLoad.clear()
                    cacheReady = true
                }
                AppLog.i(TAG, "initCache loaded keys=${cache.size} elapsed=${SystemClock.elapsedRealtime() - startMs}ms")
            }.also { loading = it }
        }
    }

    fun initCache() {
        loadIfNeeded()
    }

    /** 主题、字号、方向、保护设置必须在首个界面创建前就绪。只等待后台首读的剩余时间。 */
    fun initCacheBlocking(reason: String = "startup") {
        val pending = loadIfNeeded() ?: return
        val startMs = SystemClock.elapsedRealtime()
        runBlocking {
            try {
                pending.await()
            } catch (failure: IOException) {
                AppLog.w(TAG, "initCache retry after ${failure.javaClass.simpleName}")
                loadIfNeeded()?.await()
            }
        }
        AppLog.i(TAG, "initCacheBlocking reason=$reason keys=${cache.size} elapsed=${SystemClock.elapsedRealtime() - startMs}ms")
    }

    private fun cached(key: String): Any? {
        if (!cacheReady) initCache()
        return cache[key]
    }

    // 未设置也是一次完整首读的有效结果。默认值由本次调用决定，不写进缓存。
    private suspend fun read(key: String): Any? {
        if (!cacheReady) loadIfNeeded()?.await()
        return cache[key]
    }

    fun getCachedString(key: String, defaultValue: String? = null): String? =
        cached(key) as? String ?: defaultValue

    fun getCachedInt(key: String, defaultValue: Int = 0): Int =
        cached(key) as? Int ?: defaultValue

    fun getCachedBoolean(key: String, defaultValue: Boolean = false): Boolean =
        cached(key) as? Boolean ?: defaultValue

    fun getCachedLong(key: String, defaultValue: Long = 0L): Long =
        cached(key) as? Long ?: defaultValue

    @Suppress("UNCHECKED_CAST")
    fun getCachedStringSet(key: String, defaultValue: Set<String> = emptySet()): Set<String> =
        cached(key) as? Set<String> ?: defaultValue

    suspend fun getString(key: String, defaultValue: String? = null): String? =
        read(key) as? String ?: defaultValue

    /** 收藏等读取后会写回的集合必须等首读，不能用临时空集合覆盖已有内容。 */
    @Suppress("UNCHECKED_CAST")
    suspend fun getStringSet(key: String, defaultValue: Set<String> = emptySet()): Set<String> =
        read(key) as? Set<String> ?: defaultValue

    suspend fun getInt(key: String, defaultValue: Int = 0): Int =
        read(key) as? Int ?: defaultValue

    suspend fun getLong(key: String, defaultValue: Long = 0L): Long =
        read(key) as? Long ?: defaultValue

    suspend fun getBoolean(key: String, defaultValue: Boolean = false): Boolean =
        read(key) as? Boolean ?: defaultValue

    fun getStringFlow(key: String, defaultValue: String? = null): Flow<String?> {
        return dataStore.data.map { it[stringPreferencesKey(key)] ?: defaultValue }
    }

    fun getIntFlow(key: String, defaultValue: Int = 0): Flow<Int> {
        return dataStore.data.map { it[intPreferencesKey(key)] ?: defaultValue }
    }

    // 缓存可能包含尚未落盘的编辑。是否需要写入仍要在 DataStore 事务内判断。
    private suspend fun <T : Any> editValue(key: Preferences.Key<T>, value: T?): Boolean? {
        var changed = false
        dataStore.edit { prefs ->
            changed = if (value == null) key in prefs else prefs[key] != value
            if (changed) {
                if (value == null) prefs.remove(key) else prefs[key] = value
            }
        }
        return if (changed) true else null
    }

    private inline fun <T : Any> write(
        key: Preferences.Key<T>, value: T?, type: DeviceProfile.Write,
        source: DeviceProfile.Source = DeviceProfile.Source.SETTINGS, commit: () -> Boolean?
    ) {
        DeviceProfile.requested(source, type)
        synchronized(cacheLock) {
            if (!cacheReady) editedBeforeLoad.add(key.name)
            if (value == null) cache.remove(key.name) else cache[key.name] = value
        }
        DeviceProfile.measureWrite(type, source) { commit() }
        portable.mirror(key.name, value)
    }

    // Synchronous settings calls still wait for DataStore, including retries after failed writes.
    private fun <T : Any> blocking(key: Preferences.Key<T>, value: T?, type: DeviceProfile.Write) {
        val source = if (key.name == "cdn_profile_v2") DeviceProfile.Source.CDN else DeviceProfile.Source.SETTINGS
        write(key, value, type, source) {
            runBlocking(Dispatchers.IO) { editValue(key, value) }
        }
    }

    fun putStringSetBlocking(key: String, value: Set<String>) =
        blocking(stringSetPreferencesKey(key), value, DeviceProfile.Write.SET)

    fun putStringBlocking(key: String, value: String?) =
        blocking(stringPreferencesKey(key), value, DeviceProfile.Write.STRING)

    fun putIntBlocking(key: String, value: Int) =
        blocking(intPreferencesKey(key), value, DeviceProfile.Write.INT)

    fun putLongBlocking(key: String, value: Long) =
        blocking(longPreferencesKey(key), value, DeviceProfile.Write.LONG)

    fun putBooleanBlocking(key: String, value: Boolean) =
        blocking(booleanPreferencesKey(key), value, DeviceProfile.Write.BOOLEAN)

    // Preference keys compare by name. Deletion never casts the removed value to a String.
    fun removeBlocking(key: String) =
        blocking(stringPreferencesKey(key), null, DeviceProfile.Write.REMOVE)

    suspend fun putString(key: String, value: String?) {
        val pref = stringPreferencesKey(key)
        write(pref, value, DeviceProfile.Write.STRING) { editValue(pref, value) }
    }

    suspend fun remove(key: String) = remove(key, DeviceProfile.Source.SETTINGS)

    internal suspend fun remove(key: String, source: DeviceProfile.Source) {
        val pref = stringPreferencesKey(key)
        write(pref, null, DeviceProfile.Write.REMOVE, source) { editValue(pref, null) }
    }
}
