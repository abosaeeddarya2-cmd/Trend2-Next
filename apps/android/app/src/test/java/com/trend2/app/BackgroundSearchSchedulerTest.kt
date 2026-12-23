package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSearchSchedulerTest {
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
