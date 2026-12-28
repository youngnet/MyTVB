package com.mytvb.core.ui.focus

import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.view.View
import android.view.FocusFinder
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.ui.focus.tv.TvFocusableAdapter
import com.mytvb.ui.activity.MainActivity

object VideoCardFocusHelper {
    private const val TAG = "VideoCardFocus"
    private val TAG_DETACH_LISTENER = R.id.tag_focus_detach_listener

    fun bindSidebarExit(
        view: View,
        onTopEdgeUp: (() -> Boolean)? = null,
        onLeftEdge: (() -> Boolean)? = null,
        onRightEdge: (() -> Boolean)? = null,
        onBottomEdgeDown: (() -> Boolean)? = null,
        handleListDpadDown: Boolean = true,
        chainedListener: View.OnKeyListener? = null
    ) {
        installDetachProtection(view)
        view.setOnKeyListener { target, keyCode, event ->
            if (shouldOfferHorizontalKeyToChainedListener(target, keyCode, event)) {
                if (chainedListener?.onKey(target, keyCode, event) == true) {
                    (target.findParentRecyclerView()?.getTag(TAG_DETACH_LISTENER) as? CardNavigation)?.cancel()
                    return@setOnKeyListener true
                }
            }
            val handledBySidebar = handleSidebarNavigation(
                target, keyCode, event,
                onTopEdgeUp, onLeftEdge, onRightEdge, onBottomEdgeDown, handleListDpadDown
            )
            if (handledBySidebar) {
                true
            } else {
                chainedListener?.onKey(target, keyCode, event) ?: false
            }
        }
    }

