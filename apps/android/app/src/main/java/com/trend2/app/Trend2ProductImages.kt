package com.trend2.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.util.LruCache
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.URL
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

internal data class ProductImageLoadResult(
    val bitmap: Bitmap?,
    val code: String,
    val sourceHost: String? = null,
    val attemptedSources: Int = 0
)

/** Classifies the underlying failure without exposing image URLs or seller data. */
internal fun classifyProductImageFailure(stage: String, error: Throwable): String {
    var root = error
    while (root.cause != null && root.cause !== root) root = root.cause!!
    val kind = when (root) {
        is UnknownHostException -> "DNS_UNAVAILABLE"
        is java.net.SocketTimeoutException -> "TIMEOUT"
        is SSLHandshakeException -> "TLS_HANDSHAKE"
        is SSLException -> "TLS"
        is ConnectException -> "CONNECTION"
        is IOException -> "IO_" + root.javaClass.simpleName.uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9_]"), "").take(32)
        else -> "OTHER_" + root.javaClass.simpleName.uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9_]"), "").take(32)
    }
    return "NETWORK_" + stage.uppercase(Locale.US) + "_" + kind
}

/** One guarded image loader shared by Compose cards, launcher widgets and notifications. */
internal object Trend2ProductImages {
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val TARGET_MAX_DIMENSION = 960
    private const val MAX_CONCURRENT_DOWNLOADS = 4
    private val imageLoadPermits = Semaphore(MAX_CONCURRENT_DOWNLOADS, true)
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private fun isTrusted(url: URL): Boolean =
        ProductImageSourcePolicy.normalize(url.toExternalForm()) != null

    fun load(rawUrl: String?): Bitmap? = loadFirst(listOfNotNull(rawUrl))

    fun loadFirst(rawUrls: List<String>): Bitmap? = loadFirstWithDiagnostics(rawUrls).bitmap

    /**
     * Requests image variants with an Android-compatible HTTP client, bounded redirects,
     * retries on recoverable connection failures, and safe failure classification.
     */
    fun loadFirstWithDiagnostics(rawUrls: List<String>): ProductImageLoadResult {
        val candidates = ProductImageSourcePolicy.prioritize(rawUrls)
        if (candidates.isEmpty()) return ProductImageLoadResult(null, "NO_VALID_IMAGE_URL", attemptedSources = 0)
        imageLoadPermits.acquireUninterruptibly()
        try {
            var last = ProductImageLoadResult(null, "IMAGE_LOAD_FAILED")
            candidates.forEachIndexed { index, candidate ->
                val result = loadSingle(candidate)
                if (result.bitmap != null) return result.copy(attemptedSources = index + 1)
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
            if (!isTrusted(current)) {
                return ProductImageLoadResult(null, "REDIRECT_HOST_BLOCKED", current.host)
            }
            var stage = "CONNECT"
            try {
                val request = Request.Builder()
                    .url(current)
                    .get()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android; Mobile) AppleWebKit/537.36 " +
                            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Referer", "https://www.trendyol.com/")
                    .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8")
                    .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
                    .header("Cache-Control", "no-cache")
                    .build()

                stage = "RESPONSE"
                val response = httpClient.newCall(request).execute()
                try {
                    val status = response.code
                    if (status in setOf(301, 302, 303, 307, 308)) {
                        if (hop >= MAX_REDIRECTS) {
                            return ProductImageLoadResult(null, "REDIRECT_LIMIT", current.host)
                        }
                        val location = response.header("Location")
                            ?: return ProductImageLoadResult(null, "REDIRECT_LOCATION_MISSING", current.host)
                        current = runCatching { URL(current, location) }.getOrNull()
                            ?: return ProductImageLoadResult(null, "REDIRECT_URL_INVALID", current.host)
                        continue
                    }
                    if (status !in 200..299) {
                        return ProductImageLoadResult(null, "HTTP_$status", current.host)
                    }

                    val body = response.body
                        ?: return ProductImageLoadResult(null, "EMPTY_IMAGE_BODY", current.host)
                    val contentType = body.contentType()?.toString()?.substringBefore(';')?.trim()?.lowercase().orEmpty()
                    val supported = contentType.isBlank() || contentType in setOf(
                        "image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif",
                        "image/avif", "application/octet-stream"
                    )
                    if (!supported) {
                        return ProductImageLoadResult(null, "UNSUPPORTED_CONTENT_TYPE", current.host)
                    }
                    if (body.contentLength() > MAX_BYTES) {
                        return ProductImageLoadResult(null, "IMAGE_TOO_LARGE", current.host)
                    }

                    stage = "BODY"
                    val output = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_BYTES) {
                                return ProductImageLoadResult(null, "IMAGE_TOO_LARGE", current.host)
                            }
                            output.write(buffer, 0, count)
                        }
                    }
                    val bytes = output.toByteArray()
                    if (bytes.isEmpty()) {
                        return ProductImageLoadResult(null, "EMPTY_IMAGE_BODY", current.host)
                    }

                    stage = "DECODE"
                    val bitmap = decodeImage(bytes, contentType)
                        ?: return ProductImageLoadResult(null, "IMAGE_DECODE_FAILED", current.host)
                    cache.put(cacheKey, bitmap)
                    return ProductImageLoadResult(bitmap, "LOADED", current.host)
                } finally {
                    response.close()
                }
            } catch (error: Exception) {
                return ProductImageLoadResult(
                    null,
                    classifyProductImageFailure(stage, error),
                    current.host
                )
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
                (bounds.outWidth.toLong() / inSampleSize) * (bounds.outHeight.toLong() / inSampleSize) > 900_000L
            ) {
                inSampleSize *= 2
            }
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }
}
