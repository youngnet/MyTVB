package com.mytvb.core.common.time

import android.content.Context
import com.mytvb.R
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

class TimeUtilsTest {
    private val originalZone = TimeZone.getDefault()
    private val originalLocale = Locale.getDefault()

    @Before fun useUtc() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
    }

    @After fun restoreDefaults() {
        TimeZone.setDefault(originalZone)
        Locale.setDefault(originalLocale)
    }

    private fun seconds(iso: String) = Instant.parse(iso).epochSecond

    private fun history(iso: String, now: String, context: Context? = null) =
        TimeUtils.historyTime(seconds(iso), seconds(now) * 1000, context)

    @Test fun historyUsesCalendarDaysAcrossBothKindsOfNewYear() {
        for (year in 2023..2025) {
            val now = "${year + 1}-01-01T00:01:00Z"
            assertEquals("昨天 23:59", history("$year-12-31T23:59:00Z", now))
            assertEquals("前天 00:01", history("$year-12-30T00:01:00Z", now))
            assertEquals("$year-12-29", history("$year-12-29T23:59:00Z", now))
        }
        assertEquals("前天 16:30", history("2024-02-28T16:30:00Z", "2024-03-01T11:00:00Z"))
        assertEquals("02-27 16:30", history("2024-02-27T16:30:00Z", "2024-03-01T11:00:00Z"))
    }

    @Test fun translatedHistoryUsesSameDateAsClock() {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getString(R.string.core_time_yesterday_time_format, "23:59"))
            .thenReturn("Yesterday, 23:59")
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("Yesterday, 23:59", history("2024-12-31T15:59:00Z", "2024-12-31T16:01:00Z", context))
    }

    @Test fun shortSpringDayAndLongAutumnDayUseTheOffsetAtEachInstant() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        // 23 小时又 1 分钟跨到次日，24 小时又 30 分钟仍在同一天。
        assertEquals("昨天 00:00", history("2025-03-09T08:00:00Z", "2025-03-10T07:01:00Z"))
        assertEquals("今天 00:00", history("2025-11-02T07:00:00Z", "2025-11-03T07:30:00Z"))
        assertEquals("昨天 23:59", history("2025-03-09T07:59:00Z", "2025-03-09T10:00:00Z"))
    }

    @Test fun systemZoneAndLocaleChangesDoNotRequireRestart() {
        val t = seconds("2025-01-01T00:00:00Z")
        assertEquals("2025-01-01 00:00", TimeUtils.formatTime(t))
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        assertEquals("2024-12-31 16:00", TimeUtils.formatTime(t))
        assertEquals("2024-12-31", TimeUtils.formatPubDate(t))
        Locale.setDefault(Locale.forLanguageTag("ar-EG"))
        val expected = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            .format(java.util.Date(t * 1000))
        assertEquals(expected, TimeUtils.formatTime(t))
        assertEquals("2024-12-31", TimeUtils.formatPubDate(t))
    }

    @Test fun relativeAndPublishedDateRulesStayDistinct() {
        val now = seconds("2025-01-05T12:00:00Z")
        fun ago(delta: Long) = TimeUtils.relativeTime(now - delta, now, null)
        assertEquals("", TimeUtils.formatTime(0))
        assertEquals("", TimeUtils.formatHistoryViewTime(-1))
        assertEquals("", TimeUtils.formatRelativeTime(0))
        assertEquals("", TimeUtils.formatPubDate(-1))
        assertEquals("刚刚", ago(59))
        assertEquals("1分钟前", ago(60))
        assertEquals("1小时前", ago(3600))
        assertEquals("3天前", ago(86_400L * 4 - 1))
        assertEquals("01-01", ago(86_400L * 4))
        assertEquals("2024-12-31", ago(86_400L * 5))
        assertEquals("01-06", ago(-86_400L))
    }

    @Test fun concurrentCardBindingsDoNotShareMutableCalendars() {
        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = (1..12).map { hour ->
                Callable {
                    val hh = hour.toString().padStart(2, '0')
                    val iso = "2024-12-31T$hh:21:00Z"
                    repeat(100) {
                        assertEquals("2024-12-31 $hh:21", TimeUtils.formatTime(seconds(iso)))
                        assertEquals("昨天 $hh:21", history(iso, "2025-01-01T11:00:00Z"))
                    }
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }
}
