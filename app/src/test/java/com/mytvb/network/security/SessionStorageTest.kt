package com.mytvb.network.security

import androidx.datastore.preferences.core.*
import com.mytvb.core.common.settings.PortableSettings
import com.mytvb.network.cookie.CookieManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

@OptIn(ExperimentalCoroutinesApi::class)
class SessionStorageTest {
    private val jar = MemoryPrefs()
    private val tokens = MemoryPrefs()
    private val backup = MemoryPrefs()
    private var available = true
    private var cleaned = false
    private val seal: (String) -> String? = { if (available) "v1:" + it.reversed() else null }
    private val open: (String) -> String = { if (available) it.removePrefix("v1:").reversed() else "" }
    private val url = "https://api.bilibili.com/player".toHttpUrl()
    private val login = "SESSDATA=local; domain=bilibili.com; path=/; secure"
    private fun TestScope.restore(legacy: Set<String> = emptySet()) =
        CookieManager(this, seal, open).also { manager ->
            manager.restore(jar, backup, tokens, legacy) { cleaned = true }
        }

    @Test fun onlyPortablePreferencesCrossDevicesAndCleanupRunsOnce() = runTest {
        val portable = MemoryPrefs()
        val migration = PortableSettings(portable)
        val theme = intPreferencesKey("theme")
        val subtitle = stringPreferencesKey("subtitle_default_mode")
        val obsolete = stringPreferencesKey("danmaku_lite_engine")
        val data = preferencesOf(theme to 4, subtitle to "auto", obsolete to "开",
            stringPreferencesKey("parent_pin") to "1234", stringSetPreferencesKey("cookies") to setOf(login))
        val result = migration.migrate(data)
        assertFalse(migration.shouldMigrate(result))
        assertFalse(obsolete in result)
        assertEquals(setOf("theme", "subtitle_default_mode"), portable.store.keys)
        portable.store["malicious"] = "ignored"
        val restored = migration.migrate(emptyPreferences())
        assertEquals(4, restored[theme])
        assertEquals("auto", restored[subtitle])
        assertNull(restored[stringPreferencesKey("malicious")])
    }

    @Test fun hongguoMigratesLegacyAndIgnoresRollsAfterSwitchOrLogout() = runTest {
        val prefs = MemoryPrefs()
        prefs.store["device_id"] = "device"
        prefs.store["account_cookies"] = """{"sessionid":"first"}"""
        prefs.store["account_token"] = "token1"
        val session = com.mytvb.feature.hongguo.net.HongguoSession(prefs, EncryptedFields(prefs, seal, open, this))
        val first = session.auth()
        assertEquals("first", first.cookies["sessionid"])
        assertEquals("token1", first.token)
        assertFalse(prefs.store.toString().contains("first"))
        assertFalse(prefs.store.toString().contains("token1"))
        val headers = okhttp3.Headers.Builder().add("X-Tt-Token", "T".repeat(100)).build()
        session.replaceAccount(mapOf("sessionid" to "second"), "token2")
        session.rollTokenFrom(headers, first.owner)
        assertEquals("token2", session.accountToken)
        val second = session.auth()
        session.rollTokenFrom(headers, second.owner)
        assertEquals("T".repeat(100), session.accountToken)
        available = false
        session.replaceAccount(mapOf("sessionid" to "third"), "token3")
        val third = session.auth()
        assertEquals("third", third.cookies["sessionid"])
        assertFalse(prefs.contains("account_token"))
        session.replaceAccount(emptyMap(), "")
        available = true
        session.rollTokenFrom(headers, third.owner)
        advanceUntilIdle()
        assertFalse(session.loggedIn)
        assertEquals("", session.accountToken)
        assertEquals(mapOf("device_id" to "device"), prefs.store)
    }

    @Test fun noPlaintextFallbackOrResurrectionFromOldRetries() = runTest {
        val fields = EncryptedFields(tokens, seal, open, this)
        available = false
        assertFalse(fields.save("refresh", mapOf("refresh" to "old")))
        assertEquals("old", fields.read("refresh"))
        assertTrue(tokens.store.isEmpty())
        available = true
        assertTrue(fields.save("pair", mapOf("access" to "new", "refresh" to "new")))
        advanceUntilIdle()
        assertEquals("new", fields.read("refresh"))
        available = false
        assertFalse(fields.save("pair", mapOf("access" to "temp")))
        assertEquals("v1:wen", tokens.store["access"])
        fields.cancelPending()
        available = true
        advanceUntilIdle()
        assertEquals("new", fields.read("access"))
    }

    @Test fun legacyPlaintextNeedsProofOnThisDeviceAndCannotOverrideNewLogin() = runTest {
        assertFalse(restore(setOf(login)).hasSessionCookie())
        val device = MemoryPrefs()
        backup.store["protected_cookie_backup"] = setOf(login)
        val manager = CookieManager(this, seal, open)
        manager.restore(device, backup, tokens, setOf(login)) { cleaned = true }
        runCurrent()
        assertTrue(cleaned)
        assertTrue(backup.store.isEmpty())
        assertTrue(manager.hasSessionCookie())
        assertFalse(device.store.toString().contains("local"))
        manager.saveCookies(listOf(login.replace("local", "latest")))
        val restarted = CookieManager(this, seal, open)
        restarted.restore(device, backup, tokens, setOf(login)) {}
        assertEquals("latest", restarted.getCookieValue("SESSDATA"))
    }

