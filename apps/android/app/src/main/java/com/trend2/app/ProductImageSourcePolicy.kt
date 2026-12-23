package com.trend2.app

import java.net.URL
import kotlin.math.abs

/**
 * Shared, pure policy for product-image URLs. Prefer a resized CDN candidate close to
 * the size used by the offers card before falling back to the original full-size asset.
 */
internal object ProductImageSourcePolicy {
    private const val TARGET_WIDTH = 900

    fun normalize(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank() || value.length > 2048) return null
        val normalized = when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("https://", ignoreCase = true) -> value
            else -> return null
        }
        val parsed = runCatching { URL(normalized) }.getOrNull() ?: return null
        val host = parsed.host.lowercase()
        val trusted = host == "cdn.dsmcdn.com" || host.endsWith(".dsmcdn.com") ||
            host == "cdn.trendyol.com" || host.endsWith(".trendyol.com")
        if (!parsed.protocol.equals("https", true) || !trusted ||
            parsed.userInfo != null || parsed.port != -1) return null
        val path = parsed.path.lowercase()
        if (path.startsWith("/sfweb") || path.startsWith("/sfx/") || path.startsWith("/checkout/")) return null
        // Reject only explicit badge/banner assets. Product names can legitimately
        // contain words such as logo, star, discount or campaign; those are not evidence
        // that the image is decorative.
        val assetName = (parsed.path + "?" + (parsed.query ?: "")).lowercase()
        if (Regex("(?:product[-_]?badge|campaign[-_]?badge|promo(?:tion)?[-_]?badge|advantage[-_]?badge|avantajl[ıi][-_]?[uü]r[uü]n(?:[-_]?badge)?|campaign[-_]?banner|promo[-_]?banner)")
                .containsMatchIn(assetName)) return null
        val productPath = path.contains("/mnresize/") || path.contains("/pim/") ||
            path.contains("/product/") || path.contains("/prod/") ||
            path.matches(Regex(".*\\.(?:jpe?g|png|webp|avif|gif)$"))
        if (!productPath) return null
        return parsed.toExternalForm()
    }

    fun prioritize(candidates: List<String>): List<String> {
        val normalized = candidates.mapNotNull(::normalize).distinct()
        return normalized.withIndex()
            .sortedWith(compareBy<IndexedValue<String>> { score(it.value) }.thenBy { it.index })
            .map { it.value }
            .take(8)
    }

    private fun score(raw: String): Int {
        val path = runCatching { URL(raw).path }.getOrDefault("")
        val resizedWidth = Regex("/mnresize/(\\d+)/(?:\\d+|-)/", RegexOption.IGNORE_CASE)
            .find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (resizedWidth != null) abs(resizedWidth - TARGET_WIDTH) else 900
    }
}
