package com.mytvb.feature.me

import androidx.lifecycle.viewModelScope
import com.mytvb.model.BaseResponse
import com.mytvb.model.video.HistoryListResponse
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.LaterWatchWrapper
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.repository.PersonalFeedPrewarmer
import com.mytvb.repository.UserRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

@OptIn(ExperimentalCoroutinesApi::class)
class MeListSessionTest {
    private var name = "first"
    private var duringRequest: () -> Unit = {}
    private val enrichments = MutableSharedFlow<UserRepository.LaterWatchEnrichment>()
    private val users = Mockito.mock(UserRepository::class.java) { call ->
        when (call.method.name.substringBefore('-')) {
            "getLaterWatchEnriched" -> enrichments
            "isLoggedIn" -> true
            "getHistoryContinuation" -> listOf(HistoryVideoModel(title = name))
            "getHistory" -> BaseResponse(data = HistoryListResponse(
                list = listOf(HistoryVideoModel(title = name, bvid = "BVexample"))
            )).also { duringRequest() }
            "getLaterWatch" -> BaseResponse(data = LaterWatchWrapper(
                1, listOf(VideoModel(title = name, aid = 1L))
            )).also { duringRequest() }
            else -> Mockito.RETURNS_DEFAULTS.answer(call)
        }
    }
    private val prewarm = Mockito.mock(PersonalFeedPrewarmer::class.java)

    private fun withModel(block: suspend TestScope.(MeListViewModel) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val model = MeListViewModel(users, prewarm)
        try {
            block(model)
        } finally {
            model.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun accountSwitchClearsAlreadyRenderedHistoryContinuationAndLater() = withModel { model ->
        model.loadHistory(1, 20)
        model.loadHistoryContinuation()
        runCurrent()
        model.loadLaterWatch()
        runCurrent()
        assertEquals("first", model.uiState.value.historyVideos.single().title)
        assertEquals("first", model.uiState.value.laterVideos.single().title)
        assertEquals("first", model.continuationVideos.value!!.single().title)
        assertFalse(model.resetIfAccountChanged())
        RequestSessionScope.invalidate()
        assertTrue(model.resetIfAccountChanged())
        assertEquals(MeListUiState(), model.uiState.value)
        assertNull(model.continuationVideos.value)
        assertFalse(model.loading.value)
        name = "second"
        model.loadLaterWatch()
        runCurrent()
        assertEquals("second", model.uiState.value.laterVideos.single().title)
    }

    @Test fun lateNormalRequestsCannotPublishInTheFollowingSession() = withModel { model ->
        duringRequest = { RequestSessionScope.invalidate() }
        model.loadHistory(1, 20)
        runCurrent()
        assertTrue(model.uiState.value.historyVideos.isEmpty())
        assertFalse(model.loading.value)
        model.loadLaterWatch()
        runCurrent()
        assertTrue(model.uiState.value.laterVideos.isEmpty())
        assertFalse(model.loading.value)
    }

    @Test fun manualRefreshBypassesBothPrewarmSlots() = withModel { model ->
        model.loadHistory(1, 20, forceRefresh = true)
        runCurrent()
        model.loadLaterWatch(forceRefresh = true)
        runCurrent()
        assertEquals("first", model.uiState.value.historyVideos.single().title)
        assertEquals("first", model.uiState.value.laterVideos.single().title)
        Mockito.verify(prewarm, Mockito.never()).takeHistory()
        Mockito.verify(prewarm, Mockito.never()).takeLaterWatch()
    }
}
