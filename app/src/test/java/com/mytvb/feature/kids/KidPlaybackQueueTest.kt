package com.mytvb.feature.kids

import com.mytvb.feature.player.SeasonArchiveGrouping
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KidPlaybackQueueTest {
    private val series = KidCard(0, 0, "剧集", "", "", "", "", 0, seasonId = 9)
    private val clip = KidCard(1, 2, "视频", "", "", "", "", 60)
    private val episodes = listOf(KidEpisode(9, 11, 1, "第一集"), KidEpisode(9, 12, 2, "第二集"))

    @Test fun seriesOnlyAdvancesWithinVerifiedEpisodes() {
        val queue = KidPlaybackQueue.forCard(series, listOf(series, clip), episodes)
        assertEquals(1, queue.autoNext(0))
        assertNull(queue.autoNext(1))
        assertEquals(episodes, queue.items.map { it.episode })
    }

    @Test fun episodeTrayUsesVerifiedArtworkAndPreservesEpisodeOrder() {
        val card = series.copy(cover = "season.jpg")
        val list = listOf(episodes.first().copy(cover = "first.jpg", seconds = 240), episodes.last())
        val queue = KidPlaybackQueue.forCard(card, listOf(card, clip), list)
        val entries = queue.items.map { it.toPickerEntry() }
        assertEquals(listOf("first.jpg", "season.jpg"), entries.map { it.cover })
        assertEquals(listOf(240L, 0L), entries.map { it.duration })
        assertEquals(listOf("第一集", "第二集"), entries.map { it.panelTitle })
        assertEquals(listOf(11L, 12L), entries.map { it.epId })
        assertTrue(entries.all { it.bvid.isEmpty() })
        val groups = SeasonArchiveGrouping.build(entries)
        assertEquals(listOf(0, 1), groups.map { it.pages.single().globalIndex })
    }

    @Test fun trayDoesNotExpandPinnedEpisodesOrIncludeHiddenClips() {
        val first = series.copy(playlistEpisode = 11L)
        val second = series.copy(playlistEpisode = 12L)
        val queue = KidPlaybackQueue.forCard(second, listOf(first, second), emptyList())
        val entries = queue.items.map { it.toPickerEntry() }
        assertEquals(listOf(11L, 12L), entries.map { it.epId })
        assertEquals(1, SeasonArchiveGrouping.groupIndexOf(SeasonArchiveGrouping.build(entries), queue.start))
        assertNull(queue.autoNext(0))
        assertEquals(60L, KidQueueItem(clip).toPickerEntry().duration)
    }

    @Test fun clipsAreManualAndStartAtTheSelectedItem() {
        val other = clip.copy(aid = 2, cid = 3)
        val queue = KidPlaybackQueue.forCard(other, listOf(clip, other), emptyList())
        assertEquals(1, queue.start)
        assertNull(queue.autoNext(0))
        assertNull(queue.autoNext(1))
    }

    @Test fun specificPlaylistEntriesCannotExpandIntoAWholeSeries() {
        val pinned = series.copy(playlistEpisode = 11)
        val queue = KidPlaybackQueue.forCard(pinned, listOf(pinned, clip), emptyList())
        assertNull(queue.autoNext(0))
        assertEquals(pinned, queue.items[0].card)
        assertTrue(runCatching { KidPlaybackQueue.forCard(pinned, listOf(clip), emptyList()) }.isFailure)
    }

    @Test fun invalidOrMixedSeriesCannotBeQueued() {
        assertTrue(runCatching { KidPlaybackQueue.forCard(series, listOf(series), emptyList()) }.isFailure)
        assertTrue(runCatching {
            KidPlaybackQueue.forCard(series, listOf(series), episodes + KidEpisode(42, 3, 4, "跨剧"))
        }.isFailure)
    }
}
