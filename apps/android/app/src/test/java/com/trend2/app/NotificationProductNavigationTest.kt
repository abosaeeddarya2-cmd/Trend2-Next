package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotificationProductNavigationTest {
    private val origins = listOf("https://www.trendyol.com", "https://www.amazon.com.tr")

    @Test
    fun acceptsHttpsProductUrlsOnConfiguredStoreDomains() {
        assertEquals(
            "https://www.trendyol.com/p/phone-p-123",
            resolveNotificationProductUrl("https://www.trendyol.com/p/phone-p-123", origins)
        )
        assertEquals(
            "https://www.amazon.com.tr/dp/B000000",
            resolveNotificationProductUrl("https://www.amazon.com.tr/dp/B000000", origins)
        )
    }

    @Test
    fun rejectsUnknownHostsAndLookalikeDomains() {
        assertNull(resolveNotificationProductUrl("https://trendyol.com.attacker.example/p/1", origins))
        assertNull(resolveNotificationProductUrl("https://unknown-store.example/p/1", origins))
    }

    @Test
    fun rejectsNonHttpsUrlsCredentialsAndNonstandardPorts() {
        assertNull(resolveNotificationProductUrl("http://www.trendyol.com/p/1", origins))
        assertNull(resolveNotificationProductUrl("https://user@www.trendyol.com/p/1", origins))
        assertNull(resolveNotificationProductUrl("https://www.trendyol.com:8443/p/1", origins))
    }

    @Test
    fun rejectsMalformedEmptyAndOversizedUrls() {
        assertNull(resolveNotificationProductUrl("", origins))
        assertNull(resolveNotificationProductUrl("not a URL", origins))
        assertNull(resolveNotificationProductUrl("https://www.trendyol.com/" + "a".repeat(2_100), origins))
    }
}
