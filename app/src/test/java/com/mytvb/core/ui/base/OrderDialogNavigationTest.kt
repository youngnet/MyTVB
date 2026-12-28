package com.mytvb.core.ui.base

import android.view.KeyEvent
import android.view.View
import androidx.appcompat.app.AppCompatDialog
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.feature.home.HomeTabPrefs
import com.mytvb.feature.home.HomeTabsDialog
import com.mytvb.feature.player.controlbar.ControlBarButton
import com.mytvb.feature.player.controlbar.ControlBarOrderManageDialog
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito.*

class OrderDialogNavigationTest {
    // 只跳过 Android 窗口构造，方向、确认、长按、触屏拖动和保存都走弹窗自己的代码。
    private class Fixture(val home: Boolean) {
        val dialog: AppCompatDialog = if (home) mock(HomeTabsDialog::class.java, CALLS_REAL_METHODS)
            else mock(ControlBarOrderManageDialog::class.java, CALLS_REAL_METHODS)
        val list = mock(RecyclerView::class.java)
        private fun field(key: String) = dialog.javaClass.getDeclaredField(key).apply { isAccessible = true }
        private fun set(key: String, value: Any) = field(key).set(dialog, value)
        val tabs = HomeTabPrefs.allEntries().toMutableList()
        val buttons = ControlBarButton.entries.take(tabs.size).toMutableList()
        val adapter = mock(field("adapter").type) as RecyclerView.Adapter<*>
        val control = mock(View::class.java)
        val selection get() = field("selectedPosition").getInt(dialog)
        val moving get() = field("movingPosition").getInt(dialog)
        var commits = 0

        init {
            doNothing().`when`(dialog).dismiss()
            doReturn(tabs.size).`when`(adapter).itemCount
            doReturn(adapter).`when`(list).adapter
            doReturn(true).`when`(list).post(any())
            doReturn(true).`when`(list).isShown
            set("adapter", adapter)
            set("order", ReorderList(list))
            set("movingPosition", -1)
            set("dragPosition", -1)
            set("pendingConfirmDownTime", -1L)
            set(if (home) "entries" else "rows", if (home) tabs else buttons)
            set(if (home) "confirmButton" else "resetButton", control)
            val changed: () -> Unit = { commits++ }
            set(if (home) "onConfirmed" else "onChanged", changed)
        }

        fun key(code: Int, up: Boolean = false, repeat: Int = 0, cancelled: Boolean = false) {
            val e = mock(KeyEvent::class.java)
            doReturn(code).`when`(e).keyCode
            doReturn(if (up) KeyEvent.ACTION_UP else KeyEvent.ACTION_DOWN).`when`(e).action
            doReturn(12345L).`when`(e).downTime
            doReturn(repeat).`when`(e).repeatCount
            doReturn(cancelled).`when`(e).isCanceled
            assertTrue(dialog.dispatchKeyEvent(e))
        }

        fun ok(long: Boolean = false, cancelled: Boolean = false) {
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            if (long) key(KeyEvent.KEYCODE_DPAD_CENTER, repeat = 1)
            key(KeyEvent.KEYCODE_DPAD_CENTER, up = true, cancelled = cancelled)
        }

        fun drag(from: Int, to: Int) {
            val callback = dialog.javaClass.declaredClasses.single { it.simpleName == "DragCallback" }
                .getDeclaredConstructor(dialog.javaClass).apply { isAccessible = true }
                .newInstance(dialog) as ItemTouchHelper.Callback
            fun holder(position: Int) = spy(object : RecyclerView.ViewHolder(mock(View::class.java)) {}).also {
                doReturn(position).`when`(it).bindingAdapterPosition
            }
            val item = holder(from)
            callback.onSelectedChanged(item, ItemTouchHelper.ACTION_STATE_DRAG)
            assertTrue(callback.onMove(list, item, holder(to)))
            doReturn(to).`when`(item).bindingAdapterPosition
            callback.onSelectedChanged(null, ItemTouchHelper.ACTION_STATE_IDLE)
            callback.clearView(list, item)
        }
    }

    private fun withStore(test: (AppSettingsDataStore) -> Unit) {
        val settings = mock(AppSettingsDataStore::class.java)
        startKoin { modules(module { single { settings } }) }
        try {
            test(settings)
        } finally {
            stopKoin()
        }
    }

    private fun writes(store: AppSettingsDataStore) = mockingDetails(store).invocations
        .filter { it.method.name == "putStringBlocking" }.map { it.arguments.toList() }

