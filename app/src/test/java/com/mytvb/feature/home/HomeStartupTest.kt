package com.mytvb.feature.home

import com.mytvb.R
import com.mytvb.ui.activity.MainActivity
import org.junit.Assert.*
import org.junit.Test

class HomeStartupTest {
    private val standard = HomeTabPrefs.allEntries().map { it.titleRes }

    private fun preloads(
        stored: String?, tab: Int = 0, restored: Int? = null, visible: List<Int> = standard
    ) = MainActivity.shouldPreloadRecommendations(tab, restored, visible, stored)

    @Test fun onlyTheVisibleRecommendationPageStartsItsRequest() {
        assertTrue(preloads(null))
        assertTrue(preloads(" 推荐 "))
        for (other in listOf("热门", "历史", "稍后观看", "收藏", "番剧", "影视")) {
            assertFalse(other, preloads(other))
        }
        for (tab in listOf(1, 2, 3, 5, 6, 7, 8, 9)) {
            assertFalse(preloads("推荐", tab = tab))
        }
    }

    @Test fun hiddenMissingAndReorderedTabsFollowTheActualPager() {
        val labels = listOf(R.string.collection, R.string.hot, R.string.recommend)
        assertEquals(1, HomeTabPrefs.defaultIndex(labels, "热门"))
        assertEquals(2, HomeTabPrefs.defaultIndex(labels, "推荐"))
        assertEquals(0, HomeTabPrefs.defaultIndex(labels, "历史"))
        assertFalse(preloads(null, visible = labels))
        assertFalse(preloads("推荐", visible = labels.take(2)))
        assertFalse(preloads("推荐", visible = emptyList()))
        assertTrue(preloads("推荐", visible = labels))
        assertTrue(preloads("旧值"))
    }

    @Test fun restoredSelectionAndTvReturnDestinationTakePriority() {
        assertFalse(preloads("推荐", restored = R.string.history))
        assertTrue(preloads("历史", restored = R.string.recommend))
        assertFalse(preloads("推荐", tab = 6, restored = R.string.recommend))
        assertTrue(preloads("电视直播", tab = 4))
        assertFalse(preloads("CCTV直播", tab = 4, visible = listOf(R.string.hot)))
    }
}
