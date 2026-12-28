package com.mytvb.feature.detail

import android.view.KeyEvent
import androidx.appcompat.app.AppCompatDialog
import androidx.fragment.app.Fragment
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.databinding.DialogDescriptionBinding

internal fun Fragment.showDescriptionDialog(description: CharSequence) {
    val dialogBinding = DialogDescriptionBinding.inflate(layoutInflater)
    dialogBinding.textDescription.text = description
    val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)
    // 滚动容器不持有焦点，由弹窗处理遥控器上下键。
    dialog.setOnKeyListener { _, keyCode, event ->
        if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
        val step = resources.getDimensionPixelSize(R.dimen.px120)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                dialogBinding.scrollDescription.smoothScrollBy(0, -step)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                dialogBinding.scrollDescription.smoothScrollBy(0, step)
                true
            }
            else -> false
        }
    }
    DialogWindowFit.overlay(
        dialog, dialogBinding.root,
        resources.getDimensionPixelSize(R.dimen.px1200),
        heightPx = resources.getDimensionPixelSize(R.dimen.px800),
        tag = "description"
    )
    dialog.show()
}
