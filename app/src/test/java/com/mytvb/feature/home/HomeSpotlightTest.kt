package com.mytvb.feature.home

import com.mytvb.core.navigation.VideoRouteNavigator
import com.mytvb.model.video.Dimension
import com.mytvb.model.video.HistoryModel
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.model.video.VideoModel
import org.junit.Assert.*
import org.junit.Test

class HomeSpotlightTest {
    private fun video(id: Int) = VideoModel(aid = id.toLong(), bvid = "BV$id",
        pic = "cover$id", title = "Title $id", duration = 180)

    private fun record(id: Int, progress: Long, business: String = "archive") =
        HistoryVideoModel(title = "Title $id", cover = "cover$id", progress = progress, duration = 180,
            history = HistoryModel(oid = id.toLong(), bvid = "BV$id", business = business, cid = 501))

    @Test fun guestHasFourDistinctFeaturesAndFourOtherRecommendations() {
        val feed = (1..12).map(::video)
        val result = HomeSpotlight.create(feed + feed, emptyList())
        assertFalse(result.continuing)
        assertEquals(feed.take(4), result.features)
        assertEquals(feed.drop(4).take(4), result.shelf)
    }

    @Test fun prefersLandscapeAndExcludesMissingArtAndUnplayableRows() {
        val portrait = video(1).copy(dimension = Dimension(900, 1600))
        val list = listOf(portrait, video(2).copy(pic = ""), video(3).copy(isLive = true),
            video(4).copy(aid = 0, bvid = ""), video(5), video(5))
        val result = HomeSpotlight.create(list, emptyList())
        assertEquals(listOf(video(5)), result.features)
        assertEquals(listOf(portrait), result.shelf)
        assertEquals(listOf(portrait), HomeSpotlight.create(listOf(portrait), emptyList()).features)
    }

    @Test fun shortAndEmptyFeedsDoNotInventContent() {
        val one = HomeSpotlight.create(listOf(video(1)), emptyList())
        assertTrue(one.shelf.isEmpty())
        assertTrue(HomeSpotlight.create(emptyList(), emptyList()).features.isEmpty())
        val two = HomeSpotlight.create(listOf(video(1), video(2)), emptyList())
        assertEquals(listOf(video(2)), two.shelf)
    }

    @Test fun historyKeepsOnlyPlayableUnfinishedVideosAndResolvesEmbeddedIds() {
        val history = HomeSpotlight.unfinished(listOf(
            record(1, -1), record(2, 0), record(3, 180), record(4, 200),
            record(5, 100, "live"), record(6, 100, "article"), record(7, 100).copy(cover = ""),
            record(8, 119), record(8, 10), record(9, 120, "pgc")
        ))
        assertEquals(listOf("BV8", "BV9"), history.map { it.bvid })
        assertEquals(501L, history.first().cid)
        assertEquals(119L, history.first().historyProgress)
        assertEquals(2L, history.first().remainingMinutes)
        assertEquals(1L, history.last().remainingMinutes)
        val result = HomeSpotlight.create((1..10).map(::video), history)
        assertTrue(result.continuing)
        assertEquals(history, result.shelf)
    }

    @Test fun skipsGalleryRecordsEvenWhenTheServerProvidesADuration() {
        val gallery = record(1, 25).copy(covers = listOf("p1", "p2"))
        val valid = record(2, 179)
        val items = HomeSpotlight.unfinished(listOf(gallery, valid))
        assertEquals("BV2", items.single().bvid)
        assertEquals(1L, items.single().remainingMinutes)
    }

    @Test fun onlyExplicitSeriesOpenTheEpisodePage() {
        val ordinary = video(1).copy(sid = 9, seasonType = 1)
        assertFalse(VideoRouteNavigator.hasSeriesDetail(ordinary))
        assertTrue(VideoRouteNavigator.hasSeriesDetail(ordinary.copy(goto = "pgc")))
        assertTrue(VideoRouteNavigator.hasSeriesDetail(ordinary.copy(epid = 12)))
        assertTrue(VideoRouteNavigator.hasSeriesDetail(video(2).copy(redirectUrl = "/bangumi/play/ss9")))
        assertFalse(VideoRouteNavigator.hasSeriesDetail(video(3).copy(epid = 12)))
    }

    @Test fun historyShelfPreservesServerOrderAndLimitsTheFirstScreen() {
        val items = HomeSpotlight.unfinished((9 downTo 1).map { record(it, 45) })
        val result = HomeSpotlight.create(listOf(video(25)), items)
        assertEquals(listOf(9L, 8L, 7L, 6L), result.shelf.map { it.aid })
    }

    @Test fun watchingTheThirdCardMovesItsViewAndFocusToTheFront() {
        val old = HomeSpotlight.create(listOf(video(9)), (1..4).map(::video))
        val updated = video(3).copy(historyProgress = 90)
        val next = old.copy(shelf = listOf(updated, video(1), video(2), video(4)))
        assertEquals(listOf(2, 0, 1, 3), next.shelfSlots(old))
        assertEquals(0, next.shelfFocus(old, 2))
        assertEquals(-1, next.shelfFocus(old, -1))
    }

    @Test fun removedCardsStayInTheNearestColumnAndAnEmptyRowHasNoTarget() {
        val old = HomeSpotlight.create(listOf(video(9)), (1..4).map(::video))
        val next = old.copy(shelf = listOf(video(4), video(5)))
        assertEquals(1, next.shelfFocus(old, 2))
        assertEquals(0, next.shelfFocus(old, 3))
        assertEquals(-1, next.copy(shelf = emptyList()).shelfFocus(old, 0))
        assertEquals(-1, next.shelfFocus(old, 8))
    }

    @Test fun allFourCardReordersKeepEverySurvivingCoverAndNeverReuseAViewTwice() {
        val old = HomeSpotlight.create(listOf(video(9)), (1..4).map(::video))
        fun checkOrder(ids: List<Int>) {
            val next = old.copy(shelf = ids.map(::video))
            val slots = next.shelfSlots(old)
            assertEquals(listOf(0, 1, 2, 3), slots.sorted())
            ids.forEachIndexed { column, id ->
                if (id <= 4) {
                    assertEquals(id - 1, slots[column])
                    assertEquals(column, next.shelfFocus(old, id - 1))
                }
            }
            if (ids.size < 4) for (id in 1..5) if (id !in ids) checkOrder(ids + id)
        }
        checkOrder(emptyList())
    }
}
