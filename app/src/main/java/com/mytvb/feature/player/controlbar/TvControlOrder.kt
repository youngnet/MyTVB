package com.mytvb.feature.player.controlbar

import com.mytvb.feature.player.controlbar.ControlBarButton.*

internal val transportButtons = listOf(PREVIOUS, PLAY, REWIND, FORWARD, NEXT)

private val tvDefaults = transportButtons + listOf(
    MORE, COMMENT, UP_INFO, RELATED, REPEAT, EPISODE, DANMAKU, SUBTITLE, SPEED, VIDEO_QUALITY, SETTINGS
)

/** 自定义顺序优先，包括旧版本保存的完整顺序。新增按钮只可补在其后。 */
internal fun resolveControlOrder(keys: List<String>, tvVod: Boolean): List<ControlBarButton> {
    val overrides = keys.mapNotNull(ControlBarButton.Companion::fromKey)
    val preset = if (tvVod) tvDefaults else emptyList()
    return (overrides + preset + ControlBarButton.entries).distinct()
}
