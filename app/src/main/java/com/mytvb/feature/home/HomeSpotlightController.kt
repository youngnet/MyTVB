package com.mytvb.feature.home

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.mytvb.R
import com.mytvb.core.common.content.ContentFilter
import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.ext.toast
import com.mytvb.core.navigation.VideoRouteNavigator
import com.mytvb.event.AppEventHub
import com.mytvb.feature.series.SeriesDetailFragment
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.NetworkSessionGateway
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.SessionState
import com.mytvb.repository.PersonalFeedPrewarmer
import com.mytvb.repository.VideoRepository
import com.mytvb.ui.activity.MainActivity
import com.mytvb.ui.activity.PlayerActivity
import com.mytvb.ui.dialog.VideoCardMenuDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** 与 HomeFragment 的视图同寿命。推荐内容始终来自已有的推荐网格。 */
internal class HomeSpotlightController(
    private val host: HomeFragment,
    private val activity: MainActivity
) : HomeSpotlightView.Actions, KoinComponent {
    private val session: NetworkSessionGateway by inject()
    private val feeds: PersonalFeedPrewarmer by inject()
    private val videos: VideoRepository by inject()
    private val events: AppEventHub by inject()
    private val owner = host.viewLifecycleOwner
    private val scope = owner.lifecycleScope
    val view = HomeSpotlightView(activity, this)
    private var recommendations = emptyList<VideoModel>()
    private var history = emptyList<VideoModel>()
    private var historyJob: Job? = null
    private var checkJob: Job? = null
    private var changeJob: Job? = null
    private var featured: VideoModel? = null
    private var added = false
    private var allowHistory = false
    private var account = RequestSessionScope.capture()
    val available get() = recommendations.isNotEmpty()

    init {
        scope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                launch {
                    session.sessionState.collect { state ->
                        syncAccount(state)
                        if (view.isShown && state.isLoggedIn) refreshPersonal()
                    }
                }
                launch {
                    events.events.collect { event ->
                        when (event) {
                            is AppEventHub.Event.VideoBlockedByMinorProtection -> {
                                history = history.filterNot {
                                    event.aid > 0 && it.aid == event.aid ||
                                        event.bvid.isNotBlank() && it.bvid == event.bvid
                                }
                                render()
                            }
                            is AppEventHub.Event.WatchLaterVideoRemoved ->
                                if (view.isShown) featured?.let(::featureChanged)
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    private fun syncAccount(state: SessionState) {
        if (RequestSessionScope.isCurrent(account) && state.isLoggedIn) return
        account = RequestSessionScope.capture()
        stopLoading()
        changeJob?.cancel()
        history = emptyList()
        added = false
        view.setAdded(false)
        render()
    }

    fun stopLoading() {
        historyJob?.cancel()
        checkJob?.cancel()
    }

    fun updateFeed(items: List<VideoModel>) {
        recommendations = items.filter { it.isSupportedHomeVideoCard }
        if (recommendations.isEmpty()) {
            featured = null
            stopLoading()
        }
        render()
    }

    fun configure(specs: List<HomeTabSpec>) {
        allowHistory = specs.any { it.titleRes == R.string.history }
        if (!allowHistory) {
            historyJob?.cancel()
            history = emptyList()
            render()
        }
    }

    private fun render() {
        view.bind(HomeSpotlight.create(recommendations, history))
    }

    fun refreshPersonal() {
        val state = session.sessionState.value
        if (!RequestSessionScope.isCurrent(account) || !state.isLoggedIn) syncAccount(state)
        if (!state.isLoggedIn || !view.isShown || !host.isResumed || host.isHidden) return
        featured?.let(::checkLater)
        if (!allowHistory || historyJob?.isActive == true) return
        val snapshot = RequestSessionScope.capture()
        historyJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                val response = feeds.historyForHome()
                if (response?.isSuccess != true) return@withContext null
                val unfinished = HomeSpotlight.unfinished(response.data?.list.orEmpty())
                ContentFilter.filterVideos(activity.applicationContext, unfinished)
            }
            if (isActive && RequestSessionScope.isCurrent(snapshot) && result != null) {
                history = result
                render()
            }
        }
    }

    override fun focusNavigation() {
        activity.focusSidebarCurrentTab()
    }

    override fun openHistory() = host.openHomePage(R.string.history)

    override fun browse() = host.openHomePage(R.string.recommend, browse = true)

    private fun queue(video: VideoModel) = PlayerActivity.buildPlayQueue(
        if (video.historyProgress > 0) history else recommendations, video
    )

    override fun watch(video: VideoModel, direct: Boolean) {
        VideoRouteNavigator.openVideo(activity, video, queue(video), forcePlayer = direct)
    }

    override fun details(video: VideoModel) {
        if (VideoRouteNavigator.hasSeriesDetail(video)) {
            activity.openInHostContainer(SeriesDetailFragment.newInstance(
                seasonId = video.playbackSeasonId, epId = video.playbackEpId
            ))
        } else {
            VideoRouteNavigator.openVideoDetail(activity, video, queue(video))
        }
    }

    override fun featureChanged(video: VideoModel) {
        featured = video
        added = false
        view.setAdded(false)
        checkLater(video)
    }

    private fun checkLater(video: VideoModel) {
        val previous = checkJob
        if ((video.aid <= 0 && video.bvid.isBlank()) || !session.isLoggedIn() ||
            changeJob?.isActive == true || !view.isShown || host.isHidden) {
            previous?.cancel()
            return
        }
        val snapshot = RequestSessionScope.capture()
        // 先让新卡片加入同一份列表请求，再取消上个等待者，防止快速切图反复取消并重发。
        checkJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = videos.checkWatchLater(video.aid, video.bvid)
            if (isActive && RequestSessionScope.isCurrent(snapshot) && featured?.homeKey == video.homeKey) {
                added = result
                view.setAdded(added)
            }
        }
        previous?.cancel()
    }

    override fun later(video: VideoModel) {
        if (!session.isLoggedIn()) {
            activity.onAvatarClick()
            return
        }
        if (changeJob?.isActive == true) return
        if (!RequestSessionScope.isCurrent(account)) {
            syncAccount(session.sessionState.value)
            refreshPersonal()
            return
        }
        checkJob?.cancel()
        val snapshot = RequestSessionScope.capture()
        val remove = added
        changeJob = scope.launch {
            val response = catchingRequest {
                if (remove) videos.removeWatchLater(video.aid, video.bvid)
                else videos.addWatchLater(video.aid, video.bvid)
            }.getOrNull()
            if (!isActive || !RequestSessionScope.isCurrent(snapshot)) return@launch
            val message = when {
                response?.isSuccess != true -> if (remove) R.string.toast_remove_watch_later_failed
                    else R.string.toast_add_watch_later_failed
                remove -> R.string.toast_remove_watch_later_success
                else -> R.string.toast_add_watch_later_success
            }
            activity.toast(activity.getString(message))
            if (response?.isSuccess == true) {
                if (remove) events.dispatch(AppEventHub.Event.WatchLaterVideoRemoved(video.aid, video.bvid))
                if (featured?.homeKey == video.homeKey) {
                    added = !remove
                    view.setAdded(added)
                }
            }
            changeJob = null
            if (featured?.homeKey != video.homeKey) featured?.let(::checkLater)
        }
    }

    override fun menu(video: VideoModel) {
        VideoCardMenuDialog(
            context = activity,
            video = video,
            onDislikeVideo = {
                host.recommendationPage()?.removeSpotlightItem(video)
                history = history.filterNot { it.homeKey == video.homeKey }
                render()
            },
            onDislikeUp = { name ->
                host.recommendationPage()?.removeSpotlightAuthor(name)
                history = history.filterNot { it.authorName.equals(name, ignoreCase = true) }
                render()
            }
        ).apply {
            setOnDismissListener { if (view.isShown) featured?.let(::checkLater) }
        }.show()
    }
}
