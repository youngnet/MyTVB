package com.mytvb.core.ui.focus

import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.View
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class EntryFocusTest {
    private fun button(): View = mock(View::class.java, RETURNS_DEEP_STUBS).also {
        `when`(it.isAttachedToWindow).thenReturn(true)
        `when`(it.isShown).thenReturn(true)
        `when`(it.isFocusable).thenReturn(true)
        `when`(it.isEnabled).thenReturn(true)
    }

    @Test
    fun requestOnlySucceedsAfterButtonActuallyGetsFocus() {
        val play = button()
        `when`(play.requestFocus()).thenReturn(true)
        assertFalse(play.requestEntryFocus())
        `when`(play.isFocused).thenReturn(false, true)
        assertTrue(play.requestEntryFocus())
    }

    @Test
    fun disabledOrDetachedButtonDoesNotTakeFocus() {
        val play = button()
        `when`(play.isEnabled).thenReturn(false)
        assertFalse(play.requestEntryFocus())
        `when`(play.isEnabled).thenReturn(true)
        `when`(play.isAttachedToWindow).thenReturn(false)
        assertFalse(play.requestEntryFocus())
        verify(play, never()).requestFocus()
    }

    @Test
    fun alreadyFocusedTabIsLeftAlone() {
        val tab = button()
        `when`(tab.isFocused).thenReturn(true)
        assertTrue(tab.requestEntryFocus())
        verify(tab, never()).requestFocus()
    }

    @Test
    fun touchModeOnlyExitsOnTv() {
        val tab = button()
        `when`(tab.isInTouchMode).thenReturn(true)
        tab.resources.configuration.uiMode = Configuration.UI_MODE_TYPE_NORMAL
        assertFalse(tab.requestEntryFocus())
        verify(tab, never()).requestFocusFromTouch()

        `when`(tab.context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)).thenReturn(true)
        `when`(tab.isFocused).thenReturn(false, true)
        assertTrue(tab.requestEntryFocus())
        verify(tab).requestFocusFromTouch()
    }
}
