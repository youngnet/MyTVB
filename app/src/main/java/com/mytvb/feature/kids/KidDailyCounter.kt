package com.mytvb.feature.kids

import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.feature.settings.KEY_REST_TIME_LIMIT
import com.mytvb.feature.settings.KEY_WATCH_TIME_LIMIT
import java.util.Calendar
import java.util.TimeZone

internal data class KidDailyPolicy(val limitMinutes: Int, val countAll: Boolean = false) {
    val limitMs get() = limitMinutes.toLong() * 60_000L

    fun save(settings: AppSettingsDataStore) {
        if (settings.getCachedInt(LIMIT, -1) != limitMinutes) settings.putIntBlocking(LIMIT, limitMinutes)
        if (settings.getCachedBoolean(COUNT_ALL) != countAll) settings.putBooleanBlocking(COUNT_ALL, countAll)
    }

    companion object {
        private const val LIMIT = "kid_daily_limit_min"
        private const val COUNT_ALL = "kid_daily_count_all"

        fun read(settings: AppSettingsDataStore): KidDailyPolicy {
            var minutes = settings.getCachedInt(LIMIT, -1)
            if (minutes < 0) {
                // 升级时仅继承未配休息时长的单独观看上限。此后两套规则相互独立。
                val watch = settings.getCachedString(KEY_WATCH_TIME_LIMIT)?.trim()?.toIntOrNull() ?: 0
                val rest = settings.getCachedString(KEY_REST_TIME_LIMIT)?.trim()?.toIntOrNull() ?: 0
                minutes = if (watch > 0 && rest <= 0) watch else 0
                settings.putIntBlocking(LIMIT, minutes)
            }
            return KidDailyPolicy(minutes, settings.getCachedBoolean(COUNT_ALL))
        }
    }
}

internal enum class KidTimePhase { CLOSED, BACKGROUND, IDLE, PLAYING }

internal data class KidDailyUsage(
    val day: Long,
    val usedMs: Long = 0L,
    val unlocked: Boolean = false,
    // 授权只对当前本地日期有效，额度则要超过已结算过的最晚日期才刷新。
    val latestDay: Long = day
)

/** 同一时刻只结算一个状态，预览和正片之间切换也不会重复扣时。 */
internal class KidDailyCounter(
    private val policy: KidDailyPolicy,
    initial: KidDailyUsage? = null
) {
    private var usage = initial ?: KidDailyUsage(Long.MIN_VALUE)
    private var lastElapsed = 0L
    var phase = KidTimePhase.CLOSED
        private set

    val blocked get() = policy.limitMs > 0 && !usage.unlocked && usage.usedMs >= policy.limitMs
    val counting get() = policy.limitMs > 0 && !usage.unlocked && !blocked &&
        (phase == KidTimePhase.PLAYING || policy.countAll && phase != KidTimePhase.CLOSED)
    val remainingMs get() = (policy.limitMs - usage.usedMs).coerceAtLeast(0)

    fun sample(
        wallMs: Long, elapsedMs: Long, phase: KidTimePhase,
        zone: TimeZone = TimeZone.getDefault()
    ): KidDailyUsage {
        // 墙钟只用于确定当地日期和跨日边界。当天内的结算使用单调时钟。
        val day = (wallMs + zone.getOffset(wallMs)) / 86_400_000L
        var delta = (elapsedMs - lastElapsed).coerceAtLeast(0L)
        if (day > usage.latestDay) {
            if (this.phase != KidTimePhase.CLOSED) {
                val midnight = Calendar.getInstance(zone).apply {
                    timeInMillis = wallMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                delta = minOf(delta, (wallMs - midnight.timeInMillis).coerceAtLeast(0L))
            }
            usage = KidDailyUsage(day)
        } else if (day != usage.day) {
            // 回拨日期或切换时区时保留已用时长，调回原日期也不能再领一次额度。
            usage = usage.copy(day = day, unlocked = false)
        }
        if (counting && delta > 0L) {
            usage = usage.copy(usedMs = usage.usedMs + minOf(delta, remainingMs))
        }
        this.phase = phase
        lastElapsed = elapsedMs
        return usage
    }

    fun unlockToday(): KidDailyUsage {
        if (blocked) usage = usage.copy(unlocked = true)
        return usage
    }
}
