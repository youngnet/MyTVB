package com.mytvb.feature.player.sleep

import android.app.Dialog
import android.content.Context
import com.mytvb.R
import com.mytvb.feature.player.view.PlayerChoiceDialog

/** 广播弹窗、视频设置子菜单共用同一组时长和取消操作。 */
internal object SleepTimerMenu {
    private val durations = listOf(15, 30, 45, 60, 90, 120)

    fun label(context: Context, timer: SleepTimer): String = when (timer.state.value) {
        SleepTimer.State.Off -> context.getString(R.string.off)
        SleepTimer.State.EpisodeEnd -> context.getString(R.string.sleep_timer_episode)
        is SleepTimer.State.Countdown -> context.getString(R.string.sleep_timer_remaining, timer.remainingMinutes)
    }

    fun options(context: Context, timer: SleepTimer, video: Boolean): List<String> = buildList {
        add(context.getString(if (timer.active) R.string.sleep_timer_cancel else R.string.off))
        durations.forEach { add(context.getString(R.string.setting_minutes_format, it)) }
        if (video) add(context.getString(R.string.sleep_timer_episode))
    }

    fun selected(timer: SleepTimer): Int = when (val state = timer.state.value) {
        SleepTimer.State.Off -> 0
        SleepTimer.State.EpisodeEnd -> durations.size + 1
        is SleepTimer.State.Countdown -> durations.indexOf(state.minutes) + 1
    }

    fun select(timer: SleepTimer, index: Int, video: Boolean) {
        when {
            index == 0 -> timer.cancel()
            index in 1..durations.size -> timer.start(durations[index - 1])
            video && index == durations.size + 1 -> timer.stopAfterEpisode()
        }
    }

    fun show(context: Context, timer: SleepTimer): Dialog? {
        timer.expireIfDue()
        val title = context.getString(R.string.sleep_timer)
        return PlayerChoiceDialog.show(
            context, if (timer.active) "$title · ${label(context, timer)}" else title,
            options(context, timer, video = false), selected(timer)
        ) { select(timer, it, video = false) }
    }
}
