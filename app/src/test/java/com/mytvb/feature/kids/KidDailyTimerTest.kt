package com.mytvb.feature.kids

import com.mytvb.feature.kids.KidTimePhase.BACKGROUND
import com.mytvb.feature.kids.KidTimePhase.CLOSED
import com.mytvb.feature.kids.KidTimePhase.IDLE
import com.mytvb.network.security.MemoryPrefs
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidDailyTimerTest {
    private val prefs = MemoryPrefs()
    private val noon = LocalDate.of(2026, 12, 26).atTime(12, 0)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private var ms = 0L

    private fun timer(all: Boolean = false) =
        KidDailyTimer(prefs, KidDailyPolicy(1, countAll = all), { noon + ms }, { ms })

    @Test fun playbackOnlyPersistsShortSegmentsAndRejectsBackgroundPlayback() {
        val first = timer()
        assertFalse(first.allowsPlayback())
        first.update(IDLE)
        ms += 90_000
        first.playingChanged(true)
        ms += 3_500
        first.playingChanged(false)
        ms += 90_000
        first.update(BACKGROUND)
        first.playingChanged(true) // 已释放的播放器回调不能重新开始计时。
        ms += 90_000
        assertFalse(first.allowsPlayback())
        first.update(CLOSED)

        val second = timer()
        second.update(IDLE)
        second.playingChanged(true)
        ms += 56_499
        assertTrue(second.allowsPlayback())
        assertEquals(1L, second.nextCheckMs)
        ms++
        assertFalse(second.allowsPlayback())
        assertTrue(timer().update(IDLE))
    }

    @Test fun changingModeKeepsTimeAndAllTimeCanExpireWhileInBackground() {
        val first = timer()
        first.update(IDLE)
        first.playingChanged(true)
        ms += 20_000
        first.update(CLOSED)
        ms += 90_000

        val all = timer(all = true)
        assertFalse(all.update(IDLE))
        ms += 15_000
        all.update(BACKGROUND)
        ms += 24_999
        assertFalse(all.update())
        ms++
        assertTrue(all.update(IDLE))
        assertFalse(all.allowsPlayback())
        assertTrue(timer().update(IDLE))
    }

    @Test fun aCheckpointSurvivesProcessLossAndUnlockExpiresTheNextDay() {
        val first = timer(all = true)
        first.update(IDLE)
        ms += KidDailyTimer.CHECKPOINT_MS
        first.update()

        ms += 90_000
        val restarted = timer(all = true)
        assertFalse(restarted.update(IDLE))
        ms += 60_000 - KidDailyTimer.CHECKPOINT_MS
        assertTrue(restarted.update())
        val day = restarted.day
        restarted.unlockToday(day)
        assertTrue(restarted.allowsPlayback())
        assertFalse(timer().update(IDLE))

        ms += 86_400_000
        val tomorrow = timer()
        assertFalse(tomorrow.update(IDLE))
        tomorrow.playingChanged(true)
        ms += 60_000
        assertTrue(tomorrow.update())
        tomorrow.unlockToday(day)
        assertFalse(tomorrow.allowsPlayback())
    }
}
