package com.trend2.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrendyolProductNavigationTest {
    @Test
    fun acceptsOnlyHttpsTrendyolProductDetailUrls() {
        assertEquals(
            "https://www.trendyol.com/brand/product-name-p-123456",
            normalizeTrendyolProductUrl("https://www.trendyol.com/brand/product-name-p-123456#reviews")
        )
        assertEquals(
            "https://trendyol.com/-p-987654?boutiqueId=61&merchantId=42",
            normalizeTrendyolProductUrl("https://trendyol.com/-p-987654?boutiqueId=61&merchantId=42")
        )
    }

    @Test
    fun rejectsSearchPagesInsecureUrlsAndLookalikeHosts() {
        assertNull(normalizeTrendyolProductUrl("https://www.trendyol.com/sr?q=shirt"))
        assertNull(normalizeTrendyolProductUrl("https://www.trendyol.com/"))
        assertNull(normalizeTrendyolProductUrl("http://www.trendyol.com/brand/product-p-123"))
        assertNull(normalizeTrendyolProductUrl("https://trendyol.com.evil.example/brand/product-p-123"))
        assertNull(normalizeTrendyolProductUrl("https://attacker-trendyol.com/brand/product-p-123"))
        assertNull(normalizeTrendyolProductUrl("https://example.com/brand/product-p-123"))
        assertNull(normalizeTrendyolProductUrl("https://user:pass@www.trendyol.com/brand/product-p-123"))
    }

    @Test
    fun prefersScannerCanonicalProductUrlAndFallsBackToRoomUrl() {
        val item = JSONObject()
            .put("productUrl", "https://www.trendyol.com/brand/item-p-100")
            .put("url", "https://www.trendyol.com/sr?query=wrong")
        assertEquals(
            "https://www.trendyol.com/brand/item-p-100",
            resolveTrendyolProductUrl(item)
        )

        val legacyItem = JSONObject()
            .put("productUrl", "https://www.trendyol.com/sr?query=wrong")
            .put("url", "https://www.trendyol.com/brand/legacy-p-200")
        assertEquals(
            "https://www.trendyol.com/brand/legacy-p-200",
            resolveTrendyolProductUrl(legacyItem)
        )
    }

    @Test
    fun usesTheOfficialGooglePlayPackageForDirectAppRouting() {
        assertEquals("trendyol.com", TRENDYOL_ANDROID_PACKAGE)
    }
}
