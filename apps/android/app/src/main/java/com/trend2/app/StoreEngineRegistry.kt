package com.trend2.app

import java.net.URI

internal data class StoreEngineDefinition(
    val storeId: String,
    val displayName: String,
    val assetPath: String,
    val allowedHosts: Set<String>,
    val mode: StoreEngineMode,
    val approvalState: String
)

internal enum class StoreEngineMode {
    TRENDYOL_PRODUCTION_PATH,
    LOCAL_CAPTURE_ONLY,
    BROWSE_ONLY
}

/**
 * Host recognition and per-store adapter routing.
 *
 * The Trendyol runner is deliberately not registered here: its existing WebView,
 * native bridge, retry loop and server ingestion path stay isolated and unchanged.
 */
internal object StoreEngineRegistry {
    private val builtInHosts = mapOf(
        "amazon_tr" to setOf("amazon.com.tr", "www.amazon.com.tr"),
        "hepsiburada" to setOf("hepsiburada.com", "www.hepsiburada.com"),
        "teknosa" to setOf("teknosa.com", "www.teknosa.com"),
        "mediamarkt_tr" to setOf("mediamarkt.com.tr", "www.mediamarkt.com.tr")
    )

    private val engines = mapOf(
        "amazon_tr" to StoreEngineDefinition(
            "amazon_tr", "Amazon Türkiye", "scanner/engines/amazon-tr.js",
            builtInHosts.getValue("amazon_tr"), StoreEngineMode.LOCAL_CAPTURE_ONLY, "SOURCE_APPROVAL_REQUIRED"
        ),
        "hepsiburada" to StoreEngineDefinition(
            "hepsiburada", "Hepsiburada", "scanner/engines/hepsiburada.js",
            builtInHosts.getValue("hepsiburada"), StoreEngineMode.LOCAL_CAPTURE_ONLY, "SOURCE_APPROVAL_REQUIRED"
        ),
        "teknosa" to StoreEngineDefinition(
            "teknosa", "Teknosa", "scanner/engines/teknosa.js",
            builtInHosts.getValue("teknosa"), StoreEngineMode.LOCAL_CAPTURE_ONLY, "SOURCE_APPROVAL_REQUIRED"
        ),
        "mediamarkt_tr" to StoreEngineDefinition(
            "mediamarkt_tr", "MediaMarkt Türkiye", "scanner/engines/mediamarkt-tr.js",
            builtInHosts.getValue("mediamarkt_tr"), StoreEngineMode.LOCAL_CAPTURE_ONLY, "SOURCE_APPROVAL_REQUIRED"
        )
    )

    fun definition(storeId: String): StoreEngineDefinition? = engines[storeId]

    fun localCaptureStoreIds(): Set<String> = engines.values
        .filter { it.mode == StoreEngineMode.LOCAL_CAPTURE_ONLY }
        .mapTo(linkedSetOf()) { it.storeId }

    /** Recognize a configured store by exact host membership, never by substring. */
    fun detectStoreId(rawUrl: String?, profileOrigins: Map<String, List<String>>): String? {
        val raw = rawUrl?.trim().orEmpty()
        if (raw.isBlank()) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase() != "https" || uri.userInfo != null) return null
        val host = uri.host?.lowercase()?.removeSuffix(".") ?: return null
        return profileOrigins.entries.firstOrNull { (storeId, origins) ->
            val configured = origins.mapNotNull { origin ->
                runCatching { URI(origin).host?.lowercase()?.removeSuffix(".") }.getOrNull()
            }.toSet() + builtInHosts[storeId].orEmpty()
            host in configured
        }?.key
    }

    /** Validate product links before local persistence; search URLs are not product identities. */
    fun normalizeProductUrl(storeId: String, rawUrl: String?): String? {
        val definition = engines[storeId] ?: return null
        val raw = rawUrl?.trim().orEmpty()
        if (raw.isBlank() || raw.length > 2048) return null
        return runCatching {
            val uri = URI(raw)
            val host = uri.host?.lowercase()?.removeSuffix(".") ?: return@runCatching null
            val path = uri.rawPath?.ifBlank { "/" } ?: "/"
            if (uri.scheme?.lowercase() != "https" || uri.userInfo != null ||
                host !in definition.allowedHosts || path == "/" ||
                path.lowercase() in setOf("/s", "/search", "/searchpage", "/arama", "/ara")) {
                return@runCatching null
            }
            URI("https", null, host, -1, path, uri.rawQuery, null).toASCIIString()
        }.getOrNull()
    }

    fun isLocalCaptureOnly(storeId: String): Boolean =
        engines[storeId]?.mode == StoreEngineMode.LOCAL_CAPTURE_ONLY
}
