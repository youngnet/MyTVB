package com.mytvb.feature.kids

import com.mytvb.feature.kids.KidTimePhase.BACKGROUND
import com.mytvb.feature.kids.KidTimePhase.CLOSED
import com.mytvb.feature.kids.KidTimePhase.IDLE
import com.mytvb.feature.kids.KidTimePhase.PLAYING
import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidDailyCounterTest {
    private val zone = TimeZone.getTimeZone("GMT+08:00")
    private val today = LocalDate.of(2026, 12, 31)
    private val noon = today.atTime(12, 0).atZone(zone.toZoneId()).toInstant().toEpochMilli()
    private val midnight = today.plusDays(1).atStartOfDay(zone.toZoneId()).toInstant().toEpochMilli()
    private val oneMinute = KidDailyPolicy(limitMinutes = 1)

    private fun KidDailyCounter.at(ms: Long, phase: KidTimePhase) =
        sample(noon + ms, ms, phase, zone)

    @Test fun blocksAtTheExactLimitEvenWhenTheLastSamplePausesPlayback() {
        val counter = KidDailyCounter(oneMinute)
        assertEquals(0L, counter.at(10_000, PLAYING).usedMs)
        assertEquals(59_999L, counter.at(69_999, PLAYING).usedMs)
        assertFalse(counter.blocked)
        assertEquals(60_000L, counter.at(70_000, IDLE).usedMs)
        assertTrue(counter.blocked)
    }

    @Test fun playbackOnlyAddsSeparatePlayingSegmentsAndIgnoresIdleBackgroundAndClosed() {
        val counter = KidDailyCounter(oneMinute)
        counter.at(0, IDLE)
        counter.at(40_000, PLAYING)
        assertEquals(13_000L, counter.at(53_000, IDLE).usedMs)
        counter.at(90_000, BACKGROUND)
        counter.at(130_000, CLOSED)
        assertEquals(13_000L, counter.at(180_000, PLAYING).usedMs)
        assertEquals(30_000L, counter.at(197_000, IDLE).usedMs)
        assertFalse(counter.blocked)
    }

    @Test fun allTimeCountsIdlePlaybackAndBackgroundButExcludesClosedTime() {
        val counter = KidDailyCounter(KidDailyPolicy(limitMinutes = 1, countAll = true))
        counter.at(0, IDLE)
        assertEquals(10_000L, counter.at(10_000, PLAYING).usedMs)
        assertEquals(25_000L, counter.at(25_000, BACKGROUND).usedMs)
        assertEquals(45_000L, counter.at(45_000, CLOSED).usedMs)
        assertEquals(45_000L, counter.at(105_000, BACKGROUND).usedMs)
        assertFalse(counter.blocked)
        counter.at(120_000, BACKGROUND)
        assertTrue(counter.blocked)
    }

    @Test fun unlimitedDoesNotAccumulateOrBlockInEitherMode() {
        for (countAll in listOf(false, true)) {
            val counter = KidDailyCounter(KidDailyPolicy(limitMinutes = 0, countAll = countAll))
            counter.at(0, IDLE)
            counter.at(60_000, PLAYING)
            counter.at(120_000, BACKGROUND)
            assertEquals(0L, counter.at(180_000, CLOSED).usedMs)
            assertFalse(counter.blocked)
        }
    }

    @Test fun sameDayClockCorrectionsDoNotChangeElapsedPlaybackTime() {
        val counter = KidDailyCounter(oneMinute)
        counter.sample(noon, 500, PLAYING, zone)
        assertEquals(1_000L, counter.sample(noon + 3_600_000, 1_500, PLAYING, zone).usedMs)
        assertEquals(2_000L, counter.sample(noon - 3_600_000, 2_500, IDLE, zone).usedMs)
        assertFalse(counter.blocked)
    }

    @Test fun continuousPlaybackAcrossLocalMidnightOnlyChargesTheNewDayItsShare() {
        val counter = KidDailyCounter(oneMinute)
        val first = counter.sample(midnight - 10_000, 0, PLAYING, zone)
        assertEquals(today.toEpochDay(), first.day)
        val next = counter.sample(midnight + 8_000, 18_000, PLAYING, zone)
        assertEquals(today.plusDays(1).toEpochDay(), next.day)
        assertEquals(8_000L, next.usedMs)
        assertFalse(counter.blocked)
    }

    @Test fun changingTimeZoneToYesterdayAndBackDoesNotGrantMoreTime() {
        val counter = KidDailyCounter(oneMinute)
        val west = TimeZone.getTimeZone("UTC")
        counter.sample(midnight, 0, PLAYING, zone)
        val back = counter.sample(midnight + 20_000, 20_000, PLAYING, west)
        assertEquals(today.toEpochDay(), back.day)
        assertEquals(20_000L, back.usedMs)
        val restored = counter.sample(midnight + 60_000, 60_000, IDLE, zone)
        assertEquals(today.plusDays(1).toEpochDay(), restored.day)
        assertEquals(60_000L, restored.usedMs)
        assertTrue(counter.blocked)
    }

    @Test fun playbackUnlockedYesterdayChargesOnlyTimeAfterMidnight() {
        val counter = KidDailyCounter(oneMinute)
        counter.sample(midnight - 120_000, 0, PLAYING, zone)
        counter.sample(midnight - 60_000, 60_000, IDLE, zone)
        assertTrue(counter.unlockToday().unlocked)
        counter.sample(midnight - 45_000, 75_000, PLAYING, zone)
        val next = counter.sample(midnight + 15_000, 135_000, PLAYING, zone)
        assertFalse(next.unlocked)
        assertEquals(15_000L, next.usedMs)
        counter.sample(midnight + 60_000, 180_000, IDLE, zone)
        assertTrue(counter.blocked)
    }

    @Test fun restartKeepsUsageAndBlockButDoesNotChargeTimeSinceShutdown() {
        val policy = KidDailyPolicy(limitMinutes = 1, countAll = true)
        val original = KidDailyCounter(policy)
        original.at(0, IDLE)
        val saved = original.at(50_000, CLOSED)
        val restarted = KidDailyCounter(policy, saved)
        assertEquals(50_000L, restarted.sample(noon + 600_000, 200, IDLE, zone).usedMs)
        assertFalse(restarted.blocked)
        val reached = restarted.sample(noon + 610_000, 10_200, CLOSED, zone)
        assertTrue(restarted.blocked)

        val blocked = KidDailyCounter(policy, reached)
        blocked.sample(midnight - 1, 0, IDLE, zone)
        assertTrue(blocked.blocked)
        assertEquals(0L, blocked.sample(midnight, 1, IDLE, zone).usedMs)
        assertFalse(blocked.blocked)
    }

    @Test fun parentUnlockSurvivesRestartAndExpiresAtLocalMidnight() {
        val counter = KidDailyCounter(oneMinute)
        counter.at(0, PLAYING)
        counter.at(60_000, IDLE)
        assertTrue(counter.blocked)
        val unlocked = counter.unlockToday()
        assertTrue(unlocked.unlocked)
        assertFalse(counter.blocked)

        val restored = KidDailyCounter(oneMinute, unlocked)
        assertTrue(restored.sample(midnight - 120_000, 0, PLAYING, zone).unlocked)
        restored.sample(midnight - 1, 119_999, IDLE, zone)
        assertFalse(restored.blocked)
        val fresh = restored.sample(midnight, 120_000, PLAYING, zone)
        assertFalse(fresh.unlocked)
        assertEquals(0L, fresh.usedMs)
        restored.sample(midnight + 60_000, 180_000, IDLE, zone)
        assertTrue(restored.blocked)
    }

    @Test fun firstLaunchOnANewDayDiscardsYesterdaysUsageAndUnlock() {
        val previous = KidDailyCounter(oneMinute)
        previous.at(0, PLAYING)
        previous.at(60_000, IDLE)
        assertTrue(previous.blocked)

        previous.unlockToday()
        val restarted = KidDailyCounter(oneMinute, previous.at(61_000, CLOSED))
        val fresh = restarted.sample(midnight + 30_000, 900_000, PLAYING, zone)
        assertEquals(today.plusDays(1).toEpochDay(), fresh.day)
        assertEquals(0L, fresh.usedMs)
        assertFalse(fresh.unlocked)
        assertFalse(restarted.blocked)
    }

    @Test fun loweringThenRaisingTheDailyLimitRetainsAlreadyUsedTime() {
        val original = KidDailyCounter(KidDailyPolicy(limitMinutes = 2))
        original.at(0, PLAYING)
        val saved = original.at(90_000, IDLE)
        val lowered = KidDailyCounter(oneMinute, saved)
        val retained = lowered.at(90_000, IDLE)
        assertEquals(90_000L, retained.usedMs)
        assertTrue(lowered.blocked)

        val raised = KidDailyCounter(KidDailyPolicy(limitMinutes = 2), retained)
        assertEquals(90_000L, raised.at(90_000, PLAYING).usedMs)
        assertFalse(raised.blocked)
        raised.at(120_000, IDLE)
        assertTrue(raised.blocked)
    }
}
