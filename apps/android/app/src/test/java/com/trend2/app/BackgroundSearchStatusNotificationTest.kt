package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundSearchStatusNotificationTest {
    @Test
    fun compactNotificationShowsScannedMatchedStoredAndNextRun() {
        assertEquals(
            "فحص: 123 • نتائج: 17 • حفظ: 12 • التالي: 14:45",
            BackgroundSearchNotificationText.compact(123, 17, 12, "14:45")
        )
    }

    @Test
    fun compactNotificationNeverShowsNegativeCounters() {
        assertEquals(
            "فحص: 0 • نتائج: 0 • حفظ: 4 • التالي: غير مجدول",
            BackgroundSearchNotificationText.compact(-1, -9, 4, "غير مجدول")
        )
    }

    @Test
    fun notificationActionChangesBetweenStartAndStop() {
        assertEquals("إيقاف البحث", BackgroundSearchNotificationText.toggleAction(true))
        assertEquals("بدء البحث", BackgroundSearchNotificationText.toggleAction(false))
    }
}
