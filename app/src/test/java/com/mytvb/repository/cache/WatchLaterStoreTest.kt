package com.mytvb.repository.cache

import com.mytvb.model.BaseResponse
import com.mytvb.model.video.LaterWatchWrapper
import com.mytvb.model.video.VideoModel
import com.mytvb.network.api.ApiService
import com.mytvb.network.response.BaseBaseResponse
import com.mytvb.network.security.NetworkSecurityGateway
import com.mytvb.network.session.NetworkSessionGateway
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.StaleSessionException
import com.mytvb.repository.UserRepository
import com.mytvb.repository.remote.VideoRepository
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

@OptIn(ExperimentalCoroutinesApi::class)
class WatchLaterStoreTest {
    private class Fixture(scope: TestScope) {
        var calls = 0
        var loggedIn = true
        var code = 0
        var beforeResponse: () -> Unit = {}
        var failMutation = false
        var videos = listOf(VideoModel(aid = 1, bvid = "BVone"), VideoModel(aid = 3, bvid = "BVthree"))
        val session = Mockito.mock(NetworkSessionGateway::class.java) { call ->
            when (call.method.name) {
                "syncAuthState" -> call.arguments.first()
                "isLoggedIn" -> loggedIn
                else -> Mockito.RETURNS_DEFAULTS.answer(call)
            }
        }
        val api = Mockito.mock(ApiService::class.java) { call ->
            when (call.method.name) {
                "getLaterWatch" -> {
                    calls++
                    beforeResponse()
                    BaseResponse(code = code, data = LaterWatchWrapper(videos.size, videos))
                }
                "addWatchLater", "removeWatchLater" -> BaseBaseResponse(code = if (failMutation) -1 else 0)
                else -> Mockito.RETURNS_DEFAULTS.answer(call)
            }
        }
        val security = Mockito.mock(NetworkSecurityGateway::class.java)
        val store = WatchLaterStore(api, session, scope) { scope.testScheduler.currentTime }
        val repository = VideoRepository(api, session, security, store)
        val users = UserRepository(api, session, security, store)
    }

    @Test fun fourCardsAndPersonalPreloadShareOneRequest() = runTest {
        val f = Fixture(this)
        val answers = (1L..4L).map { f.repository.checkWatchLater(it, null).getOrThrow() }
        assertEquals(listOf(true, false, true, false), answers)
        assertTrue(f.store.contains(null, "bvONE"))
        assertEquals(3L, f.store.resolveAid(0, "bvthree"))
        assertEquals(2, f.users.getLaterWatch(reuseRecent = true).getOrThrow().data!!.count)
        assertEquals(1, f.calls)
        f.users.getLaterWatch().getOrThrow()
        assertEquals(2, f.calls)
        advanceTimeBy(15_000L)
        assertTrue(f.store.contains(1, null))
        assertEquals(3, f.calls)
    }

    @Test fun simultaneousLookupsCombineAndSessionChangesNeverReuseThePreviousList() = runTest {
        val f = Fixture(this)
        assertEquals(listOf(true, false, true, false),
            (1L..4L).map { async { f.store.contains(it, null) } }.awaitAll())
        assertEquals(1, f.calls)
        RequestSessionScope.invalidate()
        f.videos = emptyList()
        assertFalse(f.store.contains(1, null))
        assertEquals(2, f.calls)
        f.loggedIn = false
        assertFalse(f.store.contains(1, null))
        assertEquals(2, f.calls)
    }

    @Test fun onlySuccessfulChangesInvalidateTheIndex() = runTest {
        val f = Fixture(this)
        assertTrue(f.store.contains(1, null))
        f.failMutation = true
        assertFalse(f.repository.addWatchLater(2, null, "csrf").getOrThrow().isSuccess)
        assertTrue(f.store.contains(1, null))
        assertEquals(1, f.calls)
        f.failMutation = false
        assertTrue(f.repository.removeWatchLater(null, "bvONE", "csrf").getOrThrow().isSuccess)
        f.videos = emptyList()
        assertFalse(f.store.contains(1, null))
        assertEquals(2, f.calls)
        assertTrue(f.repository.addWatchLater(2, null, "csrf").getOrThrow().isSuccess)
        f.videos = listOf(VideoModel(aid = 2))
        assertTrue(f.store.contains(2, null))
        assertEquals(3, f.calls)
    }

    @Test fun fastCardChangesAndJoiningPageDoNotDiscardTheSharedRequest() = runTest {
        val f = Fixture(this)
        val first = async(start = CoroutineStart.UNDISPATCHED) { f.store.contains(1, null) }
        val next = async(start = CoroutineStart.UNDISPATCHED) { f.store.contains(3, null) }
        first.cancel()
        val page = async(start = CoroutineStart.UNDISPATCHED) { f.store.load(reuseRecent = false) }
        assertTrue(next.await())
        assertEquals(2, page.await().data?.count)
        assertFalse(f.store.contains(4, null))
        assertEquals(1, f.calls)
    }

    @Test fun staleResponseCannotUpdateAuthStateOrAnswerTheNextAccount() = runTest {
        val f = Fixture(this)
        f.beforeResponse = { RequestSessionScope.invalidate() }
        try {
            f.store.contains(1, null)
            fail("old session must be rejected")
        } catch (_: StaleSessionException) {
            assertTrue(Mockito.mockingDetails(f.session).invocations.none { it.method.name == "syncAuthState" })
        }
        f.beforeResponse = {}
        f.videos = emptyList()
        assertFalse(f.store.contains(1, null))
        assertEquals(2, f.calls)
    }

    @Test fun failureIsNotCachedAndPlaybackInvalidationReloads() = runTest {
        val f = Fixture(this)
        f.code = -1
        assertFalse(f.store.contains(1, null))
        f.code = 0
        assertTrue(f.store.contains(1, null))
        f.store.invalidate()
        assertTrue(f.store.contains(1, null))
        assertEquals(3, f.calls)
    }
}
