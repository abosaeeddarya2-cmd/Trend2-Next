package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSearchStatusNotificationTest {
    @Test
    fun compactNotificationShowsAllFourCountersOnTwoReadableLines() {
        assertEquals(
            "مفحوصة 328 • مطابقة 314\nجديدة 9 • محفوظة 302",
            BackgroundSearchNotificationText.metrics(328, 314, 9, 302)
        )
    }

    @Test
    fun compactNotificationNeverShowsNegativeCounters() {
        assertEquals(
            "مفحوصة 0 • مطابقة 0\nجديدة 4 • محفوظة 0",
            BackgroundSearchNotificationText.metrics(-1, -9, 4, -2)
        )
    }

    @Test
    fun compactNotificationAlwaysShowsNextRunAndPendingAlertCount() {
        assertEquals(
            "البحث القادم 17:24 • تنبيهات 3",
            BackgroundSearchNotificationText.footer("17:24", 3)
        )
    }

    @Test
    fun repeatedStartButtonTapsAreDebouncedButLaterRetriesAreAllowed() {
        assertTrue(BackgroundSearchStartPolicy.isDuplicateTap(10_000L, 11_000L))
        assertFalse(BackgroundSearchStartPolicy.isDuplicateTap(10_000L, 11_900L))
        assertFalse(BackgroundSearchStartPolicy.isDuplicateTap(10_000L, 9_000L))
    }

    @Test
    fun notificationActionsUseShortLabelsThatFitTheButtons() {
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START_COMPACT)
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START_EXPANDED)
        assertEquals("إيقاف", BackgroundSearchNotificationText.STOP_COMPACT)
        assertEquals("إيقاف", BackgroundSearchNotificationText.STOP_EXPANDED)
    }

    @Test
    fun launcherIconOptionsHaveThreeDistinctChoicesAndBinocularsIsTheDefault() {
        assertEquals(
            listOf("classic", "binoculars", "safe"),
            Trend2LauncherIcons.options.map { it.id }
        )
        assertEquals(
            "binoculars",
            Trend2LauncherIcons.options.single { it.enabledByDefault }.id
        )
    }

    @Test
    fun challengeCooldownKeepsUsingInterruptedLiveCountersInsteadOfStaleLastResult() {
        assertTrue(BackgroundSearchNotificationProgressPolicy.useLiveProgress(false, false, true))
        assertTrue(BackgroundSearchNotificationProgressPolicy.useLiveProgress(true, false, false))
        assertTrue(BackgroundSearchNotificationProgressPolicy.useLiveProgress(false, true, false))
        assertFalse(BackgroundSearchNotificationProgressPolicy.useLiveProgress(false, false, false))
    }

    @Test
    fun statusNotificationUsesOneStableIdAcrossAllSearchStates() {
        assertEquals(23_020, BackgroundSearchStatusNotification.STATUS_NOTIFICATION_ID)
    }

    @Test
    fun notificationHasSeparateStartAndStopActions() {
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START)
        assertEquals("إيقاف", BackgroundSearchNotificationText.STOP)
    }
}

class BackgroundSearchSessionPolicyTest {
    @Test
    fun timeAndScrollBudgetsArePartialNotCompletedLinks() {
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("TIME_BUDGET_REACHED"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("SCROLL_BUDGET_REACHED"))
        assertTrue(BackgroundScanSessionPolicy.needsContinuation("TIME_BUDGET_REACHED"))
        assertTrue(BackgroundScanSessionPolicy.needsContinuation("SCROLL_BUDGET_REACHED"))
    }

    @Test
    fun roundRobinChoosesNextUnfinishedSavedUrl() {
        assertEquals(1, BackgroundScanSessionPolicy.nextLinkIndex(listOf("a", "b", "c"), "a"))
        assertEquals(0, BackgroundScanSessionPolicy.nextLinkIndex(listOf("a", "b", "c"), "c"))
        assertEquals(2, BackgroundScanSessionPolicy.nextLinkIndex(listOf("a", "b", "c"), "a", setOf("b")))
        assertEquals(-1, BackgroundScanSessionPolicy.nextLinkIndex(listOf("a", "b"), "a", setOf("a", "b")))
    }

    @Test
    fun backgroundSlicesAreBoundedAndPacedByIntervalAndLinkCount() {
        assertEquals(180_000, BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_DURATION_MS)
        assertEquals(240, BackgroundScanSessionPolicy.MAX_BACKGROUND_SLICE_SCROLL_STEPS)
        assertEquals(3, BackgroundScanSessionPolicy.MAX_BACKGROUND_SPEED_LEVEL)
        assertEquals(150L, BackgroundScanSessionPolicy.continuationDelaySeconds(30, 3))
        assertEquals(300L, BackgroundScanSessionPolicy.continuationDelaySeconds(60, 1))
        assertEquals(60L, BackgroundScanSessionPolicy.continuationDelaySeconds(15, 10))
    }

    @Test
    fun onlyExplicitPageEndCompletesTheSavedLink() {
        assertTrue(BackgroundScanSessionPolicy.isPageComplete("PAGE_END_CONFIRMED"))
        assertTrue(BackgroundScanSessionPolicy.isPageComplete("PRODUCT_DETAIL_COMPLETED"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("COMPLETED"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("PRODUCT_LIST_NOT_READY"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("BATCH_UPLOAD_FAILED"))
    }
}
