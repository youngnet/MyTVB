package com.mytvb.feature.settings

import android.content.res.Configuration
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.UiTextScale
import com.mytvb.core.ui.decoration.LinearSpacingItemDecoration
import com.mytvb.ui.adapter.SettingSelectionDialogAdapter

internal fun SettingsFragment.showChoiceDialog(
    title: String,
    currentValue: String,
    options: Array<String>,
    onSelected: (String) -> Unit
) {
    val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
    dialog.setCanceledOnTouchOutside(true)
    val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    // 横屏短列表收紧空白，长列表最多预留六行；放大字号或选项折行仍可滚动。
    val panelHeight = if (landscape) {
        val height = resources.getDimensionPixelSize(R.dimen.px158) +
            options.size.coerceIn(2, 6) * resources.getDimensionPixelSize(R.dimen.px96)
        (height * UiTextScale.scale().coerceAtLeast(1f)).toInt()
            .coerceAtMost(resources.getDimensionPixelSize(R.dimen.px800))
    } else {
        resources.getDimensionPixelSize(R.dimen.px615)
    }
    DialogWindowFit.overlay(
        dialog,
        layoutInflater.inflate(R.layout.dialog_setting_choice, null),
        resources.getDimensionPixelSize(if (landscape) R.dimen.px935 else R.dimen.px800),
        heightPx = panelHeight,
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
                resources.getDimensionPixelSize(if (landscape) R.dimen.px6 else R.dimen.px2),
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
