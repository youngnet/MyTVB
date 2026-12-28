package com.mytvb.feature.player

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.common.format.NumberUtils
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.core.ui.video.resolveThemedTextColor
import com.mytvb.databinding.CellChapterListBinding
import com.mytvb.databinding.PlayerEpisodeCardBinding
import com.mytvb.model.player.ViewPoint

/** 横屏章节复用选集封面卡片，播放标记与遥控器焦点分别展示。 */
internal class ChapterTrayAdapter(
    private val points: List<ViewPoint>,
    private val current: Int,
    private val positionMs: Long,
    private val onClick: (ViewPoint) -> Unit
) : RecyclerView.Adapter<ChapterTrayAdapter.Holder>() {
    override fun getItemCount() = points.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(PlayerEpisodeCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val point = points[position]
        val start = NumberUtils.formatTimeMs(point.fromMs)
        val endMs = point.toMs.takeIf { it > point.fromMs }
            ?: points.getOrNull(position + 1)?.fromMs ?: point.fromMs
        with(holder.card) {
            title.text = point.content.ifBlank { start }
            title.isSelected = root.hasFocus()
            playing.isVisible = position == current
            duration.text = if (endMs > point.fromMs) "$start – ${NumberUtils.formatTimeMs(endMs)}" else start
            showProgress(if (position == current) positionMs - point.fromMs else 0L, endMs - point.fromMs)
            ImageLoader.loadVideoCover(cover, point.img, priority = ImageLoader.Priority.NORMAL)
            root.setOnClickListener { onClick(point) }
        }
    }

    class Holder(val card: PlayerEpisodeCardBinding) : RecyclerView.ViewHolder(card.root) {
        init {
            itemView.setOnFocusChangeListener { _, focused -> card.title.isSelected = focused }
            // 长视频双端时间都带小时。大字号下只收缩时间角标，避免换行盖住播放标记。
            val minPx = itemView.resources.getDimensionPixelSize(R.dimen.px16)
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                card.duration, minPx, card.duration.textSize.toInt().coerceAtLeast(minPx + 1),
                1, TypedValue.COMPLEX_UNIT_PX
            )
        }
    }
}

/**
 * 章节面板列表（view_points）：缩略图 + 标题 + 时间范围，
 * 当前章显示 playing 角标并在时间行标注「正在播放」，点击回调直接 seek 章节起点。
 */
class ChapterPanelAdapter(
    private val onClick: (ViewPoint) -> Unit
) : RecyclerView.Adapter<ChapterPanelAdapter.ChapterViewHolder>() {

    private val items = mutableListOf<ViewPoint>()
    private var currentIndex: Int = -1

    fun submitList(newItems: List<ViewPoint>, currentIndex: Int) {
        items.clear()
        items.addAll(newItems)
        this.currentIndex = currentIndex
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChapterViewHolder {
        val binding = CellChapterListBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChapterViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChapterViewHolder, position: Int) {
        holder.bind(
            item = items[position],
            isCurrent = position == currentIndex,
            onClick = { onClick(items[position]) }
        )
    }

    override fun getItemCount(): Int = items.size

    class ChapterViewHolder(
        private val binding: CellChapterListBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        private val pinkColor = ContextCompat.getColor(binding.root.context, R.color.pink)
        private val defaultTitleColor = resolveThemedTextColor(binding.root.context, android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        fun bind(
            item: ViewPoint,
            isCurrent: Boolean,
            onClick: () -> Unit
        ) {
            val context = binding.root.context
            binding.textTitle.text = item.content
            val range = "${NumberUtils.formatTimeMs(item.fromMs)} - ${NumberUtils.formatTimeMs(item.toMs)}"
            binding.textRange.text = if (isCurrent) {
                "$range · ${context.getString(R.string.chapter_playing)}"
            } else {
                range
            }
            if (item.img.isNotBlank()) {
                // 章节缩略图 280×158dip ≈ 16:9 视频截图：走视频封面链路（CDN 16:9 质量档 + RGB_565），
                // placeholder=0 保持原灰块占位、priority 保持 NORMAL，观感不变
                ImageLoader.loadVideoCover(
                    imageView = binding.imageChapterThumb,
                    url = item.img,
                    placeholder = 0,
                    error = 0,
                    priority = ImageLoader.Priority.NORMAL
                )
            } else {
                ImageLoader.clear(binding.imageChapterThumb)
            }
            if (isCurrent) {
                binding.iconPlaying.visibility = View.VISIBLE
                binding.iconPlaying.setBarColor(pinkColor)
                binding.iconPlaying.setPlaying(true)
                binding.textTitle.setTextColor(pinkColor)
            } else {
                binding.iconPlaying.visibility = View.GONE
                binding.iconPlaying.setPlaying(false)
                binding.textTitle.setTextColor(defaultTitleColor)
            }
            binding.root.isSelected = isCurrent
            binding.clickView.setOnClickListener { onClick() }
            binding.clickView.isFocusable = true
            binding.clickView.isClickable = true
            // 焦点项与当前章都开启跑马灯（对齐选集面板）
            binding.clickView.setOnFocusChangeListener { _, hasFocus ->
                binding.textTitle.isSelected = hasFocus || isCurrent
            }
            binding.textTitle.isSelected = binding.clickView.hasFocus() || isCurrent
        }
    }
}
