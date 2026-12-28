package com.mytvb.feature.player.view

import android.content.Context
import android.content.res.Configuration
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatDialog
import androidx.recyclerview.widget.LinearLayoutManager
import com.mytvb.R
import com.mytvb.core.ui.base.ChoiceDialog
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.focus.cancelRowFocus
import com.mytvb.core.ui.focus.focusListRow
import com.mytvb.databinding.PlayerMenuPanelBinding

/** 电视直播和央视点播的画质、线路、选集菜单。横屏复用播放菜单，竖屏沿用通用选择框。 */
internal object PlayerChoiceDialog {
    fun show(
        context: Context,
        title: String,
        options: List<String>,
        selectedIndex: Int,
        wide: Boolean = false,
        onDismiss: (() -> Unit)? = null,
        onSelected: (Int) -> Unit
    ): AppCompatDialog? {
        if (options.isEmpty()) {
            onDismiss?.invoke()
            return null
        }
        if (context.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            return ChoiceDialog.show(context, title, options, selectedIndex, onDismiss, onSelected)
        }
        val dialog = AppCompatDialog(context, R.style.DialogTheme)
        if (onDismiss != null) dialog.setOnDismissListener { onDismiss() }
        val panel = PlayerMenuPanelBinding.inflate(LayoutInflater.from(context))
        panel.root.isClickable = true
        panel.iconBack.setImageResource(R.drawable.ic_close)
        panel.viewButton.contentDescription = context.getString(R.string.close)
        panel.viewButton.setOnClickListener { dialog.dismiss() }

        val list = panel.recyclerView
        val items = PlayerSettingListAdapter(
            onClick = { row ->
                dialog.dismiss()
                onSelected(row.id)
            },
            pinnedTitle = panel.playerMenuTitle
        )
        list.layoutManager = LinearLayoutManager(context)
        list.itemAnimator = null
        list.adapter = items
        items.submitRows(0, rows(title, options, selectedIndex))

        val res = context.resources
        val screen = res.displayMetrics
        val edge = minOf(res.getDimensionPixelSize(R.dimen.px90), screen.widthPixels / 20)
        val bottom = minOf(res.getDimensionPixelSize(R.dimen.px60), screen.heightPixels / 12)
        DialogWindowFit.overlay(
            dialog, panel.root,
            widthPx = minOf(res.getDimensionPixelSize(if (wide) R.dimen.px740 else R.dimen.px470), screen.widthPixels - edge * 2),
            gravity = Gravity.BOTTOM or Gravity.END,
            tag = "player_choice"
        ).setPadding(0, bottom, edge, bottom)
        val initial = selectedIndex.takeIf { it in options.indices } ?: 0
        dialog.setOnShowListener { list.focusListRow(initial) }
        dialog.setOnKeyListener { _, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val step = when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> -1
                KeyEvent.KEYCODE_DPAD_DOWN -> 1
                else -> return@setOnKeyListener false
            }
            val current = list.focusedChild?.let(list::getChildAdapterPosition) ?: -1
            when {
                panel.viewButton.hasFocus() && step > 0 -> list.focusListRow(0)
                panel.viewButton.hasFocus() -> Unit
                current < 0 -> list.focusListRow(initial)
                current + step < 0 -> {
                    list.cancelRowFocus()
                    panel.viewButton.requestFocus()
                }
                current + step < options.size -> list.focusListRow(current + step)
            }
            true
        }
        dialog.show()
        return dialog
    }

    internal fun rows(title: String, options: List<String>, selectedIndex: Int): List<PlayerSettingRow> =
        listOf(PlayerSettingRow.Header(title)) + options.mapIndexed { index, label ->
            PlayerSettingRow.Item(id = index, title = label, checked = index == selectedIndex, showArrow = false)
        }
}
