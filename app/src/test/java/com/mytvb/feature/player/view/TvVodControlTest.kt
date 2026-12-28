package com.mytvb.feature.player.view

import com.mytvb.feature.player.PlayerScreenLogic
import com.mytvb.feature.player.VideoPlayerViewModel.PlayableEpisode
import com.mytvb.feature.player.controlbar.ControlBarButton
import com.mytvb.feature.player.controlbar.ControlBarButton.*
import com.mytvb.feature.player.controlbar.resolveControlOrder
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class TvVodControlTest {
    @Test
    fun tvDefaultsGroupTransportAndKeepAllButtons() {
        val order = resolveControlOrder(emptyList(), tvVod = true)
        assertEquals(listOf(PREVIOUS, PLAY, REWIND, FORWARD, NEXT), order.take(5))
        assertEquals(VIDEO_QUALITY, order[order.indexOf(SETTINGS) - 1])
        assertEquals(ControlBarButton.entries.size, order.distinct().size)
        assertEquals(ControlBarButton.entries, resolveControlOrder(emptyList(), tvVod = false))
    }

    @Test
    fun existingCustomOrderSurvivesNewShortcut() {
        val old = ControlBarButton.entries.filterNot { it == VIDEO_QUALITY }.reversed()
        val saved = old.map { it.key } + listOf("unknown", PLAY.key)
        assertEquals(old + VIDEO_QUALITY, resolveControlOrder(saved, tvVod = true))
        val custom = resolveControlOrder(listOf("video_quality", "speed", "play"), tvVod = true)
        assertEquals(listOf(VIDEO_QUALITY, SPEED, PLAY), custom.take(3))
        assertEquals(ControlBarButton.entries.size, custom.size)
    }

    @Test
    fun compactLabelsRecognizeDashDimensionsAndDifferentFrameRates() {
        assertEquals("4K", tvQualityLabel(120, "3840x2160"))
        assertEquals("1080P", tvQualityLabel(80, "1920x1080"))
        assertEquals("1080P60", tvQualityLabel(116, "1920x1080"))
        assertEquals("1080P+", tvQualityLabel(112, "1920x1080"))
        assertEquals("HDR", tvQualityLabel(125, "3840x2160"))
        assertEquals("1×", formatTvSpeed(1f))
        assertEquals("1.25×", formatTvSpeed(1.25f))
        assertEquals("1.5×", formatTvSpeed(1.5f))
    }

    @Test
    fun episodeLabelsAvoidDuplicateTitles() {
        fun label(episode: String) = PlayerScreenLogic.episodeLabel(
            "地球之上", PlayableEpisode(cid = 12L, title = episode)
        )
        assertEquals("", label("地球之上"))
        assertEquals("太空漫步", label("P1 · 太空漫步 · 地球之上"))
        assertEquals("蓝色家园", label("蓝色家园"))
    }

    /** 两个控制栏都要能找到同一批按钮，即使某些按钮在本场景永不显示。 */
    @Test
    fun controllerLayoutsShareButtonsAndValidFocusTargets() {
        fun views(name: String): List<Element> {
            val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/layout/$name.xml"))
            val nodes = document.getElementsByTagName("*")
            return List(nodes.length) { nodes.item(it) as Element }.flatMap {
                if (it.tagName == "include") views(it.getAttribute("layout").substringAfter('/')) else listOf(it)
            }
        }
        val required = setOf("button_play", "button_video_quality", "button_play_speed",
            "button_choose_episode", "button_dm_switch", "exo_progress", "view_bottom_controller",
            "exo_position", "exo_duration", "exo_time", "exo_basic_controls", "view_chapter_entry",
            "button_live_settings", "button_line", "button_sc_switch", "button_mirror", "button_refresh")
        for (layout in listOf("player_vod_controller", "my_player_control_view")) {
            val elements = views(layout)
            val ids = elements.mapNotNull { it.getAttribute("android:id").substringAfter('/', "").ifBlank { null } }
            assertEquals(ids.size, ids.distinct().size)
            if (layout == "player_vod_controller") {
                val badge = elements.single { it.getAttribute("android:id") == "@+id/tv_live_badge" }
                assertEquals("@+id/view_title", (badge.parentNode as Element).getAttribute("android:id"))
                assertEquals("gone", badge.getAttribute("android:visibility"))
            }
            assertTrue("Missing controls in $layout: ${required - ids.toSet()}", ids.containsAll(required))
            for (view in elements) {
                for (direction in listOf("Left", "Right", "Up", "Down")) {
                    val target = view.getAttribute("android:nextFocus$direction").substringAfter('/', "")
                    assertTrue("Unknown $direction focus target in $layout: $target", target.isEmpty() || target in ids)
                }
            }
        }
    }

    @Test
    fun liveLineSurvivesOldAndCustomControlOrders() {
        val old = ControlBarButton.entries.filterNot { it == LIVE_LINE }
        for (tv in listOf(true, false)) {
            assertEquals(old + LIVE_LINE, resolveControlOrder(old.map { it.key }, tv))
            val custom = resolveControlOrder(listOf("live_line", "play", "live_settings", "live_line"), tv)
            assertEquals(listOf(LIVE_LINE, PLAY, LIVE_SETTINGS), custom.take(3))
            assertEquals(1, custom.count { it == LIVE_LINE })
        }
    }
}
