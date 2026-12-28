package com.mytvb.feature.kids

import androidx.media3.common.util.UnstableApi
import com.mytvb.feature.player.PlayerInstancePool
import android.app.Activity
import android.content.Context
import android.content.Intent
import com.mytvb.R
import com.mytvb.core.ui.base.AppToast
import com.mytvb.feature.cast.NvaCastController
import com.mytvb.feature.home.RecommendFeedRepository
import com.mytvb.feature.player.session.CctvPlaybackService
import com.mytvb.feature.player.session.PlaybackService
import com.mytvb.feature.player.session.PlaybackSessionCoordinator
import com.mytvb.network.session.RequestSessionScope
import com.mytvb.ui.activity.MainActivity
import org.koin.mp.KoinPlatform
import java.io.File

internal object KidMode {
    // 设备级开关。:web 进程与主进程都要在恢复界面之前读到，不能依赖异步设置缓存。
    private fun marker(context: Context) = File(context.noBackupFilesDir, "kid_mode")

    fun active(context: Context): Boolean = marker(context).exists()

    fun launchIntent(context: Context) =
        Intent(context, if (active(context)) KidActivity::class.java else MainActivity::class.java)

    @androidx.annotation.OptIn(UnstableApi::class)
    fun switch(host: Activity, enabled: Boolean) {
        val saved = runCatching {
            if (enabled) marker(host).createNewFile() else marker(host).delete()
            active(host) == enabled
        }.getOrDefault(false)
        if (!saved) {
            AppToast.show(host, host.getString(R.string.kid_switch_failed))
            return
        }
        RequestSessionScope.invalidate()
        KoinPlatform.getKoin().get<RecommendFeedRepository>().clearForModeSwitch()
        if (enabled) {
            com.mytvb.feature.player.sleep.SleepTimer.cancelActive()
            NvaCastController.get()?.shutdown()
            PlaybackSessionCoordinator.currentPlayer()?.stop()
            PlaybackSessionCoordinator.detach()
            PlayerInstancePool.releaseNow("enter_kid_mode")
            PlaybackService.stop(host)
            host.stopService(Intent(host, CctvPlaybackService::class.java))
        }
        host.window.decorView.visibility = android.view.View.INVISIBLE
        host.startActivity(launchIntent(host).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
        ))
        host.finish()
    }
}
