package com.mytvb.feature.radio

import android.content.Context
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import com.mytvb.feature.radio.data.RadioCatalogRepository
import com.mytvb.feature.radio.model.RadioCategory
import com.mytvb.feature.radio.model.RadioStation
import com.mytvb.feature.radio.player.RadioPlaybackState
import com.mytvb.feature.radio.player.RadioPlaybackStatus
import com.mytvb.feature.radio.player.RadioPlayerController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.*

class RadioPagePlaybackTest {
    private val station = RadioStation("one", "Radio", RadioCategory.NATIONAL)
    private val host = mock(FragmentActivity::class.java)
    private val page = mock(RadioFragment::class.java, CALLS_REAL_METHODS).also {
        doReturn(host).`when`(it).activity
    }

    private fun playingRadio(): RadioPlayerController {
        val radio = mock(RadioPlayerController::class.java)
        val playing = RadioPlaybackState(station, status = RadioPlaybackStatus.PLAYING)
        doReturn(MutableStateFlow(playing)).`when`(radio).state
        doReturn(radio).`when`(page).playerController
        return radio
    }

    @Test fun homeStopsTheStationAndReturningDoesNotRestartIt() {
        val radio = playingRadio()
        page.onStop()
        verify(radio).stop()
        clearInvocations(radio)
        page.onStart()
        page.onHiddenChanged(false)
        verifyNoInteractions(radio)
    }

    @Test fun switchingMainTabsStopsEvenIfTheHostStaysVisible() {
        val radio = playingRadio()
        page.onHiddenChanged(true)
        verify(radio).stop()
    }

    @Test fun rotatingOnTheSamePageKeepsTheStation() {
        val radio = playingRadio()
        doReturn(true).`when`(host).isChangingConfigurations
        page.onStop()
        verify(radio, never()).stop()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun homeDuringConnectionInvalidatesThePendingSource() = runTest {
        val context = mock(Context::class.java)
        doReturn(context).`when`(context).applicationContext
        val catalog = mock(RadioCatalogRepository::class.java)
        // 模拟获取线路过程中按 Home。若旧请求仍能起播，空线路会使状态变为 ERROR。
        doAnswer {
            page.onStop()
            false
        }.`when`(catalog).needsRefresh(station)
        val radio = mockStatic(Looper::class.java).use { loop ->
            val main = mock(Looper::class.java)
            loop.`when`<Looper> { Looper.getMainLooper() }.thenReturn(main)
            RadioPlayerController(context, catalog, backgroundScope)
        }
        doReturn(radio).`when`(page).playerController
        radio.play(station)
        assertEquals(RadioPlaybackStatus.CONNECTING, radio.state.value.status)
        runCurrent()
        verify(catalog).needsRefresh(station)
        assertEquals(RadioPlaybackState(), radio.state.value)
    }
}
