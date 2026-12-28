package com.mytvb.feature.player.sleep

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 由播放页 ViewModel 持有，不保存视图、播放器或跨进程的截止时间。 */
internal class VideoSleepTimer(scope: CoroutineScope, now: () -> Long = SystemClock::elapsedRealtime) {
    private val pausedByTimer = MutableStateFlow(false)
    val paused = pausedByTimer.asStateFlow()
    val timer = SleepTimer(scope, now) { pausedByTimer.value = true }
    private var currentCid = 0L

    /** 仅真正切换分集才撤销本集定时，换画质、重连和页面重建不撤销。 */
    fun onMedia(cid: Long): Boolean {
        val changed = cid > 0 && currentCid > 0 && cid != currentCid
        if (cid > 0) currentCid = cid
        val cancelled = changed && timer.atEpisodeEnd
        if (cancelled) timer.cancel()
        timer.expireIfDue()
        return cancelled
    }

    fun onEnded(): Boolean {
        timer.onEpisodeEnded()
        return pausedByTimer.value
    }

    fun allowAutomaticPlay(): Boolean {
        timer.expireIfDue()
        return !pausedByTimer.value
    }

    /** 定时到期后，手动播放可解除暂停。迟到的恢复、换源和连播必须经过上面的判断。 */
    fun onPlayRequested() {
        if (!timer.expireIfDue()) pausedByTimer.value = false
    }

    fun reset() {
        timer.cancel()
        pausedByTimer.value = false
        currentCid = 0L
    }
}
