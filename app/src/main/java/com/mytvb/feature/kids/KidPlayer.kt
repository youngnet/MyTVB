package com.mytvb.feature.kids

import android.content.Context
import android.view.ViewGroup
import com.mytvb.feature.player.PlayerInstancePool
import androidx.annotation.OptIn
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.mytvb.R
import com.mytvb.core.common.content.TeenModeTimer
import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.log.DeviceProfile
import com.mytvb.core.ui.base.AppToast
import com.mytvb.databinding.FragmentVideoPlayerBinding
import com.mytvb.feature.player.PlaybackUiCoordinator
import com.mytvb.feature.player.SeasonEpisodeDialog
import com.mytvb.feature.player.SeekSession
import com.mytvb.feature.player.VideoPlayerAutoPlayController
import com.mytvb.feature.player.VideoPlayerViewModel.EpisodeCatalogSource
import com.mytvb.feature.player.VideoPlayerViewModel.PlayableEpisode
import com.mytvb.feature.player.settings.AfterPlayMode
import com.mytvb.feature.player.settings.PlayerSettingsStore
import com.mytvb.feature.player.showSeasonEpisodePanelDialog
import com.mytvb.feature.player.view.OnPlayerSettingChange
import com.mytvb.feature.player.view.OnVideoSettingChangeListener
import com.mytvb.model.video.quality.AudioQuality
import com.mytvb.model.video.quality.VideoCodecEnum
import com.mytvb.model.video.quality.VideoQuality
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 复用普通播放页的布局和操作控件。片源与下一集只取当前少儿会话，不启动普通推荐或后台服务。 */
@OptIn(UnstableApi::class)
internal class KidPlayer(
    private val host: KidActivity,
    private val container: ViewGroup,
    private val repository: KidFeedRepository,
    private val queue: KidPlaybackQueue,
    private val close: (Int) -> Unit
) {
    private val binding = FragmentVideoPlayerBinding.inflate(host.layoutInflater, container, false)
    private val view = binding.playerView
    private val exo = createKidPlayer(host)
    private var index = queue.start
    val currentCard get() = queue.items[index].card
    val isPlaying get() = exo.isPlaying
    private var loading: Job? = null
    private var picker: SeasonEpisodeDialog? = null
    private var released = false
    private var recorded = false
    private var currentEpisode: KidEpisode? = null
    private var streams: KidStreams? = null
    private var preferredQuality: Int? = null
    private var activeQuality: VideoQuality? = null
    private var switching: QualityChange? = null
    private data class QualityChange(val target: VideoQuality, val position: Long)

    private val autoPlay = VideoPlayerAutoPlayController(
        host, binding.viewNext, binding.imageViewNext, binding.textNext, binding.countdownView,
        canExecutePendingAction = { !released && exo.playbackState == Player.STATE_ENDED },
        onExecutePendingSession = { id ->
            val next = queue.autoNext(index)
            if (next != null && id == next.toString() && host.hasWindowFocus()) playAt(next)
            else close(0)
        }
    )

    fun start() {
        AppLog.i("KidPlayer", "player_state kids=created")
        DeviceProfile.player(DeviceProfile.Player.KIDS, created = true)
        container.addView(binding.root)
        container.isVisible = true
        val settings = PlayerSettingsStore.load(host)
        preferredQuality = settings.defaultVideoQualityId
        val coordinator = PlaybackUiCoordinator()
        view.setUiCoordinator(coordinator)
        view.seekSession = SeekSession(coordinator, { exo },
            seekPreviewRenderer = { pos, _ -> view.getController()?.beginSeekPreview(pos) },
            danmakuSync = {},
            holdSeekOverlayRenderer = view::showHoldSeekOverlay)
        exo.setAudioAttributes(AudioAttributes.DEFAULT, true)
        view.setPlayer(exo)
        view.setPlaySpeed(settings.defaultPlaybackSpeed)
        view.setSeekSecond(settings.fastSeekSeconds)
        view.setSimpleKeyPressEnabled(settings.simpleKeyPress)
        view.showHideFfRe(settings.showRewindFastForward)
        view.showAlwaysOnClock(settings.showAlwaysOnClock)
        view.showPlaybackRateIndicator(settings.showPlaybackRate)
        view.showHidePlaySpeedButton(true)
        view.showHideRepeatButton(true)
        view.showHideActionButton(false)
        view.showHideCommentButton(false)
        view.showHideRelatedButton(false)
        view.showHideDmSwitchButton(false)
        view.showHideScSwitchButton(false)
        view.showHideSubtitleButton(false)
        view.showHideLiveSettingButton(false)
        view.showHideRefreshButton(false)
        view.showHideLineButton(false)
        view.setShowHideOwnerInfo(false)
        view.showSettingButton(true)
        view.setOnPlayerSettingChange(object : OnPlayerSettingChange {
            override fun onVideoQualityChange(quality: VideoQuality) = switchQuality(quality)
            override fun onAudioQualityChange(quality: AudioQuality) = Unit
            override fun onVideoCodecChange(codec: VideoCodecEnum) = Unit
            override fun onPlaybackSpeedChange(speed: Float) = Unit
            override fun onSubtitleChange(position: Int) = Unit
            override fun onAspectRatioChange(ratio: Int) = Unit
        })
        view.showHideEpisodeButton(queue.items.size > 1)
        if (queue.items.size > 1) view.onEpisodePanelRequestListener = ::showPicker
        view.setOnVideoSettingChangeListener(object : OnVideoSettingChangeListener {
            override fun onClose() = close(0)
            override fun onNext() = playAt(index + 1)
            override fun onPrevious() = playAt(index - 1)
            override fun onChooseEpisode() = showPicker()
            override fun onPlaybackSpeedClick() = view.showPlaybackSpeedSettingView()
            override fun onRepeat() {
                exo.repeatMode = if (exo.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
                view.setRepeatMode(exo.repeatMode)
            }
        })
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (released) return
                if (isPlaying && !recorded) {
                    repository.record(currentCard, currentEpisode)
                    recorded = true
                }
                view.keepScreenOn = isPlaying
                if (isPlaying) TeenModeTimer.onPlayStart() else TeenModeTimer.onPlayStop()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (released) return
                if (state == Player.STATE_READY) {
                    switching?.let { change ->
                        switching = null
                        activeQuality = change.target
                        preferredQuality = change.target.id
                        view.selectQuality(change.target)
                        view.hideQualitySwitchingHint()
                        AppLog.i("KidPlayer", "quality ready=${change.target.id} position=${exo.currentPosition} play=${exo.playWhenReady}")
                    }
                }
                if (state != Player.STATE_ENDED) {
                    if (autoPlay.hasPendingAction) autoPlay.hideNextPreview()
                    return
                }
                val next = queue.autoNext(index)
                if (next == null || !repository.canPlay(currentCard) || !host.hasWindowFocus()) {
                    close(0)
                    return
                }
                autoPlay.queueNextSession(queue.items[next].title, currentCard.cover, next.toString())
            }

            override fun onPlayerError(error: PlaybackException) {
                if (released) return
                AppLog.w("KidPlayer", "playback failed: ${error.errorCodeName}")
                if (switching != null && restoreQuality()) return
                close(R.string.kid_play_failed)
            }
        })
        playAt(index)
    }

    private fun playAt(target: Int) {
        val item = queue.items.getOrNull(target) ?: return
        if (released || loading?.isActive == true) return
        if (!repository.canPlay(item.card)) return close(R.string.kid_play_failed)
        autoPlay.hideNextPreview()
        view.hideController()
        view.seekSession?.cancel()
        view.showHideSettingView(false)
        switching = null
        activeQuality = null
        streams = null
        view.cancelQualitySwitchingHint()
        view.setQualities(emptyList())
        exo.stop()
        index = target
        recorded = false
        view.setTitle(item.card.title)
        view.setSubTitle(item.episode?.title.orEmpty())
        val prev = target > 0
        val next = target < queue.items.lastIndex
        view.showHideNextPrevious(prev, next)
        view.setEpisodeNavigationEnabled(prev, next)
        view.setAfterPlayMode(if (queue.autoNext(index) == null) AfterPlayMode.NOTHING else AfterPlayMode.NEXT_EPISODE)
        view.requestFocus()
        binding.root.keepScreenOn = true
        loading = host.lifecycleScope.launch {
            catchingRequest {
                val episode = if (item.card.playlistEpisode > 0 && item.card.seasonId > 0) {
                    repository.episodes(item.card).single()
                } else item.episode
                val available = repository.playback(item.card, episode, preferredQuality)
                check(!released && repository.canPlay(item.card))
                val quality = available.qualities.kidInitialQuality(preferredQuality)
                val source = available.source(quality)
                streams = available
                activeQuality = quality
                currentEpisode = episode
                view.setQualities(available.qualities)
                view.selectQuality(quality)
                AppLog.i("KidPlayer", "qualities=${available.qualities.map { it.id }} current=${quality.id}")
                view.setSubTitle(episode?.title.orEmpty())
                view.prepareForPlaybackTransition()
                exo.setMediaSource(source)
                exo.prepare()
                exo.play()
            }.onFailure {
                AppLog.w("KidPlayer", "source failed: ${it.javaClass.simpleName}")
                close(if (it is KidFeedRepository.Restricted) R.string.kid_restricted else R.string.kid_play_failed)
            }
            binding.root.keepScreenOn = false
        }
    }

    private fun switchQuality(target: VideoQuality) {
        if (released) return
        val available = streams ?: return
        val current = activeQuality ?: return
        if (switching != null || target !in available.qualities || target == current ||
            exo.playbackState == Player.STATE_ENDED || !repository.canPlay(currentCard)) {
            view.selectQuality(switching?.target ?: current)
            return
        }
        val position = exo.currentPosition.coerceAtLeast(0L)
        switching = QualityChange(target, position)
        view.showQualitySwitchingHint(target.displayName(host))
        AppLog.i("KidPlayer", "quality ${current.id}->${target.id} position=$position play=${exo.playWhenReady}")
        try {
            replaceSource(available, target, position)
        } catch (error: Exception) {
            AppLog.w("KidPlayer", "switch failed: ${error.javaClass.simpleName}")
            if (!restoreQuality()) close(R.string.kid_play_failed)
        }
    }

    private fun replaceSource(available: KidStreams, quality: VideoQuality, position: Long) {
        val source = available.source(quality)
        view.prepareForPlaybackTransition(position)
        // 复用同一个播放器，不调用 play()，保持暂停、倍速和单集循环状态。
        exo.setMediaSource(source, position)
        exo.prepare()
    }

    private fun restoreQuality(): Boolean {
        val change = switching ?: return false
        switching = null
        view.cancelQualitySwitchingHint()
        val available = streams ?: return false
        val previous = activeQuality ?: return false
        if (!repository.canPlay(currentCard)) return false
        view.selectQuality(previous)
        AppToast.show(host, host.getString(R.string.live_error_switch_quality_failed))
        return runCatching { replaceSource(available, previous, change.position) }.isSuccess
    }

    private fun showPicker() {
        if (released || picker != null || loading?.isActive == true || queue.items.size < 2) return
        val resume = exo.playWhenReady
        exo.pause()
        autoPlay.hideNextPreview()
        view.hideController()
        val previous = index
        val entries = queue.items.map { (card, ep) ->
            PlayableEpisode(
                cid = ep?.cid ?: card.cid, title = ep?.title ?: card.title, cover = card.cover,
                aid = card.aid, epId = ep?.id ?: card.playlistEpisode, seasonId = card.seasonId,
                duration = card.seconds,
                source = if (card.seasonId > 0) EpisodeCatalogSource.PGC_EPISODES else EpisodeCatalogSource.PAGES
            )
        }
        picker = showSeasonEpisodePanelDialog(host, currentCard.title, entries, index,
            onPlayEpisode = { if (it != index) playAt(it) },
            onDismiss = {
                picker = null
                if (!released && index == previous && resume && repository.canPlay(currentCard)) exo.play()
            })
        if (picker == null && resume && !released && repository.canPlay(currentCard)) exo.play()
    }

    fun onBack(): Boolean {
        if (autoPlay.hasPendingAction) return false
        if (!view.isControllerPartiallyVisible()) return false
        view.hideController()
        return true
    }

    fun release() {
        released = true
        loading?.cancel()
        streams = null
        switching = null
        view.cancelQualitySwitchingHint()
        picker?.dismiss()
        autoPlay.hideNextPreview()
        TeenModeTimer.onPlayStop()
        view.keepScreenOn = false
        view.setPlayer(null)
        view.destroy()
        exo.release()
        AppLog.i("KidPlayer", "player_state kids=released")
        DeviceProfile.player(DeviceProfile.Player.KIDS, created = false)
        container.removeView(binding.root)
        container.isVisible = false
    }
}

// 只复用解码和缓冲配置，生命周期由少儿页面独占，不挂入主站复用池。
@OptIn(UnstableApi::class)
internal fun createKidPlayer(context: Context): ExoPlayer =
    ExoPlayer.Builder(context)
        .setRenderersFactory(PlayerInstancePool.createRenderersFactory(context))
        .setLoadControl(PlayerInstancePool.createLoadControl(context))
        .build()
