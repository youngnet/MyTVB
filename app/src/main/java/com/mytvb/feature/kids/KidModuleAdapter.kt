package com.mytvb.feature.kids

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSnapHelper
import androidx.recyclerview.widget.OrientationHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.appcompat.content.res.AppCompatResources
import com.mytvb.R
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.ui.image.ImageLoader
import kotlin.math.abs
import kotlin.math.roundToInt

private fun Context.px(dp: Int) = (resources.displayMetrics.density * dp).roundToInt()
private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** 缩放仅使用现有卡片外边距，不改变双横幅的吸附位置和每行可见列数。 */
internal fun View.animateKidFocus(focused: Boolean) {
    val zoom = if (focused) {
        1f + minOf(0.035f, context.px(24) / width.coerceAtLeast(1).toFloat(),
            context.px(12) / height.coerceAtLeast(1).toFloat())
    } else 1f
    animate().scaleX(zoom).scaleY(zoom).setDuration(150L).start()
}

private fun Context.label(size: Int, bold: Boolean = false) = ScaledTextView(this).apply {
    setTextColor(Color.WHITE)
    setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size).toFloat())
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
    if (bold) setTypeface(null, Typeface.BOLD)
}

private fun Context.shape(color: Int, radius: Int = 22) = GradientDrawable().apply {
    cornerRadius = px(radius).toFloat()
    setColor(color)
}

// 以当前行的可视宽度为准，预取时的屏幕尺寸、旧行宽度和最小 dp 值均不参与列宽计算。
internal fun kidCellWidth(viewport: Int, style: KidStyle, hero: Boolean, vertical: Boolean): Int {
    val fraction = when {
        hero -> if (vertical) 1f else 0.5f
        style == KidStyle.BANNER -> if (vertical) 0.92f else 0.5f
        style == KidStyle.PORTRAIT -> if (vertical) 0.31f else 0.16f
        style == KidStyle.SHORTCUT -> if (vertical) 0.41f else 0.21f
        style == KidStyle.SPECIAL -> if (vertical) 0.72f else 0.35f
        else -> if (vertical) 0.56f else 0.27f
    }
    return (viewport * fraction).toInt().coerceAtLeast(1)
}

// 两张并排时按卡片外边缘吸附，居中吸附会让左右各露半张。
private class BannerSnapHelper(manager: RecyclerView.LayoutManager) : LinearSnapHelper() {
    private val axis = OrientationHelper.createHorizontalHelper(manager)

    private fun offset(view: View) = axis.getDecoratedStart(view) - axis.startAfterPadding

    override fun findSnapView(layoutManager: RecyclerView.LayoutManager): View? =
        (0 until layoutManager.childCount)
            .mapNotNull { layoutManager.getChildAt(it) }
            .minByOrNull { abs(offset(it)) }

    override fun calculateDistanceToFinalSnap(layoutManager: RecyclerView.LayoutManager, targetView: View) =
        intArrayOf(offset(targetView), 0)
}

