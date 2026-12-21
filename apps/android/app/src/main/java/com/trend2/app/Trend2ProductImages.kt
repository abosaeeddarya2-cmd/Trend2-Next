package com.trend2.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore

internal data class ProductImageLoadResult(
    val bitmap: Bitmap?,
    val code: String,
    val sourceHost: String? = null,
    val attemptedSources: Int = 0
)

/** One guarded image loader shared by Compose cards, launcher widgets and notifications. */
internal object Trend2ProductImages {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val TARGET_MAX_DIMENSION = 640
    private const val MAX_CONCURRENT_DOWNLOADS = 4
    private val imageLoadPermits = Semaphore(MAX_CONCURRENT_DOWNLOADS, true)
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private fun isTrusted(url: URL): Boolean =
        ProductImageSourcePolicy.normalize(url.toExternalForm()) != null

    fun load(rawUrl: String?): Bitmap? = loadFirst(listOfNotNull(rawUrl))

    fun loadFirst(rawUrls: List<String>): Bitmap? = loadFirstWithDiagnostics(rawUrls).bitmap

    /**
     * Attempts all safe image variants, preferring a resized candidate suitable for the
     * half-width Android offers card. The diagnostic code is returned to the app log when
     * every candidate fails; no image URLs or seller data are logged.
     */
    fun loadFirstWithDiagnostics(rawUrls: List<String>): ProductImageLoadResult {
        val candidates = ProductImageSourcePolicy.prioritize(rawUrls)
        if (candidates.isEmpty()) return ProductImageLoadResult(null, "NO_VALID_IMAGE_URL", attemptedSources = 0)
        imageLoadPermits.acquireUninterruptibly()
        try {
            var last = ProductImageLoadResult(null, "IMAGE_LOAD_FAILED")
            for (candidate in candidates) {
                val result = loadSingle(candidate)
                if (result.bitmap != null) return result.copy(attemptedSources = candidates.indexOf(candidate) + 1)
                last = result
            }
            return last.copy(attemptedSources = candidates.size)
        } finally {
            imageLoadPermits.release()
        }
    }

    private fun loadSingle(rawUrl: String): ProductImageLoadResult {
        var current = runCatching { URL(rawUrl) }.getOrNull()
            ?: return ProductImageLoadResult(null, "INVALID_URL")
        if (!isTrusted(current)) return ProductImageLoadResult(null, "URL_HOST_BLOCKED", current.host)
        val cacheKey = current.toExternalForm()
        cache.get(cacheKey)?.let { return ProductImageLoadResult(it, "CACHE_HIT", current.host) }

        for (hop in 0..MAX_REDIRECTS) {
            if (!isTrusted(current)) return ProductImageLoadResult(null, "REDIRECT_HOST_BLOCKED", current.host)
            val connection = runCatching { current.openConnection() as? HttpURLConnection }.getOrNull()
                ?: return ProductImageLoadResult(null, "CONNECTION_OPEN_FAILED", current.host)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 10_000
                connection.useCaches = true
                // Match a normal Trendyol image request. CDN hotlink rules may reject the old
                // app-specific User-Agent or a request without the storefront Referer.
                connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}; Mobile) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                )
                connection.setRequestProperty("Referer", "https://www.trendyol.com/")
                connection.setRequestProperty("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Sec-Fetch-Dest", "image")
                connection.setRequestProperty("Sec-Fetch-Mode", "no-cors")
                connection.setRequestProperty("Sec-Fetch-Site", "cross-site")
                connection.setRequestProperty(
                    "Accept",
                    if (Build.VERSION.SDK_INT >= 31) "image/avif,image/webp,image/jpeg,image/png"
                    else "image/webp,image/jpeg,image/png"
                )

                val status = connection.responseCode
                if (status in setOf(301, 302, 303, 307, 308)) {
                    if (hop >= MAX_REDIRECTS) return ProductImageLoadResult(null, "REDIRECT_LIMIT", current.host)
                    val location = connection.getHeaderField("Location")
                        ?: return ProductImageLoadResult(null, "REDIRECT_LOCATION_MISSING", current.host)
                    current = runCatching { URL(current, location) }.getOrNull()
                        ?: return ProductImageLoadResult(null, "REDIRECT_URL_INVALID", current.host)
                    continue
                }
                if (status !in 200..299) return ProductImageLoadResult(null, "HTTP_$status", current.host)
                val contentType = connection.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                val supported = contentType in setOf(
                    "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif",
                    "image/avif", "application/octet-stream"
                )
                if (!supported) return ProductImageLoadResult(
                    null, "UNSUPPORTED_CONTENT_TYPE", current.host
                )
                if (connection.contentLengthLong > MAX_BYTES) {
                    return ProductImageLoadResult(null, "IMAGE_TOO_LARGE", current.host)
                }

                val output = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_BYTES) return ProductImageLoadResult(null, "IMAGE_TOO_LARGE", current.host)
                        output.write(buffer, 0, count)
                    }
                }
                val bytes = output.toByteArray()
                if (bytes.isEmpty()) return ProductImageLoadResult(null, "EMPTY_IMAGE_BODY", current.host)
                val bitmap = decodeImage(bytes, contentType)
                    ?: return ProductImageLoadResult(null, "IMAGE_DECODE_FAILED", current.host)
                cache.put(cacheKey, bitmap)
                return ProductImageLoadResult(bitmap, "LOADED", current.host)
            } catch (error: Exception) {
                return ProductImageLoadResult(
                    null,
                    when (error) {
                        is java.net.SocketTimeoutException -> "NETWORK_TIMEOUT"
                        is java.net.UnknownHostException -> "DNS_OR_NETWORK_UNAVAILABLE"
                        else -> "NETWORK_OR_HTTP_ERROR"
                    },
                    current.host
                )
            } finally {
                connection.disconnect()
            }
        }
        return ProductImageLoadResult(null, "REDIRECT_LIMIT", current.host)
    }

    private fun decodeImage(bytes: ByteArray, contentType: String): Bitmap? {
        if (contentType == "image/avif" && Build.VERSION.SDK_INT >= 31) {
            return runCatching {
                val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val scale = minOf(
                        1.0,
                        TARGET_MAX_DIMENSION.toDouble() / maxOf(info.size.width, info.size.height).coerceAtLeast(1)
                    )
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            }.getOrNull()
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            while (bounds.outWidth / inSampleSize > TARGET_MAX_DIMENSION ||
                bounds.outHeight / inSampleSize > TARGET_MAX_DIMENSION ||
                (bounds.outWidth.toLong() / inSampleSize) * (bounds.outHeight.toLong() / inSampleSize) > 512_000L
            ) {
                inSampleSize *= 2
            }
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
