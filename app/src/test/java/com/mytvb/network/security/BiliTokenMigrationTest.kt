package com.mytvb.network.security

import android.content.SharedPreferences
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class BiliTokenMigrationTest {
    private val target = mock(SharedPreferences::class.java)
    private val migration = BiliTokenMigration(target)
    private val token = stringPreferencesKey("app_access_token")
    private val refresh = stringPreferencesKey("app_refresh_token")
    private val web = stringPreferencesKey("bili_refresh_token")
    private val expiry = longPreferencesKey("app_token_expires_at")
    private val preference = stringPreferencesKey("language")
    private val old = preferencesOf(token to "encrypted", refresh to "refresh", web to "web",
        expiry to 42L, preference to "en")

    @Test fun onlyRemoveSecretsAfterCommit() = runTest {
        val editor = mock(SharedPreferences.Editor::class.java)
        `when`(target.edit()).thenReturn(editor)
        `when`(editor.commit()).thenReturn(false, true)
        assertTrue(migration.shouldMigrate(old))
        assertEquals(old, migration.migrate(old))
        val result = migration.migrate(old)
        assertEquals(preferencesOf(preference to "en"), result)
        assertFalse(migration.shouldMigrate(result))
        verify(editor, times(2)).putString(token.name, "encrypted")
        verify(editor, times(2)).putString(refresh.name, "refresh")
        verify(editor, times(2)).putString(web.name, "web")
        verify(editor, times(2)).putLong(expiry.name, 42L)
    }

    @Test fun interruptedCleanupDoesNotRestoreAnOldLogin() = runTest {
        `when`(target.getBoolean("migrated", false)).thenReturn(true)
        assertEquals(preferencesOf(preference to "en"), migration.migrate(old))
        verify(target, never()).edit()
    }
}
