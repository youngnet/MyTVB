package com.mytvb.core.ui.focus

import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class FocusAutoSwitchTest {
    private val timer = FocusAutoSwitch.Pending()
    private val tasks = linkedSetOf<Runnable>()
    private val listeners = linkedSetOf<View.OnAttachStateChangeListener>()
    private val selected = mutableListOf<String>()

    private fun tab() = mock(View::class.java).also { v ->
        doReturn(true).`when`(v).isAttachedToWindow
        doReturn(true).`when`(v).hasFocus()
        doReturn(true).`when`(v).hasWindowFocus()
        doReturn(true).`when`(v).isShown
        doAnswer { tasks.add(it.getArgument(0)) }.`when`(v).postDelayed(any(), eq(300L))
        doAnswer { tasks.remove(it.getArgument<Runnable>(0)) }.`when`(v).removeCallbacks(any())
        doAnswer { listeners.add(it.getArgument(0)); null }.`when`(v).addOnAttachStateChangeListener(any())
        doAnswer { listeners.remove(it.getArgument<View.OnAttachStateChangeListener>(0)); null }
            .`when`(v).removeOnAttachStateChangeListener(any())
    }

    private fun fire() = tasks.single().also { tasks.remove(it) }.run()

    @Test fun lateLossOrDetachOfPreviousTabCannotCancelAReacquiredTab() {
        val first = tab()
        val second = tab()
        timer.schedule(first) { fail() }
        val oldTask = tasks.single()
        val oldListener = listeners.single()
        timer.schedule(second) { fail() }
        timer.schedule(first) { selected += "A" }
        oldListener.onViewDetachedFromWindow(first)
        oldTask.run()
        timer.cancel(second)
        assertEquals(1, listeners.size)
        fire()
        assertEquals(listOf("A"), selected)
        assertTrue(listeners.isEmpty())
    }

    @Test fun detachedAndCancelledTabsDropTimersEvenIfTheCallbackHasAlreadyBeenDequeued() {
        val view = tab()
        timer.schedule(view) { fail() }
        val oldTask = tasks.single()
        listeners.single().onViewDetachedFromWindow(view)
        assertTrue(tasks.isEmpty())
        oldTask.run()
        timer.schedule(view) { fail() }
        timer.cancel()
        timer.cancel()
        assertTrue(listeners.isEmpty())
        assertTrue(tasks.isEmpty())
        doReturn(false).`when`(view).isAttachedToWindow
        timer.schedule(view) { fail() }
        assertTrue(tasks.isEmpty())
    }

    @Test fun checksVisibilityWindowAndFocusAtDelivery() {
        for (condition in 1..4) {
            val view = tab()
            timer.schedule(view) { fail() }
            when (condition) {
                1 -> doReturn(false).`when`(view).hasFocus()
                2 -> doReturn(false).`when`(view).hasWindowFocus()
                3 -> doReturn(false).`when`(view).isShown
                4 -> doReturn(false).`when`(view).isAttachedToWindow
            }
            fire()
            assertTrue(listeners.isEmpty())
        }
    }

    @Test fun postingFailureAndReentrantSelectionDoNotLoseNewWork() {
        val view = tab()
        doReturn(false).`when`(view).postDelayed(any(), anyLong())
        timer.schedule(view) { fail() }
        assertTrue(listeners.isEmpty())
        val next = tab()
        timer.schedule(next) {
            selected += "first"
            timer.schedule(next) { selected += "second" }
        }
        fire()
        fire()
        assertEquals(listOf("first", "second"), selected)
    }
}
