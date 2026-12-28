package com.mytvb.core.ui.image

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.collection.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

@OptIn(ExperimentalCoroutinesApi::class)
class AvatarPendantTest {
    private val bitmap = Mockito.mock(Bitmap::class.java)
    private val avatar = Mockito.mock(AvatarBadgeView::class.java, Mockito.CALLS_REAL_METHODS)
    private val clazz = AvatarBadgeView::class.java
    private fun field(name: String) = clazz.getDeclaredField(name).apply { isAccessible = true }.get(avatar)

    init {
        Mockito.doReturn(Mockito.mock(Context::class.java)).`when`(avatar).context
        Mockito.doReturn(Mockito.mock(Resources::class.java)).`when`(avatar).resources
        Mockito.doReturn(80).`when`(avatar).width
    }

    @Suppress("UNCHECKED_CAST")
    private fun cache() = ImageLoader::class.java.getDeclaredField("cache")
        .apply { isAccessible = true }.get(ImageLoader) as LruCache<String, Bitmap>

    @Test fun cancelReleasesTheCallbackEvenIfAnOldFetchReturns() {
        val delivered = mutableListOf<Bitmap?>()
        val request = BitmapRequest { delivered.add(it) }
        val job = Job()
        lateinit var finish: (Bitmap?) -> Unit
        request.start {
            finish = it
            SimpleDisposable(job)
        }
        request.cancel()
        assertTrue(job.isCancelled)
        finish(bitmap)
        assertTrue(delivered.isEmpty())
    }

    @Test fun immediateHitAndFailureAreEachDeliveredOnce() {
        for (result in listOf(bitmap, null)) {
            val seen = mutableListOf<Bitmap?>()
            val request = BitmapRequest { seen.add(it) }
            request.start {
                it(result)
                it(bitmap)
                SimpleDisposable(Job().apply { complete() })
            }
            request.cancel()
            assertEquals(listOf(result), seen)
        }
    }

    @Test fun noFetchBeforeAttachAndOnlyLatestBindingUsesCachedBitmap() {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        val key = bitmapCacheKey("test://a", false, 160)
        try {
            val cache = cache()
            cache.put(key, bitmap)
            val hits = cache.hitCount()
            avatar.setPendant("test://a")
            assertNull(field("pendantRequest"))
            Mockito.doReturn(true).`when`(avatar).isAttachedToWindow
            clazz.getDeclaredMethod("onAttachedToWindow").apply { isAccessible = true }.invoke(avatar)
            val first = field("pendantRequest")
            assertNotNull(first)
            avatar.setPendant("test://a")
            assertSame(first, field("pendantRequest"))
            avatar.setPendant("test://b")
            avatar.setPendant("test://a")
            assertNotSame(first, field("pendantRequest"))
            dispatcher.scheduler.runCurrent()
            assertNull(field("pendantRequest"))
            assertNotNull(field("pendantDrawable"))
            assertEquals(1, cache.hitCount() - hits)
            avatar.setPendant("test://b")
            assertNull(field("pendantDrawable"))
            clazz.getDeclaredMethod("onDetachedFromWindow").apply { isAccessible = true }.invoke(avatar)
            dispatcher.scheduler.runCurrent()
            assertNull(field("pendantRequest"))
            assertNull(field("pendantDrawable"))
            assertEquals(1, cache.hitCount() - hits)
        } finally {
            Dispatchers.resetMain()
            cache().remove(key)
        }
    }

    @Test fun cacheSeparatesSizesAndFormatsAndCompletesSynchronously() {
        val url = "test://cached"
        val key = bitmapCacheKey(url, false, 160)
        assertNotEquals(key, bitmapCacheKey(url, false, 320))
        assertNotEquals(key, bitmapCacheKey(url, true, 160))
        assertNotEquals(key, url)
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            cache().put(key, bitmap)
            Mockito.doReturn(true).`when`(avatar).isAttachedToWindow
            avatar.setPendant(url)
            assertNull(field("pendantRequest"))
            assertNotNull(field("pendantDrawable"))
            avatar.setPendant(null)
            assertNull(field("pendantDrawable"))
        } finally {
            Dispatchers.resetMain()
            cache().remove(key)
        }
    }
}
