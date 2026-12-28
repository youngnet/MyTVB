package com.mytvb.core.common.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal class InvalidUpdate : Exception("Update verification failed")

/** Only the application's own release format is eligible for in-app installation. */
internal object ApkVerification {
    const val MAX_BYTES = 1024L * 1024 * 1024
    private val versionPattern = Regex("""[0-9]{1,9}\.[0-9]{1,9}\.[0-9]{1,9}""")

    fun name(version: String): String {
        if (!versionPattern.matches(version)) throw InvalidUpdate()
        return "MyTVB-v$version-release.apk"
    }

    fun checksum(text: String, version: String): String {
        val line = text.trimEnd('\r', '\n')
        val hex = line.take(64)
        if (!hex.matches(Regex("[A-Fa-f0-9]{64}")) || line != "$hex  " + name(version)) throw InvalidUpdate()
        return hex.lowercase()
    }

    /** When copying to PackageInstaller the digest must cover the bytes actually submitted. */
    fun digest(input: InputStream, output: OutputStream? = null): String {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var count = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            count += n
            if (count > MAX_BYTES) throw InvalidUpdate()
            hash.update(buffer, 0, n)
            output?.write(buffer, 0, n)
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    data class Identity(
        val id: String, val version: String?, val code: Long,
        val signers: Set<String>, val lineage: List<String> = emptyList()
    )

    fun accepts(installed: Identity, incoming: Identity, version: String): Boolean {
        if (installed.id != incoming.id || incoming.version != version || incoming.code <= installed.code ||
            installed.signers.isEmpty() || incoming.signers.isEmpty()) return false
        if (installed.signers == incoming.signers) return true
        // Android P+ exposes a platform-validated proof of rotation, oldest first.
        return installed.signers.size == 1 && incoming.signers.size == 1 &&
            incoming.lineage.lastOrNull() == incoming.signers.single() &&
            installed.signers.single() in incoming.lineage.dropLast(1) &&
            incoming.signers.single() !in installed.lineage
    }

    @Suppress("DEPRECATION")
    private fun identity(info: PackageInfo): Identity {
        if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: throw InvalidUpdate()
            val current = signing.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
            val history = signing.signingCertificateHistory.orEmpty().map { it.toCharsString() }
            return Identity(info.packageName, info.versionName, info.longVersionCode, current, history)
        }
        return Identity(info.packageName, info.versionName, info.versionCode.toLong(),
            info.signatures.orEmpty().map { it.toCharsString() }.toSet())
    }

    @Suppress("DEPRECATION")
    fun verify(context: Context, file: File, version: String, sha256: String) {
        if (!file.isFile || file.length() !in 1..MAX_BYTES || file.inputStream().use { digest(it) } != sha256)
            throw InvalidUpdate()
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val installed = pm.getPackageInfo(context.packageName, flags)
        val archive = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: throw InvalidUpdate()
        if (!accepts(identity(installed), identity(archive), version)) throw InvalidUpdate()
    }
}
