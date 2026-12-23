package com.trend2.app

/** Separates a true end-of-list from a worker slice/timeout boundary. */
internal object BackgroundScanSessionPolicy {
    private val pageEndReasons = setOf(
        "PAGE_END_CONFIRMED",
        "COMPLETED",
        "PRODUCT_DETAIL_COMPLETED"
    )

    private val continuationReasons = setOf(
        "SCROLL_BUDGET_REACHED",
        "TIME_BUDGET_REACHED",
        "BACKGROUND_WORK_INTERRUPTED_BY_ANDROID",
        "BACKGROUND_SCAN_WATCHDOG"
    )

    fun isPageComplete(reason: String): Boolean = reason in pageEndReasons

    fun needsContinuation(reason: String): Boolean = reason in continuationReasons
}
