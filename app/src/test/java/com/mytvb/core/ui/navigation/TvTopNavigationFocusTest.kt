package com.mytvb.core.ui.navigation

import android.content.Context
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.ViewPropertyAnimator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mytvb.R
import com.mytvb.core.ui.focus.FocusAutoSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.withSettings

class TvTopNavigationFocusTest {
    private val search = mock(ImageView::class.java)
    private val nav: TvTopNavigation
    private val actions = mutableListOf<Pair<Int, TvNavAction>>()
    private val pending = mutableMapOf<Runnable, Long>()
    private var now = 0L

    init {
        val context = mock(Context::class.java, RETURNS_DEEP_STUBS)
        nav = mock(TvTopNavigation::class.java, withSettings()
            .useConstructor(context, mock(AttributeSet::class.java))
            .defaultAnswer(CALLS_REAL_METHODS))
        doReturn(context).`when`(nav).context
        doReturn(search).`when`(nav).findViewById<ImageView>(R.id.button_search)
        doReturn(mock(LinearLayout::class.java)).`when`(nav).findViewById<LinearLayout>(R.id.tv_channels)
        nav.navigate = { label, action -> actions.add(label to action) }
        doAnswer {
            pending[it.getArgument(0)] = now + 16L
            null
        }.`when`(nav).postOnAnimation(any())
        doAnswer {
            pending[it.getArgument(0)] = now + it.getArgument<Long>(1)
            true
        }.`when`(nav).postDelayed(any(), anyLong())
        doAnswer { pending.remove(it.getArgument<Runnable>(0)) != null }.`when`(nav).removeCallbacks(any())
    }

    private fun advance(ms: Long) {
        now += ms
        pending.filterValues { it <= now }.keys.forEach { task ->
            if (pending.remove(task) != null) task.run()
        }
    }

    private fun View.focus(focused: Boolean) {
        val listener = ArgumentCaptor.forClass(View.OnFocusChangeListener::class.java)
        verify(this).onFocusChangeListener = listener.capture()
        doReturn(mock(ViewPropertyAnimator::class.java, RETURNS_SELF)).`when`(this).animate()
        doReturn(focused).`when`(this).hasFocus()
        doReturn(true).`when`(this).hasWindowFocus()
        doReturn(true).`when`(this).isShown
        listener.value.onFocusChange(this, focused)
    }

    private fun View.click() {
        val listener = ArgumentCaptor.forClass(View.OnClickListener::class.java)
        verify(this).setOnClickListener(listener.capture())
        listener.value.onClick(this)
    }

    private fun View.pressDown() {
        val key = ArgumentCaptor.forClass(View.OnKeyListener::class.java)
        verify(this).setOnKeyListener(key.capture())
        val down = mock(KeyEvent::class.java)
        doReturn(KeyEvent.ACTION_DOWN).`when`(down).action
        assertTrue(key.value.onKey(this, KeyEvent.KEYCODE_DPAD_DOWN, down))
    }

    @Test fun rapidStepsAcrossFramesPreviewOnlyTheLastChannelAfterItSettles() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend, R.string.hot, R.string.animation))
            val (_, hot, dynamic, animation) = buttons.constructed()
            // 来回经过同一频道也要重新计时，不能由上次停留的任务提前触发。
            for (channel in listOf(hot, dynamic, animation, dynamic)) {
                channel.focus(true)
                advance(80)
                channel.focus(false)
            }
            animation.focus(true)
            assertEquals(1, pending.size)
            advance(FocusAutoSwitch.DWELL_DELAY_MS - 1)
            assertTrue("停稳前不应触发预览：$actions", actions.isEmpty())
            advance(1)
            assertEquals(listOf(R.string.animation to TvNavAction.PREVIEW), actions)
        }
    }

    @Test fun returningToTheActiveTabOrMovingToMoreCancelsPreview() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend, R.string.history))
            val (recommend, dynamic, more) = buttons.constructed()
            for (target in listOf(recommend, more)) {
                dynamic.focus(true)
                advance(80)
                dynamic.focus(false)
                target.focus(true)
                assertTrue(pending.isEmpty())
                advance(FocusAutoSwitch.DWELL_DELAY_MS)
                target.focus(false)
            }
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun previewRechecksWindowFocusAndCurrentChannelBeforeNavigating() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend))
            val (recommend, dynamic) = buttons.constructed()
            dynamic.focus(true)
            doReturn(false).`when`(dynamic).hasWindowFocus()
            advance(FocusAutoSwitch.DWELL_DELAY_MS)
            dynamic.focus(false)
            nav.update(R.string.dynamic, false)
            recommend.focus(true)
            nav.update(R.string.recommend, false)
            advance(FocusAutoSwitch.DWELL_DELAY_MS)
            assertTrue(actions.isEmpty())
        }
    }

    @Test fun selectAndDownActImmediatelyWithoutTrailingPreview() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend, R.string.hot))
            val (_, hot, dynamic) = buttons.constructed()
            hot.focus(true)
            hot.click()
            assertEquals(listOf(R.string.hot to TvNavAction.SELECT), actions)
            advance(FocusAutoSwitch.DWELL_DELAY_MS)
            hot.focus(false)
            dynamic.focus(true)
            dynamic.pressDown()
            assertEquals(R.string.dynamic to TvNavAction.DOWN, actions.last())
            advance(FocusAutoSwitch.DWELL_DELAY_MS)
            assertEquals(2, actions.size)
        }
    }

    @Test fun backToCurrentChannelSeparatesReselectionFromResumingTheList() {
        mockConstruction(TextView::class.java).use { buttons ->
            val home = listOf(R.string.recommend, R.string.hot, R.string.animation, R.string.film_and_television)
            nav.setEntryVisible(3, true)
            nav.configure(home)
            for ((label, button) in TvDestinations.tabs(home, setOf(3)).zip(buttons.constructed())) {
                nav.update(label, label == R.string.recommend)
                button.focus(true)
                advance(FocusAutoSwitch.DWELL_DELAY_MS)
                assertTrue(actions.isEmpty())
                button.click()
                button.pressDown()
                assertEquals(listOf(label to TvNavAction.RESELECT, label to TvNavAction.DOWN), actions)
                button.focus(false)
                actions.clear()
            }
        }
    }

    @Test fun confirmingAPreviewEntersContentAndReturningThenConfirmingReselects() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend, R.string.hot))
            val hot = buttons.constructed()[1]
            hot.focus(true)
            advance(FocusAutoSwitch.DWELL_DELAY_MS)
            nav.update(R.string.hot, false)
            hot.click()
            hot.focus(false)
            hot.focus(true)
            hot.click()
            assertEquals(listOf(
                R.string.hot to TvNavAction.PREVIEW,
                R.string.hot to TvNavAction.SELECT,
                R.string.hot to TvNavAction.RESELECT
            ), actions)
        }
    }

    @Test fun upFromContentOffersOnlyTheActiveChannelOrItsParentEntry() {
        mockConstruction(TextView::class.java).use { buttons ->
            nav.configure(listOf(R.string.recommend, R.string.history))
            val (recommend, dynamic, more) = buttons.constructed()
            val targets = arrayListOf<View>()
            nav.update(R.string.dynamic, false)
            nav.addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
            verify(dynamic).addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
            verify(recommend, never()).addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
            verify(more, never()).addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)

            nav.update(R.string.history, false)
            nav.addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
            verify(more).addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)

            nav.update(R.string.search, false)
            nav.addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
            verify(search).addFocusables(targets, View.FOCUS_UP, View.FOCUSABLES_ALL)
        }
    }
}
