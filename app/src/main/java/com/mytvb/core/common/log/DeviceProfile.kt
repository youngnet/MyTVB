package com.mytvb.core.common.log

import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.mytvb.BuildConfig

/** 仅独立采样包使用。不要向这里传递业务日志、地址、标题、设置键或设置值。 */
internal object DeviceProfile {
    const val TAG = "MyTVBProfile"

    private val tracePattern = Regex("play-[0-9]{1,19}-[0-9]{1,19}")
    private val steps = setOf(
        "play_confirm", "live_switch", "live_webview", "playinfo_ready",
        "player_prepare_called", "warm_reuse_prepare", "first_frame",
        "startup_failed", "startup_cancelled", "zero_frame_rescue", "quality_stepdown"
    )

    fun formatTrace(id: String, step: String, ms: Long, continuation: Boolean, pid: Int): String? {
        if (step !in steps || ms < 0 || !tracePattern.matches(id)) return null
        val source = if (step == "play_confirm" && continuation) " source=CONTINUATION" else ""
        return "PLAYBACK_TRACE trace=$pid-$id step=$step +${ms}ms$source"
    }

    fun trace(id: String, step: String, ms: Long, continuation: Boolean) {
        if (!BuildConfig.DEVICE_PROFILE) return
        formatTrace(id, step, ms, continuation, android.os.Process.myPid())?.let { emit(it) }
    }

    enum class Player { MAIN, KIDS, PREVIEW }

    fun player(player: Player, created: Boolean) {
        if (!BuildConfig.DEVICE_PROFILE) return
        val state = if (created) "created" else "released"
        emit("player_state ${player.name.lowercase()}=$state")
    }

    enum class Write { STRING, SET, INT, LONG, BOOLEAN, REMOVE }

    enum class Source { SETTINGS, SESSION, CDN, PROGRESS, LEGACY }

    fun requested(source: Source, type: Write) {
        if (BuildConfig.DEVICE_PROFILE) emit("settings_request source=$source type=$type")
    }

    fun migrationCommitted() {
        if (BuildConfig.DEVICE_PROFILE) emit("settings_migrated source=LEGACY type=REMOVE")
    }

    fun skipped(type: Write, source: Source) {
        if (BuildConfig.DEVICE_PROFILE) emit("settings_skip type=$type source=$source")
    }

    /** True = storage accepted a change, false/exception = failure, null = already current. */
    inline fun <T : Boolean?> measureWrite(
        type: Write, source: Source, backgroundFlush: Boolean = false, block: () -> T
    ): T {
        if (!BuildConfig.DEVICE_PROFILE) return block()
        val start = SystemClock.uptimeMillis()
        var ok: Boolean? = false
        try {
            val result = block()
            ok = result
            return result
        } finally {
            val elapsed = SystemClock.uptimeMillis() - start
            val main = Looper.myLooper() == Looper.getMainLooper()
            if (ok == null) skipped(type, source)
            else emit("settings_write type=$type main=$main +${elapsed}ms source=$source ok=$ok flush=$backgroundFlush")
        }
    }

    // Release 的 Log.i 会被 R8 移除。独立标签只接收上述白名单字段。
    private fun emit(line: String) {
        Log.println(Log.INFO, TAG, line)
    }
}
