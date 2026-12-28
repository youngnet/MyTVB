package com.mytvb.core.common.format

import java.text.DecimalFormat
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class NumberUtilsTest {
    private val saved = Locale.getDefault()

    @After fun restoreLocale() {
        Locale.setDefault(saved)
    }

    private fun original(seconds: Long, locale: Locale): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) String.format(locale, "%02d:%02d:%02d", h, m, s)
        else String.format(locale, "%02d:%02d", m, s)
    }

    @Test fun allFiftyThousandProfiledPositionsHaveIdenticalText() {
        Locale.setDefault(Locale.CHINA)
        repeat(50_000) { i ->
            assertEquals(original(i.toLong(), Locale.CHINA), NumberUtils.formatDuration(i.toLong()))
        }
    }

    @Test fun boundariesRemainCompatibleWhenDefaultDigitsChange() {
        val times = listOf(Long.MIN_VALUE, -3_661L, -1L, 0L, 1L, 59L, 60L, 61L, 3599L, 3600L,
            359_999L, 360_000L, 360_001L, Long.MAX_VALUE)
        for (locale in listOf(Locale.US, Locale.TAIWAN, Locale.forLanguageTag("ar-EG"),
            Locale.forLanguageTag("en-u-nu-arab"), Locale.CHINA)) {
            Locale.setDefault(locale)
            for (time in times) {
                assertEquals(original(time, locale), NumberUtils.formatDuration(time))
                assertEquals(if (time < 0) "00:00" else original(time / 1000, locale), NumberUtils.formatTimeMs(time))
            }
            for (value in listOf(Int.MIN_VALUE, 0, 9, 10_001, Int.MAX_VALUE)) {
                assertEquals(String.format(locale, "%d", value), NumberUtils.formatInteger(value))
            }
        }
    }

    @Test fun compactCountsAndGroupingSurviveLocaleChanges() {
        for (locale in listOf(Locale.CHINA, Locale.GERMANY, Locale.US)) {
            Locale.setDefault(locale)
            val counts = listOf(0L, 999L, 1_000L, 9_999L, 10_000L, 123_456L, 99_999_999L, 100_000_000L)
            for (count in counts) {
                val expected = when {
                    count >= 100_000_000L -> DecimalFormat("#.#亿").format(count / 100_000_000.0)
                    count >= 10_000L -> DecimalFormat("#.#万").format(count / 10_000.0)
                    else -> DecimalFormat("#,###").format(count)
                }
                assertEquals(expected, NumberUtils.formatCount(count))
            }
        }
    }

    @Test fun simultaneousListFormattingIsIsolated() {
        Locale.setDefault(Locale.US)
        val pool = Executors.newFixedThreadPool(6)
        try {
            val tasks = (1..12).map { n ->
                Callable {
                    repeat(200) {
                        assertEquals("${n}万", NumberUtils.formatCount(n * 10_000L))
                        assertEquals("${n}亿", NumberUtils.formatCount(n * 100_000_000L))
                        val digit = n % 9 + 1
                        assertEquals("$digit,123", NumberUtils.formatCount(digit * 1_000L + 123L))
                    }
                }
            }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }
}
