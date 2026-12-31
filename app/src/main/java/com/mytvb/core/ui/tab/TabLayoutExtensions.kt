package com.mytvb.core.ui.tab

import com.mytvb.core.ui.focus.SpatialFocusNavigator
import com.mytvb.core.common.log.AppLog

import android.content.ContextWrapper
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.tabs.TabLayout
import com.mytvb.R
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.ui.activity.MainActivity
import java.util.WeakHashMap

private const val TV_SECTION_HEADER = "tv_section_header"
private const val TV_SECTION_TABS = "tv_section_tabs"

private const val TAB_DIRECT_SWITCH_OUT_DURATION_MS = 120L
private const val TAB_DIRECT_SWITCH_IN_DURATION_MS = 150L
private const val TAB_DIRECT_SWITCH_TOTAL_DURATION_MS =
    TAB_DIRECT_SWITCH_OUT_DURATION_MS + TAB_DIRECT_SWITCH_IN_DURATION_MS

private class TabNavigation(private val bar: TabLayout) : View.OnAttachStateChangeListener {
    val pending = FocusAutoSwitch.Pending()
    var autoSwitchToken = 0
    var suppressFocusLostCancel = false
    var layoutChangeListener: View.OnLayoutChangeListener? = null
    private var installTask: Runnable? = null
    private var restore: Runnable? = null
    private val backgrounds = WeakHashMap<View, Drawable>()
    private var tvSection = bar.isTvSection

    val isCurrent get() = bar.getTag(R.id.tag_tab_auto_switch_state) === this
    val canRestore get() = isCurrent && bar.isAttachedToWindow && bar.hasWindowFocus() && !bar.isInTouchMode

    init {
        bar.addOnAttachStateChangeListener(this)
    }

    override fun onViewAttachedToWindow(v: View) = Unit

    override fun onViewDetachedFromWindow(v: View) {
        // 分页或弹层可能重新挂载同一组控件。保留导航绑定，撤销上一次显示时的请求。
        cancelSwitch()
        cancelRestore()
    }

    fun cancelSwitch() {
        pending.cancel()
        autoSwitchToken++
    }

    fun cancelRestore() {
        restore?.let { bar.removeCallbacks(it) }
        restore = null
    }

    fun release() {
        bar.removeOnAttachStateChangeListener(this)
        cancelSwitch()
        cancelRestore()
        layoutChangeListener?.let { bar.removeOnLayoutChangeListener(it) }
        layoutChangeListener = null
        installTask?.let { bar.removeCallbacks(it) }
        installTask = null
        backgrounds.clear()
    }

    fun postInstall(install: () -> Unit) {
        val task = object : Runnable {
            override fun run() {
                if (installTask !== this) return
                installTask = null
                install()
            }
        }
        installTask = task
        if (!bar.post(task)) installTask = null
    }

    // Material 可能重建子项或替换背景。只对仍使用本次安装的独立背景的原控件跳过重绑。
    fun prepare(tab: View, focusable: Boolean): Boolean {
        if (bar.isTvSection != tvSection) {
            tvSection = bar.isTvSection
            backgrounds.clear()
        }
        val background = tab.background
        if (background != null && backgrounds[tab] === background &&
            tab.isClickable && tab.isFocusable == focusable
        ) {
            if (tab.hasFocus()) bar.applyTabTextColor(tab, true)
            return false
        }
        tab.isClickable = true
        tab.isFocusable = focusable
        suppressLongPressTooltip(tab)
        bar.applyTabBackground(tab)
        tab.background?.let { backgrounds[tab] = it }
        bar.bindTabTouchTextColor(tab)
        return true
    }

    /** 下一帧检查一次，分页动画结束时再检查一次。新指令或窗口切换会同时撤销两次检查。 */
    fun restoreAfterSwitch(animated: Boolean, checkFocus: () -> Unit) {
        cancelRestore()
        if (!canRestore) return
        val task = object : Runnable {
            var remaining = if (animated) 2 else 1
            override fun run() {
                if (restore !== this) return
                if (!canRestore) {
                    cancelRestore()
                    return
                }
                if (--remaining == 0) restore = null
                checkFocus()
            }
        }
        restore = task
        if (!bar.post(task)) task.remaining--
        if (animated && !bar.postDelayed(task, TAB_DIRECT_SWITCH_TOTAL_DURATION_MS + 32L)) task.remaining--
        if (task.remaining == 0) restore = null
    }
}

