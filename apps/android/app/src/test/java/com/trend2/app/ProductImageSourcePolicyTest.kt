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
