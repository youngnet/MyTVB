package com.mytvb.feature.home

import com.mytvb.core.common.coroutine.catchingRequest
import com.mytvb.core.common.log.HomeVideoCardDebugLogger
import com.mytvb.model.video.VideoModel
import com.mytvb.network.api.BiliApi
import com.mytvb.network.grpc.BiliGrpcApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class HotFeedRepository internal constructor(
    private val useAppSource: () -> Boolean,
    private val loadBatch: suspend (Long) -> BiliGrpcApi.AppHotPage
) {
    constructor() : this(
        { FeedSourceSetting.isAppSource(FeedSourceSetting.KEY_HOT_FEED_SOURCE) },
        BiliGrpcApi::popularIndex
    )

    data class NetworkPage(
        val items: List<VideoModel>,
        val hasMore: Boolean,
        val nextAppIdx: Long
    )

    // catchingRequest 而非 runCatching：翻页循环含多个挂起点（gRPC/HTTP），切 tab 等场景
    // 协程取消时 runCatching 会把 CancellationException 吞成 Result.failure，
    // 上层 errorMessage 弹出「Continuation was cancelled」类莫名 Toast；取消必须重抛。
    suspend fun loadNetworkPage(page: Int, pageSize: Int, after: Long): Result<NetworkPage> = catchingRequest {
        val useApp = useAppSource()
        val rawItems: List<VideoModel>
        val hasMore: Boolean
        var cursor = if (useApp && page > 1) after else 0L
        if (useApp) {
            // 官方热门走 gRPC（grpc.biliapi.net，Popular/Index，与官方 App 同源）。
            // 单次响应约 10 余条不足以填满一屏（12+ 格，且无滚动空间会永远触发不了
            // 下一页），用末项 idx 游标连续请求拼满 pageSize，按 aid 去重防御
            // 服务端窗口边界重复；nextIdx=-1 表示到底。刷新（page=1）重置游标。
            // 一整页成功后才交给页面保存游标。中途断网或取消时，重试从上次完整页继续。
            val merged = LinkedHashMap<Long, VideoModel>()
            val requested = hashSetOf<Long>()
            var exhausted = false
            while (merged.size < pageSize && !exhausted) {
                currentCoroutineContext().ensureActive()
                requested.add(cursor)
                val batch = loadBatch(cursor)
                val before = merged.size
                batch.items.forEach { item -> merged.getOrPut(item.aid) { item } }
                cursor = batch.nextIdx
                // 末批也可含有效视频。返回起点或已经请求过的游标时不再重复发请求。
                exhausted = cursor <= 0L || cursor in requested || merged.size == before
            }
            rawItems = merged.values.toList()
            hasMore = !exhausted
        } else {
            rawItems = BiliApi.hotList(page, pageSize)
            hasMore = rawItems.size >= pageSize
        }
        HomeVideoCardDebugLogger.logRejectedCards(
            source = "hot(page=$page,pageSize=$pageSize,source=${if (useApp) "app-grpc" else "web"})",
            items = rawItems
        )
        NetworkPage(
            items = rawItems.filter { it.isSupportedHomeVideoCard },
            hasMore = hasMore,
            nextAppIdx = cursor
        )
    }
}