private fun TabLayout.startNavigation(): TabNavigation {
    (getTag(R.id.tag_tab_auto_switch_state) as? TabNavigation)?.release()
    return TabNavigation(this).also { setTag(R.id.tag_tab_auto_switch_state, it) }
}

fun TabLayout.enableTouchNavigation(
    viewPager: ViewPager2,
    tabFocusable: Boolean = true,
    smoothScrollOnSelection: Boolean = true,
    onNavigateDown: (() -> Boolean)? = null,
    onNavigateUp: (() -> Boolean)? = null,
    onNavigateLeft: (() -> Boolean)? = null,
    onNavigateRight: (() -> Boolean)? = null,
    onTabReselected: ((index: Int) -> Unit)? = null,
    autoSwitchOnFocus: Boolean = false
) {
    viewPager.isUserInputEnabled = true
    val state = startNavigation()
    // 立即装一遍（tab 已填充时生效）+ post 补装（mediator 异步填充）+ layout 时重装：
    // mediator 在数据集变化（如分类页设置改动后 refreshVisibleCategories → notifyDataSetChanged）
    // 会 removeAllTabs+addTab 重建 TabView（tabViewPool 还会复用旧实例），单次绑定会丢/错位
    fun install() {
        installTabNavigation(
            state = state,
            viewPager = viewPager,
            tabFocusable = tabFocusable,
            smoothScrollOnSelection = smoothScrollOnSelection,
            onNavigateDown = onNavigateDown,
            onNavigateUp = onNavigateUp,
            onNavigateLeft = onNavigateLeft,
            onNavigateRight = onNavigateRight,
            onTabReselected = onTabReselected,
            onAutoSwitchFocused = if (autoSwitchOnFocus) {
                { index ->
                    if (FocusAutoSwitch.enabled()) {
                        val token = ++state.autoSwitchToken
                        val strip = getChildAt(0) as? ViewGroup
                        val focused = strip?.getChildAt(index)
                        if (focused != null) state.pending.schedule(focused) {
                            if (token != state.autoSwitchToken) return@schedule
                            val tabStrip = getChildAt(0) as? ViewGroup ?: return@schedule
                            if (tabStrip.getChildAt(index) !== focused) return@schedule
                            if (viewPager.currentItem != index) {
                                try {
                                    state.suppressFocusLostCancel = true
                                    viewPager.setCurrentItemFromTab(
                                        item = index,
                                        smoothScroll = smoothScrollOnSelection
                                    )
                                } finally {
                                    state.suppressFocusLostCancel = false
                                }
                                keepSelectedTabFocused(
                                    state = state,
                                    tabStrip = tabStrip,
                                    index = index,
                                    viewPager = viewPager,
                                    shouldStillKeepFocus = {
                                        token == state.autoSwitchToken && hasWindowFocus()
                                    }
                                )
                            }
                        }
                    }
                }
            } else null,
            onAutoSwitchFocusLost = if (autoSwitchOnFocus) {
                {
                    if (!state.suppressFocusLostCancel) {
                        state.cancelSwitch()
                    }
                }
            } else null
        )
    }
    install()
    state.postInstall(::install)
    val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> install() }
    state.layoutChangeListener = listener
    addOnLayoutChangeListener(listener)
    reapplyTextColorOnSelectionChange()
}

/**
 * 为 tabStrip 内每个 TabView 装按键/点击/焦点行为（幂等，可重复调用）。
 * index 一律经 indexOfChild 动态求取，不闭包捕获：tab 重建复用旧 TabView 时，
 * 捕获的 index 会让复用实例带着旧位置的监听（边缘判断/OK 切页索引全错）。
 */
