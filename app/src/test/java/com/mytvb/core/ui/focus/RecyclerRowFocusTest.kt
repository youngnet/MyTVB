package com.mytvb.core.ui.focus

import android.view.View
import android.view.ViewTreeObserver
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class RecyclerRowFocusTest {
    private val list = mock(RecyclerView::class.java)
    private val source = mock(RecyclerView.Adapter::class.java)
    private val observer = mock(ViewTreeObserver::class.java)
    private val draws = mutableSetOf<ViewTreeObserver.OnPreDrawListener>()
    private val attaches = mutableSetOf<View.OnAttachStateChangeListener>()
    private val moves = mutableListOf<Int>()
    private var tag: Any? = null
    private var waiting = true
    private val cells = List(12) { position ->
        val view = mock(View::class.java)
        doAnswer { moves += position; true }.`when`(view).requestFocus()
        object : RecyclerView.ViewHolder(view) {}
    }

    init {
        doReturn(source).`when`(list).adapter
        doReturn(cells.size).`when`(source).itemCount
        doReturn(true).`when`(list).isShown
        doReturn(observer).`when`(list).viewTreeObserver
        doReturn(true).`when`(observer).isAlive
        doAnswer { waiting }.`when`(list).isLayoutRequested
        doAnswer { tag }.`when`(list).getTag(R.id.tag_pending_row_focus)
        doAnswer { tag = it.getArgument(1); null }.`when`(list).setTag(eq(R.id.tag_pending_row_focus), any())
        doAnswer { draws.add(it.getArgument(0)); null }.`when`(observer).addOnPreDrawListener(any())
        doAnswer { draws.remove(it.getArgument<ViewTreeObserver.OnPreDrawListener>(0)); null }
            .`when`(observer).removeOnPreDrawListener(any())
        doAnswer { attaches.add(it.getArgument(0)); null }.`when`(list).addOnAttachStateChangeListener(any())
        doAnswer { attaches.remove(it.getArgument<View.OnAttachStateChangeListener>(0)); null }
            .`when`(list).removeOnAttachStateChangeListener(any())
        doAnswer { if (waiting) null else cells[it.getArgument<Int>(0)] }
            .`when`(list).findViewHolderForAdapterPosition(anyInt())
    }

    private fun draw() {
        waiting = false
        draws.toList().forEach { assertTrue(it.onPreDraw()) }
        assertTrue(draws.isEmpty())
        assertTrue(attaches.isEmpty())
        assertNull(tag)
    }

    @Test fun rapidNavigationBeforeLayoutTransfersFocusOnlyOnce() {
        repeat(100) { list.focusListRow(it % 11) }
        assertEquals(1, draws.size)
        assertEquals(1, attaches.size)
        verify(observer, times(1)).addOnPreDrawListener(any())
        draw()
        assertEquals(listOf(0), moves)
    }

    @Test fun sameUnboundRowScrollsOnceAndAnAlreadyFocusedChildIsNotDisturbed() {
        repeat(100) { list.focusListRow(6) }
        verify(list).scrollToPosition(6)
        doReturn(true).`when`(cells[6].itemView).hasFocus()
        draw()
        list.focusListRow(6)
        assertTrue(moves.isEmpty())
        verify(list).scrollToPosition(6)
    }

    @Test fun newerImmediateRequestWinsEvenWhenTheOldCallbackWasAlreadyCopied() {
        list.focusListRow(7)
        val stale = draws.single()
        waiting = false
        list.focusListRow(2)
        stale.onPreDraw()
        draw()
        assertEquals(listOf(2), moves)
    }

    @Test fun detachedListCanReopenOnTheSameRowWithoutRunningOldWork() {
        list.focusListRow(4)
        val stale = draws.single()
        attaches.single().onViewDetachedFromWindow(list)
        assertTrue(draws.isEmpty())
        assertNull(tag)
        list.focusListRow(4)
        stale.onPreDraw()
        assertEquals(1, draws.size)
        draw()
        assertEquals(listOf(4), moves)
    }

    @Test fun replacingOrShrinkingTheListAndHidingTheMenuCancelTheHandoff() {
        list.focusListRow(9)
        doReturn(mock(RecyclerView.Adapter::class.java)).`when`(list).adapter
        draw()
        doReturn(source).`when`(list).adapter
        waiting = true
        list.focusListRow(7)
        doReturn(3).`when`(source).itemCount
        draw()
        waiting = true
        list.focusListRow(1)
        doReturn(false).`when`(list).isShown
        draw()
        assertTrue(moves.isEmpty())
    }

    @Test fun invalidTargetsAndExplicitCancellationRemoveAllPendingWork() {
        for (position in listOf(RecyclerView.NO_POSITION, cells.size)) {
            list.focusListRow(0)
            list.focusListRow(position)
            assertTrue(draws.isEmpty())
        }
        list.focusListRow(3)
        list.cancelRowFocus()
        list.cancelRowFocus()
        draw()
        assertTrue(moves.isEmpty())
    }
}
