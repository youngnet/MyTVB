package com.mytvb.repository

import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.log.AppLog
import com.mytvb.model.BaseResponse
import com.mytvb.model.favorite.FavoriteFoldersWrapper
import com.mytvb.model.video.HistoryListResponse
import com.mytvb.model.video.LaterWatchWrapper
import com.mytvb.network.session.NetworkSessionGateway
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.RequestSessionSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** 个人页预取只消费一次。首页可以短时共享同一份历史首页，不消耗个人页的机会。 */
class PersonalFeedPrewarmer internal constructor(
    private val scope: CoroutineScope,
    private val currentSession: () -> RequestSessionSnapshot?,
    private val nowMs: () -> Long,
    private val loadHistory: suspend () -> BaseResponse<HistoryListResponse>?,
    private val loadLater: suspend () -> BaseResponse<LaterWatchWrapper>?,
    private val resolveMid: suspend () -> Long?,
    private val loadFolders: suspend (Long) -> BaseResponse<FavoriteFoldersWrapper>?,
    private val laterRevision: () -> Long,
    private val invalidateLater: () -> Unit
) {
    constructor(users: UserRepository, favorites: FavoriteRepository, session: NetworkSessionGateway) : this(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        currentSession = { if (session.isLoggedIn()) RequestSessionScope.capture() else null },
        nowMs = { System.nanoTime() / 1_000_000L },
        loadHistory = { users.getHistory(0L, 20).getOrThrow() },
        loadLater = { users.getLaterWatch(reuseRecent = true).getOrThrow() },
        resolveMid = { users.resolveCurrentUserMid().getOrThrow() },
        loadFolders = { mid -> favorites.getFavoriteFolders(mid).getOrThrow() },
        laterRevision = { users.laterWatchRevision },
        invalidateLater = users::invalidateLaterWatch
    )

    private companion object {
        const val TAG = "PersonalPrewarm"
        const val AWAIT_TIMEOUT_MS = 1_500L
        const val MAX_AGE_MS = 15_000L
    }

    private class Slot<T>(val sharedWithHome: Boolean = false) {
        var work: Deferred<T?>? = null
        var consumed = false
        var expiresAt = 0L

        fun clear() {
            val old = work
            work = null
            old?.cancel()
        }
    }

    private data class Folders(val mid: Long, val response: BaseResponse<FavoriteFoldersWrapper>)

    private val lock = Any()
    private var owner: RequestSessionSnapshot? = null
    private var started = false
    private val history = Slot<BaseResponse<HistoryListResponse>>(sharedWithHome = true)
    private val later = Slot<BaseResponse<LaterWatchWrapper>>()
    private val folders = Slot<Folders>()
    private var laterVersion = 0L

    /** 只在锁内调用。即使两次读取之间 A → B → A，也会得到不同的会话代次。 */
    private fun syncSession(): RequestSessionSnapshot? {
        val session = currentSession()
        if (owner != session) {
            owner = session
            started = false
            history.clear()
            later.clear()
            folders.clear()
        }
        if (later.work != null && laterVersion != laterRevision()) later.clear()
        return session
    }

    // 先在锁内登记任务，再在锁外启动和等待。任务身份同时保护换号和播放失效两种场景。
    private fun <T> Slot<T>.startOnce(
        session: RequestSessionSnapshot,
        load: suspend () -> T?
    ): Deferred<T?> {
        work?.takeIf { !it.isCancelled && nowMs() < expiresAt }?.let { return it }
        lateinit var request: Deferred<T?>
        request = scope.async(start = CoroutineStart.LAZY) {
            if (currentSession() != session) return@async null
            val result = catchingRequest { load() }
                .onFailure { AppLog.w(TAG, "prewarm failed: ${it.javaClass.simpleName}") }
                .getOrNull()
            currentCoroutineContext().ensureActive()
            synchronized(lock) {
                if (work !== request || currentSession() != session) return@async null
                expiresAt = if (result == null) 0L else nowMs() + MAX_AGE_MS
                result
            }
        }
        expiresAt = Long.MAX_VALUE
        consumed = false
        work = request
        return request
    }

    private fun startHistory(session: RequestSessionSnapshot) = history.startOnce(session) {
        loadHistory()?.takeIf { it.isSuccess && it.data != null }
    }

    fun prewarm() {
        val requests = synchronized(lock) {
            val session = syncSession() ?: return
            if (started) return
            started = true
            laterVersion = laterRevision()
            listOf(
                startHistory(session),
                later.startOnce(session) { loadLater()?.takeIf { it.isSuccess && it.data != null } },
                folders.startOnce(session) {
                    val mid = resolveMid()?.takeIf { it > 0L } ?: return@startOnce null
                    if (currentSession() != session) return@startOnce null
                    loadFolders(mid)?.takeIf { it.isSuccess && it.data != null }?.let { Folders(mid, it) }
                }
            )
        }
        requests.forEach { it.start() }
    }

    fun invalidateHistory() = synchronized(lock) { history.clear() }

    fun invalidateFolders() = synchronized(lock) { folders.clear() }

    fun invalidateLaterWatch() = synchronized(lock) {
        later.clear()
        invalidateLater()
    }

    /** 播放会推进历史并可能从稍后观看移除视频，收藏夹仍然可用。 */
    fun invalidatePlaybackSensitiveCache() = synchronized(lock) {
        history.clear()
        later.clear()
        invalidateLater()
    }

    suspend fun historyForHome(): BaseResponse<HistoryListResponse>? {
        val work = synchronized(lock) {
            startHistory(syncSession() ?: return null)
        }
        return history.read(work, consume = false)
    }

    suspend fun takeHistory() = history.take()

    suspend fun takeLaterWatch() = later.take()

    suspend fun takeFolders(mid: Long): BaseResponse<FavoriteFoldersWrapper>? =
        folders.take()?.takeIf { it.mid == mid }?.response

    private suspend fun <T> Slot<T>.take(): T? {
        val request = synchronized(lock) {
            syncSession() ?: return null
            if (consumed) return null
            work ?: return null
        }
        return read(request, consume = true)
    }

    private suspend fun <T> Slot<T>.read(request: Deferred<T?>, consume: Boolean): T? {
        val value = try {
            if (consume) withTimeoutOrNull(AWAIT_TIMEOUT_MS) { request.await() } else request.await()
        } catch (cancelled: CancellationException) {
            // 缓存作废只代表未命中。页面自身取消时必须停止，不能触发兜底网络请求。
            currentCoroutineContext().ensureActive()
            null
        }
        return synchronized(lock) {
            if (syncSession() == null || work !== request) return null
            if (consume && consumed) return null
            if (consume) consumed = true
            // 个人页的 1.5 秒只是它自己的等待上限。首页仍可等同一份历史请求完成。
            if (consume && sharedWithHome && value == null) return null
            if (value == null || nowMs() >= expiresAt) {
                clear()
                return null
            }
            if (consume && !sharedWithHome) work = null
            value
        }
    }
}