private fun TabLayout.installTabNavigation(
    state: TabNavigation,
    viewPager: ViewPager2,
    tabFocusable: Boolean,
    smoothScrollOnSelection: Boolean,
    onNavigateDown: (() -> Boolean)?,
    onNavigateUp: (() -> Boolean)?,
    onNavigateLeft: (() -> Boolean)?,
    onNavigateRight: (() -> Boolean)?,
    onTabReselected: ((index: Int) -> Unit)?,
    onAutoSwitchFocused: ((index: Int) -> Unit)? = null,
    onAutoSwitchFocusLost: (() -> Unit)? = null
) {
    val tabStrip = getChildAt(0) as? ViewGroup ?: return
    if (tabStrip.childCount == 0) return
    for (childIndex in 0 until tabStrip.childCount) {
        val tabView = tabStrip.getChildAt(childIndex)
        if (!state.prepare(tabView, tabFocusable)) continue
        if (!tabFocusable) continue
        bindTabFocusTextColor(
            tabView = tabView,
            revealOnFocus = true,
            onFocused = onAutoSwitchFocused,
            onFocusLost = onAutoSwitchFocusLost
        )
        tabView.setOnKeyListener { v, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val index = tabStrip.indexOfChild(v)
            if (index < 0) return@setOnKeyListener false
            if (keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER ||
                keyCode == KeyEvent.KEYCODE_ENTER
            ) state.cancelRestore()
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    // 长按产生的重复事件不能把一次回顶变成紧接着的刷新。
                    if (event.repeatCount > 0) return@setOnKeyListener true
                    state.cancelSwitch()
                    if (viewPager.currentItem != index) {
                        viewPager.setCurrentItemFromTab(
                            item = index,
                            smoothScroll = smoothScrollOnSelection
                        )
                    } else {
                        onTabReselected?.invoke(index)
                    }
                    keepSelectedTabFocused(state, tabStrip, index, viewPager)
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    // 无回调时返回 false 走框架默认（历史行为）；
                    // 复杂布局下默认导航会越层乱飞，调用方应显式传入落点
                    val result = navigateUpFromTab(onNavigateUp)
                    AppLog.d("TabNav", "DPAD_UP tab[$index] result=$result")
                    result
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    val result = onNavigateDown?.invoke() ?: focusViewPagerContent(viewPager)
                    AppLog.d("TabNav", "DPAD_DOWN tab[$index] result=$result")
                    result
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (index == 0) {
                        val r = onNavigateLeft?.invoke() ?: false
                        AppLog.d("TabNav", "DPAD_LEFT tab[0] edge->leftArea=$r hasCb=${onNavigateLeft != null}")
                        true
                    } else {
                        // 中间 tab 显式步进，不放行 FocusFinder：scrollable 模式下
                        // 屏外 TabView 仍是 VISIBLE 焦点候选，几何搜索可能把焦点
                        // 送进屏外或 tab 行外的不可预期位置（表现为焦点“丢失”）
                        stepTabFocus(tabStrip, index - 1)
                    }
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (index == tabStrip.childCount - 1) {
                        val r = onNavigateRight?.invoke() ?: false
                        AppLog.d("TabNav", "DPAD_RIGHT tab[last] edge->right=$r hasCb=${onNavigateRight != null}")
                        true
                    } else {
                        stepTabFocus(tabStrip, index + 1)
                    }
                }
                else -> false
            }
        }
        tabView.setOnClickListener { v ->
            val index = tabStrip.indexOfChild(v)
            if (index < 0 || !state.isCurrent) return@setOnClickListener
            state.cancelRestore()
            state.cancelSwitch()
            if (viewPager.currentItem != index) {
                viewPager.setCurrentItemFromTab(
                    item = index,
                    smoothScroll = smoothScrollOnSelection
                )
            } else {
                onTabReselected?.invoke(index)
            }
            keepSelectedTabFocused(state, tabStrip, index, viewPager)
        }
    }
}

/**
 * 中间 tab 左右键显式步进到相邻 tab。目标 requestFocus 失败（异常状态）时
 * 返回 false 保留系统兜底；成功时滚动跟随由 revealTabInViewport 负责。
 */
