package com.mytvb.feature.player.view

import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class FrameWaitTest {
    // 普通 JVM 的 Build.DEVICE 是 null。只在加载 ExoPlayer 接口时替代平台能力查询。
    private val player = Mockito.mockStatic(Util::class.java).use { Mockito.mock(ExoPlayer::class.java) }
    private val view = Mockito.mock(MyPlayerView::class.java, Mockito.CALLS_REAL_METHODS)

    private fun set(field: String, value: Any) {
        MyPlayerView::class.java.getDeclaredField(field).apply { isAccessible = true }.set(view, value)
    }

    private fun timeouts() = Mockito.mockingDetails(view).invocations
        .filter { it.method.name == "postDelayed" && it.arguments[1] == 3_000L }
        .map { it.arguments[0] as Runnable }

    @Test fun aHundredCancelledTransitionsAddNoPlayerListeners() {
        set("player", player)
        repeat(100) {
            assertTrue(view.startDouyinPageTransition(1) {})
            view.awaitDouyinPageTransitionFirstFrame()
            view.cancelDouyinPageTransition()
        }
        Mockito.verifyNoInteractions(player)
        val tasks = timeouts()
        assertEquals(100, tasks.size)
        val removed = Mockito.mockingDetails(view).invocations
            .filter { it.method.name == "removeCallbacks" }.map { it.arguments[0] }
        assertEquals(tasks, removed)
        assertTrue(view.startDouyinPageTransition(1) {})
        tasks.forEach { it.run() }
        view.finishFirstFrameEffects()
        assertFalse(view.startDouyinPageTransition(1) {})
    }

    @Test fun onlyTheCurrentFrameOrTimeoutMayCompleteTheTransition() {
        set("player", player)
        assertTrue(view.startDouyinPageTransition(-1) {})
        view.awaitDouyinPageTransitionFirstFrame()
        view.awaitDouyinPageTransitionFirstFrame()
        val first = timeouts().single()
        assertFalse(view.startDouyinPageTransition(1) {})
        view.finishFirstFrameEffects()
        Mockito.verify(view).removeCallbacks(first)
        assertTrue(view.startDouyinPageTransition(1) {})
        first.run()
        view.finishFirstFrameEffects()
        assertFalse(view.startDouyinPageTransition(1) {})
        timeouts().last().run()
        assertTrue(view.startDouyinPageTransition(1) {})
    }

    @Test fun noPlayerFinishesImmediatelyWithoutQueuingASecondTimeout() {
        assertTrue(view.startDouyinPageTransition(1) { view.awaitDouyinPageTransitionFirstFrame() })
        assertTrue(timeouts().isEmpty())
        assertTrue(view.startDouyinPageTransition(1) {})
    }

    @Test fun destroyingFragmentDetachesControllerWithoutReleasingSharedPlayer() {
        val controller = Mockito.mock(MyPlayerControlView::class.java)
        val overlay = Mockito.mock(SeekOverlayView::class.java)
        set("controller", controller)
        set("seekOverlayView", overlay)
        set("player", player)
        set("handler", Mockito.mock(android.os.Handler::class.java))
        set("maskRetryScope", CoroutineScope(SupervisorJob()))
        for (name in listOf("dmMaskController", "controllerComponentListener", "componentListener")) {
            set(name, Mockito.mock(MyPlayerView::class.java.getDeclaredField(name).type))
        }
        view.startDouyinPageTransition(1) {}
        view.awaitDouyinPageTransitionFirstFrame()
        val pending = timeouts().single()
        view.destroy()
        Mockito.verify(view).removeCallbacks(pending)
        Mockito.verify(controller).setPlayer(null)
        Mockito.verify(overlay).setPlayer(null)
        Mockito.verify(overlay).setSeekPreviewSnapshot(null)
        Mockito.verify(player, Mockito.never()).release()
        assertEquals(listOf("removeListener"), Mockito.mockingDetails(player).invocations.map { it.method.name })
    }
}
