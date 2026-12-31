package com.mytvb.core.ui.tab

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class TabNavigationTest {
    private val bar = mock(TabLayout::class.java)
    private val pager = mock(ViewPager2::class.java)
    private val strip = mock(ViewGroup::class.java)
    private val content = mock(View::class.java)
    private val screen = mock(View::class.java)
    // Android 允许同一个 Runnable 分别排在下一帧和动画结束时。
    private val queue = mutableListOf<Pair<Runnable, Long>>()
    private var now = 0L
    private var focused: View? = null
    private var selection = 0
    private val tabs = MutableList(8) { makeTab() }

    private fun trackTags(v: View) {
        val tags = mutableMapOf<Int, Any?>()
        doAnswer { tags[it.getArgument<Int>(0)] }.`when`(v).getTag(anyInt())
        doAnswer { tags[it.getArgument(0)] = it.getArgument(1); null }.`when`(v).setTag(anyInt(), any())
    }

    private fun makeTab(): View {
        val v = mock(View::class.java)
        trackTags(v)
        val context = mock(Context::class.java, RETURNS_DEEP_STUBS)
        doReturn(context).`when`(v).context
        doReturn(strip).`when`(v).parent
        var background: Drawable? = null
        doAnswer { background = it.getArgument(0); null }.`when`(v).background = any()
        doAnswer { background }.`when`(v).background
        doReturn(true).`when`(v).isFocusable
        doReturn(true).`when`(v).isClickable
        doReturn(true).`when`(v).isAttachedToWindow
        doReturn(true).`when`(v).isShown
        doReturn(true).`when`(v).hasWindowFocus()
        doAnswer { focused === v }.`when`(v).hasFocus()
        doAnswer { focused = v; true }.`when`(v).requestFocus()
        return v
    }

    init {
        trackTags(bar)
        doReturn(strip).`when`(bar).getChildAt(0)
        doAnswer { tabs.size }.`when`(strip).childCount
        doAnswer { tabs.getOrNull(it.getArgument(0)) }.`when`(strip).getChildAt(anyInt())
        doAnswer { tabs.indexOf(it.getArgument(0)) }.`when`(strip).indexOfChild(any())
        doReturn(screen).`when`(bar).rootView
        doReturn(true).`when`(bar).hasWindowFocus()
        doReturn(true).`when`(bar).isAttachedToWindow
        doAnswer { focused }.`when`(screen).findFocus()
        doReturn(pager).`when`(content).parent
        doReturn(true).`when`(content).isAttachedToWindow
        doReturn(true).`when`(content).isShown
        doAnswer { selection }.`when`(bar).selectedTabPosition
        doAnswer { selection }.`when`(pager).currentItem
        doAnswer { selection = it.getArgument(0); null }.`when`(pager).setCurrentItem(anyInt(), anyBoolean())
        doAnswer { queue.add(it.getArgument<Runnable>(0) to now) }.`when`(bar).post(any())
        doAnswer { queue.add(it.getArgument<Runnable>(0) to now + it.getArgument<Long>(1)) }
            .`when`(bar).postDelayed(any(), anyLong())
        doAnswer { call -> queue.removeAll { it.first === call.getArgument<Runnable>(0) } }
            .`when`(bar).removeCallbacks(any())
    }

    private fun setup() {
        bar.enableTouchNavigation(pager, onNavigateDown = { focused = content; true })
        advance(0)
        focused = tabs[0]
    }

    private fun advance(ms: Long) {
        now += ms
        queue.filter { it.second <= now }.sortedBy { it.second }.forEach {
            if (queue.remove(it)) it.first.run()
        }
    }

    private fun listener(view: View, name: String) = mockingDetails(view).invocations
        .last { it.method.name == name }.arguments[0]

    private fun key(tab: View, code: Int, repeatCount: Int = 0) {
        val dispatch = listener(tab, "setOnKeyListener") as View.OnKeyListener
        val e = mock(KeyEvent::class.java)
        doReturn(KeyEvent.ACTION_DOWN).`when`(e).action
        doReturn(repeatCount).`when`(e).repeatCount
        assertTrue(dispatch.onKey(tab, code, e))
    }

    @Test fun holdingConfirmDoesNotTurnAScrollToTopIntoARefresh() {
        var presses = 0
        bar.enableTouchNavigation(pager, onTabReselected = { presses++ })
        focused = tabs[0]
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 1)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER, repeatCount = 2)
        assertEquals(1, presses)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(2, presses)
    }

    private fun layout() {
        val listener = listener(bar, "addOnLayoutChangeListener") as View.OnLayoutChangeListener
        listener.onLayoutChange(bar, 0, 0, 1280, 60, 0, 0, 1280, 60)
    }

    @Test fun goingDownAfterConfirmKeepsContentFocusPastTheAnimationDeadline() {
        setup()
        key(tabs[1], KeyEvent.KEYCODE_ENTER)
        assertEquals(1, selection)
        assertSame(tabs[1], focused)
        advance(0)
        key(tabs[1], KeyEvent.KEYCODE_DPAD_DOWN)
        assertSame(content, focused)
        advance(310)
        assertSame(content, focused)
    }

    @Test fun movingLeftOrRightCancelsTheOldTabRestoreEvenBeforeTheNextFrame() {
        setup()
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_RIGHT)
        advance(0)
        assertSame(tabs[1], focused)
        advance(310)
        assertSame(tabs[1], focused)
    }

    @Test fun restorationStillWorksIfAViewPagerRebuildTemporarilyLosesFocus() {
        setup()
        key(tabs[2], KeyEvent.KEYCODE_ENTER)
        focused = null
        advance(0)
        assertSame(tabs[2], focused)
        focused = content
        advance(310)
        assertSame(tabs[2], focused)
    }

    @Test fun animationCompletionCannotRefocusAReplacementAtTheSameIndex() {
        setup()
        key(tabs[0], KeyEvent.KEYCODE_ENTER)
        advance(0)
        tabs[0] = makeTab()
        layout()
        focused = content
        advance(310)
        assertSame(content, focused)
    }

    @Test fun repeatedLayoutOfUnchangedTabsDoesNotRecreateTheBackgroundOrKeyListeners() {
        setup()
        repeat(100) { layout() }
        val views = tabs.sumOf { tab -> mockingDetails(tab).invocations.count { it.method.name == "setBackground" } }
        assertEquals(8, views)
        for (tab in tabs) verify(tab).setOnKeyListener(any())
        val replacement = makeTab()
        tabs[2] = replacement
        layout()
        verify(replacement).setOnKeyListener(any())
        key(replacement, KeyEvent.KEYCODE_ENTER)
        assertEquals(2, selection)
    }

    @Test fun rebindingCancelsThePreviousPagerAndOnlyUsesTheLatestCallbacks() {
        var old = 0
        var current = 0
        repeat(20) { bar.enableTouchNavigation(pager, onNavigateDown = { old++; true }) }
        bar.enableTouchNavigation(pager, onNavigateDown = { current++; true })
        assertEquals(1, queue.size)
        advance(0)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0, old)
        assertEquals(1, current)
    }

    @Test fun detachAndReattachDropsOldRestoresAndKeepsTheNavigation() {
        setup()
        key(tabs[1], KeyEvent.KEYCODE_ENTER)
        val dispatched = queue.first().first
        val listeners = mockingDetails(bar).invocations
            .filter { it.method.name == "addOnAttachStateChangeListener" }
            .map { it.arguments[0] as View.OnAttachStateChangeListener }
        listeners.forEach { it.onViewDetachedFromWindow(bar) }
        listeners.forEach { it.onViewAttachedToWindow(bar) }
        focused = content
        dispatched.run()
        advance(310)
        assertSame(content, focused)
        key(tabs[1], KeyEvent.KEYCODE_ENTER)
        focused = null
        advance(0)
        assertSame(tabs[1], focused)
    }

    @Test fun switchingToTouchOrLosingTheWindowAbandonsBothRestores() {
        setup()
        for (touch in listOf(false, true)) {
            key(tabs[1], KeyEvent.KEYCODE_ENTER)
            focused = content
            doReturn(touch).`when`(bar).isInTouchMode
            doReturn(touch).`when`(bar).hasWindowFocus()
            advance(0)
            assertSame(content, focused)
            doReturn(false).`when`(bar).isInTouchMode
            doReturn(true).`when`(bar).hasWindowFocus()
            advance(310)
            assertSame(content, focused)
        }
    }

    @Test fun reconfiguringInsideAReselectCallbackInvalidatesTheOldPager() {
        bar.enableTouchNavigation(pager, onTabReselected = {
            bar.enableDirectTabNavigation()
            focused = content
        })
        advance(0)
        key(tabs[0], KeyEvent.KEYCODE_DPAD_CENTER)
        advance(310)
        assertSame(content, focused)
    }

    @Test fun rebuildingTheBackgroundOrMovingARecycledTabRefreshesOnlyWhatChanged() {
        setup()
        val moved = tabs.removeAt(2)
        tabs.add(5, moved)
        tabs[1].background = mock(Drawable::class.java)
        layout()
        verify(tabs[1], times(2)).setOnKeyListener(any())
        verify(moved, times(1)).setOnKeyListener(any())
        key(moved, KeyEvent.KEYCODE_ENTER)
        assertEquals(5, selection)
    }
}
