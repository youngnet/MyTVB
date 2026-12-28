package com.mytvb.feature.kids

import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import androidx.recyclerview.widget.DiffUtil
import android.os.SystemClock
import android.text.format.DateUtils
import android.util.TypedValue
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import androidx.recyclerview.widget.LinearLayoutManager
import com.mytvb.core.ui.base.isPortraitScreen
import com.mytvb.network.NetworkManager
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.annotation.OptIn
import androidx.core.view.children
import androidx.core.view.doOnNextLayout
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.MyBLBLApplication
import androidx.appcompat.content.res.AppCompatResources
import com.mytvb.R
import com.mytvb.core.common.content.TeenModeTimer
import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.log.AppLog
import com.mytvb.core.common.settings.ExitDoubleConfirm
import com.mytvb.core.ui.base.AppToast
import com.mytvb.core.ui.base.BaseActivity
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.base.adaptiveSpanCount
import com.mytvb.core.ui.focus.VideoCardFocusHelper
import com.mytvb.core.ui.focus.requestEntryFocus
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.databinding.ActivityKidBinding
import com.mytvb.databinding.ItemKidVideoBinding
import com.mytvb.feature.settings.showMinorProtectionVerifyDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KidCard.listKey get() = "$seasonId/${if (playlistEpisode > 0) playlistEpisode else startEpisode}/$aid/$cid"

/** 以外层列表判断首行，横排模块里的任意一列都走同一条返回路径。 */
internal fun focusAboveKidList(grid: RecyclerView, actions: ViewGroup, focusTab: () -> Boolean): Boolean {
    if (actions.hasFocus()) return focusTab()
    val row = grid.focusedChild ?: return false
    if (!VideoCardFocusHelper.isAtTopEdge(row)) return false
    return actions.children.any { it.requestEntryFocus() } || focusTab()
}

@OptIn(UnstableApi::class)
class KidActivity : BaseActivity<ActivityKidBinding>() {
    private lateinit var daily: KidDailyTimer
    private lateinit var repository: KidFeedRepository
    private lateinit var adapter: CardAdapter
    private var moduleAdapter: KidModuleAdapter? = null
    private lateinit var preview: KidPreview
    private var feedJob: Job? = null
    private var playJob: Job? = null
    private var ticker: Job? = null
    private var player: KidPlayer? = null
    private var selected = -1
    private var hasMore = false
    private var regions = emptyList<KidRegion>()
    private var current: KidRegion? = null
    private var dialog: Dialog? = null
    private var lockedDay = Long.MIN_VALUE
    private var exitTime = 0L

    private companion object {
        const val VISIBLE = "kids_visible_regions"
        const val EXIT_INTERVAL_MS = 2000L
    }

    override val isKidScreen = true
    override fun getViewBinding() = ActivityKidBinding.inflate(layoutInflater)

