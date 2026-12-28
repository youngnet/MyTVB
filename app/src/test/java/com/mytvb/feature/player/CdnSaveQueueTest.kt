package com.mytvb.feature.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CdnSaveQueueTest {
    @Test fun continuousTrafficDoesNotPostponeSaveAndBackgroundDoesNotDuplicateIt() = runTest {
        var writes = 0
        val queue = CdnSaveQueue(this) { writes++; true }
        repeat(30) {
            repeat(10) { queue.changed() }
            advanceTimeBy(1000)
        }
        runCurrent()
        assertEquals(1, writes)
        queue.changed()
        queue.background()
        runCurrent()
        assertEquals(2, writes)
        queue.background()
        advanceUntilIdle()
        assertEquals(2, writes)
    }

    @Test fun newChangesSurviveAnInFlightSave() = runTest {
        val resume = CompletableDeferred<Unit>()
        var saves = 0
        val queue = CdnSaveQueue(this) {
            saves++
            resume.await()
            true
        }
        queue.changed()
        queue.background()
        runCurrent()
        queue.changed()
        queue.background()
        runCurrent()
        assertEquals(1, saves)
        resume.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, saves)
    }

    @Test fun retriesAreBoundedAndLaterSamplesCanResume() = runTest {
        var attempts = 0
        val queue = CdnSaveQueue(this) { ++attempts > 3 }
        queue.changed()
        advanceUntilIdle()
        assertEquals(3, attempts)
        queue.changed()
        advanceUntilIdle()
        assertEquals(4, attempts)
    }
}
