package com.mytvb.feature.home

import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.VideoModel

/** 首屏复用推荐流和历史页的过滤结果，不额外生成内容。 */
internal data class HomeSpotlight(
    val features: List<VideoModel>,
    val shelf: List<VideoModel>,
    val continuing: Boolean
) {
    /** 新列沿用哪个旧控件。先保留同一视频，再给新内容分配剩余控件。 */
    internal fun shelfSlots(previous: HomeSpotlight): List<Int> {
        val free = (0 until LIMIT).toMutableList()
        val slots = MutableList(LIMIT) { -1 }
        shelf.forEachIndexed { column, video ->
            val old = free.firstOrNull { previous.shelf.getOrNull(it)?.homeKey == video.homeKey }
            if (old != null) {
                slots[column] = old
                free.remove(old)
            }
        }
        for (column in slots.indices) {
            if (slots[column] == -1) slots[column] = free.removeAt(0)
        }
        return slots
    }

    /** 只恢复卡片行内已有的焦点，不抢导航栏或主图按钮的焦点。 */
    internal fun shelfFocus(previous: HomeSpotlight, column: Int): Int {
        val key = previous.shelf.getOrNull(column)?.homeKey ?: return -1
        val matching = shelf.indexOfFirst { it.homeKey == key }
        return if (matching >= 0) matching else minOf(column, shelf.lastIndex)
    }

    companion object {
        const val LIMIT = 4
        private val videoTypes = setOf("archive", "pgc", "")

        fun create(recommendations: List<VideoModel>, history: List<VideoModel>): HomeSpotlight {
            val videos = recommendations.filter { it.isSupportedHomeVideoCard }.distinctBy { it.homeKey }
            val features = videos.filterNot { it.isPortrait }.ifEmpty { videos }.take(LIMIT)
            val continuing = history.isNotEmpty()
            val shelf = if (continuing) history else {
                val keys = features.mapTo(hashSetOf()) { it.homeKey }
                // 短列表可复用主图以外的推荐，同一行不出现重复视频。
                videos.filterNot { it.homeKey in keys } + features.drop(1)
            }
            return HomeSpotlight(features, shelf.take(LIMIT), continuing)
        }

        fun unfinished(items: List<HistoryVideoModel>): List<VideoModel> = items.asSequence()
            .filter { it.covers == null && it.progress > 0 && it.progress < it.duration }
            .filter { it.history?.business.orEmpty() in videoTypes }
            .map { it.toVideoModel().copy(typeName = it.tagName) }
            .filter { it.isSupportedHomeVideoCard }
            .distinctBy { it.homeKey }
            .toList()
    }
}

internal val VideoModel.homeKey: String
    get() = when {
        bvid.isNotBlank() -> bvid
        aid > 0 -> "av$aid"
        playbackEpId > 0 -> "ep$playbackEpId"
        else -> "ss$playbackSeasonId"
    }

internal val VideoModel.remainingMinutes: Long
    get() = (durationValue - historyProgress).coerceAtLeast(0).let { it / 60 + if (it % 60 == 0L) 0 else 1 }
