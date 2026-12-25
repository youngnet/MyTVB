package com.mytvb.feature.settings

import com.mytvb.core.ui.video.resolveThemedTextColor

import com.mytvb.core.common.format.NumberUtils
import android.app.Activity
import android.content.Intent
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.mytvb.core.ui.base.AppToast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.common.media.VideoCodecSupport
import com.mytvb.core.common.update.ApkUpdater
import com.mytvb.core.common.update.UpdateStorage
import com.mytvb.databinding.FragmentSettingsBinding
import com.mytvb.feature.cast.NvaCastController
import com.mytvb.feature.cast.NvaDevice
import com.mytvb.feature.category.CategoryTabPrefs
import com.mytvb.feature.category.CategoryTabsDialog
import com.mytvb.feature.home.FeedSourceSetting
import com.mytvb.feature.home.HomeTabPrefs
import com.mytvb.feature.home.HomeTabsDialog
import com.mytvb.model.SettingModel
import com.mytvb.ui.adapter.SettingAdapter
import com.mytvb.ui.adapter.SettingRow
import com.mytvb.ui.adapter.SettingSelectionDialogAdapter
import com.mytvb.core.ui.base.BaseFragment
import com.mytvb.core.ui.base.OnBackPressedHandler
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.ui.widget.NonFocusableScrollView
import com.mytvb.core.ui.base.UiCardSize
import com.mytvb.core.ui.base.UiOrientation
import com.mytvb.core.ui.base.UiTextScale
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.ui.base.isPortraitScreen
import com.mytvb.core.ui.decoration.LinearSpacingItemDecoration
import com.mytvb.core.ui.decoration.SettingGroupSpacingDecoration
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.cache.FileCacheManager
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.core.ui.navigation.navigateBackFromUi
import com.mytvb.feature.player.PlayerInstancePool
import com.mytvb.feature.player.VideoPlayerViewModel
import com.mytvb.feature.player.cache.PlayerMediaCache
import com.mytvb.feature.player.controlbar.ControlBarButton
import com.mytvb.feature.player.controlbar.ControlBarOrderManageDialog
import com.mytvb.feature.player.controlbar.ControlBarOrderStore
import com.mytvb.feature.player.controlbar.PlayerWakeFocusStore
import com.mytvb.feature.player.settings.AudioBalanceSettings
import com.mytvb.feature.player.shortcut.PlayerShortcutStore
import com.mytvb.feature.player.shortcut.ShortcutManageDialog
import com.mytvb.feature.player.speed.PlaybackSpeedPolicy
import com.mytvb.feature.player.sponsor.SponsorBlockRepository
import com.mytvb.feature.player.sponsor.SponsorCategoryPrefs
import com.mytvb.feature.player.sponsor.SponsorConfigServer
import com.mytvb.core.common.util.QrCodeUtils
import com.mytvb.feature.player.view.MyPlayerSettingView
import com.mytvb.core.common.ext.normalizeDanmakuSmartFilterValue
import com.mytvb.core.common.ext.localizedSettingLabel
import com.mytvb.network.cookie.CookieManager
import com.mytvb.ui.activity.MainActivity
import com.mytvb.ui.activity.GaiaVgateActivity
import com.mytvb.ui.dialog.UpdateFlowDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import com.mytvb.core.ui.base.DialogWindowFit

@Suppress("SpellCheckingInspection")
class SettingsFragment : BaseFragment<FragmentSettingsBinding>(), OnBackPressedHandler {

    companion object {
        fun newInstance() = SettingsFragment()

        private val AUDIO_BALANCE_OPTIONS = arrayOf("关", "低", "中", "高")

        /**
         * 主题存储值数组（历史落盘格式为中文字面量，toLegacyTheme/toThemeName 依赖）。
         * 不放 arrays.xml：资源数组会随语言目录被翻译，破坏存储格式。
         */
        private val THEME_OPTIONS = arrayOf("黑色", "白色", "经典主题", "粉色", "蓝色", "紫色", "红色")
        private val DM_SMART_FILTER_OPTIONS = arrayOf("关", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10")

        /**
         * 青少年模式-单次观看时长/休息时长选项：0=不限制，1 分钟为测试用，之后步进 10 分钟，最长 120 分钟。
         * 1 分钟仅供功能自测，正式使用从 10 分钟起。
         */
        private val TEEN_TIME_OPTIONS = arrayOf("0", "1") + (10..120 step 10).map { it.toString() }

        // 默认首页：推荐/热门/历史/稍后观看/番剧/影视/收藏为首页页签（位置按用户当前页签
        // 顺序动态解析，在本页签被隐藏时回退第一个可见页签）；「动态」「广播」「红果」「CCTV直播」
        // 是主 tab 特例（MainActivity resolveDefaultMainTabIndex 按标签解析），issue#162
        // 反馈后加回/新增（v2.1.35 曾误删动态）；广播/红果/CCTV直播入口开关关闭时启动回退推荐页
        private val HOME_START_PAGE_OPTIONS = arrayOf("推荐", "热门", "历史", "稍后观看", "番剧", "影视", "收藏", "动态", "电视直播", "广播", "红果")

        // 旧整型键 defaultStartPage 的索引语义（v2.1.35 前的五项数组），迁移时先还原成标签
        private val LEGACY_START_PAGE_LABELS = arrayOf("推荐", "热门", "番剧", "影视", "动态")

        /** 界面语言选项：tag 空串=跟随系统；语言名固定显示各自语言原文（业界惯例，不随 UI 语言翻译）。 */
        private val UI_LANGUAGE_TAGS = arrayOf("", "zh-CN", "zh-TW", "en")
        private val UI_LANGUAGE_NAMES = arrayOf("简体中文", "繁體中文（台灣）", "English")
    }

    private lateinit var catalog: SettingsCatalog
    private val appSettings: AppSettingsDataStore by inject()
    private val cookieManager: CookieManager by inject()
    private val appEventHub: com.mytvb.event.AppEventHub by inject()

    private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)

    private sealed interface UpdateCheckState {
        data object Idle : UpdateCheckState
        data object Checking : UpdateCheckState
        data class Latest(val latestVersion: String) : UpdateCheckState
        data class UpdateAvailable(val latestVersion: String) : UpdateCheckState
        data class Error(val message: String) : UpdateCheckState
    }

    private lateinit var adapter: SettingAdapter
    private var currentCategory = -1
    private var categorySwitchVersion = 0
    /** 列表数据版本：每次 setData 递增；[settledListVersion] 在 diff 落地后追上（issue#163）。 */
    private var listVersion = 0
    private var settledListVersion = 0
    /** diff 未落地期间收到的「聚焦首条」请求，落地后再执行（issue#163）。 */
    private var pendingFocusAfterLanding = false
    private var shouldRequestInitialCategoryFocus = false

