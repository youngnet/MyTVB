package com.mytvb.ui.adapter

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.os.Build
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import android.view.View
import android.widget.TextView
import com.mytvb.R
import com.mytvb.core.ui.video.resolveThemedTextColor
import com.mytvb.core.ui.view.PlayingEqualizerDrawable

/** 正片和花絮共用。预取时只准备文字，未重新绑定就返回屏幕的卡片也能恢复动画。 */
internal class EpisodeTitle(
    private val title: TextView,
    private val position: TextView? = null
) : View.OnAttachStateChangeListener, Drawable.Callback {
    private val defaultTitleColors = title.textColors
    private val defaultPositionColors = position?.textColors
    private var icon: PlayingEqualizerDrawable? = null
    private var showIcon = false

    init {
        title.addOnAttachStateChangeListener(this)
    }

    fun bind(text: String, current: Boolean) {
        val color = if (current) {
            resolveThemedTextColor(title.context, androidx.appcompat.R.attr.colorAccent, 0xFFBB86FC.toInt())
        } else null
        if (color != null) {
            title.setTextColor(color)
            position?.setTextColor(color)
        } else {
            title.setTextColor(defaultTitleColors)
            position?.setTextColor(defaultPositionColors)
        }

        showIcon = color != null && text.isNotBlank()
        if (color == null || !showIcon) {
            icon?.stop()
            title.text = text
            return
        }
        val drawable = icon?.apply { setColor(color) } ?: PlayingEqualizerDrawable(color).also {
            it.callback = this
            icon = it
        }
        val size = title.resources.getDimensionPixelSize(R.dimen.px26)
        drawable.setBounds(0, 0, size, size)
        // 首字符画动效，第二个空格留出图标与文字的间距。
        title.text = SpannableStringBuilder("  ").apply {
            setSpan(centeredIcon(drawable), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(text)
        }
        if (title.isAttachedToWindow) drawable.start() else drawable.stop()
    }

    override fun onViewAttachedToWindow(v: View) {
        if (showIcon) icon?.start()
    }

    override fun onViewDetachedFromWindow(v: View) {
        icon?.stop()
    }

    override fun invalidateDrawable(who: Drawable) = title.invalidate()
    override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
    override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit

    private fun centeredIcon(icon: Drawable): ImageSpan {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return ImageSpan(icon, ImageSpan.ALIGN_CENTER)
        // Android 6–9 没有 ALIGN_CENTER，沿用新版按行高居中的算法。
        return object : ImageSpan(icon) {
            override fun draw(
                canvas: Canvas, text: CharSequence?, start: Int, end: Int,
                x: Float, top: Int, y: Int, bottom: Int, paint: Paint
            ) {
                val centerY = top + (bottom - top) / 2
                canvas.save()
                canvas.translate(x, (centerY - icon.bounds.height() / 2).toFloat())
                icon.draw(canvas)
                canvas.restore()
            }
        }
    }
}
