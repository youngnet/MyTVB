package com.mytvb.feature.radio

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import com.mytvb.feature.radio.data.RadioCatalogRepository
import com.mytvb.feature.radio.model.RadioCategory
import com.mytvb.feature.radio.model.RadioStation
import com.mytvb.feature.radio.player.RadioPlaybackStatus
import com.mytvb.feature.radio.player.RadioPlayerController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic

@OptIn(ExperimentalCoroutinesApi::class)
class RadioSleepTimerTest {
    private val station = RadioStation("one", "Radio", RadioCategory.NATIONAL)
    private var asleepMs = 0L

    private fun radioTest(
        sleepDuringLookup: Boolean = false,
        scenario: TestScope.(RadioPlayerController) -> Unit,
    ) = runTest {
        val context = mock(Context::class.java)
        doReturn(context).`when`(context).applicationContext
        val catalog = mock(RadioCatalogRepository::class.java)
        doAnswer {
            if (sleepDuringLookup) asleepMs = 900_000L
            false
        }.`when`(catalog).needsRefresh(station)
        // 不挂到真实进程生命周期。模拟休眠时单调时钟继续走、主线程的定时任务尚未执行。
        val controller = mockStatic(Looper::class.java).use { loop ->
            val main = mock(Looper::class.java)
            loop.`when`<Looper> { Looper.getMainLooper() }.thenReturn(main)
            RadioPlayerController(context, catalog, backgroundScope)
        }
        mockStatic(SystemClock::class.java).use { clock ->
            clock.`when`<Long> { SystemClock.elapsedRealtime() }.thenAnswer { testScheduler.currentTime + asleepMs }
            try {
                controller.play(station)
                controller.sleepTimer.start(15)
                scenario(controller)
            } finally {
                controller.stop()
            }
        }
    }

    @Test fun pausedRadioStillExpiresAndCanResumeExplicitly() = radioTest { radio ->
        radio.pause()
        runCurrent()
        advanceTimeBy(900_000L)
        runCurrent()
        assertFalse(radio.sleepTimer.active)
        assertEquals(RadioPlaybackStatus.PAUSED, radio.state.value.status)
        assertEquals(station, radio.state.value.station)
        radio.togglePlayPause()
        assertEquals(RadioPlaybackStatus.CONNECTING, radio.state.value.status)
    }

    @Test fun pendingSourceCannotStartAfterDeviceSleep() = radioTest(sleepDuringLookup = true) { radio ->
        // 让目录请求先返回。若跳过到期检查，空线路会进入 ERROR。
        runCurrent()
        assertEquals(RadioPlaybackStatus.PAUSED, radio.state.value.status)
        assertFalse(radio.sleepTimer.active)
    }

    @Test fun resumeChecksDeadlineAndInvalidatesPendingLoad() = radioTest { radio ->
        asleepMs = 900_000L
        radio.resume()
        assertEquals(RadioPlaybackStatus.PAUSED, radio.state.value.status)
        runCurrent()
        assertEquals(RadioPlaybackStatus.PAUSED, radio.state.value.status)
    }

    @Test fun changingStationsKeepsTimerAndStoppingClearsIt() = radioTest { radio ->
        radio.play(station.copy(id = "two"))
        assertTrue(radio.sleepTimer.active)
        radio.stop()
        assertFalse(radio.sleepTimer.active)
        asleepMs = 900_000L
        radio.resume()
        assertEquals(RadioPlaybackStatus.IDLE, radio.state.value.status)
    }
}