private fun stepTabFocus(tabStrip: ViewGroup, targetIndex: Int): Boolean {
    val target = tabStrip.getChildAt(targetIndex) ?: return false
    if (!target.isFocusable) return false
    return target.requestFocus()
}

/**
 * 焦点落到 tab 时把它即时滚进 TabLayout 视口：scrollable 模式下 material 只在
 * “选中”时滚动 tab 栏，屏外 tab 获焦后无任何滚随逻辑，高亮停在屏外=用户感知
 * “焦点丢失”（分类区第 9 个 tab 起丢焦的根因之一）。已完全可见时是 no-op。
 */
private fun revealTabInViewport(tabView: View) {
    if (!tabView.isShown || tabView.width <= 0) return
    tabView.requestRectangleOnScreen(Rect(0, 0, tabView.width, tabView.height), true)
}

fun TabLayout.enableTouchNavigation(
    viewPager: ViewPager,
    tabFocusable: Boolean = true,
    smoothScrollOnSelection: Boolean = true,
    onNavigateDown: (() -> Boolean)? = null,
    onNavigateLeft: (() -> Boolean)? = null,
    onNavigateRight: (() -> Boolean)? = null
) {
    val state = startNavigation()
    state.postInstall {
        val tabStrip = getChildAt(0) as? ViewGroup ?: return@postInstall
        for (index in 0 until tabStrip.childCount) {
            val tabView = tabStrip.getChildAt(index)
            if (!state.prepare(tabView, tabFocusable)) continue
            if (tabFocusable) {
                bindTabFocusTextColor(tabView)
                tabView.setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        when (keyCode) {
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                                if (viewPager.currentItem != index) {
                                    viewPager.setCurrentItem(index, smoothScrollOnSelection)
                                } else {
                                    getTabAt(index)?.select()
                                }
                                true
                            }
                            KeyEvent.KEYCODE_DPAD_DOWN -> {
                                val result = if (onNavigateDown != null) {
                                    onNavigateDown.invoke()
                                } else {
                                    focusViewPagerContent(viewPager)
                                }
                                AppLog.d("TabNav", "DPAD_DOWN tab[$index] result=$result")
                                result
                            }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (index == 0) {
                                    consumeEdgeNavigation { onNavigateLeft?.invoke() }
                                } else {
                                    false
                                }
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (index == tabStrip.childCount - 1) {
                                    consumeEdgeNavigation { onNavigateRight?.invoke() }
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                }
            }
            tabView.setOnClickListener {
                if (!state.isCurrent) return@setOnClickListener
                if (viewPager.currentItem != index) {
                    viewPager.setCurrentItem(index, smoothScrollOnSelection)
                } else {
                    getTabAt(index)?.select()
                }
            }
        }
        reapplyTextColorOnSelectionChange()
    }
}

/**
 * 无 ViewPager 场景（如弹窗内单列表按 tab 切数据源）的轻量 tab 导航：
 * 每个 tab 独立背景实例防串台、焦点/触摸文字提亮、DPAD 上下边界交给业务接管；
 * 选中切换走 TabLayout 默认点击/OK 键行为，业务在 OnTabSelectedListener 里换数据。
 */
