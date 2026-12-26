package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewCacheMaintenanceTest {
    @Test
    fun cacheCleanupRequiresTheConfiguredSizeThreshold() {
        val now = 1_000_000L
        assertFalse(WebViewCacheMaintenancePolicy.shouldClear(
            WebViewCacheMaintenancePolicy.CLEANUP_THRESHOLD_BYTES - 1L, 0L, now
        ))
        assertTrue(WebViewCacheMaintenancePolicy.shouldClear(
            WebViewCacheMaintenancePolicy.CLEANUP_THRESHOLD_BYTES, 0L, now
        ))
    }

    @Test
    fun cacheCleanupRespectsTheTwelveHourCooldown() {
        val now = 50_000_000L
        val last = now - WebViewCacheMaintenancePolicy.CLEANUP_COOLDOWN_MS + 1L
        assertFalse(WebViewCacheMaintenancePolicy.shouldClear(
            WebViewCacheMaintenancePolicy.CLEANUP_THRESHOLD_BYTES * 2L, last, now
        ))
        assertTrue(WebViewCacheMaintenancePolicy.shouldClear(
            WebViewCacheMaintenancePolicy.CLEANUP_THRESHOLD_BYTES * 2L,
            now - WebViewCacheMaintenancePolicy.CLEANUP_COOLDOWN_MS,
            now
        ))
    }

    @Test
    fun clockRollbackNeverTriggersCacheCleanup() {
        val now = 10_000L
        assertFalse(WebViewCacheMaintenancePolicy.shouldClear(
            WebViewCacheMaintenancePolicy.CLEANUP_THRESHOLD_BYTES * 2L,
            now + 1L,
            now
        ))
    }
}
