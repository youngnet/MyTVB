package com.mytvb.feature.player.view

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R

internal class PlayerSettingListAdapter(
    private val onClick: (PlayerSettingRow.Item) -> Unit,
    private val pinnedTitle: TextView? = null
) : ListAdapter<PlayerSettingRow, RecyclerView.ViewHolder>(DiffCallback) {

    companion object {
        private const val VIEW_TYPE_HEADER = 0
        private const val VIEW_TYPE_ITEM = 1
    }

    var currentMenuKey: Int = 0
        private set

    // 菜单模型始终含首行标题。横屏浮动菜单把标题固定到列表外，焦点记忆仍用模型位置。
    private val titleOffset = if (pinnedTitle == null) 0 else 1
    fun adapterPosition(menuPosition: Int): Int = menuPosition - titleOffset
    fun menuPosition(adapterPosition: Int): Int = adapterPosition + titleOffset

    fun submitRows(menuKey: Int, newRows: List<PlayerSettingRow>, onCommitted: Runnable? = null) {
        currentMenuKey = menuKey
        if (pinnedTitle != null) {
            pinnedTitle.text = (newRows.first() as PlayerSettingRow.Header).title
            submitList(newRows.drop(1), onCommitted)
        } else {
            submitList(newRows, onCommitted)
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (getItem(position)) {
            is PlayerSettingRow.Header -> VIEW_TYPE_HEADER
            is PlayerSettingRow.Item -> VIEW_TYPE_ITEM
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == VIEW_TYPE_HEADER) {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.cell_player_setting_head, parent, false)
            HeaderViewHolder(view)
        } else {
            val floating = pinnedTitle != null
            val layout = if (floating) R.layout.player_menu_item else R.layout.cell_player_setting
            val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
            ItemViewHolder(view, onClick, floating)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is PlayerSettingRow.Header -> (holder as HeaderViewHolder).bind(row)
            is PlayerSettingRow.Item -> (holder as ItemViewHolder).bind(row)
        }
    }

    private class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val titleView: TextView = view.findViewById(R.id.textView)
        private val subTitleView: TextView = view.findViewById(R.id.subTextView)

        fun bind(row: PlayerSettingRow.Header) {
            titleView.text = row.title
            val hasSubTitle = !row.subTitle.isNullOrBlank()
            subTitleView.visibility = if (hasSubTitle) View.VISIBLE else View.GONE
            subTitleView.text = row.subTitle.orEmpty()
        }
    }

    private class ItemViewHolder(
        view: View,
        private val onClick: (PlayerSettingRow.Item) -> Unit,
        private val floating: Boolean
    ) : RecyclerView.ViewHolder(view) {
        private val iconView: ImageView = view.findViewById(R.id.imageView)
        private val titleView: TextView = view.findViewById(R.id.text_view_primary)
        private val valueView: TextView = view.findViewById(R.id.text_view_sub)
        private val arrowView: ImageView = view.findViewById(R.id.icon_more)
        private val checkView: ImageView = view.findViewById(R.id.icon_check)
        private var currentItem: PlayerSettingRow.Item? = null

        init {
            view.isFocusable = true
            view.isClickable = true
            view.setOnClickListener {
                currentItem?.let(onClick)
            }
        }

        fun bind(item: PlayerSettingRow.Item) {
            currentItem = item
            itemView.isPressed = false
            itemView.isActivated = false
            itemView.isSelected = false
            itemView.jumpDrawablesToCurrentState()
            titleView.text = item.title
            val hasValue = item.value.isNotBlank()
            valueView.visibility = if (hasValue) View.VISIBLE else View.GONE
            valueView.text = item.value

            val iconRes = item.iconRes
            if (iconRes != null) {
                iconView.visibility = View.VISIBLE
                iconView.setImageResource(iconRes)
            } else {
                iconView.visibility = if (floating) View.GONE else View.INVISIBLE
            }

            if (floating) {
                // 选中标记不参与焦点背景，焦点移开后依然能看到当前生效的选项。
                itemView.isSelected = item.checked
                val params = itemView.layoutParams as RecyclerView.LayoutParams
                params.topMargin = itemView.resources.getDimensionPixelSize(
                    if (item.startsGroup) R.dimen.px18 else R.dimen.px2
                )
            }
            checkView.visibility = if (item.checked) View.VISIBLE else View.GONE
            arrowView.visibility = if (!item.checked && item.showArrow) View.VISIBLE else View.GONE
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<PlayerSettingRow>() {
        override fun areItemsTheSame(oldItem: PlayerSettingRow, newItem: PlayerSettingRow): Boolean {
            return when {
                oldItem is PlayerSettingRow.Header && newItem is PlayerSettingRow.Header ->
                    oldItem.title == newItem.title && oldItem.subTitle == newItem.subTitle

                oldItem is PlayerSettingRow.Item && newItem is PlayerSettingRow.Item ->
                    oldItem.id == newItem.id

                else -> false
            }
        }

        override fun areContentsTheSame(oldItem: PlayerSettingRow, newItem: PlayerSettingRow): Boolean {
            return oldItem == newItem
        }
    }
}
