package com.mytvb.feature.settings

import com.mytvb.feature.settings.FamilyPinFlow.Result
import com.mytvb.feature.settings.FamilyPinFlow.Step
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FamilyPinFlowTest {
    @get:Rule val directory = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val originalPin = "0345"
    private val originalCode = "06789123"
    private val newPin = "7241"

    private fun store() = FamilyPinStore(directory.root, useSha256 = true) { now }

    private suspend fun start(manage: Boolean, enrolling: Boolean = false): FamilyPinFlow {
        val flow = FamilyPinFlow(store(), manage, enrolling)
        assertEquals(Result.NEXT, flow.start())
        assertEquals(if (enrolling) Step.NEW else Step.VERIFY, flow.step)
        return flow
    }

    private suspend fun FamilyPinFlow.confirmNewPin(): String {
        assertEquals(Step.NEW, step)
        assertEquals(Result.NEXT, submit(newPin))
        assertEquals(Step.CONFIRM, step)
        assertEquals(Result.NEXT, submit(newPin))
        assertEquals(Step.SAVE_CODE, step)
        assertEquals(8, recoveryCode.length)
        return recoveryCode
    }

    @Test fun firstSetupNeedsMatchingEntriesAndExplicitRecoveryCodeAcknowledgement() = runBlocking {
        val flow = start(manage = true, enrolling = true)
        assertEquals(Result.NEXT, flow.submit(originalPin))
        assertEquals(Result.MISMATCH, flow.submit(newPin))
        assertEquals(Step.NEW, flow.step)
        assertTrue(flow.recoveryCode.isEmpty())
        val code = flow.confirmNewPin()
        assertFalse(store().configured)
        assertEquals(Result.SAVED, flow.primary())
        assertTrue(flow.recoveryCode.isEmpty())
        assertTrue(store().verify(newPin).accepted)
        assertTrue(store().verify(code, recovery = true).accepted)
    }

    @Test fun cancellingBeforeAcknowledgementNeverCreatesAPin() = runBlocking {
        for (entries in 0..2) {
            val flow = start(manage = true, enrolling = true)
            repeat(entries) { flow.submit(newPin) }
            assertEquals(Result.CANCEL, flow.secondary())
            flow.clear()
            assertTrue(flow.recoveryCode.isEmpty())
            assertFalse(store().configured)
        }
    }

    @Test fun recoveryCannotAuthorizeTheOriginalActionWithoutReenteringTheNewPin() = runBlocking {
        store().save(originalPin, originalCode)
        val flow = start(manage = false)
        assertEquals(Result.NEXT, flow.secondary())
        assertEquals(Step.RECOVERY, flow.step)
        assertEquals(Result.NEXT, flow.submit(originalCode))
        flow.confirmNewPin()
        assertEquals(Result.RESET, flow.primary())
        assertEquals(Step.VERIFY, flow.step)
        assertTrue(flow.recoveryCode.isEmpty())
        assertEquals(Result.WRONG, flow.submit(originalPin))
        assertEquals(Result.VERIFIED, flow.submit(newPin))
    }

    @Test fun cancellingRecoveryKeepsTheOldPinAndRecoveryCode() = runBlocking {
        store().save(originalPin, originalCode)
        val flow = start(manage = false)
        flow.secondary()
        flow.submit(originalCode)
        flow.confirmNewPin()
        assertEquals(Result.CANCEL, flow.secondary())
        flow.clear()
        assertTrue(store().verify(originalPin).accepted)
        assertTrue(store().verify(originalCode, recovery = true).accepted)
    }

    @Test fun changingThePinRequiresTheOldPinAndBothNewEntries() = runBlocking {
        store().save(originalPin, originalCode)
        val flow = start(manage = true)
        assertEquals(Result.WRONG, flow.submit(newPin))
        assertEquals(Step.VERIFY, flow.step)
        assertEquals(4, flow.attemptsLeft)
        assertEquals(Result.NEXT, flow.submit(originalPin))
        assertEquals(Step.MANAGE, flow.step)
        assertEquals(Result.NEXT, flow.primary())
        flow.confirmNewPin()
        assertTrue(store().verify(originalPin).accepted)
        assertEquals(Result.SAVED, flow.primary())
        assertFalse(store().verify(originalPin).accepted)
        assertTrue(store().verify(newPin).accepted)
    }

    @Test fun disablingRequiresSeparateConfirmationAndSupportsBackingOut() = runBlocking {
        store().save(originalPin, originalCode)
        val flow = start(manage = true)
        assertEquals(Result.NEXT, flow.submit(originalPin))
        assertEquals(Result.NEXT, flow.secondary())
        assertEquals(Step.DISABLE, flow.step)
        assertEquals(Result.NEXT, flow.secondary())
        assertEquals(Step.MANAGE, flow.step)
        assertTrue(store().configured)
        flow.secondary()
        assertEquals(Result.REMOVED, flow.primary())
        assertFalse(store().configured)
    }

    @Test fun switchingMethodsOrReopeningTheDialogCannotBypassTheRetryLimit() = runBlocking {
        store().save(originalPin, originalCode)
        val flow = start(manage = true)
        assertEquals(Result.WRONG, flow.submit(newPin))
        assertEquals(4, flow.attemptsLeft)
        flow.secondary()
        repeat(3) { index ->
            assertEquals(Result.WRONG, flow.submit("44444444"))
            assertEquals(3 - index, flow.attemptsLeft)
        }
        flow.secondary()
        assertEquals(Step.VERIFY, flow.step)
        assertEquals(Result.WRONG, flow.submit(newPin))
        assertEquals(0, flow.attemptsLeft)
        assertEquals(60, flow.waitSeconds)

        now += 15_000L
        val reopened = start(manage = false)
        assertEquals(45, reopened.waitSeconds)
        assertEquals(Result.WRONG, reopened.submit(originalPin))
        flow.secondary()
        assertEquals(Step.RECOVERY, flow.step)
        flow.start()
        assertEquals(45, flow.waitSeconds)
        now += 45_000L
        flow.start()
        assertEquals(0, flow.waitSeconds)
        assertEquals(Result.VERIFIED, reopened.submit(originalPin))
        assertEquals(0, reopened.waitSeconds)
    }
}
