package com.mytvb.core.ui.base

import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class ReorderListTest {
    private val list = mock(RecyclerView::class.java)
    private val adapter = mock(RecyclerView.Adapter::class.java)
    private val tasks = mutableListOf<Runnable>()
    private val order = ReorderList(list)

    init {
        doReturn(adapter).`when`(list).adapter
        doReturn(7).`when`(adapter).itemCount
        doReturn(true).`when`(list).isShown
        doAnswer { tasks.add(it.getArgument(0)) }.`when`(list).post(any())
        doAnswer { tasks.remove(it.getArgument<Runnable>(0)) }.`when`(list).removeCallbacks(any())
    }

    @Test fun rapidStepsRebindOnlyTheHighlightAndScrollToTheLastTarget() {
        repeat(100) { n ->
            order.highlight(n % 2, (n + 1) % 2)
            order.scrollTo((n + 1) % 2)
        }
        verify(adapter, times(100)).notifyItemRangeChanged(0, 2, ReorderList.Update.HIGHLIGHT)
        verify(adapter, never()).notifyDataSetChanged()
        verify(list, times(1)).post(any())
        tasks.single().run()
        verify(list).scrollToPosition(0)
    }

    @Test fun footerAndResetButtonNeverBecomeAdapterIndices() {
        order.highlight(-1, 0)
        order.highlight(6, 7)
        order.highlight(2, 5)
        for (row in listOf(0, 2, 5, 6)) verify(adapter).notifyItemChanged(row, ReorderList.Update.HIGHLIGHT)
        verify(adapter, never()).notifyItemChanged(eq(-1), any())
        verify(adapter, never()).notifyItemChanged(eq(7), any())
        order.scrollTo(-1)
        tasks.removeAt(0).run()
        order.scrollTo(7)
        tasks.removeAt(0).run()
        verify(list).scrollToPosition(0)
        verify(list).scrollToPosition(6)
    }

    @Test fun movingARowOnlyRenumbersTheAffectedInterval() {
        order.moved(1, 2)
        order.moved(5, 1)
        order.moved(4, 4)
        val calls = inOrder(adapter)
        calls.verify(adapter).notifyItemMoved(1, 2)
        calls.verify(adapter).notifyItemRangeChanged(1, 2, ReorderList.Update.NUMBER)
        calls.verify(adapter).notifyItemMoved(5, 1)
        calls.verify(adapter).notifyItemRangeChanged(1, 5, ReorderList.Update.NUMBER)
        calls.verifyNoMoreInteractions()
    }

    @Test fun detachCancelsPostedScrollAndAStaleTaskCannotStealTheNextOne() {
        order.scrollTo(3)
        val old = tasks.single()
        verify(list).addOnAttachStateChangeListener(order)
        order.onViewDetachedFromWindow(list)
        assertTrue(tasks.isEmpty())
        order.scrollTo(4)
        old.run()
        verify(list, never()).scrollToPosition(anyInt())
        tasks.single().run()
        verify(list).scrollToPosition(4)
    }

    @Test fun targetsFollowTheCurrentRowCountAndSkipHiddenOrEmptyLists() {
        order.scrollTo(6)
        doReturn(2).`when`(adapter).itemCount
        tasks.removeAt(0).run()
        verify(list).scrollToPosition(1)
        clearInvocations(list)
        order.scrollTo(0)
        doReturn(false).`when`(list).isShown
        tasks.removeAt(0).run()
        doReturn(true).`when`(list).isShown
        order.scrollTo(0)
        doReturn(0).`when`(adapter).itemCount
        tasks.removeAt(0).run()
        verify(list, never()).scrollToPosition(anyInt())
    }
}