fun TabLayout.enableDirectTabNavigation(
    onNavigateDown: (() -> Boolean)? = null,
    onNavigateUp: (() -> Boolean)? = null,
    onEdgeLeft: (() -> Boolean)? = null,
    onEdgeRight: (() -> Boolean)? = null,
    autoSwitchOnFocus: Boolean = false
) {
    val state = startNavigation()
    // 立即同步装一遍再 post 补装（幂等）：只 post 的话 addTab 到下一帧之间存在窗口期，
    // 此间按方向键会被 FocusFinder 几何搜索把焦点送到不可预期的位置
    fun installToTabStrip() {
        val tabStrip = getChildAt(0) as? ViewGroup ?: return
        if (tabStrip.childCount == 0) return
        for (index in 0 until tabStrip.childCount) {
            val tabView = tabStrip.getChildAt(index)
            // 触摸与遥控器共用。不要开启 focusableInTouchMode，否则第一次轻触只聚焦。
            if (!state.prepare(tabView, true)) continue
            // scrollable tab 栏超一屏时（UP 主合集多，tab 可达几十个）屏外 tab 仍在焦点候选里，
            // material 只在选中时才滚动：必须显式步进 + 获焦滚进视口，否则焦点跑出屏幕=丢焦
            bindTabFocusTextColor(
                tabView = tabView,
                revealOnFocus = true,
                onFocused = if (autoSwitchOnFocus) {
                    {
                        if (FocusAutoSwitch.enabled()) {
                            val token = ++state.autoSwitchToken
                            state.pending.schedule(tabView) {
                                if (token != state.autoSwitchToken) return@schedule
                                val liveIndex = tabStrip.indexOfChild(tabView)
                                if (liveIndex < 0 || selectedTabPosition == liveIndex) return@schedule
                                try {
                                    state.suppressFocusLostCancel = true
                                    getTabAt(liveIndex)?.select()
                                    if (state.canRestore && !tabView.hasFocus()) {
                                        tabView.requestFocus()
                                    }
                                } finally {
                                    state.suppressFocusLostCancel = false
                                }
                                state.restoreAfterSwitch(animated = false) {
                                    if (token == state.autoSwitchToken &&
                                        tabStrip.getChildAt(liveIndex) === tabView &&
                                        selectedTabPosition == liveIndex && tabView.isShown &&
                                        !tabView.hasFocus()
                                    ) {
                                        tabView.requestFocus()
                                    }
                                }
                            }
                        }
                    }
                } else null,
                onFocusLost = if (autoSwitchOnFocus) {
                    {
                        if (!state.suppressFocusLostCancel) {
                            state.cancelSwitch()
                        }
                    }
                } else null
            )
            // tab 宽度随文字自适应的前提：文字永远单行（material 默认 maxLines=2，长合集名会换行被固定高度裁切）
            findFirstTextView(tabView)?.setSingleLine(true)
            tabView.setOnKeyListener { v, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val liveIndex = tabStrip.indexOfChild(v)
                if (liveIndex < 0) return@setOnKeyListener false
                if (keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER
                ) state.cancelRestore()
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        state.cancelSwitch()
                        false // 交给 TabView 原生点击逻辑
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> onNavigateDown?.invoke() ?: false
                    KeyEvent.KEYCODE_DPAD_UP -> navigateUpFromTab(onNavigateUp)
                    // 首/末 tab 的越界左右键：回调接管去向；未提供回调则一律消费——
                    // 放行会被 FocusFinder 几何搜索把焦点送到关注按钮等不可预期的位置
                    KeyEvent.KEYCODE_DPAD_LEFT ->
                        if (liveIndex == 0) onEdgeLeft?.invoke() ?: true
                        else stepTabFocus(tabStrip, liveIndex - 1)
                    KeyEvent.KEYCODE_DPAD_RIGHT ->
                        if (liveIndex == tabStrip.childCount - 1) onEdgeRight?.invoke() ?: true
                        else stepTabFocus(tabStrip, liveIndex + 1)
                    else -> false
                }
            }
        }
        reapplyTextColorOnSelectionChange()
    }
    installToTabStrip()
    state.postInstall(::installToTabStrip)
}

fun TabLayout.focusSelectedTab(): Boolean {
    val selectedIndex = selectedTabPosition
    if (selectedIndex < 0) {
        return false
    }
    val tabStrip = getChildAt(0) as? ViewGroup ?: return false
    return tabStrip.getChildAt(selectedIndex)?.requestFocus() == true
}

fun TabLayout.focusNearestTabTo(anchorView: View?): Boolean {
    val tabStrip = getChildAt(0) as? ViewGroup ?: return false
    val candidates = (0 until tabStrip.childCount)
        .mapNotNull(tabStrip::getChildAt)
        .filter { it.visibility == View.VISIBLE && it.isFocusable }
    if (candidates.isEmpty()) {
        return false
    }
    return SpatialFocusNavigator.requestBestCandidate(
        anchorView = anchorView,
        candidates = candidates,
        direction = View.FOCUS_UP,
        fallback = {
            focusSelectedTab() || candidates.firstOrNull()?.requestFocus() == true
        }
    )
}

