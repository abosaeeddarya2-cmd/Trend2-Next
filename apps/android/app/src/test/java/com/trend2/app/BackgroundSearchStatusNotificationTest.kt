package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundSearchStatusNotificationTest {
    @Test
    fun compactNotificationShowsScannedMatchedNewAndClockOnlyNextRun() {
        assertEquals(
            "فحص 328 • مطابقة 314 • جديدة 9 • التالي 17:24",
            BackgroundSearchNotificationText.compact(328, 314, 9, "17:24")
        )
    }

    @Test
    fun compactNotificationNeverShowsNegativeCounters() {
        assertEquals(
            "فحص 0 • مطابقة 0 • جديدة 4 • التالي غير مجدول",
            BackgroundSearchNotificationText.compact(-1, -9, 4, "غير مجدول")
        )
    }

    @Test
    fun notificationActionsIncludeManualStartAndExplicitStop() {
        assertEquals("ابدأ الآن", BackgroundSearchNotificationText.START_COMPACT)
        assertEquals("بدء فحص كامل الآن", BackgroundSearchNotificationText.START_EXPANDED)
        assertEquals("إيقاف البحث", BackgroundSearchNotificationText.STOP)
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