    @Test fun failureLeavesSourceIntactUntilVerifiedAndRetriesWhenKeyReturns() = runTest {
        backup.store["protected_cookie_backup"] = setOf(login)
        available = false
        val manager = restore(setOf(login))
        assertTrue(manager.hasSessionCookie())
        assertFalse(manager.isPersisted())
        assertFalse(cleaned)
        assertTrue(jar.store.isEmpty())
        assertTrue(backup.store.isNotEmpty())
        available = true
        advanceUntilIdle()
        assertTrue(manager.isPersisted())
        available = false
        val restart = restore(setOf(login))
        assertFalse(restart.hasSessionCookie())
        available = true
        advanceUntilIdle()
        assertTrue(restart.hasSessionCookie())
        assertTrue(backup.store.isEmpty())
        assertTrue(cleaned)
    }

    @Test fun webPlayerKeepsResponseCookiesInMemoryWithoutSessionStorage() = runTest {
        val manager = CookieManager(this, seal, open)
        val page = "https://tv.cctv.com/video/".toHttpUrl()
        val cookie = Cookie.Builder().name("HMF_CI").value("first").path("/")
            .hostOnlyDomain(page.host).build()
        manager.saveFromResponse(page, listOf(cookie))
        advanceUntilIdle()
        assertEquals(listOf(cookie), manager.loadForRequest(page))
        assertTrue(manager.loadForRequest(url).isEmpty())
        assertFalse(manager.isPersisted())
        manager.clearCookies()
        assertTrue(manager.loadForRequest(page).isEmpty())
    }

    @Test fun memoryOnlyCookiesDoNotOverwriteSessionWhenStorageBecomesReady() = runTest {
        restore().saveCookies(listOf(login))
        val writes = jar.commits
        val manager = CookieManager(this, seal, open)
        manager.saveCookies(listOf(login.replace("local", "temporary")))
        assertEquals("temporary", manager.getCookieValue("SESSDATA"))
        assertFalse(manager.isPersisted())
        manager.restore(jar, backup, tokens, emptySet()) {}
        advanceUntilIdle()
        assertEquals("local", manager.getCookieValue("SESSDATA"))
        assertTrue(manager.isPersisted())
        assertEquals(writes, jar.commits)
    }

    @Test fun oneHundredIdenticalResponsesDoNotWriteAndOrdinaryUpdatesCoalesce() = runTest {
        val manager = restore()
        val cookie = Cookie.Builder().name("test").value("1").path("/player").secure()
            .hostOnlyDomain(url.host).httpOnly().build()
        manager.saveFromResponse(url, listOf(cookie))
        repeat(100) { manager.saveFromResponse(url, listOf(cookie)) }
        assertEquals(0, jar.commits)
        advanceUntilIdle()
        assertEquals(1, jar.commits)
        repeat(100) { manager.saveFromResponse(url, listOf(cookie)) }
        advanceUntilIdle()
        assertEquals(1, jar.commits)
        val restarted = restore()
        assertEquals(listOf(cookie), restarted.loadForRequest(url))
        assertTrue(restarted.loadForRequest("http://api.bilibili.com/player".toHttpUrl()).isEmpty())
        assertTrue(restarted.loadForRequest("https://sub.api.bilibili.com/player".toHttpUrl()).isEmpty())
        assertTrue(restarted.loadForRequest("https://api.bilibili.com/other".toHttpUrl()).isEmpty())
        repeat(10) { manager.saveCookies(listOf("test=$it; domain=api.bilibili.com; path=/player")) }
        advanceUntilIdle()
        assertEquals(2, jar.commits)
        assertEquals("9", restore().getCookieValue("test"))
    }

    @Test fun logoutCancelsTimersAndDiscardsResponsesFromPreviousAccount() = runTest {
        val manager = restore()
        manager.saveCookies(listOf(login))
        val previous = manager.loadForRequest(url)
        manager.saveCookies(listOf("test=abc; domain=bilibili.com"))
        val chain = Mockito.mock(Interceptor.Chain::class.java)
        val request = Request.Builder().url(url).build()
        Mockito.`when`(chain.request()).thenReturn(request)
        Mockito.`when`(chain.proceed(request)).thenAnswer {
            manager.clearCookies()
            manager.saveCookies(listOf(login.replace("local", "next")))
            manager.saveFromResponse(url, previous)
            Mockito.mock(Response::class.java)
        }
        manager.sessionGuard.intercept(chain)
        advanceUntilIdle()
        assertEquals("next", restore().getCookieValue("SESSDATA"))
        tokens.store[BiliTokens.LOGGED_OUT] = true
        backup.store["protected_cookie_backup"] = setOf(login)
        assertFalse(restore(setOf(login)).hasSessionCookie())
        assertFalse(jar.contains("cookie_jar"))
        assertTrue(backup.store.isEmpty())
    }
}
