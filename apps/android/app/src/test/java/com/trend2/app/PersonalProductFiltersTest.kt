package com.trend2.app

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Assert.assertEquals
import java.time.Instant
import java.time.OffsetDateTime

class PersonalProductFiltersTest {
    private val cutoff = Instant.parse("2026-12-21T18:00:00Z").toEpochMilli()

    @Test
    fun reopeningNewOffersReusesTheLastUserRefreshWindow() {
        val lastSearchStartedAt = Instant.parse("2026-12-22T00:30:00Z").toEpochMilli()
        val reopenedLater = Instant.parse("2026-12-22T01:45:00Z").toEpochMilli()

        assertEquals(lastSearchStartedAt,
            resolveNewProductEpoch(currentEpochMillis = 0L, persistedEpochMillis = lastSearchStartedAt, nowMillis = reopenedLater))
        assertEquals(lastSearchStartedAt,
            resolveNewProductEpoch(currentEpochMillis = lastSearchStartedAt, persistedEpochMillis = lastSearchStartedAt, nowMillis = reopenedLater))
        assertEquals(reopenedLater,
            resolveNewProductEpoch(currentEpochMillis = 0L, persistedEpochMillis = 0L, nowMillis = reopenedLater))
    }

    @Test
    fun cachedServerAndRoomSourcesAreMergedBeforeTheNewOffersFilter() {
        val latestSearchStart = Instant.parse("2026-12-22T00:30:00Z").toEpochMilli()
        val cached = JSONObject()
            .put("listingKey", "seller-a")
            .put("firstSeenAt", "2026-12-22T00:31:00Z")
            .put("imageUrl", "https://cdn.dsmcdn.com/mnresize/640/720/a.jpg")
            .put("title", "Cached listing")
        val server = JSONObject()
            .put("listingKey", "seller-a")
            .put("latestObservedAt", "2026-12-22T00:32:00Z")
            .put("title", "Server listing")
        val local = JSONObject()
            .put("listingKey", "seller-b")
            .put("firstSeenAt", "2026-12-22T00:33:00Z")
            .put("title", "Room listing")
        val oldCached = JSONObject()
            .put("listingKey", "old")
            .put("firstSeenAt", "2026-12-21T23:00:00Z")
            .put("title", "Old listing")

        val merged = mergePersonalProductSources(
            cachedRows = listOf(cached, oldCached),
            serverRows = listOf(server),
            localRows = listOf(local)
        )
        val visibleNew = filterNewPersonalProducts(merged, latestSearchStart)

        assertEquals(2, visibleNew.size)
        assertEquals(setOf("seller-a", "seller-b"), visibleNew.map { it.optString("listingKey") }.toSet())
        assertEquals("Server listing", visibleNew.first { it.optString("listingKey") == "seller-a" }.optString("title"))
        assertEquals("https://cdn.dsmcdn.com/mnresize/640/720/a.jpg",
            visibleNew.first { it.optString("listingKey") == "seller-a" }.optString("imageUrl"))
    }


    @Test
    fun roomDiscoveryPayloadWithPersonalFirstSeenAtEntersTheLiveNewWindow() {
        val discoveredAt = Instant.parse("2026-12-22T00:31:00Z").toString()
        val liveRoomRow = JSONObject()
            .put("storeId", "trendyol")
            .put("listingKey", "trendyol:seller-90")
            .put("listingId", "seller-90")
            .put("firstSeenAt", discoveredAt)
            .put("personalFirstSeenAt", discoveredAt)
            .put("latestPriceMinor", 7_500)
            .put("currentPriceMinor", 7_500)

        assertTrue(isNewPersonalProductRow(liveRoomRow, cutoff))
        assertEquals(7_500, liveRoomRow.optLong("latestPriceMinor"))
    }

    @Test
    fun productImageExtractionReadsLegacyNestedSourcesFromRawRoomPayload() {
        val item = JSONObject().put("rawProduct", JSONObject().put("evidence",
            JSONObject().put("imageURL", "https://cdn.dsmcdn.com/mnresize/640/720/legacy.jpg")))
        assertEquals(
            listOf("https://cdn.dsmcdn.com/mnresize/640/720/legacy.jpg"),
            item.productImageUrls()
        )
    }

    @Test
    fun includesOnlyProductsDiscoveredInsideTheSelectedWindow() {
        assertTrue(isNewPersonalProduct("2026-12-21T18:00:00Z", "", cutoff))
        assertTrue(isNewPersonalProduct("2026-12-21T21:00:00+03:00", "", cutoff))
        assertFalse(isNewPersonalProduct("2026-12-21T17:59:59Z", "", cutoff))
        assertFalse(isNewPersonalProduct("2026-12-20T18:00:00Z", "", cutoff))
    }

