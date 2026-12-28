package com.mytvb.core.navigation

import android.content.Context
import android.content.ContextWrapper
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.VideoModel
import com.mytvb.ui.activity.LivePlayerActivity
import com.mytvb.ui.activity.MainActivity
import com.mytvb.ui.activity.PlayerActivity
import com.mytvb.feature.detail.VideoDetailFragment
import com.mytvb.feature.series.SeriesDetailFragment
import com.mytvb.feature.player.PlaybackStartupTrace
import com.mytvb.feature.player.progress.PlaybackProgressStore
import com.mytvb.feature.player.settings.PlayerSettingsStore
import com.mytvb.feature.player.settings.ResumePlaybackMode
import com.mytvb.core.common.ext.isOpenDetailFirstEnabled
import com.mytvb.core.common.ext.toast
import com.mytvb.core.common.log.AppLog

object VideoRouteNavigator {

    private const val TAG = "VideoRouteNav"

    fun openVideo(
        context: Context,
        video: VideoModel,
        playQueue: List<VideoModel> = emptyList(),
        seekPositionMs: Long = 0L,
        startEpisodeIndex: Int = -1,
        forcePlayer: Boolean = false,
        // 稿件级入口（首页卡片、详情页顶部播放）默认续播上次观看的分P；
        // 用户明确点选某一 P 的入口（详情页分P列表）传 false，保留点击意图。
        preferLastWatchedPage: Boolean = true
    ) {
        if (com.mytvb.feature.kids.KidMode.active(context)) return
        val traceId = PlaybackStartupTrace.newTraceId()
        val traceStartElapsedMs = PlaybackStartupTrace.nowMs()
        PlaybackStartupTrace.log(
            traceId = traceId,
            startElapsedMs = traceStartElapsedMs,
            step = "card_click"
        )
        AppLog.d(TAG, "openVideo: bvid=${video.bvid}, aid=${video.aid}, title=${video.title}, forcePlayer=$forcePlayer")
        // 青少年模式：休息期间拦截视频入口
        com.mytvb.core.common.content.TeenModeTimer.consumeBlockReason()?.let {
            context.toast(it)
            return
        }
        if (!video.hasPlaybackIdentity) {
            AppLog.w(TAG, "openVideo blocked: missing playback identity, title=${video.title}, cid=${video.cid}")
            context.toast("当前卡片数据不完整，暂时无法播放")
            return
        }
        if (!forcePlayer && shouldOpenVideoDetailFirst(video)) {
            val hostActivity = findMainActivityHost(context)
            AppLog.d(TAG, "openVideo: detailFirst=true, host=$hostActivity")
            if (hostActivity != null) {
                // PGC（番剧/影视）条目必须走番剧详情页：UGC 详情页用 x/web-interface
                // 接口加载，番剧单集返回的数据没有 ugcSeason，选集/预告/花絮整个
                // 不显示（v2.1.14 反馈：历史页点进看过的番剧下方空白）。历史条目的
                // seasonId 由 uri(/bangumi/play/ssXXXX) 解析、epId=history.epid。
                // 但 isPgc 不可单独作判据：view 接口的 related/推荐卡片对普通 UGC
                // 视频也下发 season_type=1 + sid，playbackSeasonId 会非零（issue#119
                // 「点推荐视频啥都木有」），误走番剧路由后 getSeriesDetail 返回 -404。
                // 只认显式集 id、番剧 uri、goto=pgc 三种番剧特征。
                if (hasSeriesDetail(video)) {
                    AppLog.d(TAG, "openVideo: pgc route seasonId=${video.playbackSeasonId} epId=${video.playbackEpId}" +
                        " goto=${video.goto} sid=${video.sid} epid=${video.epid} seasonType=${video.seasonType}" +
                        " isOgv=${video.isOgv} redirect=${video.redirectUrl.take(60)}")
                    hostActivity.openInHostContainer(
                        SeriesDetailFragment.newInstance(
                            seasonId = video.playbackSeasonId,
                            epId = video.playbackEpId
                        )
                    )
                    return
                }
                hostActivity.openInHostContainer(VideoDetailFragment.newInstance(video, playQueue))
                return
            }
        }
        AppLog.d(TAG, "openVideo: starting PlayerActivity")
        PlaybackStartupTrace.log(traceId, traceStartElapsedMs, "play_confirm")
        val target = resolvePlaybackTarget(
            video, seekPositionMs,
            resumeEnabled = seekPositionMs <= 0L &&
                PlayerSettingsStore.load(context).resumeMode != ResumePlaybackMode.OFF,
            preferLastWatchedPage = preferLastWatchedPage
        )
        PlayerActivity.start(
            context = context,
            video = target.video,
            seekPositionMs = target.seekPositionMs,
            playQueue = playQueue,
            startEpisodeIndex = startEpisodeIndex,
            startupTraceId = traceId,
            startupTraceStartElapsedMs = traceStartElapsedMs
        )
    }

