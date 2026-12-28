package com.mytvb.feature.player

import android.graphics.Color
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.common.format.NumberUtils
import com.mytvb.core.common.time.TimeUtils
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.databinding.PlayerEpisodeCardBinding
import com.mytvb.databinding.PlayerEpisodeTrayBinding
import com.mytvb.feature.player.SeasonArchiveGrouping.ArchiveGroup
import com.mytvb.feature.player.SeasonArchiveGrouping.ArchivePage
import com.mytvb.feature.player.progress.PlaybackProgressStore

/** 章节和选集共用的底部渐变、标题栏与横向卡片容器。 */
internal fun attachPlayerTray(
    activity: AppCompatActivity,
    dialog: SeasonEpisodeDialog,
    tag: String
): PlayerEpisodeTrayBinding {
    val res = activity.resources
    UiScale.ensureApplied(res)
    val binding = PlayerEpisodeTrayBinding.inflate(activity.layoutInflater)
    val overlay = DialogWindowFit.overlay(
        dialog, binding.root, res.displayMetrics.widthPixels,
        gravity = Gravity.BOTTOM, tag = tag
    )
    // 渐变一直延伸到屏幕边缘，上半屏不加整窗暗幕。
    overlay.setBackgroundColor(Color.TRANSPARENT)
    binding.root.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
    binding.cards.itemAnimator = null
    return binding
}

