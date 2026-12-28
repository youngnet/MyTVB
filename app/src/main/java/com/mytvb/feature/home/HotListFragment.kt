package com.mytvb.feature.home

import com.mytvb.R
import org.koin.androidx.viewmodel.ext.android.viewModel

class HotListFragment : VideoFeedFragment() {

    companion object {
        fun newInstance(): HotListFragment {
            return HotListFragment()
        }
    }

    private val viewModel: HotViewModel by viewModel()

    override val feedViewModel: VideoFeedViewModel
        get() = viewModel
    override val homeLabel = R.string.hot
    override val toastNonEmptyError: Boolean = true
    override val enableTvListFocusController: Boolean = true
}
