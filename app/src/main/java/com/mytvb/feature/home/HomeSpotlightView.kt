package com.mytvb.feature.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.ConfigurationCompat
import androidx.core.view.isVisible
import androidx.core.widget.TextViewCompat
import com.mytvb.R
import com.mytvb.core.common.format.NumberUtils
import com.mytvb.core.navigation.VideoRouteNavigator
import com.mytvb.core.startup.StartupSample
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.model.video.VideoModel
import kotlin.math.abs
import kotlin.math.roundToInt

/** 横屏首页。尺寸按 1920 × 1080 设计稿等比缩放，左右留出电视安全边距。 */
internal class HomeSpotlightView(context: Context, private val actions: Actions) : FrameLayout(context) {

    interface Actions {
        fun focusNavigation()
        fun openHistory()
        fun browse()
        fun watch(video: VideoModel, direct: Boolean)
        fun details(video: VideoModel)
        fun later(video: VideoModel)
        fun menu(video: VideoModel)
        fun featureChanged(video: VideoModel)
    }

    private var content = HomeSpotlight(emptyList(), emptyList(), false)
    private var index = 0
    private val feature get() = content.features.getOrNull(index)
    private val photo = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val title = label(bold = true).apply {
        maxLines = 2
        letterSpacing = .035f
    }
    private val metadata = label(bold = true)
    private val description = label().apply { setTextColor(0xFFE5E8EF.toInt()) }
    private val play = pill(R.string.spotlight_play) { feature?.let { actions.watch(it, true) } }
    private val later = pill(R.string.later_watch) { feature?.let(actions::later) }
    private val info = iconButton(R.drawable.ic_spotlight_info, R.string.menu_video_detail).apply {
        setOnClickListener { feature?.let(actions::details) }
    }
    private val heading = label(bold = true).apply {
        isFocusable = true
        setOnClickListener {
            if (content.continuing) actions.openHistory() else actions.browse()
        }
    }
    private val dots = List(HomeSpotlight.LIMIT) { pos ->
        View(context).apply {
            isFocusable = true
            setOnClickListener { selectFeature(pos) }
        }
    }
    private var cards = List(HomeSpotlight.LIMIT) { ShelfCard() }
    private var unit = 1f
    private var styled = false
    private var laterAdded = false
    private var startX = 0f
    private var startY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var swiping = false

