package com.trend2.app

/** Separates a true end-of-list from a worker slice/timeout boundary. */
internal object BackgroundScanSessionPolicy {
    const val MAX_BACKGROUND_SLICE_DURATION_MS = 180_000
    const val MAX_BACKGROUND_SLICE_SCROLL_STEPS = 240
    const val MAX_BACKGROUND_SPEED_LEVEL = 3

    fun nextLinkIndex(linkIds: List<String>, previousLinkId: String, completedLinkIds: Set<String> = emptySet()): Int {
        if (linkIds.isEmpty()) return -1
        val previousIndex = linkIds.indexOf(previousLinkId)
        for (offset in 1..linkIds.size) {
            val index = if (previousIndex < 0) offset - 1 else (previousIndex + offset) % linkIds.size
            if (linkIds[index] !in completedLinkIds) return index
        }
        return -1
    }

    fun continuationDelaySeconds(intervalMinutes: Int, enabledLinkCount: Int): Long {
        val cycleWindowSeconds = intervalMinutes.coerceIn(15, 60) * 60L
        return (cycleWindowSeconds / (enabledLinkCount.coerceAtLeast(1) * 4L)).coerceIn(60L, 300L)
    }

    private val pageEndReasons = setOf(
        "PAGE_END_CONFIRMED",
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
