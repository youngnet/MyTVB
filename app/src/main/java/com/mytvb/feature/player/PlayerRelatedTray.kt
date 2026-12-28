package com.mytvb.feature.player

import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.base.VideoRecyclerViewTuning
import com.mytvb.core.ui.focus.LinearFocusStep
import com.mytvb.core.ui.focus.cancelRowFocus
import com.mytvb.core.ui.focus.focusListRow
import com.mytvb.databinding.PlayerRelatedTrayBinding
import com.mytvb.model.video.VideoModel
import com.mytvb.ui.adapter.VideoAdapter

/** 播放中按下键打开的单行推荐。与片尾重播页共用数据，但不共用列表和焦点。 */
internal class PlayerRelatedTray(
    private val binding: PlayerRelatedTrayBinding,
    private val dismiss: () -> Unit
) {
    private val root = binding.root
    private val cards = binding.recyclerViewRelated
    private val close = binding.buttonCloseRelated
    val isTv = binding.relatedCounter != null
    val isShowing get() = root.isVisible
    private var cursor = 0
    private var pendingRestore: Runnable? = null

    val adapter = VideoAdapter(
        itemWidthPx = relatedCardWidth(root.resources.displayMetrics.widthPixels, cards.paddingStart, isTv),
        fixedTvTitleLines = 2,
        darkSurface = true,
        onItemFocused = ::select,
        onItemDpad = ::onCardKey,
        onItemsChanged = ::onListChanged
    ).apply { setShowLoadMore(false) }

    private val focusGuard = ViewTreeObserver.OnGlobalFocusChangeListener { _, next ->
        if (next === close) cards.cancelRowFocus()
        if (root.hasFocus()) {
            cancelRestore()
        } else if (next != null && isShowing && pendingRestore == null) {
            val restore = object : Runnable {
                override fun run() {
                    if (pendingRestore !== this) return
                    pendingRestore = null
                    if (isShowing && root.isShown && root.hasWindowFocus() && !root.hasFocus()) focusCard()
                }
            }
            pendingRestore = restore
            if (!root.post(restore)) pendingRestore = null
        }
    }

    private fun cancelRestore() {
        pendingRestore?.let { root.removeCallbacks(it) }
        pendingRestore = null
    }

    init {
        root.setOnClickListener { dismiss() }
        close.setOnClickListener { dismiss() }
        close.setOnKeyListener { _, key, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (key) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    focusCard()
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }
    }

    fun setVideos(videos: List<VideoModel>) = adapter.setData(videos, ::onListChanged)

    fun show() {
        if (cards.adapter == null) {
            cards.layoutManager = LinearLayoutManager(root.context, RecyclerView.HORIZONTAL, false)
            cards.adapter = adapter
            VideoRecyclerViewTuning.apply(cards, adapter)
        }
        root.isVisible = true
        root.viewTreeObserver.addOnGlobalFocusChangeListener(focusGuard)
        select(0)
        focusCard()
        binding.relatedContent.apply {
            animate().cancel()
            alpha = 0f
            translationY = resources.getDimension(R.dimen.px48)
            animate().alpha(1f).translationY(0f).setDuration(180L)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    fun hide() {
        cancelRestore()
        cards.cancelRowFocus()
        if (root.viewTreeObserver.isAlive) {
            root.viewTreeObserver.removeOnGlobalFocusChangeListener(focusGuard)
        }
        if (!isShowing) return
        binding.relatedContent.animate().cancel()
        cards.stopScroll()
        root.isVisible = false
    }

    fun release() {
        hide()
        cards.adapter = null
    }

    private fun onListChanged() {
        if (!isShowing) return
        val count = adapter.contentCount()
        if (count == 0) {
            dismiss()
            return
        }
        select(cursor.coerceAtMost(count - 1))
        if (!close.hasFocus()) focusCard()
    }

    private fun select(position: Int) {
        val count = adapter.contentCount()
        if (position !in 0 until count) return
        cursor = position
        binding.relatedCounter?.text = root.resources.getString(R.string.character_counter_pattern, cursor + 1, count)
    }

    private fun focusCard() {
        if (adapter.contentCount() == 0) close.requestFocus() else cards.focusListRow(cursor)
    }

    private fun onCardKey(card: View, key: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        return when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> close.requestFocus()
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val target = LinearFocusStep.resolveTargetPosition(
                    cards.getChildAdapterPosition(card), adapter.contentCount(),
                    if (key == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                )
                if (target != RecyclerView.NO_POSITION) {
                    // 连按时先停掉上一次平滑滚动。未绑定的下一张只滚到可见边界，
                    // 避免把它强制贴到行首再被上一段滚动推到屏幕外。
                    cards.stopScroll()
                    cards.focusListRow(target)
                }
                true
            }
            else -> false
        }
    }
}

/** 横屏安全区展示 4.25 张卡，露出下一张封面提示可继续右移，竖屏保留原列宽。 */
internal fun relatedCardWidth(screenWidth: Int, inset: Int, tv: Boolean): Int =
    (if (tv) (screenWidth - 2 * inset) * 4 / 17 else screenWidth / 5).coerceAtLeast(1)