    init {
        setBackgroundColor(INK)
        clipChildren = false
        isFocusable = false
        addView(photo)
        // 双向渐变保证浅色封面上的标题可读，避免在电视盒子上实时模糊整张图。
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF0080B13.toInt(), 0xC4080B13.toInt(), 0x44080B13, 0x00080B13))
        })
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xAB070910.toInt(), 0x25070910, 0x12070910, 0x45070910,
                    0xAC08090D.toInt(), 0xEE08090D.toInt(), INK, INK))
        })
        listOf(title, metadata, description, play, later, info, heading)
            .forEach { addView(it) }
        dots.forEach { addView(it) }
        cards.forEach { addView(it) }
        play.setOnLongClickListener {
            feature?.let(actions::menu)
            true
        }
        listOf(heading, play, later, info).forEach { it.trackFocus() }
        play.isActivated = true
    }

    fun bind(data: HomeSpotlight) {
        if (content == data) return
        val old = feature
        val hadFocus = hasFocus()
        val focusedColumn = cards.indexOfFirst { it.hasFocus() }
        val targetColumn = data.shelfFocus(content, focusedColumn)
        // 不移除再添加子 View。焦点、详情页返回锚点和已加载的封面跟随同一个视频。
        if (content.shelf != data.shelf) cards = data.shelfSlots(content).map(cards::get)
        content = data
        val next = data.features.indexOfFirst { it.homeKey == old?.homeKey }.coerceAtLeast(0)
        if (data.features.isEmpty()) {
            index = 0
            if (old != null) {
                ImageLoader.clear(photo)
                photo.tag = null
                title.text = ""
                metadata.text = ""
                description.text = ""
            }
        } else if (old != data.features[next]) selectFeature(next) else index = next
        heading.setText(if (data.continuing) R.string.continue_watch else R.string.spotlight_for_you)
        heading.contentDescription = context.getString(
            if (data.continuing) R.string.history else R.string.spotlight_browse
        )
        heading.isVisible = data.shelf.isNotEmpty()
        dots.forEachIndexed { i, dot ->
            dot.isSelected = i == index
            dot.isVisible = data.features.size > 1 && i < data.features.size
            dot.contentDescription = data.features.getOrNull(i)?.title
        }
        cards.forEachIndexed { i, card -> card.bind(data.shelf.getOrNull(i)) }
        if (hadFocus && feature != null && isShown && !isInTouchMode) {
            val target = cards.getOrNull(targetColumn)
            if (target != null && !target.hasFocus()) target.requestFocus()
            if (!hasFocus()) focusPlay()
        }
        requestLayout()
    }

    private fun selectFeature(pos: Int) {
        val video = content.features.getOrNull(pos) ?: return
        index = pos
        title.text = video.title
        metadata.text = listOfNotNull(
            video.typeName.takeIf { it.isNotBlank() }, video.authorName.takeIf { it.isNotBlank() },
            video.durationValue.takeIf { it > 0 }?.let(NumberUtils::formatDuration),
            views(video)
        ).joinToString("   ·   ")
        description.text = video.desc.ifBlank { video.rcmdReason }.replace('\n', ' ').trim()
        if (photo.tag != video.coverUrl) {
            photo.tag = video.coverUrl
            ImageLoader.loadWideBanner(
                photo, video.coverUrl, error = R.drawable.default_video,
                priority = ImageLoader.Priority.VISIBLE_HIGH,
                onResult = StartupSample.current?.bannerObserver(photo, video.coverUrl)
            )
        }
        later.isVisible = video.aid > 0 || video.bvid.isNotBlank()
        info.isVisible = later.isVisible || VideoRouteNavigator.hasSeriesDetail(video)
        dots.forEachIndexed { i, dot -> dot.isSelected = pos == i }
        actions.featureChanged(video)
        requestLayout()
    }

    fun setAdded(added: Boolean) {
        if (laterAdded == added) return
        laterAdded = added
        later.setText(if (added) R.string.spotlight_added else R.string.later_watch)
        if (styled) updateLaterIcon()
    }

    fun focusPlay() = play.requestFocus()

    private fun views(video: VideoModel) = video.viewCount.takeIf { it > 0 }?.let {
        context.getString(R.string.spotlight_views, NumberUtils.formatCount(context, it))
    }

    private fun label(bold: Boolean = false) = TextView(context).apply {
        setTextColor(Color.WHITE)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun pill(res: Int, action: () -> Unit) = label(true).apply {
        gravity = Gravity.CENTER
        setText(res)
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun iconButton(drawable: Int, label: Int) = ImageView(context).apply {
        setImageResource(drawable)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        contentDescription = context.getString(label)
        isFocusable = true
    }

    private fun px(value: Int) = (unit * value).roundToInt()
    private fun TextView.size(n: Int) = setTextSize(TypedValue.COMPLEX_UNIT_PX, px(n).toFloat())
    private fun capsule(fill: Int, stroke: Int = Color.TRANSPARENT, radius: Int = 80, line: Int = 2) =
        GradientDrawable().apply {
            cornerRadius = px(radius).toFloat()
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(px(line).coerceAtLeast(1), stroke)
        }

    private fun View.zoom(active: Boolean) {
        val scale = if (active) 1.045f else 1f
        animate().scaleX(scale).scaleY(scale).setDuration(150L).start()
    }

    private fun View.trackFocus() {
        setOnFocusChangeListener { v, focused ->
            v.zoom(focused)
            play.isActivated = !focused && isInTouchMode
        }
    }

    private fun TextView.glyph(res: Int, size: Int, end: Boolean = false) {
        val icon = ContextCompat.getDrawable(context, res)?.mutate()?.apply {
            setBounds(0, 0, px(size), px(size))
        }
        compoundDrawablePadding = px(if (end) 4 else 12)
        if (end) setCompoundDrawables(null, null, icon, null)
        else setCompoundDrawables(icon, null, null, null)
        TextViewCompat.setCompoundDrawableTintList(this, textColors)
    }

    private fun updateLaterIcon() {
        later.glyph(if (laterAdded) R.drawable.ic_check else R.drawable.ic_plus, 33)
    }

    // 尺寸变化时才重建背景，方向键移动只切换已有的焦点状态。
    private fun styleControls() {
        styled = true
        listOf(play, later, info).forEach { button ->
            button.background = StateListDrawable().apply {
                addState(FOCUSED, capsule(Color.WHITE))
                if (button === play) addState(ACTIVATED, capsule(Color.WHITE))
                addState(DEFAULT, capsule(0x88435470.toInt(), 0x50FFFFFF))
            }
        }
        play.setTextColor(PLAY_COLORS)
        later.setTextColor(FOCUS_COLORS)
        info.imageTintList = FOCUS_COLORS
        play.glyph(R.drawable.ic_play_triangle, 30)
        updateLaterIcon()
        heading.setTextColor(FOCUS_COLORS)
        heading.background = StateListDrawable().apply { addState(FOCUSED, capsule(Color.WHITE)) }
        heading.glyph(R.drawable.ic_arrow_right, 40, end = true)
        dots.forEach { dot ->
            dot.background = StateListDrawable().apply {
                addState(FOCUSED, InsetDrawable(capsule(Color.WHITE), px(11)))
                addState(SELECTED, InsetDrawable(capsule(Color.WHITE), px(15)))
                addState(DEFAULT, InsetDrawable(capsule(0x77FFFFFF), px(15)))
            }
        }
    }

    private fun View.place(x: Int, y: Int, width: Int, height: Int) {
        (layoutParams as LayoutParams).also {
            it.leftMargin = x
            it.topMargin = y
            it.width = width
            it.height = height
        }
    }

    private fun TextView.centerAction(width: Int) {
        val icon = compoundDrawables[0]?.bounds?.width() ?: 0
        val contentWidth = paint.measureText(text.toString()).roundToInt() + icon + compoundDrawablePadding
        val inset = ((width - contentWidth) / 2 - 1).coerceAtLeast(0)
        setPadding(inset, 0, inset, 0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val scale = minOf(w / 1920f, h / 1080f)
        if (scale > 0f && (!styled || scale != unit)) {
            unit = scale
            metadata.size(27)
            description.size(27)
            heading.size(37)
            heading.setPadding(px(18), 0, px(18), 0)
            play.size(29)
            later.size(29)
            info.setPadding(px(20), px(20), px(20), px(20))
            styleControls()
        }
        val margin = (w * .05f).roundToInt()
        val english = ConfigurationCompat.getLocales(resources.configuration)[0]?.language == "en"
        val widthLimit = (w * .47f).roundToInt()
        val actionY = (h * .482f).roundToInt()
        val detailY = actionY - px(if (description.text.isBlank()) 80 else 131)
        val length = title.text.length
        title.size(when {
            length <= 7 -> 107
            length <= 11 -> 76
            length <= 24 -> 67
            else -> 54
        })
        title.place(margin, detailY - px(194), widthLimit, px(178))
        metadata.place(margin, detailY, widthLimit, px(45))
        description.place(margin, detailY + px(49), widthLimit, px(46))
        val buttonWidth = px(if (english) 268 else 236)
        play.centerAction(buttonWidth)
        later.centerAction(buttonWidth)
        play.place(margin, actionY, buttonWidth, px(78))
        later.place(margin + buttonWidth + px(20), actionY, buttonWidth, px(78))
        val actionCount = if (later.isVisible) 2 else 1
        info.place(margin + (buttonWidth + px(20)) * actionCount, actionY, px(78), px(78))
        val y = (h * .592f).roundToInt()
        heading.place(margin - px(18), y, LayoutParams.WRAP_CONTENT, px(60))
        dots.forEachIndexed { i, dot ->
            val x = w - margin - px((content.features.size - 1 - i) * 44 + 9)
            dot.place(x - px(22), y - px(62), px(44), px(44))
        }
        // 超宽屏上卡片宽于标准电视，给相邻卡片的焦点缩放动画同时留出空间。
        val gap = maxOf(px(30), (w * .013f).roundToInt())
        val width = (w - 2 * margin - gap * 3) / 4
        val cardTop = y + px(72)
        val coverHeight = minOf(width * 9 / 16, h - cardTop - px(134))
        cards.forEachIndexed { i, card ->
            if (!card.isVisible) return@forEachIndexed
            card.place(margin + i * (width + gap), cardTop, width, coverHeight + px(94))
            card.resize(width, coverHeight)
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private inner class ShelfCard : FrameLayout(context) {
        private val cover = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }
        private val track = View(context)
        private val progress = View(context)
        private val name = label(true)
        private val caption = label().apply { setTextColor(0xFFBEC3CF.toInt()) }
        private var item: VideoModel? = null
        private var showingProgress = false

        init {
            listOf(cover, track, progress, name, caption).forEach { addView(it) }
            isVisible = false
            isFocusable = true
            setOnClickListener { item?.let { actions.watch(it, content.continuing) } }
            setOnLongClickListener {
                item?.let(actions::menu)
                true
            }
            setOnFocusChangeListener { _, focused ->
                zoom(focused)
                cover.foreground = if (focused) capsule(Color.TRANSPARENT, Color.WHITE, 22, 6) else null
                play.isActivated = !focused && isInTouchMode
            }
        }

        fun bind(video: VideoModel?) {
            if (item == video && showingProgress == content.continuing) return
            showingProgress = content.continuing
            item = video
            isVisible = video != null
            if (video == null) {
                if (cover.tag != null) {
                    ImageLoader.clear(cover)
                    cover.tag = null
                }
                return
            }
            if (cover.tag != video.coverUrl) {
                cover.tag = video.coverUrl
                ImageLoader.loadVideoCover(cover, video.coverUrl)
            }
            name.text = video.title
            val detail = if (content.continuing) {
                context.getString(R.string.spotlight_remaining, video.remainingMinutes)
            } else views(video) ?: video.durationValue.takeIf { it > 0 }?.let(NumberUtils::formatDuration)
            caption.text = listOfNotNull(video.authorName.takeIf { it.isNotBlank() }, detail).joinToString(" · ")
            track.isVisible = content.continuing
            progress.isVisible = content.continuing
            requestLayout()
        }

        fun resize(width: Int, height: Int) {
            cover.place(0, 0, width, height)
            val line = width - px(36)
            val v = item
            val ratio = if (v != null && v.durationValue > 0) v.historyProgress.toFloat() / v.durationValue else 0f
            track.place(px(18), height - px(22), line, px(6))
            progress.place(px(18), height - px(22), (line * ratio.coerceIn(0f, 1f)).roundToInt(), px(6))
            name.place(0, height + px(13), width, px(41))
            caption.place(0, height + px(56), width, px(34))
            name.size(28)
            caption.size(23)
            if (cover.background == null || width != measuredWidth) {
                cover.background = capsule(0xFF21242B.toInt(), radius = 22)
                track.background = capsule(0x77FFFFFF)
                progress.background = capsule(Color.WHITE)
            }
        }
    }

    // 方向键不穿透到底层推荐网格或相邻页。
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        if (event.keyCode !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT) {
            return super.dispatchKeyEvent(event)
        }
        val focused = findFocus() ?: return super.dispatchKeyEvent(event)
        val buttons = listOf(play, later, info).filter { it.isVisible }
        val row = cards.filter { it.isVisible }
        val group = when (focused) {
            in buttons -> buttons
            in dots -> dots.filter { it.isVisible }
            else -> listOf(heading) + row
        }
        val pos = group.indexOf(focused)
        val target = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> when (focused) {
                in buttons, in dots -> {
                    actions.focusNavigation()
                    null
                }
                else -> play
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> when (focused) {
                in buttons, in dots -> row.firstOrNull() ?: run {
                    actions.browse()
                    null
                }
                else -> {
                    actions.browse()
                    null
                }
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                when {
                    focused in buttons && pos == 0 && delta < 0 -> {
                        advance(-1)
                        play
                    }
                    focused in buttons && pos == buttons.lastIndex && delta > 0 && content.features.size > 1 -> {
                        advance(1)
                        play
                    }
                    else -> group.getOrNull(pos + delta)
                }
            }
            else -> return super.dispatchKeyEvent(event)
        }
        target?.requestFocus()
        return true
    }

    private fun advance(delta: Int) {
        if (content.features.size > 1) {
            selectFeature((index + delta + content.features.size) % content.features.size)
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.x
                startY = ev.y
                swiping = false
            }
            MotionEvent.ACTION_MOVE -> {
                swiping = abs(ev.x - startX) > slop || abs(ev.y - startY) > slop
            }
        }
        return swiping
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            val dx = event.x - startX
            val dy = event.y - startY
            if (abs(dx) > abs(dy) && abs(dx) > slop * 3) advance(if (dx < 0) 1 else -1)
            else if (dy < -slop * 3) actions.browse()
        }
        return true
    }

    private companion object {
        val INK = 0xFF08090D.toInt()
        val FOCUSED = intArrayOf(android.R.attr.state_focused)
        val SELECTED = intArrayOf(android.R.attr.state_selected)
        val ACTIVATED = intArrayOf(android.R.attr.state_activated)
        val DEFAULT = intArrayOf()
        val FOCUS_COLORS = ColorStateList(arrayOf(FOCUSED, DEFAULT), intArrayOf(INK, Color.WHITE))
        val PLAY_COLORS = ColorStateList(arrayOf(FOCUSED, ACTIVATED, DEFAULT), intArrayOf(INK, INK, Color.WHITE))
    }
}
