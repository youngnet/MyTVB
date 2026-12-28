package com.mytvb.feature.settings

import com.mytvb.R
import com.mytvb.model.SettingModel
import com.mytvb.ui.adapter.SettingAdapter
import com.mytvb.ui.adapter.SettingRow
import org.junit.Assert.*
import org.junit.Test

class SettingsRowsTest {
    private val entries = quickSettings.associate { it.key to SettingModel(key = it.key) }

    @Test fun quickPageUsesAllSixOriginalSettingsWithIcons() {
        val rows = settingRows(listOf(quickGroup(entries)), quick = true) { it.toString() }
        assertEquals(SettingRow.Header(R.string.tv_settings_quick_title.toString()), rows.first())
        val settings = rows.filterIsInstance<SettingRow.Item>()
        assertEquals(6, settings.size)
        settings.forEachIndexed { index, item ->
            assertSame(entries[quickSettings[index].key], item.model)
            assertTrue(item.quick)
        }
    }

    @Test fun groupCornersFollowTheFirstAndLastVisibleRows() {
        val models = entries.values.toList()
        val groups = listOf(
            SettingGroup(1, models.take(1)),
            SettingGroup(2, emptyList()),
            SettingGroup(3, models.drop(1))
        )
        val rows = settingRows(groups, quick = false) { it.toString() }
        assertEquals(listOf("1", "3"), rows.filterIsInstance<SettingRow.Header>().map { it.title })
        val items = rows.filterIsInstance<SettingRow.Item>()
        assertTrue(items.none { it.quick })
        assertEquals(
            listOf(SettingAdapter.SLOT_SINGLE, SettingAdapter.SLOT_FIRST, SettingAdapter.SLOT_MIDDLE,
                SettingAdapter.SLOT_MIDDLE, SettingAdapter.SLOT_MIDDLE, SettingAdapter.SLOT_LAST),
            items.map { it.slot }
        )
    }

    @Test fun focusFollowsTheKeyAcrossRegroupingAndTranslation() {
        val list = entries.values.toList().reversed()
        val rows = settingRows(listOf(SettingGroup(4, list.take(2)), SettingGroup(5, list.drop(2))),
            quick = false) { "Other language" }
        assertEquals(1, rows.settingPosition())
        assertEquals(4, rows.settingPosition(list[2].key))
        assertEquals(rows.lastIndex, rows.settingPosition(list.last().key))
        assertEquals(1, rows.settingPosition("removed"))
        assertEquals(-1, emptyList<SettingRow>().settingPosition())
    }
}
