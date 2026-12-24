package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSearchSchedulerTest {
    @Test
    fun backgroundSlicesUseAUsefulRuntimeAndResponsiveContinuationCadence() {
        assertTrue(BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_DURATION_MS == 360_000)
        assertTrue(BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_SCROLL_STEPS == 900)
        assertTrue(BackgroundScanSessionPolicy.MAX_BACKGROUND_SPEED_LEVEL == 5)

        assertTrue(BackgroundScanSessionPolicy.continuationDelaySeconds(30, 1) == 60L)
        assertTrue(BackgroundScanSessionPolicy.continuationDelaySeconds(15, 4) == 30L)
        assertTrue(BackgroundScanSessionPolicy.continuationDelaySeconds(60, 8) in 30L..60L)
    }

    @Test
    fun acceptsOnlyTheSupportedBackgroundSearchIntervals() {
        assertTrue(BackgroundSearchScheduler.isSupportedInterval(15))
        assertTrue(BackgroundSearchScheduler.isSupportedInterval(30))
        assertTrue(BackgroundSearchScheduler.isSupportedInterval(60))

        assertFalse(BackgroundSearchScheduler.isSupportedInterval(1))
        assertFalse(BackgroundSearchScheduler.isSupportedInterval(10))
        assertFalse(BackgroundSearchScheduler.isSupportedInterval(20))
        assertFalse(BackgroundSearchScheduler.isSupportedInterval(45))
        assertFalse(BackgroundSearchScheduler.isSupportedInterval(120))
    }
}
