package com.mytvb.feature.player

import android.view.View
import android.view.ViewTreeObserver
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.mytvb.R
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.core.ui.base.ScaledTextView
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.databinding.PlayerEpisodeTrayBinding
import org.junit.Assert.*
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.*

class EpisodeRangeFocusTest {
    private val pending = mutableMapOf<Runnable, Long>()
    private var now = 0L
    private val layout = mock(LinearLayoutManager::class.java)
    private val tray = mock(PlayerEpisodeTray::class.java, CALLS_REAL_METHODS)
    private val ranges = mock(LinearLayout::class.java)
    private val settings = mock(AppSettingsDataStore::class.java)

    private fun set(owner: Any, name: String, value: Any) {
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)
    }

    private fun withRanges(enabled: Boolean = true, run: (List<ScaledTextView>) -> Unit) {
        val context = mock(AppCompatActivity::class.java, RETURNS_DEEP_STUBS)
        doReturn("").`when`(context).getString(R.string.choose_episode)
        val binding = mock(PlayerEpisodeTrayBinding::class.java)
        set(binding, "ranges", ranges)
        set(binding, "rangeScroll", mock(HorizontalScrollView::class.java))
        set(binding, "title", mock(TextView::class.java))
        set(tray, "activity", context)
        set(tray, "rowLayout", layout)
        set(tray, "binding", binding)
        set(tray, "title", "合集")
        val episode = mock(VideoPlayerViewModel.PlayableEpisode::class.java)
        set(tray, "pages", List(101) { SeasonArchiveGrouping.ArchivePage(it, episode) })
        doReturn(if (enabled) "开" else "关").`when`(settings).getCachedString(FocusAutoSwitch.KEY, "关")
        startKoin { modules(module { single { settings } }) }
        try {
            mockConstruction(ScaledTextView::class.java) { tab, _ ->
                doReturn(true).`when`(tab).isAttachedToWindow
                doReturn(true).`when`(tab).isShown
                doReturn(true).`when`(tab).hasWindowFocus()
                doReturn(mock(ViewTreeObserver::class.java)).`when`(tab).viewTreeObserver
                doAnswer { pending[it.getArgument(0)] = now + it.getArgument<Long>(1); true }
                    .`when`(tab).postDelayed(any(), anyLong())
                doAnswer { pending.remove(it.getArgument<Runnable>(0)) != null }.`when`(tab).removeCallbacks(any())
            }.use { tabs ->
                PlayerEpisodeTray::class.java.getDeclaredMethod("buildRanges").apply { isAccessible = true }.invoke(tray)
                val entries = tabs.constructed()
                assertEquals(3, entries.size)
                entries.forEachIndexed { i, view -> doReturn(view).`when`(ranges).getChildAt(i) }
                set(tray, "activeRange", 0)
                run(entries)
            }
        } finally {
            stopKoin()
        }
    }

    private fun View.focus(value: Boolean) {
        val listener = mockingDetails(this).invocations.single { it.method.name == "setOnFocusChangeListener" }
        doReturn(value).`when`(this).hasFocus()
        (listener.arguments[0] as View.OnFocusChangeListener).onFocusChange(this, value)
    }

    private fun advance(ms: Long) {
        now += ms
        pending.filterValues { it <= now }.keys.forEach { if (pending.remove(it) != null) it.run() }
    }

    @Test fun returningToTheSameRangeRequiresAFreshFullDwell() = withRanges { tabs ->
        tabs[1].focus(true)
        advance(100)
        tabs[1].focus(false)
        tabs[2].focus(true)
        advance(100)
        tabs[2].focus(false)
        tabs[1].focus(true)
        advance(299)
        verifyNoInteractions(layout)
        advance(1)
        verify(layout).scrollToPositionWithOffset(50, 0)
        assertTrue(pending.isEmpty())
    }

    @Test fun repeatedPassesLeaveOnlyTheLastVisibleTargetQueued() = withRanges { tabs ->
        repeat(100) {
            tabs[1].focus(true)
            tabs[1].focus(false)
        }
        tabs[2].focus(true)
        assertEquals(1, pending.size)
        advance(300)
        verify(layout).scrollToPositionWithOffset(100, 0)
    }

    @Test fun hiddenWindowCannotAdvanceAndAlreadySelectedTabDoesNotStartATimer() = withRanges { tabs ->
        tabs[0].focus(true)
        assertTrue(pending.isEmpty())
        tabs[1].focus(true)
        doReturn(false).`when`(tabs[1]).hasWindowFocus()
        advance(300)
        verifyNoInteractions(layout)
    }

    @Test fun disabledAutomaticSwitchNeverSchedulesNavigation() = withRanges(enabled = false) { tabs ->
        tabs[1].focus(true)
        assertTrue(pending.isEmpty())
    }
}
