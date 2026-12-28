package com.mytvb.feature.player.progress

import android.content.Context
import android.content.SharedPreferences
import com.mytvb.core.common.log.DeviceProfile
import com.mytvb.network.NetworkManager
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.SessionState

/**
 * 每个账号和访客各有一份有界记录。bvid#cid 只用于精确续播，bvid 只给无分 P 的卡片展示。
 * 读写和切换账号共用一把锁，避免一次保存的精确进度、列表进度和最后分 P 分属不同账号。
 */
object PlaybackProgressStore {
    private const val MIN_PROGRESS_TO_SAVE_MS = 5_000L
    private const val MAX_PERCENT_TO_RESTORE = 0.95f
    private const val MAX_ENTRIES_PER_KIND = 4096
    private const val LAST_PAGE = "last_page:"
    private const val GUEST = 0L

    private var currentOwner: () -> Long? = { null }
    private var open: ((Long) -> SharedPreferences)? = null
    private var loadedOwner: Long? = null
    private var loaded: Records? = null

    /** 在登录状态恢复后配置。旧 video_progress 未标记归属，不自动分配给首次登录的账号。 */
    fun init(context: Context) {
        val app = context.applicationContext
        var state: SessionState? = null
        var generation = -1L
        var validUntil = 0L
        var owner: Long? = null
        configure(currentOwner = {
            // 列表装配时可能连续查询几十次，只有登录、资料变化或过期才查 Cookie。
            val latest = NetworkManager.currentSessionState()
            val version = RequestSessionScope.observedGeneration
            if (latest !== state || generation != version || System.currentTimeMillis() >= validUntil) {
                state = latest
                generation = version
                val cookie = NetworkManager.getCookieManager().getCookie("SESSDATA")
                validUntil = cookie?.expiresAt ?: Long.MAX_VALUE
                owner = resolveOwner(
                    latest,
                    hasSession = cookie != null,
                    mid = NetworkManager.currentMid(),
                    hasAppToken = cookie == null && NetworkManager.getAppAccessToken().isNotBlank()
                )
            }
            owner
        }) { mid ->
            val profile = if (mid == GUEST) "guest" else mid.toString()
            app.getSharedPreferences("video_progress_v2_$profile", Context.MODE_PRIVATE)
        }
    }

    internal fun resolveOwner(state: SessionState, hasSession: Boolean, mid: Long?, hasAppToken: Boolean): Long? =
        when {
            !hasSession -> GUEST.takeIf { state == SessionState.LoggedOut && !hasAppToken }
            state == SessionState.LoggedOut || mid == null || mid <= 0L -> null
            state is SessionState.LoggedIn && state.info.mid != mid -> null
            else -> mid
        }

    @Synchronized
    internal fun configure(currentOwner: () -> Long?, open: (Long) -> SharedPreferences) {
        this.currentOwner = currentOwner
        this.open = open
        loadedOwner = null
        loaded = null
    }

    internal fun attach(sharedPreferences: SharedPreferences) {
        configure({ GUEST }) { sharedPreferences }
        preload()
    }

    @Synchronized
    internal fun preload() {
        records()
    }

    private fun records(): Records? {
        val owner = currentOwner()
        if (owner != loadedOwner) {
            val records = owner?.let { open?.invoke(it)?.let(::Records) }
            if (owner != currentOwner()) return null
            loaded = records
            loadedOwner = owner
        }
        return loaded
    }

    @Synchronized
    fun getPosition(bvid: String, cid: Long = 0L): Long {
        if (bvid.isBlank()) return 0L
        // 精确键 miss 时绝不能回退到稿件键，否则未看过的分 P 会继承上一 P 的进度。
        val key = if (cid > 0L) "$bvid#$cid" else bvid
        return records()?.positions?.get(key) ?: 0L
    }

    @Synchronized
    fun getLastWatchedCid(bvid: String): Long =
        if (bvid.isBlank()) 0L else records()?.pages?.get(LAST_PAGE + bvid) ?: 0L

