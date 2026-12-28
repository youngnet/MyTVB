package com.mytvb.feature.home

import android.content.res.Configuration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.R
import com.mytvb.core.ui.base.RecyclerViewPoolPrewarmer
import com.mytvb.event.AppEventHub
import com.mytvb.model.video.VideoModel
import com.mytvb.network.session.NetworkSessionGateway
import com.mytvb.ui.adapter.VideoAdapter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class RecommendListFragment : VideoFeedFragment() {

    companion object {
        fun newInstance(): RecommendListFragment {
            return RecommendListFragment()
        }
    }

    private val appEventHub: AppEventHub by inject()
    private val session: NetworkSessionGateway by inject()
    private val viewModel: RecommendViewModel by viewModel()

    override val feedViewModel: VideoFeedViewModel
        get() = viewModel
    override val homeLabel = R.string.recommend
    override val dispatchHomeContentReady: Boolean = true
    override val enableTvListFocusController: Boolean = true
    override val deferInitialLoadUntilFirstDraw: Boolean = true
    override val showInitialLoadingIndicator: Boolean = true

    /**
     * 等待首屏数据的 ~500ms 里主线程基本空闲（请求已在 Application 层预加载发出），
     * 用这段空闲逐帧预建视频卡 ViewHolder：首批 16 张卡命中池子只需 bind，
     * 省掉一半 inflate。initialDelay 取 150ms 避开 Fragment 创建/首帧的忙碌期；
     * 数据到达（adapter 有数据）自动停，不会与真实渲染争时间片。
     * （133b814a 禁用是因为当时请求串行在 UI 之后、预热会抢壳首帧；预加载恢复后时序已反转。）
     */
    override val initialViewHolderPrewarmPlan: RecyclerViewPoolPrewarmer.Plan =
        RecyclerViewPoolPrewarmer.Plan(
            count = 12,
            budgetMs = 450L,
            maxPoolSize = 32,
            initialDelayMs = 150L,
            stopWhenAdapterHasItems = true
        )

    // 合并一轮差量更新，读取含长按移除在内、实际已提交给网格的推荐数据。
    private val publishSpotlight = Runnable {
        val source = adapter ?: return@Runnable
        val items = (0 until minOf(source.contentCount(), 24)).mapNotNull(source::getItem)
        val home = parentFragment as? HomeFragment
        home?.onRecommendationsChanged(items)
        // 没有可展示的主图时直接使用原列表，不能留下空白封面。
        if (home?.showingSpotlight != true) showGridCovers()
    }
    private val spotlightObserver = object : RecyclerView.AdapterDataObserver() {
        override fun onChanged() {
            // 列表可能在 post 执行前就布局并触发图片请求。先暂缓，等首页决定展示哪一层。
            if ((parentFragment as? HomeFragment)?.prefersSpotlight == true) {
                (adapter as? VideoAdapter)?.deferCovers()
            }
            recyclerView?.removeCallbacks(publishSpotlight)
            recyclerView?.post(publishSpotlight)
        }
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = onChanged()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = onChanged()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = onChanged()
        override fun onItemRangeMoved(fromPosition: Int, toPosition: Int, itemCount: Int) = onChanged()
    }
    private var observingSpotlight = false

    override fun initView() {
        super.initView()
        observingSpotlight = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (observingSpotlight) adapter?.registerAdapterDataObserver(spotlightObserver)
    }

    internal fun showGridCovers() {
        (adapter as? VideoAdapter)?.resumeCovers()
    }

    internal fun removeSpotlightItem(video: VideoModel) {
        (adapter as? VideoAdapter)?.dispatchDislikeItem(video)
    }

    internal fun removeSpotlightAuthor(name: String) {
        (adapter as? VideoAdapter)?.dispatchDislikeUp(name)
    }

    override fun onDestroyView() {
        if (observingSpotlight) adapter?.unregisterAdapterDataObserver(spotlightObserver)
        recyclerView?.removeCallbacks(publishSpotlight)
        super.onDestroyView()
    }

    override fun initObserver() {
        super.initObserver()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 登录页弹出前就要接住账号变化，回到 STARTED 时也补查一次。
                launch { session.sessionState.collect { syncAccount() } }
                appEventHub.events.collectLatest { event ->
                    if (event == AppEventHub.Event.UserSessionChanged) syncAccount()
                }
            }
        }
    }

    private fun syncAccount() {
        if (!viewModel.resetIfAccountChanged()) return
        (parentFragment as? HomeFragment)?.onRecommendationsChanged(emptyList())
        resetAccountFeed()
    }
}
