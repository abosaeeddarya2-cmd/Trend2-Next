package com.trend2.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class ProductImageSourcePolicyTest {
    @Test
    fun imageNetworkFailuresExposeDnsAndTlsCategories() {
        assertEquals(
            "NETWORK_CONNECT_DNS_UNAVAILABLE",
            classifyProductImageFailure("CONNECT", UnknownHostException("host"))
        )
        assertEquals(
            "NETWORK_RESPONSE_TLS_HANDSHAKE",
            classifyProductImageFailure("RESPONSE", SSLHandshakeException("handshake"))
        )
    }

    @Test
    fun imageDecodeArithmeticErrorsAreNotReportedAsNetworkFailures() {
        assertEquals(
            "DECODE_OTHER_ARITHMETICEXCEPTION",
            classifyProductImageFailure("DECODE", ArithmeticException("divide by zero"))
        )
    }

    @Test
    fun imageSampleSizeNeverOverflowsOrBecomesZero() {
        val sample = calculateSafeProductImageSampleSize(
            Int.MAX_VALUE, Int.MAX_VALUE, targetMaxDimension = 960, maxPixels = 900_000L
        )
        val sampleSize = sample ?: throw AssertionError("Sample size must be available for valid dimensions")
        assertTrue(sampleSize > 0)
        assertEquals(0, sampleSize and (sampleSize - 1))
        assertNull(calculateSafeProductImageSampleSize(0, 300))
        assertNull(calculateSafeProductImageSampleSize(300, -1))
    }

    @Test
    fun acceptsHttpsTrendyolCdnImagesAndProtocolRelativeSources() {
        assertEquals(
            "https://cdn.dsmcdn.com/mnresize/600/-/ty123/product/media/images/1_org_zoom.jpg",
            ProductImageSourcePolicy.normalize("//cdn.dsmcdn.com/mnresize/600/-/ty123/product/media/images/1_org_zoom.jpg")
        )
        assertEquals(
            "https://cdn.trendyol.com/images/product.png",
            ProductImageSourcePolicy.normalize("https://cdn.trendyol.com/images/product.png")
        )
    }

    @Test
    fun rejectsInsecureHostsAndTrendyolStaticAssets() {
        assertNull(ProductImageSourcePolicy.normalize("http://cdn.dsmcdn.com/mnresize/600/-/product.jpg"))
        assertNull(ProductImageSourcePolicy.normalize("https://example.com/product.jpg"))
        assertNull(ProductImageSourcePolicy.normalize("https://cdn.dsmcdn.com/sfweb/logo.png"))
        assertNull(ProductImageSourcePolicy.normalize("https://cdn.dsmcdn.com/sfx/icons/basket.png"))
    }

    @Test
    fun rejectsTrendyolCampaignBadgeArtworkEvenWhenServedFromProductCdnPaths() {
        assertNull(ProductImageSourcePolicy.normalize(
            "https://cdn.dsmcdn.com/mnresize/600/-/ty123/product/media/images/avantajli-urun-badge.png"
        ))
        assertNull(ProductImageSourcePolicy.normalize(
            "https://cdn.dsmcdn.com/ty123/product/media/images/campaign-badge.webp"
        ))
        assertEquals(
            "https://cdn.dsmcdn.com/ty123/product/media/images/campaign-logo-print-shirt.webp",
            ProductImageSourcePolicy.normalize(
                "https://cdn.dsmcdn.com/ty123/product/media/images/campaign-logo-print-shirt.webp"
            )
        )
        assertEquals(
            "https://cdn.dsmcdn.com/mnresize/600/-/ty123/product/media/images/bliss-knit-blouse.jpg",
            ProductImageSourcePolicy.normalize(
                "https://cdn.dsmcdn.com/mnresize/600/-/ty123/product/media/images/bliss-knit-blouse.jpg"
            )
        )
    }

    @Test
    fun prefersCardSizedResizedImageBeforeTinyThumbnailAndOriginal() {
        val tiny = "https://cdn.dsmcdn.com/mnresize/128/192/ty1/product/media/1.jpg"
        val medium = "https://cdn.dsmcdn.com/mnresize/400/-/ty1/product/media/1.jpg"
        val ideal = "https://cdn.dsmcdn.com/mnresize/600/-/ty1/product/media/1.jpg"
        val original = "https://cdn.dsmcdn.com/ty1/product/media/1_org_zoom.jpg"

        val ordered = ProductImageSourcePolicy.prioritize(listOf(tiny, original, medium, ideal, ideal))

        assertEquals(listOf(ideal, medium, tiny, original), ordered)
    }

    @Test
    fun limitsCandidateCountAndDeduplicatesUrls() {
        val candidates = (1..12).map {
            "https://cdn.dsmcdn.com/mnresize/${it * 100}/-/ty1/product/media/$it.jpg"
        }
        val result = ProductImageSourcePolicy.prioritize(candidates + candidates.first())

        assertEquals(8, result.size)
        assertEquals(result.size, result.distinct().size)
        assertTrue(result.all { it.startsWith("https://cdn.dsmcdn.com/") })
    }
}
