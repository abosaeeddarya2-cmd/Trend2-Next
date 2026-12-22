package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreEngineRegistryTest {
    private val profiles = mapOf(
        "trendyol" to listOf("https://www.trendyol.com", "https://trendyol.com"),
        "amazon_tr" to listOf("https://www.amazon.com.tr"),
        "hepsiburada" to listOf("https://www.hepsiburada.com"),
        "teknosa" to listOf("https://www.teknosa.com"),
        "mediamarkt_tr" to listOf("https://www.mediamarkt.com.tr")
    )

    @Test
    fun automaticallyRecognizesEachBuiltInRetailerByItsExactHost() {
        assertEquals("amazon_tr", StoreEngineRegistry.detectStoreId("https://www.amazon.com.tr/s?k=telefon", profiles))
        assertEquals("hepsiburada", StoreEngineRegistry.detectStoreId("https://www.hepsiburada.com/telefonlar", profiles))
        assertEquals("teknosa", StoreEngineRegistry.detectStoreId("https://www.teknosa.com/telefon", profiles))
        assertEquals("mediamarkt_tr", StoreEngineRegistry.detectStoreId("https://www.mediamarkt.com.tr/tr/category/telefon", profiles))
        assertEquals("trendyol", StoreEngineRegistry.detectStoreId("https://www.trendyol.com/sr?q=telefon", profiles))
    }

    @Test
    fun rejectsLookalikeHostsInsecureSchemesAndCredentials() {
        assertNull(StoreEngineRegistry.detectStoreId("https://amazon.com.tr.attacker.example/s?k=x", profiles))
        assertNull(StoreEngineRegistry.detectStoreId("https://www.hepsiburada.com.attacker.example/a", profiles))
        assertNull(StoreEngineRegistry.detectStoreId("http://www.teknosa.com/telefon", profiles))
        assertNull(StoreEngineRegistry.detectStoreId("https://user:pass@www.mediamarkt.com.tr/a", profiles))
        assertNull(StoreEngineRegistry.detectStoreId("https://unknown-retailer.example/search", profiles))
    }

    @Test
    fun eachNonTrendyolStoreHasItsOwnLocalOnlyEngineAsset() {
        val ids = listOf("amazon_tr", "hepsiburada", "teknosa", "mediamarkt_tr")
        val assets = ids.map { id ->
            val definition = StoreEngineRegistry.definition(id)!!
            assertEquals(StoreEngineMode.LOCAL_CAPTURE_ONLY, definition.mode)
            assertEquals("SOURCE_APPROVAL_REQUIRED", definition.approvalState)
            definition.assetPath
        }
        assertEquals(ids.size, assets.toSet().size)
        assertNull(StoreEngineRegistry.definition("trendyol"))
        assertEquals(ids.toSet(), StoreEngineRegistry.localCaptureStoreIds())
    }

    @Test
    fun productUrlsMustStayOnTheRetailersHostAndMustNotBeSearchPages() {
        assertEquals(
            "https://www.amazon.com.tr/dp/B0ABC12345?ref=x",
            StoreEngineRegistry.normalizeProductUrl("amazon_tr", "https://www.amazon.com.tr/dp/B0ABC12345?ref=x#reviews")
        )
        assertEquals(
            "https://www.hepsiburada.com/telefon-p-HBCV000123",
            StoreEngineRegistry.normalizeProductUrl("hepsiburada", "https://www.hepsiburada.com/telefon-p-HBCV000123")
        )
        assertNull(StoreEngineRegistry.normalizeProductUrl("amazon_tr", "https://www.amazon.com.tr/s?k=telefon"))
        assertNull(StoreEngineRegistry.normalizeProductUrl("teknosa", "https://evil.example/telefon-p-1"))
        assertNull(StoreEngineRegistry.normalizeProductUrl("mediamarkt_tr", "http://www.mediamarkt.com.tr/product"))
        assertNull(StoreEngineRegistry.normalizeProductUrl("hepsiburada", "https://www.hepsiburada.com/ara?q=x"))
    }

    @Test
    fun storeDetectionNeverChangesTheExistingTrendyolEngineRegistration() {
        assertNull(StoreEngineRegistry.definition("trendyol"))
        assertFalse(StoreEngineRegistry.localCaptureStoreIds().contains("trendyol"))
    }
}
