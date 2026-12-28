package com.mytvb.feature.kids

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class KidListFocusTest {
    private val grid = mock(RecyclerView::class.java)
    private val row = mock(View::class.java)
    private val actions = mock(ViewGroup::class.java)
    private var tabRequests = 0

    private fun up() = focusAboveKidList(grid, actions) { tabRequests++; true }

    private fun focusAt(manager: RecyclerView.LayoutManager, position: Int) {
        `when`(grid.layoutManager).thenReturn(manager)
        `when`(grid.focusedChild).thenReturn(row)
        `when`(row.parent).thenReturn(grid)
        `when`(grid.getChildAdapterPosition(row)).thenReturn(position)
    }

    @Test fun everyColumnReturnsToCurrentTabOnlyFromFirstRow() {
        val manager = mock(GridLayoutManager::class.java)
        `when`(manager.spanSizeLookup).thenReturn(GridLayoutManager.DefaultSpanSizeLookup())
        for (columns in listOf(1, 2, 4, 6)) {
            `when`(manager.spanCount).thenReturn(columns)
            tabRequests = 0
            for (position in 0 until columns * 2) {
                focusAt(manager, position)
                assertEquals(position < columns, up())
            }
            assertEquals(columns, tabRequests)
        }
    }

    @Test fun moduleUsesOuterRowAndLeavesOtherFocusAlone() {
        val manager = mock(LinearLayoutManager::class.java)
        `when`(manager.orientation).thenReturn(RecyclerView.VERTICAL)
        assertFalse(up())
        focusAt(manager, RecyclerView.NO_POSITION)
        assertFalse(up())
        focusAt(manager, 1)
        assertFalse(up())
        focusAt(manager, 0)
        assertTrue(up())
        assertEquals(1, tabRequests)
    }

    @Test fun availableActionComesBeforeTabAndDisabledActionIsSkipped() {
        val manager = mock(LinearLayoutManager::class.java)
        `when`(manager.orientation).thenReturn(RecyclerView.VERTICAL)
        focusAt(manager, 0)
        val edit = mock(View::class.java)
        `when`(actions.childCount).thenReturn(1)
        `when`(actions.getChildAt(0)).thenReturn(edit)
        `when`(edit.isAttachedToWindow).thenReturn(true)
        `when`(edit.isShown).thenReturn(true)
        `when`(edit.isFocusable).thenReturn(true)
        assertTrue(up())
        assertEquals(1, tabRequests)

        `when`(edit.isEnabled).thenReturn(true)
        `when`(edit.isFocused).thenReturn(false, true)
        assertTrue(up())
        verify(edit).requestFocus()
        assertEquals(1, tabRequests)

        `when`(actions.hasFocus()).thenReturn(true)
        `when`(grid.focusedChild).thenReturn(null)
        assertTrue(up())
        assertEquals(2, tabRequests)
    }
}