/** 纵向按模块回收，每行独立横向滚动。保留遥控器最后停留的位置。 */
internal class KidModuleAdapter(
    private val rows: List<KidSection>,
    private val open: (KidEntry) -> Unit
) : RecyclerView.Adapter<KidModuleAdapter.Row>() {
    private val columns = IntArray(rows.size)
    private var lastRow = 0

    class Row(val root: LinearLayout, val title: TextView, val strip: RecyclerView) :
        RecyclerView.ViewHolder(root) {
        var snap: LinearSnapHelper? = null
    }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row = with(parent.context) {
        UiScale.ensureApplied(resources)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            setPadding(0, 0, 0, px(14))
        }
        val title = label(36, true).apply { setPadding(px(10), px(8), 0, px(12)) }
        val strip = RecyclerView(this).apply {
            val stripView = this
            layoutManager = object : LinearLayoutManager(context, HORIZONTAL, false) {
                override fun measureChildWithMargins(child: View, widthUsed: Int, heightUsed: Int) {
                    val tile = stripView.getChildViewHolder(child) as Tile
                    tile.resize(width - paddingLeft - paddingRight)
                    super.measureChildWithMargins(child, widthUsed, heightUsed)
                }
            }
            itemAnimator = null
            isNestedScrollingEnabled = false
            isFocusable = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        root.addView(title, MATCH, WRAP)
        root.addView(strip, MATCH, WRAP)
        Row(root, title, strip)
    }

    override fun onBindViewHolder(holder: Row, position: Int) {
        val row = rows[position]
        val hero = position == 0 && row.style == KidStyle.BANNER
        holder.title.isVisible = row.title.isNotBlank() && !hero
        holder.title.text = row.title
        holder.snap?.attachToRecyclerView(null)
        holder.snap = if (hero) {
            BannerSnapHelper(requireNotNull(holder.strip.layoutManager)).also { it.attachToRecyclerView(holder.strip) }
        } else null
        holder.strip.adapter = Tiles(row, hero, open) { column ->
            val currentRow = holder.bindingAdapterPosition
            if (currentRow in columns.indices) {
                lastRow = currentRow
                columns[currentRow] = column
            }
        }
        (holder.strip.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(columns[position], 0)
    }

    fun restore(grid: RecyclerView) {
        if (rows.isEmpty()) return
        val index = lastRow
        val column = columns[index]
        grid.doOnNextLayout {
            if (grid.adapter !== this || !grid.hasWindowFocus()) return@doOnNextLayout
            val row = grid.findViewHolderForAdapterPosition(index) as? Row
            val tile = row?.strip?.findViewHolderForAdapterPosition(column)?.itemView
            if (tile?.requestFocus() != true) grid.requestFocus()
        }
        grid.scrollToPosition(index)
    }

    private class Tiles(
        val row: KidSection, val hero: Boolean, val open: (KidEntry) -> Unit, val focused: (Int) -> Unit
    ) : RecyclerView.Adapter<Tile>() {
        override fun getItemCount() = row.entries.size

        override fun getItemViewType(position: Int) = if (hero) KidStyle.entries.size else row.style.ordinal

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Tile {
            UiScale.ensureApplied(parent.resources)
            return Tile(parent.context, row.style, hero).apply {
                itemView.setOnClickListener { row.entries.getOrNull(bindingAdapterPosition)?.let(open) }
                itemView.setOnFocusChangeListener { view, gain ->
                    view.animateKidFocus(gain)
                    if (gain && bindingAdapterPosition >= 0) focused(bindingAdapterPosition)
                }
            }
        }

        override fun onBindViewHolder(holder: Tile, position: Int) =
            holder.bind(row.entries[position], position, itemCount)
    }

    private class Tile(
        context: Context, val style: KidStyle, val hero: Boolean
    ) : RecyclerView.ViewHolder(FrameLayout(context)) {
        private val wrap = itemView as FrameLayout
        private val portrait = style == KidStyle.PORTRAIT
        private val shortcut = style == KidStyle.SHORTCUT
        private val image = ImageView(context)
        private val label = context.label(if (hero) 42 else if (shortcut) 32 else 28, true)
        private val badge = context.label(22, true)
        private val number = context.label(if (hero) 26 else 38, true)

        private val shade = if (hero) View(context) else null
        private val horizontalMargin = context.resources.getDimensionPixelSize(R.dimen.px16)

        fun resize(viewport: Int) = with(wrap.context) {
            val vertical = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val w = (kidCellWidth(viewport, style, hero, vertical) - horizontalMargin * 2).coerceAtLeast(1)
            val h = when {
                hero -> minOf((w * 0.56).toInt(), (resources.displayMetrics.heightPixels * 0.46).toInt())
                shortcut -> px(110)
                portrait -> minOf(w - px(28), px(180))
                else -> w * 9 / 16
            }.coerceAtLeast(1)
            val height = h + if (hero || shortcut) 0 else px(74)
            if (wrap.layoutParams.width == w && wrap.layoutParams.height == height) return@with
            wrap.layoutParams.width = w
            wrap.layoutParams.height = height
            image.layoutParams.width = if (portrait) h else MATCH
            image.layoutParams.height = h
            shade?.layoutParams?.height = h / 2
            wrap.forceLayout()
        }

        init {
            with(context) {
                wrap.layoutParams = RecyclerView.LayoutParams(WRAP, WRAP).apply {
                    setMargins(horizontalMargin, px(9), horizontalMargin, px(9))
                }
                wrap.isFocusable = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) wrap.defaultFocusHighlightEnabled = false
                // 焦点框沿封面轮廓绘制，片名留在图片外。首行标题与封面共用同一个圆角。
                when {
                    hero -> {
                        wrap.setBackgroundResource(R.drawable.kid_art)
                        wrap.clipToOutline = true
                        wrap.foreground = AppCompatResources.getDrawable(wrap.context, R.drawable.kid_focus)
                    }
                    shortcut -> {
                        wrap.setBackgroundResource(R.drawable.kid_shortcut)
                        label.isDuplicateParentStateEnabled = true
                        label.setTextColor(resources.getColorStateList(R.color.kid_label, theme))
                    }
                    else -> {
                        image.isDuplicateParentStateEnabled = true
                        image.clipToOutline = true
                        if (portrait) {
                            image.background = shape(0xFF24354F.toInt(), 500)
                            image.foreground = AppCompatResources.getDrawable(image.context, R.drawable.kid_portrait_focus)
                        } else {
                            image.setBackgroundResource(R.drawable.kid_art)
                            image.foreground = AppCompatResources.getDrawable(image.context, R.drawable.kid_focus)
                        }
                    }
                }
                image.scaleType = if (portrait) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
                image.isVisible = !shortcut
                wrap.addView(image, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                if (shade != null) {
                    wrap.addView(shade.apply {
                        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                            intArrayOf(0x00050912, 0x78050912, 0xF2050912.toInt()))
                    }, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
                    label.setShadowLayer(px(8).toFloat(), 0f, px(2).toFloat(), 0xA0000000.toInt())
                }
                label.gravity = if (portrait || shortcut) Gravity.CENTER else Gravity.CENTER_VERTICAL
                label.setPadding(px(if (hero) 36 else 16), 0, px(if (hero) 142 else 16), 0)
                wrap.addView(label, FrameLayout.LayoutParams(MATCH,
                    if (shortcut) MATCH else px(if (hero) 112 else 74), Gravity.BOTTOM))
                badge.setBackgroundResource(R.drawable.kid_badge)
                badge.setPadding(px(12), px(5), px(12), px(5))
                wrap.addView(badge, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply {
                    setMargins(0, px(14), px(14), 0)
                })
                if (hero) {
                    number.setBackgroundResource(R.drawable.kid_badge)
                } else if (style == KidStyle.RANK) {
                    number.background = shape(0xF5FFFFFF.toInt(), 12)
                    number.setTextColor(0xFF10131B.toInt())
                }
                number.setPadding(px(16), px(6), px(16), px(6))
                val gravity = if (hero) Gravity.BOTTOM or Gravity.END else Gravity.TOP or Gravity.START
                wrap.addView(number, FrameLayout.LayoutParams(WRAP, WRAP, gravity).apply {
                    setMargins(px(14), px(14), px(24), px(32))
                })
            }
        }

        fun bind(entry: KidEntry, index: Int, count: Int) {
            number.isVisible = hero || style == KidStyle.RANK
            number.text = if (hero) "${index + 1} / $count" else (index + 1).toString().padStart(2, '0')
            badge.isVisible = entry is KidCard && entry.badge.isNotBlank()
            when (entry) {
                is KidCard -> {
                    label.text = entry.title
                    badge.text = entry.badge
                    if (hero) ImageLoader.loadWideBanner(image, entry.cover, R.drawable.default_video)
                    else ImageLoader.loadVideoCover(image, entry.cover)
                }
                is KidLink -> {
                    label.text = entry.title
                    if (portrait) {
                        val color = runCatching { Color.parseColor(entry.color) }.getOrDefault(0xFF52709A.toInt())
                        image.background = image.context.shape(ColorUtils.blendARGB(color, 0xFF172033.toInt(), .35f), 500)
                        ImageLoader.load(image, entry.image.replaceFirst("http://", "https://"))
                    }
                }
            }
            wrap.contentDescription = label.text
        }
    }
}
