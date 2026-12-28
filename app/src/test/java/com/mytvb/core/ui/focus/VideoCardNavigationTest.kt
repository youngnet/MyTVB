package com.mytvb.core.ui.focus

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.core.ui.focus.tv.TvFocusableAdapter
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class VideoCardNavigationTest {
    private val list = mock(RecyclerView::class.java)
    private val data = mock(RecyclerView.Adapter::class.java)
    private val layout = mock(LinearLayoutManager::class.java)
    private val card = mock(View::class.java)
    private val screen = mock(View::class.java)
    private val next = mock(View::class.java)
    private var focus: View? = card
    private var bound = false
    private val jobs = mutableListOf<Runnable>()
    private val attachments = mutableListOf<View.OnAttachStateChangeListener>()
    private val guards = mutableListOf<RecyclerView.OnChildAttachStateChangeListener>()
    private val event = mock(KeyEvent::class.java)

    private fun mockTags(view: View) {
        val tags = mutableMapOf<Int, Any?>()
        doAnswer { tags[it.getArgument<Int>(0)] }.`when`(view).getTag(anyInt())
        doAnswer { tags[it.getArgument(0)] = it.getArgument(1); null }.`when`(view).setTag(anyInt(), any())
    }

    init {
        mockTags(list)
        mockTags(card)
        doReturn(list).`when`(card).parent
        doReturn(data).`when`(list).adapter
        doReturn(8).`when`(data).itemCount
        doReturn(layout).`when`(list).layoutManager
        doReturn(RecyclerView.HORIZONTAL).`when`(layout).orientation
        doReturn(0).`when`(list).getChildAdapterPosition(card)
        doReturn(KeyEvent.ACTION_DOWN).`when`(event).action
        doAnswer { focus }.`when`(screen).findFocus()
        for (v in listOf(list, card, next)) {
            doReturn(screen).`when`(v).rootView
            doReturn(true).`when`(v).isAttachedToWindow
            doReturn(true).`when`(v).isShown
            doReturn(true).`when`(v).isFocusable
            doReturn(true).`when`(v).hasWindowFocus()
        }
        doAnswer { focus = next; true }.`when`(next).requestFocus()
        val cell = object : RecyclerView.ViewHolder(next) {}
        doAnswer { if (bound) cell else null }.`when`(list).findViewHolderForAdapterPosition(anyInt())
        doAnswer { jobs.add(it.getArgument(0)) }.`when`(list).post(any())
        doAnswer { jobs.remove(it.getArgument<Runnable>(0)) }.`when`(list).removeCallbacks(any())
        doAnswer { attachments.add(it.getArgument(0)); null }.`when`(list).addOnAttachStateChangeListener(any())
        doAnswer { attachments.remove(it.getArgument<View.OnAttachStateChangeListener>(0)); null }
            .`when`(list).removeOnAttachStateChangeListener(any())
        doAnswer { guards.add(it.getArgument(0)); null }.`when`(list).addOnChildAttachStateChangeListener(any())
        doAnswer { guards.remove(it.getArgument<RecyclerView.OnChildAttachStateChangeListener>(0)); null }
            .`when`(list).removeOnChildAttachStateChangeListener(any())
    }

    private fun reattach() {
        attachments.toList().forEach { it.onViewDetachedFromWindow(list) }
        attachments.toList().forEach { it.onViewAttachedToWindow(list) }
    }

    private fun key(code: Int = KeyEvent.KEYCODE_DPAD_RIGHT) {
        val call = mockingDetails(card).invocations.last { it.method.name == "setOnKeyListener" }
        assertTrue((call.arguments[0] as View.OnKeyListener).onKey(card, code, event))
    }

    @Test fun reattachingWithoutRebindingKeepsProtectionAndRebindingDoesNotAccumulateObservers() {
        VideoCardFocusHelper.bindSidebarExit(card)
        reattach()
        assertEquals(1, guards.size)
        repeat(100) {
            VideoCardFocusHelper.bindSidebarExit(card)
            reattach()
        }
        assertEquals(1, guards.size)
        assertEquals(1, attachments.size)
    }

    @Test fun onlyTheLastOffscreenRequestMayMoveFocus() {
        VideoCardFocusHelper.bindSidebarExit(card)
        repeat(100) { key() }
        assertEquals(1, jobs.size)
        bound = true
        jobs.single().run()
        assertSame(next, focus)
        verify(next).requestFocus()
        verify(layout).scrollToPositionWithOffset(1, 0)
    }

    @Test fun leavingForTheHeaderCancelsAQueuedMoveEvenWhenTheOldJobWasDequeued() {
        VideoCardFocusHelper.bindSidebarExit(card, onTopEdgeUp = { true })
        key()
        val stale = jobs.single()
        focus = mock(View::class.java)
        bound = true
        stale.run()
        verify(next, never()).requestFocus()
    }

    @Test fun anOldListOrSessionCannotMoveFocusInTheNewOne() {
        VideoCardFocusHelper.bindSidebarExit(card)
        key()
        val old = jobs.single()
        reattach()
        bound = true
        old.run()
        verify(next, never()).requestFocus()
        bound = false
        key()
        doReturn(mock(RecyclerView.Adapter::class.java)).`when`(list).adapter
        bound = true
        jobs.last().run()
        verify(next, never()).requestFocus()
    }

    @Test fun gridDownRequestsUseOneSameColumnTargetAndYieldToImmediateNavigation() {
        val grid = mock(GridLayoutManager::class.java)
        val spans = mock(GridLayoutManager.SpanSizeLookup::class.java)
        doReturn(grid).`when`(list).layoutManager
        doReturn(RecyclerView.VERTICAL).`when`(grid).orientation
        doReturn(3).`when`(grid).spanCount
        doReturn(spans).`when`(grid).spanSizeLookup
        doAnswer { it.getArgument<Int>(0) / 3 }.`when`(spans).getSpanGroupIndex(anyInt(), eq(3))
        doAnswer { it.getArgument<Int>(0) % 3 }.`when`(spans).getSpanIndex(anyInt(), eq(3))
        VideoCardFocusHelper.bindSidebarExit(card)
        repeat(100) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(1, jobs.size)
        verify(grid).scrollToPosition(3)
        val dispatched = jobs.single()
        bound = true
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        dispatched.run()
        verify(next).requestFocus()
        assertTrue(jobs.isEmpty())
    }

    @Test fun deferredRecoveryAfterDetachingACardOnlyRunsWhileFocusIsLost() {
        doReturn(RecyclerView.VERTICAL).`when`(layout).orientation
        doReturn(0).`when`(layout).findFirstVisibleItemPosition()
        doReturn(3).`when`(layout).findLastVisibleItemPosition()
        doReturn(true).`when`(list).isComputingLayout
        VideoCardFocusHelper.bindSidebarExit(card)
        bound = true
        guards.single().onChildViewDetachedFromWindow(card)
        focus = mock(View::class.java)
        jobs.removeAt(0).run()
        verify(next, never()).requestFocus()
        focus = card
        guards.single().onChildViewDetachedFromWindow(card)
        focus = null
        jobs.removeAt(0).run()
        verify(next).requestFocus()
    }

    @Test fun changingTheEntryAtTheSameIndexInvalidatesTheDelayedMove() {
        val adapter = mock(RecyclerView.Adapter::class.java,
            withSettings().extraInterfaces(TvFocusableAdapter::class.java))
        val identity = adapter as TvFocusableAdapter
        doReturn(8).`when`(adapter).itemCount
        doReturn(8).`when`(identity).focusableItemCount()
        doReturn(true).`when`(identity).isFocusablePosition(1)
        doReturn("first").`when`(identity).stableKeyAt(1)
        doReturn(adapter).`when`(list).adapter
        VideoCardFocusHelper.bindSidebarExit(card)
        key()
        doReturn("new").`when`(identity).stableKeyAt(1)
        bound = true
        jobs.removeAt(0).run()
        verify(next, never()).requestFocus()
        bound = false
        key()
        bound = true
        jobs.removeAt(0).run()
        verify(next).requestFocus()
    }

    @Test fun changingDirectionOrHandingTheKeyToThePageDropsTheOldRequest() {
        var consume = false
        VideoCardFocusHelper.bindSidebarExit(card, chainedListener = View.OnKeyListener { _, _, _ -> consume })
        key()
        val stale = jobs.single()
        consume = true
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(jobs.isEmpty())
        bound = true
        stale.run()
        verify(next, never()).requestFocus()
        bound = false
        consume = false
        key()
        doReturn(false).`when`(list).hasWindowFocus()
        bound = true
        jobs.single().run()
        verify(next, never()).requestFocus()
    }

    @Test fun aCardBoundManyTimesBeforeAttachingOnlyInstallsOneGuard() {
        val listeners = mutableListOf<View.OnAttachStateChangeListener>()
        doAnswer { listeners.add(it.getArgument(0)); null }.`when`(card).addOnAttachStateChangeListener(any())
        doAnswer { listeners.remove(it.getArgument<View.OnAttachStateChangeListener>(0)); null }
            .`when`(card).removeOnAttachStateChangeListener(any())
        doReturn(null).`when`(card).parent
        repeat(100) { VideoCardFocusHelper.bindSidebarExit(card) }
        assertEquals(1, listeners.size)
        doReturn(list).`when`(card).parent
        listeners.single().onViewAttachedToWindow(card)
        assertTrue(listeners.isEmpty())
        assertEquals(1, guards.size)
        assertEquals(1, attachments.size)
    }
}
