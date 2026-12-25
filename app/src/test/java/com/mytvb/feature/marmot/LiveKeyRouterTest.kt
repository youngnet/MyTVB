package com.mytvb.feature.marmot

import android.view.KeyEvent.*
import com.mytvb.feature.marmot.LiveKeyRouter.Action.*
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveKeyRouterTest {
    private val keys = LiveKeyRouter()

    @Test fun menuOpensOnceAndNeverLeaksItsRelease() {
        assertEquals(OPEN_LIST, keys.down(KEYCODE_DPAD_LEFT, false, false, false))
        assertEquals(CONSUME, keys.up(KEYCODE_DPAD_LEFT))
        assertEquals(PASS, keys.up(KEYCODE_DPAD_LEFT))
        assertEquals(CONSUME, keys.down(KEYCODE_MENU, true, true, false))
        assertEquals(CLOSE_LIST, keys.down(KEYCODE_MENU, false, true, false))
        assertEquals(CONSUME, keys.up(KEYCODE_MENU))
    }

    @Test fun confirmDoesNotClickTheNewlyFocusedButton() {
        assertEquals(OPEN_CONTROLS, keys.down(KEYCODE_ENTER, false, false, false))
        assertEquals(CONSUME, keys.up(KEYCODE_ENTER))
        assertEquals(CLICK, keys.down(KEYCODE_DPAD_CENTER, false, false, true))
        assertEquals(CONSUME, keys.up(KEYCODE_DPAD_CENTER))
        assertEquals(PASS, keys.down(KEYCODE_ENTER, false, true, true))
    }

    @Test fun backIsAlwaysDelegatedAndOnlyBareArrowsSwitchChannels() {
        for (menu in listOf(false, true)) for (controls in listOf(false, true)) {
            assertEquals(PASS, keys.down(KEYCODE_BACK, false, menu, controls))
            assertEquals(PASS, keys.up(KEYCODE_BACK))
            val expected = if (menu) PASS else if (controls) NAVIGATE else CHANNEL
            assertEquals(expected, keys.down(KEYCODE_DPAD_UP, true, menu, controls))
            assertEquals(expected, keys.down(KEYCODE_DPAD_DOWN, false, menu, controls))
        }
    }
}
