package com.mytvb.ui.dialog

import android.content.Context
import android.content.res.Configuration
import android.view.LayoutInflater
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.UiTextScale
import com.mytvb.core.ui.decoration.LinearSpacingItemDecoration
import com.mytvb.model.favorite.FavoriteFolderModel
import com.mytvb.ui.adapter.FavoriteFolderDialogAdapter

/** 两个入口共用选择框。选中后由原入口执行收藏、换夹或移除。 */
internal fun Context.showFavoriteFolderChooser(
    folders: List<FavoriteFolderModel>,
    isFavorited: Boolean,
    onPick: (FavoriteFolderModel) -> Unit
) {
    val tv = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val dialog = AppCompatDialog(this, R.style.DialogTheme)
    val layout = if (tv) R.layout.dialog_setting_choice else R.layout.dialog_favorite_folder
    val root = LayoutInflater.from(this).inflate(layout, null)
    val height = if (tv) {
        val rows = folders.size.coerceIn(1, 5) * resources.getDimensionPixelSize(R.dimen.px120)
        ((rows + resources.getDimensionPixelSize(R.dimen.px158)) * UiTextScale.scale().coerceAtLeast(1f))
            .toInt().coerceAtMost(resources.getDimensionPixelSize(R.dimen.px800))
    } else resources.getDimensionPixelSize(R.dimen.px615)
    DialogWindowFit.overlay(
        dialog, root, resources.getDimensionPixelSize(if (tv) R.dimen.px935 else R.dimen.px800),
        heightPx = height, tag = "favFolder"
    )
    if (!tv) root.setOnClickListener { dialog.dismiss() }
    root.findViewById<TextView>(R.id.top_title).setText(
        when {
            tv -> R.string.tv_choose_folder
            isFavorited -> R.string.collection_
            else -> R.string.collection
        }
    )
    val choices = FavoriteFolderDialogAdapter(folders) { position ->
        val folder = folders.getOrNull(position) ?: return@FavoriteFolderDialogAdapter
        dialog.dismiss()
        onPick(folder)
    }
    val list = root.findViewById<RecyclerView>(R.id.recyclerView)
    list.layoutManager = LinearLayoutManager(this)
    list.adapter = choices
    if (!tv) {
        list.addItemDecoration(LinearSpacingItemDecoration(resources.getDimensionPixelSize(R.dimen.px2), includeBottom = true))
    }
    dialog.setOnShowListener { list.post { choices.requestInitialFocus(list) } }
    dialog.show()
}
