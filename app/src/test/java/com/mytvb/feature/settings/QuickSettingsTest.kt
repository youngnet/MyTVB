package com.mytvb.feature.settings

import com.mytvb.R
import com.mytvb.model.SettingModel
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class QuickSettingsTest {
    private val expected = listOf(
        Triple("default_start_page", "热门", R.string.default_start_page),
        Triple("default_video_quality", "1080P", R.string.default_video_quality),
        Triple("subtitle_default_mode", "自动字幕", R.string.show_subtitle_default),
        Triple("dm_enable", "开", R.string.dm_switch),
        Triple("resume_playback", "开启", R.string.resume_playback),
        Triple("background_playback", "关", R.string.background_playback)
    )

    @Test fun keysDefaultsAndLabelsAreReversible() {
        assertEquals(expected, quickSettings.map { Triple(it.key, it.default, it.title) })
        for (dir in listOf("values", "values-zh-rTW", "values-en")) {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(File("src/main/res/$dir/strings.xml")).getElementsByTagName("string")
            val strings = List(nodes.length) { nodes.item(it) as Element }
                .associate { it.getAttribute("name") to it.textContent.trim() }
            val labels = quickSettings.associate { setting ->
                val name = R.string::class.java.fields.single { it.getInt(null) == setting.title }.name
                strings.getValue(name) to setting.key
            }
            assertEquals(expected.map { it.first }, labels.values.toList())
            assertFalse(labels.keys.any { it.isBlank() })
            assertTrue(strings.getValue("quick_settings").isNotBlank())
        }
    }

    @Test fun quickRowsShareTheOriginalModels() {
        val items = expected.map { SettingModel(key = it.first) }
        val rows = quickGroup(items.reversed().associateBy { it.key }).items
        rows.forEachIndexed { index, model -> assertSame(items[index], model) }
        assertTrue(rows.size <= 6)
    }
}
