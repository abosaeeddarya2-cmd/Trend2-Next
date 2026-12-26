package com.trend2.app

/** Separates a true end-of-list from a worker slice/timeout boundary. */
internal object BackgroundScanSessionPolicy {
    const val MAX_BACKGROUND_SLICE_DURATION_MS = 360_000
    const val MAX_BACKGROUND_SLICE_SCROLL_STEPS = 900
    const val MAX_BACKGROUND_SPEED_LEVEL = 5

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
        return (cycleWindowSeconds / (enabledLinkCount.coerceAtLeast(1) * 12L)).coerceIn(30L, 60L)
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

/** Merge sparse scanner events without allowing metadata-only events to zero valid counters. */
internal object BackgroundSearchProgressPolicy {
    private val counterKeys = setOf(
        "scanned", "attempted", "pendingRetry", "thresholdMatched", "belowThreshold",
        "discountUnknownFiltered", "extracted", "stored", "serverStored", "qualified",
        "enqueued", "newlyDiscovered", "steps", "cardNotFound", "priceNotFound",
        "otherRejected", "discountUnknown", "duplicateAnchors", "uploadFailed"
    )

    fun merge(previous: org.json.JSONObject?, event: org.json.JSONObject): org.json.JSONObject {
        val isNewRun = event.optString("type") == "started"
        val merged = if (!isNewRun && previous != null) org.json.JSONObject(previous.toString())
            else org.json.JSONObject()
        val keys = event.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            merged.put(key, event.opt(key))
        }
        // A new run must expose a complete counter snapshot, including legitimate zeros.
        if (isNewRun) counterKeys.forEach { key -> if (!event.has(key)) merged.put(key, 0) }
        return merged
    }
}
