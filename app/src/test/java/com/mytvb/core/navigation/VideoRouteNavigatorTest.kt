package com.mytvb.core.navigation

import com.mytvb.feature.detail.VideoDetailFragment
import com.mytvb.model.video.HistoryModel
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.VideoModel
import com.mytvb.model.video.VideoPvModel
import org.junit.Assert.assertEquals
import org.junit.Test

class VideoRouteNavigatorTest {
    private val card = VideoModel(aid = 1L, bvid = "BVmulti", cid = 222L)
    private fun history(business: String = "archive", cid: Long = 222L) =
        HistoryVideoModel(
            history = HistoryModel(oid = 1L, bvid = card.bvid, cid = cid, business = business),
            progress = 90L, duration = 300L
        ).toVideoModel()

    private fun resolve(
        video: VideoModel,
        lastCid: Long = 111L,
        seekMs: Long = 0L,
        resume: Boolean = true,
        preferLast: Boolean = true
    ) = VideoRouteNavigator.resolvePlaybackTarget(video, seekMs, resume, preferLast) { lastCid }

    @Test fun historyUsesClickedPageAndItsOwnTimeEvenIfLastLocalPageDiffers() {
        for (lastCid in listOf(0L, 111L, 222L)) {
            val target = resolve(history(), lastCid)
            assertEquals(222L, target.video.cid)
            assertEquals(90_000L, target.seekPositionMs)
        }
        assertEquals(222L, resolve(history(business = "")).video.cid)
        assertEquals(222L, resolve(card.copy(historyBusiness = "archive", historyProgress = 90)).video.cid)
    }

    @Test fun detailFirstKeepsOnlyHistoryPagesStillPresentInTheVideo() {
        val video = card.copy(cid = 111L)
        val pages = listOf(VideoPvModel(cid = 111L), VideoPvModel(cid = 222L))
        val target = resolve(VideoDetailFragment.applyEntryHistory(video, 222L, 90L, pages))
        assertEquals(222L, target.video.cid)
        assertEquals(90_000L, target.seekPositionMs)
        for (invalid in listOf(0L, 333L)) {
            val dropped = resolve(VideoDetailFragment.applyEntryHistory(video, invalid, 90L, pages))
            assertEquals(111L, dropped.video.cid)
            assertEquals(0L, dropped.seekPositionMs)
        }
    }

    @Test fun normalCardCanResumeAnotherPageButNeverCarriesOverItsOldTime() {
        val target = resolve(card.copy(historyProgress = 90L))
        assertEquals(111L, target.video.cid)
        assertEquals(0L, target.video.historyProgress)
        assertEquals(0L, target.seekPositionMs)
        assertEquals(111L, resolve(card).video.cid)
        assertEquals(90_000L, resolve(card.copy(historyProgress = 90L), lastCid = 222L).seekPositionMs)
    }

    @Test fun missingPageCannotAttachAnUnverifiedTimeToALocalPage() {
        val target = resolve(history(cid = 0L))
        assertEquals(111L, target.video.cid)
        assertEquals(0L, target.seekPositionMs)
        assertEquals(90_000L, resolve(history(cid = 0L), lastCid = 0L).seekPositionMs)
    }

    @Test fun manualSelectionAndExplicitSeekOverrideLocalPage() {
        assertEquals(222L, resolve(card, preferLast = false).video.cid)
        val target = resolve(card, seekMs = 5_000L, resume = false)
        assertEquals(222L, target.video.cid)
        assertEquals(5_000L, target.seekPositionMs)
    }

    @Test fun resumeDisabledAndFinishedHistoryDoNotSupplyAnImplicitSeek() {
        val target = resolve(history(), resume = false)
        assertEquals(222L, target.video.cid)
        assertEquals(0L, target.seekPositionMs)
        assertEquals(0L, resolve(history().copy(historyProgress = -1)).seekPositionMs)
    }

    @Test fun episodesAndCardsWithNoBvidDoNotUseLocalPages() {
        assertEquals(222L, resolve(card.copy(epid = 15L)).video.cid)
        assertEquals(222L, resolve(card.copy(goto = "pgc", sid = 2L)).video.cid)
        assertEquals(222L, resolve(card.copy(bvid = "")).video.cid)
    }
}
