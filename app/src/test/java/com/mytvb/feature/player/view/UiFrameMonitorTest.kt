package com.mytvb.feature.player.view

import android.view.Choreographer
import android.view.View
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import com.mytvb.core.common.log.AppLog
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class UiFrameMonitorTest {
    private val type = MyPlayerView::class.java
    private val player = Mockito.mockStatic(Util::class.java).use { Mockito.mock(ExoPlayer::class.java) }
    private val host = Mockito.mock(type, Mockito.CALLS_REAL_METHODS)
    private val choreographer = Mockito.mock(Choreographer::class.java)
    private val enabled = AppLog::class.java.getDeclaredField("isEnabled").apply { isAccessible = true }
    private val sync = type.getDeclaredMethod("syncUiFrameMonitor").apply { isAccessible = true }
    private val record = type.getDeclaredMethod("recordUiFrame", Long::class.javaPrimitiveType)
        .apply { isAccessible = true }
    private val callback = Choreographer.FrameCallback { record.invoke(host, it) }

    private fun withMonitor(test: () -> Unit) {
        val original = AppLog.isEnabled
        type.getDeclaredField("player").apply { isAccessible = true }.set(host, player)
        type.getDeclaredField("uiFrameCallback").apply { isAccessible = true }.set(host, callback)
        Mockito.doReturn(true).`when`(host).isAttachedToWindow
        Mockito.doReturn(true).`when`(host).isShown
        Mockito.doReturn(true).`when`(player).isPlaying
        Mockito.mockStatic(Choreographer::class.java).use { service ->
            service.`when`<Choreographer> { Choreographer.getInstance() }.thenReturn(choreographer)
            try {
                enabled.setBoolean(AppLog, true)
                test()
            } finally {
                enabled.setBoolean(AppLog, original)
            }
        }
    }

    @Test fun offAndPausedDoNotScheduleAndVisiblePlaybackOnlyChecksTheStateOnChange() = withMonitor {
        enabled.setBoolean(AppLog, false)
        sync.invoke(host)
        Mockito.verifyNoInteractions(choreographer, player)
        enabled.setBoolean(AppLog, true)
        Mockito.doReturn(false).`when`(player).isPlaying
        sync.invoke(host)
        Mockito.verifyNoInteractions(choreographer)
        Mockito.doReturn(true).`when`(player).isPlaying
        Mockito.clearInvocations(player)
        sync.invoke(host)
        repeat(300) { callback.doFrame((it + 1L) * 16_000_000) }
        Mockito.verify(choreographer, Mockito.times(301)).postFrameCallback(callback)
        Mockito.verify(player, Mockito.times(1)).isPlaying
        Mockito.doReturn(false).`when`(player).isPlaying
        sync.invoke(host)
        Mockito.verify(choreographer).removeFrameCallback(callback)
        callback.doFrame(8_000_000_000L)
        Mockito.verifyNoMoreInteractions(choreographer)
    }

    @Test fun windowAncestorAndLogSwitchResetTheIntervalAndPreventDuplicateMonitors() = withMonitor {
        val last = type.getDeclaredField("lastUiFrameTimeNs").apply { isAccessible = true }
        sync.invoke(host)
        sync.invoke(host)
        Mockito.verify(choreographer).postFrameCallback(callback)
        callback.doFrame(16_000_000)
        assertEquals(16_000_000L, last.getLong(host))
        Mockito.doReturn(View.GONE).`when`(host).windowVisibility
        sync.invoke(host)
        assertEquals(0L, last.getLong(host))
        Mockito.doReturn(false).`when`(host).isShown
        Mockito.doReturn(View.VISIBLE).`when`(host).windowVisibility
        sync.invoke(host)
        Mockito.verify(choreographer, Mockito.times(2)).postFrameCallback(callback)
        Mockito.doReturn(true).`when`(host).isShown
        sync.invoke(host)
        callback.doFrame(15_000_000_000)
        assertEquals(15_000_000_000L, last.getLong(host))
        enabled.setBoolean(AppLog, false)
        callback.doFrame(15_016_000_000)
        assertEquals(0L, last.getLong(host))
        Mockito.verify(choreographer, Mockito.times(4)).postFrameCallback(callback)
        Mockito.verify(choreographer, Mockito.times(2)).removeFrameCallback(callback)
    }
}