internal fun PlayerEpisodeCardBinding.showProgress(watchedMs: Long, durationMs: Long) {
    progress.isVisible = watchedMs > 0L && durationMs > 0L
    progress.pivotX = 0f
    progress.scaleX = if (progress.isVisible) {
        (watchedMs / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
}

/**
 * 横屏点播专用。合集和分 P 都是同一个可回收的横向列表，切层只换显示数据，
 * 播放回调始终使用原目录的全局下标。少儿可独立提供本次播放的进度。
 */
@UnstableApi
internal class PlayerEpisodeTray(
    private val activity: AppCompatActivity,
    private val title: String,
    private val groups: List<ArchiveGroup>,
    private val selected: Int,
    private val play: (Int) -> Unit,
    private val positionMs: (ArchivePage) -> Long = { page ->
        PlaybackProgressStore.getPosition(page.episode.bvid, page.episode.cid)
    }
) {
    private val selectedGroup = SeasonArchiveGrouping.groupIndexOf(groups, selected)
    private val rowLayout = LinearLayoutManager(activity, RecyclerView.HORIZONTAL, false)
    private val dialog = SeasonEpisodeDialog(activity, ::onBack)
    private lateinit var binding: PlayerEpisodeTrayBinding
    private var expanded: Int? = null
    private var pages = emptyList<ArchivePage>()
    private var cursor = 0
    private var activeRange = -1
    private var pendingFocus: Int? = null

    fun show(onDismiss: () -> Unit): SeasonEpisodeDialog {
        binding = attachPlayerTray(activity, dialog, "episodeTray")
        binding.cards.apply {
            layoutManager = rowLayout
            adapter = Cards()
        }
        binding.back.setOnClickListener { collapse() }
        binding.back.setOnKeyListener { _, key, event ->
            if (event.action == KeyEvent.ACTION_DOWN && key == KeyEvent.KEYCODE_DPAD_DOWN) {
                focusCard(cursor)
                true
            } else false
        }
        val initial = selectedGroup.coerceAtLeast(0)
        if (SeasonArchiveGrouping.isMultiPage(groups[initial])) expand(initial)
        else showRow(null, initial)
        dialog.setOnDismissListener { onDismiss() }
        dialog.show()
        return dialog
    }

    private fun onBack(): Boolean {
        when {
            binding.back.isVisible -> collapse()
            binding.cards.hasFocus() && binding.rangeScroll.isVisible -> focusRange()
            else -> return true
        }
        return false
    }

    private fun expand(group: Int) {
        val parts = groups[group].pages
        val current = parts.indexOfFirst { it.globalIndex == selected }
        showRow(group, current.coerceAtLeast(0))
    }

    private fun collapse() = showRow(null, expanded ?: selectedGroup.coerceAtLeast(0))

    private fun showRow(group: Int?, position: Int) {
        expanded = group
        pages = if (group != null) groups[group].pages else groups.map { it.pages.first() }
        binding.back.isVisible = group != null && groups.size > 1
        cursor = position
        buildRanges()
        binding.cards.adapter?.notifyDataSetChanged()
        focusCard(position)
    }

    private fun focusCard(position: Int) {
        pendingFocus = position
        updateHeader(position)
        rowLayout.scrollToPositionWithOffset(position, 0)
        binding.cards.doOnPreDraw {
            if (dialog.isShowing && position == pendingFocus) {
                pendingFocus = null
                binding.cards.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun updateHeader(position: Int) {
        cursor = position
        selectRange(position / SEASON_GROUP_SIZE)
        val episode = pages[position].episode
        val heading = expanded?.let { groups[it].card.archiveTitle }
            ?: title.removePrefix(activity.getString(R.string.choose_episode))
        binding.title.text = buildList {
            if (heading.isNotBlank()) add(heading)
            if (episode.playCount > 0L) {
                add(activity.getString(R.string.player_view_count_play_format,
                    NumberUtils.formatCount(activity, episode.playCount)))
            }
            if (episode.danmakuCount > 0L) {
                add(activity.getString(R.string.adapter_stat_danmaku_format,
                    NumberUtils.formatCount(activity, episode.danmakuCount)))
            }
            if (episode.pubDate > 0L) add(TimeUtils.formatPubDate(episode.pubDate))
        }.joinToString(" · ")
    }

    /** 页签只定位，不截断列表，左右键可以连续跨过 50/51 等分界。 */
    private fun buildRanges() {
        binding.ranges.removeAllViews()
        activeRange = -1
        binding.rangeScroll.isVisible = pages.size > SEASON_GROUP_SIZE
        if (!binding.rangeScroll.isVisible) return
        val res = activity.resources
        val rangeSwitch = FocusAutoSwitch.Pending()
        for (start in pages.indices step SEASON_GROUP_SIZE) {
            val index = start / SEASON_GROUP_SIZE
            val tab = ScaledTextView(activity).apply {
                text = activity.getString(R.string.player_episode_group, start + 1, minOf(start + SEASON_GROUP_SIZE, pages.size))
                setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.px25))
                setTextColor(activity.getColorStateList(R.color.spotlight_control_tint))
                setBackgroundResource(R.drawable.player_episode_range)
                val x = res.getDimensionPixelSize(R.dimen.px24)
                val y = res.getDimensionPixelSize(R.dimen.px12)
                setPadding(x, y, x, y)
                isFocusable = true
                setOnClickListener {
                    rangeSwitch.cancel()
                    focusCard(if (activeRange == index) cursor else start)
                }
                setOnKeyListener { _, key, event ->
                    if (event.action == KeyEvent.ACTION_DOWN && key == KeyEvent.KEYCODE_DPAD_DOWN) {
                        performClick()
                        true
                    } else false
                }
                setOnFocusChangeListener { v, focused ->
                    if (!focused) {
                        rangeSwitch.cancel(v)
                    } else if (index != activeRange && FocusAutoSwitch.enabled()) {
                        rangeSwitch.schedule(v) {
                            if (activeRange != index) {
                                updateHeader(start)
                                rowLayout.scrollToPositionWithOffset(start, 0)
                            }
                        }
                    }
                }
            }
            binding.ranges.addView(tab, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
    }

    private fun selectRange(index: Int) {
        if (!binding.rangeScroll.isVisible || activeRange == index) return
        binding.ranges.getChildAt(activeRange)?.isSelected = false
        activeRange = index
        val tab = binding.ranges.getChildAt(index)
        tab.isSelected = true
        tab.doOnPreDraw {
            if (index == activeRange) {
                binding.rangeScroll.scrollTo(tab.left - (binding.rangeScroll.width - tab.width) / 2, 0)
            }
        }
    }

    private fun focusRange() {
        binding.ranges.getChildAt(activeRange)?.requestFocus()
    }

    private inner class Cards : RecyclerView.Adapter<Card>() {
        override fun getItemCount() = pages.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            Card(PlayerEpisodeCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(holder: Card, position: Int) = holder.bind(position)
    }

    private inner class Card(val card: PlayerEpisodeCardBinding) : RecyclerView.ViewHolder(card.root) {
        init {
            // 老电视可能忽略布局中的 clipToOutline，连同底部进度条一起裁剪。
            (card.cover.parent as ViewGroup).clipToOutline = true
            itemView.setOnFocusChangeListener { _, focused ->
                card.title.isSelected = focused
                val position = bindingAdapterPosition
                if (focused && pendingFocus == null && position in pages.indices) updateHeader(position)
            }
            itemView.setOnClickListener {
                val position = bindingAdapterPosition
                val page = pages.getOrNull(position) ?: return@setOnClickListener
                if (expanded == null && SeasonArchiveGrouping.isMultiPage(groups[position])) {
                    expand(position)
                } else {
                    dialog.dismiss()
                    play(page.globalIndex)
                }
            }
            itemView.setOnKeyListener { _, key, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (key) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (binding.rangeScroll.isVisible) focusRange()
                        else if (binding.back.isVisible) binding.back.requestFocus()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        dialog.dismiss()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> bindingAdapterPosition == 0
                    KeyEvent.KEYCODE_DPAD_RIGHT -> bindingAdapterPosition == pages.lastIndex
                    else -> false
                }
            }
        }

        fun bind(position: Int) {
            val page = pages[position]
            val episode = page.episode
            val group = if (expanded == null) groups[position] else null
            val multi = group != null && SeasonArchiveGrouping.isMultiPage(group)
            val part = "P${episode.pageNo.takeIf { it > 0 } ?: position + 1}"
            val title = episode.pageTitle.ifBlank { episode.title }
            card.title.text = when {
                group == null -> if (part.equals(title, true)) title else "$part · $title"
                episode.source == VideoPlayerViewModel.EpisodeCatalogSource.PGC_EPISODES &&
                    episode.panelTitle != episode.title -> episode.panelTitle
                else -> "${position + 1} · ${episode.archiveTitle.ifBlank { episode.title }}"
            }
            card.title.isSelected = itemView.hasFocus()
            ImageLoader.loadVideoCover(card.cover, episode.cover)
            card.playing.isVisible = if (group == null) page.globalIndex == selected else position == selectedGroup
            card.duration.text = when {
                multi -> activity.getString(R.string.player_total_p_format, groups[position].pages.size)
                episode.duration > 0L -> NumberUtils.formatDuration(episode.duration)
                else -> ""
            }
            card.duration.isVisible = card.duration.text.isNotEmpty()
            // 不把整稿的兜底进度借给分 P，也不把 P1 的进度误画成整份合集的进度。
            val watchedMs = if (!multi && episode.duration > 0 && episode.cid > 0) {
                positionMs(page)
            } else 0L
            card.showProgress(watchedMs, episode.duration * 1000L)
        }
    }
}
