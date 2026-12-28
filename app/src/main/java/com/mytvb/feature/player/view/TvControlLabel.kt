package com.mytvb.feature.player.view

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.children
import com.mytvb.R
import com.mytvb.core.ui.base.UiTextScale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** 点播和直播横屏调整按钮尺寸，按键映射和显隐仍由原控制栏管理。 */
internal fun MyPlayerControlView.styleTvButtons() {
    val rows = listOf(R.id.exo_basic_controls, R.id.exo_extra_controls)
    val unit = resources.displayMetrics.density
    fun px(size: Int) = (size * unit).roundToInt()
    rows.forEach { row ->
        findViewById<ViewGroup>(row).apply {
            clipChildren = false
            children.filterIsInstance<PlayerControlButton>().forEach { button ->
                if (tvLiveControls) {
                    // 直播没有可聚焦的进度条，上键直接回到左上角返回按钮。
                    button.nextFocusUpId = R.id.button_back
                    if (button.id == R.id.button_line || button.id == R.id.button_live_settings) {
                        button.setImageDrawable(null)
                    }
                }
                val play = button.id == R.id.button_play
                val size = if (play) 96 else 80
                val icon = when (button.id) {
                    R.id.button_rewind, R.id.button_fast_forward -> 46
                    R.id.button_previous, R.id.button_next -> 50
                    R.id.button_play -> 40
                    R.id.button_repeat, R.id.button_related, R.id.button_more -> 52
                    else -> 44
                }
                val inset = px((size - icon) / 2)
                button.layoutParams = (button.layoutParams as ViewGroup.MarginLayoutParams).apply {
                    width = px(size)
                    height = px(size)
                    marginEnd = px(10)
                }
                button.setPadding(inset, inset, inset, inset)
                button.imageTintList = ContextCompat.getColorStateList(context, R.color.spotlight_control_tint)
                button.setBackgroundResource(if (play) R.drawable.player_vod_round else R.drawable.player_vod_pill)
                when (button.id) {
                    R.id.button_play_speed, R.id.button_video_quality -> button.setImageDrawable(null)
                    R.id.button_choose_episode -> button.setTvLabel(context.getString(R.string.choose_episode))
                    R.id.button_dm_switch -> button.setTvLabel(context.getString(R.string.tv_settings_dm))
                    R.id.exo_settings -> button.setImageResource(R.drawable.ic_setting)
                    R.id.exo_overflow_show -> button.setImageResource(R.drawable.ic_player_setting)
                    R.id.button_rewind, R.id.button_fast_forward -> {
                        button.setImageResource(R.drawable.player_vod_seek)
                        button.setTvLabel((MyPlayerControlView.DEFAULT_FAST_FORWARD_MS / 1000).toString())
                    }
                }
            }
        }
    }
}

internal class TvControlLabel(private val button: PlayerControlButton) {
    private val seek = button.id == R.id.button_rewind || button.id == R.id.button_fast_forward
    private val withIcon = button.id == R.id.button_choose_episode || button.id == R.id.button_dm_switch
    private val density = button.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val colors = ContextCompat.getColorStateList(button.context, R.color.spotlight_control_tint)!!
    private var text = ""
    private var baseline = 0f
    private var centerOffset = 0f

    fun setText(value: String) {
        if (text == value) return
        text = value
        paint.textSize = when {
            seek && value.length > 2 -> 14f
            seek -> 18f
            else -> 30f * UiTextScale.scale()
        } * density
        baseline = -(paint.ascent() + paint.descent()) / 2f
        if (!seek) {
            val textWidth = ceil(paint.measureText(value)).toInt()
            val gutter = (18 * density).roundToInt()
            val iconSpace = if (withIcon) (54 * density).roundToInt() else 0
            centerOffset = iconSpace / 2f
            val width = maxOf((80 * density).roundToInt(), iconSpace + textWidth + 2 * gutter)
            if (withIcon) {
                val pad = (16 * density).roundToInt()
                button.setPadding(gutter, pad, width - gutter - (48 * density).roundToInt(), pad)
            }
            if (button.layoutParams.width != width) {
                button.layoutParams = button.layoutParams.apply { this.width = width }
            }
        }
        button.invalidate()
    }

    fun draw(canvas: Canvas) {
        paint.color = colors.getColorForState(button.drawableState, colors.defaultColor)
        canvas.drawText(text, button.width / 2f + centerOffset, button.height / 2f + baseline, paint)
    }
}
