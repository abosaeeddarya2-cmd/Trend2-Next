package com.trend2.app

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.net.URI

/**
 * Google Play identifies the official Trendyol Android package as "trendyol.com".
 * Use an explicit package-scoped HTTPS App Link so this action never falls back to
 * Trend2's own WebView or a generic search application when Trendyol is installed.
 */
internal const val TRENDYOL_ANDROID_PACKAGE = "trendyol.com"

internal enum class TrendyolProductOpenResult {
    OPENED_IN_TRENDYOL,
    OPENED_IN_BROWSER,
    INVALID_PRODUCT_URL,
    NO_HANDLER_AVAILABLE
}

/** Accept the same product URL shape as the Trendyol scanner; reject search/category URLs. */
internal fun normalizeTrendyolProductUrl(rawUrl: String?): String? {
    val raw = rawUrl?.trim().orEmpty()
    if (raw.isBlank()) return null
    return runCatching {
        val uri = URI(raw)
        val host = uri.host?.lowercase() ?: return@runCatching null
        val trustedHost = host == "trendyol.com" || host == "www.trendyol.com"
        val isProductPath = Regex("-p-\\d+", RegexOption.IGNORE_CASE).containsMatchIn(uri.path.orEmpty())
        if (uri.scheme != "https" || !trustedHost || uri.userInfo != null || !isProductPath) {
            null
        } else {
            uri.toASCIIString().substringBefore('#')
        }
    }.getOrNull()
}

/** Prefer the canonical product URL emitted by the scanner and persisted in Room. */
internal fun resolveTrendyolProductUrl(item: JSONObject): String? {
    val candidates = listOf(
        item.optString("productUrl"),
        item.optString("url"),
        item.optString("canonicalUrl"),
        item.optString("product_url"),
        item.optString("productURL")
    )
    return candidates.firstNotNullOfOrNull(::normalizeTrendyolProductUrl)
}

/**
 * Open the product in the official Trendyol app first. A regular browser is only a
 * deliberate fallback when the Trendyol App Link cannot be handled on this device.
 */
internal fun openTrendyolProduct(context: Context, item: JSONObject): TrendyolProductOpenResult {
    val productUrl = resolveTrendyolProductUrl(item)
        ?: return TrendyolProductOpenResult.INVALID_PRODUCT_URL
    val uri = Uri.parse(productUrl)
    val newTaskFlag = if (context !is Activity) Intent.FLAG_ACTIVITY_NEW_TASK else 0
    val appIntent = Intent(Intent.ACTION_VIEW, uri)
        .setPackage(TRENDYOL_ANDROID_PACKAGE)
        .addFlags(newTaskFlag)

    try {
        context.startActivity(appIntent)
        return TrendyolProductOpenResult.OPENED_IN_TRENDYOL
    } catch (_: ActivityNotFoundException) {
        // Trendyol is not installed or this URL is not registered by the installed version.
    } catch (_: SecurityException) {
        // Continue with the user-visible browser fallback; never silently open Trend2 search.
    }

    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(newTaskFlag))
        TrendyolProductOpenResult.OPENED_IN_BROWSER
    } catch (_: ActivityNotFoundException) {
        TrendyolProductOpenResult.NO_HANDLER_AVAILABLE
    } catch (_: SecurityException) {
        TrendyolProductOpenResult.NO_HANDLER_AVAILABLE
    }
}