    @Test fun footerAndResetAreKeyboardReachableAndStayOutsideTheRowRange() {
        val home = Fixture(true)
        repeat(home.tabs.size + 2) { home.key(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(home.tabs.size, home.selection)
        verify(home.control).isSelected = true
        home.key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(home.tabs.lastIndex, home.selection)
        val bar = Fixture(false)
        repeat(2) { bar.key(KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals(-1, bar.selection)
        verify(bar.control).isSelected = true
        bar.key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0, bar.selection)
        for (fixture in listOf(home, bar)) {
            verify(fixture.adapter, never()).notifyDataSetChanged()
            verify(fixture.list).post(any())
        }
    }

    @Test fun shortPressOnlyAppliesOnValidKeyUpAndLongPressNeverTogglesTheTab() {
        val f = Fixture(true)
        f.ok(cancelled = true)
        assertTrue(f.tabs.first().visible)
        f.ok()
        assertFalse(f.tabs.first().visible)
        f.ok(long = true)
        assertEquals(0, f.moving)
        val original = f.tabs.first()
        f.key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertSame(original, f.tabs[1])
        f.key(KeyEvent.KEYCODE_BACK)
        assertEquals(-1, f.moving)
        assertEquals(1, f.selection)
        verify(f.dialog, never()).dismiss()
        verify(f.adapter).notifyItemMoved(0, 1)
        verify(f.adapter, never()).notifyDataSetChanged()
    }

    @Test fun releaseAndRepeatsAfterDroppingARowCannotReenterMoveMode() {
        for (home in listOf(false, true)) {
            val f = Fixture(home)
            f.ok(long = true)
            assertEquals(0, f.moving)
            f.key(KeyEvent.KEYCODE_ENTER)
            f.key(KeyEvent.KEYCODE_ENTER, repeat = 1)
            f.key(KeyEvent.KEYCODE_ENTER, up = true)
            assertEquals(-1, f.moving)
            assertTrue(f.tabs[0].visible)
            verify(f.dialog, never()).dismiss()
        }
    }

    @Test fun tabDraftSavesOneCorrectlyOrderedCopyOnlyOnConfirmation() = withStore { settings ->
        val f = Fixture(true)
        f.ok()
        f.ok(long = true)
        f.key(KeyEvent.KEYCODE_DPAD_DOWN)
        f.ok()
        repeat(f.tabs.size - 1) { f.key(KeyEvent.KEYCODE_DPAD_DOWN) }
        f.ok(cancelled = true)
        assertTrue(writes(settings).isEmpty())
        f.ok()
        assertEquals(1, f.commits)
        assertEquals(listOf(HomeTabPrefs.KEY, f.tabs.joinToString(",") { "${it.id}:${if (it.visible) 1 else 0}" }),
            writes(settings).single())
        verify(f.dialog).dismiss()
    }

    @Test fun controlOrderSavesEachValidMoveAndIgnoresBoundaryKeys() = withStore { settings ->
        val f = Fixture(false)
        f.ok(long = true)
        f.key(KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(writes(settings).isEmpty())
        f.key(KeyEvent.KEYCODE_DPAD_DOWN)
        f.ok()
        assertEquals(1, f.selection)
        assertEquals(-1, f.moving)
        assertEquals(1, f.commits)
        assertEquals(ControlBarButton.PREVIOUS, f.buttons[1])
        val saved = writes(settings).single()
        assertEquals("player_control_bar_order", saved[0])
        val array = JSONObject(saved[1] as String).getJSONArray("order")
        assertEquals(f.buttons.map { it.key }, List(array.length()) { array.getString(it) })
        verify(f.adapter).notifyItemMoved(0, 1)
        verify(f.adapter, never()).notifyDataSetChanged()
    }

    @Test fun touchDragMaintainsOrdinalsAndKeepsIndependentSavePolicies() = withStore { settings ->
        val home = Fixture(true)
        val tab = home.tabs[1]
        home.drag(1, 5)
        assertSame(tab, home.tabs[5])
        assertTrue(writes(settings).isEmpty())
        val bar = Fixture(false)
        val button = bar.buttons[1]
        bar.drag(1, 5)
        assertEquals(button, bar.buttons[5])
        assertEquals(5, bar.selection)
        assertEquals(1, bar.commits)
        assertEquals(1, writes(settings).size)
        for (f in listOf(home, bar)) {
            verify(f.adapter).notifyItemRangeChanged(1, 5, ReorderList.Update.NUMBER)
            verify(f.adapter, never()).notifyDataSetChanged()
        }
    }
}
