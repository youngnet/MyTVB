package com.mytvb.core.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** 不启动设备也能发现同名布局覆盖和遥控器指向不存在的控件。 */
class TvPageLayoutTest {
    private val res = File("src/main/res")

    private fun views(file: File): List<Element> {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(file).getElementsByTagName("*")
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun List<Element>.ids() = mapNotNull {
        it.getAttribute("android:id").substringAfter('/', "").takeIf(String::isNotEmpty)
    }.toSet()

    @Test
    fun kidsSeasonCoverMatchesFocusFrameInEveryState() {
        val cover = views(File(res, "layout/item_kid_video.xml"))
            .single { it.getAttribute("android:id") == "@+id/cover" }
        assertEquals("com.google.android.material.imageview.ShapeableImageView", cover.tagName)
        val style = cover.getAttribute("app:shapeAppearanceOverlay").substringAfter('/')
        val shape = views(File(res, "values/kid_styles.xml"))
            .filter { (it.parentNode as? Element)?.getAttribute("name") == style }
        val radius = shape.single { it.getAttribute("name") == "cornerSize" }.textContent
        assertEquals("rounded", shape.single { it.getAttribute("name") == "cornerFamily" }.textContent)
        val frame = cover.parentNode as Element
        assertEquals("true", frame.getAttribute("android:duplicateParentState"))
        for (attr in listOf("android:foreground", "android:background")) {
            val corners = views(File(res, frame.getAttribute(attr).removePrefix("@") + ".xml"))
                .filter { it.tagName == "corners" }
            assertTrue(corners.isNotEmpty())
            corners.forEach { assertEquals(radius, it.getAttribute("android:radius")) }
        }
    }

    @Test
    fun searchLayoutVariantsKeepTvControls() {
        // layout-v22 曾替换默认资源，导致所有电视仍然加载旧搜索页。
        val variants = res.listFiles().orEmpty()
            .filter { it.name.startsWith("layout") && "port" !in it.name.split('-') }
            .map { File(it, "fragment_search_new.xml") }.filter { it.isFile }
        assertTrue(variants.isNotEmpty())
        val required = setOf(
            "edit_text", "view_keyboard", "tv_search_center_title", "tv_search_hot_title", "tab_search_result"
        )
        for (file in variants) {
            val ids = views(file).ids()
            assertTrue("Missing TV controls in $file: ${required - ids}", ids.containsAll(required))
        }
    }

    @Test
    fun detailHeaderNavigationTargetsExistInTheSameScreen() {
        val host = views(File(res, "layout/fragment_series_detail.xml")).ids()
        val primaryActions = mapOf(
            "cell_video_detail_head" to "button_play",
            "cell_series_head" to "button_continue_watch"
        )
        for ((layout, play) in primaryActions) {
            val elements = views(File(res, "layout/$layout.xml"))
            val ids = elements.ids() + host
            assertTrue("Missing primary action in $layout", play in ids)
            for (view in elements) {
                for (direction in listOf("Left", "Right", "Up", "Down")) {
                    val dest = view.getAttribute("android:nextFocus$direction").substringAfter('/', "")
                    if (dest.isNotEmpty()) assertTrue("Invalid $direction target in $layout: $dest", dest in ids)
                }
            }
        }
    }

    @Test
    fun relatedTrayKeepsVideoClearAndRemoteFocusInsideTheRow() {
        val host = views(File(res, "layout/fragment_video_player.xml"))
        val tray = host.single { it.getAttribute("layout") == "@layout/player_related_tray" }
        assertEquals("gone", tray.getAttribute("android:visibility"))
        val ids = host.ids().toList()
        assertTrue(ids.containsAll(listOf("chapter_segment_bar", "view_related", "view_play_end_panel")))
        assertTrue(ids.indexOf("chapter_segment_bar") < ids.indexOf("view_related"))
        assertTrue(ids.indexOf("view_related") < ids.indexOf("view_play_end_panel"))
        val tv = views(File(res, "layout-land/player_related_tray.xml"))
        val portrait = views(File(res, "layout/player_related_tray.xml"))
        assertTrue(tv.ids().containsAll(portrait.ids()))
        assertTrue("related_counter" in tv.ids())
        assertTrue(tv.first().getAttribute("android:background").isEmpty())
        assertEquals("false", tv.first().getAttribute("android:focusable"))
        fun byId(id: String) = tv.single { it.getAttribute("android:id") == "@+id/$id" }
        val content = byId("related_content")
        assertEquals("bottom", content.getAttribute("android:layout_gravity"))
        assertEquals("@drawable/player_related_shade", content.getAttribute("android:background"))
        val row = byId("recyclerViewRelated")
        assertTrue(row.getAttribute("android:background").isEmpty())
        assertEquals("false", row.getAttribute("android:clipToPadding"))
        assertEquals("true", byId("button_close_related").getAttribute("android:focusable"))
    }

    @Test
    fun tvPlaybackVariantsRetainBindingsAndLocalFocusTargets() {
        val layouts = listOf(
            "dialog_video_card_menu", "cell_favorite_choice", "dialog_action", "dialog_video_info",
            "dialog_comment_panel", "dialog_comment_link", "cell_comment_link", "cell_live_area",
            "activity_marmot_live", "item_marmot_group", "item_marmot_channel"
        )
        for (name in layouts) checkLayout(name, "layout", "layout-land")
    }

    private fun checkLayout(layout: String, original: String, tv: String) {
        val baseline = views(File(res, "$original/$layout.xml"))
        val landscape = views(File(res, "$tv/$layout.xml"))
        assertEquals(layout, baseline.first().tagName, landscape.first().tagName)
        val bound = landscape.filter { it.hasAttribute("android:id") }
        val byId = bound.associateBy { it.getAttribute("android:id").substringAfter('/') }
        assertEquals("Duplicate IDs in $layout", bound.size, byId.size)
        for (element in baseline.filter { it.hasAttribute("android:id") }) {
            val id = element.getAttribute("android:id").substringAfter('/')
            assertEquals("$layout/$id", element.tagName, byId[id]?.tagName)
        }
        for (element in landscape) {
            for (direction in listOf("Left", "Right", "Up", "Down")) {
                val target = element.getAttribute("android:nextFocus$direction").substringAfter('/', "")
                assertTrue("Missing $direction target in $layout: $target", target.isEmpty() || target in byId)
            }
        }
        for (element in landscape) {
            val parent = element.parentNode as? Element ?: continue
            val duplicates = element.getAttribute("android:duplicateParentState") == "true"
            val collects = parent.getAttribute("android:addStatesFromChildren") == "true"
            assertTrue("Circular drawable state in $layout", !duplicates || !collects)
            for (attr in listOf("maxLines", "minLines", "lines")) {
                val value = element.getAttribute("android:$attr")
                assertTrue("$layout/$attr: $value", !value.startsWith("@dimen/"))
            }
        }
    }

    @Test
    fun liveTvKeepsNativeVideoBelowOverlaysAndCustomNavigation() {
        val elements = views(File(res, "layout-land/activity_marmot_live.xml"))
        val ids = elements.map { it.getAttribute("android:id").substringAfter('/', "") }
        val native = elements[ids.indexOf("native_player_view")]
        assertEquals("texture_view", native.getAttribute("app:surface_type"))
        assertEquals("false", native.getAttribute("app:use_controller"))
        val layers = listOf("webview_wrapper", "native_player_view", "video_cover", "fullscreen_container",
            "top_bar", "controller", "marmot_info_card", "menu_container")
        assertEquals(layers, ids.filter { it in layers })
        assertEquals("@id/button_channel", elements[ids.indexOf("button_back")].getAttribute("android:nextFocusDown"))
        val buttons = listOf("button_channel", "button_line", "button_quality")
        for ((left, right) in buttons.zipWithNext()) {
            assertEquals("@id/$right", elements[ids.indexOf(left)].getAttribute("android:nextFocusRight"))
            assertEquals("@id/$left", elements[ids.indexOf(right)].getAttribute("android:nextFocusLeft"))
        }
    }

    @Test
    fun liveSelectionNeverHidesRemoteFocus() {
        val states = views(File(res, "drawable/tv_live_row.xml")).filter { it.tagName == "item" }
        val focused = states.indexOfFirst { it.getAttribute("android:state_focused") == "true" }
        val selected = states.indexOfFirst { it.getAttribute("android:state_selected") == "true" }
        assertTrue(focused >= 0 && selected > focused)
        val titles = views(File(res, "values/tv_live_styles.xml"))
            .filter { (it.parentNode as? Element)?.getAttribute("name") == "TvLiveRowTitle" }
            .associate { it.getAttribute("name") to it.textContent }
        assertEquals("true", titles["android:duplicateParentState"])
        assertEquals("@color/player_menu_text", titles["android:textColor"])
    }

    @Test
    fun mediaAndSettingsKeepBindingsAndLocalFocusTargets() {
        val layouts = listOf(
            "dialog_hongguo_card_menu", "cell_hongguo_suggest", "cell_hongguo_page_chip",
            "cell_hongguo_suggest_row", "cell_hongguo_hot", "dialog_hongguo_detail",
            "dialog_cctv_vod_detail", "dialog_cctv_vod_brief", "dialog_cctv_vod_search",
            "cell_hongguo_episode", "activity_cctv_vod_player", "dialog_hongguo_right_panel",
            "cell_hongguo_panel_item", "fragment_all_series", "dialog_my_following",
            "cell_series_filter", "cell_radio_province", "cell_radio_station",
            "fragment_base_error", "dialog_usage_tip", "fragment_codec_info",
            "fragment_lan_log"
        )
        for (name in layouts) checkLayout(name, "layout", "layout-land")
        checkLayout("activity_hongguo_player", "layout-port", "layout")
    }

    @Test
    fun mediaLineCountsUseIntegers() {
        for (file in listOf("values/tv_media_styles", "values/media_controls", "values-land/media_controls")) {
            for (item in views(File(res, "$file.xml"))) {
                if (item.getAttribute("name") in setOf("android:maxLines", "android:minLines", "android:lines")) {
                    assertTrue(file + ": " + item.textContent, (item.textContent.toIntOrNull() ?: 0) > 0)
                }
            }
        }
    }

    @Test
    fun vodPlayersKeepVideoLayersAndRemoteControlsInOrder() {
        val players = listOf(
            "layout/activity_hongguo_player" to listOf(
                "player_view", "panel_top", "button_exit", "panel_bottom", "time_bar", "tv_transport",
                "button_play", "button_quality", "button_episodes", "button_speed"
            ),
            "layout-land/activity_cctv_vod_player" to listOf(
                "web_container", "native_player_view", "web_cover", "top_bar", "button_back",
                "controller", "seek_bar", "tv_transport", "button_play", "button_quality", "button_episode"
            )
        )
        for ((layout, order) in players) {
            val elements = views(File(res, "$layout.xml"))
            val ids = elements.map { it.getAttribute("android:id").substringAfter('/', "") }
            assertEquals(layout, order, ids.filter { it in order })
            val bar = elements.single { it.tagName.endsWith(".DefaultTimeBar") }
            val id = bar.getAttribute("android:id").substringAfter('/')
            assertEquals("@style/SpotlightTimeBar", bar.getAttribute("style"))
            assertEquals("@id/button_play", bar.getAttribute("android:nextFocusDown"))
            for (button in elements.filter { it.tagName.endsWith(".PlayerControlButton") }) {
                val direction = if (button.getAttribute("style") == "@style/TvVodBack") "Down" else "Up"
                assertEquals("@id/$id", button.getAttribute("android:nextFocus$direction"))
            }
            if ("native_player_view" in ids) {
                val native = elements[ids.indexOf("native_player_view")]
                assertEquals("texture_view", native.getAttribute("app:surface_type"))
                assertEquals("false", native.getAttribute("app:use_controller"))
            }
        }
    }

    @Test
    fun mediaSelectionNeverHidesFocusOrLosesContrast() {
        val states = views(File(res, "drawable/tv_media_chip.xml")).filter { it.tagName == "item" }
        val focus = states.indexOfFirst { it.getAttribute("android:state_focused") == "true" }
        val selected = states.indexOfFirst { it.getAttribute("android:state_selected") == "true" }
        assertTrue(focus >= 0 && selected > focus)
        val colors = views(File(res, "color/tv_media_chip_text.xml"))
        val ink = colors.single { it.getAttribute("android:state_focused") == "true" }
        assertEquals("@color/tv_section_ink", ink.getAttribute("android:color"))
        val controls = mapOf(
            "cell_hongguo_episode" to listOf("text_hongguo_episode"),
            "cell_hongguo_panel_item" to listOf("content_row", "text_label", "icon_check"),
            "cell_radio_station" to listOf("tv_station_name", "tv_station_program", "iv_station_favorite"),
            "cell_series_filter" to listOf("image_icon", "text_filter"),
            "dialog_hongguo_detail" to listOf("text_button_play")
        )
        for ((name, ids) in controls) {
            val elements = views(File(res, "layout-land/$name.xml"))
            for (id in ids) {
                val view = elements.single { it.getAttribute("android:id") == "@+id/$id" }
                assertEquals("$name/$id", "true", view.getAttribute("android:duplicateParentState"))
            }
        }
    }

    @Test
    fun mediaDialogsKeepRemoteFocusOnControlsAndBlockClicksThroughThePanel() {
        val styles = listOf("values/tv_media_styles", "values-land/media_controls")
            .flatMap { views(File(res, "$it.xml")) }.filter { it.tagName == "item" }
            .groupBy { (it.parentNode as Element).getAttribute("name") }
        val panels = listOf(
            "layout-land/dialog_hongguo_card_menu", "layout-land/dialog_hongguo_detail",
            "layout/dialog_hongguo_drama_list", "layout/dialog_hongguo_login",
            "layout-land/dialog_hongguo_right_panel", "layout-land/dialog_cctv_vod_search",
            "layout-land/dialog_cctv_vod_detail", "layout-land/dialog_cctv_vod_brief",
            "layout-land/dialog_usage_tip", "layout-land/fragment_base_error"
        )
        for (layout in panels) {
            val root = views(File(res, "$layout.xml")).first()
            val style = root.getAttribute("style").substringAfter('/')
            val items = styles[style].orEmpty().associate { it.getAttribute("name") to it.textContent }
            fun attr(key: String) = root.getAttribute(key).ifEmpty { items[key].orEmpty() }
            assertEquals(layout, "true", attr("android:clickable"))
            assertEquals(layout, "false", attr("android:focusable"))
            val background = attr("android:background")
            assertTrue(layout, background in setOf(
                "@drawable/tv_setting_dialog_panel", "@drawable/player_menu_surface", "@drawable/tv_detail_shelf"
            ))
        }
    }
}
