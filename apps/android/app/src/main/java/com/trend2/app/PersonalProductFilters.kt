package com.trend2.app

import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import org.json.JSONObject
import kotlin.math.roundToLong

internal data class PersonalProductDiscountBand(
    val id: String,
    val label: String,
    val minimumPercent: Double? = null,
    val maximumPercent: Double? = null,
    val includeMaximum: Boolean = false
) {
    fun contains(percent: Double): Boolean {
        if (id == "ALL") return true
        if (!percent.isFinite()) return false
        val minimum = minimumPercent ?: return false
        val maximum = maximumPercent ?: return false
        return percent >= minimum && if (includeMaximum) percent <= maximum else percent < maximum
    }
}

internal val PERSONAL_PRODUCT_DISCOUNT_BANDS = listOf(
    PersonalProductDiscountBand("ALL", "الكل"),
    PersonalProductDiscountBand("70_75", "70–75%", 70.0, 75.0),
    PersonalProductDiscountBand("75_80", "75–80%", 75.0, 80.0),
    PersonalProductDiscountBand("80_85", "80–85%", 80.0, 85.0),
    PersonalProductDiscountBand("85_90", "85–90%", 85.0, 90.0),
    PersonalProductDiscountBand("90_95", "90–95%", 90.0, 95.0),
    PersonalProductDiscountBand("95_100", "95–100%", 95.0, 100.0, includeMaximum = true)
)

/** Applies the same deterministic discount buckets to active, favorite, and new lists. */
internal fun filterPersonalProductsByDiscountBand(
    rows: List<JSONObject>,
    selectedBandId: String
): List<JSONObject> {
    val band = PERSONAL_PRODUCT_DISCOUNT_BANDS.firstOrNull { it.id == selectedBandId }
        ?: PERSONAL_PRODUCT_DISCOUNT_BANDS.first()
    if (band.id == "ALL") return rows
    return rows.filter { item ->
        val latest = item.optLong("latestPriceMinor", 0L).takeIf { it > 0L }
            ?: item.optLong("currentPriceMinor", 0L)
        band.contains(personalProductDiscountPercent(item, latest))
    }
}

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

/** Version 2 makes the New list a user-controlled window, not a per-search window. */
internal const val NEW_PRODUCT_WINDOW_SCHEMA_VERSION = 2

/** Migrate old installs to a full initial New list, then preserve the user's refresh cutoff. */
internal fun resolveNewProductWindowEpoch(
    currentEpochMillis: Long,
    persistedEpochMillis: Long,
    storedSchemaVersion: Int,
    nowMillis: Long
): Long = if (storedSchemaVersion < NEW_PRODUCT_WINDOW_SCHEMA_VERSION) {
    1L
} else {
    resolveNewProductEpoch(currentEpochMillis, persistedEpochMillis, nowMillis)
}

/** Reuses the last user-selected New-list refresh cutoff when the tab is reopened. */
internal fun resolveNewProductEpoch(currentEpochMillis: Long, persistedEpochMillis: Long, nowMillis: Long): Long =
    currentEpochMillis.takeIf { it > 0L }
        ?: persistedEpochMillis.takeIf { it > 0L }
        ?: nowMillis.coerceAtLeast(1L)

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

/** Pure price/discount selection logic; separated from Android JSON for deterministic unit tests. */
internal fun personalProductDiscountPercent(
    currentPriceMinor: Long,
    advertisedDiscountPercent: Double = -1.0,
    discountPercent: Double = -1.0,
    calculatedDiscountPercent: Double = -1.0,
    previousPriceMinor: Long = 0L,
    referencePriceMinor: Long = 0L
): Double {
    if (currentPriceMinor <= 0L) return -1.0
    if (advertisedDiscountPercent in 1.0..100.0) return advertisedDiscountPercent
    if (discountPercent in 1.0..100.0) return discountPercent
    if (calculatedDiscountPercent in 1.0..100.0) return calculatedDiscountPercent
    val old = maxOf(previousPriceMinor, referencePriceMinor)
    return if (old > currentPriceMinor) (old - currentPriceMinor).toDouble() * 100.0 / old else -1.0
}

/** Returns an actual old price, deriving it from a trusted percentage when the source omitted it. */
internal fun personalProductPreviousPriceMinor(
    currentPriceMinor: Long,
    previousPriceMinor: Long = 0L,
    referencePriceMinor: Long = 0L,
    advertisedDiscountPercent: Double = -1.0,
    discountPercent: Double = -1.0,
    calculatedDiscountPercent: Double = -1.0
): Long {
    if (currentPriceMinor <= 0L) return -1L
    val recorded = maxOf(previousPriceMinor, referencePriceMinor)
    if (recorded > currentPriceMinor) return recorded
    val discount = personalProductDiscountPercent(
        currentPriceMinor, advertisedDiscountPercent, discountPercent,
        calculatedDiscountPercent, previousPriceMinor, referencePriceMinor
    )
    if (discount in 1.0..99.0) {
        val derived = (currentPriceMinor.toDouble() / (1.0 - discount / 100.0)).roundToLong()
        return derived.takeIf { it > currentPriceMinor } ?: -1L
    }
    return -1L
}

