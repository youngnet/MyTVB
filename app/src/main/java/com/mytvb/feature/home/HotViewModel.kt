package com.mytvb.feature.home

import android.content.Context
import com.mytvb.R
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class HotViewModel(
    private val repository: HotFeedRepository,
    dislikeFeedback: RecommendDislikeFeedback,
    context: Context
) : BaseVideoFeedViewModel(context, dislikeFeedback) {

    companion object {
        private const val PAGE_SIZE = 24
    }

    private var nextAppIdx = 0L

    override suspend fun fetchPage(
        page: Int,
        replace: Boolean,
        fromInitial: Boolean,
        fromRefresh: Boolean
    ): Result<FetchedPage> {
        return repository.loadNetworkPage(page = page, pageSize = PAGE_SIZE, after = nextAppIdx)
            .map { result ->
                val items = filterForDisplay(result.items)
                currentCoroutineContext().ensureActive()
                nextAppIdx = result.nextAppIdx
                FetchedPage(items, result.hasMore)
            }
    }

    override fun errorMessage(throwable: Throwable): String {
        return throwable.message ?: appContext.getString(R.string.home_hot_load_failed)
    }
}
