package com.trend2.app

import java.net.URI
import java.util.Locale

/** Only product URLs on a configured store origin may be opened from a notification. */
internal fun resolveNotificationProductUrl(rawUrl: String, allowedOrigins: Collection<String>): String? {
    val raw = rawUrl.trim()
    if (raw.isBlank() || raw.length > 2_048) return null
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (uri.userInfo != null || uri.host.isNullOrBlank() || uri.rawPath.isNullOrBlank()) return null
    if (uri.port != -1 && uri.port != 443) return null

    val host = uri.host.lowercase(Locale.ROOT)
    val allowedHosts = allowedOrigins.mapNotNull { origin ->
        runCatching { URI(origin).host?.lowercase(Locale.ROOT) }.getOrNull()
    }
    val allowed = allowedHosts.any { allowed ->
        host == allowed || host.endsWith(".$allowed")
    }
    return uri.toASCIIString().takeIf { allowed }
}
