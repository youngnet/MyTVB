package com.mytvb.feature.dynamic

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.model.user.FollowingModel
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class DynamicRowSelectionTest {
    private val adapter = mock(DynamicUpAdapter::class.java, CALLS_REAL_METHODS)
    private val holder = mock(DynamicUpAdapter.ViewHolder::class.java)
    private val view = mock(View::class.java)
    private val rows = arrayListOf(FollowingModel(11), FollowingModel(21), FollowingModel(31))

    init {
        DynamicUpAdapter::class.java.getDeclaredField("items").apply { isAccessible = true }.set(adapter, rows)
        RecyclerView.ViewHolder::class.java.getField("itemView").apply { isAccessible = true }.set(holder, view)
        doNothing().`when`(adapter).notifyItemChanged(anyInt(), any())
        doNothing().`when`(adapter).notifyItemChanged(anyInt())
        doNothing().`when`(adapter).notifyItemRangeChanged(anyInt(), anyInt())
    }

    private fun changes() = mockingDetails(adapter).invocations.filter { it.method.name == "notifyItemChanged" }
    private fun bindChanges() {
        for (change in changes()) {
            val position = change.arguments[0] as Int
            val payloads = change.arguments.drop(1).filterNotNull().toMutableList()
            adapter.onBindViewHolder(holder, position, payloads)
        }
    }

    @Test fun selectingTheCurrentAuthorDoesNotRepeatImageAndLabelWork() {
        repeat(100) { adapter.setSelectedPosition(0) }
        assertTrue(changes().isEmpty())
    }

    @Test fun enabledAvatarsOnlyChangeSelectionWithoutRebindingTheAuthor() {
        adapter.setAvatarLoadsEnabled(true)
        repeat(100) { n ->
            clearInvocations(adapter)
            adapter.setSelectedPosition(1 - n % 2)
            assertEquals(2, changes().size)
            bindChanges()
        }
        verify(view, times(100)).isSelected = true
        verify(view, times(100)).isSelected = false
        verifyNoInteractions(holder)
    }

    @Test fun deferredAvatarsStillRebindBothRowsAndUnknownChangesUseTheFullPath() {
        adapter.setSelectedPosition(1)
        bindChanges()
        verify(holder).bind(rows[0], false)
        verify(holder).bind(rows[1], true)
        adapter.setAvatarLoadsEnabled(true)
        val selection = changes().first().arguments[1]
        adapter.onBindViewHolder(holder, 1, mutableListOf(selection, Any()))
        adapter.onBindViewHolder(holder, 1, mutableListOf())
        verify(holder, times(3)).bind(rows[1], true)
    }
}
