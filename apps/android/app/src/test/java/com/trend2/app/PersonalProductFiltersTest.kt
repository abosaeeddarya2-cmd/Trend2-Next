package com.trend2.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