/**
 * 首/末 tab 的越界方向键一律消费：回调自行决定去向（如聚焦右侧排序按钮/左侧功能栏），
 * 未接管则焦点停在原 tab。此前未消费会放行 FocusFinder 几何搜索，把焦点送到
 * 下方列表卡片等不可预期的位置。
 */
private fun consumeEdgeNavigation(action: () -> Unit): Boolean {
    action()
    return true
}

/**
 * Android 9+ 长按 TabView 会弹系统 tooltip（白色气泡显示 tab 名），TV 上不需要。
 * 消费长按事件（返回 true）阻止系统走内部的 tooltip 弹出路径。
 */
private fun suppressLongPressTooltip(tabView: View) {
    tabView.setOnLongClickListener { true }
}

/**
 * material 1.12 的 TabView 会把 XML tabBackground 的同一个 Drawable 实例在所有 tab 间共享，
 * drawableStateChanged 互相覆盖状态，带 selector 的背景会串台（一个 tab 焦点 → 全部 tab 高亮）。
 * 这里给每个 tabView 各加载一份独立实例，焦点/按压状态互不影响；tabBackground 须保持透明。
 */
private fun TabLayout.applyTabBackground(tabView: View) {
    val backgroundId = if (isTvSection) R.drawable.tv_section_tab else R.drawable.tab_item_round_background
    tabView.background = ContextCompat.getDrawable(tabView.context, backgroundId)
}

private val TabLayout.isTvSection: Boolean
    get() = tag == TV_SECTION_HEADER || tag == TV_SECTION_TABS

/** 仅横屏首行上接全局导航；搜索结果、筛选等嵌套页签仍回到各自上方的控件。 */
private fun TabLayout.navigateUpFromTab(fallback: (() -> Boolean)?): Boolean {
    if (tag == TV_SECTION_HEADER) {
        val host = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<MainActivity>().firstOrNull()
        if (host?.focusSidebarCurrentTab() == true) return true
    }
    return fallback?.invoke() ?: false
}

/**
 * 焦点移入 tab 时文字提亮为选中色（白），避免默认灰字与焦点高亮色块融在一起难以辨认；
 * 失焦后按 tab 自身选中状态恢复（选中→选中色，未选中→默认灰）。
 * 颜色全部取自 tabTextColors（含 tabSelectedTextColor 合入后的 selected 态），不硬编码。
 * revealOnFocus=true 时获焦额外滚进视口（scrollable tab 栏超一屏的场景，见 revealTabInViewport）。
 */
private fun TabLayout.bindTabFocusTextColor(
    tabView: View,
    revealOnFocus: Boolean = false,
    onFocused: ((index: Int) -> Unit)? = null,
    onFocusLost: (() -> Unit)? = null
) {
    tabView.setOnFocusChangeListener { _, hasFocus ->
        applyTabTextColor(tabView, hasFocus)
        if (hasFocus && revealOnFocus) {
            revealTabInViewport(tabView)
        }
        if (hasFocus && onFocused != null) {
            // index 经 indexOfChild 动态求取（tab 重建复用旧 TabView 时捕获的 index 会错位）
            val index = (tabView.parent as? ViewGroup)?.indexOfChild(tabView) ?: -1
            if (index >= 0) onFocused(index)
        } else if (!hasFocus) {
            onFocusLost?.invoke()
        }
    }
    if (tabView.hasFocus()) {
        applyTabTextColor(tabView, true)
    }
}

/**
 * 触摸按压 tab 时同样提亮文字，避免灰字与按压高亮色块融在一起；
 * 抬起/取消后 post 恢复——此时 click 选中切换已完成，按最新焦点/选中状态取色。
 */
private fun TabLayout.bindTabTouchTextColor(tabView: View) {
    tabView.setOnTouchListener { _, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> applyTabTextColor(tabView, true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                post { applyTabTextColor(tabView, tabView.hasFocus()) }
        }
        false
    }
}

