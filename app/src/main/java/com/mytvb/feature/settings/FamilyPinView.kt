package com.mytvb.feature.settings

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DimenRes
import com.mytvb.R
import com.mytvb.core.ui.base.ScaledTextView
import java.util.Locale

/** 遥控器与触屏共用数字键盘，面板不持有 PIN。 */
internal class FamilyPinView(context: Context) : LinearLayout(context) {
    var onDigit: (Int) -> Unit = {}
    var onDelete: () -> Unit = {}
    var onCancel: () -> Unit = {}

    private val gap = resources.getDimensionPixelSize(R.dimen.px12)
    val title: TextView = label(R.dimen.px40).apply { setTypeface(null, Typeface.BOLD) }
    val hint: TextView = label(R.dimen.px30).apply {
        setTextColor(0xFFD4DEEE.toInt())
        setLineSpacing(resources.getDimension(R.dimen.px6), 1f)
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val display: TextView = label(R.dimen.px40).apply {
        setBackgroundResource(R.drawable.kid_dialog_code)
        setPadding(gap, gap, gap, gap)
        setTypeface(null, Typeface.BOLD)
    }
    private val firstDigit = digit(1)
    val keypad: View = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(row(firstDigit, digit(2), digit(3)))
        addView(row(digit(4), digit(5), digit(6)))
        addView(row(digit(7), digit(8), digit(9)))
        addView(row(
            button().apply {
                setText(R.string.cancel)
                setOnClickListener { onCancel() }
            },
            digit(0),
            button().apply {
                setText(R.string.family_pin_delete)
                setOnClickListener { onDelete() }
            }
        ))
    }
    val secondary: TextView = button()
    val primary: TextView = button()

    init {
        orientation = VERTICAL
        isClickable = true
        isFocusable = false
        setBackgroundResource(R.drawable.kid_dialog_panel)
        val padding = resources.getDimensionPixelSize(R.dimen.px32)
        setPadding(padding, padding, padding, padding)
        addView(title, MATCH_PARENT, WRAP_CONTENT)
        addView(hint, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap })
        addView(display, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            setMargins(gap / 2, gap, gap / 2, 0)
        })
        addView(keypad, MATCH_PARENT, WRAP_CONTENT)
        addView(row(secondary, primary))
    }

    fun focusFirst() {
        when {
            keypad.visibility == VISIBLE && firstDigit.isEnabled -> firstDigit.requestFocus()
            primary.visibility == VISIBLE && primary.isEnabled -> primary.requestFocus()
            secondary.visibility == VISIBLE && secondary.isEnabled -> secondary.requestFocus()
        }
    }

    private fun label(@DimenRes size: Int) = ScaledTextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(size))
        setTextColor(Color.WHITE)
    }

    private fun button(@DimenRes size: Int = R.dimen.px30) = label(size).apply {
        isClickable = true
        isFocusable = true
        minHeight = resources.getDimensionPixelSize(R.dimen.px76)
        setBackgroundResource(R.drawable.kid_shortcut)
        setTextColor(context.getColorStateList(R.color.kid_dialog_text))
        setPadding(gap / 2, gap / 2, gap / 2, gap / 2)
    }

    private fun digit(value: Int) = button(R.dimen.px36).apply {
        text = String.format(Locale.ROOT, "%d", value)
        setOnClickListener { onDigit(value) }
    }

    private fun row(vararg keys: TextView) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        isBaselineAligned = false
        for (key in keys) {
            addView(key, LayoutParams(0, MATCH_PARENT, 1f).apply {
                setMargins(gap / 2, gap, gap / 2, 0)
            })
        }
    }
}
