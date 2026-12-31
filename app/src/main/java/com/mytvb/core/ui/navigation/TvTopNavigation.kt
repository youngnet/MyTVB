package com.mytvb.core.ui.navigation

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.widget.TextViewCompat
import com.mytvb.R
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.core.ui.focus.FocusAutoSwitch
import kotlin.math.roundToInt

/** 导航使用资源 ID 标识目的地。首页页签的位置可变，主页面的索引保持不变。 */
internal object TvDestinations {
    val primary = listOf(R.string.home, R.string.zone, R.string.dynamic, R.string.live,
        R.string.cctv_live, R.string.cctv_vod, R.string.setting_group_radio, R.string.hongguo,
        R.string.me, R.string.search)
    private val personal = setOf(R.string.history, R.string.later_watch, R.string.collection)

    fun tabs(home: List<Int>, enabled: Set<Int>): List<Int> {
        val result = home.filterNot { it in personal }.toMutableList()
        val hot = result.indexOf(R.string.hot)
        result.add(if (hot >= 0) hot + 1 else result.size, R.string.dynamic)
        if (3 in enabled) result.add(R.string.live)
        if (more(home, enabled).isNotEmpty()) result.add(R.string.more)
        return result
    }

    fun more(home: List<Int>, enabled: Set<Int>): List<Int> =
        home.filter { it in personal } + listOf(1, 4, 5, 6, 7, 8).filter { it in enabled }.map(primary::get)

    fun moreRows(labels: List<Int>): List<List<Int>> {
        if (labels.isEmpty()) return emptyList()
        // 每行最多四项，按最少行数均分列数，九项时排成 3 × 3。
        val rowCount = (labels.size + 3) / 4
        val columns = (labels.size + rowCount - 1) / rowCount
        return labels.chunked(columns)
    }

    /** 只让内容频道跟随焦点切页，经过功能按钮时不打开弹窗。 */
    fun switchesOnFocus(label: Int) = when (label) {
        R.string.recommend, R.string.hot, R.string.dynamic, R.string.animation,
        R.string.film_and_television, R.string.live -> true
        else -> false
    }
}

internal enum class TvNavAction { SELECT, RESELECT, DOWN, PREVIEW }

