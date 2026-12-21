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
 * A product is "new" only when its immutable first-discovery time falls inside the
 * selected 24-hour window. Missing or malformed timestamps fail closed instead of
 * accidentally classifying every cached product as new.
 */
internal fun isNewPersonalProduct(
    firstSeenAt: String,
    discoveredAt: String,
    cutoffEpochMillis: Long
): Boolean {
    val timestamp = parsePersonalProductTimestampMillis(firstSeenAt.ifBlank { discoveredAt }) ?: return false
    return timestamp >= cutoffEpochMillis
}
