package com.mytvb.ui.dialog

import android.content.Context
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatDialog
import androidx.core.view.isVisible
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.databinding.CellSettingChoiceBinding
import com.mytvb.databinding.DialogTvConfirmationBinding

/** 横屏播放器的确认框。焦点移动不会改变选择，只有确认按钮会提交。 */
internal fun Context.buildTvConfirmation(
    title: String,
    tag: String,
    message: String? = null,
    confirmLabel: String = getString(R.string.confirm),
    options: List<String> = emptyList(),
    initialSelection: Int = 0,
    onConfirm: (Int) -> Unit
): AppCompatDialog {
    val dialog = AppCompatDialog(this, R.style.DialogTheme)
    val inflater = LayoutInflater.from(this)
    val panel = DialogTvConfirmationBinding.inflate(inflater)
    panel.title.text = title
    panel.message.text = message
    panel.message.isVisible = !message.isNullOrEmpty()
    panel.choices.isVisible = options.isNotEmpty()
    var selected = initialSelection.coerceIn(0, options.lastIndex.coerceAtLeast(0))
    val rows = options.map { label ->
        CellSettingChoiceBinding.inflate(inflater, panel.choices, true).apply { tvTitle.text = label }
    }
    fun select(index: Int) {
        selected = index
        rows.forEachIndexed { i, row ->
            row.root.isSelected = i == index
            row.iconCheck.isVisible = i == index
            row.tvCurrent.isVisible = false
        }
    }
    select(selected)
    rows.forEachIndexed { i, row -> row.root.setOnClickListener { select(i) } }
    panel.cancel.setOnClickListener { dialog.dismiss() }
    panel.confirm.text = confirmLabel
    panel.confirm.setOnClickListener {
        dialog.dismiss()
        onConfirm(selected)
    }
    DialogWindowFit.overlay(
        dialog, DialogWindowFit.wrapContentInScroll(this, panel.root),
        resources.getDimensionPixelSize(R.dimen.px800), tag = tag
    )
    dialog.setOnShowListener {
        panel.root.post { (rows.getOrNull(selected)?.root ?: panel.confirm).requestFocus() }
    }
    return dialog
}
