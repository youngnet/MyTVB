package com.mytvb.feature.radio.ui

import android.view.View
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.core.ui.focus.FocusAutoSwitch
import com.mytvb.databinding.CellRadioProvinceBinding
import com.mytvb.feature.radio.model.RadioGenre
import com.mytvb.feature.radio.model.RadioProvince
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.*

class RadioTabFocusTest {
    private val binding = mock(CellRadioProvinceBinding::class.java)
    private val tab = mock(AppCompatTextView::class.java, RETURNS_DEEP_STUBS)
    private val pending = mutableSetOf<Runnable>()
    private val selected = mutableListOf<String>()
    private var position = 1
    private val boundary = { true }

    @Before fun setup() {
        doReturn(tab).`when`(binding).root
        doReturn(null).`when`(tab).parent
        binding.javaClass.getField("tvRadioProvince").apply { isAccessible = true }.set(binding, tab)
        doReturn(true).`when`(tab).isAttachedToWindow
        doReturn(true).`when`(tab).isShown
        doReturn(true).`when`(tab).hasFocus()
        doReturn(true).`when`(tab).hasWindowFocus()
        doAnswer { pending.add(it.getArgument(0)) }.`when`(tab).postDelayed(any(), eq(300L))
        doAnswer { pending.remove(it.getArgument<Runnable>(0)) }.`when`(tab).removeCallbacks(any())
        val settings = mock(AppSettingsDataStore::class.java)
        doReturn("开").`when`(settings).getCachedString(FocusAutoSwitch.KEY, "关")
        startKoin { modules(module { single { settings } }) }
    }

    @After fun release() = stopKoin()

    private fun focus() {
        val event = mockingDetails(tab).invocations.last { it.method.name == "setOnFocusChangeListener" }
        (event.arguments.first() as View.OnFocusChangeListener).onFocusChange(tab, true)
    }

    private fun click() {
        val event = mockingDetails(tab).invocations.last { it.method.name == "setOnClickListener" }
        (event.arguments.first() as View.OnClickListener).onClick(tab)
    }

    private fun <T : RecyclerView.ViewHolder> holder(adapter: Any, type: Class<T>): T =
        mock(type, withSettings().useConstructor(adapter, binding).defaultAnswer(CALLS_REAL_METHODS)).also {
            doAnswer { position }.`when`(it).bindingAdapterPosition
        }

    @Test fun replacingProvincesBeforeDwellCannotSelectTheReplacementAtTheSameIndex() {
        val adapter = spy(RadioProvinceAdapter({ selected += it.code }, boundary, boundary, boundary, boundary))
        doNothing().`when`(adapter).notifyDataSetChanged()
        val live = holder(adapter, RadioProvinceAdapter.ViewHolder::class.java)
        val initial = listOf(RadioProvince("01", "甲"), RadioProvince("02", "乙"))
        adapter.submitProvinces(initial, "01")
        adapter.onBindViewHolder(live, position)
        focus()
        val old = pending.single()
        adapter.submitProvinces(listOf(initial.first(), RadioProvince("03", "丙")), "01")
        assertTrue(pending.isEmpty())
        old.run()
        assertTrue(selected.isEmpty())
        adapter.onBindViewHolder(live, position)
        focus()
        pending.single().run()
        assertEquals(listOf("03"), selected)
    }

    @Test fun genreChangesIgnoreAReusedCellAndAnExplicitClickCancelsDwell() {
        val adapter = spy(RadioGenreAdapter({ selected += it.id }, boundary, boundary, boundary, boundary))
        doNothing().`when`(adapter).notifyDataSetChanged()
        holder(adapter, RadioGenreAdapter.ViewHolder::class.java)
        val genres = listOf(RadioGenre("a", "甲"), RadioGenre("b", "乙"), RadioGenre("c", "丙"))
        adapter.submitGenres(genres, "a")
        focus()
        val first = pending.single()
        pending.clear()
        position = 2
        first.run()
        assertTrue(selected.isEmpty())
        focus()
        val second = pending.single()
        click()
        assertTrue(pending.isEmpty())
        second.run()
        assertEquals(listOf("c"), selected)
    }

    @Test fun unchangedListKeepsTheDwellButRecyclingOrDetachingDropsIt() {
        val adapter = spy(RadioGenreAdapter({ selected += it.id }, boundary, boundary, boundary, boundary))
        doNothing().`when`(adapter).notifyDataSetChanged()
        val live = holder(adapter, RadioGenreAdapter.ViewHolder::class.java)
        val genres = listOf(RadioGenre("a", "甲"), RadioGenre("b", "乙"))
        adapter.submitGenres(genres, "a")
        focus()
        val first = pending.single()
        adapter.submitGenres(genres.toList(), "a")
        assertSame(first, pending.single())
        adapter.onViewRecycled(live)
        assertTrue(pending.isEmpty())
        focus()
        adapter.onDetachedFromRecyclerView(mock(RecyclerView::class.java))
        assertTrue(pending.isEmpty())
        first.run()
        assertTrue(selected.isEmpty())
    }
}
