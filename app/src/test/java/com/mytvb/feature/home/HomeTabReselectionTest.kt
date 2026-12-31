package com.mytvb.feature.home

import androidx.constraintlayout.widget.ConstraintLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.mytvb.R
import com.mytvb.core.ui.base.BaseListFragment
import com.mytvb.core.ui.focus.tv.TvListFocusController
import com.mytvb.databinding.FragmentHomeBinding
import org.junit.Test
import org.mockito.Mockito.*

class HomeTabReselectionTest {
    private val host = mock(HomeFragment::class.java, CALLS_REAL_METHODS)
    private val adapter = mock(HomeFragmentStateAdapter::class.java)
    private val hot = mock(HotListFragment::class.java, CALLS_REAL_METHODS)
    private val list = mock(RecyclerView::class.java)
    private val focus = mock(TvListFocusController::class.java)
    private val root = mock(ConstraintLayout::class.java)

    init {
        val binding = mock(FragmentHomeBinding::class.java)
        val pager = mock(ViewPager2::class.java)
        FragmentHomeBinding::class.java.getDeclaredField("viewPager").apply { isAccessible = true }.set(binding, pager)
        HomeFragment::class.java.getDeclaredField("_binding").apply { isAccessible = true }.set(host, binding)
        HomeFragment::class.java.getDeclaredField("adapter").apply { isAccessible = true }.set(host, adapter)
        BaseListFragment::class.java.getDeclaredField("recyclerView").apply { isAccessible = true }.set(hot, list)
        BaseListFragment::class.java.getDeclaredField("tvFocusController").apply { isAccessible = true }.set(hot, focus)
        doReturn(root).`when`(binding).root
        doReturn(true).`when`(root).isShown
        doReturn(false).`when`(host).isHidden
        val specs = HomeTabPrefs.allEntries().reversed().map { HomeTabSpec(it.id, it.titleRes, it.factory) }
        val position = specs.indexOfFirst { it.titleRes == R.string.hot }
        doReturn(specs).`when`(adapter).specs
        doReturn(position).`when`(pager).currentItem
        doReturn(hot).`when`(adapter).getCurrentFragment(position)
        doReturn(true).`when`(hot).focusNearestVisibleContent()
        doNothing().`when`(hot).refresh()
    }

    @Test fun reselectScrollsWithoutRefreshingUntilTheListIsAtTheTop() {
        doReturn(true, false).`when`(list).canScrollVertically(-1)
        host.reselectHomePage(R.string.hot)
        verify(focus).clearAnchorForUserRefresh()
        verify(list).scrollToPosition(0)
        verify(hot, never()).refresh()
        verify(hot, never()).focusNearestVisibleContent()

        host.reselectHomePage(R.string.hot)
        verify(hot).refresh()
        verify(list, times(1)).scrollToPosition(0)
    }

    @Test fun onePressRefreshesWhenAlreadyAtTheTop() {
        doReturn(false).`when`(list).canScrollVertically(-1)
        host.reselectHomePage(R.string.hot)
        verify(hot).refresh()
        verify(hot, never()).scrollToTop()
        verify(hot, never()).focusNearestVisibleContent()
    }

    @Test fun staleChannelOrHiddenHostDoesNotRefreshTheVisibleList() {
        host.reselectHomePage(R.string.animation)
        doReturn(true).`when`(host).isHidden
        host.reselectHomePage(R.string.hot)
        verifyNoInteractions(hot)
    }

    @Test fun reselectCancelsAnOlderFocusRequestButDownStillWorksAfterwards() {
        val pending = mutableListOf<Runnable>()
        doAnswer { pending.add(it.getArgument(0)) }.`when`(root).post(any())
        doReturn(true).`when`(list).canScrollVertically(-1)
        host.openHomePage(R.string.hot)
        host.reselectHomePage(R.string.hot)
        pending.removeAt(0).run()
        verify(hot, never()).focusNearestVisibleContent()

        host.openHomePage(R.string.hot)
        pending.removeAt(0).run()
        verify(hot).focusNearestVisibleContent()
        verify(hot, never()).refresh()
    }
}
