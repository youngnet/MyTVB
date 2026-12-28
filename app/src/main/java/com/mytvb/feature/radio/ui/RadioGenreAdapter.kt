package com.mytvb.feature.radio.ui

import android.content.res.Configuration
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.core.ui.focus.VideoCardFocusHelper
import com.mytvb.databinding.CellRadioProvinceBinding
import com.mytvb.feature.radio.model.RadioGenre

class RadioGenreAdapter(
    private val onSelect: (RadioGenre) -> Unit,
    private val onTopEdgeUp: () -> Boolean,
    private val onDownToList: () -> Boolean,
    private val onLeftEdge: () -> Boolean,
    private val onRightEdge: () -> Boolean,
) : RecyclerView.Adapter<RadioGenreAdapter.ViewHolder>() {

    private val tabSwitch = FocusAutoSwitch.Pending()
    private val items = ArrayList<RadioGenre>()
    private var selectedId: String? = null

    fun submitGenres(genres: List<RadioGenre>, selectedId: String?) {
        if (genres == items) {
            if (selectedId == this.selectedId) return
            if (selectedId != null) {
                selectGenre(selectedId)
                return
            }
            val oldIndex = items.indexOfFirst { it.id == this.selectedId }
            this.selectedId = null
            if (oldIndex >= 0) {
                notifyItemChanged(oldIndex)
            }
            return
        }
        tabSwitch.cancel()
        items.clear()
        items.addAll(genres)
        this.selectedId = selectedId
        notifyDataSetChanged()
    }

    fun selectGenre(id: String) {
        if (selectedId == id) return
        val oldIndex = items.indexOfFirst { it.id == selectedId }
        val newIndex = items.indexOfFirst { it.id == id }
        selectedId = id
        if (oldIndex >= 0) {
            notifyItemChanged(oldIndex)
        }
        if (newIndex >= 0) {
            notifyItemChanged(newIndex)
        }
    }

    fun selectedPosition(): Int {
        if (items.isEmpty()) return RecyclerView.NO_POSITION
        val idx = items.indexOfFirst { it.id == selectedId }
        return if (idx >= 0) idx else 0
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = CellRadioProvinceBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false,
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun onViewRecycled(holder: ViewHolder) {
        tabSwitch.cancel(holder.itemView)
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        tabSwitch.cancel()
        super.onDetachedFromRecyclerView(recyclerView)
    }

    inner class ViewHolder(
        private val binding: CellRadioProvinceBinding,
    ) : RecyclerView.ViewHolder(binding.root) {

        private val primaryTextColor = resolveThemeColor(binding.root.context, android.R.attr.textColorPrimary)
        private val focusedTextColor = resolveThemeColor(
            binding.root.context,
            com.google.android.material.R.attr.colorOnPrimary,
        ).takeIf { it != 0 } ?: ContextCompat.getColor(binding.root.context, R.color.white)

        init {
            binding.root.setOnClickListener {
                tabSwitch.cancel()
                items.getOrNull(bindingAdapterPosition)?.let(onSelect)
            }
            binding.root.setOnFocusChangeListener { v, hasFocus ->
                applyTextColor(hasFocus)
                if (!hasFocus) {
                    tabSwitch.cancel(v)
                    return@setOnFocusChangeListener
                }
                val target = items.getOrNull(bindingAdapterPosition)?.id ?: return@setOnFocusChangeListener
                if (target != selectedId && FocusAutoSwitch.enabled()) {
                    tabSwitch.schedule(v) {
                        val item = items.getOrNull(bindingAdapterPosition)
                        if (item != null && item.id == target && target != selectedId) onSelect(item)
                    }
                }
            }
            val edgeKeyListener = View.OnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@OnKeyListener false
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return@OnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> onTopEdgeUp()
                    KeyEvent.KEYCODE_DPAD_DOWN -> onDownToList()
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        // 行边缘按键吞掉,焦点停在原地,不外流回侧栏
                        if (position == 0) true else false
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (position == items.lastIndex) true else false
                    }
                    else -> false
                }
            }
            VideoCardFocusHelper.bindSidebarExit(
                view = binding.root,
                onTopEdgeUp = onTopEdgeUp,
                onLeftEdge = onLeftEdge,
                onRightEdge = onRightEdge,
                handleListDpadDown = false,
                chainedListener = edgeKeyListener,
            )
        }

        fun bind(genre: RadioGenre) {
            val selected = genre.id == selectedId
            binding.tvRadioProvince.text = genre.name.removeSuffix("台")
            binding.tvRadioProvince.isSelected = selected
            applyTextColor(binding.root.isFocused)
        }

        private fun applyTextColor(hasFocus: Boolean) {
            if (binding.root.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return
            binding.tvRadioProvince.setTextColor(
                if (hasFocus || binding.tvRadioProvince.isSelected) focusedTextColor else primaryTextColor,
            )
        }
    }
}
