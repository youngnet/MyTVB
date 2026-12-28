package com.mytvb.core.navigation

import android.content.Context
import android.content.Intent
import com.mytvb.core.common.settings.AppSettingsDataStore
import com.mytvb.feature.home.HomeSpotlight
import com.mytvb.feature.player.progress.PlaybackProgressStore
import com.mytvb.model.video.HistoryModel
import com.mytvb.model.video.HistoryVideoModel
import com.mytvb.network.security.MemoryPrefs
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.mockito.Mockito

class HistoryPlaybackIntentTest {
    @get:Rule val directory = TemporaryFolder()

    @Test fun homeAndHistoryLaunchPlayerWithTheClickedPageAndSecondsConvertedExactlyOnce() {
        val settings = Mockito.mock(AppSettingsDataStore::class.java)
        Mockito.`when`(settings.getCachedString("video_codec")).thenReturn("AVC")
        Mockito.`when`(settings.getCachedString("resume_playback")).thenReturn("开启")
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.noBackupFilesDir).thenReturn(directory.root)
        Mockito.`when`(context.applicationContext).thenReturn(context)
        val record = HistoryVideoModel(
            title = "P2", cover = "cover", progress = 90, duration = 300,
            history = HistoryModel(oid = 1, bvid = "BVmulti", cid = 222, business = "archive", page = 2)
        )
        PlaybackProgressStore.attach(MemoryPrefs())
        PlaybackProgressStore.savePosition("BVmulti", 111L, 11_000L, 300_000L)
        startKoin { modules(module { single { settings }; single { context } }) }
        try {
            Mockito.mockConstruction(Intent::class.java).use { intents ->
                val card = HomeSpotlight.unfinished(listOf(record)).single()
                VideoRouteNavigator.openVideo(context, card, forcePlayer = true)
                VideoRouteNavigator.openHistory(context, record, forcePlayer = true)
                assertEquals(2, intents.constructed().size)
                for (intent in intents.constructed()) {
                    val extras = Mockito.mockingDetails(intent).invocations
                        .filter { it.method.name == "putExtra" }
                        .associate { it.arguments[0] to it.arguments[1] }
                    assertEquals(222L, extras["player_cid"])
                    assertEquals(90_000L, extras["player_seek_ms"])
                    Mockito.verify(context).startActivity(intent)
                }
            }
        } finally {
            stopKoin()
            PlaybackProgressStore.attach(MemoryPrefs())
        }
    }
}
