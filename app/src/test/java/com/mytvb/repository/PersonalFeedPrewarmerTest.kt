package com.mytvb.repository

import com.mytvb.model.BaseResponse
import com.mytvb.model.favorite.FavoriteFolderModel
import com.mytvb.model.favorite.FavoriteFoldersWrapper
import com.mytvb.model.video.HistoryListResponse
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.LaterWatchWrapper
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.RequestSessionSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PersonalFeedPrewarmerTest {
    private class Fixture(scope: TestScope) {
        var mid = 1L
        var generation = 1L
        var historyCalls = 0
        var laterCalls = 0
        var foldersCalls = 0
        var laterRevision = 0L
        var failHistory = false
        var gate: CompletableDeferred<Unit>? = null

        private suspend fun load(): String {
            val name = "account-$mid"
            // 模拟发出后无法中断的请求，返回时可能已经切换了账号。
            withContext(NonCancellable) { gate?.await() }
            return name
        }

        val feeds = PersonalFeedPrewarmer(
            scope = scope,
            currentSession = { if (mid > 0) RequestSessionSnapshot(generation) else null },
            nowMs = { scope.testScheduler.currentTime },
            loadHistory = {
                historyCalls++
                val title = load()
                BaseResponse(code = if (failHistory) -1 else 0,
                    data = HistoryListResponse(list = listOf(HistoryVideoModel(title = title))))
            },
            loadLater = {
                laterCalls++
                BaseResponse(data = LaterWatchWrapper(1, listOf(VideoModel(title = load()))))
            },
            resolveMid = { mid },
            loadFolders = { id ->
                foldersCalls++
                BaseResponse(data = FavoriteFoldersWrapper(1, listOf(FavoriteFolderModel(mid = id, title = load()))))
            },
            laterRevision = { laterRevision },
            invalidateLater = { laterRevision++ }
        )

        fun switchTo(id: Long) {
            mid = id
            generation++
        }

        suspend fun take() = listOf(
            feeds.takeHistory()?.data?.list?.single()?.title,
            feeds.takeLaterWatch()?.data?.list?.single()?.title,
            feeds.takeFolders(mid)?.data?.list?.single()?.title
        )
    }

    @Test fun cachedResultsBelongToOneLoginAndCanOnlyBeTakenOnce() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        f.feeds.prewarm()
        runCurrent()
        assertEquals(List(3) { "account-1" }, f.take())
        assertEquals(List(3) { null }, f.take())
        assertEquals(listOf(1, 1, 1), listOf(f.historyCalls, f.laterCalls, f.foldersCalls))
    }

    @Test fun switchingOrSigningOutDropsAllThreeResultsAndAllowsNewPrewarm() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        runCurrent()
        f.switchTo(2)
        assertEquals(List(3) { null }, f.take())
        f.feeds.prewarm()
        runCurrent()
        f.switchTo(0)
        f.feeds.prewarm()
        assertEquals(List(3) { null }, f.take())
        f.switchTo(3)
        f.feeds.prewarm()
        assertEquals(List(3) { "account-3" }, f.take())
        assertEquals(3, f.historyCalls)
    }

    @Test fun returningToOriginalAccountDoesNotReviveTheOldLogin() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        runCurrent()
        f.switchTo(2)
        f.switchTo(1)
        assertEquals(List(3) { null }, f.take())
    }

    @Test fun obsoleteRequestsCannotOverwriteNewLoginOrReachAlreadyWaitingConsumers() = runTest {
        val f = Fixture(this)
        val gate = CompletableDeferred<Unit>()
        f.gate = gate
        f.feeds.prewarm()
        val history = async { f.feeds.takeHistory() }
        val later = async { f.feeds.takeLaterWatch() }
        val folders = async { f.feeds.takeFolders(1L) }
        runCurrent()
        f.switchTo(2)
        f.gate = null
        f.feeds.prewarm()
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertNull(history.await())
        assertNull(later.await())
        assertNull(folders.await())
        assertEquals(List(3) { "account-2" }, f.take())
    }

    @Test fun delayedResultIsRejectedEvenWithoutAnotherPrewarm() = runTest {
        val f = Fixture(this)
        f.gate = CompletableDeferred()
        f.feeds.prewarm()
        val pending = async { f.feeds.takeHistory() }
        runCurrent()
        f.switchTo(2)
        f.gate!!.complete(Unit)
        assertNull(pending.await())
        assertEquals(List(3) { null }, f.take())
    }

    @Test fun playbackDropsOnlyHistoryAndLaterAndFolderOwnerMustMatch() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        runCurrent()
        f.feeds.invalidatePlaybackSensitiveCache()
        assertEquals(listOf(null, null, "account-1"), f.take())
        f.switchTo(2)
        f.feeds.prewarm()
        assertNull(f.feeds.takeFolders(1))
    }

    @Test fun watchLaterMutationInvalidatesPreloadedList() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        runCurrent()
        f.laterRevision++
        assertNull(f.feeds.takeLaterWatch())
        assertNotNull(f.feeds.takeHistory())
    }

    @Test fun homeAndPrewarmShareHistoryInEitherOrderAndRefreshAfterPlayback() = runTest {
        val f = Fixture(this)
        val first = f.feeds.historyForHome()
        f.feeds.prewarm()
        assertSame(first, f.feeds.takeHistory())
        assertEquals(1, f.historyCalls)
        f.switchTo(2)
        f.feeds.prewarm()
        val next = f.feeds.historyForHome()
        assertSame(next, f.feeds.takeHistory())
        assertEquals(2, f.historyCalls)
        f.feeds.invalidatePlaybackSensitiveCache()
        assertNotNull(f.feeds.historyForHome())
        assertEquals(3, f.historyCalls)
    }

    @Test fun concurrentHomeAndPersonalWaitersEachReceiveTheSameResponse() = runTest {
        val f = Fixture(this)
        f.gate = CompletableDeferred()
        f.feeds.prewarm()
        val personal = async { f.feeds.takeHistory() }
        val home = async { f.feeds.historyForHome() }
        runCurrent()
        f.gate!!.complete(Unit)
        assertNotNull(personal.await())
        assertSame(personal.await(), home.await())
        assertNull(f.feeds.takeHistory())
        assertEquals(1, f.historyCalls)
    }

    @Test fun personalWaitTimeoutDoesNotCancelTheHomeRequest() = runTest {
        val f = Fixture(this)
        f.gate = CompletableDeferred()
        val home = async { f.feeds.historyForHome() }
        runCurrent()
        assertNull(f.feeds.takeHistory())
        assertEquals(1_500L, testScheduler.currentTime)
        f.gate!!.complete(Unit)
        assertEquals("account-1", home.await()?.data?.list?.single()?.title)
        assertNull(f.feeds.takeHistory())
        assertEquals(1, f.historyCalls)
    }

    @Test fun playbackBeforeTheWorkerStartsCannotReviveThePrePlaybackRequests() = runTest {
        val f = Fixture(this)
        f.feeds.prewarm()
        f.feeds.invalidatePlaybackSensitiveCache()
        runCurrent()
        assertEquals(listOf(null, null, "account-1"), f.take())
        assertEquals(0, f.historyCalls)
        assertEquals(0, f.laterCalls)
        assertNotNull(f.feeds.historyForHome())
    }

    @Test fun expiredAndFailedResultsAreNeverServed() = runTest {
        val f = Fixture(this)
        f.failHistory = true
        assertNull(f.feeds.historyForHome())
        f.failHistory = false
        assertNotNull(f.feeds.historyForHome())
        f.feeds.prewarm()
        runCurrent()
        advanceTimeBy(60_000)
        assertEquals(List(3) { null }, f.take())
        assertNotNull(f.feeds.historyForHome())
        assertEquals(3, f.historyCalls)
    }

    @Test fun cancellationPropagatesAndTimeoutCannotLeaveAStalePreload() = runTest {
        val f = Fixture(this)
        f.gate = CompletableDeferred()
        f.feeds.prewarm()
        val waiting = async { f.feeds.takeHistory() }
        runCurrent()
        waiting.cancelAndJoin()
        assertTrue(waiting.isCancelled)
        assertNull(f.feeds.takeLaterWatch())
        assertEquals(1_500L, testScheduler.currentTime)
        f.gate!!.complete(Unit)
        assertNull(f.feeds.takeLaterWatch())
        assertNotNull(f.feeds.takeHistory())
    }
}