    @Test
    fun newOffersAccumulateAcrossSearchesUntilTheUserRefreshesTheWindow() {
        val userRefreshAt = Instant.parse("2026-12-21T17:30:00Z").toEpochMilli()
        val firstSearchDiscovery = "2026-12-21T18:00:00Z"
        val secondSearchDiscovery = "2026-12-21T19:00:01Z"
        val oldDiscoveryBeforeRefresh = "2026-12-21T17:29:59Z"

        // Multiple search cycles share one window; starting another search must not hide
        // products found during the earlier cycle.
        assertTrue(isNewPersonalProduct(firstSearchDiscovery, "", userRefreshAt))
        assertTrue(isNewPersonalProduct(secondSearchDiscovery, "", userRefreshAt))
        assertFalse(isNewPersonalProduct(oldDiscoveryBeforeRefresh, "", userRefreshAt))

        // Only the user's explicit Refresh advances the cutoff and clears the old window.
        val nextUserRefreshAt = Instant.parse("2026-12-21T20:00:00Z").toEpochMilli()
        assertFalse(isNewPersonalProduct(firstSearchDiscovery, "", nextUserRefreshAt))
        assertFalse(isNewPersonalProduct(secondSearchDiscovery, "", nextUserRefreshAt))
        assertTrue(isNewPersonalProduct("2026-12-21T20:00:01Z", "", nextUserRefreshAt))
    }

    @Test
    fun legacyPerSearchEpochMigratesOnceToShowAllPreviouslyDiscoveredProducts() {
        val oldPerSearchCutoff = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        val migrated = resolveNewProductWindowEpoch(
            currentEpochMillis = oldPerSearchCutoff,
            persistedEpochMillis = oldPerSearchCutoff,
            storedSchemaVersion = 1,
            nowMillis = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
        )
        assertEquals(1L, migrated)
        assertTrue(isNewPersonalProduct("2026-12-21T18:00:00Z", "", migrated))
        assertTrue(isNewPersonalProduct("2026-12-21T19:30:00Z", "", migrated))
    }

    @Test
    fun versionTwoPreservesTheLastExplicitRefreshCutoffAcrossSearchesAndReopens() {
        val lastUserRefresh = Instant.parse("2026-12-21T17:30:00Z").toEpochMilli()
        val later = Instant.parse("2026-12-22T12:00:00Z").toEpochMilli()
        assertEquals(
            lastUserRefresh,
            resolveNewProductWindowEpoch(
                currentEpochMillis = 0L,
                persistedEpochMillis = lastUserRefresh,
                storedSchemaVersion = NEW_PRODUCT_WINDOW_SCHEMA_VERSION,
                nowMillis = later
            )
        )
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
        val latestSearchStart = Instant.parse("2026-12-21T19:00:00Z").toEpochMilli()
        val oldActiveProductIsNotNew = isNewPersonalProduct(
            firstSeenAt = "2026-12-21T17:00:00Z",
            discoveredAt = "",
            cutoffEpochMillis = latestSearchStart
        )
        val newlyAddedPersonalProductIsNew = isNewPersonalProduct(
            firstSeenAt = "2026-12-19T10:00:00Z",
            discoveredAt = "",
            cutoffEpochMillis = latestSearchStart,
            personalFirstSeenAt = "2026-12-21T19:00:01Z"
        )
        assertFalse(oldActiveProductIsNotNew)
        assertTrue(newlyAddedPersonalProductIsNew)
        assertTrue(filterNewPersonalProducts(emptyList(), 0L).isEmpty())
    }

    @Test
    fun derivesPreviousPriceFromDiscountWhenReferencePriceIsMissing() {
        val discount = personalProductDiscountPercent(
            currentPriceMinor = 10_000L,
            advertisedDiscountPercent = 80.0
        )
        val previous = personalProductPreviousPriceMinor(
            currentPriceMinor = 10_000L,
            advertisedDiscountPercent = 80.0
        )
        assertEquals(80.0, discount, 0.001)
        assertEquals(50_000L, previous)
    }

