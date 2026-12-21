package com.trend2.app

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset

/** Parses discovery timestamps from API ISO values, legacy ISO-offset values, or epoch seconds/millis. */
internal fun parsePersonalProductTimestampMillis(value: String): Long? {
    val raw = value.trim()
    if (raw.isBlank()) return null

    raw.toLongOrNull()?.let { numeric ->
        if (numeric <= 0L) return null
        return when {
            numeric >= 100_000_000_000L -> numeric
            numeric >= 1_000_000_000L -> numeric * 1_000L
            else -> null
        }
    }

    return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
        ?: runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching {
            LocalDateTime.parse(raw.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
}

/**
 * "New" includes a never-before-seen product and a genuine second-cycle price drop.
 * A price update by itself (including a rise) is deliberately not enough.
 */
internal fun isNewPersonalProduct(
    firstSeenAt: String,
    discoveredAt: String,
    cutoffEpochMillis: Long,
    alertCycleNumber: Int = 0,
    latestAlertAt: String = "",
    latestAlertType: String = ""
): Boolean {
    val firstSeen = parsePersonalProductTimestampMillis(firstSeenAt.ifBlank { discoveredAt })
    val newlyDiscovered = firstSeen != null && firstSeen >= cutoffEpochMillis
    val repeatedDropAt = parsePersonalProductTimestampMillis(latestAlertAt)
    val repeatedDrop = alertCycleNumber >= 2 && latestAlertType == "PRICE_DROP" &&
        repeatedDropAt != null && repeatedDropAt >= cutoffEpochMillis
    return newlyDiscovered || repeatedDrop
}

/** Only a first discovery or a confirmed second-cycle PRICE_DROP may create a phone alert. */
internal fun isPersonalProductNotificationDue(
    firstSeenAt: String,
    lastCheckedAt: Long,
    alertCycleNumber: Int,
    latestAlertAt: String,
    latestAlertType: String,
    alreadyNotifiedLocally: Boolean = false
): Boolean {
    if (lastCheckedAt <= 0L) return false
    val firstSeen = parsePersonalProductTimestampMillis(firstSeenAt)
    val newDiscovery = firstSeen != null && firstSeen > lastCheckedAt && !alreadyNotifiedLocally
    val repeatDropAt = parsePersonalProductTimestampMillis(latestAlertAt)
    val repeatDrop = alertCycleNumber >= 2 && latestAlertType == "PRICE_DROP" &&
        repeatDropAt != null && repeatDropAt > lastCheckedAt
    return newDiscovery || repeatDrop
}
