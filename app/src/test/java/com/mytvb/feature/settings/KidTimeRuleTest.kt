package com.mytvb.feature.settings

import android.content.Context
import com.mytvb.R
import com.mytvb.feature.kids.KidDailyPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class KidTimeRuleTest {
    @Test fun onlyPartialLimitsOfferTheMissingSetting() {
        assertNull(KidTimeRule(0, 0).missingTitle)
        assertNull(KidTimeRule(30, 10).missingTitle)
        assertEquals(R.string.watch_time_limit, KidTimeRule(0, 10).missingTitle)
        assertEquals(R.string.rest_time_limit, KidTimeRule(30, 0).missingTitle)
    }

    @Test fun dailyChoicesKeepTheOtherSettingAndAnyExistingMinuteValue() {
        val daily = KidDailyPolicy(45, countAll = true)
        val limits = daily.choicesFor(KEY_KID_DAILY_LIMIT)
        assertEquals(
            listOf(0, 1, 10, 20, 30, 40, 45, 50, 60, 70, 80, 90, 100, 110, 120, 150, 180, 240),
            limits.map { it.limitMinutes }
        )
        assertTrue(limits.all { it.countAll })
        assertEquals(listOf(KidDailyPolicy(45), daily), daily.choicesFor(KEY_KID_DAILY_MODE))
        assertEquals(1, KidDailyPolicy(0).choicesFor(KEY_KID_DAILY_LIMIT).count { it.limitMinutes == 0 })
    }

    @Test fun onlyAnActiveDailyLimitExplainsTheSelectedCountingMode() {
        assertNull(KidTimeRule(30, 10, KidDailyPolicy(0, countAll = true)).countingHint)
        assertEquals(R.string.kid_daily_playing_only_hint, KidTimeRule(0, 0, KidDailyPolicy(30)).countingHint)
        assertEquals(R.string.kid_daily_count_all_hint, KidTimeRule(30, 10, KidDailyPolicy(30, true)).countingHint)
    }

    @Test fun dailyLimitSurvivesMissingAndCompletedBreakSettings() {
        val context = mock(Context::class.java)
        `when`(context.getString(R.string.kid_daily_limit_on, 30)).thenReturn("daily=30")
        `when`(context.getString(R.string.kid_daily_break_off)).thenReturn("no breaks")
        `when`(context.getString(R.string.rest_time_limit)).thenReturn("rest")
        `when`(context.getString(R.string.kid_daily_break_partial, "rest")).thenReturn("missing rest")
        `when`(context.getString(R.string.kid_daily_break_on, 30, 10)).thenReturn("breaks=30/10")
        `when`(context.getString(R.string.kid_daily_playing_only_hint)).thenReturn("playback")
        `when`(context.getString(R.string.kid_explanation)).thenReturn("parent notice")
        val rule = KidTimeRule(30, 0, KidDailyPolicy(30))
        assertEquals("daily=30\nplayback\nmissing rest\nparent notice", rule.description(context))
        assertEquals("daily=30\nno breaks", rule.copy(watch = 0).summary(context))
        assertEquals("daily=30\nbreaks=30/10", rule.copy(rest = 10).summary(context))
    }
}