    @Synchronized
    fun rememberWatchedPage(bvid: String, cid: Long) {
        if (bvid.isBlank() || cid <= 0L) return
        records()?.edit { remember(bvid, cid) }
    }

    @Synchronized
    fun savePosition(bvid: String, cid: Long, positionMs: Long, durationMs: Long) {
        if (bvid.isBlank()) return
        records()?.edit {
            // 短暂观看也要记下分 P，但未满 5 秒不覆盖以前保存的进度。
            if (cid > 0L) remember(bvid, cid)
            if (positionMs < MIN_PROGRESS_TO_SAVE_MS) return@edit
            if (durationMs > 0 && positionMs.toFloat() / durationMs > MAX_PERCENT_TO_RESTORE) {
                clear(bvid, cid)
                return@edit
            }
            if (cid > 0L) put(positions, "$bvid#$cid", positionMs)
            put(positions, bvid, positionMs)
        }
    }

    @Synchronized
    fun clearPosition(bvid: String, cid: Long = 0L) {
        if (bvid.isBlank()) return
        records()?.edit { clear(bvid, cid) }
    }

    private class Records(private val prefs: SharedPreferences) {
        val positions = LinkedHashMap<String, Long>()
        val pages = LinkedHashMap<String, Long>()
        private var mostRecentPage: String? = null
        private var order = 0L
        private var pending: SharedPreferences.Editor? = null

        private data class Entry(val key: String, val order: Long, val value: Long)

        init {
            // SharedPreferences.all 没有遍历顺序保证。序号随值一起写入，无额外索引键；
            // 仅装载时恢复顺序，之后每次溢出只移除链表首项。
            val entries = prefs.all.mapNotNull { (key, raw) ->
                val seq = if (raw is String) raw.substringBefore(':').toLongOrNull() else 0L
                val value = when (raw) {
                    is String -> raw.substringAfter(':', "").toLongOrNull()
                    is Long -> raw
                    else -> null
                }
                if (seq == null || seq < 0L || value == null || value <= 0L ||
                    key.isBlank() || key == LAST_PAGE) {
                    editor().remove(key)
                    null
                } else Entry(key, seq, value)
            }.sortedBy { it.order }
            for (entry in entries) {
                order = entry.order
                val target = if (entry.key.startsWith(LAST_PAGE)) pages else positions
                target[entry.key] = entry.value
                trim(target)
            }
            mostRecentPage = pages.keys.lastOrNull()
            if (pending != null) {
                DeviceProfile.requested(DeviceProfile.Source.PROGRESS, DeviceProfile.Write.REMOVE)
                flush(DeviceProfile.Write.REMOVE)
            }
        }

        private fun editor() = pending ?: prefs.edit().also { pending = it }

        inline fun edit(change: Records.() -> Unit) {
            DeviceProfile.requested(DeviceProfile.Source.PROGRESS, DeviceProfile.Write.STRING)
            change()
            flush(DeviceProfile.Write.STRING)
        }

        fun flush(type: DeviceProfile.Write) {
            val editor = pending
            pending = null
            DeviceProfile.measureWrite(type, DeviceProfile.Source.PROGRESS) {
                if (editor == null) null else {
                    editor.apply()
                    true
                }
            }
        }

        fun remember(bvid: String, cid: Long) {
            val key = LAST_PAGE + bvid
            put(pages, key, cid, refresh = mostRecentPage != key)
            mostRecentPage = key
        }

        fun clear(bvid: String, cid: Long) {
            if (positions.remove(bvid) != null) editor().remove(bvid)
            if (cid > 0L && positions.remove("$bvid#$cid") != null) editor().remove("$bvid#$cid")
        }

        fun put(target: LinkedHashMap<String, Long>, key: String, value: Long, refresh: Boolean = false) {
            if (!refresh && target[key] == value) return
            target.remove(key)
            target[key] = value
            editor().putString(key, "${++order}:$value")
            trim(target)
        }

        private fun trim(target: LinkedHashMap<String, Long>) {
            if (target.size <= MAX_ENTRIES_PER_KIND) return
            val oldest = target.keys.first()
            target.remove(oldest)
            editor().remove(oldest)
        }
    }
}
