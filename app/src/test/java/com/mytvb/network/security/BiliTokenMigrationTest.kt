package com.mytvb.network.security

import androidx.datastore.preferences.core.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class BiliTokenMigrationTest {
    private val target = MemoryPrefs()
    private val migration = BiliTokenMigration(target)
    private val token = stringPreferencesKey("app_access_token")
    private val refresh = stringPreferencesKey("app_refresh_token")
    private val web = stringPreferencesKey("bili_refresh_token")
    private val expiry = longPreferencesKey("app_token_expires_at")
    private val preference = stringPreferencesKey("language")
    private val old = preferencesOf(token to "v1:encrypted", refresh to "v1:refresh", web to "v1:web",
        expiry to 42L, preference to "en")

    @Test fun onlyRemoveSecretsAfterCommit() = runTest {
        target.writable = false
        assertTrue(migration.shouldMigrate(old))
        assertEquals(old, migration.migrate(old))
        target.writable = true
        val result = migration.migrate(old)
        assertEquals(preferencesOf(preference to "en"), result)
        assertFalse(migration.shouldMigrate(result))
        assertEquals("v1:encrypted", target.store[token.name])
        assertEquals("v1:refresh", target.store[refresh.name])
        assertEquals("v1:web", target.store[web.name])
        assertEquals(42L, target.store[expiry.name])
    }

    @Test fun localPlaintextAndVoucherRequireSuccessfulEncryptionBeforeRemoval() = runTest {
        val voucher = stringPreferencesKey(BiliTokens.VOUCHER)
        val data = preferencesOf(token to "legacy", voucher to "proof",
            stringPreferencesKey(BiliTokens.VOUCHER_TIME) to "123")
        var available = false
        val upgrade = BiliTokenMigration(target, seal = { if (available) "v1:$it" else null },
            hasLocalCopy = { true })
        assertEquals(data, upgrade.migrate(data))
        assertTrue(target.store.isEmpty())
        available = true
        assertEquals(emptyPreferences(), upgrade.migrate(data))
        assertEquals("v1:legacy", target.store[token.name])
        assertEquals("v1:proof", target.store[voucher.name])
        assertEquals(123L, target.store[BiliTokens.VOUCHER_TIME])
    }

    @Test fun settingsAloneAreNotProofOfADeviceLogin() = runTest {
        val data = preferencesOf(token to "legacy", stringPreferencesKey(BiliTokens.VOUCHER) to "proof")
        assertEquals(emptyPreferences(), migration.migrate(data))
        assertFalse(target.contains(token.name))
        assertFalse(target.contains(BiliTokens.VOUCHER))
    }

    @Test fun interruptedCleanupDoesNotRestoreAnOldLogin() = runTest {
        target.store["migrated"] = true
        assertEquals(preferencesOf(preference to "en"), migration.migrate(old))
        assertEquals(0, target.commits)
    }
}
