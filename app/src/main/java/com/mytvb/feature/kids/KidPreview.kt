package com.mytvb.feature.kids

import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.mytvb.core.common.content.TeenModeTimer
import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.log.DeviceProfile
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.databinding.ActivityKidBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 仅在发现列表停留时预览当前卡片。全屏点播前释放解码器，低配电视不用同时跑两路。 */
@OptIn(UnstableApi::class)
internal class KidPreview(
    private val views: ActivityKidBinding,
    private val repository: KidFeedRepository,
    private val scope: CoroutineScope
) {
    private var job: Job? = null
    private var player: ExoPlayer? = null
    val playing get() = player?.isPlaying == true

    private fun canPreview(card: KidCard) = views.grid.hasWindowFocus() && views.grid.hasFocus() &&
        views.previewBox.isShown && repository.canPlay(card)

    fun show(card: KidCard, focused: Boolean) {
        stop()
        views.previewTitle.text = card.title
        ImageLoader.loadWideBanner(views.previewCover, card.cover)
        if (!focused) return
        job = scope.launch {
            delay(650)
            if (!canPreview(card)) return@launch
            catchingRequest {
                val source = repository.mediaSource(card, null)
                if (!canPreview(card)) return@launch
                val exo = createKidPlayer(views.root.context)
                AppLog.i("KidPreview", "player_state preview=created")
                DeviceProfile.player(DeviceProfile.Player.PREVIEW, created = true)
                player = exo
                views.preview.player = exo
                exo.volume = 0f
                exo.addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() {
                        if (player !== exo) return
                        views.previewCover.visibility = View.INVISIBLE
                        AppLog.i("KidPreview", "first frame rendered")
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (player !== exo) return
                        if (isPlaying) TeenModeTimer.onPlayStart() else TeenModeTimer.onPlayStop()
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (player !== exo) return
                        AppLog.w("KidPreview", "preview failed: ${error.errorCodeName}")
                        stop()
                    }
                })
                exo.setMediaSource(source)
                exo.prepare()
                exo.play()
            }.onFailure {
                AppLog.w("KidPreview", "preview unavailable: ${it.javaClass.simpleName}")
                stop()
            }
        }
    }

    fun stop() {
        job?.cancel()
        // TextureView 必须先可见才能创建渲染表面，首帧到达前用上层封面遮挡。
        views.previewCover.visibility = View.VISIBLE
        val old = player ?: return
        player = null
        TeenModeTimer.onPlayStop()
        views.preview.player = null
        old.release()
        AppLog.i("KidPreview", "player_state preview=released")
        DeviceProfile.player(DeviceProfile.Player.PREVIEW, created = false)
    }
}
