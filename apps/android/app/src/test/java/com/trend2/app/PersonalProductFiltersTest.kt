package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.OffsetDateTime

class PersonalProductFiltersTest {
    private val cutoff = Instant.parse("2026-12-21T18:00:00Z").toEpochMilli()

    @Test
    fun includesOnlyProductsDiscoveredInsideTheSelectedWindow() {
        assertTrue(isNewPersonalProduct("2026-12-21T18:00:00Z", "", cutoff))
        assertTrue(isNewPersonalProduct("2026-12-21T21:00:00+03:00", "", cutoff))
        assertFalse(isNewPersonalProduct("2026-12-21T17:59:59Z", "", cutoff))
        assertFalse(isNewPersonalProduct("2026-12-20T18:00:00Z", "", cutoff))
    }

    @Test
    fun newOffersRestartAtTheLatestSearchEpochInsteadOfKeepingEarlierOffers() {
        val previousSearchStart = Instant.parse("2026-12-21T17:30:00Z").toEpochMilli()
        val latestSearchStart = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        val oldOfferFromEarlierSearch = "2026-12-21T18:00:00Z"
        val productDiscoveredInLatestSearch = "2026-12-21T19:00:01Z"
        val repeatDropBeforeLatestSearch = "2026-12-21T18:59:59Z"
        val repeatDropInLatestSearch = "2026-12-21T19:00:02Z"

        assertTrue(isNewPersonalProduct(oldOfferFromEarlierSearch, "", previousSearchStart))
        assertFalse(isNewPersonalProduct(oldOfferFromEarlierSearch, "", latestSearchStart))
        assertFalse(isNewPersonalProduct("2026-12-19T10:00:00Z", "", latestSearchStart,
            2, repeatDropBeforeLatestSearch, "PRICE_DROP"))
        assertTrue(isNewPersonalProduct("2026-12-19T10:00:00Z", "", latestSearchStart,
            2, repeatDropInLatestSearch, "PRICE_DROP"))
        assertTrue(isNewPersonalProduct(productDiscoveredInLatestSearch, "", latestSearchStart))
    }

    @Test
    fun ownerFirstSeenAtTakesPrecedenceOverGlobalListingFirstSeenAt() {
        val latestSearchStart = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        // The listing may already be known globally, but it was added to this owner's library
        // during the latest scan, so it must appear in New Offers.
        assertTrue(isNewPersonalProduct(
            firstSeenAt = "2026-12-19T10:00:00Z",
            discoveredAt = "",
            cutoffEpochMillis = latestSearchStart,
            personalFirstSeenAt = "2026-12-21T19:00:01Z"
        ))
        assertFalse(isNewPersonalProduct(
            firstSeenAt = "2026-12-21T19:00:01Z",
            discoveredAt = "",
            cutoffEpochMillis = latestSearchStart,
            personalFirstSeenAt = "2026-12-21T18:59:59Z"
        ))
    }

    @Test
    fun newOffersRowsNeverFallBackToShowingAllActiveProducts() {
        val rows = listOf(
            JSONObject().put("listingKey", "old").put("firstSeenAt", "2026-12-21T17:00:00Z"),
            JSONObject().put("listingKey", "new").put("personalFirstSeenAt", "2026-12-21T19:00:01Z")
        )
        val latestSearchStart = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        assertEquals(listOf("new"), filterNewPersonalProducts(rows, latestSearchStart).map { it.optString("listingKey") })
        assertTrue(filterNewPersonalProducts(rows, 0L).isEmpty())
    }

    @Test
    fun derivesPreviousPriceFromDiscountWhenReferencePriceIsMissing() {
        val price = JSONObject().put("advertisedDiscountPercent", 80.0)
        assertEquals(80.0, personalProductDiscountPercent(price, 10_000L), 0.001)
        assertEquals(50_000L, personalProductPreviousPriceMinor(price, 10_000L))
    }

    @Test
    fun prefersRecordedPreviousOrReferencePriceOverDerivedPrice() {
        val price = JSONObject()
            .put("advertisedDiscountPercent", 50.0)
            .put("referencePriceMinor", 25_000L)
        assertEquals(25_000L, personalProductPreviousPriceMinor(price, 10_000L))
        assertEquals(50.0, personalProductDiscountPercent(price, 10_000L), 0.001)
    }

