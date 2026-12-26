package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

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
    fun sparseScannerEventsDoNotResetPreviouslyReportedCounters() {
        val previous = JSONObject()
            .put("type", "progress")
            .put("scanned", 225)
            .put("thresholdMatched", 218)
            .put("stored", 210)
            .put("newlyDiscovered", 205)
        val sparse = JSONObject()
            .put("type", "waiting-for-products")
            .put("waitedMs", 3_500)

        val merged = BackgroundSearchProgressPolicy.merge(previous, sparse)
        assertEquals(225, merged.optInt("scanned"))
        assertEquals(218, merged.optInt("thresholdMatched"))
        assertEquals(210, merged.optInt("stored"))
        assertEquals(205, merged.optInt("newlyDiscovered"))
        assertEquals("waiting-for-products", merged.optString("type"))
    }

    @Test
    fun newScannerRunResetsCountersThatAreNotPresentInItsStartSnapshot() {
        val previous = JSONObject().put("scanned", 999).put("stored", 900)
        val started = JSONObject().put("type", "started").put("scanned", 0)
        val merged = BackgroundSearchProgressPolicy.merge(previous, started)
        assertEquals(0, merged.optInt("scanned"))
        assertEquals(0, merged.optInt("stored"))
        assertEquals(0, merged.optInt("newlyDiscovered"))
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
