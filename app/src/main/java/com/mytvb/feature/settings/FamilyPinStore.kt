package com.mytvb.feature.settings

import android.content.Context
import android.os.Build
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** 每个验证弹窗使用独立实例。磁盘只保存两组加盐校验值和共用的错误次数。 */
internal class FamilyPinStore(
    directory: File,
    private val useSha256: Boolean = Build.VERSION.SDK_INT >= 26,
    private val now: () -> Long = System::currentTimeMillis
) {
    constructor(context: Context) : this(context.noBackupFilesDir)

    private val file = File(directory, "family_pin")
    private var verifiedSalt: ByteArray? = null
    val configured get() = file.exists()

    private class Secret(val salt: ByteArray, val hash: ByteArray)
    private data class Record(
        val sha256: Boolean, val pin: Secret, val recovery: Secret,
        val failures: Int = 0, val retryAt: Long = 0
    )

    data class Attempt(val accepted: Boolean, val attemptsLeft: Int = 0, val waitSeconds: Int = 0)

    fun newRecoveryCode(): String = random.nextInt(100_000_000).toString().padStart(RECOVERY_LENGTH, '0')

    // 所有读改写在后台串行执行，旧弹窗的授权不能覆盖后来设置的新密码。
    fun waitSeconds(): Int = synchronized(lock) { delayLeft(read(), now()) }

    fun verify(digits: String, recovery: Boolean = false): Attempt = synchronized(lock) {
        requireDigits(digits, if (recovery) RECOVERY_LENGTH else PIN_LENGTH)
        verifiedSalt = null
        val record = read()
        val wait = delayLeft(record, now())
        if (wait > 0) return Attempt(false, waitSeconds = wait)
        val expected = if (recovery) record.recovery else record.pin
        val actual = derive(digits, record.sha256, expected.salt)
        if (MessageDigest.isEqual(actual.hash, expected.hash)) {
            if (record.failures != 0 || record.retryAt != 0L) write(record.copy(failures = 0, retryAt = 0))
            verifiedSalt = record.pin.salt
            return Attempt(true)
        }
        val failures = record.failures + 1
        if (failures >= MAX_ATTEMPTS) {
            write(record.copy(failures = 0, retryAt = now() + COOLDOWN_MS))
            Attempt(false, waitSeconds = COOLDOWN_MS / 1000)
        } else {
            write(record.copy(failures = failures, retryAt = 0))
            Attempt(false, attemptsLeft = MAX_ATTEMPTS - failures)
        }
    }

    fun save(pin: String, recovery: String) = synchronized(lock) {
        requireDigits(pin, PIN_LENGTH)
        requireDigits(recovery, RECOVERY_LENGTH)
        if (verifiedSalt != null || configured) requireVerified()
        write(Record(useSha256, derive(pin, useSha256), derive(recovery, useSha256)))
        verifiedSalt = null
    }

    fun disable() = synchronized(lock) {
        requireVerified()
        check(file.delete())
        verifiedSalt = null
    }

    private fun requireVerified() {
        check(verifiedSalt?.contentEquals(read().pin.salt) == true)
    }

    private fun delayLeft(record: Record, time: Long): Int {
        if (record.retryAt <= time) return 0
        // 重启或校时后仍限制重试，但回拨墙钟不会导致长期无法解锁。
        if (record.retryAt > time + COOLDOWN_MS) {
            write(record.copy(retryAt = time + COOLDOWN_MS))
            return COOLDOWN_MS / 1000
        }
        return ((record.retryAt - time + 999) / 1000).toInt()
    }

    private fun requireDigits(value: String, length: Int) {
        require(value.length == length && value.all { it in '0'..'9' })
    }

    private fun derive(value: String, sha256: Boolean, salt: ByteArray = ByteArray(16).also(random::nextBytes)): Secret {
        // Android 6/7 只提供 SHA1 版本。记录所用算法，系统升级后仍可校验旧 PIN。
        val algorithm = if (sha256) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        val spec = PBEKeySpec(value.toCharArray(), salt, 120_000, HASH_BYTES * 8)
        return try {
            Secret(salt, SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded)
        } finally {
            spec.clearPassword()
        }
    }

    // 版本 1 的定长记录。损坏或读写失败时中止验证，不能转入默认手势。
    private fun read(): Record = DataInputStream(file.inputStream().buffered()).use { input ->
        fun bytes(size: Int) = ByteArray(size).also { input.readFully(it) }
        fun secret() = Secret(bytes(16), bytes(HASH_BYTES))
        check(input.readUnsignedByte() == 1)
        val sha256 = input.readUnsignedByte().also { check(it <= 1) } == 1
        val record = Record(sha256, secret(), secret(), input.readUnsignedByte(), input.readLong())
        check(record.failures < MAX_ATTEMPTS && record.retryAt >= 0 && input.read() == -1)
        record
    }

    private fun write(record: Record) {
        // 同目录写好再原子替换。即使进程在写入中被杀，旧 PIN 仍可使用。
        val pending = File(file.parentFile, file.name + ".new")
        pending.outputStream().use { stream ->
            val output = DataOutputStream(stream)
            output.writeByte(1)
            output.writeBoolean(record.sha256)
            for (secret in listOf(record.pin, record.recovery)) {
                output.write(secret.salt)
                output.write(secret.hash)
            }
            output.writeByte(record.failures)
            output.writeLong(record.retryAt)
            stream.fd.sync()
        }
        FileSystem.SYSTEM.atomicMove(pending.toOkioPath(), file.toOkioPath())
    }

    companion object {
        const val PIN_LENGTH = 4
        const val RECOVERY_LENGTH = 8
        private const val HASH_BYTES = 20
        private const val MAX_ATTEMPTS = 5
        private const val COOLDOWN_MS = 60_000
        private val lock = Any()
        private val random by lazy { SecureRandom() }
    }
}
