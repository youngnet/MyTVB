package com.mytvb.core.ui.base

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/** 排序弹窗的高亮由方向键直接控制。换行只更新旧行和新行，换位还要修正受影响的序号。 */
internal class ReorderList(private val list: RecyclerView) : View.OnAttachStateChangeListener {
    enum class Update { HIGHLIGHT, NUMBER }

    private var pendingScroll: Runnable? = null
    private var target = 0

    init {
        list.addOnAttachStateChangeListener(this)
    }

    fun highlight(previous: Int, current: Int) {
        val adapter = list.adapter ?: return
        val rows = 0 until adapter.itemCount
        when {
            previous in rows && current in rows && abs(current - previous) <= 1 ->
                adapter.notifyItemRangeChanged(minOf(previous, current), abs(current - previous) + 1, Update.HIGHLIGHT)
            else -> {
                if (previous in rows) adapter.notifyItemChanged(previous, Update.HIGHLIGHT)
                if (current in rows) adapter.notifyItemChanged(current, Update.HIGHLIGHT)
            }
        }
    }

    fun moved(from: Int, to: Int) {
        val adapter = list.adapter ?: return
        if (from == to) return
        adapter.notifyItemMoved(from, to)
        adapter.notifyItemRangeChanged(minOf(from, to), abs(to - from) + 1, Update.NUMBER)
    }

    /** 同一轮布局前的方向键连发只需把最后选中的行滚到可见区域。 */
    fun scrollTo(position: Int) {
        target = position
        if (pendingScroll != null) return
        val task = object : Runnable {
            override fun run() {
                if (pendingScroll !== this) return
                pendingScroll = null
                val count = list.adapter?.itemCount ?: return
                if (count > 0 && list.isShown) list.scrollToPosition(target.coerceIn(0, count - 1))
            }
        }
        pendingScroll = task
        if (!list.post(task)) pendingScroll = null
    }

    fun cancelScroll() {
        pendingScroll?.let { list.removeCallbacks(it) }
        pendingScroll = null
    }

    override fun onViewAttachedToWindow(v: View) = Unit
    override fun onViewDetachedFromWindow(v: View) = cancelScroll()
}
