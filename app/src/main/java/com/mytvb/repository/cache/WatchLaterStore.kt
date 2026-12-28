package com.mytvb.repository.cache

import com.mytvb.core.common.cache.OnDemandRequestCache
import com.mytvb.model.BaseResponse
import com.mytvb.model.video.LaterWatchWrapper
import com.mytvb.network.api.ApiService
import com.mytvb.network.session.NetworkSessionGateway
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.network.session.RequestSessionSnapshot
import com.mytvb.network.session.StaleSessionException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 首页、长按菜单和个人页共享一份列表。只有完整的成功响应可短时复用。 */
class WatchLaterStore(
    private val api: ApiService,
    private val session: NetworkSessionGateway,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private data class Key(val session: RequestSessionSnapshot, val revision: Long)

    private class IndexedList(val response: BaseResponse<LaterWatchWrapper>) {
        val aids = hashSetOf<Long>()
        val byBvid = hashMapOf<String, Long>()

        init {
            if (response.isSuccess) response.data?.list?.forEach { video ->
                if (video.aid > 0) aids.add(video.aid)
                if (video.bvid.isNotBlank()) byBvid[video.bvid.lowercase()] = video.aid
            }
        }
    }

    private val version = AtomicLong()
    val revision: Long get() = version.get()
    private val cache = OnDemandRequestCache<Key, IndexedList>(
        maxEntries = 1, maxAgeMs = 15_000L, scope = scope, nowMs = nowMs,
        canCache = { it.response.isSuccess && it.response.data != null }
    )

    fun invalidate() {
        version.incrementAndGet()
        cache.clear()
    }

    private fun checkCurrent(key: Key) {
        if (key.revision != revision || !session.isLoggedIn()) throw StaleSessionException()
        RequestSessionScope.requireCurrent(key.session)
    }

    private suspend fun index(reuseRecent: Boolean = true): IndexedList {
        val key = Key(RequestSessionScope.capture(), revision)
        // 页面只跳过已完成的快照。没有快照时清空会使正在共享的请求也无法写回。
        if (!reuseRecent && cache.peek(key) != null) cache.clearCompleted()
        return cache.getOrLoad(key) {
            checkCurrent(key)
            val response = api.getLaterWatch()
            checkCurrent(key)
            IndexedList(session.syncAuthState(response, source = "getLaterWatch"))
        }.also { checkCurrent(key) }
    }

    suspend fun load(reuseRecent: Boolean): BaseResponse<LaterWatchWrapper> = index(reuseRecent).response

    suspend fun contains(aid: Long?, bvid: String?): Boolean {
        if ((aid ?: 0L) <= 0L && bvid.isNullOrBlank()) return false
        if (!session.isLoggedIn()) return false
        val list = index()
        return aid in list.aids || (!bvid.isNullOrBlank() && bvid.lowercase() in list.byBvid)
    }

    suspend fun resolveAid(aid: Long?, bvid: String?): Long? {
        if (aid != null && aid > 0L) return aid
        if (bvid.isNullOrBlank()) return null
        return index().byBvid[bvid.lowercase()]?.takeIf { it > 0L }
    }
}
