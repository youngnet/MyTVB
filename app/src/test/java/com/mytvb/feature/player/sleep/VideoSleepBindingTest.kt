package com.mytvb.feature.player.sleep

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.Player
import com.mytvb.feature.player.VideoPlayerAutoPlayController
import com.mytvb.feature.player.view.MyPlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.mockito.Mockito.*

@OptIn(ExperimentalCoroutinesApi::class)
class VideoSleepBindingTest {
    private class Screen : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.CREATED // 正在后台，页面还没有销毁。
        }
        val player = mock(Player::class.java)
        val view = mock(MyPlayerView::class.java)
        val next = mock(VideoPlayerAutoPlayController::class.java)
        var resumeCancelled = 0

        fun bind(sleep: VideoSleepTimer) {
            sleep.bind(this, player, view, next) { resumeCancelled++ }
        }
    }

    private fun screenTest(check: TestScope.(Screen, VideoSleepTimer) -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val screen = Screen()
        val sleep = VideoSleepTimer(backgroundScope) { testScheduler.currentTime }
        try {
            screen.bind(sleep)
            runCurrent()
            check(screen, sleep)
        } finally {
            screen.lifecycle.currentState = Lifecycle.State.DESTROYED
            sleep.reset()
            runCurrent()
            Dispatchers.resetMain()
        }
    }

    @Test fun episodeTimerSuspendsLoopAndCancelsAlreadyQueuedNext() = screenTest { screen, sleep ->
        doReturn(Player.REPEAT_MODE_ONE).`when`(screen.player).repeatMode
        doReturn(true).`when`(screen.next).hasPendingAction
        sleep.timer.stopAfterEpisode()
        runCurrent()
        verify(screen.player).repeatMode = Player.REPEAT_MODE_OFF
        verify(screen.next).hideNextPreview()
        verify(screen.player, never()).pause()
        sleep.onEnded()
        runCurrent()
        verify(screen.player).pause()
        verify(screen.player).repeatMode = Player.REPEAT_MODE_ONE
        assertEquals(1, screen.resumeCancelled)
        assertFalse(sleep.allowAutomaticPlay())
    }

    @Test fun replacementScreenAloneReceivesExpiryWhileInBackground() = screenTest { old, sleep ->
        sleep.timer.start(15)
        advanceTimeBy(600_000L)
        old.lifecycle.currentState = Lifecycle.State.DESTROYED
        val replacement = Screen()
        try {
            replacement.bind(sleep)
            advanceTimeBy(300_001L)
            verify(old.player, never()).pause()
            verify(replacement.player).pause()
            verify(replacement.next).hideNextPreview()
            assertEquals(1, replacement.resumeCancelled)
        } finally {
            replacement.lifecycle.currentState = Lifecycle.State.DESTROYED
        }
    }
}
