package com.mytvb.core.ui.focus

import android.view.View
import android.view.ViewTreeObserver
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R

/** 跨列、首尾循环和打开菜单时，目标行可能还没绑定。等滚动布局完成再交出焦点。 */
internal fun RecyclerView.focusListRow(position: Int) {
    val source = adapter
    if (source == null || position !in 0 until source.itemCount) {
        cancelRowFocus()
        return
    }
    if (isShown && !isLayoutRequested) {
        val target = findViewHolderForAdapterPosition(position)?.itemView
        if (target != null) {
            // 现在就能交出焦点时，也要撤销前一次尚未布局的目标。
            cancelRowFocus()
            if (target.hasFocus() || target.requestFocus()) return
        }
    }
    val pending = getTag(R.id.tag_pending_row_focus) as? PendingRowFocus
    if (pending != null && pending.source === source) {
        if (pending.position == position) return
        pending.position = position
    } else {
        pending?.cancel()
        PendingRowFocus(this, source, position).register()
    }
    scrollToPosition(position)
}

internal fun RecyclerView.cancelRowFocus() {
    (getTag(R.id.tag_pending_row_focus) as? PendingRowFocus)?.cancel()
}

/** 每个列表只保留一个绘制前回调。布局前连按时更新目标，不逐个聚焦途经的行。 */
private class PendingRowFocus(
    private val list: RecyclerView,
    val source: RecyclerView.Adapter<*>,
    var position: Int
) : ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
    private var observer = list.viewTreeObserver

    fun register() {
        list.setTag(R.id.tag_pending_row_focus, this)
        list.addOnAttachStateChangeListener(this)
        observer.addOnPreDrawListener(this)
    }

    fun cancel() {
        if (list.getTag(R.id.tag_pending_row_focus) !== this) return
        list.setTag(R.id.tag_pending_row_focus, null)
        list.removeOnAttachStateChangeListener(this)
        (if (observer.isAlive) observer else list.viewTreeObserver).removeOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        if (list.getTag(R.id.tag_pending_row_focus) !== this) return true
        cancel()
        if (list.isShown && list.adapter === source && position in 0 until source.itemCount) {
            val view = list.findViewHolderForAdapterPosition(position)?.itemView
            if (view != null && !view.hasFocus()) view.requestFocus()
        }
        return true
    }

    override fun onViewAttachedToWindow(v: View) {
        observer = v.viewTreeObserver
    }

    override fun onViewDetachedFromWindow(v: View) = cancel()
}
