package com.mytvb.feature.settings

import com.mytvb.feature.settings.FamilyPinStore.Attempt
import java.io.EOFException
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FamilyPinStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private var now = 1_800_000_000_000L
    private val pin = "0031"
    private val recovery = "00002618"

    private fun open(useSha256: Boolean = true) =
        FamilyPinStore(directory.root, useSha256) { now }

    @Test fun firstSetupPreservesLeadingZerosAcrossRestarts() {
        val store = open()
        assertFalse(store.configured)
        val generated = store.newRecoveryCode()
        assertEquals(8, generated.length)
        assertTrue(generated.all { it in '0'..'9' })
        store.save(pin, recovery)

        assertTrue(open().configured)
        assertTrue(open().verify(pin).accepted)
        assertTrue(open().verify(recovery, recovery = true).accepted)
    }

    @Test fun onlyExactLengthAsciiCodesCanBeConfigured() {
        val store = open()
        for (invalid in listOf("031", "00031", "１２３４", "00a1")) {
            assertThrows(IllegalArgumentException::class.java) { store.save(invalid, recovery) }
        }
        for (invalid in listOf("1234567", "123456789", "0000000 ")) {
            assertThrows(IllegalArgumentException::class.java) { store.save(pin, invalid) }
        }
        assertFalse(store.configured)
    }

    @Test fun replacingOrRemovingAPinRequiresVerificationInTheSameDialog() {
        val store = open()
        store.save(pin, recovery)
        assertThrows(IllegalStateException::class.java) { store.disable() }
        assertTrue(store.verify(pin).accepted)
        assertThrows(IllegalStateException::class.java) { open().save("1111", "12345678") }
        assertThrows(IllegalStateException::class.java) { open().disable() }

        assertFalse(store.verify("1111").accepted)
        assertThrows(IllegalStateException::class.java) { store.disable() }
        assertTrue(store.verify(pin).accepted)
        store.disable()
        assertFalse(open().configured)
    }

    @Test fun recoveryCanRotateBothCodesAndSaveConsumesTheAuthorization() {
        open().save(pin, recovery)
        val dialog = open()
        assertTrue(dialog.verify(recovery, recovery = true).accepted)
        dialog.save("1234", "98765432")
        assertThrows(IllegalStateException::class.java) { dialog.save(pin, recovery) }
        assertThrows(IllegalStateException::class.java) { dialog.disable() }
        assertFalse(open().verify(pin).accepted)
        assertFalse(open().verify(recovery, recovery = true).accepted)
        assertTrue(open().verify("1234").accepted)
        assertTrue(open().verify("98765432", recovery = true).accepted)
    }

    @Test fun staleDialogCannotChangeANewerRecordEvenIfThePinWasReused() {
        open().save(pin, recovery)
        val oldDialog = open()
        assertTrue(oldDialog.verify(pin).accepted)
        val current = open()
        assertTrue(current.verify(pin).accepted)
        current.save(pin, "12345678")

        assertThrows(IllegalStateException::class.java) { oldDialog.disable() }
        assertThrows(IllegalStateException::class.java) { oldDialog.save("1111", recovery) }
        assertTrue(open().verify("12345678", recovery = true).accepted)
    }

    @Test fun wrongPinsAndRecoveryCodesShareOneCooldownAcrossRestarts() {
        open().save(pin, recovery)
        assertEquals(Attempt(false, attemptsLeft = 4), open().verify("1111"))
        assertEquals(Attempt(false, attemptsLeft = 3), open().verify("12345678", recovery = true))
        assertEquals(Attempt(false, attemptsLeft = 2), open().verify("1111"))
        assertEquals(Attempt(false, attemptsLeft = 1), open().verify("12345678", recovery = true))
        assertEquals(Attempt(false, waitSeconds = 60), open().verify("1111"))
        assertEquals(Attempt(false, waitSeconds = 60), open().verify(pin))
        now += 59_999L
        assertEquals(1, open().waitSeconds())
        assertEquals(Attempt(false, waitSeconds = 1), open().verify(recovery, recovery = true))
        now++
        assertEquals(0, open().waitSeconds())
        assertTrue(open().verify(recovery, recovery = true).accepted)
        assertEquals(4, open().verify("1111").attemptsLeft)
        assertTrue(open().verify(pin).accepted)
        assertEquals(4, open().verify("12345678", recovery = true).attemptsLeft)
    }

    @Test fun rollingClockBackRetainsAtMostOneFullCooldownAndPersistsTheNewDeadline() {
        val store = open()
        store.save(pin, recovery)
        repeat(5) { store.verify("1111") }
        now -= 86_400_000L
        assertEquals(60, open().waitSeconds())
        now += 30_000L
        assertEquals(Attempt(false, waitSeconds = 30), open().verify(pin))
        now += 30_000L
        assertTrue(open().verify(pin).accepted)
    }

    @Test fun oldAndroidRecordStillVerifiesAfterASystemUpgrade() {
        open(useSha256 = false).save(pin, recovery)
        val upgraded = open(useSha256 = true)
        assertTrue(upgraded.verify(pin).accepted)
        assertTrue(upgraded.verify(recovery, recovery = true).accepted)
        upgraded.save("4321", "87654321")
        assertTrue(open().verify("4321").accepted)
    }

    @Test fun corruptFileCannotBeTreatedAsFirstSetupOrOverwrittenByAnOldDialog() {
        val dialog = open()
        dialog.save(pin, recovery)
        assertTrue(dialog.verify(pin).accepted)
        val file = File(directory.root, "family_pin")
        val truncated = file.readBytes().copyOf(10)
        file.writeBytes(truncated)

        assertTrue(open().configured)
        assertThrows(EOFException::class.java) { open().verify(pin) }
        assertThrows(EOFException::class.java) { dialog.save("1234", "98765432") }
        assertThrows(IllegalStateException::class.java) { open().save("1234", "98765432") }
        assertThrows(IllegalStateException::class.java) { open().disable() }
        assertArrayEquals(truncated, file.readBytes())
    }
}