/** 全部横屏主页面共用一个标题栏。首屏时浮在封面上，列表时给内容预留相同高度。 */
class TvTopNavigation(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    internal var navigate: (Int, TvNavAction) -> Unit = { _, _ -> }
    private val logo by lazy { findViewById<ImageView>(R.id.button_home) }
    private val search by lazy { findViewById<ImageView>(R.id.button_search) }
    private val settings by lazy { findViewById<ImageView>(R.id.button_setting) }
    private val avatar by lazy { findViewById<ImageView>(R.id.image_avatar) }
    private val clock by lazy { findViewById<TextView>(R.id.tv_time) }
    private val strip by lazy { findViewById<LinearLayout>(R.id.tv_channels) }
    private val tabs = linkedMapOf<Int, TextView>()
    private val enabledEntries = mutableSetOf<Int>()
    private var home = emptyList<Int>()
    private var active = R.string.recommend
    private var overlay = false
    private var menu: Dialog? = null
    private var pendingPreview: Runnable? = null
    private var scale = 1f
    private var needsStyle = true
    private val themeText = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary)).let {
        val color = it.getColor(0, Color.WHITE)
        it.recycle()
        color
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        wire(logo, R.string.home)
        wire(search, R.string.search)
        wire(settings, R.string.setting)
        wire(avatar, R.string.user)
    }

    internal fun setEntryVisible(index: Int, show: Boolean) {
        val changed = if (show) enabledEntries.add(index) else enabledEntries.remove(index)
        if (changed && home.isNotEmpty()) configure(home)
    }

    internal fun configure(labels: List<Int>) {
        home = labels
        val channels = TvDestinations.tabs(labels, enabledEntries)
        if (tabs.keys.toList() == channels) return
        cancelPreview()
        val restore = strip.hasFocus()
        strip.removeAllViews()
        tabs.clear()
        for (label in channels) {
            val button = TextView(context).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setText(label)
            }
            wire(button, label)
            tabs[label] = button
            strip.addView(button, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        }
        needsStyle = true
        update(active, overlay)
        if (restore) focusCurrent()
    }

    internal fun update(label: Int, overArtwork: Boolean) {
        active = label
        if (overlay != overArtwork) {
            overlay = overArtwork
            needsStyle = true
            requestLayout()
        }
        tabs.forEach { (id, tab) -> tab.isSelected = id == activeButton() }
        search.isSelected = label == R.string.search
    }

    private fun activeButton() = when (active) {
        in tabs, R.string.search -> active
        else -> R.string.more
    }

    private fun homeButton() = tabs[R.string.recommend] ?: home.firstOrNull()?.let { tabs[it] } ?: logo
    private fun currentButton(): View = when (val label = activeButton()) {
        R.string.search -> search
        else -> tabs[label] ?: homeButton()
    }
    internal fun focusCurrent() = currentButton().requestFocus()
    internal fun focusHome() = homeButton().requestFocus()
    internal fun homeHasFocus() = homeButton().hasFocus() || logo.hasFocus()

    override fun addFocusables(views: ArrayList<View>, direction: Int, focusableMode: Int) {
        // 从内容区向上进入时只提供当前入口，避免系统按卡片横坐标选中其他频道并切页。
        if (direction == FOCUS_UP && !hasFocus()) {
            currentButton().addFocusables(views, direction, focusableMode)
        } else {
            super.addFocusables(views, direction, focusableMode)
        }
    }

    private fun cancelPreview() {
        pendingPreview?.let { removeCallbacks(it) }
        pendingPreview = null
    }

    private fun wire(view: View, label: Int) {
        view.isFocusable = true
        // 停留预览也会改变 active。第一次确认进入该频道，从内容返回后再确认才算重选。
        var previewed = false
        view.setOnClickListener {
            cancelPreview()
            val reselect = label == active && label in tabs && !previewed
            previewed = false
            when {
                label == R.string.more -> openMore()
                reselect -> navigate(label, TvNavAction.RESELECT)
                else -> navigate(label, TvNavAction.SELECT)
            }
        }
        view.setOnFocusChangeListener { item, focused ->
            previewed = false
            val zoom = if (focused) 1.055f else 1f
            item.animate().scaleX(zoom).scaleY(zoom).setDuration(140).start()
            cancelPreview()
            if (focused && label != active && TvDestinations.switchesOnFocus(label)) {
                // 焦点立即移动，停稳后再切页，避免跨帧连按时加载途经的频道。
                val preview = Runnable {
                    pendingPreview = null
                    if (label != active && item.hasFocus() && item.hasWindowFocus() && item.isShown) {
                        previewed = true
                        navigate(label, TvNavAction.PREVIEW)
                    }
                }
                pendingPreview = preview
                postDelayed(preview, FocusAutoSwitch.DWELL_DELAY_MS)
            }
        }
        view.setOnKeyListener { item, code, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> true
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val row = listOf(logo) + tabs.values + listOf(search, settings, avatar)
                    val step = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                    row.getOrNull(row.indexOf(item) + step)?.requestFocus()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    cancelPreview()
                    when (label) {
                        R.string.more -> if (activeButton() == label) navigate(active, TvNavAction.DOWN) else openMore()
                        R.string.user, R.string.home, R.string.setting -> navigate(active, TvNavAction.DOWN)
                        else -> navigate(label, TvNavAction.DOWN)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun px(value: Int) = (scale * value).roundToInt()

    private fun shape(color: Int, edge: Int = Color.TRANSPARENT, radius: Int = 70, thickness: Int = 2) =
        GradientDrawable().apply {
            cornerRadius = px(radius).toFloat()
            setColor(color)
            if (edge != Color.TRANSPARENT) setStroke(px(thickness).coerceAtLeast(1), edge)
        }

    private fun style() {
        needsStyle = false
        val light = !overlay && Color.green(themeText) < 130
        val ink = 0xFF10131B.toInt()
        val front = if (light) ink else Color.WHITE
        val back = if (light) Color.WHITE else ink
        val selected = if (light) 0x20000000 else 0x40FFFFFF
        strip.background = if (light) shape(0x10000000, 0x1A000000) else shape(0x80313A52.toInt(), 0x38FFFFFF)
        strip.setPadding(px(8), px(8), px(8), px(8))
        val textColors = ColorStateList(arrayOf(FOCUSED, PRESSED, DEFAULT), intArrayOf(back, back, front))
        for (tab in tabs.values) {
            tab.setTextColor(textColors)
            tab.background = StateListDrawable().apply {
                addState(FOCUSED, shape(front))
                addState(PRESSED, shape(front))
                addState(SELECTED, shape(selected))
            }
        }
        logo.setColorFilter(front)
        search.setColorFilter(front)
        settings.setColorFilter(front)
        clock.setTextColor(front)
        listOf(logo, avatar, search, settings).forEach {
            it.background = StateListDrawable().apply {
                addState(FOCUSED, shape(selected, front, thickness = 4))
                addState(SELECTED, shape(selected))
            }
        }
        logo.setPadding(px(12), px(12), px(12), px(12))
        search.setPadding(px(17), px(17), px(17), px(17))
        settings.setPadding(px(14), px(14), px(14), px(14))
        avatar.setPadding(px(4), px(4), px(4), px(4))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val factor = minOf(w / 1920f, h / 158f)
        if (factor > 0f && (needsStyle || scale != factor)) {
            scale = factor
            style()
        }
        fun View.place(left: Int, y: Int, width: Int, height: Int) {
            (layoutParams as LayoutParams).also {
                it.leftMargin = left
                it.topMargin = px(y)
                it.width = width
                it.height = px(height)
            }
        }
        val margin = (w * .05f).roundToInt()
        val english = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "en"
        val searchLeft = w - margin - px(374)
        val maxStripWidth = 2 * (searchLeft - px(16)) - w
        val width = minOf(maxStripWidth.coerceAtLeast(0), px(16 + tabs.size * if (english) 158 else 129))
        strip.place((w - width) / 2, 50, width, 80)
        tabs.values.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(if (english) 25 else 30).toFloat()) }
        logo.place(margin - px(12), 38, px(108), 104)
        avatar.place(w - margin - px(66), 57, px(66), 66)
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, px(31).toFloat())
        settings.place(w - margin - px(150), 54, px(72), 72)
        clock.place(w - margin - px(290), 57, px(122), 66)
        search.place(searchLeft, 54, px(72), 72)
        findViewById<View>(R.id.iv_radio_playing).place(margin + px(106), 76, px(34), 28)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun openMore() {
        if (menu?.isShowing == true) return
        val labels = TvDestinations.more(home, enabledEntries)
        val rows = TvDestinations.moreRows(labels)
        if (rows.isEmpty()) return
        val columns = rows.first().size
        val gap = px(10)
        val dialog = Dialog(context, R.style.DialogTheme)
        menu = dialog
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = false
            setPadding(px(34), px(28), px(34), px(34))
            background = shape(0xFA171D2A.toInt(), 0x48FFFFFF, 46)
        }
        panel.addView(TextView(context).apply {
            setText(R.string.more)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(38).toFloat())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(px(16), px(8), px(16), px(20))
        })
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(DialogWindowFit.wrapContentInScroll(context, grid))
        val tiles = mutableListOf<View>()
        rows.forEach { group ->
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                weightSum = columns.toFloat()
            }
            grid.addView(row)
            group.forEach { label ->
                val tile = menuTile(label)
                tile.setOnClickListener {
                    dialog.dismiss()
                    navigate(label, TvNavAction.SELECT)
                }
                // 列宽由实测行宽分配，间距放在列内，避免窄窗口裁掉最右一列。
                val cell = FrameLayout(context).apply {
                    setPadding(gap, gap, gap, gap)
                    addView(tile)
                }
                row.addView(cell, LinearLayout.LayoutParams(0, px(154) + gap * 2, 1f))
                tiles.add(tile)
            }
        }
        DialogWindowFit.overlay(
            dialog, panel,
            widthPx = panel.paddingLeft + panel.paddingRight + columns * (px(236) + gap * 2),
            tag = "tv_more"
        )
        dialog.setOnDismissListener { menu = null }
        dialog.show()
        if (!isInTouchMode) tiles[labels.indexOf(active).coerceAtLeast(0)].requestFocus()
    }

    private fun menuTile(label: Int) = TextView(context).apply {
        val icon = when (label) {
            R.string.history -> R.drawable.ic_history
            R.string.later_watch -> R.drawable.watch_later
            R.string.collection -> R.drawable.ic_favorite
            R.string.zone -> R.drawable.tab_recommend
            R.string.cctv_live -> R.drawable.ic_tv
            R.string.cctv_vod -> R.drawable.ic_cctv
            R.string.setting_group_radio -> R.drawable.ic_radio
            R.string.hongguo -> R.drawable.ic_hongguo
            R.string.me -> R.drawable.tab_me
            else -> R.drawable.ic_more
        }
        isFocusable = true
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setText(label)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(26).toFloat())
        typeface = Typeface.DEFAULT_BOLD
        val tint = ColorStateList(arrayOf(FOCUSED, DEFAULT), intArrayOf(0xFF10131B.toInt(), Color.WHITE))
        setTextColor(tint)
        val image = ContextCompat.getDrawable(context, icon)?.mutate()
        image?.setBounds(0, 0, px(48), px(48))
        setCompoundDrawables(null, image, null, null)
        TextViewCompat.setCompoundDrawableTintList(this, tint)
        compoundDrawablePadding = px(10)
        setPadding(px(8), px(26), px(8), px(22))
        background = StateListDrawable().apply {
            addState(FOCUSED, shape(Color.WHITE, radius = 28))
            addState(PRESSED, shape(0x66FFFFFF, radius = 28))
            addState(DEFAULT, shape(if (active == label) 0x40FFFFFF else 0x18FFFFFF, radius = 28))
        }
    }

    override fun onDetachedFromWindow() {
        cancelPreview()
        menu?.dismiss()
        super.onDetachedFromWindow()
    }

    private companion object {
        val FOCUSED = intArrayOf(android.R.attr.state_focused)
        val SELECTED = intArrayOf(android.R.attr.state_selected)
        val PRESSED = intArrayOf(android.R.attr.state_pressed)
        val DEFAULT = intArrayOf()
    }
}
