package com.trend2.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** One guarded image loader shared by Compose cards, launcher widgets and notifications. */
internal object Trend2ProductImages {
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_REDIRECTS = 3
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private fun isTrusted(url: URL): Boolean {
        val host = url.host.lowercase()
        val trustedHost = host == "cdn.dsmcdn.com" || host.endsWith(".dsmcdn.com") ||
            host == "cdn.trendyol.com" || host.endsWith(".trendyol.com")
        return url.protocol.equals("https", ignoreCase = true) && trustedHost &&
            url.userInfo == null && url.port == -1
    }

    fun load(rawUrl: String?): Bitmap? = loadFirst(listOfNotNull(rawUrl))

    /** Tries each safe image source in order so an empty primary field cannot hide an available fallback. */
    fun loadFirst(rawUrls: List<String>): Bitmap? {
        rawUrls.distinct().forEach { raw ->
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed.length > 2048) return@forEach
            val normalized = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                else -> return@forEach
            }
            loadSingle(normalized)?.let { return it }
        }
        return null
    }

    private fun loadSingle(rawUrl: String): Bitmap? {
        var current = runCatching { URL(rawUrl) }.getOrNull() ?: return null
        if (!isTrusted(current)) return null
        val cacheKey = current.toExternalForm()
        cache.get(cacheKey)?.let { return it }

        for (hop in 0..MAX_REDIRECTS) {
            if (!isTrusted(current)) return null
            val connection = runCatching { current.openConnection() as? HttpURLConnection }.getOrNull() ?: return null
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                // Do not request AVIF: BitmapFactory is not available for AVIF on all supported API 26+ devices.
                connection.setRequestProperty("Accept", "image/webp,image/jpeg,image/png")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "Trend2-Next-Android")
                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    if (hop >= MAX_REDIRECTS) return null
                    val location = connection.getHeaderField("Location") ?: return null
                    current = runCatching { URL(current, location) }.getOrNull() ?: return null
                    continue
                }
                if (status !in 200..299) return null
                val contentType = connection.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                if (contentType !in setOf("image/jpeg", "image/png", "image/webp", "application/octet-stream") ||
                    connection.contentLengthLong > MAX_BYTES) return null
                val output = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(8 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                }
                val bytes = output.toByteArray()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
                val options = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.RGB_565
                    while (bounds.outWidth / inSampleSize > 640 || bounds.outHeight / inSampleSize > 640 ||
                        (bounds.outWidth.toLong() / inSampleSize) * (bounds.outHeight.toLong() / inSampleSize) > 512_000L) {
                        inSampleSize *= 2
                    }
                }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
                cache.put(cacheKey, bitmap)
                return bitmap
            } catch (_: Exception) {
                return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }
}
