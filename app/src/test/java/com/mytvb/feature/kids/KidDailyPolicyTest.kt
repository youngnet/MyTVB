package com.mytvb.feature.kids

import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.feature.settings.KEY_REST_TIME_LIMIT
import com.mytvb.feature.settings.KEY_WATCH_TIME_LIMIT
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class KidDailyPolicyTest {
    private val settings = mock(AppSettingsDataStore::class.java)
    private val values = mutableMapOf<String, Any>()

    init {
        `when`(settings.getCachedString(KEY_WATCH_TIME_LIMIT)).thenAnswer { values[KEY_WATCH_TIME_LIMIT] }
        `when`(settings.getCachedString(KEY_REST_TIME_LIMIT)).thenAnswer { values[KEY_REST_TIME_LIMIT] }
        `when`(settings.getCachedInt(anyString(), anyInt())).thenAnswer {
            values[it.getArgument<String>(0)] as? Int ?: it.getArgument<Int>(1)
        }
        `when`(settings.getCachedBoolean(anyString(), anyBoolean())).thenAnswer {
            values[it.getArgument<String>(0)] as? Boolean ?: it.getArgument<Boolean>(1)
        }
        doAnswer {
            values[it.getArgument<String>(0)] = it.getArgument<Int>(1)
            null
        }.`when`(settings).putIntBlocking(anyString(), anyInt())
        doAnswer {
            values[it.getArgument<String>(0)] = it.getArgument<Boolean>(1)
            null
        }.`when`(settings).putBooleanBlocking(anyString(), anyBoolean())
    }

    @Test fun aStandaloneWatchLimitIsMigratedOnlyOnce() {
        values[KEY_WATCH_TIME_LIMIT] = "60"
        assertEquals(KidDailyPolicy(60), KidDailyPolicy.read(settings))

        values[KEY_WATCH_TIME_LIMIT] = "30"
        assertEquals(KidDailyPolicy(60), KidDailyPolicy.read(settings))
        verify(settings).getCachedString(KEY_WATCH_TIME_LIMIT)
        verify(settings).putIntBlocking("kid_daily_limit_min", 60)
    }

    @Test fun aWatchAndRestScheduleDoesNotEnableADailyLimit() {
        values[KEY_WATCH_TIME_LIMIT] = "60"
        values[KEY_REST_TIME_LIMIT] = "10"
        assertEquals(KidDailyPolicy(0), KidDailyPolicy.read(settings))

        values[KEY_REST_TIME_LIMIT] = "0"
        assertEquals(KidDailyPolicy(0), KidDailyPolicy.read(settings))
        verify(settings).putIntBlocking("kid_daily_limit_min", 0)
    }

    @Test fun explicitlySavingUnlimitedPreventsRemigration() {
        values[KEY_WATCH_TIME_LIMIT] = "60"
        values[KEY_REST_TIME_LIMIT] = "0"
        assertEquals(KidDailyPolicy(60), KidDailyPolicy.read(settings))
        KidDailyPolicy(0).save(settings)

        assertEquals(KidDailyPolicy(0), KidDailyPolicy.read(settings))
        verify(settings).getCachedString(KEY_WATCH_TIME_LIMIT)
    }

    @Test fun changingCountingModePreservesTheSavedMinutesInBothDirections() {
        KidDailyPolicy(45).save(settings)
        KidDailyPolicy.read(settings).copy(countAll = true).save(settings)
        assertEquals(KidDailyPolicy(45, countAll = true), KidDailyPolicy.read(settings))

        KidDailyPolicy.read(settings).copy(countAll = false).save(settings)
        assertEquals(KidDailyPolicy(45), KidDailyPolicy.read(settings))
        verify(settings).putIntBlocking(anyString(), anyInt())
        verify(settings).putBooleanBlocking("kid_daily_count_all", true)
        verify(settings).putBooleanBlocking("kid_daily_count_all", false)
    }
}
