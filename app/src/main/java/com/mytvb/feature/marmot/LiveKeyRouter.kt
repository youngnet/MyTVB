package com.mytvb.feature.marmot

import android.view.KeyEvent.*

/** 先分发频道层，再分发控制层。BACK 始终由 Activity 的返回回调处理。 */
internal class LiveKeyRouter {
    enum class Action { PASS, CONSUME, OPEN_LIST, CLOSE_LIST, OPEN_CONTROLS, NAVIGATE, CLICK, CHANNEL }
    private var consumeLeft = false
    private var consumeOk = false

    fun up(key: Int): Action {
        when (key) {
            KEYCODE_MENU -> return Action.CONSUME
            KEYCODE_DPAD_LEFT -> if (consumeLeft) {
                consumeLeft = false
                return Action.CONSUME
            }
            KEYCODE_ENTER, KEYCODE_DPAD_CENTER -> if (consumeOk) {
                consumeOk = false
                return Action.CONSUME
            }
        }
        return Action.PASS
    }

    fun down(key: Int, repeat: Boolean, menu: Boolean, controls: Boolean): Action {
        if (key == KEYCODE_MENU) return when {
            repeat -> Action.CONSUME
            menu -> Action.CLOSE_LIST
            else -> Action.OPEN_LIST
        }
        if (menu) return Action.PASS
        return when (key) {
            KEYCODE_DPAD_CENTER, KEYCODE_ENTER -> {
                consumeOk = true
                if (controls) Action.CLICK else Action.OPEN_CONTROLS
            }
            KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN -> if (controls) Action.NAVIGATE else Action.CHANNEL
            KEYCODE_DPAD_RIGHT -> if (controls) Action.NAVIGATE else Action.CONSUME
            KEYCODE_DPAD_LEFT -> when {
                controls -> Action.NAVIGATE
                repeat -> Action.CONSUME
                else -> {
                    consumeLeft = true
                    Action.OPEN_LIST
                }
            }
            else -> Action.PASS
        }
    }
}
