package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSearchStatusNotificationTest {
    @Test
    fun compactNotificationShowsCountersAndNextRunOnReadableLines() {
        assertEquals(
            "فحص 328 • مطابقة 314 • جديد 9\nالتالي 17:24",
            BackgroundSearchNotificationText.compact(328, 314, 9, "17:24")
        )
    }

    @Test
    fun compactNotificationNeverShowsNegativeCounters() {
        assertEquals(
            "فحص 0 • مطابقة 0 • جديد 4\nالتالي غير مجدول",
            BackgroundSearchNotificationText.compact(-1, -9, 4, "غير مجدول")
        )
    }

    @Test
    fun notificationActionsUseShortLabelsThatFitTheButtons() {
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START_COMPACT)
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START_EXPANDED)
        assertEquals("إيقاف", BackgroundSearchNotificationText.STOP_COMPACT)
        assertEquals("إيقاف", BackgroundSearchNotificationText.STOP_EXPANDED)
    }

    @Test
    fun backgroundWorkerUsesTemporaryForegroundNotificationButManualScanKeepsStatusNotification() {
        assertTrue(
            BackgroundSearchNotificationPolicy.useForegroundNotification(
                BackgroundSearchScheduler.STATE_RUNNING, 5_000L, 1_000L
            )
        )
        assertFalse(
            BackgroundSearchNotificationPolicy.useForegroundNotification(
                BackgroundSearchScheduler.STATE_RUNNING, 999L, 1_000L
            )
        )
        assertFalse(
            BackgroundSearchNotificationPolicy.useForegroundNotification(
                BackgroundSearchScheduler.STATE_MANUAL_RUNNING, 5_000L, 1_000L
            )
        )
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
    fun onlyExplicitPageEndCompletesTheSavedLink() {
        assertTrue(BackgroundScanSessionPolicy.isPageComplete("PAGE_END_CONFIRMED"))
        assertTrue(BackgroundScanSessionPolicy.isPageComplete("PRODUCT_DETAIL_COMPLETED"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("COMPLETED"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("PRODUCT_LIST_NOT_READY"))
        assertFalse(BackgroundScanSessionPolicy.isPageComplete("BATCH_UPLOAD_FAILED"))
    }
}
