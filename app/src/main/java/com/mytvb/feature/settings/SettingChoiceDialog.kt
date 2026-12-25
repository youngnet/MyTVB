package com.mytvb.feature.settings

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.ui.adapter.SettingSelectionDialogAdapter
import com.mytvb.core.ui.decoration.LinearSpacingItemDecoration
import com.mytvb.core.ui.base.DialogWindowFit

internal fun SettingsFragment.showChoiceDialog(
    title: String,
    currentValue: String,
    options: Array<String>,
    onSelected: (String) -> Unit
) {
    val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)
    // 固定尺寸卡片（布局根 match_parent 依赖窗口定尺寸），fill 载体下显式传高
    DialogWindowFit.overlay(
        dialog,
        layoutInflater.inflate(R.layout.dialog_setting_choice, null),
        resources.getDimensionPixelSize(R.dimen.px800),
        heightPx = resources.getDimensionPixelSize(R.dimen.px615),
        tag = "settingChoice"
    )
    dialog.findViewById<View>(R.id.dialog_root)?.setOnClickListener { dialog.dismiss() }

    val titleView = dialog.findViewById<TextView>(R.id.top_title)
    val recyclerView = dialog.findViewById<RecyclerView>(R.id.recyclerView)
    titleView?.text = title

    val choiceAdapter = SettingSelectionDialogAdapter(
        options = options.toList(),
        selectedIndex = options.indexOf(currentValue).coerceAtLeast(0)
    ) { selectedIndex ->
        options.getOrNull(selectedIndex)?.let(onSelected)
        dialog.dismiss()
    }

    val dialogLayoutManager = createExtraSpaceLayoutManager(
        resources.getDimensionPixelSize(R.dimen.px100)
    )
    recyclerView?.layoutManager = dialogLayoutManager
    recyclerView?.adapter = choiceAdapter
    if (recyclerView != null && recyclerView.itemDecorationCount == 0) {
        recyclerView.addItemDecoration(
            LinearSpacingItemDecoration(
                resources.getDimensionPixelSize(R.dimen.px2),
                includeBottom = true
            )
        )
    }

    dialog.setOnShowListener {
        recyclerView?.post {
            choiceAdapter.requestInitialFocus(recyclerView)
        }
    }
    dialog.show()
}
