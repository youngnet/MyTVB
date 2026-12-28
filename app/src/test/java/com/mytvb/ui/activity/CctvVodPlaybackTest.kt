package com.mytvb.ui.activity

import com.mytvb.feature.cctv.vod.CctvPlayInfo
import com.mytvb.feature.cctv.vod.CctvQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CctvVodPlaybackTest {
    private val high = CctvQuality(1280, 720, 2_000_000, "https://example.org/video/2000.m3u8?episode=1")
    private val info = CctvPlayInfo(
        hlsUrl = "https://example.org/standard.m3u8",
        title = "Episode",
        qualities = listOf(high)
    )

    @Test fun firstPlayAutomaticAndUnavailableQualityUseStandardPlaylist() {
        for (saved in listOf(null, "auto", "850", "")) {
            assertNull(info.rememberedQualityUrl(saved))
        }
        assertNull(info.copy(qualities = emptyList()).rememberedQualityUrl("2000"))
    }

    @Test fun manualHighQualityRemainsSelectable() {
        assertEquals(high.url, info.rememberedQualityUrl("2000"))
    }

    @Test fun durationWithoutPlayableFramesDoesNotCancelTimeout() {
        assertFalse(webVideoReady(ready = 0, paused = true, userPaused = false))
        assertFalse(webVideoReady(ready = 1, paused = false, userPaused = false))
        assertFalse(webVideoReady(ready = 2, paused = true, userPaused = false))
        assertTrue(webVideoReady(ready = 2, paused = false, userPaused = false))
        assertTrue(webVideoReady(ready = 3, paused = true, userPaused = true))
    }
}
