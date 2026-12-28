package com.mytvb.feature.settings

import android.content.res.Configuration
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDialog
import androidx.core.view.isVisible
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.databinding.DialogSettingInputBinding

/** 保存返回 false 时保留输入和焦点，便于直接修正。 */
internal fun SettingsFragment.showSettingInput(
    tag: String,
    @StringRes title: Int,
    @StringRes hint: Int,
    @StringRes reset: Int,
    initial: String,
    @StringRes description: Int = 0,
    uri: Boolean = false,
    onReset: () -> Unit,
    onSave: (String) -> Boolean
) {
    val context = requireContext()
    val dialog = AppCompatDialog(context, R.style.DialogTheme)
    val views = DialogSettingInputBinding.inflate(layoutInflater)
    views.title.setText(title)
    views.description.isVisible = description != 0
    if (description != 0) views.description.setText(description)
    views.input.setHint(hint)
    if (uri) views.input.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI
    views.input.setText(initial)
    views.input.setOnKeyListener { _, key, event ->
        key == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN &&
            views.reset.requestFocus()
    }
    views.reset.setText(reset)
    views.reset.setOnClickListener {
        onReset()
        dialog.dismiss()
    }
    views.cancel.setOnClickListener { dialog.dismiss() }
    views.save.setOnClickListener {
        if (onSave(views.input.text.toString().trim())) dialog.dismiss()
    }
    dialog.setCanceledOnTouchOutside(true)
    val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    DialogWindowFit.overlay(
        dialog,
        DialogWindowFit.wrapContentInScroll(context, views.root),
        resources.getDimensionPixelSize(if (landscape) R.dimen.px1000 else R.dimen.px800),
        tag = tag
    )
    dialog.setOnShowListener { views.input.requestFocus() }
    dialog.show()
}
