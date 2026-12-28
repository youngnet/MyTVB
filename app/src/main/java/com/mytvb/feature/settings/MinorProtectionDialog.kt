package com.mytvb.feature.settings

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.video.resolveThemedTextColor

internal fun FragmentActivity.showMinorProtectionVerifyDialog(
    immersive: Boolean = false,
    owner: LifecycleOwner = this,
    managePin: Boolean = false,
    onVerified: () -> Unit
): AppCompatDialog {
    val store = FamilyPinStore(this)
    if (store.configured) {
        return FamilyPinDialog(this, owner, FamilyPinFlow(store, managePin), onVerified).show()
    }
    return showLegacyVerification(immersive, owner) {
        // 首次设置也需要原家长验证。旧弹窗不能绕过此后生效的 PIN。
        if (!store.configured) {
            if (managePin) {
                FamilyPinDialog(this, owner, FamilyPinFlow(store, manage = true, enrolling = true), onVerified).show()
            } else {
                onVerified()
            }
        }
    }
}

internal fun AppCompatDialog.dismissOnStop(owner: LifecycleOwner, onClose: () -> Unit = {}) {
    val observer = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) = dismiss()
    }
    owner.lifecycle.addObserver(observer)
    setOnDismissListener {
        owner.lifecycle.removeObserver(observer)
        onClose()
    }
}

private fun Context.showLegacyVerification(
    immersive: Boolean, owner: LifecycleOwner, onVerified: () -> Unit
): AppCompatDialog {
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
    // 少儿入口保留独立暗色主题，普通青少年设置跟随电视当前主题。
    val tv = !immersive && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val textColor = if (immersive) Color.WHITE else
        resolveThemedTextColor(this, android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

    val dialog = AppCompatDialog(this, R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)
    dialog.dismissOnStop(owner)
    fun accept() {
        if (!dialog.isShowing || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        dialog.dismiss()
        onVerified()
    }

    val codeDisplayView = ScaledTextView(this).apply {
        text = "? ? ? ? ? ? ? ?"
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px40))
        setTypeface(null, android.graphics.Typeface.BOLD)
        gravity = Gravity.CENTER
        when {
            immersive -> setBackgroundResource(R.drawable.kid_dialog_code)
            tv -> setBackgroundResource(R.drawable.tv_setting_dialog_input)
        }
        setPadding(px16, px14, px16, px14)
    }

    var tapCount = 0
    var lastTapTime = 0L

    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(
            when {
                immersive -> R.drawable.kid_dialog_panel
                tv -> R.drawable.tv_setting_dialog_panel
                else -> R.drawable.dialog_background
            }
        )
        if (immersive || tv) setPadding(0, 0, 0, px35)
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
                accept()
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
                                accept()
                            } else {
                                inputSequence.clear()
                                codeDisplayView.text = "? ? ? ? ? ? ? ?"
                                AppToast.show(this@showLegacyVerification, getString(R.string.konami_wrong))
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

    root.addView(ScaledTextView(this).apply {
        text = getString(R.string.minor_protection)
        setTextColor(textColor)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(if (immersive || tv) R.dimen.px40 else R.dimen.px36))
        setTypeface(null, android.graphics.Typeface.BOLD)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.setMargins(px40, px35, px40, px20)
        layoutParams = lp
    })

    root.addView(View(this).apply {
        setBackgroundColor(if (tv) (textColor and 0x00FFFFFF) or 0x24000000 else 0x1FFFFFFF)
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
        val margin = if (immersive || tv) px40 else px18
        lp.setMargins(margin, 0, margin, 0)
        layoutParams = lp
    })

    root.addView(ScaledTextView(this).apply {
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
        DialogWindowFit.wrapContentInScroll(this, root),
        resources.getDimensionPixelSize(R.dimen.px800),
        tag = "konami"
    )
    dialog.setOnShowListener { root.post { root.requestFocus() } }
    dialog.show()
    return dialog
}
