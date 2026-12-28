package com.mytvb.model.player

import java.util.RandomAccess
import org.junit.Assert.*
import org.junit.Test

class VideoSnapshotDataTest {
    private fun data(times: List<Long>) = VideoSnapshotData(
        imgXLen = 2, imgYLen = 2, imgXSize = 160, imgYSize = 90,
        images = listOf("//host/a", "http://host/b", "https://host/c"), index = times
    )

    @Test fun skipsHeaderAndKeepsEarlierFrameOnTies() {
        val value = data(listOf(9999, 2, 6, 20, 26, 30, 41))
        assertEquals(2000L, value.quantizeToFrameMs(-99L))
        assertEquals(2000L, value.quantizeToFrameMs(4999))
        assertEquals(6000L, value.quantizeToFrameMs(5000))
        assertEquals(41000L, value.quantizeToFrameMs(Long.MAX_VALUE))
        assertEquals(VideoSnapshotData.Frame("https://host/a", 0, 160, 90, 160, 90, "https://host/a#3"),
            value.resolveFrame(28_000L))
        assertEquals(VideoSnapshotData.Frame("https://host/b", 1, 0, 0, 160, 90, "https://host/b#4"),
            value.resolveFrame(29_000L))
    }

    @Test fun missingMetadataHasNoFrameAndSingleTileClampsBothEnds() {
        assertNull(data(emptyList()).resolveFrame(10L))
        assertNull(data(listOf(0)).quantizeToFrameMs(1L))
        val single = data(listOf(500, 8))
        assertEquals(8000L, single.quantizeToFrameMs(999999L))
        assertEquals(single.resolveFrame(0L), single.resolveFrame(Long.MAX_VALUE))
        assertNull(single.copy(imgXLen = 0).resolveFrame(0L))
        assertNull(single.copy(imgYSize = 0).resolveFrame(0L))
        assertNull(single.copy(images = emptyList()).resolveFrame(0L))
        assertEquals(8000L, single.copy(images = emptyList()).quantizeToFrameMs(0L))
        assertNull(data(listOf(5, 1, 2, 3, 4, 5)).copy(images = listOf("a")).resolveFrame(5000L))
    }

    @Test fun duplicateSecondsAndSheetBoundariesKeepTheOriginalFrameIndex() {
        for (size in 1..12) {
            val seconds = List(size) { i -> (i / 2) * 5L }
            val value = data(listOf(100L) + seconds)
            for (target in 0L..35L) {
                val match = seconds.binarySearch(target)
                val above = -match - 1
                val expected = when {
                    match >= 0 -> match
                    above == 0 -> 0
                    above == size -> size - 1
                    target - seconds[above - 1] <= seconds[above] - target -> above - 1
                    else -> above
                }
                val frame = value.resolveFrame(target * 1000L)!!
                assertEquals(seconds[expected] * 1000L, value.quantizeToFrameMs(target * 1000L))
                assertEquals(expected / 4, frame.imageIndex)
                assertEquals(expected % 2 * 160, frame.offsetX)
                assertEquals(expected % 4 / 2 * 90, frame.offsetY)
                assertTrue(frame.cacheKey.endsWith("#$expected"))
            }
        }
    }

    @Test fun repeatedPreviewsReadOnlyTheBinarySearchPath() {
        val timeline = object : AbstractList<Long>(), RandomAccess {
            override val size = 10_001
            var reads = 0
            override fun get(index: Int): Long {
                reads++
                return index * 3L
            }
        }
        val value = data(timeline).copy(imgXLen = 100, imgYLen = 100)
        repeat(200) { i ->
            val position = i * 147_000L + 1000
            assertNotNull(value.resolveFrame(position))
            assertNotNull(value.quantizeToFrameMs(position))
        }
        assertTrue("timeline reads=${timeline.reads}", timeline.reads <= 400 * 17)
    }
}
