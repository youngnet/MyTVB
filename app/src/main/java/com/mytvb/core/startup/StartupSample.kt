package com.mytvb.core.startup

import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.core.view.doOnPreDraw
import com.mytvb.BuildConfig
import com.mytvb.core.common.log.DeviceProfile
import java.util.EnumSet

/** 只采集一个主进程的首次启动。事件只含固定阶段、进程内编号和毫秒数。 */
internal class StartupSample(
    private val pid: Int,
    private val originMs: Long,
    private val clockMs: () -> Long,
    private val emit: (String) -> Unit
) {
    // core.common 整包保留。将入口放在启动模块，普通 Release 可裁掉采样和所有调用点。
    companion object {
        @Volatile private var sample: StartupSample? = null
        val current: StartupSample? get() = if (BuildConfig.DEVICE_PROFILE) sample?.takeUnless { it.finished } else null

        fun begin(originMs: Long) {
            if (!BuildConfig.DEVICE_PROFILE) return
            sample = StartupSample(Process.myPid(), originMs, SystemClock::elapsedRealtime) { line ->
                Log.println(Log.INFO, DeviceProfile.TAG, line)
            }
        }
    }

    enum class Step {
        APP, MAIN, SETTINGS_WAIT, SESSION_LOAD, SHELL, FEED, CARDS, OTHER, FAILED, CANCELLED,
        FOCUS, BANNER, BANNER_FAILED
    }

    private val seen = EnumSet.noneOf(Step::class.java)
    @Volatile private var finished = false

    /** 等设置、恢复会话两项为独立耗时，其余为相对 Application.onCreate 的累计时间。 */
    @Synchronized
    fun mark(step: Step, ms: Long = clockMs() - originMs) {
        if (finished || ms < 0L || step in seen) return
        // CARDS 仍是首屏成功的判据。横屏可额外记录焦点和大图，缓存命中时它们也可能先到。
        when (step) {
            Step.FOCUS -> Unit
            Step.BANNER, Step.BANNER_FAILED -> if (bannerReported) return
            Step.OTHER, Step.FAILED, Step.CANCELLED -> {
                finished = true
                if (Step.CARDS in seen) return
            }
            else -> if (Step.CARDS in seen) return
        }
        seen.add(step)
        if (Step.CARDS in seen && Step.FOCUS in seen && bannerReported) finished = true
        emit("STARTUP_TRACE run=$pid-$originMs step=${step.name} ms=$ms")
    }

    private val bannerReported get() = Step.BANNER in seen || Step.BANNER_FAILED in seen

    fun bannerObserver(view: View, key: String): (Boolean) -> Unit = { success ->
        if (!finished && view.tag == key) {
            view.doOnPreDraw {
                if (it.tag == key && it.isShown && it.width > 0 && it.height > 0) {
                    mark(if (success) Step.BANNER else Step.BANNER_FAILED)
                }
            }
        }
    }

    fun cardsOnPreDraw(view: View) {
        if (finished) return
        view.doOnPreDraw {
            if (it.isShown && it.width > 0 && it.height > 0) mark(Step.CARDS)
        }
    }
}