    private val gaiaVgateLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val gaiaVtoken = result.data?.getStringExtra(GaiaVgateActivity.EXTRA_GAIA_VTOKEN)
            if (!gaiaVtoken.isNullOrBlank()) {
                onGaiaVgateResult(gaiaVtoken)
            }
        }
    }

    override fun getViewBinding(inflater: LayoutInflater, container: ViewGroup?): FragmentSettingsBinding {
        return FragmentSettingsBinding.inflate(inflater, container, false)
    }

    override fun initView() {
        binding.tvTitle.text = getString(R.string.setting)
        binding.buttonBack.setOnClickListener {
            navigateBackFromUi()
        }
        initSettings()
        setupRecyclerView()
        setupCategoryButtons()
    }

    override fun initData() {
        currentCategory = -1
        shouldRequestInitialCategoryFocus = true
        showCategory(CATEGORY_QUICK)
        requestInitialCategoryFocus()
    }

    override fun onResume() {
        super.onResume()
        requestInitialCategoryFocus()
        updateRiskControlStatus()
        // 更新弹窗内也能切保存位置（issue#129），回设置页时把显示值同步成本次落盘值
        applyStored(KEY_UPDATE_SAVE_LOCATION)
        refreshItem(KEY_UPDATE_SAVE_LOCATION)
    }

    /** Fragment 内便捷入口：localizedSettingLabel 是 Context 扩展。 */
    private fun labelOf(stored: String): String =
        requireContext().localizedSettingLabel(stored)

    private fun initSettings() {
        catalog = SettingsCatalog(
            requireContext(), shortcutCountLabel(), currentLanguageDisplay(),
            controlBarOrderLabel(), wakeFocusLabel(), buildWindowMetricsValue()
        )
        restoreSavedSettings()
        updateCacheSizeAsync()
        updateCodecSupportAsync()
    }

    /**
     * 诊断用数值：App 实际窗口尺寸 + 生效渲染倍率（钉死的 density）+ 设计倍率 + 用户缩放档。
     * 校验关系：渲染倍率应等于「设计 × 缩放」。不一致（如渲染 3.00 而设计 2.00、缩放 100%）
     * 即说明密度被系统重置且未被守卫补钉——电视上排查尺寸异常（弹窗被裁、UI 放大/缩小）
     * 时先看这里，无需抓日志。
     */
    private fun buildWindowMetricsValue(): String {
        val dm = resources.displayMetrics
        val design = UiScale.designScale(dm.widthPixels, dm.heightPixels)
        val percent = Math.round(UiScale.scale() * 100f)
        return getString(
            R.string.window_metrics_format,
            dm.widthPixels, dm.heightPixels, dm.density, design, percent
        )
    }

    /** 分组数据平铺为列表行：每组先出组头，再按组内位置标记条目的框内拼接 slot。 */
    private fun buildRows(groups: List<SettingGroup>): List<SettingRow> {
        val rows = mutableListOf<SettingRow>()
        groups.forEach { group ->
            rows += SettingRow.Header(getString(group.titleRes))
            group.items.forEachIndexed { index, item ->
                val slot = when {
                    group.items.size == 1 -> SettingAdapter.SLOT_SINGLE
                    index == 0 -> SettingAdapter.SLOT_FIRST
                    index == group.items.lastIndex -> SettingAdapter.SLOT_LAST
                    else -> SettingAdapter.SLOT_MIDDLE
                }
                rows += SettingRow.Item(item, slot)
            }
        }
        return rows
    }

    private fun itemOf(key: String): SettingModel? = catalog.items[key]

    /** 当前展示列表中该条目的平铺下标（组头占位），仅当条目属于当前分类时有值。 */
    private fun currentRowIndexOf(key: String): Int {
        adapter.currentList.forEachIndexed { index, row ->
            if (row is SettingRow.Item && row.model.key == key) return index
        }
        return -1
    }

    private fun refreshItem(key: String) {
        // initSettings（恢复落盘值）先于 setupRecyclerView 执行，adapter 未就绪时只改数据不刷 UI
        if (!this::adapter.isInitialized) return
        val index = currentRowIndexOf(key)
        if (index >= 0) {
            // issue#191 定位打点：异步回包 notifyItemChanged 与长按焦点移动撞车的时序对齐
            AppLog.d("SettingsFocus") { "refreshItem key=$key index=$index focused=${describeFocusedView()}" }
            adapter.notifyItemChanged(index)
        }
    }

    /** 焦点 view 简述（类名#资源名），issue#191 打点用；id 为 NO_ID 或资源名不可得时降级。 */
    private fun describeFocusedView(): String {
        val focus = activity?.currentFocus ?: return "null"
        val name = if (focus.id != View.NO_ID) {
            runCatching { focus.resources.getResourceEntryName(focus.id) }.getOrNull() ?: "unknown"
        } else "noId"
        return "${focus.javaClass.simpleName}#$name"
    }

    private fun updateInfo(key: String, info: String) {
        itemOf(key)?.info = info
        refreshItem(key)
    }

    /** 写入存储值并同步刷新本地化显示。 */
    private fun updateStored(key: String, stored: String) {
        itemOf(key)?.let { it.value = stored; it.info = labelOf(stored) }
        refreshItem(key)
    }

    /** 仅赋值（不触发 UI 刷新），恢复落盘值时用。 */
    private fun setStored(key: String, stored: String) {
        itemOf(key)?.let { it.value = stored; it.info = labelOf(stored) }
    }

    private fun applyStored(key: String) {
        appSettings.getCachedString(key)?.let {
            // 字号存储值可能是旧版 30~100 逐档值，归一到当前 30~60 步进 2 档位再显示
            val normalized = if (key == KEY_DM_TEXT_SIZE) {
                MyPlayerSettingView.coerceDmTextSize(it.toIntOrNull() ?: 40).toString()
            } else {
                it
            }
            setStored(key, normalized)
        }
    }

    private fun toggle(
        key: String,
        persist: (String) -> Unit = { appSettings.putStringBlocking(key, it) }
    ) {
        val setting = itemOf(key) ?: return
        val newValue = if (setting.value == "开") "关" else "开"
        updateStored(key, newValue)
        persist(newValue)
        AppToast.show(requireContext(), getString(R.string.toast_setting_value_format, setting.title, labelOf(newValue)))
    }

    private fun setupRecyclerView() {
        adapter = SettingAdapter { position, item ->
            onSettingItemClick(position, item)
        }
        val layoutManager = createExtraSpaceLayoutManager(
            resources.getDimensionPixelSize(R.dimen.px200)
        ) { categoryButtonOf(currentCategory) }
        binding.recyclerViewSetting.layoutManager = layoutManager
        binding.recyclerViewSetting.adapter = adapter
        binding.recyclerViewSetting.itemAnimator = null
        // issue#191 定位打点：列表行 detach 时若焦点还在行内，即为「焦点真空→系统盲找」的源头实录
        binding.recyclerViewSetting.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(child: View) {}
                override fun onChildViewDetachedFromWindow(child: View) {
                    if (child.hasFocus() || child.findFocus() != null) {
                        AppLog.d("SettingsFocus") {
                            "detachWithFocus pos=${binding.recyclerViewSetting.getChildAdapterPosition(child)}"
                        }
                    }
                }
            }
        )
        // 组内条目间距 0 拼接为一框，组间距由组头行上方提供
        binding.recyclerViewSetting.addItemDecoration(
            SettingGroupSpacingDecoration(resources.getDimensionPixelSize(R.dimen.px20)) { position ->
                adapter.currentList.getOrNull(position) is SettingRow.Header
            }
        )
    }

    private fun setupCategoryButtons() {
        binding.buttonSettingQuick.setOnClickListener { showCategory(CATEGORY_QUICK) }
        binding.buttonSettingCommon.setOnClickListener { showCategory(CATEGORY_COMMON) }
        binding.buttonSettingDisplay.setOnClickListener { showCategory(CATEGORY_DISPLAY) }
        binding.buttonSettingPlay.setOnClickListener { showCategory(CATEGORY_PLAY) }
        binding.buttonSettingPlayerUi.setOnClickListener { showCategory(CATEGORY_PLAYER_UI) }
        binding.buttonSettingDm.setOnClickListener { showCategory(CATEGORY_DM) }
        binding.buttonSettingTv.setOnClickListener { showCategory(CATEGORY_TV) }
        binding.buttonSettingTeen.setOnClickListener { showCategory(CATEGORY_TEEN) }
        binding.buttonSettingAbout.setOnClickListener { showCategory(CATEGORY_ABOUT) }
        // 左列分类按钮按右键（竖屏顶栏横排时按↓）：焦点进入设置列表首条
        val isPortrait = resources.isPortraitScreen()
        (CATEGORY_QUICK..CATEGORY_ABOUT).forEach { category ->
            categoryButtonOf(category).setOnKeyListener { _, keyCode, event ->
                val triggerKey = if (isPortrait) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
                keyCode == triggerKey &&
                    event.action == KeyEvent.ACTION_DOWN &&
                    focusFirstSettingItem()
            }
            // 「焦点自动切换」（issue#161）：焦点移到左侧分类上停留即切右侧列表。
            // 失焦（含 RIGHT 进右侧）时作废挂起，避免切页追着已离开的焦点跑
            categoryButtonOf(category).setOnFocusChangeListener { _, hasFocus ->
                if (!hasFocus) {
                    categoryAutoSwitchToken++
                    return@setOnFocusChangeListener
                }
                if (!FocusAutoSwitch.enabled(appSettings)) return@setOnFocusChangeListener
                if (category == currentCategory) return@setOnFocusChangeListener
                val token = ++categoryAutoSwitchToken
                view?.postDelayed({
                    if (token != categoryAutoSwitchToken) return@postDelayed
                    if (!isAdded) return@postDelayed
                    // 只切分类，不把焦点拽到右侧（issue#163）：焦点留在左侧分类按钮上，
                    // 与侧栏按钮/首页页签两个入口一致（切页后焦点仍在入口，按右键再进内容区）。
                    // 抢焦点会让正在用 UP/DOWN 浏览分类的用户焦点被拽走——体感是「上下移动
                    // 焦点自动跳走」「右键无法再进右侧」，连续切换还带出画面抖动
                    showCategory(category)
                }, FocusAutoSwitch.DWELL_DELAY_MS)
            }
        }
    }

    /** 「焦点自动切换」分类按钮防抖 token：新焦点事件/失焦时递增作废挂起。 */
    private var categoryAutoSwitchToken = 0

    /** 分类下标 → 左侧分类按钮（列表只有这一组按钮，顺序与分类一一对应）。 */
    private fun categoryButtonOf(category: Int): View = when (category) {
        CATEGORY_QUICK -> binding.buttonSettingQuick
        CATEGORY_COMMON -> binding.buttonSettingCommon
        CATEGORY_DISPLAY -> binding.buttonSettingDisplay
        CATEGORY_PLAY -> binding.buttonSettingPlay
        CATEGORY_PLAYER_UI -> binding.buttonSettingPlayerUi
        CATEGORY_DM -> binding.buttonSettingDm
        CATEGORY_TV -> binding.buttonSettingTv
        CATEGORY_TEEN -> binding.buttonSettingTeen
        else -> binding.buttonSettingAbout
    }

    /** 把焦点送到右侧列表首条（跳过组头）；列表未布局完成时等下一帧再聚焦。 */
    private fun focusFirstSettingItem(): Boolean {
        val recyclerView = binding.recyclerViewSetting
        val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return false
        // 新分类的 diff 还没落地（currentList 仍是旧分类）：挂起，落地后由 onLanded 补做，
        // 否则会按旧列表算位置、聚焦到随后被回收的行上，焦点丢失后系统乱搜（issue#163）
        if (settledListVersion != listVersion) {
            pendingFocusAfterLanding = true
            return true
        }
        val firstItemPosition = adapter.currentList.indexOfFirst { it is SettingRow.Item }
        if (firstItemPosition < 0) {
            return false
        }
        val token = ++firstItemFocusToken
        fun focusTarget(): Boolean =
            layoutManager.findViewByPosition(firstItemPosition)
                ?.let(::firstFocusable)?.requestFocus() == true

        // 列表可能已下滚，回到顶部后首条才在可见范围
        layoutManager.scrollToPosition(0)
        if (!focusTarget()) {
            // 挂起的下一布局聚焦必须可作废（issue#163）：新调用作废旧挂起（token），
            // 且执行时焦点宿主已不是挂起时的那个（用户已手动移走焦点）就不再抢焦，
            // 否则挂起会在任意后续布局把焦点拽回首条，与用户手动导航互相踩踏
            val pendingFocus = activity?.currentFocus
            recyclerView.doOnNextLayout {
                if (token != firstItemFocusToken) return@doOnNextLayout
                if (activity?.currentFocus !== pendingFocus) return@doOnNextLayout
                focusTarget()
            }
        }
        return true
    }

    /** focusFirstSettingItem 挂起的「下一布局聚焦」防抖 token：新调用递增作废旧挂起。 */
    private var firstItemFocusToken = 0

    private fun firstFocusable(view: View): View? {
        if (view.visibility != View.VISIBLE) {
            return null
        }
        if (view.isFocusable) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                firstFocusable(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    /**
     * 返回键两级退出：焦点在右侧设置列表时先回到当前分类对应的左侧按钮，
     * 再按一次返回才关闭设置页；焦点不在右侧时放行给宿主关闭。
     */
    override fun onBackPressed(): Boolean {
        if (currentCategory !in CATEGORY_QUICK..CATEGORY_ABOUT) {
            return false
        }
        val focused = activity?.currentFocus ?: return false
        if (!isInsideSettingList(focused)) {
            return false
        }
        return categoryButtonOf(currentCategory).requestFocus()
    }

    private fun isInsideSettingList(view: View): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === binding.recyclerViewSetting) {
                return true
            }
            current = current.parent as? View
        }
        return false
    }

    private fun showCategory(category: Int) {
        if (currentCategory == category) {
            return
        }
        val animate = currentCategory != -1
        currentCategory = category
        updateCategorySelection(category)
        showListCategory(catalog.groupsOf(category), animate)
    }

    private fun updateCategorySelection(category: Int) {
        binding.buttonSettingQuick.isSelected = category == CATEGORY_QUICK
        binding.buttonSettingCommon.isSelected = category == CATEGORY_COMMON
        binding.buttonSettingDisplay.isSelected = category == CATEGORY_DISPLAY
        binding.buttonSettingPlay.isSelected = category == CATEGORY_PLAY
        binding.buttonSettingPlayerUi.isSelected = category == CATEGORY_PLAYER_UI
        binding.buttonSettingDm.isSelected = category == CATEGORY_DM
        binding.buttonSettingTv.isSelected = category == CATEGORY_TV
        binding.buttonSettingTeen.isSelected = category == CATEGORY_TEEN
        binding.buttonSettingAbout.isSelected = category == CATEGORY_ABOUT
        val buttons = listOf(
            binding.buttonSettingQuick,
            binding.buttonSettingCommon,
            binding.buttonSettingDisplay,
            binding.buttonSettingPlay,
            binding.buttonSettingPlayerUi,
            binding.buttonSettingDm,
            binding.buttonSettingTv,
            binding.buttonSettingTeen,
            binding.buttonSettingAbout
        )
        buttons.forEach { button ->
            val selected = button.isSelected
            button.animate().cancel()
            button.animate()
                .scaleX(if (selected) 1.02f else 1f)
                .scaleY(if (selected) 1.02f else 1f)
                .setDuration(120L)
                .start()
        }
    }

    private fun onSettingItemClick(position: Int, item: SettingModel) {
        // 青少年分类的任意修改都需先通过魂斗罗秘籍验证，防止孩子关闭保护或调大时长绕过限制。
        if (currentCategory == CATEGORY_TEEN) {
            requireContext().showMinorProtectionVerifyDialog { dispatchSettingClick(item.key) }
        } else {
            dispatchSettingClick(item.key)
        }
    }

    /** 按 key 统一分发点击（key 全局唯一，与分组/顺序解耦）。 */
    private fun dispatchSettingClick(key: String) {
        when (key) {
            // —— 通用·浏览与投屏（页面显示类条目已迁「显示」tab）——
            KEY_DEFAULT_START_PAGE -> showCommonChoiceDialog(key, HOME_START_PAGE_OPTIONS)
            // 动态页 UP 主排序（issue#142）
            KEY_DYNAMIC_UP_SORT -> showCommonChoiceDialog(key, arrayOf("默认", "最常访问"))
            KEY_HOME_FEED_SOURCE, KEY_HOT_FEED_SOURCE -> showCommonChoiceDialog(key, FeedSourceSetting.OPTIONS)
            KEY_LIVE_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyLiveEntryVisibility()
            }
            KEY_EDGE_TAB_SWITCH -> toggle(key)
            KEY_FOCUS_AUTO_SWITCH -> toggle(key)
            KEY_EXIT_DOUBLE_CONFIRM -> toggle(key)
            KEY_PLAYER_SHORTCUTS -> ShortcutManageDialog(requireContext()) {
                updateInfo(KEY_PLAYER_SHORTCUTS, shortcutCountLabel())
            }.show()
            KEY_CONTROL_BAR_ORDER -> ControlBarOrderManageDialog(requireContext()) {
                updateInfo(KEY_CONTROL_BAR_ORDER, controlBarOrderLabel())
            }.show()
            KEY_PLAYER_WAKE_FOCUS -> showCommonChoiceDialog(key, wakeFocusOptions())
            // —— 电视直播 ——
            KEY_CCTV_LIVE_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyCctvLiveEntryVisibility()
            }
            KEY_RADIO_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyRadioEntryVisibility()
            }
            KEY_CCTV_NATIVE_LIVE -> toggle(key)
            KEY_CCTV_VOD_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyCctvVodEntryVisibility()
            }
            KEY_CCTV_NATIVE_VOD -> toggle(key)
            // —— 红果短剧 ——
            KEY_HONGGUO_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyHongguoEntryVisibility()
            }
            KEY_HONGGUO_RECOMMEND_GENDER -> showCommonChoiceDialog(key, arrayOf("不限", "男频", "女频"))
            KEY_HONGGUO_SEARCH_SOURCE -> showCommonChoiceDialog(key, arrayOf("App", "官网"))
            KEY_HONGGUO_QUALITY -> showCommonChoiceDialog(key, arrayOf("默认", "1080P", "720P", "540P", "480P"))
            KEY_X5_CORE -> startXdDownload()
            KEY_CAST_RECEIVE -> toggle(key) { newValue ->
                // 投屏开关存 cast 自有 SP（不进 appSettings），并立即生效（拉起/停止服务）
                NvaCastController.setEnabled(requireContext(), newValue == "开")
            }
            KEY_CAST_DEVICE_NAME -> showCastDeviceNameDialog()
            KEY_SHOW_VIDEO_DETAIL -> toggle(key)
            KEY_CATEGORY_TABS -> showCategoryTabsDialog()
            KEY_HOME_TABS -> showHomeTabsDialog()
            KEY_ME_ENTRY -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyMeEntryVisibility()
                // 仅提示不拦（用户拍板）：关掉后若首页页签里历史/稍后/收藏也全隐藏，三者将无任何入口
                if (it == "关" && personalEntriesAllHidden()) {
                    AppToast.show(requireContext(), getString(R.string.toast_personal_entries_both_off), Toast.LENGTH_LONG)
                }
            }
            KEY_DOUYIN_MODE -> toggle(key)
            // 分屏每次打开评论面板实时读缓存，改开关即时生效，无需额外回调
            KEY_COMMENT_SPLITSCREEN -> toggle(key)
            KEY_GIVE_COIN_NUMBER -> showCommonChoiceDialog(key, arrayOf("1", "2"))
            KEY_COIN_ALSO_LIKE -> toggle(key)
            // —— 通用·网络与账号 ——
            KEY_IPV4_ONLY -> toggle(key)
            KEY_CDN_HEALTH_ROUTING -> toggle(key)
            KEY_RISK_CONTROL -> showRiskControlDialog()
            // —— 通用·存储 ——
            KEY_CLEAR_CACHE -> clearCache()
            KEY_CACHE_LIMIT -> showCacheLimitDialog()
            KEY_MEDIA_CACHE_WRITE -> toggleMediaCacheWrite()
            // —— 显示·外观 ——
            KEY_THEME -> showCommonChoiceDialog(key, THEME_OPTIONS)
            KEY_UI_LANGUAGE -> showLanguageChoiceDialog()
            UiOrientation.KEY_SCREEN_ORIENTATION -> showScreenOrientationChoiceDialog()
            // —— 显示·缩放与画质 ——
            UiScale.KEY_UI_SCALE -> showUiScaleChoiceDialog()
            UiTextScale.KEY_UI_TEXT_SCALE -> showUiTextScaleDialog()
            UiCardSize.KEY_UI_CARD_SIZE -> showCardSizeChoiceDialog()
            KEY_IMAGE_QUALITY -> showCommonChoiceDialog(key, arrayOf("低尺寸", "中尺寸", "高尺寸"))
            // —— 播放·默认参数 ——
            KEY_DEFAULT_VIDEO_QUALITY -> showPlayerChoiceDialog(key, arrayOf("自动", "8K 超高清", "杜比视界", "HDR Vivid", "HDR 真彩", "4K 超高清", "1080P 60帧", "1080P 高码率", "智能修复", "1080P 高清", "720P 60帧", "720P 准高清", "480P 标清", "360P 流畅", "240P 极速"))
            KEY_SEAMLESS_QUALITY_SWITCH -> toggle(key)
            KEY_DEFAULT_AUDIO_TRACK -> showPlayerChoiceDialog(key, arrayOf("192kbps", "132kbps", "64kbps", "杜比全景声", "Hi-Res无损"))
            KEY_AUDIO_BALANCE -> showAudioBalanceChoiceDialog()
            KEY_DEFAULT_PLAY_SPEED -> showPlayerChoiceDialog(key, PlaybackSpeedPolicy.storedSpeedOptions())
            KEY_MUSIC_ZONE_NORMAL_SPEED -> toggle(key)
            KEY_VIDEO_CODEC -> showPlayerChoiceDialog(key, arrayOf("AVC", "HEVC", "AV1"))
            KEY_SOFTWARE_VIDEO_DECODER -> toggle(key)
            KEY_SHOW_ONLINE_WATCHING -> toggle(key)
            KEY_SHOW_LIVE_SUPER_CHAT -> toggle(key)
            KEY_SHOW_CHAPTER_BAR -> toggle(key)
            KEY_SHOW_ALWAYS_ON_CLOCK -> toggle(key)
            // —— 播放·播放行为 ——
            KEY_RESUME_PLAYBACK -> showPlayerChoiceDialog(key, arrayOf("开启", "开启但不提示", "关闭"))
            KEY_SKIP_OFFICIAL_OP_ED -> toggle(key)
            KEY_AFTER_PLAY -> showPlayerChoiceDialog(key, arrayOf("什么都不做", "播推荐视频", "播列表中的下一个", "播放合集中的下一个"))
            KEY_AUTO_NEXT_REMINDER -> toggle(key)
            KEY_PLAY_FINISH_EXIT_PLAYER -> toggle(key)
            KEY_BACKGROUND_PLAYBACK -> toggle(key)
            KEY_SPONSOR_BLOCK_ENABLED -> toggleSponsorBlock()
            in SponsorCategoryPrefs.KEYS -> toggle(key)
            KEY_SPONSOR_CUSTOM_SERVER -> showSponsorServerDialog()
            KEY_SPONSOR_QR_CONFIG -> showSponsorQrDialog()
            // —— 播放界面·字幕 ——
            KEY_SUBTITLE_DEFAULT_MODE -> showPlayerChoiceDialog(key, arrayOf("关闭字幕", "开启字幕", "自动字幕"))
            KEY_SUBTITLE_TEXT_SIZE -> showPlayerChoiceDialog(key, arrayOf("35", "40", "45", "50", "55", "60"))
            // —— 播放界面·控制栏显示 ——
            KEY_SHOW_BOTTOM_PROGRESS_BAR -> toggle(key)
            KEY_SHOW_NEXT_PREVIOUS -> toggle(key)
            KEY_SHOW_PLAY_SPEED_BUTTON -> toggle(key)
            KEY_SHOW_PLAYBACK_RATE -> toggle(key)
            // —— 弹幕·开关 ——
            KEY_DM_SWITCH -> toggle(key)
            KEY_SHOW_DM_SWITCH -> toggle(key)
            // —— 弹幕·样式 ——
            KEY_DM_TEXT_SIZE -> showDmChoiceDialog(
                key,
                MyPlayerSettingView.DM_TEXT_SIZE_VALUES.map(Int::toString).toTypedArray()
            )
            KEY_DM_ALPHA -> showDmChoiceDialog(key, arrayOf("0.1", "0.2", "0.3", "0.4", "0.5", "0.6", "0.7", "0.8", "0.9", "1.0"))
            KEY_DM_TRACK_SPACING -> showDmChoiceDialog(key, arrayOf("紧凑", "标准", "宽松", "特宽"))
            KEY_DM_SPEED -> showDmChoiceDialog(key, MyPlayerSettingView.DM_SPEED_VALUES.map { MyPlayerSettingView.dmSpeedToLabel(it) }.toTypedArray())
            KEY_DM_ALLOW_VIP_COLORFUL_DM -> toggle(key)
            // —— 弹幕·显示区域 ——
            KEY_DM_SCREEN_AREA -> showDmChoiceDialog(key, arrayOf("1/8", "1/6", "1/4", "1/2", "3/4", "全屏"))
            KEY_DM_ALLOW_TOP -> toggle(key)
            KEY_DM_ALLOW_BOTTOM -> toggle(key)
            // —— 弹幕·过滤 ——
            KEY_DM_SMART_SHIELD -> toggle(key)
            KEY_DM_FILTER_WEIGHT -> showDmChoiceDialog(key, DM_SMART_FILTER_OPTIONS)
            KEY_DM_MERGE_DUPLICATE -> toggle(key)
            KEY_DM_BLOCK_LOTTERY -> toggle(key)
            // —— 青少年·时间限制 ——
            KEY_KID_FEED -> confirmKidMode()
            KEY_MINOR_PROTECTION -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                (activity as? MainActivity)?.applyCategoryEntryVisibility()
            }
            KEY_WATCH_TIME_LIMIT -> showTeenTimeChoiceDialog(key)
            KEY_REST_TIME_LIMIT -> showTeenTimeChoiceDialog(key)
            // —— 青少年·公益广告 ——
            KEY_PSAS_ENABLED -> toggle(key) {
                appSettings.putStringBlocking(key, it)
                com.mytvb.core.common.content.TeenModeTimer.resetForLimitChange()
            }
            KEY_PSAS_INTERVAL -> showPsasIntervalChoiceDialog()
            // —— 关于 ——
            KEY_CHECK_UPDATE -> checkForUpdate()
            KEY_STARTUP_UPDATE_CHECK -> toggle(key)
            KEY_UPDATE_SAVE_LOCATION -> {
                val targets = UpdateStorage.listUsbTargets(requireContext())
                val current = UpdateStorage.currentChoice(requireContext())
                AppLog.i(
                    "SettingsFragment",
                    "update save location clicked: current=$current writableUsb=${targets.size} [" +
                        targets.joinToString { "dir=${it.dir.absolutePath} vol=${it.volumeId}" } + "]"
                )
                // 没有可写 U 盘时只给出提示，不弹只有一个选项的选择框
                if (targets.isEmpty()) {
                    AppToast.show(requireContext(), getString(R.string.update_storage_no_usb))
                } else {
                    itemOf(key)?.let { item ->
                        showStoredChoiceDialog(
                            item.title,
                            current,
                            arrayOf(UpdateStorage.CHOICE_INTERNAL, UpdateStorage.CHOICE_USB)
                        ) { value ->
                            updateStored(key, value)
                            appSettings.putStringBlocking(key, value)
                            AppLog.i("SettingsFragment", "update save location selected: $value")
                        }
                    }
                }
            }
            KEY_USAGE_TIPS -> showUsageTipsDialog()
            KEY_LOG_RECORD -> {
                val newValue = if (AppLog.isEnabled) "关" else "开"
                AppLog.setEnabled(newValue == "开")
                updateInfo(key, labelOf(newValue))
                AppToast.show(requireContext(), getString(R.string.log_enabled_toast, labelOf(newValue)))
            }
            KEY_LAN_LOG -> {
                val activity = activity as? MainActivity
                activity?.openOverlayFragment(LanLogFragment.newInstance(), "lan_log")
            }
            KEY_CODEC_INFO -> {
                val activity = activity as? MainActivity
                activity?.openOverlayFragment(CodecInfoFragment.newInstance(), "codec_info")
            }
        }
    }

    /** 使用技巧弹窗:标题 + 滚动正文 + 关闭按钮;正文过长钳 55% 屏高滚动,焦点在按钮时上下键由弹窗层转发驱动滚动。 */
    private fun showUsageTipsDialog() {
        val context = requireContext()
        val resources = context.resources
        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px16 = resources.getDimensionPixelSize(R.dimen.px16)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val px10 = resources.getDimensionPixelSize(R.dimen.px10)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = AppCompatDialog(context, R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            setOnClickListener { dialog.dismiss() }
        }

        root.addView(ScaledTextView(context).apply {
            text = getString(R.string.usage_tips)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px40, px35, px40, px20) }
        })

        root.addView(View(context).apply {
            setBackgroundColor(0x1FFFFFFF)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                resources.getDimensionPixelSize(R.dimen.px2)
            ).apply { setMargins(px18, 0, px18, 0) }
        })

        val contentScroll = NonFocusableScrollView(context).apply {
            maxHeight = (resources.displayMetrics.heightPixels * 0.55f).toInt()
            persistentScrollBar = true
            isFocusable = false
            scrollBarWidth = resources.getDimensionPixelSize(R.dimen.px8)
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(resources.getDimensionPixelSize(R.dimen.px30))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(px40, px20, px40, 0)
                weight = 1f
            }
        }
        contentScroll.addView(ScaledTextView(context).apply {
            text = getString(R.string.usage_tips_content)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
            setLineSpacing(resources.getDimension(R.dimen.px6), 1f)
        })
        root.addView(contentScroll)

        val closeButton = ScaledTextView(context).apply {
            text = getString(R.string.close)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
            setPadding(px16, px14, px16, px14)
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
            setBackgroundResource(R.drawable.bg_dialog_button)
        }
        root.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px18, px20, px18, px18) }
            addView(closeButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px10, 0, px10, 0) })
        })

        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(context, root),
            // 阅读型正文比设置页其他弹窗(px800)更宽,提升单行容纳量;overlay 自动钳屏宽 92%
            resources.getDimensionPixelSize(R.dimen.px1100),
            tag = "usageTips"
        )
        // 焦点在关闭按钮上时 DPAD 上/下不会路由进 ScrollView,由弹窗层转发驱动正文滚动;
        // 左右/确认/返回不拦,返回键关闭弹窗不受影响
        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
            val step = resources.getDimensionPixelSize(R.dimen.px120)
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    contentScroll.smoothScrollBy(0, -step)
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    contentScroll.smoothScrollBy(0, step)
                    true
                }
                else -> false
            }
        }
        dialog.show()
        // TV 弹窗惯例显式落焦点:show 后立即调会被初始焦点分配覆盖,须等首次布局完成
        root.post { closeButton.requestFocus() }
    }

    /** 触发 X5 TBS 内核下载安装（复刻 APP 升级同款下载弹窗）。 */
    @android.annotation.SuppressLint("InflateParams")
    private fun startXdDownload() {
        val activity = activity ?: return
        val x5 = com.mytvb.feature.marmot.x5.X5TbsDownloader

        // 已加载或已安装 → 无需重复操作
        if (x5.isX5Loaded(activity) || x5.isInstalled(activity)) {
            AppToast.show(activity, getString(R.string.x5_installed_toast))
            return
        }
        // 正在处理 → 提示等待
        if (x5.isBusy()) {
            AppToast.show(activity, getString(R.string.processing_toast))
            return
        }

        // —— 复刻 APP 升级下载弹窗（AppCompatDialog + ProgressBar + 进度文字 + 取消按钮）——
        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = androidx.appcompat.app.AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        val root = android.widget.LinearLayout(requireContext()).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
        }
        val titleView = ScaledTextView(requireContext()).apply {
            text = getString(R.string.x5_downloading_title)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px40, px35, px40, px20) }
        }
        root.addView(titleView)
        root.addView(android.view.View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                resources.getDimensionPixelSize(R.dimen.px2)
            ).apply { setMargins(px18, 0, px18, 0) }
        })
        val progressBar = android.widget.ProgressBar(requireContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progress = 0
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                resources.getDimensionPixelSize(R.dimen.px20)
            ).apply { setMargins(px40, px20, px40, 0) }
        }
        root.addView(progressBar)
        val progressText = ScaledTextView(requireContext()).apply {
            text = getString(R.string.connecting)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px26))
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px40, px14, px40, 0) }
        }
        root.addView(progressText)
        val cancelButton = ScaledTextView(requireContext()).apply {
            text = getString(R.string.cancel); setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
            setPadding(resources.getDimensionPixelSize(R.dimen.px16), px14, resources.getDimensionPixelSize(R.dimen.px16), px14)
            isClickable = true; isFocusable = true
            setBackgroundResource(R.drawable.bg_dialog_button)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(px18, px20, px18, px18); gravity = android.view.Gravity.END }
        }
        root.addView(cancelButton)
        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px800),
            cancelOnOutside = false,
            tag = "x5Download"
        )
        dialog.show()

        updateX5StatusItem(getString(R.string.x5_status_downloading))

        // 启动下载（X5TbsDownloader 回调已切主线程）
        x5.download(activity, object : com.mytvb.feature.marmot.x5.X5TbsDownloader.Callback {
            override fun onProgress(hint: String) {
                if (!isAdded) return
                progressText.text = hint
                // 解析百分比更新进度条
                Regex("(\\d+)%").find(hint)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { p ->
                    progressBar.isIndeterminate = false
                    progressBar.progress = p
                }
                updateX5StatusItem(hint)
            }
            override fun onComplete(success: Boolean, message: String) {
                if (!isAdded) return
                dialog.dismiss()
                AppToast.show(activity, message)
                updateX5StatusItem(
                    if (success) getString(R.string.x5_status_installed_restart)
                    else getString(R.string.x5_status_install_failed)
                )
            }
        })

        cancelButton.setOnClickListener {
            dialog.dismiss()
            updateX5StatusItem(getString(R.string.x5_status_cancelled))
        }
    }

    /** 更新 X5 设置项的子标题（显示状态/进度）。 */
    private fun updateX5StatusItem(status: String) {
        updateInfo(KEY_X5_CORE, status)
    }

    /** 恢复 X5 设置项状态（进设置页时刷新）。 */
    private fun updateX5Status() {
        val activity = activity ?: return
        val x5 = com.mytvb.feature.marmot.x5.X5TbsDownloader
        // 已安装 → 直播用 X5（installLocalTbsCore 成功后直接 new X5 WebView，不查 canLoadX5）
        val status = when {
            x5.isInstalled(activity) -> getString(R.string.x5_status_installed_live)
            x5.isDownloaded(activity) -> getString(R.string.x5_status_downloaded)
            else -> getString(R.string.x5_status_not_installed)
        }
        updateX5StatusItem(status)
    }

    /** 青少年时长选项的本地化显示数组：与 TEEN_TIME_OPTIONS 按下标一一对应。 */
    private fun teenTimeDisplayOptions(): Array<String> =
        Array(TEEN_TIME_OPTIONS.size) { index -> formatTeenTimeDisplay(TEEN_TIME_OPTIONS[index]) }

    /** 公益广告间隔选择：与休息计时独立，间隔可任意设置（0=不播）。 */
    private fun showPsasIntervalChoiceDialog() {
        val item = itemOf(KEY_PSAS_INTERVAL) ?: return
        val displayOptions = teenTimeDisplayOptions()
        showChoiceDialog(
            title = item.title,
            currentValue = item.info,
            options = displayOptions
        ) { selected ->
            val index = displayOptions.indexOf(selected).coerceAtLeast(0)
            val rawValue = TEEN_TIME_OPTIONS[index]
            item.value = rawValue
            item.info = selected
            refreshItem(KEY_PSAS_INTERVAL)
            appSettings.putStringBlocking(KEY_PSAS_INTERVAL, rawValue)
            com.mytvb.core.common.content.TeenModeTimer.resetForLimitChange()
            AppToast.show(requireContext(), getString(R.string.toast_setting_value_format, item.title, selected))
        }
    }

    private fun confirmKidMode() {
        KidTimeRule.current().confirm(requireContext(), complete = { title ->
            val key = if (title == R.string.watch_time_limit) KEY_WATCH_TIME_LIMIT else KEY_REST_TIME_LIMIT
            showTeenTimeChoiceDialog(key, ::confirmKidMode)
        }) { com.mytvb.feature.kids.KidMode.switch(requireActivity(), enabled = true) }
    }

    private fun refreshKidRule() {
        itemOf(KEY_KID_FEED)?.description = KidTimeRule.current().description(requireContext())
        refreshItem(KEY_KID_FEED)
    }

    private fun showTeenTimeChoiceDialog(key: String, afterChange: (() -> Unit)? = null) {
        val item = itemOf(key) ?: return
        val displayOptions = teenTimeDisplayOptions()
        showChoiceDialog(
            title = item.title,
            currentValue = item.info,
            options = displayOptions
        ) { selected ->
            // 把显示值映射回数字字符串存储（"不限制" → "0"）
            val index = displayOptions.indexOf(selected).coerceAtLeast(0)
            val rawValue = TEEN_TIME_OPTIONS[index]
            item.value = rawValue
            item.info = selected
            refreshItem(key)
            appSettings.putStringBlocking(key, rawValue)
            refreshKidRule()
            // 改时长设置：清掉累计观看时长与休息戳，避免脏状态
            com.mytvb.core.common.content.TeenModeTimer.resetForLimitChange()
            AppToast.show(requireContext(), getString(R.string.toast_setting_value_format, item.title, selected))
            afterChange?.invoke()
        }
    }

    /** 恢复青少年模式时长选项显示（数字 → "不限制"/"X 分钟"）。 */
    private fun restoreTeenTimeLimits() {
        refreshKidRule()
        applyTeenTimeDisplay(KEY_WATCH_TIME_LIMIT, appSettings.getCachedString(KEY_WATCH_TIME_LIMIT))
        applyTeenTimeDisplay(KEY_REST_TIME_LIMIT, appSettings.getCachedString(KEY_REST_TIME_LIMIT))
        // 公益广告开关 + 间隔
        applyStored(KEY_PSAS_ENABLED)
        applyTeenTimeDisplay(KEY_PSAS_INTERVAL, appSettings.getCachedString(KEY_PSAS_INTERVAL) ?: "20")
    }

    private fun applyTeenTimeDisplay(key: String, raw: String?) {
        val item = itemOf(key) ?: return
        val stored = raw?.trim().takeUnless { it.isNullOrEmpty() } ?: "0"
        item.value = stored
        item.info = formatTeenTimeDisplay(stored)
    }

    private fun formatTeenTimeDisplay(raw: String?): String {
        val idx = TEEN_TIME_OPTIONS.indexOf(raw?.trim())
        if (idx < 0) return getString(R.string.setting_value_unlimited)
        val value = TEEN_TIME_OPTIONS[idx].toIntOrNull() ?: 0
        return if (value == 0) {
            getString(R.string.setting_value_unlimited)
        } else {
            getString(R.string.setting_minutes_format, value)
        }
    }

    private fun checkForUpdate() {
        val cooldown = ApkUpdater.cooldownLeftMs()
        if (cooldown > 0) {
            AppToast.show(requireContext(), getString(R.string.toast_try_later))
            return
        }
        ApkUpdater.markStarted()
        updateCheckState.value = UpdateCheckState.Checking
        updateUpdateEntry()

        updateScope.launch {
            try {
                val releaseInfo = ApkUpdater.fetchLatestRelease()
                // 红果配置 2026-11-25 起全部内置（取消云端热更），检查更新只做版本比较
                if (ApkUpdater.isRemoteNewer(releaseInfo.versionName)) {
                    updateCheckState.value = UpdateCheckState.UpdateAvailable(releaseInfo.versionName)
                    updateUpdateEntry()
                    // 网络挂起恢复后 Fragment 可能已 detach（onDestroyView cancel 与恢复存在竞争）：
                    // requireContext 抛 IllegalStateException 闪退，状态已记下不丢，只跳过弹窗
                    if (!isAdded) return@launch
                    UpdateFlowDialog.showConfirmDialog(
                        context = requireContext(),
                        releaseInfo = releaseInfo,
                        listener = UpdateFlowDialog.Listener {
                            updateCheckState.value = UpdateCheckState.Idle
                            updateUpdateEntry()
                        },
                    )
                } else {
                    updateCheckState.value = UpdateCheckState.Latest(releaseInfo.versionName)
                    updateUpdateEntry()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLog.e("SettingsFragment", "check update failed", e)
                // 同上：catch 块的 getString/requireContext 也会在 detach 后闪退，只留日志
                if (!isAdded) return@launch
                val msg = e.message ?: getString(R.string.unknown_error)
                updateCheckState.value = UpdateCheckState.Error(msg)
                updateUpdateEntry()
                AppToast.show(requireContext(), getString(R.string.update_check_failed_format, msg), Toast.LENGTH_LONG)
            }
        }
    }

    private fun updateUpdateEntry() {
        if (!isAdded) return
        val info = when (val state = updateCheckState.value) {
            is UpdateCheckState.Idle -> getString(R.string.update_click_to_check)
            is UpdateCheckState.Checking -> getString(R.string.update_checking)
            is UpdateCheckState.Latest -> getString(R.string.update_latest_format, state.latestVersion)
            is UpdateCheckState.UpdateAvailable -> getString(R.string.update_new_version_format, state.latestVersion)
            is UpdateCheckState.Error -> getString(R.string.update_check_failed)
        }
        itemOf(KEY_CHECK_UPDATE)?.info = info
        refreshItem(KEY_CHECK_UPDATE)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // updateScope 只承载检查更新请求；下载 job 已归 UpdateFlowDialog 自有应用级
        // scope，离开设置页不中断下载（进度弹窗转后台同理）
        updateScope.cancel()
    }

    private fun clearCache() {
        try {
            val context = requireContext()
            PlayerMediaCache.clear(context)
            // 关键：播放缓存被 release 后，VideoPlayerViewModel 缓存的 MediaSource
            // 仍攥着已失效的 SimpleCache 引用，player 上挂的旧源同理。
            // 必须同步失效这两处，否则 2 分钟内重播同一视频会走暖路径 prepare()
            // 旧源，触发 SimpleCache.getContentMetadata checkState 崩溃。
            VideoPlayerViewModel.clearCachedPlayback()
            PlayerInstancePool.clearAttachedSource()
            FileCacheManager.clear()
            runCatching { ImageLoader.clearMemory(context) }
            ImageLoader.clearDiskCache(context)
            ImageLoader.clearStationLogoDiskCache()
            deleteDir(context.cacheDir)
            context.externalCacheDir?.let { deleteDir(it) }
            itemOf(KEY_CLEAR_CACHE)?.info = NumberUtils.formatBytes(getCurrentCacheSize())
            refreshItem(KEY_CLEAR_CACHE)
            AppToast.show(requireContext(), getString(R.string.toast_cache_cleared))
        } catch (e: Exception) {
            AppLog.e("SettingsFragment", "clearCache failed", e)
        }
    }

    /** 「视频本地缓存」开关：切换后释放 SimpleCache 并失效暖复用（对齐缓存上限的处理）。 */
    private fun toggleMediaCacheWrite() {
        val item = itemOf(KEY_MEDIA_CACHE_WRITE) ?: return
        val newValue = if (item.value == "开") "关" else "开"
        updateStored(KEY_MEDIA_CACHE_WRITE, newValue)
        appSettings.putStringBlocking(KEY_MEDIA_CACHE_WRITE, newValue)
        if (newValue == "关") {
            // 关：数据源工厂下次起播直接走纯直连（无需 reset，但统一释放避免悬挂引用）
            PlayerMediaCache.reset(requireContext())
            VideoPlayerViewModel.clearCachedPlayback()
        }
    }

    private fun showCacheLimitDialog() {
        val item = itemOf(KEY_CACHE_LIMIT) ?: return
        showStoredChoiceDialog(
            title = item.title,
            currentStored = item.value,
            storedOptions = arrayOf("不限制", "200 MB", "500 MB", "1 GB")
        ) { value ->
            updateStored(KEY_CACHE_LIMIT, value)
            appSettings.putStringBlocking(KEY_CACHE_LIMIT, value)
            FileCacheManager.trimToLimit()
            // SimpleCache 创建后上限不可改，必须释放对象让下次播放按新上限重建。
            // 同步失效暖复用快照与挂载源，否则 2 分钟内重播同视频会撞已 release 的 cache。
            PlayerMediaCache.reset(requireContext())
            VideoPlayerViewModel.clearCachedPlayback()
            PlayerInstancePool.clearAttachedSource()
            // 上限是 App 缓存总配额：改档立即跨目录修剪（后台，避免主线程扫大目录）
            updateScope.launch {
                withContext(Dispatchers.IO) {
                    com.mytvb.core.common.cache.GlobalCacheBudget.enforce(force = true)
                }
                if (!isAdded) return@launch
                itemOf(KEY_CLEAR_CACHE)?.info = NumberUtils.formatBytes(getCurrentCacheSize())
                refreshItem(KEY_CLEAR_CACHE)
            }
        }
    }

    private fun updateCacheSizeAsync() {
        updateScope.launch {
            val startedAt = android.os.SystemClock.uptimeMillis()
            val size = withContext(Dispatchers.IO) { getCurrentCacheSize() }
            // issue#191 定位打点：首算耗时（冷启动慢/二次快=复现与否的关键变量）
            AppLog.d("SettingsFocus") {
                "cacheSize computed=${NumberUtils.formatBytes(size)} costMs=${android.os.SystemClock.uptimeMillis() - startedAt}"
            }
            if (!isAdded) return@launch
            itemOf(KEY_CLEAR_CACHE)?.info = NumberUtils.formatBytes(size)
            refreshItem(KEY_CLEAR_CACHE)
        }
    }

    private fun updateCodecSupportAsync() {
        updateScope.launch {
            val text = withContext(Dispatchers.Default) { buildCodecSupportText() }
            if (!isAdded) return@launch
            updateInfo(KEY_CODEC, text)
        }
    }

    private fun deleteDir(folder: java.io.File) {
        val files = folder.listFiles()
        if (files != null) {
            for (file in files) {
                if (file.isDirectory) {
                    deleteDir(file)
                } else {
                    file.delete()
                }
            }
        }
    }

    private fun restoreSavedSettings() {
        // —— 通用 ——
        applyStored(KEY_CACHE_LIMIT)
        val defaultStartPage = appSettings.getCachedInt("defaultStartPage", -1)
        if (defaultStartPage >= 0) {
            // 旧索引按 v2.1.35 前的五项数组语义还原成标签，不能直接查现数组——
            // 页签补全后索引含义已变（旧 2=番剧/4=动态，现 2=历史/4=影视，直接查必错位）
            val stored = LEGACY_START_PAGE_LABELS
                .getOrNull(defaultStartPage)
                ?.takeIf { it in HOME_START_PAGE_OPTIONS }
                ?: HOME_START_PAGE_OPTIONS.first()
            setStored(KEY_DEFAULT_START_PAGE, stored)
        } else {
            applyStored(KEY_DEFAULT_START_PAGE)
        }
        itemOf(KEY_DEFAULT_START_PAGE)?.let { item ->
            if (item.value !in HOME_START_PAGE_OPTIONS) {
                setStored(KEY_DEFAULT_START_PAGE, HOME_START_PAGE_OPTIONS.first())
            }
        }
        applyStored(KEY_LIVE_ENTRY)
        // 动态页 UP 主排序（issue#142）：恢复显示已存值（默认/最常访问）
        applyStored(KEY_DYNAMIC_UP_SORT)
        applyStored(KEY_EDGE_TAB_SWITCH)
        applyStored(KEY_FOCUS_AUTO_SWITCH)
        applyStored(KEY_EXIT_DOUBLE_CONFIRM)
        applyStored(KEY_CCTV_LIVE_ENTRY)
        applyStored(KEY_RADIO_ENTRY)
        applyStored(KEY_CCTV_NATIVE_LIVE)
        applyStored(KEY_CCTV_VOD_ENTRY)
        applyStored(KEY_CCTV_NATIVE_VOD)
        applyStored(KEY_HONGGUO_ENTRY)
        // 侧栏「我的」入口开关：恢复显示已存值
        applyStored(KEY_ME_ENTRY)
        applyStored(KEY_HONGGUO_RECOMMEND_GENDER)
        applyStored(KEY_HONGGUO_SEARCH_SOURCE)
        applyStored(KEY_HONGGUO_QUALITY)
        applyStored(KEY_HOME_FEED_SOURCE)
        applyStored(KEY_HOT_FEED_SOURCE)
        // 旧版本存储值兜底：不属于当前选项集时回落默认
        listOf(KEY_HOME_FEED_SOURCE to FeedSourceSetting.OPTIONS, KEY_HOT_FEED_SOURCE to FeedSourceSetting.OPTIONS)
            .forEach { (key, options) ->
                itemOf(key)?.let { item ->
                    if (item.value !in options) setStored(key, FeedSourceSetting.DEFAULT)
                }
            }
        updateRiskControlStatus()
        applyStored(KEY_SHOW_VIDEO_DETAIL)
        applyStored(KEY_DOUYIN_MODE)
        // 评论面板分屏（issue#150）：恢复显示已存值（stored() 构建的是默认值快照，不读存储）
        applyStored(KEY_COMMENT_SPLITSCREEN)
        applyStored(KEY_GIVE_COIN_NUMBER)
        applyStored(KEY_COIN_ALSO_LIKE)
        applyStored(KEY_IPV4_ONLY)
        applyStored(KEY_CDN_HEALTH_ROUTING)

        // —— 显示 ——
        val theme = appSettings.getCachedInt("theme", 1)
        setStored(KEY_THEME, theme.toThemeName())
        setStored(
            UiOrientation.KEY_SCREEN_ORIENTATION,
            UiOrientation.normalize(appSettings.getCachedString(UiOrientation.KEY_SCREEN_ORIENTATION))
        )
        val uiScalePercent = appSettings.getCachedString(UiScale.KEY_UI_SCALE)?.toIntOrNull()
            ?: UiScale.recommendedPercent(
                resources.displayMetrics.widthPixels,
                resources.displayMetrics.heightPixels
            )
        itemOf(UiScale.KEY_UI_SCALE)?.let { it.value = uiScalePercent.toString(); it.info = uiScalePercent.toString() }
        val textScaleName = UiTextScale.nameOf(
            appSettings.getCachedString(UiTextScale.KEY_UI_TEXT_SCALE)?.toIntOrNull()
                ?: UiTextScale.DEFAULT_PERCENT
        )
        setStored(UiTextScale.KEY_UI_TEXT_SCALE, textScaleName)
        val cardSizeName = UiCardSize.nameOf(
            appSettings.getCachedString(UiCardSize.KEY_UI_CARD_SIZE)?.toIntOrNull() ?: 0
        )
        setStored(UiCardSize.KEY_UI_CARD_SIZE, cardSizeName)
        applyStored(KEY_IMAGE_QUALITY)

        // —— 青少年模式 ——
        applyStored(KEY_MINOR_PROTECTION)
        restoreTeenTimeLimits()

        // —— 播放：默认参数 ——
        applyStored(KEY_DEFAULT_VIDEO_QUALITY)
        applyStored(KEY_SEAMLESS_QUALITY_SWITCH)
        applyStored(KEY_DEFAULT_AUDIO_TRACK)
        // 音量均衡：新 key（关/低/中/高）优先显示；未设置时旧布尔"开"显示为"中"。
        val audioBalanceStored = audioBalanceStoredValue(
            appSettings.getCachedString(KEY_AUDIO_BALANCE),
            appSettings.getCachedString(KEY_AUDIO_NORMALIZE_LEGACY)
        )
        setStored(KEY_AUDIO_BALANCE, audioBalanceStored)
        applyStored(KEY_DEFAULT_PLAY_SPEED)
        applyStored(KEY_MUSIC_ZONE_NORMAL_SPEED)
        applyStored(KEY_VIDEO_CODEC)
        applyStored(KEY_SOFTWARE_VIDEO_DECODER)
        // —— 播放：播放行为 ——
        // 恢复播放进度：同 key 从布尔升级为三态，旧值"开/关"归一为"开启/关闭"显示
        setStored(KEY_RESUME_PLAYBACK, resumeModeStoredName(appSettings.getCachedString(KEY_RESUME_PLAYBACK)))
        applyStored(KEY_AFTER_PLAY)
        // 片头片尾跳过此前漏了恢复调用：条目恒显默认值，落盘「关」时首击方向会判反
        applyStored(KEY_SKIP_OFFICIAL_OP_ED)
        applyStored(KEY_AUTO_NEXT_REMINDER)
        applyStored(KEY_PLAY_FINISH_EXIT_PLAYER)
        applyStored(KEY_SPONSOR_BLOCK_ENABLED)
        SponsorCategoryPrefs.OPTIONS.forEach { applyStored(it.key) }
        // 自定义服务器地址存 Repository 自有 prefs（扫码弹窗写回后这里也要回显）
        itemOf(KEY_SPONSOR_CUSTOM_SERVER)?.let {
            val custom = SponsorBlockRepository.customBaseUrl()
            it.value = custom
            it.info = if (custom.isEmpty()) getString(R.string.sponsor_server_default_label)
            else custom.take(30) + if (custom.length > 30) "…" else ""
        }

        // —— 播放界面 ——
        // 字幕设置项：读新 key（subtitle_default_mode），未选过时默认显示"自动字幕"
        val subtitleStored = subtitleModeStoredName(appSettings.getCachedString(KEY_SUBTITLE_DEFAULT_MODE))
        setStored(KEY_SUBTITLE_DEFAULT_MODE, subtitleStored)
        applyStored(KEY_SUBTITLE_TEXT_SIZE)
        applyStored(KEY_SHOW_BOTTOM_PROGRESS_BAR)
        applyStored(KEY_SHOW_ONLINE_WATCHING)
        applyStored(KEY_SHOW_LIVE_SUPER_CHAT)
        applyStored(KEY_SHOW_ALWAYS_ON_CLOCK)
        applyStored(KEY_BACKGROUND_PLAYBACK)
        applyStored(KEY_SHOW_NEXT_PREVIOUS)
        applyStored(KEY_SHOW_PLAY_SPEED_BUTTON)
        applyStored(KEY_SHOW_PLAYBACK_RATE)
        applyStored(KEY_SHOW_CHAPTER_BAR)

        // —— 弹幕 ——
        applyStored(KEY_DM_SWITCH)
        applyStored(KEY_SHOW_DM_SWITCH)
        applyStored(KEY_DM_TEXT_SIZE)
        applyStored(KEY_DM_ALPHA)
        applyStored(KEY_DM_TRACK_SPACING)
        applyStored(KEY_DM_SPEED)
        applyStored(KEY_DM_ALLOW_VIP_COLORFUL_DM)
        applyStored(KEY_DM_SCREEN_AREA)
        applyStored(KEY_DM_ALLOW_TOP)
        applyStored(KEY_DM_ALLOW_BOTTOM)
        itemOf(KEY_DM_FILTER_WEIGHT)?.let { item ->
            val storedValue = normalizeDanmakuSmartFilterValue(
                appSettings.getCachedString(KEY_DM_FILTER_WEIGHT) ?: item.value
            )
            item.value = storedValue
            item.info = labelOf(storedValue)
        }
        applyStored(KEY_DM_SMART_SHIELD)
        applyStored(KEY_DM_MERGE_DUPLICATE)
        applyStored(KEY_DM_BLOCK_LOTTERY)

        // —— 关于 ——
        applyStored(KEY_STARTUP_UPDATE_CHECK)
        applyStored(KEY_UPDATE_SAVE_LOCATION)

        // —— 电视直播（X5 状态刷新）——
        updateX5Status()
    }

    /** 音量均衡存储值：新 key 有值直接用；未设置时旧布尔开关"开"归一为"中"，其余为"关"。 */
    private fun audioBalanceStoredValue(value: String?, legacyValue: String?): String {
        if (!value.isNullOrBlank()) return value
        return if (legacyValue?.trim() == "开") "中" else "关"
    }

    /** 字幕三态的存储值归一化：未设置/旧值一律为"自动字幕"（自动为全新默认档）。 */
    private fun subtitleModeStoredName(saved: String?): String = when (saved?.trim()) {
        "开启字幕" -> "开启字幕"
        "关闭字幕" -> "关闭字幕"
        "自动字幕" -> "自动字幕"
        else -> "自动字幕"
    }

    /** 恢复播放进度三态的存储值归一化：旧布尔"开"→"开启"，未设置/未知值→默认"开启"，"关闭"原样。 */
    private fun resumeModeStoredName(saved: String?): String = when (saved?.trim()) {
        "开" -> "开启"
        "开启" -> "开启"
        "开启但不提示" -> "开启但不提示"
        "关闭" -> "关闭"
        else -> "开启"
    }

    private fun Int.toThemeName(): String {
        return when (this) {
            1 -> "黑色"
            2 -> "白色"
            3 -> "经典主题"
            4 -> "粉色"
            5 -> "蓝色"
            6 -> "紫色"
            7 -> "红色"
            else -> "黑色"
        }
    }

    /** 当前生效的应用语言 tag："" = 跟随系统。 */
    private fun currentAppLanguageTag(): String {
        val locales = AppCompatDelegate.getApplicationLocales()
        if (locales.isEmpty) return ""
        val locale = locales[0] ?: return ""
        return when (locale.language) {
            "zh" -> if (locale.script == "Hant" || locale.country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
            "en" -> "en"
            else -> ""
        }
    }

    private fun currentLanguageDisplay(): String {
        return when (val tag = currentAppLanguageTag()) {
            "" -> getString(R.string.follow_system)
            "zh-TW" -> UI_LANGUAGE_NAMES[1]
            "en" -> UI_LANGUAGE_NAMES[2]
            else -> UI_LANGUAGE_NAMES[0]
        }
    }

    /** 界面语言选择：appcompat 托管持久化并自动重建全部界面，无需手动 recreate / 落盘。 */
    private fun showLanguageChoiceDialog() {
        val item = itemOf(KEY_UI_LANGUAGE) ?: return
        val options = Array(UI_LANGUAGE_TAGS.size) { index ->
            if (index == 0) getString(R.string.follow_system) else UI_LANGUAGE_NAMES[index - 1]
        }
        showChoiceDialog(
            item.title,
            currentLanguageDisplay(),
            options
        ) { selected ->
            val index = options.indexOf(selected).coerceAtLeast(0)
            val tag = UI_LANGUAGE_TAGS[index]
            AppCompatDelegate.setApplicationLocales(
                if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList()
                else LocaleListCompat.forLanguageTags(tag)
            )
            item.info = currentLanguageDisplay()
            refreshItem(KEY_UI_LANGUAGE)
        }
    }

    /** 屏幕方向选择（横屏默认 / 竖屏）：持久化并同步镜像，立即旋转并重建界面以切换 layout-port/layout。 */
    private fun showScreenOrientationChoiceDialog() {
        val key = UiOrientation.KEY_SCREEN_ORIENTATION
        val item = itemOf(key) ?: return
        showStoredChoiceDialog(item.title, item.value, UiOrientation.OPTIONS) { value ->
            val changed = value != item.value
            updateStored(key, value)
            UiOrientation.setAndPersist(requireContext(), appSettings, value)
            if (changed) {
                activity?.let { act ->
                    UiOrientation.apply(act)
                    act.recreate()
                }
            }
        }
    }

    private fun showCommonChoiceDialog(key: String, options: Array<String>) {
        val item = itemOf(key) ?: return
        showStoredChoiceDialog(item.title, item.value, options) { value ->
            updateStored(key, value)
            appSettings.putStringBlocking(key, value)
            when (key) {
                // 默认首页只存标签（键 default_start_page），位置由首页按当前页签配置解析，
                // 不再缓存索引（页签可排序/隐藏，索引会错位）
                KEY_IMAGE_QUALITY -> {
                    val qualityLevel = when (value) {
                        "低尺寸" -> 0
                        "高尺寸" -> 2
                        else -> 1
                    }
                    appSettings.putIntBlocking("imageQualityLevel", qualityLevel)
                    ImageLoader.invalidateImageQualityCache()
                }
                KEY_THEME -> {
                    appSettings.putIntBlocking("theme", value.toLegacyTheme())
                    activity?.recreate()
                }
                // 动态页排序变更（issue#142）：设置页覆盖动态页时不触发底层 onResume，主动通知即时重拉
                KEY_DYNAMIC_UP_SORT -> appEventHub.dispatch(com.mytvb.event.AppEventHub.Event.DynamicUpSortChanged)
            }
        }
    }

    private fun String.toLegacyTheme(): Int {
        return when (this) {
            "黑色" -> 1
            "白色" -> 2
            "经典主题" -> 3
            "粉色" -> 4
            "蓝色" -> 5
            "紫色" -> 6
            "红色" -> 7
            "自动" -> if ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES) {
                1
            } else {
                2
            }
            else -> 1
        }
    }

    private fun showPlayerChoiceDialog(key: String, options: Array<String>) {
        val item = itemOf(key) ?: return
        showStoredChoiceDialog(item.title, item.value, options) { value ->
            updateStored(key, value)
            appSettings.putStringBlocking(key, value)
        }
    }

    private fun showAudioBalanceChoiceDialog() {
        val item = itemOf(KEY_AUDIO_BALANCE) ?: return
        showStoredChoiceDialog(item.title, item.value, AUDIO_BALANCE_OPTIONS) { value ->
            updateStored(KEY_AUDIO_BALANCE, value)
            appSettings.putStringBlocking(KEY_AUDIO_BALANCE, value)
            // 刷新全局档位：正在播放的 player 下一个音频块即生效，无需重建播放器。
            AudioBalanceSettings.applySettingValue(value)
        }
    }

    /** 界面缩放：选完 recreate，全 UI 经 density 通道统一生效（含代码 dp/Toast/Dialog）。 */
    private fun showUiScaleChoiceDialog() {
        val item = itemOf(UiScale.KEY_UI_SCALE) ?: return
        showStoredChoiceDialog(
            item.title,
            item.value,
            UiScale.PERCENTS.map { it.toString() }.toTypedArray()
        ) { value ->
            updateStored(UiScale.KEY_UI_SCALE, value)
            appSettings.putStringBlocking(UiScale.KEY_UI_SCALE, value)
            activity?.recreate()
        }
    }

    /** UI 文字大小：档位选择 + 底部实时预览，确认后 recreate 让全界面生效。 */
    private fun showUiTextScaleDialog() {
        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)
        // 固定尺寸卡片（布局根 match_parent 依赖窗口定尺寸），fill 载体下显式传高
        DialogWindowFit.overlay(
            dialog,
            layoutInflater.inflate(R.layout.dialog_ui_text_scale, null),
            resources.getDimensionPixelSize(R.dimen.px800),
            heightPx = resources.getDimensionPixelSize(R.dimen.px740),
            tag = "uiTextScale"
        )
        dialog.findViewById<View>(R.id.dialog_root)?.setOnClickListener { dialog.dismiss() }

        val titleView = dialog.findViewById<TextView>(R.id.top_title)
        val recyclerView = dialog.findViewById<RecyclerView>(R.id.recyclerView)
        titleView?.text = itemOf(UiTextScale.KEY_UI_TEXT_SCALE)?.title

        // 预览文字按选中档位精确渲染：豁免 UI 缩放，由这里全权控制字号
        val preview = dialog.findViewById<TextView>(R.id.preview_text)
        ScaledTextView.exempt(preview)

        val percents = UiTextScale.PERCENTS
        val applyPreview: (Int) -> Unit = { index ->
            preview?.setTextSize(
                TypedValue.COMPLEX_UNIT_PX,
                resources.getDimension(R.dimen.px32) * percents[index] / 100f
            )
        }

        val savedPercent = appSettings.getCachedString(UiTextScale.KEY_UI_TEXT_SCALE)
            ?.toIntOrNull() ?: UiTextScale.DEFAULT_PERCENT
        val selectedIndex = UiTextScale.indexOf(savedPercent)
        val options = UiTextScale.NAMES.mapIndexed { i, name -> "${labelOf(name)} ${percents[i]}%" }

        val choiceAdapter = SettingSelectionDialogAdapter(
            options = options,
            selectedIndex = selectedIndex,
            onFocused = applyPreview
        ) { index ->
            val percent = percents[index]
            updateInfo(UiTextScale.KEY_UI_TEXT_SCALE, options[index])
            appSettings.putStringBlocking(UiTextScale.KEY_UI_TEXT_SCALE, percent.toString())
            activity?.recreate()
            dialog.dismiss()
        }
        val dialogLayoutManager = createExtraSpaceLayoutManager(
            resources.getDimensionPixelSize(R.dimen.px100)
        )
        recyclerView?.layoutManager = dialogLayoutManager
        recyclerView?.adapter = choiceAdapter
        if (recyclerView != null && recyclerView.itemDecorationCount == 0) {
            recyclerView.addItemDecoration(
                LinearSpacingItemDecoration(
                    resources.getDimensionPixelSize(R.dimen.px2),
                    includeBottom = true
                )
            )
        }
        applyPreview(selectedIndex)

        dialog.setOnShowListener {
            recyclerView?.post {
                choiceAdapter.requestInitialFocus(recyclerView)
            }
        }
        dialog.show()
    }

    /** 视频卡片大小：选完 recreate，所有视频网格经 adaptiveSpanCount 统一生效。 */
    private fun showCardSizeChoiceDialog() {
        val item = itemOf(UiCardSize.KEY_UI_CARD_SIZE) ?: return
        val savedOffset = appSettings.getCachedString(UiCardSize.KEY_UI_CARD_SIZE)
            ?.toIntOrNull() ?: 0
        val displayOptions = UiCardSize.NAMES.map { labelOf(it) }.toTypedArray()
        showChoiceDialog(
            item.title,
            labelOf(UiCardSize.nameOf(savedOffset)),
            displayOptions
        ) { selected ->
            val index = displayOptions.indexOf(selected).coerceAtLeast(0)
            val offset = UiCardSize.offsetAt(index)
            item.value = UiCardSize.NAMES.getOrNull(index) ?: "标准"
            updateInfo(UiCardSize.KEY_UI_CARD_SIZE, selected)
            appSettings.putStringBlocking(UiCardSize.KEY_UI_CARD_SIZE, offset.toString())
            activity?.recreate()
        }
    }

    private fun getCurrentCacheSize(): Long {
        // 统计口径与"缓存限制"一致：只算受该设置管辖的受管缓存目录
        // （JSON 数据缓存 + 播放器媒体缓存 + 红果解密流落地 + 电台台标持久缓存），
        // 走 GlobalCacheBudget 总账。图片/HTTP 缓存与升级包不归这个设置管，
        // 不计入，避免显示值永远超限。
        com.mytvb.feature.hongguo.HongguoMediaCache.dir(requireContext())  // 防御注册
        PlayerMediaCache.getCacheDir(requireContext())  // 防御注册
        com.mytvb.core.ui.image.ImageLoader.stationLogoCacheDir(requireContext())  // 防御注册
        return com.mytvb.core.common.cache.GlobalCacheBudget.totalBytes()
    }

    private fun showDmChoiceDialog(key: String, options: Array<String>) {
        val item = itemOf(key) ?: return
        showStoredChoiceDialog(item.title, item.value, options) { value ->
            updateStored(key, value)
            persistDmSetting(key, value)
        }
    }

    /**
     * 存储值版单选弹窗：入参与回调均为稳定存储值（中文字面量/数字），
     * 弹窗内展示本地化文案，选中后按显示值反查下标回传存储值。
     */
    private fun showStoredChoiceDialog(
        title: String,
        currentStored: String,
        storedOptions: Array<String>,
        onSelected: (String) -> Unit
    ) {
        val displayOptions = storedOptions.map { labelOf(it) }.toTypedArray()
        showChoiceDialog(title, labelOf(currentStored), displayOptions) { selected ->
            val index = displayOptions.indexOf(selected).coerceAtLeast(0)
            onSelected(storedOptions.getOrElse(index) { storedOptions.first() })
        }
    }

    // ================= 自定义播放快捷键（issue#116）：入口与计数 =================

    private fun shortcutCountLabel(): String {
        val count = PlayerShortcutStore.load().size
        return if (count == 0) {
            getString(R.string.shortcut_none)
        } else {
            getString(R.string.shortcut_count_format, count)
        }
    }

    // ================= 控制条按钮排序（issue#144 建议） =================

    private fun controlBarOrderLabel(): String =
        if (ControlBarOrderStore.isCustomized()) {
            getString(R.string.control_bar_order_custom)
        } else {
            getString(R.string.setting_value_default)
        }

    // ================= 控制条唤醒焦点落点（issue#150 建议） =================

    /** 选项=全部控制条按钮显示名（与 PlayerWakeFocusStore.resolve 同一解析口径）。 */
    private fun wakeFocusOptions(): Array<String> =
        ControlBarButton.entries.map { getString(it.labelRes) }.toTypedArray()

    /** 显示值：未配置回落「播放/暂停」默认；旧文本无法识别时原样显示，行为仍回落默认。 */
    private fun wakeFocusLabel(): String =
        appSettings.getCachedString(KEY_PLAYER_WAKE_FOCUS)
            ?.takeIf { it.isNotBlank() }
            ?: getString(R.string.play_pause)


    private fun showListCategory(groups: List<SettingGroup>, animate: Boolean) {
        swapPanels(animate = animate)
        updateSettingsList(buildRows(groups), animate)
    }

    private fun swapPanels(animate: Boolean) {
        val recyclerView = binding.recyclerViewSetting
        if (recyclerView.visibility == View.VISIBLE) {
            return
        }
        recyclerView.animate().cancel()
        if (!animate) {
            recyclerView.visibility = View.VISIBLE
            recyclerView.alpha = 1f
            recyclerView.translationX = 0f
            return
        }
        val offset = resources.getDimension(R.dimen.px20)
        recyclerView.visibility = View.VISIBLE
        recyclerView.alpha = 0f
        recyclerView.translationX = offset
        recyclerView.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(150L)
            .start()
    }

    private fun updateSettingsList(rows: List<SettingRow>, animate: Boolean) {
        val recyclerView = binding.recyclerViewSetting
        val switchVersion = ++categorySwitchVersion
        val version = ++listVersion
        recyclerView.animate().cancel()
        // issue#163：submitList 是异步 diff，只要 diff 没落地，currentList/子 view 都还是
        // 旧分类的——此时按旧列表找 view 落焦，焦点会落在随后被回收的行上乱跳。
        // 统一在 commitCallback（新列表已生效）里记版本并补做挂起的聚焦
        val onLanded = {
            // 防倒退：被取代的旧 submitList 回调可能晚到，不能把已落地版本改回旧值
            if (version > settledListVersion) {
                settledListVersion = version
            }
            if (pendingFocusAfterLanding && settledListVersion == listVersion) {
                pendingFocusAfterLanding = false
                recyclerView.post {
                    if (isAdded && view != null) {
                        focusFirstSettingItem()
                    }
                }
            }
        }
        if (!animate) {
            adapter.setData(rows, onLanded)
            recyclerView.alpha = 1f
            recyclerView.translationY = 0f
            recyclerView.scrollToPosition(0)
            return
        }
        val offset = resources.getDimension(R.dimen.px8)
        recyclerView.animate()
            .alpha(0.55f)
            .translationY(offset)
            .setDuration(90L)
            .withEndAction {
                if (switchVersion != categorySwitchVersion) {
                    return@withEndAction
                }
                adapter.setData(rows, onLanded)
                recyclerView.scrollToPosition(0)
                recyclerView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(140L)
                    .start()
            }
            .start()
    }

    private fun persistDmSetting(key: String, value: String) {
        val persistedValue = if (key == KEY_DM_FILTER_WEIGHT) {
            normalizeDanmakuSmartFilterValue(value)
        } else {
            value
        }
        appSettings.putStringBlocking(key, persistedValue)
    }

    private fun requestInitialCategoryFocus() {
        if (!shouldRequestInitialCategoryFocus) {
            return
        }
        binding.buttonSettingQuick.post {
            if (!isAdded || !shouldRequestInitialCategoryFocus) {
                return@post
            }
            // 从常用首项起步，第六项只需五次下键加确认。
            if (currentCategory == CATEGORY_QUICK && !focusFirstSettingItem()) {
                binding.buttonSettingQuick.requestFocus()
            }
            shouldRequestInitialCategoryFocus = false
        }
    }

    private fun toggleSponsorBlock() {
        val setting = itemOf(KEY_SPONSOR_BLOCK_ENABLED) ?: return
        val newValue = if (setting.value == "开") "关" else "开"
        updateStored(KEY_SPONSOR_BLOCK_ENABLED, newValue)
        appSettings.putStringBlocking(KEY_SPONSOR_BLOCK_ENABLED, newValue)
        val title = getString(R.string.sponsor_block)

        if (newValue == "关") {
            AppToast.show(requireContext(), getString(R.string.toast_setting_value_format, title, labelOf(newValue)))
            return
        }

        AppToast.show(requireContext(), "${getString(R.string.toast_setting_value_format, title, labelOf(newValue))}，${getString(R.string.sponsor_testing)}")
        updateScope.launch {
            val connError = SponsorBlockRepository.testConnection(requireContext())
            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                if (connError != null) {
                    AppToast.show(requireContext(), connError, Toast.LENGTH_LONG)
                    return@withContext
                }
            }
            val fetchResult = SponsorBlockRepository.testFetch(requireContext())
            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                AppToast.show(requireContext(), fetchResult, Toast.LENGTH_LONG)
            }
        }
    }

    private fun getRiskControlStatus(): String {
        val now = System.currentTimeMillis()
        val tokenCookie = cookieManager.getCookie("x-bili-gaia-vtoken")
        val tokenOk = tokenCookie != null && tokenCookie.expiresAt > now
        val voucherOk = !appSettings.getCachedString(KEY_GAIA_VGATE_V_VOUCHER).isNullOrBlank()
        return when {
            tokenOk -> getString(R.string.risk_status_passed)
            voucherOk -> getString(R.string.risk_status_pending)
            else -> getString(R.string.risk_status_none)
        }
    }

    private fun updateRiskControlStatus() {
        updateInfo(KEY_RISK_CONTROL, getRiskControlStatus())
    }

    private fun onGaiaVgateResult(gaiaVtoken: String) {
        val expiresAt = System.currentTimeMillis() + 12 * 60 * 60 * 1000L
        cookieManager.saveCookies(
            listOf(
                "x-bili-gaia-vtoken=$gaiaVtoken; domain=bilibili.com; path=/; secure; expires=$expiresAt"
            )
        )
        appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER, null)
        appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER_SAVED_AT_MS, null)
        updateRiskControlStatus()
        AppToast.show(requireContext(), getString(R.string.verify_success))
    }

    private fun showRiskControlDialog() {
        val now = System.currentTimeMillis()
        val tokenCookie = cookieManager.getCookie("x-bili-gaia-vtoken")
        val tokenOk = tokenCookie != null && tokenCookie.expiresAt > now
        val expiresAt = tokenCookie?.expiresAt ?: -1L

        val vVoucher = appSettings.getCachedString(KEY_GAIA_VGATE_V_VOUCHER).orEmpty().trim()
        val hasVoucher = vVoucher.isNotBlank()
        val savedAt = appSettings.getCachedString(KEY_GAIA_VGATE_V_VOUCHER_SAVED_AT_MS)?.toLongOrNull() ?: -1L

        val msg = buildString {
            append(getString(R.string.risk_dialog_desc))
            append("\n\n")
            append(getString(R.string.risk_verify_status))
            append(getString(if (tokenOk) R.string.risk_status_passed else R.string.risk_not_verified))
            if (tokenOk && expiresAt > 0L) {
                append("\n")
                append(getString(R.string.risk_expire_time_format, DateFormat.format("yyyy-MM-dd HH:mm", expiresAt)))
            }
            append("\n\n")
            append(getString(R.string.risk_voucher_label))
            append(getString(if (hasVoucher) R.string.risk_voucher_saved else R.string.risk_voucher_none))
            if (hasVoucher && savedAt > 0L) {
                append("\n")
                append(getString(R.string.risk_saved_time_format, DateFormat.format("yyyy-MM-dd HH:mm", savedAt)))
            }
            append("\n\n")
            append(getString(R.string.risk_dialog_tip))
        }

        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px16 = resources.getDimensionPixelSize(R.dimen.px16)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val px10 = resources.getDimensionPixelSize(R.dimen.px10)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
            isClickable = true
            isFocusable = false
            isFocusableInTouchMode = false
            setOnClickListener { dialog.dismiss() }
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.risk_control_verify)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px35, px40, px20)
            layoutParams = lp
        })

        root.addView(View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
            lp.setMargins(px18, 0, px18, 0)
            layoutParams = lp
        })

        root.addView(ScaledTextView(requireContext()).apply {
            text = msg
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
            setLineSpacing(resources.getDimension(R.dimen.px6), 1f)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        })

        val actionContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px18, px20, px18, px18)
            layoutParams = lp
        }

        val actions = listOf(
            getString(R.string.risk_close),
            getString(R.string.risk_edit_voucher),
            getString(if (hasVoucher) R.string.risk_start_verify else R.string.risk_fill_voucher)
        )

        actions.forEachIndexed { index, actionText ->
            actionContainer.addView(ScaledTextView(requireContext()).apply {
                text = actionText
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
                setPadding(px16, px14, px16, px14)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    when (index) {
                        1 -> showGaiaVgateVoucherDialog()
                        2 -> {
                            if (hasVoucher) {
                                gaiaVgateLauncher.launch(
                                    Intent(requireContext(), GaiaVgateActivity::class.java)
                                        .putExtra(GaiaVgateActivity.EXTRA_V_VOUCHER, vVoucher)
                                )
                            } else {
                                showGaiaVgateVoucherDialog()
                            }
                        }
                    }
                }
                setBackgroundResource(R.drawable.bg_dialog_button)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px10, 0, px10, 0)
            })
        }

        root.addView(actionContainer)
        // 固定卡片宽度（与其他设置弹窗一致）：wrap 在窄屏上会把底部按钮排到
        // 没空间，最后一个按钮被压窄导致文字逐字竖排
        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px800),
            tag = "teenCredential"
        )
        dialog.show()
        actionContainer.getChildAt(0)?.requestFocus()
    }

    /** 分类页分区多选弹窗（issue#117）：确认后落盘并刷新条目 info，返回分类页时 tab 自动重应用。 */
    private fun showCategoryTabsDialog() {
        CategoryTabsDialog.show(requireContext()) {
            updateInfo(
                KEY_CATEGORY_TABS,
                CategoryTabPrefs.summaryText(requireContext(), CategoryTabPrefs.allCategories(requireContext()))
            )
        }
    }

    /** 首页页签弹窗：确认后落盘，刷新条目 info 并即时应用到首页 tab。 */
    private fun showHomeTabsDialog() {
        HomeTabsDialog(requireContext()) {
            updateInfo(KEY_HOME_TABS, HomeTabPrefs.summaryText(requireContext()))
            (activity as? MainActivity)?.applyHomeTabsConfig()
            // 仅提示不拦：历史/稍后/收藏全部隐藏且「我的」入口也关时，三者将无任何入口
            if (appSettings.getCachedString(KEY_ME_ENTRY, "关") != "开" && personalEntriesAllHidden()) {
                AppToast.show(requireContext(), getString(R.string.toast_personal_entries_both_off), Toast.LENGTH_LONG)
            }
        }.show()
    }

    /** 历史/稍后观看/收藏三个个人页签是否在首页页签配置中全部隐藏。 */
    private fun personalEntriesAllHidden(): Boolean =
        HomeTabPrefs.loadEntries().none { it.id in HomeTabPrefs.PERSONAL_ENTRY_IDS && it.visible }

    /** 投屏设备名输入弹窗：保存后立即重播 SSDP 通知，手机投屏列表无需重启即更新。 */
    private fun showCastDeviceNameDialog() {
        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px16 = resources.getDimensionPixelSize(R.dimen.px16)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val px10 = resources.getDimensionPixelSize(R.dimen.px10)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.cast_device_name)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px35, px40, px20)
            layoutParams = lp
        })

        root.addView(View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
            lp.setMargins(px18, 0, px18, 0)
            layoutParams = lp
        })

        // 手机端对设备名有前缀校验（必须「我的小电视」开头），本模块自动补前缀，
        // 用户只填区分名（如「客厅」），提示里说明最终显示形态。
        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.cast_device_name_hint)
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px26))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        })

        val editTextId = View.generateViewId()
        val firstActionId = View.generateViewId()
        val editText = EditText(requireContext()).apply {
            id = editTextId
            hint = getString(R.string.cast_device_name_hint_example)
            inputType = EditorInfo.TYPE_CLASS_TEXT
            setText(NvaDevice.savedName(requireContext()))
            setTextColor(textColor)
            setHintTextColor(0x80FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
            setPadding(px16, px16, px16, px16)
            setBackgroundResource(R.drawable.bg_search_input)
            nextFocusDownId = firstActionId
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px150))
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        }
        root.addView(editText)

        val actionContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px18, px20, px18, px18)
            layoutParams = lp
        }

        fun saveDeviceName() {
            val raw = editText.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                AppToast.show(requireContext(), getString(R.string.cast_device_name_empty))
                return
            }
            applyCastDeviceName(raw)
            dialog.dismiss()
        }

        listOf(getString(R.string.cast_device_name_reset) to {
                NvaDevice.setFriendlyName(requireContext(), NvaDevice.DEFAULT_FRIENDLY_NAME)
                applyCastDeviceChanged()
                dialog.dismiss()
            },
               getString(R.string.cancel) to { dialog.dismiss() },
               getString(R.string.confirm_save) to { saveDeviceName() }).forEachIndexed { index, (text, action) ->
            actionContainer.addView(ScaledTextView(requireContext()).apply {
                this.text = text
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
                setPadding(px16, px14, px16, px14)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
                setBackgroundResource(R.drawable.bg_dialog_button)
                if (index == 0) {
                    id = firstActionId
                    nextFocusUpId = editTextId
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px10, 0, px10, 0)
            })
        }

        editText.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                actionContainer.getChildAt(0)?.requestFocus()
                true
            } else {
                false
            }
        }

        root.addView(actionContainer)
        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px800),
            tag = "castDeviceName"
        )
        dialog.setOnShowListener { editText.requestFocus() }
        dialog.show()
    }

    /**
     * 写入设备名并让新广播立即生效。
     *
     * 三件事缺一不可：写 prefs（描述文档按它生成）→ 递增 BOOTID（手机端才会丢弃旧描述缓存）
     * → 重播 SSDP 通知（新名字不必等下一轮 3 秒）。注意**不重建 socket**，
     * 否则 1900 端口没及时释放会导致这台电视直接搜不到。
     */
    private fun applyCastDeviceName(rawName: String) {
        val name = NvaDevice.normalizeFriendlyName(rawName).take(NvaDevice.MAX_FRIENDLY_NAME_LENGTH)
        if (name.isBlank()) {
            AppToast.show(requireContext(), getString(R.string.cast_device_name_empty))
            return
        }
        NvaDevice.setFriendlyName(requireContext(), name)
        applyCastDeviceChanged()
    }

    /** 名称已写入后的共同收尾：重播广播 + 更新设置条目显示 + Toast 告知最终显示名。 */
    private fun applyCastDeviceChanged() {
        NvaCastController.get()?.onDeviceNameChanged()
        val shown = NvaDevice.displayName(requireContext())
        updateInfo(KEY_CAST_DEVICE_NAME, shown)
        AppLog.i("SettingsCast", "投屏设备名称已改，手机端显示为「$shown」")
        AppToast.show(requireContext(), getString(R.string.cast_device_name_applied, shown))
    }

    // ==================== 空降助手自定义服务器（issue#193） ====================

    /** 扫码配置弹窗持有服务实例：弹窗显示期间启动、dismiss 即停（同 LanLog 生命周期）。 */
    private var sponsorConfigServer: SponsorConfigServer? = null

    /** 空降助手服务器地址手动输入弹窗（仿投屏设备名弹窗）。 */
    private fun showSponsorServerDialog() {
        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px16 = resources.getDimensionPixelSize(R.dimen.px16)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val px10 = resources.getDimensionPixelSize(R.dimen.px10)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.sponsor_custom_server)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px35, px40, px20)
            layoutParams = lp
        })

        root.addView(View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
            lp.setMargins(px18, 0, px18, 0)
            layoutParams = lp
        })

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.sponsor_custom_server_hint)
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px26))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        })

        val editTextId = View.generateViewId()
        val firstActionId = View.generateViewId()
        val editText = EditText(requireContext()).apply {
            id = editTextId
            hint = getString(R.string.sponsor_custom_server_hint_example)
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_VARIATION_URI
            setText(SponsorBlockRepository.customBaseUrl())
            setTextColor(textColor)
            setHintTextColor(0x80FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
            setPadding(px16, px16, px16, px16)
            setBackgroundResource(R.drawable.bg_search_input)
            nextFocusDownId = firstActionId
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px150))
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        }
        root.addView(editText)

        val actionContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px18, px20, px18, px18)
            layoutParams = lp
        }

        fun saveServer() {
            val raw = editText.text?.toString().orEmpty().trim()
            // 空=清除恢复内置；非空须过基础校验（至少以 http(s) 开头，规范化在 Repository 内做）
            if (raw.isNotEmpty() && !raw.startsWith("http://") && !raw.startsWith("https://")) {
                AppToast.show(requireContext(), getString(R.string.sponsor_server_invalid))
                return
            }
            SponsorBlockRepository.setCustomBaseUrl(raw)
            refreshSponsorServerInfo()
            AppToast.show(
                requireContext(),
                if (raw.isEmpty()) getString(R.string.sponsor_server_cleared)
                else getString(R.string.sponsor_server_saved, raw)
            )
            dialog.dismiss()
        }

        listOf(getString(R.string.sponsor_server_reset) to {
                SponsorBlockRepository.setCustomBaseUrl("")
                refreshSponsorServerInfo()
                AppToast.show(requireContext(), getString(R.string.sponsor_server_cleared))
                dialog.dismiss()
            },
               getString(R.string.cancel) to { dialog.dismiss() },
               getString(R.string.confirm_save) to { saveServer() }).forEachIndexed { index, (text, action) ->
            actionContainer.addView(ScaledTextView(requireContext()).apply {
                this.text = text
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
                setPadding(px16, px14, px16, px14)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
                setBackgroundResource(R.drawable.bg_dialog_button)
                if (index == 0) {
                    id = firstActionId
                    nextFocusUpId = editTextId
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px10, 0, px10, 0)
            })
        }

        editText.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                actionContainer.getChildAt(0)?.requestFocus()
                true
            } else {
                false
            }
        }

        root.addView(actionContainer)
        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px800),
            tag = "sponsorServer"
        )
        dialog.setOnShowListener { editText.requestFocus() }
        dialog.show()
    }

    /** 回填自定义地址条目显示（默认/截断地址）。 */
    private fun refreshSponsorServerInfo() {
        val custom = SponsorBlockRepository.customBaseUrl()
        updateInfo(KEY_SPONSOR_CUSTOM_SERVER, if (custom.isEmpty()) getString(R.string.sponsor_server_default_label)
        else custom.take(30) + if (custom.length > 30) "…" else "")
    }

    /**
     * 手机扫码配置弹窗：起局域网配置服务、屏上显示二维码 + 地址；
     * 手机扫码打开网页填写新地址提交，遥控器免逐字输入。离开弹窗即停服务。
     */
    private fun showSponsorQrDialog() {
        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val server = SponsorConfigServer().also { sponsorConfigServer = it }
        if (!server.start()) {
            AppToast.show(requireContext(), getString(R.string.sponsor_qr_server_start_failed))
            return
        }
        val url = server.buildUrl(requireContext())
        if (url == null) {
            AppToast.show(requireContext(), getString(R.string.sponsor_qr_server_start_failed))
            server.stop()
            return
        }
        val bitmap = QrCodeUtils.generate(url)

        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener {
            server.stop()
            if (sponsorConfigServer === server) sponsorConfigServer = null
            // 写入发生在 server 线程（手机端 POST），这里统一回显一次
            refreshSponsorServerInfo()
        }

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.dialog_background)
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.sponsor_qr_config)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px35, px40, px20)
            layoutParams = lp
        })

        root.addView(View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
            lp.setMargins(px18, 0, px18, 0)
            layoutParams = lp
        })

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.sponsor_qr_hint)
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px26))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px20, px40, px20)
            layoutParams = lp
        })

        val imageSide = resources.getDimensionPixelSize(R.dimen.px480)
        root.addView(ImageView(requireContext()).apply {
            // 生成失败极罕见（纯内存 zxing）：不设图留白，下方文字地址兜底可用
            if (bitmap != null) {
                setImageBitmap(bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val lp = LinearLayout.LayoutParams(imageSide, imageSide)
            lp.setMargins(px40, 0, px40, px20)
            layoutParams = lp
        })
        if (bitmap == null) {
            AppLog.w("SettingsSponsor", "二维码生成失败，仅显示文字地址")
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = url
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px22))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, 0, px40, px18)
            layoutParams = lp
        })

        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px900),
            tag = "sponsorQr"
        )
        dialog.show()
    }

    private fun showGaiaVgateVoucherDialog() {
        val initial = appSettings.getCachedString(KEY_GAIA_VGATE_V_VOUCHER).orEmpty()

        val px40 = resources.getDimensionPixelSize(R.dimen.px40)
        val px35 = resources.getDimensionPixelSize(R.dimen.px35)
        val px20 = resources.getDimensionPixelSize(R.dimen.px20)
        val px18 = resources.getDimensionPixelSize(R.dimen.px18)
        val px16 = resources.getDimensionPixelSize(R.dimen.px16)
        val px14 = resources.getDimensionPixelSize(R.dimen.px14)
        val px10 = resources.getDimensionPixelSize(R.dimen.px10)
        val textColor = resolveThemedTextColor(requireContext(), android.R.attr.textColorPrimary, 0xFFEEEEEE.toInt())

        val dialog = AppCompatDialog(requireContext(), R.style.DialogTheme)
        dialog.setCanceledOnTouchOutside(true)

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.dialog_background)
        }

        root.addView(ScaledTextView(requireContext()).apply {
            text = getString(R.string.edit_voucher_title)
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px36))
            setTypeface(null, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px40, px35, px40, px20)
            layoutParams = lp
        })

        root.addView(View(requireContext()).apply {
            setBackgroundColor(0x1FFFFFFF)
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px2))
            lp.setMargins(px18, 0, px18, 0)
            layoutParams = lp
        })

        val editTextId = View.generateViewId()
        val firstActionId = View.generateViewId()
        val editText = EditText(requireContext()).apply {
            id = editTextId
            hint = getString(R.string.voucher_hint)
            inputType = EditorInfo.TYPE_CLASS_TEXT
            setText(initial)
            setTextColor(textColor)
            setHintTextColor(0x80FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px30))
            setPadding(px16, px16, px16, px16)
            setBackgroundResource(R.drawable.bg_search_input)
            nextFocusDownId = firstActionId
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.getDimensionPixelSize(R.dimen.px150))
            lp.setMargins(px40, px20, px40, 0)
            layoutParams = lp
        }
        root.addView(editText)

        val actionContainer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.setMargins(px18, px20, px18, px18)
            layoutParams = lp
        }

        fun clearVoucher() {
            appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER, null)
            appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER_SAVED_AT_MS, null)
            updateRiskControlStatus()
            AppToast.show(requireContext(), getString(R.string.voucher_cleared))
        }

        fun saveVoucher() {
            val v = editText.text?.toString()?.trim().orEmpty()
            if (v.isNotBlank()) {
                appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER, v)
                appSettings.putStringBlocking(KEY_GAIA_VGATE_V_VOUCHER_SAVED_AT_MS, System.currentTimeMillis().toString())
                updateRiskControlStatus()
                AppToast.show(requireContext(), getString(R.string.voucher_saved_toast))
            } else {
                clearVoucher()
            }
            dialog.dismiss()
        }

        listOf(getString(R.string.clear) to { clearVoucher(); dialog.dismiss() },
               getString(R.string.cancel) to { dialog.dismiss() },
               getString(R.string.confirm_save) to { saveVoucher() }).forEachIndexed { index, (text, action) ->
            actionContainer.addView(ScaledTextView(requireContext()).apply {
                this.text = text
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
                setPadding(px16, px14, px16, px14)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
                setBackgroundResource(R.drawable.bg_dialog_button)
                if (index == 0) {
                    id = firstActionId
                    nextFocusUpId = editTextId
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(px10, 0, px10, 0)
            })
        }

        editText.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                actionContainer.getChildAt(0)?.requestFocus()
                true
            } else {
                false
            }
        }

        root.addView(actionContainer)
        DialogWindowFit.overlay(
            dialog,
            DialogWindowFit.wrapContentInScroll(requireContext(), root),
            resources.getDimensionPixelSize(R.dimen.px800),
            tag = "gaiaVoucher"
        )
        dialog.setOnShowListener { editText.requestFocus() }
        dialog.show()
    }


    private fun buildCodecSupportText(): String {
        return VideoCodecSupport.buildSupportSummary(
            VideoCodecSupport.getHardwareSupportedCodecs()
        )
    }

    internal fun createExtraSpaceLayoutManager(
        extraLayoutSpacePx: Int,
        leftFocusTarget: (() -> View?)? = null
    ): LinearLayoutManager {
        return object : LinearLayoutManager(requireContext()) {
            override fun calculateExtraLayoutSpace(
                state: RecyclerView.State,
                extraLayoutSpace: IntArray
            ) {
                extraLayoutSpace[0] = extraLayoutSpacePx
                extraLayoutSpace[1] = extraLayoutSpacePx
            }

            // 列表首尾按上/下键时焦点留在原地，不回退到全局搜索甩到列表外
            override fun onInterceptFocusSearch(focused: View, direction: Int): View? {
                // 设置页列表：任意条目按左键统一回到当前分类对应的左侧按钮
                if (direction == View.FOCUS_LEFT) {
                    leftFocusTarget?.invoke()?.let { return it }
                }
                val position = itemLayoutPosition(focused)
                if (position != RecyclerView.NO_POSITION) {
                    if (direction == View.FOCUS_UP && position == 0) {
                        return focused
                    }
                    if (direction == View.FOCUS_DOWN && position == itemCount - 1) {
                        return focused
                    }
                }
                return super.onInterceptFocusSearch(focused, direction)
            }

            /** 焦点可能在 item 内部的 click_view 上，向上找到 RecyclerView 的直接 child 再取位置。 */
            private fun itemLayoutPosition(focused: View): Int {
                var target: View = focused
                var parent = target.parent
                while (parent is ViewGroup && parent !is RecyclerView) {
                    target = parent
                    parent = target.parent
                }
                if (parent !is RecyclerView) {
                    return RecyclerView.NO_POSITION
                }
                return getPosition(target)
            }
        }
    }

}
