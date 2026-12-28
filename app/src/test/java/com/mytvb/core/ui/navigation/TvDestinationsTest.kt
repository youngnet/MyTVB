package com.mytvb.core.ui.navigation

import com.mytvb.R
import com.mytvb.feature.home.HomeTabPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDestinationsTest {
    private val home = HomeTabPrefs.allEntries().map { it.titleRes }

    @Test fun standardChannelsKeepThePersonalPagesUnderMore() {
        assertEquals(
            listOf(R.string.recommend, R.string.hot, R.string.dynamic, R.string.animation,
                R.string.film_and_television, R.string.live, R.string.more),
            TvDestinations.tabs(home, setOf(3))
        )
        assertEquals(
            listOf(R.string.history, R.string.later_watch, R.string.collection),
            TvDestinations.more(home, emptySet())
        )
    }

    @Test fun customOrderAndHiddenChannelsAreRespected() {
        val custom = listOf(R.string.animation, R.string.collection, R.string.recommend, R.string.history)
        assertEquals(
            listOf(R.string.animation, R.string.recommend, R.string.dynamic, R.string.more),
            TvDestinations.tabs(custom, emptySet())
        )
        assertEquals(
            listOf(R.string.collection, R.string.history, R.string.zone, R.string.me),
            TvDestinations.more(custom, setOf(1, 8))
        )
    }

    @Test fun optionalPagesOnlyAppearOnceWhenEnabled() {
        val all = TvDestinations.primary.indices.toSet()
        assertEquals(
            listOf(R.string.zone, R.string.cctv_live, R.string.cctv_vod, R.string.setting_group_radio,
                R.string.hongguo, R.string.me),
            TvDestinations.more(listOf(R.string.recommend), all)
        )
    }

    @Test fun moreStillWorksWithOnlyPersonalContent() {
        val personal = listOf(R.string.history)
        assertEquals(listOf(R.string.dynamic, R.string.more), TvDestinations.tabs(personal, emptySet()))
        assertEquals(personal, TvDestinations.more(personal, emptySet()))
    }

    @Test fun moreMenuBalancesRowsWithoutChangingEntryOrder() {
        val all = TvDestinations.more(home, TvDestinations.primary.indices.toSet())
        val expected = listOf(
            emptyList(), listOf(1), listOf(2), listOf(3), listOf(4),
            listOf(3, 2), listOf(3, 3), listOf(4, 3), listOf(4, 4), listOf(3, 3, 3)
        )
        assertEquals(expected.lastIndex, all.size)
        expected.forEachIndexed { count, sizes ->
            val labels = all.take(count)
            val rows = TvDestinations.moreRows(labels)
            assertEquals("entry count = $count", sizes, rows.map { it.size })
            assertEquals(labels, rows.flatten())
        }
    }

    @Test fun emptyMoreDisappearsAndSettingsNeverMovesIntoTheChannelList() {
        val minimal = listOf(R.string.recommend)
        assertEquals(listOf(R.string.recommend, R.string.dynamic), TvDestinations.tabs(minimal, emptySet()))
        assertTrue(TvDestinations.more(minimal, emptySet()).isEmpty())
        for (mask in 0..255) {
            val enabled = (1..8).filter { mask and (1 shl (it - 1)) != 0 }.toSet()
            val tabs = TvDestinations.tabs(minimal, enabled)
            val more = TvDestinations.more(minimal, enabled)
            assertEquals(more.isNotEmpty(), R.string.more in tabs)
            assertFalse(R.string.setting in tabs || R.string.setting in more)
        }
    }

    @Test fun channelFocusSwitchesContentWithoutTriggeringActions() {
        val channels = TvDestinations.tabs(home, setOf(3)) - R.string.more
        assertTrue(channels.all(TvDestinations::switchesOnFocus))
        val actions = listOf(R.string.more, R.string.user, R.string.setting, R.string.search, R.string.home)
        assertFalse(actions.any(TvDestinations::switchesOnFocus))
    }

    @Test fun mainPageIndicesStayCompatibleWithSavedNavigation() {
        assertEquals(
            listOf(R.string.home, R.string.zone, R.string.dynamic, R.string.live, R.string.cctv_live,
                R.string.cctv_vod, R.string.setting_group_radio, R.string.hongguo, R.string.me,
                R.string.search),
            TvDestinations.primary
        )
    }
}
