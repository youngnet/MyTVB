package com.mytvb.feature.kids

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/** 仅少儿页面持有，所有入口在主线程串行调用。只保存已用时间，不把关机间隔算进去。 */
internal class KidDailyTimer(
    private val prefs: SharedPreferences,
    val policy: KidDailyPolicy,
    private val wallMs: () -> Long = System::currentTimeMillis,
    private val elapsedMs: () -> Long = SystemClock::elapsedRealtime
) {
    constructor(context: Context, policy: KidDailyPolicy) :
        this(context.getSharedPreferences("kid_daily_usage", Context.MODE_PRIVATE), policy)

    private var saved = prefs.getLong("day", Long.MIN_VALUE).let { day ->
        KidDailyUsage(
            day = day,
            usedMs = prefs.getLong("used_ms", 0L),
            unlocked = prefs.getBoolean("unlocked", false),
            latestDay = prefs.getLong("latest_day", day)
        )
    }
    private val counter = KidDailyCounter(policy, saved)

    val nextCheckMs: Long get() = if (counter.counting) minOf(1_000L, counter.remainingMs) else 1_000L
    val counting get() = counter.counting
    val day get() = saved.day
    val dateRolledBack get() = saved.day < saved.latestDay

    /** 进入后台、暂停、退出和达限立即记账。连续计时定期保存，避免每帧或每次检查都写盘。 */
    fun update(phase: KidTimePhase = counter.phase): Boolean {
        val changed = phase != counter.phase
        val now = counter.sample(wallMs(), elapsedMs(), phase)
        if (policy.limitMinutes > 0 && (changed || now.day != saved.day || counter.blocked ||
                now.usedMs - saved.usedMs >= CHECKPOINT_MS)) {
            save(now)
        }
        return counter.blocked
    }

    fun allowsPlayback(): Boolean = counter.phase != KidTimePhase.CLOSED &&
        counter.phase != KidTimePhase.BACKGROUND && !update()

    fun playingChanged(playing: Boolean) {
        if (counter.phase == KidTimePhase.IDLE || counter.phase == KidTimePhase.PLAYING) {
            update(if (playing) KidTimePhase.PLAYING else KidTimePhase.IDLE)
        }
    }

    fun unlockToday(day: Long) {
        // 验证期间可能跨过午夜或调过日期，只认打开验证框当天的授权。
        if (update() && day == saved.day) save(counter.unlockToday())
    }

    private fun save(usage: KidDailyUsage) {
        if (usage == saved) return
        prefs.edit().putLong("day", usage.day).putLong("latest_day", usage.latestDay)
            .putLong("used_ms", usage.usedMs)
            .putBoolean("unlocked", usage.unlocked).apply()
        saved = usage
    }

    companion object {
        const val CHECKPOINT_MS = 5_000L
    }
}
