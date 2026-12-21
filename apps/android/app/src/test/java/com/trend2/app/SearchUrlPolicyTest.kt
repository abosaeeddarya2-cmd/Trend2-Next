package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SearchUrlPolicyTest {
    private val trendyolHosts = setOf("www.trendyol.com", "trendyol.com")

    @Test fun acceptsTrendyolSearchAndCanonicalizesHost() {
        assertEquals(
            "https://www.trendyol.com/sr?q=telefon&sst=PRICE_BY_ASC",
            SearchUrlPolicy.validate("trendyol", "https://trendyol.com/sr?q=telefon&sst=PRICE_BY_ASC#results", trendyolHosts)
        )
    }

    @Test fun acceptsHostCaseAndTrailingDotWithoutChangingQuery() {
        assertEquals(
            "https://www.trendyol.com/sr?q=tea",
            SearchUrlPolicy.validate("trendyol", "https://WWW.TRENDYOL.COM./sr?q=tea", trendyolHosts)
        )
    }

    @Test fun acceptsTrendyolCategoryRoutes() {
        assertEquals(
            "https://www.trendyol.com/kategori/elektronik",
            SearchUrlPolicy.validate("trendyol", "https://www.trendyol.com/kategori/elektronik", trendyolHosts)
        )
    }

    @Test fun rejectsProductDetailLinksFromSearchRotation() {
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://www.trendyol.com/product-p-12345", trendyolHosts)
        }
    }

    @Test fun acceptsPastedHostWithoutSchemeAndUpgradesTrustedHttpToHttps() {
        assertEquals(
            "https://www.trendyol.com/sr?q=phone",
            SearchUrlPolicy.validate("trendyol", "www.trendyol.com/sr?q=phone", trendyolHosts)
        )
        assertEquals(
            "https://www.trendyol.com/sr?q=phone",
            SearchUrlPolicy.validate("trendyol", "http://trendyol.com/sr?q=phone", trendyolHosts)
        )
    }

    @Test fun acceptsPastedHostAndSafeHttpUpgrade() {
        assertEquals(
            "https://www.trendyol.com/sr?q=phone",
            SearchUrlPolicy.validate("trendyol", "www.trendyol.com/sr?q=phone", trendyolHosts)
        )
        assertEquals(
            "https://www.trendyol.com/sr?q=phone",
            SearchUrlPolicy.validate("trendyol", "http://trendyol.com/sr?q=phone", trendyolHosts)
        )
    }

    @Test fun stripsClipboardWrappersAndAcceptsSearchAliases() {
        assertEquals(
            "https://www.trendyol.com/arama?q=telefon",
            SearchUrlPolicy.validate("trendyol", " <trendyol.com/arama?q=telefon> ", trendyolHosts)
        )
        assertEquals(
            "https://www.trendyol.com/search?q=phone",
            SearchUrlPolicy.validate("trendyol", "www.trendyol.com/search?q=phone", trendyolHosts)
        )
    }

    @Test fun rejectsMalformedAndCredentialedLinks() {
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://www.trendyol.com/space path", trendyolHosts)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://user:pass@www.trendyol.com/sr?q=x", trendyolHosts)
        }
    }

    @Test fun rejectsMismatchedHostsAndNonSearchPages() {
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://example.com/sr?q=x", trendyolHosts)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://www.trendyol.com/", trendyolHosts)
        }
    }

    @Test fun rejectsNonstandardPorts() {
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("trendyol", "https://www.trendyol.com:8443/sr?q=x", trendyolHosts)
        }
    }

    @Test fun genericStoreUsesOnlyItsOwnConfiguredHost() {
        assertEquals(
            "https://www.amazon.com/s?k=phone",
            SearchUrlPolicy.validate("amazon_tr", "https://www.amazon.com/s?k=phone", setOf("www.amazon.com"))
        )
        assertThrows(IllegalArgumentException::class.java) {
            SearchUrlPolicy.validate("amazon_tr", "https://www.trendyol.com/sr?q=x", setOf("www.amazon.com"))
        }
    }
}