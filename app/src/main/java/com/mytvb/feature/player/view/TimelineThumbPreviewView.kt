package com.mytvb.feature.player.view

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import com.mytvb.R
import com.mytvb.core.common.format.NumberUtils
import com.mytvb.model.player.VideoSnapshotData

/**
 * 跟随进度条滑块移动的缩略图预览浮窗（对齐 blbl videoShotPreview 形态）：
 * 水平方向贴着进度条预览位置、垂直方向悬在进度条上方，tick/点按推进时跟随滑块移动。
 * 横屏点播增加白色描边及时间标签，缩略图未到达时也能确认目标时间。
 *
 * 帧管线以「雪碧图」为缓存单位（blbl videoShotImageCache 同策略）：命中后主线程
 * 裁剪当前帧（~1ms）即可出图；未命中才发网络请求，且完成回调按"最新预览位置"
 * 裁剪——滑动中跨帧不再取消重发（取消风暴会让图永远停在同一帧），并顺手预取
 * 下一张雪碧图。帧级缓存不保留：裁剪太便宜，不值得多占一份内存。
 */
class TimelineThumbPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val tvPreview: Boolean = false,
) : FrameLayout(context, attrs) {

    private val previewImage: AppCompatImageView
    private val previewTime: TextView?
    private val lastTrack = Rect()
    private var lastDurationMs = 0L
    private var lastLabelSecond = -1L
    private var lastDeltaMs = 0L
    private var snapshot: VideoSnapshotData? = null
    private val loader: SeekPreviewLoader
    private var latestPositionMs = -1L

    init {
        View.inflate(context, if (tvPreview) R.layout.player_seek_preview else R.layout.timeline_thumb_preview, this)
        previewImage = findViewById(R.id.image_timeline_thumb)
        if (tvPreview) previewImage.clipToOutline = true
        previewTime = findViewById(R.id.player_seek_time)
        loader = SeekPreviewLoader(context, prefetch = true) { bitmap ->
            previewImage.setImageBitmap(bitmap)
            previewImage.visibility = View.VISIBLE
            visibility = View.VISIBLE
        }
        visibility = View.GONE
    }

    fun setSnapshot(newSnapshot: VideoSnapshotData?) {
        if (snapshot === newSnapshot) return
        snapshot = newSnapshot
        loader.clear()
        if (newSnapshot == null) {
            hideNow()
            return
        }
        previewImage.setImageDrawable(null)
        if (lastDurationMs > 0) {
            // 元数据可能晚于第一次快进。只更新当前预览，不延长收起倒计时。
            requestFrame(newSnapshot, latestPositionMs)
        }
    }

    /**
     * 显示 [positionMs] 对应帧并定位到进度条上方。
     * [trackBounds] 是进度条 track 在宿主 MyPlayerView 坐标系下的矩形。
     */
    fun show(positionMs: Long, durationMs: Long, trackBounds: Rect, deltaMs: Long = 0L) {
        val data = snapshot
        if ((!tvPreview && data == null) || durationMs <= 0L || trackBounds.width() <= 0) {
            hideNow()
            return
        }
        removeHideCallback()
        latestPositionMs = positionMs.coerceIn(0L, durationMs)
        lastDurationMs = durationMs
        lastTrack.set(trackBounds)
        if (previewTime != null && (lastLabelSecond != latestPositionMs / 1000L || lastDeltaMs != deltaMs)) {
            lastLabelSecond = latestPositionMs / 1000L
            lastDeltaMs = deltaMs
            val time = NumberUtils.formatTimeMs(latestPositionMs)
            val seconds = kotlin.math.abs(deltaMs / 1000L).toInt()
            previewTime.text = if (seconds == 0) {
                time
            } else {
                val sign = if (deltaMs > 0) "+" else "−"
                val amount = resources.getQuantityString(R.plurals.quick_seek_x_second, seconds, seconds)
                "$time $sign$amount"
            }
        }
        if (tvPreview) visibility = View.VISIBLE
        positionToTrack()
        if (data != null) requestFrame(data, latestPositionMs)
    }

    fun hideNow() {
        removeHideCallback()
        loader.cancel()
        visibility = View.GONE
        previewImage.setImageDrawable(null)
        if (tvPreview) previewImage.visibility = View.INVISIBLE
        lastDurationMs = 0L
    }

    /** 提交 seek 后延迟收起（等渲染稳定，对齐 controller endSeekPreview 的淡出节奏）。 */
    fun hideAfter(delayMs: Long) {
        removeHideCallback()
        postDelayed(hideRunnable, delayMs)
    }

    private val hideRunnable = Runnable { hideNow() }

    private fun removeHideCallback() {
        removeCallbacks(hideRunnable)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // 首次显示时整个浮窗才刚从 GONE 恢复，show() 内还拿不到尺寸。
        positionToTrack()
    }

    private fun positionToTrack() {
        if (width <= 0 || height <= 0 || lastDurationMs <= 0L) return
        val host = parent as? View ?: return
        val progress = latestPositionMs.toDouble() / lastDurationMs
        val midpoint = lastTrack.left + lastTrack.width() * progress
        val gap = resources.getDimension(if (tvPreview) R.dimen.px36 else R.dimen.px20)
        val safeEdge = if (tvPreview) minOf(lastTrack.left, host.width - lastTrack.right) else 0
        x = seekPreviewLeft(midpoint, width, host.width, safeEdge)
        y = (lastTrack.top - height - gap).coerceIn(0f, (host.height - height).coerceAtLeast(0).toFloat())
    }

    private fun requestFrame(data: VideoSnapshotData, positionMs: Long) {
        if (loader.show(data, positionMs)) return
        // 等待新图片时旧帧不能和新时间同时露出，横屏保留时间提示。
        if (tvPreview) previewImage.visibility = View.INVISIBLE else visibility = View.INVISIBLE
    }

    override fun onDetachedFromWindow() {
        hideNow()
        loader.clear()
        super.onDetachedFromWindow()
    }
}

/** 预览优先保持与轨道两端对齐，窗口过窄时先减小安全边距。 */
internal fun seekPreviewLeft(midpoint: Double, width: Int, hostWidth: Int, safeEdge: Int): Float {
    val available = (hostWidth - width).coerceAtLeast(0)
    val inset = safeEdge.coerceIn(0, available / 2)
    return (midpoint - width / 2.0).coerceIn(inset.toDouble(), (available - inset).toDouble()).toFloat()
}
