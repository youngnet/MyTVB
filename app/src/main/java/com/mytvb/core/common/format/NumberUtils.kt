package com.mytvb.core.common.format

import android.content.Context
import com.mytvb.R
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object NumberUtils {

    // DecimalFormat 有可变状态。列表绑定和后台准备数据不能共用同一个实例。
    private class Formats(val locale: Locale) {
        private val symbols = DecimalFormatSymbols.getInstance(locale)
        val asciiDigits = symbols.zeroDigit == '0'
        val decimal by lazy(LazyThreadSafetyMode.NONE) { DecimalFormat("#.#", symbols) }
        val grouped by lazy(LazyThreadSafetyMode.NONE) { DecimalFormat("#,###", symbols) }
    }

    private val perThread = ThreadLocal<Formats>()

    private fun formats(): Formats {
        val locale = Locale.getDefault()
        val current = perThread.get()
        if (current != null && current.locale == locale) return current
        return Formats(locale).also(perThread::set)
    }

    /** 集号、排名、条数等不带分组符的整数。 */
    fun formatInteger(value: Int): String {
        val f = formats()
        return if (f.asciiDigits) value.toString() else String.format(f.locale, "%d", value)
    }

    fun formatCount(count: Long): String {
        val f = formats()
        return when {
            count >= 100000000 -> {
                f.decimal.format(count / 100000000.0) + "亿"
            }
            count >= 10000 -> {
                f.decimal.format(count / 10000.0) + "万"
            }
            else -> {
                f.grouped.format(count)
            }
        }
    }

    /** 多语言版本的 [formatCount]：中文万/亿分级，英文等千分位语言 K/M/B 分级（资源开关驱动）。 */
    fun formatCount(context: Context, count: Long): String {
        val f = formats()
        return if (context.resources.getBoolean(R.bool.count_scale_thousand)) {
            when {
                count >= 1_000_000_000L -> context.getString(
                    R.string.core_count_b_format,
                    f.decimal.format(count / 1_000_000_000.0)
                )
                count >= 1_000_000L -> context.getString(
                    R.string.core_count_m_format,
                    f.decimal.format(count / 1_000_000.0)
                )
                count >= 1_000L -> context.getString(
                    R.string.core_count_k_format,
                    f.decimal.format(count / 1_000.0)
                )
                else -> f.grouped.format(count)
            }
        } else {
            when {
                count >= 100000000 -> {
                    context.getString(
                        R.string.core_count_yi_format,
                        f.decimal.format(count / 100000000.0)
                    )
                }
                count >= 10000 -> {
                    context.getString(
                        R.string.core_count_wan_format,
                        f.decimal.format(count / 10000.0)
                    )
                }
                else -> {
                    f.grouped.format(count)
                }
            }
        }
    }

    fun formatDuration(seconds: Long): String {
        val hours = seconds / 3600
        val minutes = (seconds % 3600) / 60
        val secs = seconds % 60

        val f = formats()
        if (seconds < 0 || !f.asciiDigits) {
            return if (hours > 0) String.format(f.locale, "%02d:%02d:%02d", hours, minutes, secs)
            else String.format(f.locale, "%02d:%02d", minutes, secs)
        }
        // 列表中的每个时长和播放进度都走这里，常用数字无需逐次解析格式串。
        return buildString(if (hours > 0) 8 else 5) {
            if (hours > 0) {
                if (hours < 10) append('0')
                append(hours).append(':')
            }
            if (minutes < 10) append('0')
            append(minutes).append(':')
            if (secs < 10) append('0')
            append(secs)
        }
    }

    fun formatTimeMs(timeMs: Long): String {
        if (timeMs < 0) return "00:00"
        return formatDuration(timeMs / 1000)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.getDefault(), "%.1f MB", mb)
        return String.format(Locale.getDefault(), "%.2f GB", mb / 1024.0)
    }
}
