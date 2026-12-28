package com.mytvb.ui.adapter

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.ui.adapter.VideoAdapter.VideoViewHolder
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.*

class VideoCoverDeferralTest {
    private val grid = mock(VideoAdapter::class.java, CALLS_REAL_METHODS)
    private val first = mock(VideoViewHolder::class.java)
    private val next = mock(VideoViewHolder::class.java)

    @Test fun ordinaryListsLoadImmediatelyEvenWithTheRecommendationGridHidden() {
        val other = mock(VideoAdapter::class.java, CALLS_REAL_METHODS)
        assertFalse(grid.deferCoverIfHidden(first))
        grid.deferCovers()
        assertFalse(other.deferCoverIfHidden(first))
        verifyNoInteractions(first)
    }

    @Test fun repeatedBindsAndAppendsLoadEachCoverOnceWhenBrowsing() {
        grid.deferCovers()
        assertTrue(grid.deferCoverIfHidden(first))
        grid.deferCovers()
        assertTrue(grid.deferCoverIfHidden(next))
        assertTrue(grid.deferCoverIfHidden(first))
        verify(first, times(2)).clearImage()
        verify(first, never()).loadDeferredCover(grid)
        grid.resumeCovers()
        grid.resumeCovers()
        verify(first).loadDeferredCover(grid)
        verify(next).loadDeferredCover(grid)
        assertFalse(grid.deferCoverIfHidden(next))
    }

    @Test fun recycledCardsAreDroppedAndCanJoinANewBatch() {
        grid.deferCovers()
        grid.deferCoverIfHidden(first)
        grid.deferCoverIfHidden(next)
        RecyclerView.ViewHolder::class.java.getField("itemView").apply { isAccessible = true }
            .set(first, mock(View::class.java))
        grid.onViewRecycled(first)
        grid.resumeCovers()
        verify(first, never()).loadDeferredCover(grid)
        verify(next).loadDeferredCover(grid)
        grid.deferCovers()
        grid.deferCoverIfHidden(first)
        grid.resumeCovers()
        verify(first).loadDeferredCover(grid)
        verify(next).loadDeferredCover(grid)
    }
}
