package com.mytvb.feature.home

import android.content.Context
import androidx.lifecycle.viewModelScope
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.StaleSessionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.mock
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class VideoFeedLoadingTest {
    private class Model : BaseVideoFeedViewModel(
        mock(Context::class.java), mock(RecommendDislikeFeedback::class.java)
    ) {
        val pages = mutableListOf<Int>()
        var fetch: suspend (Int) -> String = { "page$it" }

        override suspend fun fetchPage(
            page: Int, replace: Boolean, fromInitial: Boolean, fromRefresh: Boolean
        ): Result<FetchedPage> {
            pages += page
            val title = fetch(page)
            if (title == "error") return Result.failure(IllegalStateException("offline"))
            return Result.success(FetchedPage(listOf(VideoModel(title = title)), title != "last"))
        }

        override fun errorMessage(throwable: Throwable) = throwable.message.orEmpty()
        val state get() = uiState.value
        val titles get() = state.items.map { it.title }
    }

    private fun withModel(block: suspend TestScope.(Model) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val model = Model()
        try {
            block(model)
        } finally {
            model.viewModelScope.cancel()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test fun cancelledInitialCanBeStartedAgainWithoutAnErrorOrSpinner() = withModel { model ->
        model.fetch = { throw StaleSessionException() }
        model.loadInitial()
        runCurrent()
        assertFalse(model.state.loadingInitial)
        assertFalse(model.hasLoadedInitial)
        assertNull(model.state.errorMessage)
        model.fetch = { "new" }
        model.loadInitial()
        runCurrent()
        assertEquals(listOf("new"), model.titles)
        assertEquals(listOf(1, 1), model.pages)
    }

    @Test fun cancelledPaginationKeepsTheFirstPageAndCanRetryTheSamePage() = withModel { model ->
        model.loadInitial()
        runCurrent()
        model.fetch = { throw CancellationException() }
        model.loadMore()
        runCurrent()
        assertFalse(model.state.appending)
        assertEquals(listOf("page1"), model.titles)
        assertNull(model.state.errorMessage)
        model.fetch = { "last" }
        model.loadMore()
        runCurrent()
        model.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2, 2), model.pages)
        assertEquals(listOf("page1", "last"), model.titles)
    }

    @Test fun latePageCannotAppendToANewerRefreshEvenIfTheSourceIgnoresCancellation() = withModel { model ->
        model.loadInitial()
        runCurrent()
        lateinit var delayed: Continuation<String>
        model.fetch = { suspendCoroutine { delayed = it } }
        model.loadMore()
        runCurrent()
        model.fetch = { "refreshed" }
        model.refresh()
        runCurrent()
        delayed.resume("obsolete")
        runCurrent()
        assertEquals(listOf("refreshed"), model.titles)
        model.loadMore()
        runCurrent()
        assertEquals(listOf(1, 2, 1, 2), model.pages)
    }

    @Test fun refreshBeforeFirstDrawDoesNotRequestTheFirstPageTwice() = withModel { model ->
        model.refresh()
        runCurrent()
        model.loadInitial()
        runCurrent()
        assertEquals(listOf(1), model.pages)
        assertTrue(model.hasLoadedInitial)
    }

    @Test fun replacingPendingWorkKeepsTheNewSpinnerUntilTheReplacementFinishes() = withModel { model ->
        val old = CompletableDeferred<String>()
        val fresh = CompletableDeferred<String>()
        model.fetch = { old.await() }
        model.loadInitial()
        runCurrent()
        model.fetch = { fresh.await() }
        model.refresh()
        runCurrent()
        old.complete("old")
        runCurrent()
        assertTrue(model.state.refreshing)
        assertTrue(model.titles.isEmpty())
        fresh.complete("fresh")
        runCurrent()
        assertFalse(model.state.refreshing)
        assertEquals(listOf("fresh"), model.titles)
    }

    @Test fun repeatedScrollBeforeTheNextDispatchRequestsOnePage() = withModel { model ->
        model.loadInitial()
        runCurrent()
        repeat(5) { model.loadMore() }
        runCurrent()
        assertEquals(listOf(1, 2), model.pages)
        assertEquals(listOf("page1", "page2"), model.titles)
    }

    @Test fun realFailureKeepsVisibleItemsAndCanBeRetried() = withModel { model ->
        model.loadInitial()
        runCurrent()
        model.fetch = { "error" }
        model.refresh()
        runCurrent()
        assertEquals("offline", model.state.errorMessage)
        assertFalse(model.state.refreshing)
        assertEquals(listOf("page1"), model.titles)
        model.fetch = { "recovered" }
        model.refresh()
        runCurrent()
        assertNull(model.state.errorMessage)
        assertEquals(listOf("recovered"), model.titles)
    }
}
