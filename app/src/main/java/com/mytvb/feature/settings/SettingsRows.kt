package com.mytvb.feature.settings

import com.mytvb.R
import com.mytvb.ui.adapter.SettingAdapter
import com.mytvb.ui.adapter.SettingRow

/** 常用页与普通页共享同一个设置模型，分组只决定标题、图标和圆角位置。 */
internal fun settingRows(
    groups: List<SettingGroup>,
    quick: Boolean,
    title: (Int) -> String
): List<SettingRow> = buildList {
    for (group in groups) {
        if (group.items.isEmpty()) continue
        add(SettingRow.Header(title(if (quick) R.string.tv_settings_quick_title else group.titleRes)))
        group.items.forEachIndexed { index, item ->
            val slot = when {
                group.items.size == 1 -> SettingAdapter.SLOT_SINGLE
                index == 0 -> SettingAdapter.SLOT_FIRST
                index == group.items.lastIndex -> SettingAdapter.SLOT_LAST
                else -> SettingAdapter.SLOT_MIDDLE
            }
            add(SettingRow.Item(item, slot, quick))
        }
    }
}

/** 旧设置项已隐藏时回退到首个可操作项，始终跳过分组标题。 */
internal fun List<SettingRow>.settingPosition(key: String? = null): Int {
    if (key != null) {
        val index = indexOfFirst { it is SettingRow.Item && it.model.key == key }
        if (index >= 0) return index
    }
    return indexOfFirst { it is SettingRow.Item }
}
