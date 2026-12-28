package com.mytvb.feature.home

import com.mytvb.core.ui.video.resolveThemedTextColor

import android.content.Context
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.ReorderList
import com.mytvb.core.ui.decoration.LinearSpacingItemDecoration
import com.mytvb.databinding.CellHomeTabEntryBinding
import com.mytvb.databinding.DialogHomeTabsBinding

/**
 * 首页页签设置弹窗：调整页签顺序与显示/隐藏，确认后落盘并即时应用到首页。
 *
 * 交互骨架与控制条按钮排序弹窗（ControlBarOrderManageDialog）统一：
 * - 键鼠路由由 [dispatchKeyEvent] 统一接管，**不走系统焦点链**（TV 上 requestFocus
 *   受窗口/touch mode 影响，触摸后再按键焦点会丢）；选中态用 isSelected 自绘。
 * - 上下键移动选中（可到末尾「确认」按钮）；短按 OK 切换该页签显示/隐藏；
 *   **长按 OK** 拿起整行，上下键换位，再单击 OK/BACK 放下；
 * - 触摸：点击行切换显示，长按拖动排序（ItemTouchHelper）。
 * 隐藏项仍保留在列表中（否则无法再打开），顺序对隐藏项同样生效；至少保留一个可见页签。
 */
class HomeTabsDialog(
    context: Context,
    private val onConfirmed: () -> Unit = {},
) : AppCompatDialog(context, R.style.DialogTheme) {

    private val entries = HomeTabPrefs.loadEntries().toMutableList()
    private val adapter = TabsAdapter()
    private val order: ReorderList
    private var confirmButton: View? = null
    private var hintView: TextView? = null

    /** 选中位：0..entries.lastIndex = 行；entries.size = 底部「确认」按钮。 */
    private var selectedPosition = 0

    /** 键盘移动态（长按拿起）行位；-1 = 非移动态。 */
    private var movingPosition = -1

    /** 触摸拖动中的行位（仅视觉标记）。 */
    private var dragPosition = -1

    /** 短按 OK 的 DOWN 登记位：UP 未进移动态才执行动作，DOWN 时不执行（否则长按先误触发）。 */
    private var pendingConfirmDownTime = -1L

    private var toastHost: ViewGroup? = null

    init {
        setCanceledOnTouchOutside(false)
        val binding = DialogHomeTabsBinding.inflate(LayoutInflater.from(context), null, false)
        DialogWindowFit.overlay(
            this,
            binding.root,
            context.resources.getDimensionPixelSize(R.dimen.px800),
            heightPx = context.resources.getDimensionPixelSize(R.dimen.px700),
            tag = "home_tabs",
        )
        binding.topTitle.text = context.getString(R.string.home_tabs_dialog_title)
        hintView = binding.tvHint
        confirmButton = binding.buttonConfirm.also { button ->
            button.setOnClickListener { confirmAndDismiss() }
        }
        order = ReorderList(binding.recyclerView)
        binding.recyclerView.also { view ->
            view.layoutManager = LinearLayoutManager(context)
            view.adapter = adapter
            if (view.itemDecorationCount == 0) {
                view.addItemDecoration(
                    LinearSpacingItemDecoration(
                        context.resources.getDimensionPixelSize(R.dimen.px2),
                        includeBottom = true,
                    ),
                )
            }
            ItemTouchHelper(DragCallback()).attachToRecyclerView(view)
        }
        // 注册为 Toast 高层宿主：AppToast 挂 Activity decor，会被本弹窗的独立 Window 压住
        setOnShowListener {
            toastHost = window?.decorView as? ViewGroup
            AppToast.attachHost(toastHost)
            updateHint()
        }
        setOnDismissListener {
            order.cancelScroll()
            pendingConfirmDownTime = -1L
            AppToast.detachHost(toastHost)
            toastHost = null
        }
        updateHint()
    }

    override fun onBackPressed() {
        // 移动态中 BACK = 放下（不关弹窗）
        if (movingPosition >= 0) {
            exitMoving()
            return
        }
        super.onBackPressed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isConfirmKey = event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            event.keyCode == KeyEvent.KEYCODE_ENTER ||
            event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

        // 移动态：上下键换位，短按 OK / BACK 放下。UP 全部吞掉——长按松手那次若流入
        // 行 View 会触发行的 click（切换显示）。
        if (movingPosition >= 0) {
            if (event.action == KeyEvent.ACTION_UP) return true
            if (event.action != KeyEvent.ACTION_DOWN) return false
            return when {
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                    moveRow(movingPosition, movingPosition - 1)
                    true
                }
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                    moveRow(movingPosition, movingPosition + 1)
                    true
                }
                isConfirmKey && event.repeatCount == 0 -> {
                    exitMoving()
                    true
                }
                event.keyCode == KeyEvent.KEYCODE_BACK -> {
                    exitMoving()
                    true
                }
                else -> true
            }
        }

        // 短按动作必须落在 UP：DOWN 时就切换的话，长按会先误触发一次切换/确认。
        // DOWN 仅登记，长按（repeat>0 / FLAG_LONG_PRESS）转移动态时作废。
        if (event.action == KeyEvent.ACTION_UP) {
            if (isConfirmKey) {
                // 放下行时 DOWN 已消费。它的 UP 不能再交给系统或触发一次短按。
                if (pendingConfirmDownTime == -1L || event.downTime != pendingConfirmDownTime) return true
                pendingConfirmDownTime = -1L
                if (!event.isCanceled) onConfirmKey()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (isConfirmKey) {
            if (event.repeatCount > 0 || event.isLongPress) {
                if (event.repeatCount > 0 && pendingConfirmDownTime != event.downTime) return true
                pendingConfirmDownTime = -1L
                if (selectedPosition in entries.indices) {
                    enterMoving()
                }
                return true
            }
            pendingConfirmDownTime = event.downTime
            return true
        }
        return when {
            event.keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                moveSelection(-1)
                true
            }
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveSelection(+1)
                true
            }
            else -> super.dispatchKeyEvent(event)
        }
    }

    /** 上下键移动选中高亮；末行再向下选中「确认」按钮。 */
    private fun moveSelection(delta: Int) {
        if (entries.isEmpty()) return
        val next = (selectedPosition + delta).coerceIn(0, entries.size)
        if (next == selectedPosition) return
        val previous = selectedPosition
        selectedPosition = next
        refreshSelection(previous)
        order.scrollTo(next)
    }

    /** OK 短按：选中「确认」= 保存；选中行 = 切换显示/隐藏。 */
    private fun onConfirmKey() {
        if (selectedPosition == entries.size) {
            confirmAndDismiss()
            return
        }
        if (selectedPosition in entries.indices) {
            toggleAt(selectedPosition)
        }
    }

    /** 长按 OK：把当前选中行拿起来，上下键换位、单击 OK/BACK 放下。 */
    private fun enterMoving() {
        if (movingPosition >= 0 || selectedPosition !in entries.indices) return
        movingPosition = selectedPosition
        refreshSelection()
        updateHint()
    }

    private fun exitMoving() {
        if (movingPosition < 0) return
        selectedPosition = movingPosition
        movingPosition = -1
        refreshSelection()
        updateHint()
    }

    private fun moveRow(from: Int, to: Int) {
        if (from !in entries.indices || to !in entries.indices || from == to) return
        entries.add(to, entries.removeAt(from))
        movingPosition = to
        selectedPosition = to
        order.moved(from, to)
        order.scrollTo(to)
    }

    private fun toggleAt(position: Int) {
        if (position !in entries.indices) return
        if (movingPosition >= 0 || dragPosition >= 0) return
        val entry = entries[position]
        if (entry.visible && entries.count { it.visible } <= 1) {
            AppToast.show(context, context.getString(R.string.home_tabs_keep_one))
            return
        }
        val previous = selectedPosition
        selectedPosition = position
        entries[position] = entry.copy(visible = !entry.visible)
        if (previous != position) refreshSelection(previous)
        adapter.notifyItemChanged(position)
    }

    private fun confirmAndDismiss() {
        HomeTabPrefs.saveEntries(entries)
        dismiss()
        onConfirmed()
    }

    private fun refreshSelection(previous: Int = selectedPosition) {
        order.highlight(previous, selectedPosition)
        confirmButton?.isSelected = selectedPosition == entries.size && movingPosition < 0
    }

    private fun updateHint() {
        hintView?.setText(
            if (movingPosition >= 0 || dragPosition >= 0) R.string.home_tabs_drag_hint
            else R.string.home_tabs_dialog_hint
        )
    }

    private inner class TabsAdapter : RecyclerView.Adapter<TabsAdapter.TabViewHolder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabViewHolder =
            TabViewHolder(
                CellHomeTabEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            )

        override fun getItemCount(): Int = entries.size

        override fun onBindViewHolder(holder: TabViewHolder, position: Int) {
            holder.bind(position)
        }

        override fun onBindViewHolder(holder: TabViewHolder, position: Int, payloads: MutableList<Any>) {
            if (payloads.isEmpty() || payloads.any { it !is ReorderList.Update }) {
                holder.bind(position)
            } else {
                holder.bindHighlight(position, ReorderList.Update.NUMBER in payloads)
            }
        }

        inner class TabViewHolder(
            private val binding: CellHomeTabEntryBinding
        ) : RecyclerView.ViewHolder(binding.root) {

            init {
                // 触摸点击 = 选中该行并切换显示（键盘 OK 由 dispatchKeyEvent 接管）
                binding.root.setOnClickListener {
                    val position = bindingAdapterPosition
                    if (position == RecyclerView.NO_POSITION) return@setOnClickListener
                    order.cancelScroll()
                    toggleAt(position)
                }
            }

            fun bind(position: Int) {
                val context = binding.root.context
                val entry = entries[position]
                binding.tvName.text = context.getString(entry.titleRes)
                binding.tvState.text = if (entry.visible) "✓" else context.getString(R.string.home_tabs_state_hidden)
                bindHighlight(position, number = true)
            }

            fun bindHighlight(position: Int, number: Boolean) {
                val context = binding.root.context
                val entry = entries[position]
                val moving = position == movingPosition || position == dragPosition
                binding.root.isSelected = position == selectedPosition && !moving
                binding.root.isActivated = moving
                if (number) binding.tvIndex.text = context.getString(R.string.ui_list_ordinal, position + 1)
                binding.tvArrow.visibility = if (moving) View.VISIBLE else View.INVISIBLE

                val highlighted = binding.root.isSelected || moving
                if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    // 文字随整行的 selected / activated 变色；隐藏项只在未选中时弱化。
                    val alpha = if (entry.visible || highlighted) 1f else 0.66f
                    binding.tvName.alpha = alpha
                    binding.tvIndex.alpha = alpha
                    binding.tvState.alpha = alpha
                    return
                }
                val hiddenColor = ContextCompat.getColor(context, R.color.gray_600)
                val normalColor = resolveThemedTextColor(context, android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())
                val nameColor = if (entry.visible || highlighted) normalColor else hiddenColor
                binding.tvName.setTextColor(nameColor)
                binding.tvIndex.setTextColor(nameColor)

                if (entry.visible) {
                    binding.tvState.setTextColor(resolveThemedTextColor(context, androidx.appcompat.R.attr.colorAccent, 0xFFBB86FC.toInt()))
                } else {
                    binding.tvState.setTextColor(nameColor)
                }
            }
        }
    }

    /** 触摸长按拖动重排：拖动中实时换位（草稿），松手刷新视觉。 */
    private inner class DragCallback : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN,
        0,
    ) {
        override fun isLongPressDragEnabled(): Boolean = true

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
            // 仅支持拖动重排，不支持滑动删除
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from !in entries.indices || to !in entries.indices) return false
            entries.add(to, entries.removeAt(from))
            dragPosition = to
            order.moved(from, to)
            return true
        }

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                order.cancelScroll()
                dragPosition = viewHolder.bindingAdapterPosition
                viewHolder.itemView.isSelected = false
                viewHolder.itemView.isActivated = true
                updateHint()
            }
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            val previous = dragPosition
            dragPosition = -1
            refreshSelection(previous)
            updateHint()
        }
    }
}
