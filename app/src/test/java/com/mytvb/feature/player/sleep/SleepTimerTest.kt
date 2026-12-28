package com.mytvb.feature.player.sleep

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SleepTimerTest {
    @Test fun deadlineUsesElapsedTimeAndFiresOnce() = runTest {
        var stops = 0
        val timer = SleepTimer(backgroundScope, { testScheduler.currentTime }) { stops++ }
        assertFalse(timer.active)
        timer.start(15)
        assertEquals(15, timer.remainingMinutes)
        advanceTimeBy(899_999L)
        assertEquals(1, timer.remainingMinutes)
        assertEquals(0, stops)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, stops)
        assertFalse(timer.expireIfDue())
        assertFalse(timer.active)
        assertEquals(0, timer.remainingMinutes)
    }

    @Test fun resetAndCancelInvalidateAllOlderAlarms() = runTest {
        var stops = 0
        val timer = SleepTimer(backgroundScope, { testScheduler.currentTime }) { stops++ }
        timer.start(15)
        timer.start(30)
        timer.start(30)
        advanceTimeBy(900_001L)
        assertEquals(0, stops)
        assertTrue(timer.active)
        timer.cancel()
        advanceTimeBy(1_800_000L)
        assertEquals(0, stops)
        timer.start(15)
        timer.start(15)
        advanceTimeBy(900_001L)
        assertEquals(1, stops)
    }

    @Test fun wakeupChecksDeadlineBeforeResumingEvenWhenAlarmHasNotRun() = runTest {
        var elapsed = 0L
        val sleep = VideoSleepTimer(backgroundScope) { elapsed }
        sleep.timer.start(60)
        runCurrent()
        elapsed = 3_601_000L
        assertFalse(sleep.allowAutomaticPlay())
        assertTrue(sleep.paused.value)
        assertFalse(sleep.timer.active)
        sleep.onPlayRequested()
        assertTrue(sleep.allowAutomaticPlay())
        advanceTimeBy(3_600_001L)
        assertFalse(sleep.paused.value)
    }

    @Test fun minuteTimerSurvivesEpisodesAndLateMediaCannotUndoPause() = runTest {
        val sleep = VideoSleepTimer(backgroundScope) { testScheduler.currentTime }
        sleep.onMedia(11)
        sleep.timer.start(30)
        advanceTimeBy(600_000L)
        assertFalse(sleep.onEnded())
        assertFalse(sleep.onMedia(12))
        assertEquals(20, sleep.timer.remainingMinutes)
        sleep.onPlayRequested()
        advanceTimeBy(1_200_001L)
        sleep.onMedia(13)
        assertFalse(sleep.allowAutomaticPlay())
        assertTrue(sleep.onEnded())
        sleep.onPlayRequested()
        assertTrue(sleep.allowAutomaticPlay())
    }

    @Test fun episodeEndWinsOverLoopAndPendingContinuation() = runTest {
        val sleep = VideoSleepTimer(backgroundScope) { testScheduler.currentTime }
        sleep.onMedia(42)
        sleep.timer.stopAfterEpisode()
        assertFalse(sleep.onMedia(42))
        assertTrue(sleep.timer.atEpisodeEnd)
        assertTrue(sleep.onEnded())
        assertFalse(sleep.timer.active)
        assertTrue(sleep.onEnded())
        sleep.reset()
        assertFalse(sleep.onEnded())
    }

    @Test fun switchingEpisodeCancelsOnlyEpisodeTimer() = runTest {
        val sleep = VideoSleepTimer(backgroundScope) { testScheduler.currentTime }
        sleep.onMedia(11)
        sleep.timer.stopAfterEpisode()
        assertFalse(sleep.onMedia(0))
        assertTrue(sleep.onMedia(12))
        assertFalse(sleep.timer.active)
        assertFalse(sleep.onEnded())
        assertFalse(sleep.onMedia(13))
    }

    @Test fun oldTaskCannotStopOrCancelNewTask() = runTest {
        var stops = 0
        val previous = SleepTimer(backgroundScope, { testScheduler.currentTime }) { stops++ }
        val next = SleepTimer(backgroundScope, { testScheduler.currentTime }) { stops++ }
        previous.start(15)
        next.claimPlayback()
        assertFalse(previous.active)
        next.start(30)
        previous.cancel()
        next.claimPlayback()
        advanceTimeBy(900_001L)
        assertEquals(0, stops)
        assertTrue(next.active)
        SleepTimer.cancelActive()
        assertFalse(next.active)
        advanceTimeBy(900_001L)
        assertEquals(0, stops)
    }

    @Test fun videoHasEpisodeOptionButRadioOffersOnlyFixedDurations() = runTest {
        val timer = SleepTimer(backgroundScope, { testScheduler.currentTime }) {}
        assertEquals(0, SleepTimerMenu.selected(timer))
        listOf(15, 30, 45, 60, 90, 120).forEachIndexed { index, minutes ->
            SleepTimerMenu.select(timer, index + 1, video = false)
            assertEquals(index + 1, SleepTimerMenu.selected(timer))
            assertEquals(minutes, timer.remainingMinutes)
        }
        SleepTimerMenu.select(timer, 7, video = false)
        assertFalse(timer.atEpisodeEnd)
        SleepTimerMenu.select(timer, 7, video = true)
        assertTrue(timer.atEpisodeEnd)
        assertEquals(7, SleepTimerMenu.selected(timer))
        SleepTimerMenu.select(timer, 0, video = true)
        assertFalse(timer.active)
    }
}
