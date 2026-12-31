package com.mytvb.feature.player.view

import android.content.Context
import android.content.res.Resources
import com.mytvb.R
import com.mytvb.feature.player.LiveLineInfo
import com.mytvb.feature.player.settings.AfterPlayMode
import com.mytvb.feature.player.sleep.SleepTimer
import kotlinx.coroutines.test.runTest
import com.mytvb.feature.player.LiveQualityInfo
import com.mytvb.feature.player.view.MyPlayerSettingMenuBuilder.PanelState
import com.mytvb.model.subtitle.SubtitleInfoModel
import com.mytvb.model.video.quality.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MyPlayerSettingMenuBuilderTest {
    private val context = mock(Context::class.java).apply {
        `when`(getString(anyInt())).thenReturn("Menu")
    }
    private val menus = MyPlayerSettingMenuBuilder(context, floating = true)

    @Test
    fun afterPlayMenuIncludesAllModesAndDefaultsToCollectionFirst() {
        `when`(context.getString(R.string.setting_after_play_collection_first)).thenReturn("Collection first")
        for (floating in listOf(true, false)) {
            val builder = MyPlayerSettingMenuBuilder(context, floating = floating)
            val items = builder.buildAfterPlayMenu(PanelState()).filterIsInstance<PlayerSettingRow.Item>()
            assertEquals(AfterPlayMode.entries, items.map { builder.AFTER_PLAY_OPTIONS[it.id].first })
            val selected = items.single { it.checked }
            assertEquals(AfterPlayMode.COLLECTION_FIRST, builder.AFTER_PLAY_OPTIONS[selected.id].first)
            assertEquals("Collection first", selected.title)
        }
    }

    @Test
    fun kidsMenuOnlyExposesPlaybackOptionsHandledByTheKidsPlayer() {
        val resources = mock(Resources::class.java)
        `when`(context.resources).thenReturn(resources)
        `when`(resources.getStringArray(R.array.screen_ratios)).thenReturn(arrayOf("Auto", "16:9"))
        `when`(resources.getStringArray(R.array.exo_controls_playback_speeds)).thenReturn(emptyArray())
        val state = PanelState(kids = true, currentScreenRatio = 1, currentSpeed = 1.25f)
        assertTrue(state.allowsMenu(MyPlayerSettingView.ITEM_MAIN_MENU))
        assertTrue(!state.allowsMenu(MyPlayerSettingView.ITEM_AFTER_PLAY))
        assertTrue(!state.allowsMenu(MyPlayerSettingView.ITEM_DM_SETTING))
        assertTrue(!state.allowsMenu(MyPlayerSettingView.ITEM_SUBTITLE))
        assertTrue(!state.allowsMenu(MyPlayerSettingView.ITEM_LIVE_LINE))
        assertTrue(!state.allowsMenu(MyPlayerSettingView.ITEM_LIVE_QUALITY))
        for (builder in listOf(menus, MyPlayerSettingMenuBuilder(context))) {
            val items = builder.buildMainMenu(state).filterIsInstance<PlayerSettingRow.Item>()
            assertEquals(listOf(MyPlayerSettingView.ITEM_VIDEO_QUALITY,
                MyPlayerSettingView.ITEM_PLAYBACK_SPEED, MyPlayerSettingView.ITEM_ASPECT_RATIO),
                items.map { it.id })
            assertEquals("16:9", items.last().value)
            val normal = builder.buildMainMenu(state.copy(kids = false)).filterIsInstance<PlayerSettingRow.Item>()
            assertTrue(normal.any { it.id == MyPlayerSettingView.ITEM_DM_SETTING })
            assertTrue(normal.any { it.id == MyPlayerSettingView.ITEM_AFTER_PLAY })
        }
    }

    @Test
    fun timerAppearsOnlyOnBoundVideoMenusAndReflectsCurrentSelection() = runTest {
        val resources = mock(Resources::class.java)
        `when`(context.resources).thenReturn(resources)
        `when`(resources.getStringArray(R.array.screen_ratios)).thenReturn(arrayOf("Auto"))
        `when`(resources.getStringArray(R.array.exo_controls_playback_speeds)).thenReturn(emptyArray())
        listOf(15, 30, 45, 60, 90, 120).forEach {
            `when`(context.getString(R.string.setting_minutes_format, it)).thenReturn("$it min")
        }
        val timer = SleepTimer(backgroundScope, { 0L }) {}
        try {
            for (builder in listOf(menus, MyPlayerSettingMenuBuilder(context))) {
                fun hasTimer(state: PanelState) = builder.buildMainMenu(state)
                    .filterIsInstance<PlayerSettingRow.Item>().any { it.id == MyPlayerSettingView.ITEM_SLEEP_TIMER }
                assertTrue(!hasTimer(PanelState()))
                assertTrue(!hasTimer(PanelState(sleepTimer = timer, kids = true)))
                assertTrue(hasTimer(PanelState(sleepTimer = timer)))
                timer.stopAfterEpisode()
                val options = builder.buildSleepMenu(timer).filterIsInstance<PlayerSettingRow.Item>()
                assertEquals(8, options.size)
                assertEquals(7, options.single { it.checked }.id)
                timer.cancel()
            }
        } finally {
            timer.cancel()
        }
    }

    @Test
    fun tvQualityAndSpeedKeepSelectionAndSourceOrder() {
        val qualities = listOf(VideoQuality(120, "4K"), VideoQuality(80, "1080P"))
        val state = PanelState(
            videoQualities = qualities,
            currentVideoQuality = qualities.last(),
            currentSpeed = 1.25f
        )
        val rows = menus.buildVideoQualityMenu(state)
        assertTrue(rows.first() is PlayerSettingRow.Header)
        val items = rows.filterIsInstance<PlayerSettingRow.Item>()
        assertEquals(listOf("4K", "1080P"), items.map { it.title })
        assertEquals(1, items.single { it.checked }.id)

        val speeds = menus.buildPlaybackSpeedMenu(state).filterIsInstance<PlayerSettingRow.Item>()
        assertEquals("1.25×", speeds.single { it.checked }.title)
        assertEquals(MyPlayerSettingView.PLAYBACK_SPEEDS.size, speeds.size)
        assertTrue(speeds.none { it.showArrow })
    }

    @Test
    fun tvSubtitleOffRowDoesNotShiftTrackIds() {
        val state = PanelState(subtitles = listOf(SubtitleInfoModel(lanDoc = "English")))
        fun selected(index: Int) = menus.buildSubtitleMenu(state.copy(currentSubtitlePosition = index))
            .filterIsInstance<PlayerSettingRow.Item>().single { it.checked }
        assertEquals(-1, selected(-1).id)
        assertEquals(0, selected(0).id)
        assertEquals("English", selected(0).title)
    }

    @Test
    fun tvOpacityUsesPercentagesWithOriginalIndicesAndKeepsFullTextSizeRange() {
        val state = PanelState(dmAlpha = 0.7f, dmTextSize = 100)
        val alphaKey = MyPlayerSettingView.ITEM_DM_ALPHA
        val tv = requireNotNull(menus.buildDmChoiceMenu(alphaKey, state))
        val classic = requireNotNull(MyPlayerSettingMenuBuilder(context).buildDmChoiceMenu(alphaKey, state))
        assertEquals(classic.selectedIndex, tv.selectedIndex)
        assertEquals("0.7", classic.values[classic.selectedIndex])
        assertEquals("70%", tv.values[tv.selectedIndex])

        val sizes = requireNotNull(menus.buildDmChoiceMenu(MyPlayerSettingView.ITEM_DM_TEXT_SIZE, state))
        assertEquals("30", sizes.values.first())
        assertEquals("100", sizes.values[sizes.selectedIndex])
        assertEquals(36, sizes.values.size)
    }

    @Test
    fun liveMenusSelectByQualityCodeAndLinePosition() {
        val state = PanelState(
            liveQualities = listOf(LiveQualityInfo(10000, "原画"), LiveQualityInfo(400, "蓝光")),
            currentLiveQualityQn = 400,
            liveLines = listOf(LiveLineInfo(0, "线路1", "a"), LiveLineInfo(1, "线路2", "b")),
            currentLiveLineIndex = 1
        )
        for (builder in listOf(menus, MyPlayerSettingMenuBuilder(context))) {
            val qualities = builder.buildLiveQualityMenu(state).filterIsInstance<PlayerSettingRow.Item>()
            val lines = builder.buildLiveLineMenu(state).filterIsInstance<PlayerSettingRow.Item>()
            assertEquals(listOf("原画", "蓝光"), qualities.map { it.title })
            assertEquals(listOf("线路1", "线路2"), lines.map { it.title })
            for (rows in listOf(qualities, lines)) {
                assertEquals(1, rows.single { it.checked }.id)
                assertTrue(rows.none { it.showArrow })
            }
        }
    }

    @Test
    fun tvChannelChoicesKeepProviderIndicesEvenForDuplicateNames() {
        val names = listOf("HD", "HD", "SD")
        val rows = PlayerChoiceDialog.rows("Quality", names, 1)
        assertEquals(PlayerSettingRow.Header("Quality"), rows.first())
        val items = rows.filterIsInstance<PlayerSettingRow.Item>()
        assertEquals(names, items.map { it.title })
        assertEquals(1, items.single { it.checked }.id)
        val unknown = PlayerChoiceDialog.rows("Quality", names, -1)
        assertTrue(unknown.filterIsInstance<PlayerSettingRow.Item>().none { it.checked })
    }
}
