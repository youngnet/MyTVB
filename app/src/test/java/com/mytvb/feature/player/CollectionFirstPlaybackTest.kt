package com.mytvb.feature.player

import com.mytvb.feature.player.PlayerSessionCoordinator.ContinuationPlan
import com.mytvb.feature.player.VideoPlayerViewModel.EpisodeCatalogSource
import com.mytvb.feature.player.VideoPlayerViewModel.PlayableEpisode
import com.mytvb.feature.player.settings.AfterPlayMode
import com.mytvb.model.video.VideoModel
import com.mytvb.model.video.detail.UgcSeason
import com.mytvb.model.video.detail.VideoDetailModel
import com.mytvb.model.video.detail.VideoView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollectionFirstPlaybackTest {
    private val first = PlayableEpisode(
        cid = 11L, title = "第一集", aid = 1L, bvid = "BV1", source = EpisodeCatalogSource.UGC_SEASON
    )
    private val second = first.copy(cid = 21L, title = "第二集", aid = 2L, bvid = "BV2")
    private val related = VideoModel(aid = 3L, bvid = "BV3", title = "推荐")
    private val coordinator = PlayerSessionCoordinator().apply {
        updateCurrentVideo(VideoModel(aid = 1L, bvid = "BV1", cid = 11L))
        updateRelatedVideos(listOf(related))
        replacePlayQueue(listOf(VideoModel(aid = 4L, bvid = "BV4", title = "列表下一条")))
    }

    private fun plan(
        mode: AfterPlayMode = AfterPlayMode.COLLECTION_FIRST,
        exit: Boolean = true
    ): ContinuationPlan {
        val next = coordinator.getEpisodes().getOrNull(coordinator.getSelectedEpisodeIndex() + 1)
        return coordinator.buildContinuationPlan(
            afterPlayMode = mode,
            exitPlayerWhenPlaybackFinished = exit,
            hasNextEpisode = next != null,
            nextEpisode = next
        )
    }

    @Test
    fun collectionWinsOverRecommendationsAndQueueAtCountdownAndCompletion() {
        coordinator.updateEpisodes(listOf(first, second))
        repeat(2) {
            val intent = (plan() as ContinuationPlan.PlayIntent).intent
            assertEquals(AfterPlayMode.COLLECTION_FIRST, intent.mode)
            assertEquals(ContinuationPlaybackIntent.Kind.NEXT_EPISODE, intent.kind)
            assertEquals(1, intent.episodeIndex)
            assertEquals(second.bvid, intent.target.bvid)
            assertEquals(second.cid, intent.target.cid)
        }
    }

    @Test
    fun standaloneVideoUsesRecommendationsAndLeavesQueueUntouched() {
        val intent = (plan() as ContinuationPlan.PlayIntent).intent
        assertEquals(AfterPlayMode.COLLECTION_FIRST, intent.mode)
        assertEquals(ContinuationPlaybackIntent.Kind.RECOMMEND, intent.kind)
        assertEquals(related, intent.video)
        assertNull(intent.episodeIndex)
        val queued = (plan(AfterPlayMode.PLAY_QUEUE) as ContinuationPlan.PlayIntent).intent
        assertEquals("BV4", queued.target.bvid)
    }

    @Test
    fun lastEpisodeRespectsExitSettingEvenWithRecommendations() {
        coordinator.updateEpisodes(listOf(first, second))
        coordinator.updateSelectedEpisodeIndex(1)
        assertEquals(ContinuationPlan.ExitPlayer, plan())
        assertEquals(ContinuationPlan.ShowController, plan(exit = false))
    }

    @Test
    fun singleEpisodeOrMissingSeasonEntriesDoNotStartRecommendations() {
        coordinator.updateEpisodes(listOf(first))
        assertEquals(ContinuationPlan.ExitPlayer, plan())
        coordinator.updateEpisodes(emptyList())
        coordinator.updateVideoInfo(VideoDetailModel(view = VideoView(ugcSeason = UgcSeason(id = 1L))))
        assertEquals(ContinuationPlan.ExitPlayer, plan())
        coordinator.updateVideoInfo(VideoDetailModel(view = VideoView()))
        assertEquals(related, (plan() as ContinuationPlan.PlayIntent).intent.video)
    }

    @Test
    fun blockedEpisodeDoesNotSwitchToRecommendations() {
        coordinator.updateEpisodes(listOf(first, second))
        coordinator.setContentGate(isVideoAllowed = { true }, isEpisodeAllowed = { it != second })
        assertEquals(ContinuationPlan.ExitPlayer, plan())
    }

    @Test
    fun multiPageAndSeriesCatalogsFollowTheirOwnOrderAndStopAtTheEnd() {
        for (source in listOf(EpisodeCatalogSource.PAGES, EpisodeCatalogSource.PGC_EPISODES)) {
            val start = first.copy(source = source)
            val next = if (source == EpisodeCatalogSource.PAGES) {
                start.copy(cid = 12L)
            } else {
                second.copy(source = source, epId = 22L, seasonId = 7L)
            }
            coordinator.updateEpisodes(listOf(start, next))
            coordinator.updateSelectedEpisodeIndex(0)
            val intent = (plan() as ContinuationPlan.PlayIntent).intent
            assertEquals(ContinuationPlaybackIntent.Kind.NEXT_EPISODE, intent.kind)
            assertEquals(next.cid, intent.target.cid)
            coordinator.updateSelectedEpisodeIndex(1)
            assertEquals(ContinuationPlan.ExitPlayer, plan())
        }
    }

    @Test
    fun replayMatchesExactPageBeforeSharedArchiveId() {
        val last = second.copy(cid = 22L, title = "第二集 P2")
        val episodes = listOf(first, second, last)
        coordinator.updateEpisodes(episodes)
        val index = VideoPlayerViewModel.resolveReplayEpisodeIndex(episodes, last.cid, last.bvid)
        assertEquals(2, index)
        coordinator.updateSelectedEpisodeIndex(index)
        assertEquals(ContinuationPlan.ExitPlayer, plan())
        assertEquals(1, VideoPlayerViewModel.resolveReplayEpisodeIndex(episodes, 999L, second.bvid))
    }

    @Test
    fun explicitModesStillUseOnlyTheirOwnSource() {
        coordinator.updateEpisodes(listOf(first, second))
        val recommended = (plan(AfterPlayMode.RECOMMEND) as ContinuationPlan.PlayIntent).intent
        assertEquals(related, recommended.video)
        assertEquals(ContinuationPlan.ExitPlayer, plan(AfterPlayMode.NOTHING))
        coordinator.updateEpisodes(emptyList())
        assertEquals(ContinuationPlan.ExitPlayer, plan(AfterPlayMode.NEXT_EPISODE))
        coordinator.updateRelatedVideos(emptyList())
        assertEquals(ContinuationPlan.ExitPlayer, plan())
    }
}
