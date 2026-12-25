package com.mytvb.feature.kids

/** 仅记录当前已展示的少儿卡片和校验过的正片。跨节目切换必须由用户发起。 */
internal data class KidQueueItem(val card: KidCard, val episode: KidEpisode? = null) {
    val title get() = episode?.title ?: card.title
}

internal class KidPlaybackQueue private constructor(val items: List<KidQueueItem>, val start: Int) {
    fun autoNext(index: Int): Int? {
        val current = items.getOrNull(index) ?: return null
        val next = items.getOrNull(index + 1) ?: return null
        val episode = current.episode ?: return null
        if (current.card.playlistEpisode != 0L || current.card != next.card) return null
        if (episode.seasonId <= 0 || episode.seasonId != current.card.seasonId ||
            next.episode?.seasonId != episode.seasonId) return null
        return index + 1
    }

    companion object {
        fun forCard(card: KidCard, visible: List<KidCard>, episodes: List<KidEpisode>): KidPlaybackQueue {
            require(card in visible)
            if (card.seasonId > 0 && card.playlistEpisode == 0L) {
                require(episodes.isNotEmpty() && episodes.all { it.seasonId == card.seasonId })
                val start = if (card.startEpisode > 0) episodes.indexOfFirst { it.id == card.startEpisode } else 0
                require(start >= 0)
                return KidPlaybackQueue(episodes.map { KidQueueItem(card, it) }, start)
            }
            val manual = visible.filter { it.seasonId == 0L || it.playlistEpisode > 0 }
            return KidPlaybackQueue(manual.map { KidQueueItem(it) }, manual.indexOf(card))
        }
    }
}