    @Test
    fun prefersRecordedPreviousOrReferencePriceOverDerivedPrice() {
        val previous = personalProductPreviousPriceMinor(
            currentPriceMinor = 10_000L,
            referencePriceMinor = 25_000L,
            advertisedDiscountPercent = 50.0
        )
        val discount = personalProductDiscountPercent(
            currentPriceMinor = 10_000L,
            referencePriceMinor = 25_000L,
            advertisedDiscountPercent = 50.0
        )
        assertEquals(25_000L, previous)
        assertEquals(50.0, discount, 0.001)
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
    fun discountBandsAreContiguousAndUseHalfOpenBoundariesExceptTheFinalHundred() {
        val rows = listOf(
            69.99, 70.0, 74.99, 75.0, 79.99, 80.0, 84.99,
            85.0, 89.99, 90.0, 94.99, 95.0, 99.99, 100.0
        ).mapIndexed { index, discount ->
            JSONObject()
                .put("listingId", "product-$index")
                .put("latestPriceMinor", 10_000L)
                .put("advertisedDiscountPercent", discount)
        } + JSONObject().put("listingId", "unknown").put("latestPriceMinor", 10_000L)

        val expected = mapOf(
            "70_75" to listOf(70.0, 74.99),
            "75_80" to listOf(75.0, 79.99),
            "80_85" to listOf(80.0, 84.99),
            "85_90" to listOf(85.0, 89.99),
            "90_95" to listOf(90.0, 94.99),
            "95_100" to listOf(95.0, 99.99, 100.0)
        )
        expected.forEach { (bandId, percentages) ->
            val actual = filterPersonalProductsByDiscountBand(rows, bandId)
                .map { personalProductDiscountPercent(it, it.optLong("latestPriceMinor")) }
            assertEquals("Unexpected boundary handling for $bandId", percentages, actual)
        }
        assertEquals(rows.size, filterPersonalProductsByDiscountBand(rows, "ALL").size)
        assertEquals(rows.size, filterPersonalProductsByDiscountBand(rows, "unknown-band").size)
    }

    @Test
    fun discountBandsDoNotIncludeUnknownOrBelowSeventyDiscounts() {
        val rows = listOf(
            JSONObject().put("listingId", "below").put("latestPriceMinor", 10_000L)
                .put("advertisedDiscountPercent", 69.9),
            JSONObject().put("listingId", "unknown").put("latestPriceMinor", 10_000L)
        )
        assertTrue(filterPersonalProductsByDiscountBand(rows, "70_75").isEmpty())
        assertEquals(setOf("below", "unknown"),
            filterPersonalProductsByDiscountBand(rows, "ALL").map { it.optString("listingId") }.toSet())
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

    @Test
    fun offerSortingOrdersPriceInBothDirectionsAndKeepsUnknownPricesLast() {
        val rows = listOf(
            JSONObject().put("listingKey", "mid").put("latestPriceMinor", 5000L),
            JSONObject().put("listingKey", "high").put("latestPriceMinor", 9000L),
            JSONObject().put("listingKey", "low").put("latestPriceMinor", 1200L),
            JSONObject().put("listingKey", "unknown")
        )

        assertEquals(listOf("low", "mid", "high", "unknown"),
            sortPersonalProducts(rows, "PRICE_ASC").map { it.optString("listingKey") })
        assertEquals(listOf("high", "mid", "low", "unknown"),
            sortPersonalProducts(rows, "PRICE_DESC").map { it.optString("listingKey") })
    }

    @Test
    fun offerSortingOrdersDiscountsInBothDirectionsAndKeepsUnknownLast() {
        val rows = listOf(
            JSONObject().put("listingKey", "medium").put("latestPriceMinor", 5000L).put("advertisedDiscountPercent", 50.0),
            JSONObject().put("listingKey", "high").put("latestPriceMinor", 5000L).put("advertisedDiscountPercent", 90.0),
            JSONObject().put("listingKey", "low").put("latestPriceMinor", 5000L).put("advertisedDiscountPercent", 10.0),
            JSONObject().put("listingKey", "unknown").put("latestPriceMinor", 5000L)
        )

        assertEquals(listOf("high", "medium", "low", "unknown"),
            sortPersonalProducts(rows, "DISCOUNT_DESC").map { it.optString("listingKey") })
        assertEquals(listOf("low", "medium", "high", "unknown"),
            sortPersonalProducts(rows, "DISCOUNT_ASC").map { it.optString("listingKey") })
    }

    @Test
    fun offerSortingUsesDiscoveryTimeAndKeepsMissingDatesLast() {
        val rows = listOf(
            JSONObject().put("listingKey", "older").put("firstSeenAt", "2026-12-20T10:00:00Z"),
            JSONObject().put("listingKey", "newer").put("firstSeenAt", "2026-12-22T10:00:00Z"),
            JSONObject().put("listingKey", "oldest").put("personalFirstSeenAt", "2026-12-18T10:00:00Z"),
            JSONObject().put("listingKey", "unknown")
        )

        assertEquals(listOf("newer", "older", "oldest", "unknown"),
            sortPersonalProducts(rows, "TIME_DESC").map { it.optString("listingKey") })
        assertEquals(listOf("oldest", "older", "newer", "unknown"),
            sortPersonalProducts(rows, "TIME_ASC").map { it.optString("listingKey") })
    }

}