    internal data class PlaybackTarget(val video: VideoModel, val seekPositionMs: Long)

    /** 历史记录和明确点选的分 P 优先。稿件级卡片切换到本地上次分 P 时，不能沿用原时间。 */
    internal fun resolvePlaybackTarget(
        video: VideoModel,
        seekPositionMs: Long,
        resumeEnabled: Boolean,
        preferLastWatchedPage: Boolean,
        lastWatchedCid: (String) -> Long = PlaybackProgressStore::getLastWatchedCid
    ): PlaybackTarget {
        val canUseLastPage = preferLastWatchedPage && seekPositionMs <= 0L &&
            !video.hasHistoryPage &&
            video.bvid.isNotBlank() && !hasSeriesIdentity(video)
        val lastCid = if (canUseLastPage) lastWatchedCid(video.bvid) else 0L
        val target = if (lastCid > 0L && lastCid != video.cid) {
            video.copy(cid = lastCid, historyProgress = 0L)
        } else video
        val position = when {
            seekPositionMs > 0L -> seekPositionMs
            resumeEnabled && target.historyProgress in 1..Long.MAX_VALUE / 1000L -> target.historyProgress * 1000L
            else -> 0L
        }
        return PlaybackTarget(target, position)
    }

    /**
     * 显式打开视频详情页（标签/简介/互动数据），不受“显示视频详情页”设置开关限制，
     * 供长按菜单等用户明确表达意图的入口使用。
     */
    fun openVideoDetail(
        context: Context,
        video: VideoModel,
        playQueue: List<VideoModel> = emptyList()
    ): Boolean {
        if (com.mytvb.feature.kids.KidMode.active(context)) return false
        val hostActivity = findMainActivityHost(context)
        if (hostActivity != null) {
            hostActivity.openInHostContainer(VideoDetailFragment.newInstance(video, playQueue))
            return true
        }
        // 播放器等独立 Activity 宿主拿不到主页容器：带参拉起主页直达详情
        // （CLEAR_TOP 复用栈底主页并替换其上的播放器）。此入口语义是「看详情」，
        // 失败也不能兜底成播放。
        return MainActivity.startWithVideoDetail(context, video)
    }

    fun openHistory(
        context: Context,
        historyVideo: HistoryVideoModel,
        playQueue: List<VideoModel> = emptyList(),
        forcePlayer: Boolean = false
    ) {
        resolveLiveRoomId(historyVideo)?.let { roomId ->
            LivePlayerActivity.start(context, roomId)
            return
        }
        openVideo(
            context = context,
            video = historyVideo.toVideoModel(),
            playQueue = playQueue,
            forcePlayer = forcePlayer
        )
    }

    private fun shouldOpenVideoDetailFirst(video: VideoModel): Boolean {
        if (!isOpenDetailFirstEnabled()) {
            return false
        }
        if (video.isLive || video.roomId > 0L || video.historyBusiness == "live") {
            return false
        }
        return video.aid > 0L || video.bvid.isNotBlank()
    }

    /** 普通投稿也可能有 sid，需同时有显式番剧特征才能打开番剧详情。 */
    internal fun hasSeriesDetail(video: VideoModel): Boolean =
        video.playbackSeasonId > 0L && hasSeriesIdentity(video)

    private fun hasSeriesIdentity(video: VideoModel): Boolean =
        video.playbackEpId > 0L ||
            video.redirectUrl.contains("/bangumi/play/") ||
            video.goto.equals("pgc", ignoreCase = true)

    private fun resolveLiveRoomId(historyVideo: HistoryVideoModel): Long? {
        val history = historyVideo.history ?: return null
        if (history.business != "live") {
            return null
        }
        return history.oid.takeIf { it > 0L }
    }

    private fun findMainActivityHost(context: Context): MainActivity? {
        var current: Context? = context
        while (current != null) {
            when (current) {
                is MainActivity -> {
                    if (!current.isFinishing && !current.isDestroyed) {
                        return current
                    }
                    return null
                }
                is ContextWrapper -> current = current.baseContext
                else -> return null
            }
        }
        return null
    }
}