/** Android-facing adapters keep JSON parsing out of the reusable price calculations. */
internal fun personalProductDiscountPercent(item: JSONObject, currentPriceMinor: Long): Double =
    personalProductDiscountPercent(
        currentPriceMinor = currentPriceMinor,
        advertisedDiscountPercent = item.optDouble("advertisedDiscountPercent", -1.0),
        discountPercent = item.optDouble("discountPercent", -1.0),
        calculatedDiscountPercent = item.optDouble("calculatedDiscountPercent", -1.0),
        previousPriceMinor = item.optLong("previousPriceMinor", 0L),
        referencePriceMinor = item.optLong("referencePriceMinor", 0L)
    )

internal fun personalProductPreviousPriceMinor(item: JSONObject, currentPriceMinor: Long): Long =
    personalProductPreviousPriceMinor(
        currentPriceMinor = currentPriceMinor,
        previousPriceMinor = item.optLong("previousPriceMinor", 0L),
        referencePriceMinor = item.optLong("referencePriceMinor", 0L),
        advertisedDiscountPercent = item.optDouble("advertisedDiscountPercent", -1.0),
        discountPercent = item.optDouble("discountPercent", -1.0),
        calculatedDiscountPercent = item.optDouble("calculatedDiscountPercent", -1.0)
    )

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

internal data class PersonalProductSortOption(val id: String, val label: String)

internal val PERSONAL_PRODUCT_SORT_OPTIONS = listOf(
    PersonalProductSortOption("PRICE_ASC", "السعر: من الأقل إلى الأعلى"),
    PersonalProductSortOption("PRICE_DESC", "السعر: من الأعلى إلى الأقل"),
    PersonalProductSortOption("DISCOUNT_DESC", "الخصم: من الأعلى إلى الأقل"),
    PersonalProductSortOption("DISCOUNT_ASC", "الخصم: من الأقل إلى الأعلى"),
    PersonalProductSortOption("TIME_DESC", "الاكتشاف: الأحدث أولاً"),
    PersonalProductSortOption("TIME_ASC", "الاكتشاف: الأقدم أولاً")
)

/** Sorts the already-filtered offers with one-time key extraction to keep large lists responsive. */
internal fun sortPersonalProducts(
    rows: List<JSONObject>,
    selectedSortId: String
): List<JSONObject> {
    val option = PERSONAL_PRODUCT_SORT_OPTIONS.firstOrNull { it.id == selectedSortId }
        ?: PERSONAL_PRODUCT_SORT_OPTIONS.first { it.id == "TIME_DESC" }

    data class SortRow(
        val item: JSONObject,
        val price: Long?,
        val discount: Double?,
        val discoveredAt: Long?,
        val stableKey: String,
        val originalIndex: Int
    )

    val prepared = rows.mapIndexed { index, item ->
        val price = item.optLong("latestPriceMinor", 0L).takeIf { it > 0L }
            ?: item.optLong("currentPriceMinor", 0L).takeIf { it > 0L }
        val discount = price?.let { personalProductDiscountPercent(item, it) }
            ?.takeIf { it in 0.0..100.0 }
        val discoveredAt = sequenceOf(
            item.optString("personalFirstSeenAt"),
            item.optString("firstSeenAt"),
            item.optString("discoveredAt")
        ).mapNotNull(::parsePersonalProductTimestampMillis).firstOrNull()
        SortRow(
            item = item,
            price = price,
            discount = discount,
            discoveredAt = discoveredAt,
            stableKey = item.optString("listingKey").ifBlank { item.optString("listingId") },
            originalIndex = index
        )
    }

    fun compareNullableLong(left: Long?, right: Long?, descending: Boolean): Int = when {
        left == null && right == null -> 0
        left == null -> 1
        right == null -> -1
        descending -> right.compareTo(left)
        else -> left.compareTo(right)
    }

    fun compareNullableDouble(left: Double?, right: Double?, descending: Boolean): Int = when {
        left == null && right == null -> 0
        left == null -> 1
        right == null -> -1
        descending -> right.compareTo(left)
        else -> left.compareTo(right)
    }

    return prepared.sortedWith { left, right ->
        val primary = when (option.id) {
            "PRICE_ASC" -> compareNullableLong(left.price, right.price, descending = false)
            "PRICE_DESC" -> compareNullableLong(left.price, right.price, descending = true)
            "DISCOUNT_DESC" -> compareNullableDouble(left.discount, right.discount, descending = true)
            "DISCOUNT_ASC" -> compareNullableDouble(left.discount, right.discount, descending = false)
            "TIME_ASC" -> compareNullableLong(left.discoveredAt, right.discoveredAt, descending = false)
            else -> compareNullableLong(left.discoveredAt, right.discoveredAt, descending = true)
        }
        if (primary != 0) primary else {
            val stable = left.stableKey.compareTo(right.stableKey)
            if (stable != 0) stable else left.originalIndex.compareTo(right.originalIndex)
        }
    }.map { it.item }
}
