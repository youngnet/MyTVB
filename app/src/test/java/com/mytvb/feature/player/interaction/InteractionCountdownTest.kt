package com.mytvb.feature.player.interaction

import android.content.Context
import android.content.res.Resources
import android.os.CountDownTimer
import android.util.DisplayMetrics
import com.mytvb.R
import com.mytvb.core.ui.base.ScaledTextView
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class InteractionCountdownTest {
    private val type = InteractionOverlayView::class.java
    private val host = Mockito.mock(type, Mockito.CALLS_REAL_METHODS)
    private val context = Mockito.mock(Context::class.java)
    private val resources = Mockito.mock(Resources::class.java)
    private val engine = Mockito.mock(InteractionEngine::class.java)

    init {
        Mockito.`when`(resources.displayMetrics).thenReturn(DisplayMetrics())
        Mockito.doReturn(resources).`when`(host).resources
        Mockito.doReturn(context).`when`(host).context
        host.setEngine(engine)
    }

    private fun labels() = Mockito.mockConstruction(ScaledTextView::class.java) { view, _ ->
        Mockito.`when`(view.resources).thenReturn(resources)
        Mockito.`when`(view.context).thenReturn(context)
    }

    private fun start(): CountDownTimer {
        type.getDeclaredMethod("startCountdown", Long::class.javaPrimitiveType, List::class.java)
            .apply { isAccessible = true }.invoke(host, 5L, emptyList<Any>())
        return type.getDeclaredField("countDownTimer").apply { isAccessible = true }.get(host) as CountDownTimer
    }

    @Test fun cancellingTenTimesRemovesAllTenLabelsAndBlocksLateCallbacks() {
        labels().use { views ->
            repeat(10) {
                val old = start()
                host.hideAll()
                old.onFinish()
            }
            assertEquals(10, views.constructed().size)
            for (label in views.constructed()) {
                Mockito.verify(host).addView(label)
                Mockito.verify(host).removeView(label)
            }
            Mockito.verifyNoInteractions(engine)
        }
    }

    @Test fun anExactSecondDoesNotGainAnExtraSecondAndOldTicksCannotWrite() {
        labels().use { views ->
            val first = start()
            first.onTick(5_000)
            first.onTick(4_999)
            first.onTick(4_000)
            first.onTick(3_999)
            val second = start()
            first.onTick(1_000)
            first.onFinish()
            Mockito.verify(host).removeView(views.constructed().first())
            Mockito.verify(host, Mockito.never()).removeView(views.constructed().last())
            val seconds = Mockito.mockingDetails(context).invocations
                .filter { it.method.name == "getString" && it.arguments[0] == R.string.player_choice_countdown }
                .map { it.arguments[1] }
            assertEquals(listOf(5L, 4L, 5L), seconds)
            host.release()
            second.onFinish()
            Mockito.verify(host).removeView(views.constructed().last())
            Mockito.verifyNoInteractions(engine)
        }
    }

    @Test fun aCompletedCountdownCanOnlySelectOnce() {
        labels().use { views ->
            val timer = start()
            timer.onFinish()
            timer.onFinish()
            Mockito.verify(engine).getDefaultChoice(emptyList())
            Mockito.verify(host).removeView(views.constructed().single())
        }
    }
}