    private fun shouldOfferHorizontalKeyToChainedListener(
        target: View,
        keyCode: Int,
        event: KeyEvent
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT) {
            return false
        }
        val layoutManager = target.findParentRecyclerView()?.layoutManager as? LinearLayoutManager
            ?: return false
        return layoutManager.orientation == RecyclerView.HORIZONTAL
    }

    private val attachToList = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            v.removeOnAttachStateChangeListener(this)
            v.findParentRecyclerView()?.cardNavigation()
        }
        override fun onViewDetachedFromWindow(v: View) = Unit
    }

    private fun installDetachProtection(view: View) {
        val list = view.findParentRecyclerView()
        if (list != null) {
            list.cardNavigation()
        } else {
            // 创建卡片时它可能还没加入列表，重复绑定只需等待一次。
            view.removeOnAttachStateChangeListener(attachToList)
            view.addOnAttachStateChangeListener(attachToList)
        }
    }

    private fun RecyclerView.cardNavigation(): CardNavigation {
        (getTag(TAG_DETACH_LISTENER) as? CardNavigation)?.let { return it }
        return CardNavigation(this).also {
            setTag(TAG_DETACH_LISTENER, it)
            addOnChildAttachStateChangeListener(it)
            addOnAttachStateChangeListener(it)
        }
    }

    /** 监听器与列表同寿命。离开窗口只撤销待处理操作，返回时不依赖卡片重新绑定。 */
    private class CardNavigation(private val list: RecyclerView) :
        RecyclerView.OnChildAttachStateChangeListener, View.OnAttachStateChangeListener {
        private var pending: Move? = null

        fun cancel(keepKey: Int? = null) {
            val move = pending ?: return
            if (move.key == keepKey) return
            pending = null
            list.removeCallbacks(move)
        }

        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = cancel()
        override fun onChildViewAttachedToWindow(v: View) = Unit

        override fun onChildViewDetachedFromWindow(detached: View) {
            if (pending != null || !list.isAttachedToWindow || !list.isShown || !list.hasWindowFocus()) return
            val focused = detached.rootView.findFocus() ?: return
            if (!focused.isDescendantOf(detached)) return
            val lm = list.layoutManager as? LinearLayoutManager ?: return
            if (lm.orientation == RecyclerView.HORIZONTAL) return
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            if (first == RecyclerView.NO_POSITION) return
            if (list.isComputingLayout) {
                enqueue(Move(detached, lm, KeyEvent.KEYCODE_UNKNOWN, RecyclerView.NO_POSITION) {
                    transferFocusAfterDetach(list, detached, lm, first, last)
                })
            } else {
                transferFocusAfterDetach(list, detached, lm, first, last)
            }
        }

        fun focus(source: View, lm: LinearLayoutManager, key: Int, position: Int): Boolean {
            val target = visibleTarget(position)
            if (target != null) {
                cancel()
                if (target.requestFocus()) return true
                if (key == KeyEvent.KEYCODE_DPAD_DOWN) return false
            }
            val waiting = pending
            if (waiting != null && waiting.source === source && waiting.key == key &&
                waiting.position == position && waiting.isCurrent()
            ) return true
            cancel()
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (!list.isComputingLayout) lm.scrollToPosition(position)
            } else {
                lm.scrollToPositionWithOffset(position, 0)
            }
            enqueue(Move(source, lm, key, position) { visibleTarget(position)?.requestFocus() })
            return true
        }

        private fun visibleTarget(position: Int): View? {
            val view = list.findViewHolderForAdapterPosition(position)?.itemView ?: return null
            return view.takeIf { it.isAttachedToWindow && it.isShown && it.isFocusable }
        }

        private fun enqueue(move: Move) {
            pending = move
            if (!list.post(move)) pending = null
        }

        private inner class Move(
            val source: View,
            private val layout: LinearLayoutManager,
            val key: Int,
            val position: Int,
            private val action: () -> Unit
        ) : Runnable {
            private val data = list.adapter
            private val stableKey = if (position >= 0) (data as? TvFocusableAdapter)?.stableKeyAt(position) else null

            fun isCurrent(): Boolean {
                if (list.adapter !== data || list.layoutManager !== layout) return false
                if (position == RecyclerView.NO_POSITION) return true
                if (data == null || position !in 0 until data.itemCount) return false
                return data !is TvFocusableAdapter || (data.isFocusablePosition(position) &&
                    (stableKey == null || stableKey == data.stableKeyAt(position)))
            }

            override fun run() {
                if (pending !== this) return
                pending = null
                if (!list.isAttachedToWindow || !list.isShown || !list.hasWindowFocus() || !isCurrent()) return
                val current = list.rootView.findFocus()
                // 布局可能暂时让焦点消失。用户已经走到其他卡片、页签或侧栏时不再拉回。
                if (current == null || current === list || current.isDescendantOf(source)) {
                    action()
                }
            }
        }
    }

    private fun transferFocusAfterDetach(
        rv: RecyclerView,
        detached: View,
        lm: LinearLayoutManager,
        first: Int,
        last: Int
    ) {
        val detachedPos = rv.getChildAdapterPosition(detached)
        if (lm is GridLayoutManager && detachedPos != RecyclerView.NO_POSITION) {
            val spanCount = lm.spanCount
            val column = lm.spanSizeLookup.getSpanIndex(detachedPos, spanCount)
            for (pos in last downTo first) {
                val holder = rv.findViewHolderForAdapterPosition(pos)
                if (holder != null && holder.itemView !== detached) {
                    val posColumn = lm.spanSizeLookup.getSpanIndex(pos, spanCount)
                    if (posColumn == column && holder.itemView.requestFocus()) {
                        return
                    }
                }
            }
        }
        var pos = last
        while (pos >= first) {
            val holder = rv.findViewHolderForAdapterPosition(pos)
            if (holder != null && holder.itemView !== detached && holder.itemView.requestFocus()) {
                return
            }
            pos--
        }
    }

    private fun handleSidebarNavigation(
        target: View,
        keyCode: Int,
        event: KeyEvent,
        onTopEdgeUp: (() -> Boolean)?,
        onLeftEdge: (() -> Boolean)?,
        onRightEdge: (() -> Boolean)?,
        onBottomEdgeDown: (() -> Boolean)?,
        handleListDpadDown: Boolean
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) {
            return false
        }
        if (!target.isAttachedToWindow || !target.isShown) {
            AppLog.d(TAG) { "ignore key=$keyCode on detached/hidden target=${target.javaClass.simpleName}" }
            return false
        }
        val currentFocus = target.rootView.findFocus()
        if (currentFocus == null || (currentFocus !== target && !currentFocus.isDescendantOf(target))) {
            AppLog.d(TAG) { "ignore key=$keyCode because current focus is not target: focus=${currentFocus?.javaClass?.simpleName}" }
            return false
        }
        val rv = target.findParentRecyclerView()
        (rv?.getTag(TAG_DETACH_LISTENER) as? CardNavigation)?.cancel(keepKey = keyCode)
        val pos = rv?.getChildAdapterPosition(target) ?: RecyclerView.NO_POSITION
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                val atLeftEdge = isAtLeftEdge(target)
                AppLog.d(TAG) { "DPAD_LEFT pos=$pos atLeft=$atLeftEdge" }
                if (handleHorizontalLinearNavigation(target, -1)) {
                    return true
                }
                if (!atLeftEdge) {
                    return false
                }
                // 页面未显式接线时的统一兜底：环绕回主边栏当前激活主 tab 对应按钮
                val result = onLeftEdge?.invoke()
                    ?: (target.context.findMainActivity()?.focusSidebarCurrentTab() == true)
                AppLog.d(TAG) { "DPAD_LEFT pos=$pos edge→sidebar=$result" }
                return result
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val atRightEdge = isAtRightEdge(target)
                AppLog.d(TAG) { "DPAD_RIGHT pos=$pos atRight=$atRightEdge" }
                if (handleHorizontalLinearNavigation(target, 1)) {
                    return true
                }
                if (!atRightEdge) {
                    return false
                }
                // 页面未显式接线时吞键停原地（对齐 blbl "No outflow on the right edge"）；
                // 不环绕去侧栏——右边缘向右按键焦点跳到左侧属反直觉（用户实测反馈）
                val result = onRightEdge?.invoke() ?: true
                AppLog.d(TAG) { "DPAD_RIGHT pos=$pos edge→handled=$result" }
                return result
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                RecyclerViewLoadMoreFocusController.fromView(target)
                    ?.notifyItemVerticalNavigation(target, View.FOCUS_UP)
                val atTopEdge = isAtTopEdge(target)
                AppLog.d(TAG) { "DPAD_UP pos=$pos atTop=$atTopEdge" }
                if (atTopEdge && onTopEdgeUp != null) {
                    val result = onTopEdgeUp()
                    AppLog.d(TAG) { "DPAD_UP pos=$pos topEdge→handled=$result" }
                    return result
                }
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                val atBottomEdge = isAtBottomEdge(target)
                AppLog.d(TAG) { "DPAD_DOWN pos=$pos atBottom=$atBottomEdge handleList=$handleListDpadDown" }
                if (atBottomEdge && onBottomEdgeDown != null) {
                    val result = onBottomEdgeDown()
                    AppLog.d(TAG) { "DPAD_DOWN pos=$pos bottomEdge→handled=$result" }
                    return result
                }
                if (!handleListDpadDown) {
                    AppLog.d(TAG) { "DPAD_DOWN pos=$pos not handled by card, passing through" }
                    return false
                }
                val loadMoreController = RecyclerViewLoadMoreFocusController.fromView(target)
                if (loadMoreController != null) {
                    val result = loadMoreController.handleItemDpadDown(target)
                    AppLog.d(TAG) { "DPAD_DOWN pos=$pos loadMoreCtrl=$result" }
                    return result
                }
                if (rv != null) {
                    // 网格：优先用“下一行同列”算法，避免退化为 FocusFinder 空间查找导致跳行不稳定。
                    // 标准网格下等价于 pos + spanCount；若未命中（非标准网格/到底部）再回退 FocusFinder。
                    val lm = rv.layoutManager
                    if (lm is GridLayoutManager && pos != RecyclerView.NO_POSITION) {
                        val targetPos = resolveGridDownPosition(
                            lm = lm,
                            position = pos,
                            itemCount = rv.adapter?.itemCount ?: 0
                        )
                        AppLog.d(TAG) { "DPAD_DOWN pos=$pos grid down target=$targetPos" }
                        if (targetPos != RecyclerView.NO_POSITION) {
                            if (rv.cardNavigation().focus(target, lm, keyCode, targetPos)) {
                                return true
                            }
                        }
                    }
                    val nextFocus = FocusFinder.getInstance().findNextFocus(rv, target, View.FOCUS_DOWN)
                    AppLog.d(TAG) {
                        "DPAD_DOWN pos=$pos FocusFinder next=${
                            nextFocus?.let {
                                val nPos = rv.getChildAdapterPosition(it)
                                "${it.javaClass.simpleName}(pos=$nPos)"
                            } ?: "null"
                        }"
                    }
                    if (nextFocus != null && nextFocus.isDescendantOf(rv)) {
                        nextFocus.requestFocus()
                        return true
                    }
                }
                AppLog.d(TAG) { "DPAD_DOWN pos=$pos no next focus found, returning false" }
            }
        }
        return false
    }

    private fun handleHorizontalLinearNavigation(view: View, direction: Int): Boolean {
        val recyclerView = view.findParentRecyclerView() ?: return false
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return false
        if (layoutManager.orientation != RecyclerView.HORIZONTAL) {
            return false
        }
        val adapter = recyclerView.adapter ?: return false
        val position = recyclerView.getChildAdapterPosition(view)
        val targetPosition = LinearFocusStep.resolveTargetPosition(
            position = position,
            itemCount = (adapter as? TvFocusableAdapter)?.focusableItemCount() ?: adapter.itemCount,
            direction = direction
        )
        if (targetPosition == RecyclerView.NO_POSITION) {
            return false
        }
        val key = if (direction < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        return recyclerView.cardNavigation().focus(view, layoutManager, key, targetPosition)
    }

    private fun isAtLeftEdge(view: View): Boolean {
        val recyclerView = view.findParentRecyclerView() ?: return false
        val layoutManager = recyclerView.layoutManager ?: return false
        val position = recyclerView.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) {
            return false
        }
        return when (layoutManager) {
            is GridLayoutManager -> {
                if (layoutManager.orientation == RecyclerView.HORIZONTAL) {
                    position == 0
                } else {
                    layoutManager.spanSizeLookup.getSpanIndex(position, layoutManager.spanCount) == 0
                }
            }
            is LinearLayoutManager -> layoutManager.orientation == RecyclerView.VERTICAL
            else -> false
        }
    }

    internal fun isAtTopEdge(view: View): Boolean {
        val recyclerView = view.findParentRecyclerView() ?: return false
        val layoutManager = recyclerView.layoutManager ?: return false
        val position = recyclerView.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) {
            return false
        }
        return when (layoutManager) {
            is GridLayoutManager -> {
                layoutManager.spanSizeLookup.getSpanGroupIndex(position, layoutManager.spanCount) == 0
            }

            is LinearLayoutManager -> {
                layoutManager.orientation == RecyclerView.VERTICAL && position == 0
            }

            else -> false
        }
    }

    private fun isAtRightEdge(view: View): Boolean {
        val recyclerView = view.findParentRecyclerView() ?: return false
        val layoutManager = recyclerView.layoutManager ?: return false
        val adapter = recyclerView.adapter ?: return false
        val position = recyclerView.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) {
            return false
        }
        return when (layoutManager) {
            is GridLayoutManager -> {
                if (layoutManager.orientation == RecyclerView.HORIZONTAL) {
                    position == adapter.itemCount - 1
                } else {
                    val spanCount = layoutManager.spanCount
                    val spanIndex = layoutManager.spanSizeLookup.getSpanIndex(position, spanCount)
                    val spanSize = layoutManager.spanSizeLookup.getSpanSize(position)
                    if (spanIndex + spanSize == spanCount) {
                        true
                    } else {
                        val currentGroup = layoutManager.spanSizeLookup
                            .getSpanGroupIndex(position, spanCount)
                        val nextPosition = position + 1
                        nextPosition >= adapter.itemCount || layoutManager.spanSizeLookup
                            .getSpanGroupIndex(nextPosition, spanCount) != currentGroup
                    }
                }
            }
            is LinearLayoutManager -> layoutManager.orientation == RecyclerView.VERTICAL
            else -> false
        }
    }

    private fun isAtBottomEdge(view: View): Boolean {
        val recyclerView = view.findParentRecyclerView() ?: return false
        val layoutManager = recyclerView.layoutManager ?: return false
        val adapter = recyclerView.adapter ?: return false
        val position = recyclerView.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION || adapter.itemCount <= 0) {
            return false
        }
        val lastPosition = adapter.itemCount - 1
        return when (layoutManager) {
            is GridLayoutManager -> {
                val currentGroup = layoutManager.spanSizeLookup.getSpanGroupIndex(position, layoutManager.spanCount)
                val lastGroup = layoutManager.spanSizeLookup.getSpanGroupIndex(lastPosition, layoutManager.spanCount)
                currentGroup == lastGroup
            }

            is LinearLayoutManager -> {
                layoutManager.orientation == RecyclerView.VERTICAL && position == lastPosition
            }

            else -> false
        }
    }

    private fun resolveGridDownPosition(
        lm: GridLayoutManager,
        position: Int,
        itemCount: Int
    ): Int {
        if (position == RecyclerView.NO_POSITION || itemCount <= 0) {
            return RecyclerView.NO_POSITION
        }
        val spanCount = lm.spanCount
        val currentGroup = lm.spanSizeLookup.getSpanGroupIndex(position, spanCount)
        val currentColumn = lm.spanSizeLookup.getSpanIndex(position, spanCount)
        var i = position + 1
        while (i < itemCount) {
            val group = lm.spanSizeLookup.getSpanGroupIndex(i, spanCount)
            if (group > currentGroup) {
                // 若跨过超过一行，说明网格存在跨列 item 导致无法精确计算，交由 FocusFinder 兜底
                if (group != currentGroup + 1) {
                    return RecyclerView.NO_POSITION
                }
                if (lm.spanSizeLookup.getSpanIndex(i, spanCount) == currentColumn) {
                    return i
                }
            }
            i++
        }
        return RecyclerView.NO_POSITION
    }

    private fun View.findParentRecyclerView(): RecyclerView? {
        var current = parent
        while (current != null) {
            if (current is RecyclerView) {
                return current
            }
            current = current.parent
        }
        return null
    }

    private fun Context.findMainActivity(): MainActivity? {
        var current = this
        while (current is ContextWrapper) {
            if (current is MainActivity) {
                return current
            }
            current = current.baseContext
        }
        return null
    }
}

internal object LinearFocusStep {
    fun resolveTargetPosition(position: Int, itemCount: Int, direction: Int): Int {
        if (position == RecyclerView.NO_POSITION || itemCount <= 0) {
            return RecyclerView.NO_POSITION
        }
        if (direction != -1 && direction != 1) {
            return RecyclerView.NO_POSITION
        }
        val targetPosition = position + direction
        return if (targetPosition in 0 until itemCount) {
            targetPosition
        } else {
            RecyclerView.NO_POSITION
        }
    }
}
