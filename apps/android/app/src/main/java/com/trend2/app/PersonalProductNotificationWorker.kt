package com.trend2.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Checks observations already saved by the server. It never opens Trendyol or runs a browser scan.
 * Android may defer this periodic work due to battery and background execution policies.
 */
internal class PersonalProductNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val state = applicationContext.getSharedPreferences(STATE_PREFS, Context.MODE_PRIVATE)
        if (!state.getBoolean("enabled", true)) return@withContext Result.success()

        val base = applicationContext.getSharedPreferences("trend2_server", Context.MODE_PRIVATE)
            .getString("base", "").orEmpty()
        val token = DeviceTokenVault(applicationContext).load()
        if (base.isBlank() || token.isNullOrBlank()) return@withContext Result.success()

        try {
            val lastCheckedAt = state.getLong("last_checked_at", 0L)
            val now = System.currentTimeMillis()
            var updatedCount = 0
            val notificationProducts = JSONArray()
            val locallyNotified = Trend2NewProductNotifications.recentlyNotifiedListingKeys(applicationContext)
            var cursor: String? = null
            val seenCursors = mutableSetOf<String>()

            while (!isStopped) {
                val cursorSuffix = if (cursor.isNullOrBlank()) "" else
                    "&cursor=" + java.net.URLEncoder.encode(cursor, "UTF-8")
                val page = apiRequest(
                    base,
                    "/api/v1/my-products?status=all&limit=100$cursorSuffix",
                    "GET",
                    token
                )
                val rows = page.optJSONArray("listings") ?: JSONArray()
                for (index in 0 until rows.length()) {
                    val item = rows.optJSONObject(index) ?: continue
                    val notificationDue = isPersonalProductNotificationDue(
                        firstSeenAt = item.optString("firstSeenAt"),
                        lastCheckedAt = lastCheckedAt,
                        alertCycleNumber = item.optInt("latestAlertCycleNumber", 0),
                        latestAlertAt = item.optString("latestAlertAt"),
                        latestAlertType = item.optString("latestAlertType"),
                        alreadyNotifiedLocally = item.optString("listingKey") in locallyNotified
                    )
                    if (notificationDue) {
                        updatedCount += 1
                        val currentPrice = item.optLong("latestPriceMinor", 0L)
                        val notificationItem = JSONObject(item.toString())
                            .put("currentPriceMinor", currentPrice)
                            .put("previousPriceMinor", item.optLong("previousPriceMinor", 0L))
                            .put("referencePriceMinor", item.optLong("referencePriceMinor", 0L))
                            .put("discountPercent", when {
                                item.optDouble("calculatedDiscountPercent", -1.0) in 1.0..100.0 -> item.optDouble("calculatedDiscountPercent")
                                item.optDouble("advertisedDiscountPercent", -1.0) in 1.0..100.0 -> item.optDouble("advertisedDiscountPercent")
                                else -> -1.0
                            })
                        notificationProducts.put(notificationItem)
                    }
                }

                val next = if (page.isNull("nextCursor")) null else
                    page.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
                if (next == null) break
                if (!seenCursors.add(next)) error("PERSONAL_NOTIFICATION_CURSOR_REPEATED")
                cursor = next
            }

            if (isStopped) return@withContext Result.retry()
            // A first successful run establishes a baseline instead of notifying the entire archive.
            if (lastCheckedAt > 0L && updatedCount > 0) {
                // Do not advance the checkpoint while notifications are blocked; the next run retries these events.
                if (!canNotify()) return@withContext Result.success()
                // Reuse the immediate discovery pipeline so periodic repeat-drop alerts also
                // include the product image, discount badge and previous/new price pair.
                Trend2NewProductNotifications.notifyDiscovered(applicationContext, notificationProducts)
            }
            // Advance only after all pages were read successfully and any due notification was posted.
            check(state.edit().putLong("last_checked_at", now).commit()) {
                "PERSONAL_NOTIFICATION_CHECKPOINT_SAVE_FAILED"
            }
            Trend2NewProductNotifications.clearRecentlyNotifiedListingKeys(applicationContext)
            Result.success()
        } catch (error: Exception) {
            val message = error.message.orEmpty()
            if (message.contains("HTTP_401") || message.contains("HTTP_403") ||
                message.contains("UNAUTHORIZED") || message.contains("DEVICE_NOT_PAIRED")) {
                Result.success()
            } else {
                Result.retry()
            }
        }
    }

    private fun canNotify(): Boolean {
        if (!NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        return Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun postSummaryNotification(count: Int, summaries: List<String>) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تنبيهات المنتجات والأسعار", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val details = summaries.joinToString("\n")
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Trend2: تحديثات منتجاتك")
            .setContentText("$count تحديث جديد في مكتبتك")
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(NOTIFICATION_ID, notification)
    }

    private fun formatSummary(item: JSONObject): String {
        val title = item.optString("title").ifBlank { "منتج جديد" }.take(90)
        val current = item.optLong("latestPriceMinor", 0L)
        val previous = item.optLong("previousPriceMinor", 0L)
        val currency = item.optString("currency", "TRY")
        val price = if (current > 0L) String.format(Locale.US, "%.2f %s", current / 100.0, currency)
            else "السعر غير متاح"
        val kind = if (previous > current && current > 0L) "انخفاض سعر" else "منتج أو تحديث جديد"
        return "$kind: $title — $price"
    }

    companion object {
        private const val STATE_PREFS = "trend2_notification_state"
        private const val CHANNEL_ID = "trend2_personal_product_updates"
        private const val NOTIFICATION_ID = 21021
        private const val MAX_SUMMARIES = 5
    }
}
