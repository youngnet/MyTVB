package com.mytvb.feature.player.view

import kotlin.math.roundToInt
import com.mytvb.model.video.quality.VideoQuality

internal fun formatTvSpeed(speed: Float): String {
    val hundredths = (speed * 100).roundToInt()
    val decimal = (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
    return (hundredths / 100).toString() + (if (decimal.isEmpty()) "" else ".$decimal") + "×"
}

/** 菜单与无障碍描述保留本地化全称；按钮只显示紧凑的档位。 */
internal fun tvQualityLabel(id: Int, resolution: String): String = when (id) {
    127 -> "8K"
    126 -> "DV"
    125 -> "HDR"
    129 -> "HDR Vivid"
    120 -> "4K"
    100 -> "AI"
    // DASH 的 resolution 可能是 1920x1080，档位还能区分 60 帧及高码率。
    else -> VideoQuality.fromId(id).resolution.ifBlank {
        resolution.takeIf { it.isNotBlank() && it.length <= 9 } ?: "Q$id"
    }
}
