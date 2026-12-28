package com.mytvb.feature.player.view

import android.graphics.Bitmap
import com.mytvb.core.ui.image.SimpleDisposable
import com.mytvb.model.player.VideoSnapshotData
import com.mytvb.model.player.VideoSnapshotData.Frame
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class SeekPreviewLoaderTest {
    private val sprite = Mockito.mock(Bitmap::class.java)
    private val data = VideoSnapshotData(
        imgXLen = 10, imgYLen = 10, imgXSize = 160, imgYSize = 90,
        images = listOf("//host/a", "http://host/b", "https://host/c", "//host/d", "//host/e", "//host/f"),
        index = listOf(9999L) + (0L..599L)
    )

    private inner class Call(val url: String, val result: (Bitmap?) -> Unit, val job: Job = Job()) {
        fun success() = result(sprite)
    }

    private val requests = mutableListOf<Call>()
    private val frames = mutableListOf<Frame>()
    private fun loader(prefetch: Boolean = false) = SeekPreviewLoader(
        prefetch,
        fetch = { url, result ->
            val call = Call(url, result)
            requests.add(call)
            SimpleDisposable(call.job)
        },
        display = { bitmap, frame ->
            assertSame(sprite, bitmap)
            frames += frame
        }
    )

    @Test fun hundredMovesWaitForOneSheetAndRenderOnlyTheLastFrame() {
        val preview = loader()
        repeat(100) { assertFalse(preview.show(data, it * 1000L, redraw = true)) }
        assertTrue(frames.isEmpty())
        val call = requests.single()
        assertFalse(call.job.isCancelled)
        call.success()
        assertEquals(data.resolveFrame(99_000), frames.single())
        repeat(100) { assertTrue(preview.show(data, 99_000L)) }
        assertEquals(1, frames.size)
        assertTrue(preview.show(data, 99_000L, redraw = true))
        assertEquals(2, frames.size)
        assertTrue(preview.show(data, 55_000L))
        assertEquals(data.resolveFrame(55_000L), frames.last())
        assertEquals(1, requests.size)
    }

    @Test fun returningToCachedSheetDropsAnObsoleteCallback() {
        val preview = loader()
        preview.show(data, 0)
        requests.single().success()
        preview.show(data, 100_000)
        assertTrue(preview.show(data, 0))
        assertTrue(requests.last().job.isCancelled)
        requests.last().success()
        assertEquals(listOf(0, 0), frames.map { it.imageIndex })
    }

    @Test fun alreadyPrefetchedSheetBecomesVisibleWithoutADuplicateFetch() {
        val preview = loader(prefetch = true)
        preview.show(data, 0)
        requests.single().success()
        assertEquals(listOf("https://host/a", "https://host/b"), requests.map { it.url })
        preview.show(data, 100_000)
        preview.show(data, 135_000)
        assertEquals(2, requests.size)
        requests[1].success()
        assertEquals(data.resolveFrame(135_000L), frames.last())
        assertEquals("https://host/c", requests[2].url)
        preview.cancel()
        assertTrue(requests[2].job.isCancelled)
        requests[2].success()
        assertEquals(2, frames.size)
        preview.show(data, 200_000)
        assertEquals(4, requests.size)
    }

    @Test fun hideDisposesBothNeighborsAndRejectsLateCallbacksEvenForTheSameUrl() {
        val preview = loader(prefetch = true)
        preview.show(data, 100_000)
        requests.single().success()
        val preloads = requests.drop(1)
        assertEquals(2, preloads.size)
        preview.cancel()
        assertTrue(preloads.all { it.job.isCancelled })
        assertFalse(preview.show(data, 0L))
        preloads.forEach { it.success() }
        assertEquals(1, frames.size)
        requests.last().success()
        assertEquals(listOf(1, 0), frames.map { it.imageIndex })
    }

    @Test fun switchingVideosWithMatchingUrlsDoesNotReuseOrReplaceTheNewImage() {
        val preview = loader()
        preview.show(data, 10_000)
        val old = requests.single()
        val next = data.copy()
        preview.show(next, 10_000)
        assertTrue(old.job.isCancelled)
        old.success()
        assertTrue(frames.isEmpty())
        requests.last().success()
        assertEquals(1, frames.size)
        preview.clear()
        assertFalse(preview.show(next, 10_000))
        assertEquals(3, requests.size)
    }

    @Test fun failureAtCurrentPositionIsRetryableAndARepeatedCallbackIsIgnored() {
        val preview = loader()
        assertFalse(preview.show(data, 0))
        val first = requests.single()
        first.result(null)
        assertFalse(preview.show(data, 0))
        first.success()
        assertTrue(frames.isEmpty())
        requests.last().success()
        assertEquals(1, frames.size)
        assertEquals(2, requests.size)
    }

    @Test fun jumpingFarAwayAndMissingFramesDisposeUnusedWork() {
        val preview = loader(prefetch = true)
        val incomplete = data.copy(images = data.images.take(5))
        preview.show(incomplete, 100_000)
        requests.single().success()
        preview.show(incomplete, 400_000)
        assertTrue(requests[1].job.isCancelled)
        assertTrue(requests[2].job.isCancelled)
        assertFalse(preview.show(incomplete, 500_000))
        assertTrue(requests.last().job.isCancelled)
        requests.last().success()
        assertEquals(1, frames.size)
    }

    @Test fun sheetWindowIsBoundedAndClearedOnDetach() {
        val preview = loader(prefetch = true)
        repeat(6) { n ->
            preview.show(data, n * 100_000L)
            requests.single { it.url == data.imageUrlAt(n) }.success()
        }
        assertEquals(6, requests.size)
        assertEquals(6, frames.size)
        assertFalse(preview.show(data, 0L))
        assertEquals(7, requests.size)
        preview.clear()
        assertTrue(requests.last().job.isCancelled)
        assertFalse(preview.show(data, 500_000L))
    }
}
