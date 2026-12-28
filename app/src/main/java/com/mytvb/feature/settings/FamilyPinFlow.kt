package com.mytvb.feature.settings

import com.mytvb.feature.settings.FamilyPinStore.Companion.PIN_LENGTH
import com.mytvb.feature.settings.FamilyPinStore.Companion.RECOVERY_LENGTH
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一次家长验证。恢复码仅允许重设 PIN，永远不能直接授权原操作。 */
internal class FamilyPinFlow(
    private val store: FamilyPinStore,
    private val manage: Boolean,
    enrolling: Boolean = false
) {
    enum class Step(val digits: Int = 0) {
        VERIFY(PIN_LENGTH), RECOVERY(RECOVERY_LENGTH), NEW(PIN_LENGTH), CONFIRM(PIN_LENGTH),
        SAVE_CODE, MANAGE, DISABLE
    }

    enum class Result { NEXT, WRONG, MISMATCH, VERIFIED, SAVED, REMOVED, RESET, CANCEL }

    var step = if (enrolling) Step.NEW else Step.VERIFY
        private set
    private var newPin = ""
    var recoveryCode = ""
        private set
    var attemptsLeft = 0
        private set
    var waitSeconds = 0
        private set

    suspend fun start(): Result {
        if (step == Step.VERIFY || step == Step.RECOVERY) {
            waitSeconds = withContext(Dispatchers.IO) { store.waitSeconds() }
        }
        return Result.NEXT
    }

    suspend fun submit(input: String): Result {
        require(step.digits > 0 && input.length == step.digits && input.all { it in '0'..'9' })
        when (step) {
            Step.VERIFY, Step.RECOVERY -> {
                val recovery = step == Step.RECOVERY
                val attempt = withContext(Dispatchers.IO) { store.verify(input, recovery) }
                waitSeconds = attempt.waitSeconds
                attemptsLeft = attempt.attemptsLeft
                if (!attempt.accepted) return Result.WRONG
                if (!manage && !recovery) return Result.VERIFIED
                step = if (recovery) Step.NEW else Step.MANAGE
            }
            Step.NEW -> {
                newPin = input
                step = Step.CONFIRM
            }
            Step.CONFIRM -> {
                if (newPin != input) {
                    clear()
                    step = Step.NEW
                    return Result.MISMATCH
                }
                recoveryCode = withContext(Dispatchers.IO) { store.newRecoveryCode() }
                step = Step.SAVE_CODE
            }
            else -> error("Not accepting digits")
        }
        return Result.NEXT
    }

    suspend fun primary(): Result = when (step) {
        Step.MANAGE -> {
            step = Step.NEW
            Result.NEXT
        }
        Step.SAVE_CODE -> {
            val pin = newPin
            val code = recoveryCode
            withContext(Dispatchers.IO) { store.save(pin, code) }
            clear()
            step = Step.VERIFY
            if (manage) Result.SAVED else Result.RESET
        }
        Step.DISABLE -> {
            withContext(Dispatchers.IO) { store.disable() }
            Result.REMOVED
        }
        else -> error("No primary action")
    }

    fun secondary(): Result {
        step = when (step) {
            Step.VERIFY -> Step.RECOVERY
            Step.RECOVERY -> Step.VERIFY
            Step.MANAGE -> Step.DISABLE
            Step.DISABLE -> Step.MANAGE
            else -> return Result.CANCEL
        }
        return Result.NEXT
    }

    fun clear() {
        newPin = ""
        recoveryCode = ""
    }
}
