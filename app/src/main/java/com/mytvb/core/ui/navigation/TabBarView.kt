package com.mytvb.core.ui.navigation

import android.content.Context
import android.graphics.PorterDuff
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.view.isVisible
import com.mytvb.R
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.core.ui.focus.SpatialFocusNavigator
import com.mytvb.core.ui.image.AvatarBadgeView
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.core.ui.view.PlayingEqualizerView

/** 横屏顶部导航与竖屏底栏共享原有的主页面索引和入口设置。 */
class TabBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val content = LayoutInflater.from(context).inflate(R.layout.view_tab_bar, this, false)
    internal val top = content as? TvTopNavigation
    private val imageAvatar = content.findViewById<AvatarBadgeView>(R.id.image_avatar)
    private val ivRadioPlaying = content.findViewById<PlayingEqualizerView>(R.id.iv_radio_playing)
    private val bottomIds = intArrayOf(
        R.id.button_home, R.id.button_category, R.id.button_dynamic, R.id.button_live,
        R.id.button_cctv_live, R.id.button_cctv_vod, R.id.button_radio, R.id.button_hongguo,
        R.id.button_me, R.id.button_search
    )
    private val bottom = if (top == null) bottomIds.map { content.findViewById<AppCompatImageView>(it) }
        else emptyList()
    private val visible = BooleanArray(bottomIds.size) { it in listOf(0, 2, 9) }
    private var currentSelectedIndex = -1
    private var listener: OnTabClickListener? = null
    private var radioPlaying = false
    private var lastFocusedButton: Int? = null
    private val bottomSwitch = FocusAutoSwitch.Pending()

    init {
        addView(content)
        clipChildren = false
        ivRadioPlaying.setBarColor(context.getColor(R.color.colorAccent))
        if (top == null) bindBottomBar()
    }

    private fun bindBottomBar() {
        fun View.bottomKeys(index: Int? = null) {
            setOnKeyListener { _, code, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (index != null) {
                        listener?.onTabNavigateRight(index) == true
                    } else listener?.onSideButtonNavigateRight() == true
                    KeyEvent.KEYCODE_DPAD_DOWN -> true
                    else -> false
                }
            }
        }
        bottom.forEachIndexed { index, button ->
            visible[index] = button.isVisible
            applyColor(button, false)
            button.setOnClickListener { selectTab(index) }
            button.bottomKeys(index)
            button.setOnFocusChangeListener { _, focused ->
                bottomSwitch.cancel(button)
                if (!focused) return@setOnFocusChangeListener
                val previous = lastFocusedButton
                lastFocusedButton = index
                if (previous == null || index == 4 || index == currentSelectedIndex ||
                    !FocusAutoSwitch.enabled()) return@setOnFocusChangeListener
                bottomSwitch.schedule(button) {
                    if (index != currentSelectedIndex) selectTab(index, true)
                }
            }
        }
        content.findViewById<View>(R.id.button_setting).apply {
            setOnClickListener { listener?.onSettingClick() }
            bottomKeys()
        }
        imageAvatar.setOnClickListener { listener?.onAvatarClick() }
        imageAvatar.bottomKeys()
    }

    private fun applyColor(view: AppCompatImageView, selected: Boolean) {
        val value = TypedValue()
        context.theme.resolveAttribute(if (selected) R.attr.tabBarSelected else R.attr.tabBarNormal, value, true)
        view.setColorFilter(value.data, PorterDuff.Mode.SRC_IN)
        view.isSelected = selected
    }

    fun setOnTabClickListener(listener: OnTabClickListener) {
        this.listener = listener
    }

    fun selectTab(index: Int, fromAutoSwitch: Boolean = false) {
        bottomSwitch.cancel()
        if (!visible.getOrElse(index) { false }) return
        val reselected = currentSelectedIndex == index
        if (!reselected) restoreTabHighlight(index)
        when {
            index == 9 -> listener?.onSearchClick(focusSearchInput = !fromAutoSwitch)
            reselected -> listener?.onTabReselected(index)
            else -> listener?.onTabSelected(index)
        }
    }

    fun getCurrentSelectedIndex(): Int = currentSelectedIndex

    fun restoreTabHighlight(index: Int) {
        if (index !in visible.indices) return
        bottom.getOrNull(currentSelectedIndex)?.let { applyColor(it, false) }
        currentSelectedIndex = index
        bottom.getOrNull(index)?.let { button ->
            applyColor(button, true)
            button.post {
                button.requestRectangleOnScreen(android.graphics.Rect(0, 0, button.width, button.height), false)
            }
        }
    }

    private fun showEntry(index: Int, show: Boolean) {
        visible[index] = show
        bottom.getOrNull(index)?.isVisible = show
        if (index == 6) setRadioPlaying(radioPlaying)
        top?.setEntryVisible(index, show)
    }

    fun setCategoryButtonVisible(visible: Boolean) = showEntry(1, visible)
    fun isCategoryButtonVisible() = visible[1]
    fun setLiveButtonVisible(visible: Boolean) = showEntry(3, visible)
    fun isLiveButtonVisible() = visible[3]
    fun setCctvLiveButtonVisible(visible: Boolean) = showEntry(4, visible)
    fun isCctvLiveButtonVisible() = visible[4]
    fun setCctvVodButtonVisible(visible: Boolean) = showEntry(5, visible)
    fun isCctvVodButtonVisible() = visible[5]
    fun setRadioButtonVisible(visible: Boolean) = showEntry(6, visible)
    fun isRadioButtonVisible() = visible[6]
    fun setHongguoButtonVisible(visible: Boolean) = showEntry(7, visible)
    fun isHongguoButtonVisible() = visible[7]
    fun setMeButtonVisible(visible: Boolean) = showEntry(8, visible)
    fun isMeButtonVisible() = visible[8]

    fun setRadioPlaying(playing: Boolean) {
        radioPlaying = playing
        ivRadioPlaying.isVisible = playing && isRadioButtonVisible()
        ivRadioPlaying.setPlaying(ivRadioPlaying.isVisible)
    }

    fun setAvatarUrl(avatarUrl: String?) {
        if (avatarUrl.isNullOrBlank()) {
            ImageLoader.clear(imageAvatar)
            ImageLoader.loadDrawableRes(imageAvatar, R.drawable.default_avatar, circleCrop = true)
        } else {
            ImageLoader.loadCircle(imageAvatar, avatarUrl, R.drawable.default_avatar, R.drawable.default_avatar)
        }
    }

    fun setAvatarBadge(officialVerifyType: Int, vipStatus: Int = 0, vipType: Int = 0, vipAvatarSubscript: Int = 0) {
        imageAvatar.setBadge(officialVerifyType, vipStatus, vipType, vipAvatarSubscript)
    }

    fun focusCurrentTab() = top?.focusCurrent() ?: (bottom.getOrNull(currentSelectedIndex)?.requestFocus() == true)
    fun focusHomeTab() = top?.focusHome() ?: bottom.first().requestFocus()
    fun isHomeTabFocused() = top?.homeHasFocus() ?: bottom.first().isFocused
    fun isHomeTabSelected() = currentSelectedIndex == 0

    fun focusNearestButtonTo(anchorView: View?): Boolean {
        if (top != null) return top.focusCurrent()
        val candidates = (bottom + imageAvatar + content.findViewById<View>(R.id.button_setting))
            .filter { it.isVisible && it.isFocusable }
        return SpatialFocusNavigator.requestBestCandidate(
            anchorView, candidates, View.FOCUS_LEFT, fallback = { focusCurrentTab() }
        )
    }

    interface OnTabClickListener {
        fun onTabSelected(index: Int)
        fun onTabReselected(index: Int)
        fun onTabNavigateRight(index: Int): Boolean
        fun onSideButtonNavigateRight(): Boolean
        fun onSearchClick(focusSearchInput: Boolean = true)
        fun onSettingClick()
        fun onAvatarClick()
    }
}
