package com.mytvb.core.common.time

import android.content.Context
import com.mytvb.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object TimeUtils {

    // 格式器和日历会在使用时修改内部状态。按线程复用，系统时区或语言变化后再重建。
    private val localFormats = ThreadLocal<Formats>()

    private class Formats(val zone: TimeZone, val locale: Locale) {
        private fun formatter(pattern: String, language: Locale = Locale.CHINA) =
            SimpleDateFormat(pattern, language).apply { timeZone = zone }

        val clock = formatter("HH:mm")
        val monthDayTime = formatter("MM-dd HH:mm")
        val monthDay = formatter("MM-dd")
        val date = formatter("yyyy-MM-dd")
        val full = formatter("yyyy-MM-dd HH:mm", locale)
        private val calendar = Calendar.getInstance(zone, Locale.CHINA)

        fun year(ms: Long): Int {
            calendar.timeInMillis = ms
            return calendar.get(Calendar.YEAR)
        }

        // 分别用两个时刻的本地偏移量。跨年和夏令时切换时，相邻自然日仍只差一天。
        fun day(ms: Long) = (ms + zone.getOffset(ms)).floorDiv(86_400_000L)
    }

    private fun formats(): Formats {
        val zone = TimeZone.getDefault()
        val locale = Locale.getDefault()
        val current = localFormats.get()
        if (current != null && current.zone == zone && current.locale == locale) return current
        return Formats(zone, locale).also(localFormats::set)
    }

    fun formatTime(timestamp: Long): String =
        if (timestamp > 0) formats().full.format(Date(timestamp * 1000)) else ""

    fun formatPubDate(timestamp: Long): String =
        if (timestamp > 0) formats().date.format(Date(timestamp * 1000)) else ""

    fun formatRelativeTime(timestamp: Long): String =
        relativeTime(timestamp, System.currentTimeMillis() / 1000, null)

    fun formatRelativeTime(context: Context, timestamp: Long): String =
        relativeTime(timestamp, System.currentTimeMillis() / 1000, context)

    internal fun relativeTime(timestamp: Long, now: Long, context: Context?): String {
        if (timestamp <= 0) return ""
        val diff = now - timestamp
        return when {
            diff < 0 -> formats().monthDay.format(Date(timestamp * 1000))
            diff < 60 -> context?.getString(R.string.core_time_just_now) ?: "刚刚"
            diff < 3600 -> context?.getString(R.string.core_time_minutes_ago_format, diff / 60)
                ?: "${diff / 60}分钟前"
            diff < 86400 -> context?.getString(R.string.core_time_hours_ago_format, diff / 3600)
                ?: "${diff / 3600}小时前"
            diff < 86400 * 4 -> context?.getString(R.string.core_time_days_ago_format, diff / 86400)
                ?: "${diff / 86400}天前"
            else -> {
                val target = Date(timestamp * 1000)
                val f = formats()
                if (f.year(target.time) == f.year(now * 1000)) f.monthDay.format(target)
                else f.date.format(target)
            }
        }
    }

    fun formatHistoryViewTime(timestamp: Long): String =
        historyTime(timestamp, System.currentTimeMillis(), null)

    fun formatHistoryViewTime(context: Context, timestamp: Long): String =
        historyTime(timestamp, System.currentTimeMillis(), context)

    internal fun historyTime(timestamp: Long, nowMs: Long, context: Context?): String {
        if (timestamp <= 0L) return ""
        val target = Date(timestamp * 1000)
        val f = formats()
        val days = f.day(nowMs) - f.day(target.time)
        if (days !in 0L..2L) {
            return if (f.year(target.time) == f.year(nowMs)) f.monthDayTime.format(target)
            else f.date.format(target)
        }
        val time = f.clock.format(target)
        return when (days) {
            0L -> context?.getString(R.string.core_time_today_time_format, time) ?: "今天 $time"
            1L -> context?.getString(R.string.core_time_yesterday_time_format, time) ?: "昨天 $time"
            else -> context?.getString(R.string.core_time_day_before_time_format, time) ?: "前天 $time"
        }
    }
}
