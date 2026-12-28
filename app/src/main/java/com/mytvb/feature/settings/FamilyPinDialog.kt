package com.mytvb.feature.settings

import android.view.KeyEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatDialog
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.core.ui.base.DialogWindowFit
import com.mytvb.feature.settings.FamilyPinFlow.Result
import com.mytvb.feature.settings.FamilyPinFlow.Step
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun familyPinDigit(keyCode: Int): Int? = when (keyCode) {
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

internal class FamilyPinDialog(
    private val host: FragmentActivity,
    private val owner: LifecycleOwner,
    private val flow: FamilyPinFlow,
    private val onComplete: () -> Unit
) {
    private val dialog = AppCompatDialog(host, R.style.DialogTheme)
    private val view = FamilyPinView(host)
    private var input = ""
    private var busy = false
    private var work: Job? = null

    fun show(): AppCompatDialog {
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        view.isSaveFromParentEnabled = false
        view.title.setText(R.string.family_pin_title)
        view.keypad.isVisible = false
        view.display.isVisible = false
        view.primary.isVisible = false
        view.secondary.isVisible = false
        view.onCancel = dialog::dismiss
        view.onDigit = ::digit
        view.onDelete = ::delete
        view.primary.setOnClickListener { runStep { flow.primary() } }
        view.secondary.setOnClickListener {
            if (flow.waitSeconds > 0) dialog.dismiss() else runStep { flow.secondary() }
        }
        dialog.setOnKeyListener { _, key, event ->
            val number = familyPinDigit(key)
            if (number == null && key != KeyEvent.KEYCODE_DEL) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (number != null) digit(number) else delete()
            }
            true
        }
        DialogWindowFit.overlay(
            dialog, DialogWindowFit.wrapContentInScroll(host, view),
            host.resources.getDimensionPixelSize(R.dimen.px740), tag = "family_pin"
        )
        dialog.dismissOnStop(owner) {
            work?.cancel()
            input = ""
            flow.clear()
            view.display.text = ""
        }
        dialog.show()
        runStep { flow.start() }
        return dialog
    }

    private fun digit(number: Int) {
        if (busy || input.length >= flow.step.digits) return
        input += number
        mask()
        if (input.length == flow.step.digits) {
            val digits = input
            runStep { flow.submit(digits) }
        }
    }

    private fun delete() {
        if (busy || input.isEmpty()) return
        input = input.dropLast(1)
        mask()
    }

    private fun mask() {
        view.display.text = (0 until flow.step.digits).joinToString("  ") {
            if (it < input.length) "●" else "○"
        }
    }

    private fun active() = dialog.isShowing && !host.isFinishing &&
        owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private fun runStep(action: suspend () -> Result) {
        if (busy || !active()) return
        busy = true
        input = ""
        view.hint.setText(R.string.family_pin_busy)
        work = owner.lifecycleScope.launch {
            val result = try {
                val next = action()
                if (!active()) return@launch
                if (flow.waitSeconds > 0) {
                    showCountdown()
                    Result.NEXT
                } else next
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (active()) {
                    dialog.dismiss()
                    AppToast.show(host, host.getString(R.string.family_pin_error))
                }
                return@launch
            }
            if (!active()) return@launch
            busy = false
            when (result) {
                Result.CANCEL -> dialog.dismiss()
                Result.VERIFIED, Result.SAVED, Result.REMOVED -> {
                    dialog.dismiss()
                    if (result != Result.VERIFIED) {
                        val text = if (result == Result.SAVED) R.string.family_pin_saved else R.string.family_pin_removed
                        AppToast.show(host, host.getString(text))
                    }
                    onComplete()
                }
                else -> render(result)
            }
        }
    }

    private suspend fun showCountdown() {
        view.title.setText(R.string.family_pin_title)
        view.keypad.isVisible = false
        view.display.isVisible = false
        view.primary.isVisible = false
        view.secondary.label(R.string.cancel)
        view.focusFirst()
        while (flow.waitSeconds > 0 && active()) {
            for (seconds in flow.waitSeconds downTo 1) {
                view.hint.text = host.getString(R.string.family_pin_locked, seconds)
                delay(1000)
            }
            flow.start()
        }
    }

    private fun TextView.label(res: Int) {
        isVisible = res != 0
        if (res != 0) setText(res)
    }

    private fun render(result: Result) {
        fun labels(title: Int, hint: Int, secondary: Int = 0, primary: Int = 0) {
            view.title.setText(title)
            view.hint.setText(hint)
            view.secondary.label(secondary)
            view.primary.label(primary)
        }
        val step = flow.step
        view.keypad.isVisible = step.digits > 0
        view.display.isVisible = step.digits > 0 || step == Step.SAVE_CODE
        if (step.digits > 0) mask()
        when (step) {
            Step.VERIFY -> labels(R.string.family_pin_verify, R.string.family_pin_verify_hint, R.string.family_pin_forgot)
            Step.RECOVERY -> labels(R.string.family_pin_recovery, R.string.family_pin_recovery_hint, R.string.family_pin_back)
            Step.NEW -> labels(R.string.family_pin_new, R.string.family_pin_new_hint)
            Step.CONFIRM -> labels(R.string.family_pin_confirm, R.string.family_pin_confirm_hint)
            Step.MANAGE -> labels(
                R.string.family_pin_manage, R.string.family_pin_manage_hint,
                R.string.family_pin_disable, R.string.family_pin_change
            )
            Step.DISABLE -> labels(
                R.string.family_pin_disable, R.string.family_pin_disable_hint, R.string.cancel, R.string.family_pin_disable
            )
            Step.SAVE_CODE -> {
                labels(R.string.family_pin_save_code, R.string.family_pin_save_hint, R.string.cancel, R.string.family_pin_save)
                view.display.text = flow.recoveryCode.chunked(4).joinToString("  ")
            }
        }
        when (result) {
            Result.WRONG -> view.hint.text = host.getString(
                if (step == Step.RECOVERY) R.string.family_pin_wrong_recovery else R.string.family_pin_wrong,
                flow.attemptsLeft
            )
            Result.MISMATCH -> view.hint.setText(R.string.family_pin_mismatch)
            Result.RESET -> view.hint.setText(R.string.family_pin_reset)
            else -> Unit
        }
        if (step == Step.DISABLE) view.secondary.requestFocus() else view.focusFirst()
    }
}
