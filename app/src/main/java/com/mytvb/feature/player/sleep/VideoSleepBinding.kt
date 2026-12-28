package com.mytvb.feature.player.sleep

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.feature.player.VideoPlayerAutoPlayController
import com.mytvb.feature.player.session.PlaybackService
import com.mytvb.feature.player.session.PlaybackSessionCoordinator
import com.mytvb.feature.player.view.MyPlayerView
import kotlinx.coroutines.launch

/** 两个点播入口共用。后台仍需执行暂停，直到宿主视图销毁才解除观察。 */
internal fun VideoSleepTimer.bind(
    owner: LifecycleOwner,
    player: Player,
    view: MyPlayerView,
    autoPlay: VideoPlayerAutoPlayController,
    cancelResume: () -> Unit
) {
    timer.claimPlayback()
    view.setSleepTimer(this)
    owner.lifecycleScope.launch {
        var restoreRepeat = false
        timer.state.collect { state ->
            if (state == SleepTimer.State.EpisodeEnd) {
                // 单集循环不会发出 ENDED。暂时关闭循环，并撤销片尾预排的下一集。
                restoreRepeat = player.repeatMode == Player.REPEAT_MODE_ONE
                if (restoreRepeat) {
                    player.repeatMode = Player.REPEAT_MODE_OFF
                    view.setRepeatMode(player.repeatMode)
                }
                if (autoPlay.hasPendingAction) autoPlay.hideNextPreview()
                if (player.playbackState == Player.STATE_ENDED) onEnded()
            } else if (restoreRepeat) {
                restoreRepeat = false
                player.repeatMode = Player.REPEAT_MODE_ONE
                view.setRepeatMode(player.repeatMode)
            }
            view.refreshSleepTimer()
        }
    }
    owner.lifecycleScope.launch {
        paused.collect { stopped ->
            if (!stopped) return@collect
            cancelResume()
            autoPlay.hideNextPreview()
            player.pause()
            if (PlaybackSessionCoordinator.isAttachedTo(player)) PlaybackService.stop(view.context)
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                if (!view.isSettingViewShowing()) view.showController()
                AppToast.show(view.context, R.string.sleep_timer_paused)
            }
        }
    }
}
