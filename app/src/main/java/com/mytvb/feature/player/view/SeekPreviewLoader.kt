package com.mytvb.feature.player.view

import android.content.Context
import android.graphics.Bitmap
import androidx.collection.LruCache
import com.mytvb.core.ui.image.BitmapRequest
import com.mytvb.core.ui.image.ImageLoader
import com.mytvb.core.ui.image.SimpleDisposable
import com.mytvb.model.player.VideoSnapshotData
import com.mytvb.model.player.VideoSnapshotData.Frame

/**
 * 单个快进浮层拥有的雪碧图和请求，所有操作在主线程执行。
 * 当前帧和预取共用同一个 URL 表。用户追上预取时直接等它，完成时只裁最新目标。
 */
internal class SeekPreviewLoader(
    private val prefetch: Boolean,
    private val fetch: (String, (Bitmap?) -> Unit) -> SimpleDisposable,
    private val display: (Bitmap, Frame) -> Unit
) {
    constructor(context: Context, prefetch: Boolean, display: (Bitmap) -> Unit) : this(
        prefetch,
        { url, complete ->
            // 预览按原始坐标裁帧，不能缩小整图。大图只由本浮层持有，不挤占全局封面缓存。
            ImageLoader.loadBitmap(
                context = context.applicationContext, url = url, rgb565 = true, cacheResult = false,
                onSuccess = complete, onFailed = { complete(null) }
            )
        },
        { sheet, frame -> display(crop(sheet, frame)) }
    )

    private val sheets = LruCache<String, Bitmap>(if (prefetch) 4 else 1)
    private val pending = mutableMapOf<String, BitmapRequest>()
    private var snapshot: VideoSnapshotData? = null
    private var target: Frame? = null
    private var visible = false

    /** 返回当前目标是否已有图片。相同帧免重复裁剪，方向提示重置后可以强制重绘。 */
    fun show(data: VideoSnapshotData, positionMs: Long, redraw: Boolean = false): Boolean {
        if (snapshot !== data) {
            clear()
            snapshot = data
        }
        val frame = data.resolveFrame(positionMs) ?: run {
            cancel()
            return false
        }
        val previous = target
        if (!redraw && previous?.cacheKey == frame.cacheKey) return visible
        target = frame
        visible = false
        val changed = previous?.imageIndex != frame.imageIndex
        if (changed && pending.isNotEmpty()) {
            val left = if (prefetch) data.imageUrlAt(frame.imageIndex - 1) else null
            val right = if (prefetch) data.imageUrlAt(frame.imageIndex + 1) else null
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val (key, request) = iterator.next()
                if (key != frame.imageUrl && key != left && key != right) {
                    iterator.remove()
                    request.cancel()
                }
            }
        }
        val sheet = sheets[frame.imageUrl]
        if (sheet != null) render(sheet, frame, changed)
        else load(frame.imageUrl)
        return visible
    }

    private fun load(url: String) {
        if (url in pending) return
        val request = BitmapRequest { sheet ->
            pending.remove(url)
            if (sheet != null) sheets.put(url, sheet)
            val frame = target
            if (frame?.imageUrl == url) {
                if (sheet == null) target = null // 允许同一位置重试
                else render(sheet, frame, true)
            }
        }
        pending[url] = request
        request.start { fetch(url, it) }
    }

    private fun render(sheet: Bitmap, frame: Frame, changed: Boolean) {
        visible = true
        display(sheet, frame)
        if (!prefetch || !changed || target !== frame) return
        val data = snapshot ?: return
        fun adjacent(index: Int) {
            val url = data.imageUrlAt(index) ?: return
            if (sheets[url] == null) load(url)
        }
        adjacent(frame.imageIndex + 1)
        adjacent(frame.imageIndex - 1)
    }

    fun cancel() {
        target = null
        visible = false
        pending.values.forEach { it.cancel() }
        pending.clear()
    }

    fun clear() {
        cancel()
        sheets.evictAll()
        snapshot = null
    }

    private companion object {
        fun crop(sheet: Bitmap, frame: Frame): Bitmap {
            val x = frame.offsetX.coerceIn(0, sheet.width - 1)
            val y = frame.offsetY.coerceIn(0, sheet.height - 1)
            return Bitmap.createBitmap(sheet, x, y,
                minOf(frame.width, sheet.width - x), minOf(frame.height, sheet.height - y))
        }
    }
}
