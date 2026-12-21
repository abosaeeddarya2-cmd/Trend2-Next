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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Immediate, on-device notifications for products inserted for the first time by a visible scan. */
internal object Trend2NewProductNotifications {
    private const val PREFS = "trend2_notification_state"
    private const val PENDING_KEY = "pending_new_products_json"
    private const val RECENTLY_NOTIFIED_KEY = "recent_local_notified_listing_keys"
    private const val CHANNEL_ID = "trend2_personal_product_updates"
    private const val MAX_PENDING = 40
    private const val MAX_SUMMARIES = 5

    fun notifyDiscovered(context: Context, products: JSONArray?) {
        if (products == null || products.length() == 0) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", true)) return

        val pending = LinkedHashMap<String, JSONObject>()
        val existing = runCatching { JSONArray(prefs.getString(PENDING_KEY, "[]")) }.getOrNull() ?: JSONArray()
        for (index in 0 until existing.length()) {
            val item = existing.optJSONObject(index) ?: continue
            val key = item.optString("listingKey")
            if (key.isNotBlank()) pending[key] = JSONObject(item.toString())
        }
        for (index in 0 until products.length()) {
            val item = products.optJSONObject(index) ?: continue
            val key = item.optString("listingKey")
            if (key.isNotBlank()) pending[key] = JSONObject(item.toString())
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
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", true)) return false
        val pending = runCatching { JSONArray(prefs.getString(PENDING_KEY, "[]")) }.getOrNull() ?: JSONArray()
        if (pending.length() == 0) return true

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "تنبيهات المنتجات والأسعار", NotificationManager.IMPORTANCE_DEFAULT)
            )
            if (manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) return false

        val summaries = ArrayList<String>(MAX_SUMMARIES)
        for (index in 0 until minOf(pending.length(), MAX_SUMMARIES)) {
            val item = pending.optJSONObject(index) ?: continue
            val title = item.optString("title").ifBlank { "منتج جديد" }.take(80)
            val priceMinor = item.optLong("currentPriceMinor", 0L)
            val currency = item.optString("currency", "TRY")
            val price = if (priceMinor > 0L) String.format(Locale.US, "%.2f %s", priceMinor / 100.0, currency)
                else "السعر غير متاح"
            summaries += "• $title — $price"
        }
        val count = pending.length()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context, 22010, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Trend2: تم العثور على منتجات جديدة")
            .setContentText("تم اكتشاف $count منتج جديد أثناء الفحص")
            .setStyle(NotificationCompat.BigTextStyle().bigText(summaries.joinToString("\n")))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(
                (System.currentTimeMillis() % 100_000L).toInt() + 22_000, notification
            )
            prefs.edit().remove(PENDING_KEY).commit()
        } catch (_: SecurityException) {
            false
        }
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

    fun clearPending(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(PENDING_KEY).apply()
    }
}
