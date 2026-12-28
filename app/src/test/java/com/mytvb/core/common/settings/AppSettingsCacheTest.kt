package com.mytvb.core.common.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.mytvb.MyBLBLApplication
import com.mytvb.di.eventModule
import com.mytvb.network.security.MemoryPrefs
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.koinApplication
import org.mockito.Mockito

class AppSettingsCacheTest {
    private class Store(
        @Volatile var value: Preferences = emptyPreferences(),
        val beforeEmit: suspend (Int) -> Unit = {}
    ) : DataStore<Preferences> {
        val reads = AtomicInteger()
        override val data: Flow<Preferences> = flow {
            val snapshot = value
            beforeEmit(reads.incrementAndGet())
            emit(snapshot)
        }

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            return transform(value).also { value = it }
        }
    }

    private fun settings(store: Store): AppSettingsDataStore {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getSharedPreferences("portable_settings", Context.MODE_PRIVATE))
            .thenReturn(MemoryPrefs())
        return AppSettingsDataStore(context) { store }
    }

    @Test fun theFirstScreenUsesTheSameSettingsInstanceAsApplicationPrewarm() {
        val app = Mockito.mock(MyBLBLApplication::class.java)
        val warmed = settings(Store())
        Mockito.`when`(app.settings).thenReturn(warmed)
        val graph = koinApplication {
            androidContext(app)
            modules(eventModule)
        }
        try {
            assertSame(warmed, graph.koin.get<AppSettingsDataStore>())
        } finally {
            graph.close()
        }
    }

    @Test fun defaultsBelongToTheCallerAndNeverBecomeStoredValues() = runBlocking {
        val store = Store()
        val settings = settings(store)
        settings.initCacheBlocking()
        assertEquals(2, settings.getInt("unset", 2))
        assertEquals(9, settings.getInt("unset", 9))
        assertEquals(7, settings.getCachedInt("unset", 7))
        assertEquals(8L, settings.getLong("time", 8))
        assertEquals(10L, settings.getLong("time", 10))
        assertFalse(settings.getBoolean("flag", false))
        assertTrue(settings.getBoolean("flag", true))
        assertTrue(store.value.asMap().isEmpty())
    }

    @Test fun missingStringsAndFavoritesDoNotRecollectAfterInitialization() = runBlocking {
        val store = Store()
        val settings = settings(store)
        settings.initCacheBlocking()
        repeat(50) {
            assertNull(settings.getString("absent"))
            assertEquals(setOf("fallback"), settings.getStringSet("missing", setOf("fallback")))
        }
        assertEquals(1, store.reads.get())
    }

    @Test(timeout = 10_000) fun coldReadersWaitForOneSnapshotIncludingSavedFavorites() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val store = Store(preferencesOf(
            stringPreferencesKey("name") to "saved",
            stringSetPreferencesKey("favorites") to setOf("1", "2", "3"),
            intPreferencesKey("theme") to 2,
            booleanPreferencesKey("enabled") to true,
            longPreferencesKey("last") to 55L
        )) { started.complete(Unit); gate.await() }
        val settings = settings(store)
        repeat(5) { settings.initCache() }
        started.await()
        assertEquals(1, settings.getCachedInt("theme", 1))
        val waiting = List(12) {
            async(start = CoroutineStart.UNDISPATCHED) { settings.getStringSet("favorites") }
        }
        assertTrue(waiting.none { it.isCompleted })
        gate.complete(Unit)
        assertTrue(waiting.awaitAll().all { it == setOf("1", "2", "3") })
        settings.initCacheBlocking()
        assertEquals(1, store.reads.get())
        assertEquals(2, settings.getCachedInt("theme"))
        assertEquals(55L, settings.getCachedLong("last"))
        assertEquals("saved", settings.getCachedString("name"))
        assertTrue(settings.getCachedBoolean("enabled"))
    }

    @Test(timeout = 10_000) fun olderPrewarmCannotOverwriteAWriteOrRestoreARemovedValue() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val store = Store(preferencesOf(
            stringPreferencesKey("quality") to "old",
            stringPreferencesKey("obsolete") to "remove me",
            intPreferencesKey("theme") to 2
        )) { started.complete(Unit); gate.await() }
        val settings = settings(store)
        settings.initCache()
        started.await()
        try {
            settings.putString("quality", "current")
            settings.remove("obsolete")
        } finally {
            gate.complete(Unit)
        }
        settings.initCacheBlocking()
        assertEquals("current", settings.getCachedString("quality"))
        assertNull(settings.getCachedString("obsolete"))
        assertEquals(2, settings.getCachedInt("theme"))
        assertEquals(1, store.reads.get())
    }

    @Test(timeout = 10_000) fun temporaryReadFailureCanBeRetriedBeforeBuildingTheUi() {
        val store = Store(preferencesOf(intPreferencesKey("theme") to 3)) {
            if (it == 1) throw IOException("temporary")
        }
        val settings = settings(store)
        settings.initCache()
        settings.initCacheBlocking()
        assertEquals(3, settings.getCachedInt("theme"))
        assertEquals(2, store.reads.get())
    }

    @Test fun changesAfterStartupAreVisibleImmediatelyAndRemovalsStayAbsent() = runBlocking {
        val store = Store()
        val settings = settings(store)
        settings.initCacheBlocking()
        settings.putStringSetBlocking("favorites", setOf("saved"))
        settings.putIntBlocking("theme", 2)
        assertEquals(setOf("saved"), settings.getStringSet("favorites"))
        assertEquals(2, settings.getInt("theme"))
        settings.removeBlocking("favorites")
        assertTrue(settings.getStringSet("favorites").isEmpty())
        assertEquals(1, store.reads.get())
        assertEquals(2, store.value[intPreferencesKey("theme")])
    }
}
