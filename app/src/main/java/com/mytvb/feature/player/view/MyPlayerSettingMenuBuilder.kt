package com.mytvb.feature.player.view

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import com.mytvb.R
import com.mytvb.core.common.ext.localizedSettingLabel
import com.mytvb.feature.player.isLikelyAiSubtitleTrack
import com.mytvb.feature.player.settings.AfterPlayMode
import com.mytvb.feature.player.sleep.SleepTimerMenu
import com.mytvb.feature.player.sleep.SleepTimer
import com.mytvb.feature.player.LiveLineInfo
import com.mytvb.feature.player.LiveQualityInfo
import com.mytvb.model.dm.DmScreenArea
import com.mytvb.model.subtitle.SubtitleInfoModel
import com.mytvb.model.video.quality.AudioQuality
import com.mytvb.model.video.quality.VideoCodecEnum
import com.mytvb.model.video.quality.VideoQuality
import java.util.Locale

/**
 * Builds immutable menu models so MyPlayerSettingView only coordinates navigation and callbacks.
 */
internal class MyPlayerSettingMenuBuilder(
    private val context: Context,
    private val floating: Boolean = false
) {

    data class PanelState(
        val videoQualities: List<VideoQuality> = emptyList(),
        val audioQualities: List<AudioQuality> = emptyList(),
        val videoCodecs: List<VideoCodecEnum> = emptyList(),
        val subtitles: List<SubtitleInfoModel> = emptyList(),
        val currentVideoQuality: VideoQuality? = null,
        val currentAudioQuality: AudioQuality? = AudioQuality.AUDIO_192K,
        val currentVideoCodec: VideoCodecEnum? = VideoCodecEnum.HEVC,
        val softwareDecoderEnabled: Boolean = false,
        val currentSubtitlePosition: Int = -1,
        val currentSpeed: Float = 1.0f,
        val currentScreenRatio: Int = 0,
        val dmEnabled: Boolean = true,
        val dmAlpha: Float = 1.0f,
        val dmTextSize: Int = 40,
        val dmSpeed: Float = 4f,
        val dmArea: Int = DmScreenArea.Half.area,
        val dmAllowTop: Boolean = false,
        val dmAllowBottom: Boolean = false,
        val dmMergeDuplicate: Boolean = true,
        val dmSmartShield: Boolean = true,
        val screenMirrorEnabled: Boolean = false,
        val afterPlayMode: AfterPlayMode = AfterPlayMode.NEXT_EPISODE,
        val liveQualities: List<LiveQualityInfo> = emptyList(),
        val currentLiveQualityQn: Int? = null,
        val liveLines: List<LiveLineInfo> = emptyList(),
        val currentLiveLineIndex: Int = 0,
        val sleepTimer: SleepTimer? = null,
        val kids: Boolean = false
    ) {
        // 少儿连播由片单决定，设置只开放当前播放器能执行的操作。
        fun allowsMenu(key: Int): Boolean = !kids || when (key) {
            MyPlayerSettingView.ITEM_MAIN_MENU, MyPlayerSettingView.ITEM_VIDEO_QUALITY,
            MyPlayerSettingView.ITEM_PLAYBACK_SPEED, MyPlayerSettingView.ITEM_ASPECT_RATIO -> true
            else -> false
        }
    }

    data class DmChoiceMenu(
        val menuKey: Int,
        val title: String,
        val values: List<String>,
        val selectedIndex: Int
    )

    fun buildMainMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = listOfNotNull(
            PlayerSettingRow.Header(title = context.getString(if (floating) R.string.play_setting else R.string.setting)),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_VIDEO_QUALITY,
                title = context.getString(R.string.video_quality),
                value = state.currentVideoQuality?.displayName(context) ?: if (floating) "—" else "1080P",
                iconRes = R.drawable.ic_video_play_count,
                showArrow = !floating || state.videoQualities.isNotEmpty()
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_PLAYBACK_SPEED,
                title = context.getString(R.string.playSpeed),
                value = speedDisplayLabel(state.currentSpeed),
                iconRes = R.drawable.exo_ic_speed
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_AFTER_PLAY,
                title = context.getString(R.string.after_play),
                value = afterPlayModeLabel(state.afterPlayMode),
                iconRes = R.drawable.ic_after_play
            ),
            state.sleepTimer?.let { timer ->
                PlayerSettingRow.Item(
                    id = MyPlayerSettingView.ITEM_SLEEP_TIMER,
                    title = context.getString(R.string.sleep_timer),
                    value = SleepTimerMenu.label(context, timer),
                    iconRes = R.drawable.ic_sleep_timer
                )
            },
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_SUBTITLE,
                title = context.getString(R.string.subtitle),
                value = subtitleDisplayValue(state.subtitles, state.currentSubtitlePosition),
                iconRes = R.drawable.ic_subtitles,
                showArrow = !floating || state.subtitles.isNotEmpty()
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_VIDEO_CODEC,
                title = context.getString(R.string.video_codec),
                value = state.currentVideoCodec?.displayName ?: if (floating) "—" else "HEVC",
                iconRes = R.drawable.ic_setting,
                startsGroup = true,
                showArrow = !floating || state.videoCodecs.isNotEmpty()
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_DECODER_MODE,
                title = context.getString(R.string.software_video_decoder),
                value = state.softwareDecoderEnabled.toOpenCloseLabel(),
                iconRes = R.drawable.ic_setting,
                showArrow = !floating
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_ASPECT_RATIO,
                title = context.getString(R.string.screen_ratio),
                value = screenRatioLabels().getOrElse(state.currentScreenRatio) { screenRatioLabels().first() },
                iconRes = R.drawable.ic_screen_ratio
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_SCREEN_MIRROR,
                title = context.getString(R.string.screen_mirror),
                value = state.screenMirrorEnabled.toOpenCloseLabel(),
                iconRes = if (state.screenMirrorEnabled) R.drawable.ic_mirror_on else R.drawable.ic_mirror_off,
                showArrow = !floating
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_DM_SETTING,
                title = context.getString(R.string.dm_setting),
                value = "",
                iconRes = if (state.dmEnabled) R.drawable.ic_dm_enable else R.drawable.ic_dm_disable,
                startsGroup = true
            ),
            PlayerSettingRow.Item(
                id = MyPlayerSettingView.ITEM_AUDIO_QUALITY,
                title = context.getString(R.string.audioTrack),
                value = state.currentAudioQuality?.displayName(context) ?: if (floating) "—" else AudioQuality.AUDIO_192K.name,
                iconRes = R.drawable.exo_ic_audiotrack,
                showArrow = !floating || state.audioQualities.isNotEmpty()
            )
        )
        return if (!state.kids) rows else rows.filter { it !is PlayerSettingRow.Item || state.allowsMenu(it.id) }
    }

    fun buildSleepMenu(timer: SleepTimer): List<PlayerSettingRow> = PlayerChoiceDialog.rows(
        context.getString(R.string.sleep_timer),
        SleepTimerMenu.options(context, timer, video = true),
        SleepTimerMenu.selected(timer)
    )

    fun buildVideoQualityMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(
                title = context.getString(R.string.video_quality)
            )
        )
        rows += state.videoQualities.mapIndexed { index, quality ->
            PlayerSettingRow.Item(
                id = index,
                title = quality.displayName(context),
                value = "",
                checked = quality.id == state.currentVideoQuality?.id,
                showArrow = false
            )
        }
        return rows
    }

    fun buildPlaybackSpeedMenu(state: PanelState): List<PlayerSettingRow> {
        val labels = resolvePlaybackSpeedLabels()
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.playSpeed))
        )
        rows += MyPlayerSettingView.PLAYBACK_SPEEDS.mapIndexed { index, speed ->
            PlayerSettingRow.Item(
                id = index,
                title = labels.getOrElse(index) { formatSpeed(speed) },
                checked = speed == state.currentSpeed,
                showArrow = false
            )
        }
        return rows
    }

    fun buildSubtitleMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.subtitle))
        )
        rows += PlayerSettingRow.Item(
            id = -1,
            title = context.getString(R.string.off),
            checked = state.currentSubtitlePosition !in state.subtitles.indices,
            showArrow = false
        )
        rows += state.subtitles.mapIndexed { index, subtitle ->
            PlayerSettingRow.Item(
                id = index,
                title = subtitleTrackTitle(subtitle),
                checked = index == state.currentSubtitlePosition,
                showArrow = false
            )
        }
        return rows
    }

    /**
     * 字幕轨道显示名。AI 字幕（对齐 B 站官方）在轨道名后追加 "AI" 标记：
     * 小号、常规字重、次要色，与官方的行内徽标风格接近；人工/CC 字幕不加。
     */
    private fun subtitleTrackTitle(subtitle: SubtitleInfoModel): CharSequence {
        val name = subtitle.lanDoc.ifBlank { subtitle.lan }.ifBlank { context.getString(R.string.player_subtitle_unknown) }
        if (!isLikelyAiSubtitleTrack(subtitle)) return name
        val spannable = SpannableStringBuilder(name)
        val markStart = spannable.length
        spannable.append(" AI")
        spannable.setSpan(
            RelativeSizeSpan(0.72f), markStart, spannable.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        spannable.setSpan(
            StyleSpan(Typeface.NORMAL), markStart, spannable.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        // 横屏浮层在白色焦点与深色背景间切换，AI 标记跟随正文的状态色。
        if (!floating) resolveTextColorSecondary()?.let { color ->
            spannable.setSpan(
                ForegroundColorSpan(color), markStart, spannable.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        return spannable
    }

    private fun resolveTextColorSecondary(): Int? {
        val typedArray = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorSecondary))
        return try {
            typedArray.getColorStateList(0)?.defaultColor
        } finally {
            typedArray.recycle()
        }
    }

    fun buildVideoCodecMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.video_codec))
        )
        rows += state.videoCodecs.mapIndexed { index, codec ->
            PlayerSettingRow.Item(
                id = index,
                title = codec.displayName,
                checked = codec == state.currentVideoCodec,
                showArrow = false
            )
        }
        return rows
    }

    fun buildAudioQualityMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.audioTrack))
        )
        rows += state.audioQualities.mapIndexed { index, quality ->
            PlayerSettingRow.Item(
                id = index,
                title = quality.displayName(context),
                checked = quality.id == state.currentAudioQuality?.id,
                showArrow = false
            )
        }
        return rows
    }

    fun buildScreenRatioMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.screen_ratio))
        )
        rows += screenRatioLabels().mapIndexed { index, title ->
            PlayerSettingRow.Item(
                id = index,
                title = title,
                checked = index == state.currentScreenRatio,
                showArrow = false
            )
        }
        return rows
    }

    fun buildLiveQualityMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.live_quality))
        )
        rows += state.liveQualities.mapIndexed { index, quality ->
            PlayerSettingRow.Item(
                id = index,
                title = quality.desc,
                checked = quality.qn == state.currentLiveQualityQn,
                showArrow = false
            )
        }
        return rows
    }

    fun buildLiveLineMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.live_line))
        )
        rows += state.liveLines.mapIndexed { index, line ->
            PlayerSettingRow.Item(
                id = index,
                title = line.name,
                checked = index == state.currentLiveLineIndex,
                showArrow = false
            )
        }
        return rows
    }

    fun buildDmSettingMenu(state: PanelState): List<PlayerSettingRow> {
        fun dmTextSizeToLabel(size: Int): String = size.toString()
        fun toggle(id: Int, title: Int, enabled: Boolean, startsGroup: Boolean = false) =
            PlayerSettingRow.Item(
                id, context.getString(title), enabled.toOpenCloseLabel(),
                showArrow = !floating, startsGroup = startsGroup
            )

        return listOf(
            PlayerSettingRow.Header(title = context.getString(R.string.dm_setting)),
            toggle(MyPlayerSettingView.ITEM_DM_ENABLE, R.string.dm_switch, state.dmEnabled),
            PlayerSettingRow.Item(MyPlayerSettingView.ITEM_DM_ALPHA, context.getString(R.string.dm_alpha), state.dmAlpha.toDisplayString()),
            PlayerSettingRow.Item(MyPlayerSettingView.ITEM_DM_TEXT_SIZE, context.getString(R.string.dm_text_size), dmTextSizeToLabel(state.dmTextSize)),
            PlayerSettingRow.Item(MyPlayerSettingView.ITEM_DM_AREA, context.getString(R.string.dm_screen_area), getAreaDisplay(state.dmArea)),
            PlayerSettingRow.Item(MyPlayerSettingView.ITEM_DM_SPEED, context.getString(R.string.dm_speed), MyPlayerSettingView.dmSpeedToLabel(state.dmSpeed)),
            toggle(MyPlayerSettingView.ITEM_DM_ALLOW_TOP, R.string.dm_allow_top, state.dmAllowTop, startsGroup = true),
            toggle(MyPlayerSettingView.ITEM_DM_ALLOW_BOTTOM, R.string.dm_allow_bottom, state.dmAllowBottom),
            toggle(MyPlayerSettingView.ITEM_DM_MERGE_DUPLICATE, R.string.dm_merge_duplicate, state.dmMergeDuplicate),
            toggle(MyPlayerSettingView.ITEM_DM_SMART_SHIELD, R.string.dm_smart_shield, state.dmSmartShield)
        )
    }

    fun buildDmChoiceMenu(itemId: Int, state: PanelState): DmChoiceMenu? {
        return when (itemId) {
            MyPlayerSettingView.ITEM_DM_ENABLE -> buildBooleanChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_ENABLE,
                title = context.getString(R.string.dm_switch),
                currentValue = state.dmEnabled
            )

            MyPlayerSettingView.ITEM_DM_ALPHA -> buildChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_ALPHA,
                title = context.getString(R.string.dm_alpha),
                values = MyPlayerSettingView.DM_ALPHA_VALUES.map { it.toDisplayString() },
                selectedIndex = MyPlayerSettingView.DM_ALPHA_VALUES.indexOfFirst { it == state.dmAlpha }.coerceAtLeast(0)
            )

            MyPlayerSettingView.ITEM_DM_TEXT_SIZE -> buildChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_TEXT_SIZE,
                title = context.getString(R.string.dm_text_size),
                values = MyPlayerSettingView.DM_TEXT_SIZE_VALUES.map(Int::toString),
                selectedIndex = MyPlayerSettingView.DM_TEXT_SIZE_VALUES.indexOf(state.dmTextSize).coerceAtLeast(0)
            )

            MyPlayerSettingView.ITEM_DM_AREA -> buildChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_AREA,
                title = context.getString(R.string.dm_screen_area),
                values = MyPlayerSettingView.DM_AREA_VALUES.map { context.localizedSettingLabel(it.showName) },
                selectedIndex = MyPlayerSettingView.DM_AREA_VALUES.indexOfFirst { it.area == state.dmArea }.coerceAtLeast(0)
            )

            MyPlayerSettingView.ITEM_DM_SPEED -> buildChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_SPEED,
                title = context.getString(R.string.dm_speed),
                values = MyPlayerSettingView.DM_SPEED_VALUES.map(MyPlayerSettingView::dmSpeedToLabel),
                selectedIndex = MyPlayerSettingView.DM_SPEED_VALUES.indexOfFirst { it == state.dmSpeed }.coerceAtLeast(0)
            )

            MyPlayerSettingView.ITEM_DM_ALLOW_TOP -> buildBooleanChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_ALLOW_TOP,
                title = context.getString(R.string.dm_allow_top),
                currentValue = state.dmAllowTop
            )

            MyPlayerSettingView.ITEM_DM_ALLOW_BOTTOM -> buildBooleanChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_ALLOW_BOTTOM,
                title = context.getString(R.string.dm_allow_bottom),
                currentValue = state.dmAllowBottom
            )

            MyPlayerSettingView.ITEM_DM_MERGE_DUPLICATE -> buildBooleanChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_MERGE_DUPLICATE,
                title = context.getString(R.string.dm_merge_duplicate),
                currentValue = state.dmMergeDuplicate
            )

            MyPlayerSettingView.ITEM_DM_SMART_SHIELD -> buildBooleanChoiceMenu(
                menuKey = MyPlayerSettingView.ITEM_DM_SMART_SHIELD,
                title = context.getString(R.string.dm_smart_shield),
                currentValue = state.dmSmartShield
            )

            else -> null
        }
    }

    fun screenRatioLabels(): Array<String> {
        return context.resources.getStringArray(R.array.screen_ratios)
    }

    private fun buildBooleanChoiceMenu(
        menuKey: Int,
        title: String,
        currentValue: Boolean
    ): DmChoiceMenu {
        return buildChoiceMenu(
            menuKey = menuKey,
            title = title,
            values = listOf(context.getString(R.string.on), context.getString(R.string.off)),
            selectedIndex = if (currentValue) 0 else 1
        )
    }

    private fun buildChoiceMenu(
        menuKey: Int,
        title: String,
        values: List<String>,
        selectedIndex: Int
    ): DmChoiceMenu {
        return DmChoiceMenu(
            menuKey = menuKey,
            title = title,
            values = values,
            selectedIndex = selectedIndex
        )
    }

    private fun speedDisplayLabel(currentSpeed: Float): String {
        val labels = resolvePlaybackSpeedLabels()
        val index = MyPlayerSettingView.PLAYBACK_SPEEDS.indexOfFirst { it == currentSpeed }
        return labels.getOrElse(index) { formatSpeed(currentSpeed) }
    }

    private fun resolvePlaybackSpeedLabels(): List<String> {
        if (floating) return MyPlayerSettingView.PLAYBACK_SPEEDS.map(::formatTvSpeed)
        val labels = context.resources.getStringArray(R.array.exo_controls_playback_speeds)
        return if (labels.size == MyPlayerSettingView.PLAYBACK_SPEEDS.size) {
            labels.toList()
        } else {
            MyPlayerSettingView.PLAYBACK_SPEEDS.map(::formatSpeed)
        }
    }

    private fun subtitleDisplayValue(
        subtitles: List<SubtitleInfoModel>,
        currentSubtitlePosition: Int
    ): String {
        return when {
            subtitles.isEmpty() -> context.getString(R.string.player_subtitle_unavailable)
            currentSubtitlePosition !in subtitles.indices -> context.getString(R.string.off)
            else -> {
                val track = subtitles.getOrNull(currentSubtitlePosition)
                    ?: return context.getString(R.string.player_subtitle_unavailable)
                if (isLikelyAiSubtitleTrack(track)) "${track.lanDoc} AI" else track.lanDoc
            }
        }
    }

    private fun getAreaDisplay(area: Int): String {
        return DmScreenArea.entries.firstOrNull { it.area == area }?.showName?.let { context.localizedSettingLabel(it) }
            ?: context.localizedSettingLabel(DmScreenArea.Full.showName)
    }

    private fun formatSpeed(speed: Float): String {
        if (floating) return formatTvSpeed(speed)
        return if (speed % 1f == 0f) {
            "${speed.toInt()}.0x"
        } else {
            "${speed}x"
        }
    }

    private fun Float.toDisplayString(): String {
        if (floating) return "${(this * 100).toInt()}%"
        return if (this % 1f == 0f) {
            String.format(Locale.getDefault(), "%.1f", this)
        } else {
            toString()
        }
    }

    private fun Boolean.toOpenCloseLabel(): String =
        if (this) context.getString(R.string.on) else context.getString(R.string.off)

    internal val AFTER_PLAY_OPTIONS = listOf(
        AfterPlayMode.NOTHING to context.getString(R.string.setting_after_play_none),
        AfterPlayMode.RECOMMEND to context.getString(R.string.setting_after_play_recommend),
        AfterPlayMode.PLAY_QUEUE to context.getString(R.string.setting_after_play_next_in_list),
        AfterPlayMode.NEXT_EPISODE to context.getString(R.string.setting_after_play_next_in_collection)
    )

    fun buildAfterPlayMenu(state: PanelState): List<PlayerSettingRow> {
        val rows = mutableListOf<PlayerSettingRow>(
            PlayerSettingRow.Header(title = context.getString(R.string.after_play))
        )
        val selectedIndex = AFTER_PLAY_OPTIONS.indexOfFirst { it.first == state.afterPlayMode }.coerceAtLeast(0)
        rows += AFTER_PLAY_OPTIONS.mapIndexed { index, option ->
            PlayerSettingRow.Item(
                id = index,
                title = option.second,
                checked = index == selectedIndex,
                showArrow = false
            )
        }
        return rows
    }

    private fun afterPlayModeLabel(mode: AfterPlayMode): String {
        return AFTER_PLAY_OPTIONS.firstOrNull { it.first == mode }?.second
            ?: context.getString(R.string.setting_after_play_none)
    }
}
