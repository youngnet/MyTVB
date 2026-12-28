package com.mytvb.feature.player.sleep

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 每个播放任务持有一份，所有操作均在主线程进行。暂停、后台和休眠都计入经过时间。 */
internal class SleepTimer(
    private val scope: CoroutineScope,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val onExpired: () -> Unit
) {
    sealed interface State {
        data object Off : State
        data object EpisodeEnd : State
        data class Countdown(val minutes: Int, val deadlineMs: Long) : State
    }

    private val current = MutableStateFlow<State>(State.Off)
    val state = current.asStateFlow()
    val active get() = current.value != State.Off
    val atEpisodeEnd get() = current.value == State.EpisodeEnd
    private var alarm: Job? = null

    val remainingMinutes: Int
        get() {
            val countdown = current.value as? State.Countdown ?: return 0
            return ((countdown.deadlineMs - now()).coerceAtLeast(0) + 59_999L).div(60_000L).toInt()
        }

    /** 新任务接管时取消旧任务。切集、换台和页面重建可以沿用同一个计时器。 */
    fun claimPlayback() {
        if (owner !== this) cancelActive()
    }

    fun start(minutes: Int) {
        require(minutes > 0)
        val countdown = State.Countdown(minutes, now() + minutes * 60_000L)
        replace(countdown)
        alarm = scope.launch {
            // delay 使用的时钟在深度休眠时可能暂停，唤醒、重连和恢复播放前也检查截止时间。
            while (current.value == countdown) {
                val remaining = countdown.deadlineMs - now()
                if (remaining <= 0L) {
                    expire()
                    break
                }
                delay(remaining)
            }
        }
    }

    fun stopAfterEpisode() = replace(State.EpisodeEnd)

    private fun replace(next: State) {
        claimPlayback()
        alarm?.cancel()
        alarm = null
        owner = this
        current.value = next
    }

    fun cancel() {
        alarm?.cancel()
        alarm = null
        if (owner === this) owner = null
        current.value = State.Off
    }

    fun expireIfDue(): Boolean {
        val countdown = current.value as? State.Countdown ?: return false
        if (now() < countdown.deadlineMs) return false
        expire()
        return true
    }

    fun onEpisodeEnded() {
        if (atEpisodeEnd) expire() else expireIfDue()
    }

    private fun expire() {
        cancel()
        onExpired()
    }

    companion object {
        private var owner: SleepTimer? = null
        fun cancelActive() { owner?.cancel() }
    }
}
