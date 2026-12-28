package com.mytvb.feature.player

import android.view.View
import android.view.ViewPropertyAnimator
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.focus.focusListRow
import com.mytvb.databinding.PlayerRelatedTrayBinding
import com.mytvb.ui.adapter.VideoAdapter
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito.*

class PlayerRelatedTrayFocusTest {
    private val root = mock(FrameLayout::class.java, RETURNS_DEEP_STUBS)
    private val close = mock(AppCompatImageView::class.java)
    private val cards = mock(RecyclerView::class.java)
    private val content = mock(View::class.java)
    private val pending = mutableListOf<Runnable>()
    private val tray: PlayerRelatedTray
    private val guard: ViewTreeObserver.OnGlobalFocusChangeListener
    private val outside = mock(View::class.java)
    private var focused = false
    private var visible = true
    private var tag: Any? = null

    init {
        val binding = mock(PlayerRelatedTrayBinding::class.java)
        doReturn(root).`when`(binding).root
        for ((name, value) in mapOf("buttonCloseRelated" to close, "recyclerViewRelated" to cards, "relatedContent" to content)) {
            binding.javaClass.getField(name).apply { isAccessible = true }.set(binding, value)
        }
        doReturn(mock(ViewPropertyAnimator::class.java, RETURNS_SELF)).`when`(content).animate()
        doAnswer { focused }.`when`(root).hasFocus()
        doAnswer { if (visible) View.VISIBLE else View.GONE }.`when`(root).visibility
        doAnswer { visible = it.getArgument<Int>(0) == View.VISIBLE; null }.`when`(root).visibility = anyInt()
        doReturn(true).`when`(root).isShown
        doReturn(true).`when`(root).hasWindowFocus()
        doAnswer { pending.add(it.getArgument(0)) }.`when`(root).post(any())
        doAnswer { pending.remove(it.getArgument<Runnable>(0)) }.`when`(root).removeCallbacks(any())
        tray = mockConstruction(VideoAdapter::class.java).use { PlayerRelatedTray(binding) {} }
        guard = tray.javaClass.getDeclaredField("focusGuard").apply { isAccessible = true }.get(tray)
            as ViewTreeObserver.OnGlobalFocusChangeListener
        doReturn(tray.adapter).`when`(cards).adapter
        doReturn(10).`when`(tray.adapter).itemCount
        doReturn(10).`when`(tray.adapter).contentCount()
        doReturn(mock(ViewTreeObserver::class.java)).`when`(cards).viewTreeObserver
        doAnswer { tag }.`when`(cards).getTag(R.id.tag_pending_row_focus)
        doAnswer { tag = it.getArgument(1); null }.`when`(cards).setTag(eq(R.id.tag_pending_row_focus), any())
    }

    @Test fun successiveOutsideFocusEventsQueueOneRestore() {
        repeat(100) { guard.onGlobalFocusChanged(null, outside) }
        pending.single().run()
        verify(root, times(1)).post(any())
        verify(cards).scrollToPosition(0)
    }

    @Test fun closingAndReopeningDoesNotReviveThePreviousFocusRequest() {
        guard.onGlobalFocusChanged(null, outside)
        val old = pending.single()
        cards.focusListRow(3)
        tray.hide()
        assertFalse(visible)
        assertTrue(pending.isEmpty())
        assertNull(tag)
        visible = true
        guard.onGlobalFocusChanged(null, outside)
        old.run()
        verify(cards, never()).scrollToPosition(0)
        pending.single().run()
        verify(cards).scrollToPosition(0)
        tray.release()
        assertNull(tag)
        verify(cards).adapter = null
    }

    @Test fun closingButtonTakesPriorityOverCardAndWindowWithoutFocusNeverReclaimsSelection() {
        cards.focusListRow(6)
        guard.onGlobalFocusChanged(null, outside)
        focused = true
        guard.onGlobalFocusChanged(outside, close)
        assertTrue(pending.isEmpty())
        assertNull(tag)
        focused = false
        guard.onGlobalFocusChanged(close, outside)
        doReturn(false).`when`(root).hasWindowFocus()
        pending.single().run()
        verify(cards, never()).scrollToPosition(0)
    }

    @Test fun releasingAnInvisibleTrayDoesNotStartAnAnimatorOrScroll() {
        visible = false
        cards.focusListRow(6)
        tray.release()
        assertNull(tag)
        verify(content, never()).animate()
        verify(cards, never()).stopScroll()
        verify(cards).adapter = null
    }
}
