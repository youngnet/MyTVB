package com.mytvb.feature.settings

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyPinInputTest {
    @Test fun remoteAndNumberPadUseTheSameDigitsAndLeaveNavigationAlone() {
        for (digit in 0..9) {
            assertEquals(digit, familyPinDigit(KeyEvent.KEYCODE_0 + digit))
            assertEquals(digit, familyPinDigit(KeyEvent.KEYCODE_NUMPAD_0 + digit))
        }
        for (key in listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_NUMPAD_ENTER
        )) assertNull(familyPinDigit(key))
    }

    @Test fun parentalSettingsAlsoRequireVerificationOutsideTheTeenCategory() {
        assertTrue(protectedSettingKeys.containsAll(listOf(
            KEY_FAMILY_PIN, KEY_KID_FEED, KEY_KID_DAILY_LIMIT, KEY_KID_DAILY_MODE,
            KEY_MINOR_PROTECTION, KEY_WATCH_TIME_LIMIT, KEY_REST_TIME_LIMIT,
            KEY_PSAS_ENABLED, KEY_PSAS_INTERVAL
        )))
    }
}
