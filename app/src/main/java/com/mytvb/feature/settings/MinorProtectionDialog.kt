package com.mytvb.feature.settings

import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDialog
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.video.resolveThemedTextColor

internal fun Context.showMinorProtectionVerifyDialog(onVerified: () -> Unit) {
    val konamiCode = listOf(
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_UP,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_LEFT,
        KeyEvent.KEYCODE_DPAD_RIGHT
    )
    val inputSequence = mutableListOf<Int>()

    val px40 = resources.getDimensionPixelSize(R.dimen.px40)
    val px35 = resources.getDimensionPixelSize(R.dimen.px35)
    val px20 = resources.getDimensionPixelSize(R.dimen.px20)
    val px18 = resources.getDimensionPixelSize(R.dimen.px18)
    val px16 = resources.getDimensionPixelSize(R.dimen.px16)
    val px14 = resources.getDimensionPixelSize(R.dimen.px14)
    val textColor = resolveThemedTextColor(this@showMinorProtectionVerifyDialog, android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

    val dialog = AppCompatDialog(this@showMinorProtectionVerifyDialog, R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)

    val codeDisplayView = ScaledTextView(this@showMinorProtectionVerifyDialog).apply {
        text = "? ? ? ? ? ? ? ?"
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px40))
        setTypeface(null, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        setPadding(px16, px14, px16, px14)
    }

    var tapCount = 0
    var lastTapTime = 0L

    val root = LinearLayout(this@showMinorProtectionVerifyDialog).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.dialog_background)
        isClickable = true
        isFocusable = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultFocusHighlightEnabled = false
        }
        setOnClickListener {
            val now = System.currentTimeMillis()
            if (now - lastTapTime > 3000L) {
                tapCount = 1
            } else {
                tapCount++
            }
            lastTapTime = now
            if (tapCount >= 7) {
                tapCount = 0
                dialog.dismiss()
                onVerified()
            }
        }
        setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_LEFT,
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        inputSequence.add(keyCode)
                        val count = minOf(inputSequence.size, 8)
                        val display = buildString {
                            repeat(count) { append("* ") }
                            repeat(8 - count) { append("? ") }
                        }.trimEnd()
                        codeDisplayView.text = display
                        if (inputSequence.size >= 8) {
                            val last8 = inputSequence.takeLast(8)
                            if (last8 == konamiCode) {
                                dialog.dismiss()
                                onVerified()
                            } else {
                                inputSequence.clear()
                                codeDisplayView.text = "? ? ? ? ? ? ? ?"
                                AppToast.show(this@showMinorProtectionVerifyDialog, getString(R.string.konami_wrong))
                            }
                        }
                        true
                    }
                    else -> false
                }
            } else {
                false
            }
        }
    }

    root.addView(ScaledTextView(this@showMinorProtectionVerifyDialog).apply {
        text = getString(R.string.minor_protection)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
        setTypeface(null, android.graphics.Typeface.BOLD)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(px40, px35, px40, px20)
        layoutParams = lp
    })

    root.addView(View(this@showMinorProtectionVerifyDialog).apply {
        setBackgroundColor(0x1FFFFFFF)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
        lp.setMargins(px18, 0, px18, 0)
        layoutParams = lp
    })

    root.addView(ScaledTextView(this@showMinorProtectionVerifyDialog).apply {
        text = getString(R.string.konami_hint)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
        setLineSpacing(resources.getDimension(R.dimen.px6), 1f)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(px40, px20, px40, 0)
        layoutParams = lp
    })

    root.addView(codeDisplayView, LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(px40, px20, px40, 0) })

    DialogWindowFit.overlay(
        dialog,
        DialogWindowFit.wrapContentInScroll(this@showMinorProtectionVerifyDialog, root),
        resources.getDimensionPixelSize(R.dimen.px800),
        tag = "konami"
    )
    dialog.setOnShowListener { root.post { root.requestFocus() } }
    dialog.show()
}
