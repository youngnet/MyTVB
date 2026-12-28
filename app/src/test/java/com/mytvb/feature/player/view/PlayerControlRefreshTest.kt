package com.mytvb.feature.player.view

import android.animation.ValueAnimator
import android.os.Handler
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.TimeBar
import com.mytvb.core.common.format.NumberUtils
import java.util.concurrent.CopyOnWriteArraySet
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class PlayerControlRefreshTest {
    private val view = Mockito.mock(MyPlayerControlView::class.java, Mockito.CALLS_REAL_METHODS)
    private val bar = Mockito.mock(DefaultTimeBar::class.java, Mockito.CALLS_REAL_METHODS)
    private val played = Mockito.mock(TextView::class.java)
    private val left = Mockito.mock(TextView::class.java)
    private val type = MyPlayerControlView::class.java
    private val update = type.getDeclaredMethod("updateTimeText", Long::class.javaPrimitiveType)
        .apply { isAccessible = true }

    init {
        // JVM 中跳过 Android 布局构造，使用与控件一致的初始显示值。
        set("exoPosition", played)
        set("exoDuration", left)
        set("controlStyle", PlayerControlStyle.TV_VOD)
        set("shownDurationMs", 120_500L)
        set("shownPositionMs", C.TIME_UNSET)
        set("shownRemainingSecond", C.TIME_UNSET)
    }

    private fun set(name: String, value: Any) {
        type.getDeclaredField(name).apply { isAccessible = true }.set(view, value)
    }

    private fun call(name: String) {
        type.getDeclaredMethod(name).apply { isAccessible = true }.invoke(view)
    }

    private fun calls(target: Any, name: String) =
        Mockito.mockingDetails(target).invocations.filter { it.method.name == name }

    private fun texts(target: TextView) = calls(target, "setText").map { it.arguments.first().toString() }

    @Test fun positionAndDescriptionKeepFullPrecisionWithOneTextWritePerDisplayedSecond() {
        val times = (1..300).map { it * 200L }
        for (ms in times) {
            update.invoke(view, ms)
            bar.setPosition(ms)
            assertEquals(ms, bar.currentPositionMs())
        }
        val playedTexts = times.map(NumberUtils::formatTimeMs).distinct()
        assertEquals(61, playedTexts.size)
        assertEquals(playedTexts, texts(played))
        assertEquals(times.map { "−" + NumberUtils.formatTimeMs(120_500L - it) }.distinct(), texts(left))
        assertEquals(playedTexts, calls(bar, "setContentDescription").map { it.arguments.first() })
        assertEquals(300, calls(bar, "invalidate").size)
    }

    @Test fun durationAndPositionCanCrossDifferentBoundariesOrGoBackwards() {
        set("shownDurationMs", 0L)
        update.invoke(view, 0L)
        update.invoke(view, 0L)
        assertEquals(listOf(""), texts(left))
        set("shownDurationMs", 2_500L)
        call("updateRemainingTime")
        for (ms in listOf(500L, 501L, 999L, 1_000L, 2_501L, 3_600_999L, 500L)) update.invoke(view, ms)
        assertEquals(listOf(0L, 1L, 2L, 3_600L, 0L).map(NumberUtils::formatDuration), texts(played))
        assertEquals(listOf("") + listOf(2L, 1L, 0L, 2L).map { "−" + NumberUtils.formatDuration(it) }, texts(left))
        set("shownDurationMs", 0L)
        call("updateRemainingTime")
        assertEquals("", texts(left).last())
    }

    @Test fun firstZeroIsAnnouncedAndAnUnchangedPositionDoesNotRedraw() {
        bar.setPosition(0L)
        bar.setPosition(0L)
        bar.setPosition(1L)
        bar.setPosition(1_000L)
        bar.setPosition(10L)
        assertEquals(listOf(0L, 1L, 0L).map(NumberUtils::formatDuration),
            calls(bar, "setContentDescription").map { it.arguments.first() })
        assertEquals(4, calls(bar, "invalidate").size)
    }

    @Test fun repeatedBufferingKeepsTheFirstDeadlineAndIgnoresCancelledChecks() {
        val player = Mockito.mock(Player::class.java)
        val spinner = Mockito.mock(ProgressBar::class.java)
        Mockito.`when`(spinner.visibility).thenReturn(View.GONE)
        Mockito.`when`(player.playbackState).thenReturn(Player.STATE_BUFFERING)
        set("player", player)
        set("loadingProgressBar", spinner)
        call("updateLoadingState")
        assertTrue(calls(view, "postDelayed").isEmpty())
        set("attachedToWindow", true)
        repeat(100) { call("updateLoadingState") }
        val first = calls(view, "postDelayed").single().arguments
        assertEquals(1_000L, first[1])
        Mockito.`when`(player.playbackState).thenReturn(Player.STATE_READY)
        call("updateLoadingState")
        Mockito.verify(view).removeCallbacks(first[0] as Runnable)
        Mockito.`when`(player.playbackState).thenReturn(Player.STATE_BUFFERING)
        call("updateLoadingState")
        (first[0] as Runnable).run()
        Mockito.verify(spinner, Mockito.never()).visibility = View.VISIBLE
        (calls(view, "postDelayed").last().arguments[0] as Runnable).run()
        Mockito.verify(spinner).visibility = View.VISIBLE
        Mockito.`when`(spinner.visibility).thenReturn(View.VISIBLE)
        call("updateLoadingState")
        assertEquals(2, calls(view, "postDelayed").size)
        set("attachedToWindow", false)
        call("updateLoadingState")
        Mockito.verify(spinner).visibility = View.GONE
    }

    @Test fun hiddenAndDetachedControlsCannotRestartProgressWork() {
        val handler = Mockito.mock(Handler::class.java)
        val task = Runnable { call("refreshProgress") }
        set("player", Mockito.mock(Player::class.java))
        set("handler", handler)
        set("progressRunnable", task)
        view.startProgressUpdates()
        task.run()
        set("attachedToWindow", true)
        Mockito.doReturn(View.GONE).`when`(view).getVisibility()
        view.startProgressUpdates()
        task.run()
        assertTrue(calls(handler, "post").isEmpty())
        assertTrue(calls(handler, "postDelayed").isEmpty())
        Mockito.doReturn(View.VISIBLE).`when`(view).getVisibility()
        // 自身为 VISIBLE 但上级容器或窗口不可见时，也不能重新排队。
        view.startProgressUpdates()
        Mockito.doReturn(true).`when`(view).isShown
        Mockito.doReturn(View.GONE).`when`(view).windowVisibility
        view.startProgressUpdates()
        task.run()
        assertTrue(calls(handler, "post").isEmpty())
        assertTrue(calls(handler, "postDelayed").isEmpty())
        Mockito.doReturn(View.VISIBLE).`when`(view).windowVisibility
        view.startProgressUpdates()
        Mockito.verify(handler).post(task)
    }

    @Test fun detachingCancelsPendingKeyScrubWithoutCommittingIt() {
        val listener = Mockito.mock(TimeBar.OnScrubListener::class.java)
        val pending = Runnable {}
        fun field(name: String, value: Any) {
            DefaultTimeBar::class.java.getDeclaredField(name).apply { isAccessible = true }.set(bar, value)
        }
        field("scrubberAnimator", Mockito.mock(ValueAnimator::class.java))
        field("stopScrubbingRunnable", pending)
        field("listeners", CopyOnWriteArraySet(listOf(listener)))
        field("scrubbing", true)
        field("scrubberPosition", 4_567L)
        DefaultTimeBar::class.java.getDeclaredMethod("onDetachedFromWindow").apply { isAccessible = true }.invoke(bar)
        Mockito.verify(bar).removeCallbacks(pending)
        Mockito.verify(listener).onScrubStop(bar, 4_567L, true)
        Mockito.verifyNoMoreInteractions(listener)
    }
}
