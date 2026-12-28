package com.mytvb.feature.home

import com.mytvb.model.video.VideoModel
import com.mytvb.network.grpc.BiliGrpcApi.AppHotPage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class HotCursorTest {
    private fun batch(next: Long, vararg ids: Int) = AppHotPage(ids.map {
        VideoModel(aid = it.toLong(), title = "video$it", pic = "cover$it", duration = 10)
    }, next)
    @Test fun retryStartsFromTheLastCommittedPage() = runBlocking {
        val calls = mutableListOf<Long>()
        var fail = true
        val repository = HotFeedRepository({ true }) { start ->
            calls.add(start)
            when (start) {
                0L -> batch(11, 1, 2)
                11L -> batch(18, 3)
                18L -> if (fail) error("offline") else batch(24, 4)
                else -> batch(-1)
            }
        }
        val previous = repository.loadNetworkPage(1, 2, after = 555).getOrThrow()
        assertEquals(11L, previous.nextAppIdx)
        assertTrue(repository.loadNetworkPage(2, 2, after = previous.nextAppIdx).isFailure)
        fail = false
        val next = repository.loadNetworkPage(2, 2, after = previous.nextAppIdx).getOrThrow()
        assertEquals(listOf(0L, 11L, 18L, 11L, 18L), calls)
        assertEquals(listOf(3L, 4L), next.items.map { it.aid })
    }
    @Test fun repeatedCursorEndsAfterOneNonEmptyResponse() = runBlocking {
        var calls = 0
        val repository = HotFeedRepository({ true }) { calls++; batch(0, 1, 2) }
        val items = repository.loadNetworkPage(1, 24, after = 0).getOrThrow()
        assertEquals(1, calls)
        assertFalse(items.hasMore)
    }
    @Test fun finalNonEmptyBatchIsIncluded() = runBlocking {
        val repository = HotFeedRepository({ true }) { batch(-1, 1, 2) }
        val items = repository.loadNetworkPage(1, 24, after = 0).getOrThrow()
        assertEquals(listOf(1L, 2L), items.items.map { it.aid })
        assertFalse(items.hasMore)
    }

    @Test fun aCursorCycleStopsAndPreservesTheFirstOccurrenceOfEachVideo() = runBlocking {
        val requests = mutableListOf<Long>()
        val repository = HotFeedRepository({ true }) { start ->
            requests += start
            when (start) {
                31L -> batch(41, 1, 2)
                41L -> batch(31, 2, 3)
                else -> error("unexpected cursor")
            }
        }
        val page = repository.loadNetworkPage(3, 24, after = 31).getOrThrow()
        assertEquals(listOf(31L, 41L), requests)
        assertEquals(listOf(1L, 2L, 3L), page.items.map { it.aid })
        assertFalse(page.hasMore)
    }

    @Test fun cancellationPropagatesAndDifferentListsNeverShareCursorState() = runBlocking {
        val requests = mutableListOf<Long>()
        val repository = HotFeedRepository({ true }) { start ->
            requests += start
            when (start) {
                12L -> throw CancellationException()
                else -> batch(start + 10, 5, 6)
            }
        }
        try {
            repository.loadNetworkPage(2, 2, after = 12)
            fail("cancelled request became a feed error")
        } catch (_: CancellationException) {
            val other = repository.loadNetworkPage(2, 2, after = 100).getOrThrow()
            assertEquals(110L, other.nextAppIdx)
            assertTrue(other.hasMore)
            val refresh = repository.loadNetworkPage(1, 2, after = 110).getOrThrow()
            assertEquals(10L, refresh.nextAppIdx)
            assertEquals(listOf(12L, 100L, 0L), requests)
        }
    }
}
