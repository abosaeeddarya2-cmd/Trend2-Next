package com.trend2.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Immediate, on-device notifications for products inserted for the first time by a visible scan. */
internal object Trend2NewProductNotifications {
    private const val PREFS = "trend2_notification_state"
    private const val PENDING_KEY = "pending_new_products_json"
    private const val RECENTLY_NOTIFIED_KEY = "recent_local_notified_listing_keys"
    private const val CHANNEL_ID = "trend2_personal_product_updates"
    private const val SUMMARY_NOTIFICATION_ID = 22010
    private const val NOTIFICATION_GROUP = "trend2_discovered_products"
    private const val MAX_PENDING = 1_000
    private const val MAX_SUMMARIES = 5
    private const val LAST_DELIVERY_ERROR_KEY = "last_delivery_error"
    private const val LAST_DELIVERY_SUCCESS_KEY = "last_delivery_success_at"
    private const val TAG = "Trend2ProductNotifications"

    fun notifyDiscovered(context: Context, products: JSONArray?) {
        if (products == null || products.length() == 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", true)) return

        val pending = LinkedHashMap<String, JSONObject>()
        val existing = runCatching { JSONArray(prefs.getString(PENDING_KEY, "[]")) }.getOrNull() ?: JSONArray()
        for (index in 0 until existing.length()) {
            val item = existing.optJSONObject(index) ?: continue
            val key = item.optString("listingKey")
            if (key.isNotBlank()) pending[key] = notificationRecord(item)
        }
        for (index in 0 until products.length()) {
            val item = products.optJSONObject(index) ?: continue
            val key = item.optString("listingKey")
            if (key.isNotBlank()) pending[key] = notificationRecord(item)
        }
        val queued = JSONArray()
        pending.values.toList().takeLast(MAX_PENDING).forEach { queued.put(it) }
        val recent = runCatching { JSONArray(prefs.getString(RECENTLY_NOTIFIED_KEY, "[]")) }.getOrNull() ?: JSONArray()
        val recentKeys = LinkedHashSet<String>()
        for (index in 0 until recent.length()) recent.optString(index).takeIf { it.isNotBlank() }?.let(recentKeys::add)
        for (index in 0 until products.length()) {
            products.optJSONObject(index)?.optString("listingKey")?.takeIf { it.isNotBlank() }?.let(recentKeys::add)
        }
        val recentJson = JSONArray()
        recentKeys.toList().takeLast(1_000).forEach { recentJson.put(it) }
        if (!prefs.edit().putString(PENDING_KEY, queued.toString())
                .putString(RECENTLY_NOTIFIED_KEY, recentJson.toString()).commit()) return
        flushPending(context)
    }

    /** Keeps unsent discoveries until Android grants permission and the channel is not blocked. */
    fun flushPending(context: Context): Boolean {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", true)) {
            recordDeliveryFailure(prefs, "PRODUCT_NOTIFICATIONS_DISABLED_BY_USER")
            return false
        }
        val pending = runCatching { JSONArray(prefs.getString(PENDING_KEY, "[]")) }.getOrNull() ?: JSONArray()
        if (pending.length() == 0) return true

        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تنبيهات المنتجات والأسعار", NotificationManager.IMPORTANCE_DEFAULT)
            )
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) {
                recordDeliveryFailure(prefs, "PRODUCT_NOTIFICATION_CHANNEL_BLOCKED")
                return false
            }
        }
        if (!NotificationManagerCompat.from(appContext).areNotificationsEnabled()) {
            recordDeliveryFailure(prefs, "APP_NOTIFICATIONS_DISABLED")
            return false
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {
            recordDeliveryFailure(prefs, "POST_NOTIFICATIONS_PERMISSION_DENIED")
            return false
        }

        val items = (0 until pending.length()).mapNotNull { pending.optJSONObject(it) }
        if (items.isEmpty()) {
            prefs.edit().remove(PENDING_KEY).commit()
            return true
        }
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext, SUMMARY_NOTIFICATION_ID, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val summaryLines = items.take(MAX_SUMMARIES).map(::formatProductSummary)
        val summaryStyle = NotificationCompat.InboxStyle()
        summaryLines.forEach { summaryStyle.addLine(it) }
        summaryStyle.setSummaryText("Trend2 · ${items.size} منتجًا جديدًا")
        try {
            NotificationManagerCompat.from(appContext).notify(
                SUMMARY_NOTIFICATION_ID,
                NotificationCompat.Builder(appContext, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                    .setContentTitle("Trend2: تم العثور على ${items.size} منتجات جديدة")
                    .setContentText("افتح الإشعارات لعرض صورة وسعر كل منتج")
                    .setStyle(summaryStyle)
                    .setGroup(NOTIFICATION_GROUP)
                    .setGroupSummary(true)
                    .setContentIntent(pendingIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setOnlyAlertOnce(true)
                    .build()
            )
            items.forEach { item ->
                val listingKey = item.optString("listingKey")
                val title = item.optString("title").ifBlank { "منتج جديد" }.take(64)
                val content = formatProductContent(item)
                val notificationId = notificationIdFor(listingKey)
                val productPendingIntent = productPendingIntent(appContext, item, notificationId)
                val child = NotificationCompat.Builder(appContext, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                    .setContentTitle("Trend2 · $title")
                    .setContentText(content)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(formatProductSummary(item)))
                    .setGroup(NOTIFICATION_GROUP)
                    .setContentIntent(productPendingIntent)
                    .setAutoCancel(true)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setOnlyAlertOnce(true)
                    .build()
                NotificationManagerCompat.from(appContext).notify(notificationId, child)
                val imageUrls = productImageCandidates(item)
                if (imageUrls.isNotEmpty()) {
                    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                        val bitmap = Trend2ProductImages.loadFirst(imageUrls) ?: return@launch
                        val imageNotification = buildPictureNotification(
                            appContext, productPendingIntent, title, content, formatProductSummary(item), bitmap
                        )
                        runCatching { NotificationManagerCompat.from(appContext).notify(notificationId, imageNotification) }
                    }
                }
            }
            prefs.edit().remove(PENDING_KEY)
                .putLong(LAST_DELIVERY_SUCCESS_KEY, System.currentTimeMillis())
                .remove(LAST_DELIVERY_ERROR_KEY).commit()
        } catch (error: SecurityException) {
            recordDeliveryFailure(prefs, "SECURITY_EXCEPTION:" + (error.message ?: "permission denied"))
            return false
        } catch (error: RuntimeException) {
            recordDeliveryFailure(prefs, error.javaClass.simpleName + ":" + (error.message ?: "notification delivery failed"))
            return false
        }
        return true
    }

    private fun recordDeliveryFailure(prefs: android.content.SharedPreferences, reason: String) {
        prefs.edit().putString(LAST_DELIVERY_ERROR_KEY, reason.take(300)).apply()
        Log.w(TAG, reason)
    }

    /** Persist only fields required to deliver a future per-product alert; avoid storing full scan payloads. */
    private fun notificationRecord(item: JSONObject): JSONObject {
        val keys = listOf(
            "listingKey", "title", "currency", "currentPriceMinor", "previousPriceMinor",
            "referencePriceMinor", "advertisedDiscountPercent", "calculatedDiscountPercent",
            "discountPercent", "productUrl", "url", "imageUrl", "thumbnailUrl"
        )
        val result = JSONObject()
        keys.forEach { key -> if (item.has(key) && !item.isNull(key)) result.put(key, item.opt(key)) }
        listOf("imageUrls", "images").forEach { key ->
            val source = item.optJSONArray(key) ?: return@forEach
            val limited = JSONArray()
            for (index in 0 until minOf(source.length(), 3)) limited.put(source.opt(index))
            result.put(key, limited)
        }
        return result
    }

    private fun productImageCandidates(item: JSONObject): List<String> {
        val values = linkedSetOf<String>()
        listOf("imageUrl", "image_url", "thumbnailUrl", "image").forEach { key ->
            item.optString(key).takeIf { it.isNotBlank() }?.let(values::add)
        }
        listOf("imageUrls", "images").forEach { key ->
            val candidates = item.optJSONArray(key) ?: return@forEach
            for (index in 0 until candidates.length()) {
                when (val candidate = candidates.opt(index)) {
                    is String -> candidate.takeIf { it.isNotBlank() }?.let(values::add)
                    is JSONObject -> listOf("url", "src", "imageUrl", "image_url", "org", "preview", "zoom")
                        .forEach { field -> candidate.optString(field).takeIf { it.isNotBlank() }?.let(values::add) }
                }
            }
        }
        return ProductImageSourcePolicy.prioritize(values.toList())
    }

    private fun productPendingIntent(context: Context, item: JSONObject, requestCode: Int): PendingIntent {
        val productUrl = item.optString("productUrl").ifBlank {
            item.optString("url")
        }.trim()
        val listingKey = item.optString("listingKey").ifBlank { requestCode.toString() }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_PRODUCT_FROM_NOTIFICATION
            data = Uri.Builder().scheme("trend2").authority("product").appendPath(listingKey).build()
            putExtra(MainActivity.EXTRA_OPEN_PRODUCT_URL, productUrl)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationIdFor(listingKey: String): Int {
        val stableHash = (listingKey.ifBlank { "trend2-new-product" }).hashCode() and 0x7fffffff
        return 30_000 + (stableHash % 100_000_000)
    }

    private fun buildPictureNotification(
        context: Context,
        pendingIntent: PendingIntent,
        title: String,
        content: String,
        summary: String,
        bitmap: Bitmap
    ): android.app.Notification {
        val pictureStyle = NotificationCompat.BigPictureStyle()
            .bigPicture(bitmap)
            .bigLargeIcon(bitmap)
            .setBigContentTitle("Trend2 · $title")
            .setSummaryText(summary)
        // Android 12+ can promote the product picture into the collapsed notification
        // instead of keeping it as the usual small right-side large icon.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            pictureStyle.showBigPictureWhenCollapsed(true)
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Trend2 · $title")
            .setContentText(content)
            .setLargeIcon(bitmap)
            .setStyle(pictureStyle)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setGroup(NOTIFICATION_GROUP)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun visibleDiscount(item: JSONObject): Double =
        personalProductDiscountPercent(item, item.optLong("currentPriceMinor", 0L))

    private fun currencyLabel(item: JSONObject): String = when (item.optString("currency", "TRY")) {
        "TRY" -> "₺"
        else -> item.optString("currency", "TRY")
    }

    private fun formatPricePair(item: JSONObject): String {
        val current = item.optLong("currentPriceMinor", 0L)
        val old = personalProductPreviousPriceMinor(item, current)
        val currency = currencyLabel(item)
        val newText = if (current > 0L) String.format(Locale.US, "%.2f %s", current / 100.0, currency) else "السعر غير متاح"
        val oldText = if (old > current && current > 0L) String.format(Locale.US, "%.2f %s", old / 100.0, currency) else ""
        return if (oldText.isNotBlank()) "$oldText ← $newText" else newText
    }

    private fun formatProductContent(item: JSONObject): String {
        val discount = visibleDiscount(item)
        val badge = if (discount in 1.0..100.0) "🏷 خصم ${String.format(Locale.US, "%.0f", discount)}% · " else ""
        return badge + formatPricePair(item)
    }

    private fun formatProductSummary(item: JSONObject): String {
        val title = item.optString("title").ifBlank { "منتج جديد" }.take(80)
        val discount = visibleDiscount(item)
        val badge = if (discount in 1.0..100.0) "🏷 خصم ${String.format(Locale.US, "%.0f", discount)}% · " else ""
        return "• $title\n  $badge${formatPricePair(item)}"
    }

    fun recentlyNotifiedListingKeys(context: Context): Set<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(RECENTLY_NOTIFIED_KEY, "[]")
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: JSONArray()
        return buildSet {
            for (index in 0 until array.length()) array.optString(index).takeIf { it.isNotBlank() }?.let(::add)
        }
    }

    fun clearRecentlyNotifiedListingKeys(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(RECENTLY_NOTIFIED_KEY).apply()
    }

    /** Number of first-discovery alerts waiting for permission/channel availability. */
    fun pendingCount(context: Context): Int = runCatching {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PENDING_KEY, "[]")
        (JSONArray(raw ?: "[]")).length()
    }.getOrDefault(0)

    fun clearPending(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(PENDING_KEY).apply()
    }
}
