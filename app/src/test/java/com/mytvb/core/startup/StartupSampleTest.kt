package com.mytvb.core.startup

import android.view.View
import android.view.ViewTreeObserver
import com.mytvb.BuildConfig
import com.mytvb.core.startup.StartupSample.Step
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class StartupSampleTest {
    private val lines = mutableListOf<String>()
    private var now = 1_000L
    private val sample = StartupSample(42, now, { now }, lines::add)

    @Test fun startupSamplingFollowsTheBuildFlag() {
        StartupSample.begin(now)
        assertEquals(BuildConfig.DEVICE_PROFILE, StartupSample.current != null)
    }

    @Test fun timingsDistinguishCumulativeTimeAndWaitAndRecordOnlyTheFirstOccurrence() {
        now += 30
        sample.mark(Step.APP)
        now += 20
        sample.mark(Step.MAIN)
        sample.mark(Step.SETTINGS_WAIT, 0)
        sample.mark(Step.SESSION_LOAD, 15)
        now += 80
        sample.mark(Step.SHELL)
        now += 35
        sample.mark(Step.SHELL)
        sample.mark(Step.FEED)
        now += 25
        sample.mark(Step.CARDS)
        sample.mark(Step.CANCELLED)
        assertEquals(listOf("APP ms=30", "MAIN ms=50", "SETTINGS_WAIT ms=0", "SESSION_LOAD ms=15",
            "SHELL ms=130", "FEED ms=165", "CARDS ms=190")
            .map { "STARTUP_TRACE run=42-1000 step=$it" }, lines)
    }

    @Test fun nonHomeStartsFailuresAndCancellationsNeverBecomeSuccessfulLater() {
        for (end in listOf(Step.OTHER, Step.FAILED, Step.CANCELLED)) {
            val result = mutableListOf<String>()
            val trace = StartupSample(1, 0L, { 100L }, result::add)
            trace.mark(end)
            trace.mark(Step.CARDS)
            trace.mark(Step.FEED)
            assertEquals(listOf("STARTUP_TRACE run=1-0 step=${end.name} ms=100"), result)
        }
    }

    @Test fun negativeDeltasAreIgnoredWithoutConsumingValidTimings() {
        sample.mark(Step.SESSION_LOAD, -1L)
        sample.mark(Step.SESSION_LOAD, 0L)
        assertEquals("STARTUP_TRACE run=42-1000 step=SESSION_LOAD ms=0", lines.single())
    }

    @Test fun focusAndBannerCanArriveOnEitherSideOfTheFirstDraw() {
        sample.mark(Step.FOCUS, 72)
        sample.mark(Step.CARDS, 80)
        sample.mark(Step.FOCUS, 91)
        sample.mark(Step.BANNER_FAILED, 100)
        sample.mark(Step.BANNER, 112)
        assertEquals(listOf("FOCUS ms=72", "CARDS ms=80", "BANNER_FAILED ms=100"),
            lines.map { it.substringAfter("step=") })
    }

    @Test fun leavingAfterCardsKeepsTheSuccessButStopsFurtherMeasurements() {
        sample.mark(Step.CARDS, 80)
        sample.mark(Step.CANCELLED, 95)
        sample.mark(Step.BANNER, 108)
        sample.mark(Step.FOCUS, 111)
        assertEquals("CARDS ms=80", lines.single().substringAfter("step="))
    }

    @Test fun onlyTheCurrentVisibleBannerIsCountedAtPreDraw() {
        val view = Mockito.mock(View::class.java)
        val observer = Mockito.mock(ViewTreeObserver::class.java)
        Mockito.`when`(view.viewTreeObserver).thenReturn(observer)
        Mockito.`when`(observer.isAlive).thenReturn(true)
        Mockito.`when`(view.width).thenReturn(1920)
        Mockito.`when`(view.height).thenReturn(1080)
        Mockito.`when`(view.isShown).thenReturn(true)
        fun draw() {
            val added = Mockito.mockingDetails(observer).invocations.last { it.method.name == "addOnPreDrawListener" }
            (added.arguments.first() as ViewTreeObserver.OnPreDrawListener).onPreDraw()
        }
        Mockito.`when`(view.tag).thenReturn("first")
        sample.bannerObserver(view, "first")(false)
        Mockito.`when`(view.tag).thenReturn("second")
        draw()
        assertTrue(lines.isEmpty())
        sample.bannerObserver(view, "second")(true)
        assertTrue(lines.isEmpty())
        now += 110
        draw()
        assertEquals("STARTUP_TRACE run=42-1000 step=BANNER ms=110", lines.single())
    }
}
