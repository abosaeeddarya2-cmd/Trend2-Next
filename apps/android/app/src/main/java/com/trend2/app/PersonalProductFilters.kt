package com.trend2.app

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.json.JSONObject
import kotlin.math.roundToLong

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
    latestAlertType: String = "",
    personalFirstSeenAt: String = ""
): Boolean {
    // The owner-scoped creation time is authoritative: a listing may have existed globally
    // before this user first added it to their personal product library.
    val firstSeen = parsePersonalProductTimestampMillis(
        personalFirstSeenAt.ifBlank { firstSeenAt.ifBlank { discoveredAt } }
    )
    val newlyDiscovered = firstSeen != null && firstSeen >= cutoffEpochMillis
    val repeatedDropAt = parsePersonalProductTimestampMillis(latestAlertAt)
    val repeatedDrop = alertCycleNumber >= 2 && latestAlertType == "PRICE_DROP" &&
        repeatedDropAt != null && repeatedDropAt >= cutoffEpochMillis
    return newlyDiscovered || repeatedDrop
}

/** Selects a reliable visible discount from confirmed data or calculates it from the old price. */
internal fun personalProductDiscountPercent(item: JSONObject, currentPriceMinor: Long): Double {
    if (currentPriceMinor <= 0L) return -1.0
    // Prefer the store-advertised badge; use the computed price-pair value when no badge exists.
    val advertised = item.optDouble("advertisedDiscountPercent", -1.0)
    if (advertised in 1.0..100.0) return advertised
    val direct = item.optDouble("discountPercent", -1.0)
    if (direct in 1.0..100.0) return direct
    val calculated = item.optDouble("calculatedDiscountPercent", -1.0)
    if (calculated in 1.0..100.0) return calculated
    val old = maxOf(item.optLong("previousPriceMinor", 0L), item.optLong("referencePriceMinor", 0L))
    return if (old > currentPriceMinor) (old - currentPriceMinor).toDouble() * 100.0 / old else -1.0
}

/** Returns an actual old price, deriving it from a trusted percentage when the source omitted it. */
internal fun personalProductPreviousPriceMinor(item: JSONObject, currentPriceMinor: Long): Long {
    if (currentPriceMinor <= 0L) return -1L
    val recorded = maxOf(item.optLong("previousPriceMinor", 0L), item.optLong("referencePriceMinor", 0L))
    if (recorded > currentPriceMinor) return recorded
    val discount = personalProductDiscountPercent(item, currentPriceMinor)
    if (discount in 1.0..99.0) {
        val derived = (currentPriceMinor.toDouble() / (1.0 - discount / 100.0)).roundToLong()
        return derived.takeIf { it > currentPriceMinor } ?: -1L
    }
    return -1L
}

/** Stable row-level predicate shared by every New Offers loading path. */
internal fun isNewPersonalProductRow(item: JSONObject, cutoffEpochMillis: Long): Boolean =
    isNewPersonalProduct(
        firstSeenAt = item.optString("firstSeenAt"),
        discoveredAt = item.optString("discoveredAt"),
        cutoffEpochMillis = cutoffEpochMillis,
        alertCycleNumber = item.optInt("latestAlertCycleNumber", 0),
        latestAlertAt = item.optString("latestAlertAt"),
        latestAlertType = item.optString("latestAlertType"),
        personalFirstSeenAt = item.optString("personalFirstSeenAt")
    )

internal fun filterNewPersonalProducts(rows: List<JSONObject>, cutoffEpochMillis: Long): List<JSONObject> {
    if (cutoffEpochMillis <= 0L) return emptyList()
    return rows.filter { isNewPersonalProductRow(it, cutoffEpochMillis) }
}

/** Only a first discovery or a confirmed second-cycle PRICE_DROP may create a phone alert. */
internal fun isPersonalProductNotificationDue(
    firstSeenAt: String,
    lastCheckedAt: Long,
    alertCycleNumber: Int,
    latestAlertAt: String,
    latestAlertType: String,
    alreadyNotifiedLocally: Boolean = false,
    personalFirstSeenAt: String = ""
): Boolean {
    if (lastCheckedAt <= 0L) return false
    val firstSeen = parsePersonalProductTimestampMillis(personalFirstSeenAt.ifBlank { firstSeenAt })
    val newDiscovery = firstSeen != null && firstSeen > lastCheckedAt && !alreadyNotifiedLocally
    val repeatDropAt = parsePersonalProductTimestampMillis(latestAlertAt)
    val repeatDrop = alertCycleNumber >= 2 && latestAlertType == "PRICE_DROP" &&
        repeatDropAt != null && repeatDropAt > lastCheckedAt
    return newDiscovery || repeatDrop
}