    override fun initView() {
        (application as MyBLBLApplication).ensureDataRuntimeReady("kids")
        daily = KidDailyTimer(applicationContext, KidDailyPolicy.read(appSettings))
        repository = KidFeedRepository(applicationContext, daily)
        preview = KidPreview(binding, repository, lifecycleScope)
        styleTitle()
        adapter = CardAdapter(
            play = { card -> play(repository.cards.indexOf(card)) },
            focus = { card, focused ->
                if (binding.previewBox.isVisible && player == null && playJob?.isActive != true) {
                    if (focused) preview.show(card, true) else preview.stop()
                }
            }
        )
        binding.backToRows.setOnClickListener { backToRows() }
        binding.editList.setOnClickListener { managePlaylist() }
        binding.grid.apply {
            layoutManager = GridLayoutManager(this@KidActivity, resources.adaptiveSpanCount())
            adapter = this@KidActivity.adapter
            itemAnimator = null
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0 && hasMore && !view.canScrollVertically(1)) load(false)
                }
            })
        }
        binding.next.isVisible = false
        binding.manage.setOnClickListener {
            if (regions.isEmpty()) reloadTabs()
            else dialog = showMinorProtectionVerifyDialog(immersive = true) {
                if (repository.isCurrent() && !binding.dailyLock.root.isVisible) manageTabs()
            }
        }
        binding.refresh.setOnClickListener { reloadTabs() }
        binding.next.setOnClickListener { load(false) }
        binding.exit.setOnClickListener { verifyExit() }
        binding.dailyLock.exitKids.setOnClickListener { verifyExit() }
        binding.dailyLock.unlockToday.setOnClickListener {
            val day = daily.day
            dialog = showMinorProtectionVerifyDialog(immersive = true) {
                if (!isFinishing && repository.isCurrent()) {
                    daily.unlockToday(day)
                    refreshDailyLock()
                }
            }
        }
        binding.refresh.requestFocus()
        onBackPressedDispatcher.addCallback(this) {
            when {
                binding.dailyLock.root.isVisible -> requestAppExit()
                player?.onBack() == true -> Unit
                player != null || playJob?.isActive == true -> stopVideo()
                repository.link != null -> backToRows()
                binding.grid.hasFocus() && focusCurrentTab() -> exitTime = 0L
                else -> requestAppExit()
            }
        }
    }

    private fun focusCurrentTab(): Boolean =
        binding.tabs.findViewWithTag<View>(current)?.requestFocus() == true

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && current != null &&
            focusAboveKidList(binding.grid, binding.actions, ::focusCurrentTab)
        ) return true
        return super.onKeyDown(keyCode, event)
    }

    /** 标志只占用标题行的空余宽度，加载更多出现或字号放大时优先保留文字。 */
    private fun styleTitle() = with(binding.kidTitle) {
        val logo = AppCompatResources.getDrawable(context, R.drawable.spotlight_logo) ?: return@with
        val size = resources.getDimensionPixelSize(R.dimen.px54).coerceAtMost(lineHeight)
        logo.setBounds(0, 0, size, size)
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val space = width - paint.measureText(text.toString()) - compoundDrawablePadding
            val showLogo = space >= size
            if (showLogo != (compoundDrawablesRelative[0] != null)) {
                setCompoundDrawablesRelative(logo.takeIf { showLogo }, null, null, null)
            }
        }
    }

    private fun reloadTabs() {
        if (player != null) return
        feedJob?.cancel()
        playJob?.cancel()
        hasMore = false
        binding.next.isVisible = false
        val preferred = current?.id
        clearTab()
        regions = emptyList()
        binding.tabs.removeAllViews()
        feedJob = lifecycleScope.launch {
            status(R.string.kid_loading)
            catchingRequest { repository.regions() }.onSuccess {
                regions = it
                feedJob = null
                showTabs(preferred)
            }.onFailure {
                AppLog.w("KidFeed", "region failed: ${it.javaClass.simpleName}")
                status(R.string.kid_unavailable)
                binding.refresh.requestFocus()
            }
        }
    }

    private fun clearTab() {
        feedJob?.cancel()
        playJob?.cancel()
        selected = -1
        current = null
        repository.select(null)
        preview.stop()
        moduleAdapter = null
        binding.grid.adapter = null
        binding.previewBox.isVisible = false
        binding.actions.isVisible = false
        adapter.replace(emptyList())
    }

    private fun visibleTabs() = KidCatalog.visible(regions, appSettings.getCachedStringSet(VISIBLE))

    private fun manageTabs() {
        val selectedIds = visibleTabs().map { it.id }.toSet()
        val checks = BooleanArray(regions.size) { regions[it].id in selectedIds }
        val chooser = AlertDialog.Builder(this, R.style.KidDialogTheme)
            .setTitle(R.string.kid_manage)
            .setMultiChoiceItems(regions.map { it.name }.toTypedArray(), checks) { _, index, value ->
                checks[index] = value
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.confirm, null)
            .show()
        dialog = chooser
        chooser.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (checks.none { it }) {
                AppToast.show(this, getString(R.string.kid_pick_one))
                return@setOnClickListener
            }
            val ids = regions.filterIndexed { index, _ -> checks[index] }.map { it.id.toString() }.toSet()
            appSettings.putStringSetBlocking(VISIBLE, ids)
            chooser.dismiss()
            showTabs(current?.id)
        }
    }

    private fun showTabs(preferred: Long?) {
        clearTab()
        binding.tabs.removeAllViews()
        val visible = visibleTabs()
        val initial = visible.find { it.id == preferred }
            ?: visible.find { it.source == KidSource.FEATURED } ?: visible.firstOrNull()
        if (initial == null) {
            binding.next.isVisible = false
            status(R.string.kid_no_selection)
            binding.manage.requestFocus()
            return
        }
        val px = resources.getDimensionPixelSize(R.dimen.px16)
        for ((index, region) in visible.withIndex()) {
            val tab = ScaledTextView(this).apply {
                text = region.name
                tag = region
                isFocusable = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.px32))
                setBackgroundResource(R.drawable.bg_kid_tab)
                setPadding(px * 2, px, px * 2, px)
                setTextColor(resources.getColorStateList(R.color.kid_label, theme))
                setOnFocusChangeListener { view, gain ->
                    if (gain && region != current) view.postDelayed({
                        if (view.hasFocus() && region != current && view.isAttachedToWindow && player == null) {
                            selectTab(region)
                        }
                    }, 210)
                }
                setOnClickListener { selectTab(region) }
            }
            binding.tabs.addView(tab, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (index > 0) marginStart = px
            })
        }
        selectTab(initial)
        binding.tabs.getChildAt(visible.indexOf(initial)).requestFocus()
    }

    private fun selectTab(region: KidRegion) {
        clearTab()
        current = region
        repository.select(region)
        for (i in 0 until binding.tabs.childCount) {
            val tab = binding.tabs.getChildAt(i)
            tab.isSelected = tab.tag == region
        }
        bindPage()
        binding.editList.isEnabled = false
        hasMore = false
        if (region.source == KidSource.UNKNOWN) return status(R.string.kid_unsupported)
        load(true)
    }

    private fun requestAppExit() {
        val now = SystemClock.elapsedRealtime()
        if (!ExitDoubleConfirm.enabled(appSettings) || (exitTime != 0L && now - exitTime <= EXIT_INTERVAL_MS)) {
            finish()
        } else {
            exitTime = now
            AppToast.show(this, getString(R.string.app_exit))
        }
    }

    private fun verifyExit() {
        dialog = showMinorProtectionVerifyDialog(immersive = true) { KidMode.switch(this, enabled = false) }
    }

    /** 达限时先遮住页面，再释放预览和播放器。后台返回和午夜换日也走同一入口。 */
    private fun refreshDailyLock(starting: Boolean = false, playing: Boolean = false): Boolean {
        val lock = binding.dailyLock
        // 每次前台检查也核对播放器的实际状态，避免漏掉播放或暂停回调。
        val blocked = daily.update(if (playing) KidTimePhase.PLAYING else KidTimePhase.IDLE)
        if (blocked && (!lock.root.isVisible || lockedDay != daily.day)) {
            // 校时后仍可能达限，旧日期打开的验证框也要失效。
            lockedDay = daily.day
            lock.dailyMessage.text = getString(
                if (daily.dateRolledBack) R.string.kid_daily_clock_changed else R.string.kid_daily_message,
                daily.policy.limitMinutes
            )
            lock.root.isVisible = true
            binding.browse.isVisible = false
            dialog?.dismiss()
            feedJob?.cancel()
            preview.stop()
            stopVideo()
            lock.root.doOnPreDraw {
                if (lock.root.isShown) lock.unlockToday.requestEntryFocus()
            }
        } else if (!blocked && lock.root.isVisible) {
            dialog?.dismiss()
            lock.root.isVisible = false
            binding.browse.isVisible = true
            binding.refresh.requestFocus()
            reloadTabs()
        } else if (!blocked && starting &&
            (current == null || repository.cards.isEmpty() && repository.sections.isEmpty())) {
            reloadTabs()
        }
        return blocked
    }

    override fun onStart() {
        super.onStart()
        if (modeRedirected) return
        ticker?.cancel()
        if (!repository.isCurrent()) return reloadSession()
        refreshDailyLock(starting = true)
        ticker = lifecycleScope.launch {
            var seconds = 0
            while (isActive) {
                delay(daily.nextCheckMs)
                if (!repository.isCurrent()) {
                    reloadSession()
                    break
                }
                val playing = player?.isPlaying == true || preview.playing
                if (refreshDailyLock(playing = playing)) continue
                if (playing && ++seconds % 15 == 0) TeenModeTimer.tick()
                if (TeenModeTimer.isResting()) {
                    preview.stop()
                    if (player != null || playJob?.isActive == true) stopVideo()
                    status()
                } else if (resting) status()
            }
        }
    }

    private fun reloadSession() {
        binding.root.isVisible = false
        feedJob?.cancel()
        stopVideo()
        recreate()
    }

    override fun onStop() {
        dialog?.dismiss()
        dialog = null
        ticker?.cancel()
        feedJob?.cancel()
        if (!modeRedirected) {
            preview.stop()
            stopVideo()
            val closed = isFinishing || isChangingConfigurations || !repository.isCurrent()
            daily.update(if (closed) KidTimePhase.CLOSED else KidTimePhase.BACKGROUND)
            // 全计时按实际经过时长结算，切后台不运行播放器，不另起后台服务。
            if (!closed && daily.counting) {
                ticker = lifecycleScope.launch {
                    while (isActive && daily.counting) {
                        delay(KidDailyTimer.CHECKPOINT_MS)
                        daily.update()
                    }
                }
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        ticker?.cancel()
        if (::daily.isInitialized) daily.update(KidTimePhase.CLOSED)
        super.onDestroy()
    }

    private var resting = false
    private fun status(message: Int = 0) {
        val rest = TeenModeTimer.consumeBlockReason(this)
        resting = rest != null
        binding.status.text = rest ?: if (message == 0) "" else getString(message)
        binding.status.isVisible = binding.status.text.isNotEmpty()
    }

    override fun recreateOnOrientationChange() = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (modeRedirected || !::preview.isInitialized) return
        val grid = binding.grid
        val manager = grid.layoutManager as? GridLayoutManager ?: return
        manager.spanCount = columns()
        if (binding.previewBox.isVisible == showPreview) return
        binding.previewBox.isVisible = showPreview
        if (!showPreview) {
            preview.stop()
        } else if (player == null && playJob?.isActive != true) {
            val focused = grid.focusedChild?.let(grid::getChildAdapterPosition)
                ?.let(adapter.items::getOrNull)
            (focused ?: adapter.items.firstOrNull())?.let { preview.show(it, focused != null) }
        }
    }

    private val showPreview get() = current?.source == KidSource.DISCOVER && !resources.isPortraitScreen()

    private fun columns() = when {
        showPreview -> 1
        current?.source == KidSource.PLAYLIST -> if (resources.isPortraitScreen()) 2 else 4
        else -> resources.adaptiveSpanCount()
    }

    private fun bindPage() {
        val discover = showPreview
        val playlist = current?.source == KidSource.PLAYLIST
        val link = repository.link
        binding.actions.isVisible = playlist || link != null
        binding.backToRows.isVisible = link != null
        binding.editList.isVisible = playlist
        binding.heading.text = link?.title.orEmpty()
        binding.next.isVisible = paged
        binding.previewBox.isVisible = discover
        val rows = moduleAdapter.takeIf { link == null }
        binding.grid.adapter = null
        if (rows != null) {
            binding.grid.layoutManager = LinearLayoutManager(this)
            binding.grid.adapter = rows
            return
        }
        binding.grid.layoutManager = GridLayoutManager(this, columns())
        binding.grid.adapter = adapter
        if (discover) repository.cards.firstOrNull()?.let { preview.show(it, false) }
    }

    private fun openEntry(entry: KidEntry) {
        when (entry) {
            is KidCard -> {
                val index = repository.cards.indexOfFirst { it.seasonId == entry.seasonId }
                if (index >= 0) play(index)
            }
            is KidLink -> {
                playJob?.cancel()
                selected = -1
                adapter.replace(emptyList())
                repository.openLink(entry)
                hasMore = false
                bindPage()
                binding.backToRows.requestFocus()
                load(true)
            }
        }
    }

    private fun backToRows() {
        feedJob?.cancel()
        playJob?.cancel()
        selected = -1
        repository.closeLink()
        hasMore = false
        status()
        bindPage()
        moduleAdapter?.restore(binding.grid)
    }

    private fun managePlaylist() {
        val key = playlistKey ?: return status(R.string.kid_playlist_login)
        val all = repository.cards.toList()
        if (all.isEmpty()) return
        dialog = showMinorProtectionVerifyDialog(immersive = true) {
            if (!repository.isCurrent() || playlistKey != key || binding.dailyLock.root.isVisible) {
                return@showMinorProtectionVerifyDialog
            }
            val hidden = appSettings.getCachedStringSet(key).toMutableSet()
            val checks = BooleanArray(all.size) { all[it].listKey !in hidden }
            dialog = AlertDialog.Builder(this, R.style.KidDialogTheme)
                .setTitle(R.string.kid_choose_list)
                .setMultiChoiceItems(all.map { it.title }.toTypedArray(), checks) { _, i, checked ->
                    checks[i] = checked
                }
                .setPositiveButton(R.string.confirm) { _, _ ->
                    if (repository.isCurrent() && playlistKey == key) {
                        all.forEachIndexed { i, card ->
                            if (checks[i]) hidden.remove(card.listKey) else hidden.add(card.listKey)
                        }
                        appSettings.putStringSetBlocking(key, hidden)
                        adapter.replace(visibleCards())
                        status(if (adapter.itemCount == 0) R.string.kid_empty else 0)
                    }
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private val paged get() = current?.paged == true || repository.link?.target == KidTarget.INDEX
    private val playlistKey get() = NetworkManager.currentMid()?.let { "kid_hidden_playlist_$it" }

    private fun visibleCards(): List<KidCard> {
        if (current?.source != KidSource.PLAYLIST) return repository.cards
        val hidden = playlistKey?.let { appSettings.getCachedStringSet(it) }.orEmpty()
        return repository.cards.filter { it.listKey !in hidden }
    }

    private fun load(replace: Boolean) {
        val tab = current ?: return
        if (!replace && (!paged || repository.cards.isEmpty())) return
        if (feedJob?.isActive == true || playJob?.isActive == true || player != null) return
        feedJob = lifecycleScope.launch {
            if (replace) status(R.string.kid_loading)
            val start = adapter.itemCount
            catchingRequest { repository.load(replace) }.onSuccess { added ->
                hasMore = paged && added > 0
                val grouped = repository.link == null && repository.sections.isNotEmpty()
                if (grouped) {
                    moduleAdapter = KidModuleAdapter(repository.sections, ::openEntry)
                    bindPage()
                } else {
                    adapter.replace(visibleCards())
                    if (replace && binding.previewBox.isVisible) {
                        repository.cards.firstOrNull()?.let { preview.show(it, false) }
                    }
                }
                binding.editList.isEnabled = repository.cards.isNotEmpty()
                if (replace) binding.grid.scrollToPosition(0)
                status(when {
                    grouped -> 0
                    adapter.itemCount == 0 && repository.link?.target == KidTarget.RECENT -> R.string.kid_empty_recent
                    adapter.itemCount == 0 -> R.string.kid_empty
                    added == 0 -> R.string.kid_end
                    else -> 0
                })
                if (added > 0 && (!replace && binding.next.hasFocus() || replace && repository.link != null)) {
                    focusCard(if (replace) 0 else start)
                }
            }.onFailure {
                if (replace && binding.browse.isVisible) binding.refresh.requestFocus()
                AppLog.w("KidFeed", "region=${tab.id} failed: ${it.javaClass.simpleName}")
                status(when {
                    it is KidFeedRepository.LoginRequired -> R.string.kid_playlist_login
                    tab.source == KidSource.PLAYLIST -> R.string.kid_playlist_error
                    else -> R.string.kid_unavailable
                })
            }
        }
    }

    private fun focusCard(index: Int) {
        if (moduleAdapter != null && binding.grid.adapter === moduleAdapter) {
            moduleAdapter?.restore(binding.grid)
            return
        }
        if (index !in adapter.items.indices) return
        binding.grid.scrollToPosition(index)
        binding.grid.doOnNextLayout {
            if (player == null && !isFinishing && binding.grid.adapter === adapter && hasWindowFocus()) {
                binding.grid.findViewHolderForAdapterPosition(index)?.itemView?.requestFocus()
                    ?: binding.grid.requestFocus()
            }
        }
    }

    private fun play(index: Int) {
        if (player != null || playJob?.isActive == true) return
        feedJob?.cancel()
        val card = repository.cards.getOrNull(index) ?: return
        if (!repository.canPlay(card)) return status(R.string.kid_play_failed)
        preview.stop()
        selected = index
        playJob = lifecycleScope.launch {
            status(R.string.kid_busy)
            catchingRequest {
                val episodes = if (card.seasonId > 0 && card.playlistEpisode == 0L) {
                    repository.episodes(card)
                } else emptyList()
                check(repository.canPlay(card))
                val queue = KidPlaybackQueue.forCard(card, visibleCards(), episodes)
                val session = KidPlayer(this@KidActivity, binding.video, repository, queue, ::stopVideo)
                player = session
                binding.browse.isVisible = false
                session.start()
            }.onFailure {
                AppLog.w("KidFeed", "play failed: ${it.javaClass.simpleName}")
                stopVideo(R.string.kid_play_failed)
            }
        }
    }

    private fun stopVideo(message: Int = 0) {
        playJob?.cancel()
        val old = player
        player = null
        val target = old?.currentCard ?: repository.cards.getOrNull(selected)
        old?.release()
        binding.browse.isVisible = !binding.dailyLock.root.isVisible
        status(message)
        if (target != null && !isFinishing && binding.browse.isShown) {
            focusCard(adapter.items.indexOf(target))
        }
        selected = -1
    }

    private class CardAdapter(
        private val play: (KidCard) -> Unit,
        private val focus: (KidCard, Boolean) -> Unit
    ) : RecyclerView.Adapter<CardAdapter.Holder>() {
        class Holder(val views: ItemKidVideoBinding) : RecyclerView.ViewHolder(views.root)

        var items = emptyList<KidCard>()
            private set

        fun replace(cards: List<KidCard>) {
            val before = items
            val after = cards.toList()
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = before.size
                override fun getNewListSize() = after.size
                override fun areItemsTheSame(old: Int, new: Int) = before[old].listKey == after[new].listKey
                override fun areContentsTheSame(old: Int, new: Int) = before[old] == after[new]
            }, false)
            items = after
            diff.dispatchUpdatesTo(this)
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val views = ItemKidVideoBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            val holder = Holder(views)
            views.root.setOnClickListener { items.getOrNull(holder.bindingAdapterPosition)?.let(play) }
            views.root.setOnFocusChangeListener { view, gain ->
                view.animateKidFocus(gain)
                items.getOrNull(holder.bindingAdapterPosition)?.let { focus(it, gain) }
            }
            return holder
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val card = items[position]
            with(holder.views) {
                title.text = card.title
                section.text = card.section
                section.isVisible = card.section.isNotBlank()
                duration.isVisible = card.seconds > 0 || card.badge.isNotBlank()
                duration.text = card.badge.ifBlank { DateUtils.formatElapsedTime(card.seconds.coerceAtLeast(0)) }
                ImageLoader.loadVideoCover(cover, card.cover)
            }
        }
    }
}