    @Test
    fun backgroundNewDiscoveryUsesOwnerFirstSeenTimestamp() {
        val checkedAt = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        assertTrue(isPersonalProductNotificationDue(
            firstSeenAt = "2026-12-19T09:00:00Z",
            lastCheckedAt = checkedAt,
            alertCycleNumber = 0,
            latestAlertAt = "",
            latestAlertType = "",
            personalFirstSeenAt = "2026-12-21T19:00:01Z"
        ))
        assertFalse(isPersonalProductNotificationDue(
            firstSeenAt = "2026-12-19T09:00:00Z",
            lastCheckedAt = checkedAt,
            alertCycleNumber = 0,
            latestAlertAt = "",
            latestAlertType = "",
            personalFirstSeenAt = "2026-12-21T18:59:59Z"
        ))
    }

    @Test
    fun supportsLegacyEpochSecondsAndMilliseconds() {
        val expected = cutoff
        assertTrue(isNewPersonalProduct((expected / 1000L).toString(), "", cutoff))
        assertTrue(isNewPersonalProduct(expected.toString(), "", cutoff))
        assertFalse(isNewPersonalProduct(((expected / 1000L) - 1L).toString(), "", cutoff))
    }

    @Test
    fun fallsBackToDiscoveredAtButRejectsMissingOrMalformedDates() {
        assertTrue(isNewPersonalProduct("", "2026-12-21T19:00:00Z", cutoff))
        assertFalse(isNewPersonalProduct("", "", cutoff))
        assertFalse(isNewPersonalProduct("not-a-date", "also-invalid", cutoff))
    }

    @Test
    fun includesOnlyRecentSecondCyclePriceDropsForPreviouslySeenProducts() {
        val oldFirstSeen = "2026-12-19T10:00:00Z"
        val recentAlert = "2026-12-21T19:00:00Z"
        assertTrue(isNewPersonalProduct(oldFirstSeen, "", cutoff, 2, recentAlert, "PRICE_DROP"))
        assertFalse(isNewPersonalProduct(oldFirstSeen, "", cutoff, 1, recentAlert, "PRICE_DROP"))
        assertFalse(isNewPersonalProduct(oldFirstSeen, "", cutoff, 2, recentAlert, "ADVERTISED_DISCOUNT"))
        assertFalse(isNewPersonalProduct(oldFirstSeen, "", cutoff, 2, "2026-12-21T17:59:59Z", "PRICE_DROP"))
    }

    @Test
    fun phoneAlertsIgnorePriceUpdatesAndOnlyAcceptNewDiscoveryOrSecondCycleDrop() {
        val checkpoint = cutoff
        assertTrue(isPersonalProductNotificationDue("2026-12-21T18:00:01Z", checkpoint, 0, "", ""))
        assertFalse(isPersonalProductNotificationDue("2026-12-21T18:00:01Z", checkpoint, 0, "", "", true))
        assertTrue(isPersonalProductNotificationDue("2026-12-19T10:00:00Z", checkpoint, 2,
            "2026-12-21T18:00:01Z", "PRICE_DROP"))
        // Local first-discovery notification must not hide a separate repeat price-drop event.
        assertTrue(isPersonalProductNotificationDue("2026-12-21T18:00:01Z", checkpoint, 2,
            "2026-12-21T18:00:02Z", "PRICE_DROP", true))
        assertFalse(isPersonalProductNotificationDue("2026-12-19T10:00:00Z", checkpoint, 1,
            "2026-12-21T19:00:00Z", "PRICE_DROP"))
        assertFalse(isPersonalProductNotificationDue("2026-12-19T10:00:00Z", checkpoint, 2,
            "2026-12-21T19:00:00Z", "ADVERTISED_DISCOUNT"))
        assertFalse(isPersonalProductNotificationDue("2026-12-19T10:00:00Z", checkpoint, 2,
            "2026-12-21T17:59:59Z", "PRICE_DROP"))
        assertFalse(isPersonalProductNotificationDue("2026-12-19T10:00:00Z", checkpoint, 2,
            "", "PRICE_DROP"))
        assertFalse(isPersonalProductNotificationDue("2026-12-21T20:00:00Z", 0L, 0, "", ""))
    }
}