/**
 * tab 选中被程序切换（非焦点触发，如 ViewPager 滑动/setCurrentItem）时，
 * TabLayout 会按选中态重刷文字颜色，焦点 tab 的提亮可能被冲掉；选中变化后再校正一次。
 */
private fun TabLayout.reapplyTextColorOnSelectionChange() {
    // 幂等重装会反复进入这里（合集多的 UP 逐个追加 tab 时可达几十次），
    // 监听器只注册一次，否则每次选中 tab 会堆积几十个 post 回调
    if (getTag(R.id.tag_tab_selected_relabel_bound) == true) return
    setTag(R.id.tag_tab_selected_relabel_bound, true)
    addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
        override fun onTabSelected(tab: TabLayout.Tab) {
            post { refreshFocusedTabTextColor() }
        }

        override fun onTabUnselected(tab: TabLayout.Tab) = Unit
        override fun onTabReselected(tab: TabLayout.Tab) = Unit
    })
}

private fun TabLayout.refreshFocusedTabTextColor() {
    val tabStrip = getChildAt(0) as? ViewGroup ?: return
    for (index in 0 until tabStrip.childCount) {
        val tabView = tabStrip.getChildAt(index) ?: continue
        if (tabView.hasFocus()) {
            applyTabTextColor(tabView, true)
        }
    }
}

private fun TabLayout.applyTabTextColor(tabView: View, hasFocus: Boolean) {
    val textView = findFirstTextView(tabView)
    val colors = tabTextColors
    if (textView == null || colors == null) {
        return
    }
    if (isTvSection) {
        if (hasFocus) textView.setTextColor(ContextCompat.getColor(context, R.color.tv_section_ink))
        else textView.setTextColor(colors)
        return
    }
    val selectedColor = colors.getColorForState(
        intArrayOf(android.R.attr.state_selected),
        colors.defaultColor
    )
    textView.setTextColor(if (hasFocus || tabView.isSelected) selectedColor else colors.defaultColor)
}

private fun findFirstTextView(view: View): TextView? {
    if (view is TextView) {
        return view
    }
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) {
            findFirstTextView(view.getChildAt(index))?.let { return it }
        }
    }
    return null
}

private fun TabLayout.keepSelectedTabFocused(
    state: TabNavigation,
    tabStrip: ViewGroup,
    index: Int,
    viewPager: ViewPager2,
    shouldStillKeepFocus: (() -> Boolean)? = null
) {
    // 选中回调可以同步更换整个导航或把操作交给触屏。
    if (!state.canRestore) return
    val target = tabStrip.getChildAt(index) ?: return
    if (!target.isShown || !target.isFocusable) {
        return
    }
    target.requestFocus()
    state.restoreAfterSwitch(animated = true) {
        if (shouldStillKeepFocus?.invoke() != false && getChildAt(0) === tabStrip &&
            tabStrip.getChildAt(index) === target
        ) requestSelectedTabFocusIfNeeded(tabStrip, index, viewPager)
    }
}

private fun TabLayout.requestSelectedTabFocusIfNeeded(
    tabStrip: ViewGroup,
    index: Int,
    viewPager: ViewPager2
) {
    if (selectedTabPosition != index) {
        return
    }
    val target = tabStrip.getChildAt(index) ?: return
    if (!target.isShown || !target.isFocusable || target.hasFocus()) {
        return
    }
    val focused = rootView?.findFocus()
    if (
        focused == null ||
        !focused.isAttachedToWindow ||
        !focused.isShown ||
        isDescendantOf(focused, tabStrip) ||
        isDescendantOf(focused, viewPager)
    ) {
        target.requestFocus()
    }
}

private fun focusViewPagerContent(viewPager: ViewPager2): Boolean {
    val pagerRecycler = viewPager.getChildAt(0) as? RecyclerView ?: return false
    val currentPage = pagerRecycler.layoutManager?.findViewByPosition(viewPager.currentItem)
        ?: return tryFocusFirstFocusableDescendant(pagerRecycler) || pagerRecycler.requestFocus()
    return tryFocusFirstFocusableDescendant(currentPage) || currentPage.requestFocus()
}

