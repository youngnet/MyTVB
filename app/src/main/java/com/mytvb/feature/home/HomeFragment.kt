package com.mytvb.feature.home

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.updatePadding
import androidx.core.view.isVisible
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import androidx.viewpager2.widget.ViewPager2
import com.mytvb.databinding.FragmentHomeBinding
import com.mytvb.R
import com.mytvb.event.AppEventHub
import com.mytvb.feature.me.MeTabPage
import com.mytvb.model.video.VideoModel
import com.mytvb.ui.activity.MainActivity
import com.mytvb.ui.fragment.main.MainNavigationViewModel
import com.mytvb.ui.fragment.main.MainTabFocusTarget
import com.mytvb.core.ui.base.OnBackPressedHandler
import com.mytvb.core.ui.base.UiScale
import com.mytvb.core.ui.tab.enableTouchNavigation
import com.mytvb.core.ui.tab.focusNearestTabTo
import com.mytvb.core.ui.tab.focusSelectedTab
import com.mytvb.core.ui.tab.HomeTabPage
import com.mytvb.core.ui.tab.SecondaryTabHost
import com.mytvb.core.ui.tab.disableAdjacentPagePrefetch
import com.mytvb.core.ui.tab.retainAllPagesAfterFirstLayout
import com.mytvb.core.ui.focus.SpatialFocusNavigator
import com.mytvb.core.ui.focus.EdgeTabSwitch
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.startup.StartupSample
import com.mytvb.core.startup.StartupSample.Step
import org.koin.android.ext.android.inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class HomeFragment : Fragment(), MainTabFocusTarget, OnBackPressedHandler, SecondaryTabHost {

    companion object {
        fun newInstance(): HomeFragment {
            return HomeFragment()
        }
    }

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val mainNavigationViewModel: MainNavigationViewModel by activityViewModels()
    private val appSettings: AppSettingsDataStore by inject()
    private val appEventHub: AppEventHub by inject()
    private lateinit var adapter: HomeFragmentStateAdapter
    private var tabMediator: TabLayoutMediator? = null
    private var pageChangeCallback: ViewPager2.OnPageChangeCallback? = null
    private var spotlight: HomeSpotlightController? = null
    private var browsingGrid = false
    private var contentFocusRequest = 0
    internal val prefersSpotlight get() = spotlight != null && !browsingGrid
    internal val showingSpotlight get() = spotlight?.view?.isVisible == true

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val t0 = SystemClock.elapsedRealtime()
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        AppLog.i("STARTUP", "HomeFragment.onCreateView elapsed=${SystemClock.elapsedRealtime() - t0}ms")
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return binding.root
        return FrameLayout(requireContext()).apply { addView(binding.root) }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val t0 = SystemClock.elapsedRealtime()
        super.onViewCreated(view, savedInstanceState)
        // 首页页签按用户配置（显示/隐藏 + 排序）构建，见 HomeTabPrefs
        val initialSpecs = HomeTabPrefs.loadSpecs()
        if (view is FrameLayout && activity is MainActivity) {
            browsingGrid = savedInstanceState?.getBoolean("home_browsing") ?: false
            val main = requireActivity() as MainActivity
            spotlight = HomeSpotlightController(this, main).also {
                it.view.visibility = View.GONE
                view.addView(it.view)
                it.configure(initialSpecs)
            }
        }
        adapter = HomeFragmentStateAdapter(childFragmentManager, viewLifecycleOwner.lifecycle, initialSpecs)
        binding.viewPager.adapter = adapter
        // 冷启动先按需创建（只建当前页，不拖慢首帧），首帧后再保留全部 tab 页：
        // 此后切 tab 不销毁 fragment，滚动进度/焦点/已加载数据切回来原样保留
        // （配合各 tab 页"非当前页不加载"的懒加载，空壳成本极低）
        binding.viewPager.disableAdjacentPagePrefetch()
        binding.viewPager.retainAllPagesAfterFirstLayout()
        if (spotlight == null) {
            tabMediator = TabLayoutMediator(binding.tabLayout, binding.viewPager) { tab, position ->
                tab.text = adapter.getPageTitle(position)
            }.also { it.attach() }
            binding.tabLayout.enableTouchNavigation(
                viewPager = binding.viewPager,
                onNavigateDown = ::focusCurrentPageNearestContent,
                onNavigateLeft = ::focusLeftFunctionArea,
                onTabReselected = { index ->
                    (adapter.getCurrentFragment(index) as? HomeTabPage)?.onTabReselected()
                },
                autoSwitchOnFocus = true
            )
        } else {
            binding.viewPager.isUserInputEnabled = true
            binding.tvShelfTitle?.updatePadding(left = resources.displayMetrics.widthPixels / 20)
        }
        pageChangeCallback = object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                context?.let { UiScale.probe("pageSelected:$position", it) }
                if (!isRecommendation(position)) {
                    StartupSample.current?.mark(Step.OTHER)
                    browsingGrid = false
                }
                updateSpotlight()
                notifyTabSelected(position)
            }
        }.also { callback ->
            binding.viewPager.registerOnPageChangeCallback(callback)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                mainNavigationViewModel.events.collectLatest { event ->
                    val currentBinding = _binding ?: return@collectLatest
                    if (isHidden) {
                        return@collectLatest
                    }
                    if (event is MainNavigationViewModel.Event.MainTabSelected && event.index == 0) {
                        (adapter.getCurrentFragment(currentBinding.viewPager.currentItem) as? HomeTabPage)
                            ?.onTabSelected()
                    }
                }
            }
        }

        // 会话跳变（登录/登出）同步刷新并入首页的个人页（历史/稍后观看/收藏）：
        // ViewPager 内非当前页 isVisible=false 收不到子页自身订阅，宿主遍历兜底
        // （同 MeFragment 的会话刷新逻辑）；个人页被「首页页签」隐藏时没有 MeTabPage 子页，转型自然空跑
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                appEventHub.events.collectLatest { event ->
                    if (event != AppEventHub.Event.UserSessionChanged) {
                        return@collectLatest
                    }
                    adapter.specs.forEachIndexed { position, _ ->
                        val fragment = adapter.getCurrentFragment(position) ?: return@forEachIndexed
                        if (fragment !is MeTabPage) return@forEachIndexed
                        if (fragment.view != null && !fragment.shouldDeferSessionRefresh()) {
                            fragment.refresh()
                        }
                    }
                }
            }
        }

        binding.viewPager.setCurrentItem(getDefaultTabIndex(), false)
        if (!isRecommendation(binding.viewPager.currentItem)) StartupSample.current?.mark(Step.OTHER)
        updateSpotlight()
        AppLog.i("STARTUP", "HomeFragment.onViewCreated elapsed=${SystemClock.elapsedRealtime() - t0}ms")
    }

    override fun onPause() {
        spotlight?.stopLoading()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("home_browsing", browsingGrid)
    }

    override fun onDestroyView() {
        spotlight = null
        pageChangeCallback?.let { binding.viewPager.unregisterOnPageChangeCallback(it) }
        pageChangeCallback = null
        tabMediator?.detach()
        tabMediator = null
        binding.viewPager.adapter = null
        super.onDestroyView()
        _binding = null
    }

    private fun getDefaultTabIndex(): Int = HomeTabPrefs.defaultIndex(
        adapter.specs.map { it.titleRes }, appSettings.getCachedString("default_start_page")
    )

    /**
     * 设置「首页页签」确认后由 MainActivity 调用（立即生效）：
     * 重读配置、换 tab 表，并把当前停留页重定位到同 itemId 的新位置（被隐藏则回首个可见页）。
     * view 尚未创建时跳过——下次 onViewCreated 会按配置读初始页签。
     */
    fun applyHomeTabsConfig() {
        val currentBinding = _binding ?: return
        val target = HomeTabPrefs.loadSpecs()
        if (target.isEmpty() || adapter.specs == target) return
        val currentItemId = adapter.getItemId(currentBinding.viewPager.currentItem)
        adapter.updateSpecs(target)
        val newPosition = target.indexOfFirst { it.itemId == currentItemId }
            .let { if (it < 0) 0 else it }
        currentBinding.viewPager.setCurrentItem(newPosition, false)
        spotlight?.configure(target)
        if (target.none { it.titleRes == R.string.recommend }) spotlight?.updateFeed(emptyList())
        updateSpotlight()
    }

    private fun isRecommendation(position: Int) =
        adapter.specs.getOrNull(position)?.titleRes == R.string.recommend

    internal fun recommendationPage(): RecommendListFragment? {
        if (_binding == null) return null
        return adapter.getCurrentFragment(adapter.specs.indexOfFirst { it.titleRes == R.string.recommend })
            as? RecommendListFragment
    }

    internal fun onRecommendationsChanged(items: List<VideoModel>) {
        val surface = spotlight ?: return
        surface.updateFeed(items)
        updateSpotlight()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        val surface = spotlight ?: return
        if (hidden) {
            StartupSample.current?.mark(Step.CANCELLED)
            surface.stopLoading()
            return
        }
        if (_binding == null || !::adapter.isInitialized) return
        surface.configure(adapter.specs)
        val wasShowing = showingSpotlight
        updateSpotlight()
        if (wasShowing && showingSpotlight) enterSpotlight(surface, restore = true)
    }

    internal val currentHomeLabel: Int?
        get() = if (!::adapter.isInitialized) null else _binding?.let {
            adapter.specs.getOrNull(it.viewPager.currentItem)?.titleRes
        }

    private fun updateSpotlight() {
        val surface = spotlight ?: return
        val current = _binding ?: return
        val show = prefersSpotlight && surface.available && isRecommendation(current.viewPager.currentItem)
        if (browsingGrid) recommendationPage()?.showGridCovers()
        val main = activity as? MainActivity
        current.tvShelfTitle?.apply {
            val label = currentHomeLabel
            val heading = when (label) {
                R.string.recommend -> R.string.spotlight_for_you
                // 番剧和影视按栏目分行显示，各行自己绘制标题。
                R.string.animation, R.string.film_and_television -> null
                else -> label
            }
            isVisible = heading != null
            if (heading != null && text != context.getText(heading)) setText(heading)
        }
        if (surface.view.isVisible == show) {
            if (!isHidden) main?.syncHomeNavigation()
            return
        }
        // 保留底层列表的分页、菜单刷新和滚动位置，阻止它抢焦点。
        current.root.descendantFocusability = if (show) ViewGroup.FOCUS_BLOCK_DESCENDANTS
            else ViewGroup.FOCUS_BEFORE_DESCENDANTS
        current.root.importantForAccessibility = if (show) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        current.root.alpha = if (show) 0f else 1f
        surface.view.isVisible = show
        if (!show) {
            StartupSample.current?.mark(Step.CANCELLED)
            surface.stopLoading()
        }
        if (isHidden) return
        main?.syncHomeNavigation()
        if (show) {
            StartupSample.current?.cardsOnPreDraw(surface.view)
            enterSpotlight(surface, restore = false)
        } else if (browsingGrid && current.root.isLaidOut) {
            current.root.translationY = current.root.height * .055f
            current.root.animate().translationY(0f).setDuration(220L).start()
        }
    }

    private fun enterSpotlight(surface: HomeSpotlightController, restore: Boolean) {
        surface.view.post {
            if (spotlight !== surface || isHidden || !surface.view.isShown) return@post
            surface.refreshPersonal()
            val keepHeader = (activity as? MainActivity)?.keepNavigationFocus() == true
            if (!keepHeader && !surface.view.isInTouchMode && (!restore || !surface.view.hasFocus())) {
                surface.view.focusPlay()
            }
            StartupSample.current?.let { sample ->
                if (!surface.view.isInTouchMode && surface.view.hasFocus()) sample.mark(Step.FOCUS)
            }
        }
    }

    internal fun reselectHomePage(label: Int) {
        if (isHidden || currentHomeLabel != label) return
        // 连按时同一页上一次进入内容的 post 可能还没执行。
        contentFocusRequest++
        if (label == R.string.recommend && !browsingGrid) {
            // 从推荐大图确认仍展示网格，下一次按 ↓ 直接进入列表。
            browsingGrid = true
            updateSpotlight()
        }
        getCurrentTabPage()?.onTabReselected()
    }

    internal fun openHomePage(label: Int, browse: Boolean = false, focusContent: Boolean = true) {
        val current = _binding ?: return
        val position = adapter.specs.indexOfFirst { it.titleRes == label }
        if (position < 0) return
        val request = ++contentFocusRequest
        browsingGrid = browse && isRecommendation(position)
        current.viewPager.setCurrentItem(position, false)
        updateSpotlight()
        if (!focusContent) return
        current.root.post {
            if (request != contentFocusRequest) return@post
            if (!current.root.isShown || _binding !== current || isHidden || currentHomeLabel != label) return@post
            if (showingSpotlight) spotlight?.view?.focusPlay()
            else if (!focusCurrentPageNearestContent()) focusCurrentTab()
        }
    }

    internal fun returnToSpotlight(): Boolean {
        if (!browsingGrid || spotlight?.available != true || currentHomeLabel != R.string.recommend) return false
        browsingGrid = false
        updateSpotlight()
        return true
    }

    override fun onBackPressed(): Boolean {
        val currentBinding = _binding ?: return false
        if (spotlight != null && (activity as? MainActivity)?.navigationFocused() == true) return false
        if (showingSpotlight) {
            if (currentBinding.root.isInTouchMode) return false
            return focusCurrentTab()
        }
        if (returnToSpotlight()) return true
        if (spotlight != null) {
            return !currentBinding.root.isInTouchMode && focusCurrentTab()
        }
        val tabFocus = currentBinding.tabLayout.hasFocus()
        val contentFocus = currentBinding.viewPager.hasFocus()
        AppLog.d("HomeBack", "onBackPressed tabFocus=$tabFocus contentFocus=$contentFocus isHidden=$isHidden")
        if (tabFocus) {
            val handled = (activity as? MainActivity)?.focusSidebarCurrentTab() == true
            AppLog.d("HomeBack", "tab->sidebar handled=$handled")
            return handled
        }
        if (contentFocus) {
            val handled = currentBinding.tabLayout.focusSelectedTab()
            AppLog.d("HomeBack", "content->tab handled=$handled")
            return handled
        }
        return false
    }

    fun focusCurrentTab(anchorView: View? = view?.findFocus() ?: activity?.currentFocus): Boolean {
        val currentBinding = _binding ?: return false
        if (spotlight != null) return (activity as? MainActivity)?.focusSidebarCurrentTab() == true
        return currentBinding.tabLayout.focusNearestTabTo(anchorView)
    }

    /**
     * 列表顶行 UP 的落点：聚焦当前选中的二级 tab（不切页），对齐 blbl focusSelectedTabIfAvailable。
     */
    override fun focusSelectedTabFromContent(): Boolean {
        val current = _binding ?: return false
        if (returnToSpotlight()) return true
        return if (spotlight != null) focusCurrentTab() else current.tabLayout.focusSelectedTab()
    }

    /**
     * 内容网格左右边缘切二级 tab（对齐 blbl 的边缘切页）。
     * 首 tab 左边缘回退到主边栏、末 tab 右边缘吞键，均保持原有行为。
     */
    override fun switchAdjacentTabFromContentEdge(delta: Int): Boolean {
        val currentBinding = _binding ?: return false
        // 设置「卡片边缘切换标签」关闭：只关「切 tab」——左边缘环绕回主边栏
        // 当前主 tab 对应按钮；右边缘吞键停原地（对齐 blbl 右边缘无外流）
        if (!EdgeTabSwitch.enabled(appSettings)) {
            if (delta < 0) {
                return (activity as? MainActivity)?.focusSidebarCurrentTab() == true
            }
            return true
        }
        val target = currentBinding.viewPager.currentItem + delta
        if (target < 0) {
            return focusLeftFunctionArea()
        }
        if (target >= adapter.itemCount) {
            return true
        }
        currentBinding.viewPager.setCurrentItem(target, true)
        // 切页后旧页焦点随页面滑出，需把焦点交接到新页（页面 retain，恢复该页原浏览位置）；
        // 平滑滚动期间布局未稳时首次请求可能落空，补一次延迟重试
        currentBinding.viewPager.post {
            if (_binding == null || showingSpotlight) return@post
            if (!focusCurrentPageNearestContent()) {
                currentBinding.viewPager.postDelayed({
                    if (_binding != null) {
                        focusCurrentPageNearestContent()
                    }
                }, 120L)
            }
        }
        return true
    }

    override fun focusEntryFromMainTab(): Boolean {
        return focusEntryFromMainTab(anchorView = null, preferSpatialEntry = false)
    }

    override fun focusEntryFromMainTab(anchorView: View?, preferSpatialEntry: Boolean): Boolean {
        if (showingSpotlight) return spotlight?.view?.focusPlay() == true
        if (spotlight != null) return focusCurrentPageNearestContent()
        if (preferSpatialEntry && anchorView != null) {
            val currentBinding = _binding ?: return false
            if (isVerticallyAlignedWith(anchorView, currentBinding.tabLayout)) {
                if (focusCurrentTab(anchorView)) return true
            }
            val handled = SpatialFocusNavigator.requestBestDescendant(
                anchorView = anchorView,
                root = currentBinding.root,
                direction = View.FOCUS_RIGHT,
                fallback = null
            )
            if (handled) return true
        }
        val handled = focusCurrentPagePrimaryContent(anchorView, preferSpatialEntry) ||
            focusCurrentTab(anchorView)
        return handled
    }

    private fun isVerticallyAlignedWith(anchor: View, target: View): Boolean {
        val anchorRect = Rect()
        val targetRect = Rect()
        if (!anchor.getGlobalVisibleRect(anchorRect)) return false
        if (!target.getGlobalVisibleRect(targetRect)) return false
        return maxOf(anchorRect.top, targetRect.top) < minOf(anchorRect.bottom, targetRect.bottom)
    }

    private fun focusCurrentPagePrimaryContent(anchorView: View? = null, preferSpatialEntry: Boolean = false): Boolean {
        return getCurrentTabPage()?.focusPrimaryContent(anchorView, preferSpatialEntry) == true
    }

    /** 顶部 tab 栏按 DOWN：就近聚焦可见第一项（列表位置不动，半截轻滚补齐）；回顶只由重选 tab 承担。 */
    private fun focusCurrentPageNearestContent(): Boolean {
        val page = getCurrentTabPage() ?: return false
        if (page.focusNearestVisibleContent()) {
            return true
        }
        return focusCurrentPagePrimaryContent()
    }

    private fun focusLeftFunctionArea(): Boolean {
        return (activity as? MainActivity)?.focusLeftFunctionArea() == true
    }

    private fun getCurrentTabPage(): HomeTabPage? =
        adapter.getCurrentFragment(currentHomePosition) as? HomeTabPage

    internal val currentHomePosition get() = _binding?.viewPager?.currentItem ?: -1

    private fun notifyTabSelected(position: Int, retries: Int = 5) {
        if (_binding == null) return
        val page = adapter.getCurrentFragment(position) as? HomeTabPage
        if (page != null) {
            page.onTabSelected()
        } else if (retries > 0) {
            binding.viewPager.post { notifyTabSelected(position, retries - 1) }
        }
    }
}
