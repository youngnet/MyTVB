package com.mytvb.core.common.update

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class ApkVerificationTest {
    private val version = "2.1.42"
    private val name = "MyTVB-v2.1.42-release.apk"
    private val current = ApkVerification.Identity("com.mytvb", "2.1.41", 135, setOf("key1"))
    private val candidate = current.copy(version = version, code = 136)

    @Test fun tagIsPinnedAndDigestIsBoundToExactFilename() {
        val digest = "ab".repeat(32)
        assertTrue(ApkUpdater.ReleaseInfo(version, "").apkUrl.endsWith("/download/v$version/$name"))
        assertEquals(digest, ApkVerification.checksum("$digest  $name\n", version))
        for (bad in listOf("abc  $name", "$digest  other.apk", "$digest  $name\nextra", "$digest", "<html>"))
            assertThrows(InvalidUpdate::class.java) { ApkVerification.checksum(bad, version) }
        assertThrows(InvalidUpdate::class.java) { ApkVerification.name("2.1.42/path") }
    }

    @Test fun verifyBytesWrittenToInstaller() {
        val out = ByteArrayOutputStream()
        val sha = ApkVerification.digest("abc".byteInputStream(), out)
        assertEquals("abc", out.toString())
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha)
        assertNotEquals(sha, ApkVerification.digest("abd".byteInputStream()))
    }

    @Test fun rejectDifferentPackageWrongVersionDowngradeAndSigner() {
        assertTrue(ApkVerification.accepts(current, candidate, version))
        for (other in listOf(candidate.copy(id = "other"), candidate.copy(version = "other"),
            candidate.copy(code = 135), candidate.copy(code = 134), candidate.copy(signers = emptySet()),
            candidate.copy(signers = setOf("key1", "key2")), candidate.copy(signers = setOf("key2"))))
            assertFalse(ApkVerification.accepts(current, other, version))
    }

    @Test fun rotationMustExtendInstalledSigner() {
        val rotated = candidate.copy(signers = setOf("key2"), lineage = listOf("key1", "key2"))
        assertTrue(ApkVerification.accepts(current, rotated, version))
        assertFalse(ApkVerification.accepts(current, rotated.copy(lineage = listOf("key2","key1")), version))
        assertFalse(ApkVerification.accepts(rotated, current.copy(version = version, code = 137), version))
    }
}