private fun focusViewPagerContent(viewPager: ViewPager): Boolean {
    val scrollAnchor = viewPager.scrollX + viewPager.paddingLeft
    val currentView = (0 until viewPager.childCount)
        .map(viewPager::getChildAt)
        .firstOrNull { child ->
            child.visibility == View.VISIBLE &&
                child.width > 0 &&
                child.left <= scrollAnchor &&
                child.right >= scrollAnchor
        }
        ?: (0 until viewPager.childCount)
            .map(viewPager::getChildAt)
            .filter { it.visibility == View.VISIBLE && it.width > 0 }
            .minByOrNull { kotlin.math.abs(it.left - scrollAnchor) }
        ?: return tryFocusFirstFocusableDescendant(viewPager) || viewPager.requestFocus()
    return tryFocusFirstFocusableDescendant(currentView) || currentView.requestFocus()
}

private fun tryFocusFirstFocusableDescendant(view: View): Boolean {
    if (view is ViewGroup) {
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.isFocusable && child.visibility == View.VISIBLE) {
                if (child.requestFocus()) {
                    return true
                }
            }
            if (child is ViewGroup && child.visibility == View.VISIBLE) {
                if (tryFocusFirstFocusableDescendant(child)) {
                    return true
                }
            }
        }
    }
    return false
}

private fun isDescendantOf(view: View?, ancestor: View?): Boolean {
    var current = view
    while (current != null) {
        if (current === ancestor) {
            return true
        }
        current = current.parent as? View
    }
    return false
}

private fun ViewPager2.setCurrentItemFromTab(
    item: Int,
    smoothScroll: Boolean
) {
    val adapter = adapter
    if (adapter == null || adapter.itemCount <= 0) {
        setCurrentItem(item, smoothScroll)
        return
    }

    val targetItem = item.coerceIn(0, adapter.itemCount - 1)
    val pageDelta = targetItem - currentItem
    if (pageDelta == 0) {
        return
    }

    // 一律瞬切 + 平移滑入，不走 setCurrentItem(item, true)：
    // 其内部 LinearSmoothScroller 时长不可控（实测一页 ~800ms），且滚动启动瞬间
    // ScrollEventAdapter 会提前 dispatch onPageSelected → TabLayoutMediator 回写
    // setCurrentItem(true)，把任何自定义 recyclerView.smoothScrollBy(duration) 覆盖掉
    // （实测 60/240ms 自定义时长均在启动 7ms 后被替换成 ~810ms 默认慢滚动）。
    animateDirectTabSwitch(targetItem, pageDelta)
}

private fun ViewPager2.animateDirectTabSwitch(targetItem: Int, pageDelta: Int) {
    val pageSize = when (orientation) {
        ViewPager2.ORIENTATION_VERTICAL -> height - paddingTop - paddingBottom
        else -> width - paddingLeft - paddingRight
    }
    if (pageSize <= 0) {
        setCurrentItem(targetItem, false)
        return
    }

    animate().cancel()
    val direction = pageDelta.signForPager(this)
    val slideDistance = pageSize.toFloat()

    setCurrentItem(targetItem, false)

    val startTranslationX = if (orientation == ViewPager2.ORIENTATION_HORIZONTAL) slideDistance * direction else 0f
    val startTranslationY = if (orientation == ViewPager2.ORIENTATION_VERTICAL) slideDistance * direction else 0f
    translationX = startTranslationX
    translationY = startTranslationY

    animate()
        .setDuration(TAB_DIRECT_SWITCH_TOTAL_DURATION_MS)
        .translationX(0f)
        .translationY(0f)
        .start()
}

private fun Int.signForPager(viewPager: ViewPager2): Float {
    val sign = if (this >= 0) 1f else -1f
    return if (
        viewPager.orientation == ViewPager2.ORIENTATION_HORIZONTAL &&
        viewPager.layoutDirection == View.LAYOUT_DIRECTION_RTL
    ) {
        -sign
    } else {
        sign
    }
}
