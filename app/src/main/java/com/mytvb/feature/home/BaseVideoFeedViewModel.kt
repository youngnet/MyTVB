package com.mytvb.feature.home

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mytvb.core.common.content.ContentFilter
import com.mytvb.model.video.VideoModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 视频 Feed 分页骨架：初始加载/刷新/追加、状态流转和本地内容过滤。
 * 子类只负责 [fetchPage]（含各自的去重/fetchRow/首页共享逻辑）。
 */
abstract class BaseVideoFeedViewModel(
    context: Context,
    private val dislikeFeedback: RecommendDislikeFeedback
) : ViewModel(), VideoFeedViewModel {

    protected val appContext = context.applicationContext
    protected val _uiState = MutableStateFlow(FeedUiState<VideoModel>())
    override val uiState: StateFlow<FeedUiState<VideoModel>> = _uiState.asStateFlow()

    protected var currentPage = 0
    private var initialLoadRequested = false
    private var activeJob: Job? = null
    private var requestId = 0L

    override val hasLoadedInitial: Boolean
        get() = initialLoadRequested

    /** 子类可覆盖初始加载的启动方式（如推荐流需要 UNDISPATCHED 抢首帧）。 */
    protected open val initialLaunchStart: CoroutineStart = CoroutineStart.DEFAULT

    protected data class FetchedPage(
        val items: List<VideoModel>,
        val hasMore: Boolean
    )

    protected abstract suspend fun fetchPage(
        page: Int,
        replace: Boolean,
        fromInitial: Boolean,
        fromRefresh: Boolean
    ): Result<FetchedPage>

    protected abstract fun errorMessage(throwable: Throwable): String

    protected open fun onInitialLaunched() {}

    protected open fun onPageFailed(page: Int, throwable: Throwable) {}

    final override fun loadInitial() {
        if (initialLoadRequested) return
        initialLoadRequested = true
        onInitialLaunched()
        requestPage(page = 1, fromInitial = true)
    }

    final override fun refresh() {
        // 登录或菜单刷新可能比首帧后的 loadInitial 更早到达。
        initialLoadRequested = true
        requestPage(page = 1, fromRefresh = true)
    }

    final override fun loadMore() {
        val state = _uiState.value
        if (state.loadingInitial || state.refreshing || state.appending || !state.hasMore) return
        if (!initialLoadRequested) return loadInitial()
        requestPage(page = currentPage + 1)
    }

    final override fun consumeListChange() {
        val state = _uiState.value
        if (state.listChange != FeedListChange.NONE) {
            _uiState.value = state.copy(listChange = FeedListChange.NONE)
        }
    }

    protected fun resetFeed() {
        requestId++
        activeJob?.cancel()
        activeJob = null
        currentPage = 0
        initialLoadRequested = false
        _uiState.value = FeedUiState()
    }

    private fun requestPage(page: Int, fromInitial: Boolean = false, fromRefresh: Boolean = false) {
        // 先登记新请求再取消旧任务，旧任务的退出逻辑不能收掉新请求的加载提示。
        val id = ++requestId
        activeJob?.cancel()
        val replace = fromInitial || fromRefresh
        val current = _uiState.value
        // 在启动协程前占用分页，拦住同一帧内的连续滚动回调。
        _uiState.value = current.copy(
            loadingInitial = fromInitial,
            refreshing = fromRefresh,
            appending = !replace,
            errorMessage = null,
            listChange = FeedListChange.NONE
        )
        val start = if (fromInitial) initialLaunchStart else CoroutineStart.DEFAULT
        activeJob = viewModelScope.launch(start = start) {
            try {
                val response = fetchPage(page, replace, fromInitial, fromRefresh)
                ensureActive()
                if (id != requestId) return@launch
                response.onSuccess { result ->
                    val mergedItems = if (replace) result.items else current.items + result.items
                    currentPage = page
                    _uiState.value = FeedUiState(
                        items = mergedItems,
                        source = FeedSource.NETWORK,
                        listChange = if (replace) FeedListChange.REPLACE else FeedListChange.APPEND,
                        hasMore = result.hasMore
                    )
                }.onFailure { throwable ->
                    if (throwable is CancellationException) throw throwable
                    _uiState.value = current.copy(
                        loadingInitial = false,
                        refreshing = false,
                        appending = false,
                        errorMessage = errorMessage(throwable),
                        listChange = FeedListChange.NONE
                    )
                    onPageFailed(page, throwable)
                }
            } catch (cancelled: CancellationException) {
                if (id == requestId) {
                    initialLoadRequested = currentPage > 0
                    _uiState.value = current.copy(
                        loadingInitial = false, refreshing = false, appending = false,
                        listChange = FeedListChange.NONE, errorMessage = null
                    )
                }
                throw cancelled
            }
        }
    }

    protected suspend fun filterForDisplay(items: List<VideoModel>): List<VideoModel> {
        return withContext(Dispatchers.Default) {
            val kept = ContentFilter.filterVideos(appContext, items)
            // 闭环：被本地过滤掉的视频异步反馈 dislike，让 B 站算法减少同类推送
            if (kept.size < items.size) {
                val blockedKeys = kept.asSequence()
                    .mapNotNull { it.bvid.takeIf(String::isNotBlank) }
                    .toMutableSet()
                val blocked = items.filter { v -> v.bvid.isBlank() || v.bvid !in blockedKeys }
                if (blocked.isNotEmpty()) dislikeFeedback.feedbackBlocked(blocked)
            }
            kept
        }
    }
}
