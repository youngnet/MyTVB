package com.mytvb.feature.kids

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.mytvb.feature.player.VideoPlayerStreamResolver
import com.mytvb.model.player.Dash
import com.mytvb.model.player.DashVideo
import com.mytvb.model.player.Durl
import com.mytvb.model.player.PlayInfoModel
import com.mytvb.model.player.SupportFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class KidQualityTest {
    private val resolver = VideoPlayerStreamResolver(DataSource.Factory { error("No network") }, { it })
    private val hd = DashVideo(id = 80, codecId = 7, baseUrl = "https://example.invalid/hd")
    private val sd = hd.copy(id = 32, baseUrl = "https://example.invalid/sd")

    @Test fun menuOnlyListsAvailableDecodableTracksAndMergesCodecs() {
        val response = PlayInfoModel(
            acceptQuality = listOf(120, 112, 80, 64, 32),
            supportFormats = listOf(SupportFormat(quality = 80, newDescription = "1080P")),
            dash = Dash(video = listOf(hd, hd.copy(codecId = 12), sd,
                hd.copy(id = 64, baseUrl = ""), hd.copy(id = 112, codecId = 13)))
        )
        val menu = KidStreams(kidPlayableInfo(response) { it.codecId != 13 }, resolver).qualities
        assertEquals(listOf(80, 32), menu.map { it.id })
        assertEquals("1080P", menu.first().name)
        assertEquals(80, menu.kidInitialQuality(80).id)
        assertEquals(32, menu.kidInitialQuality(64).id)
        assertEquals(80, menu.kidInitialQuality(null).id)
        assertEquals(32, menu.kidInitialQuality(16).id)
    }

    @Test fun nextEpisodeHasItsOwnOptionsEvenWhenOnlyOneQualityRemains() {
        val next = KidStreams(PlayInfoModel(dash = Dash(video = listOf(sd))), resolver)
        assertEquals(32, next.qualities.single().id)
        assertEquals(32, next.qualities.kidInitialQuality(80).id)
    }

    @Test fun directStreamsShowOneOptionAndMissingMediaFailsClosed() {
        val direct = PlayInfoModel(quality = 64, durl = listOf(Durl(url = "https://example.invalid/video")))
        assertEquals(64, KidStreams(direct, resolver).qualities.single().id)
        assertEquals(0, KidStreams(direct.copy(quality = 0), resolver).qualities.single().id)
        val empty = kidPlayableInfo(PlayInfoModel(dash = Dash(video = listOf(hd)))) { false }
        assertTrue(runCatching { KidStreams(empty, resolver) }.isFailure)
    }
}
