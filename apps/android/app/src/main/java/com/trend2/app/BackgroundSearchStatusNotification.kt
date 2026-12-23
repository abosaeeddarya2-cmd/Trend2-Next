package com.trend2.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Single compact ongoing notification shared by scheduled and manual Trendyol scans. */
internal object BackgroundSearchStatusNotification {
    const val CHANNEL_ID = "trend2_background_status_v1"
    const val STATUS_NOTIFICATION_ID = 23020
    const val FOREGROUND_NOTIFICATION_ID = 23021
    private const val START_REQUEST_CODE = 23023
    private const val STOP_REQUEST_CODE = 23024
    private const val STATUS_LAST_UPDATE_KEY = "status_notification_updated_at"
    private const val REFRESH_THROTTLE_MS = 1_800L

    fun refresh(context: Context, force: Boolean = false) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        var state = BackgroundSearchScheduler.lastState(app)
        val now = System.currentTimeMillis()
        val runLease = prefs.getLong(BackgroundSearchScheduler.KEY_RUN_LEASE_UNTIL, 0L)
        val manualLease = prefs.getLong(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL, 0L)
        var stateChanged = false

        if (state == BackgroundSearchScheduler.STATE_RUNNING && runLease <= now) {
            state = if (prefs.getString(BackgroundSearchScheduler.KEY_ACTIVE_LINK_ID, "").orEmpty().isNotBlank() &&
                BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_CONTINUING
            else if (BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_SCHEDULED
            else BackgroundSearchScheduler.STATE_DISABLED
            prefs.edit().putString(BackgroundSearchScheduler.KEY_STATE, state).apply()
            stateChanged = true
        }
        if (state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING && manualLease <= now) {
            state = if (BackgroundSearchScheduler.isEnabled(app)) BackgroundSearchScheduler.STATE_SCHEDULED
            else BackgroundSearchScheduler.STATE_COMPLETED
            prefs.edit().putString(BackgroundSearchScheduler.KEY_STATE, state)
                .remove(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL).apply()
            stateChanged = true
        }

        if (!NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        val lastPosted = prefs.getLong(STATUS_LAST_UPDATE_KEY, 0L)
        if (!force && !stateChanged && now - lastPosted < REFRESH_THROTTLE_MS) return
        try {
            ensureChannel(app)
            val manager = NotificationManagerCompat.from(app)
            if (BackgroundSearchNotificationPolicy.useForegroundNotification(state, runLease, now)) {
                // A foreground-service notification is temporary and WorkManager removes it
                // when the worker exits. Do not make the persistent status notification its
                // group summary: Android may remove a group summary with its final child.
                manager.cancel(STATUS_NOTIFICATION_ID)
                manager.notify(FOREGROUND_NOTIFICATION_ID, build(app))
            } else {
                // This notification is independent of WorkManager's foreground-service
                // notification, so it remains in the drawer after a scan completes.
                manager.notify(STATUS_NOTIFICATION_ID, build(app))
            }
            prefs.edit().putLong(STATUS_LAST_UPDATE_KEY, now).apply()
        } catch (_: SecurityException) {
            // Android 13+ notification permission is independent from WorkManager execution.
        } catch (_: RuntimeException) {
            // Notification failure must never abort the scan worker.
        }
    }

    fun cancel(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).apply {
                cancel(STATUS_NOTIFICATION_ID)
                cancel(FOREGROUND_NOTIFICATION_ID)
            }
        }
    }

    internal fun buildForeground(context: Context): Notification = build(context.applicationContext)

    internal fun build(context: Context): Notification {
        ensureChannel(context)
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(BackgroundSearchScheduler.PREFS, Context.MODE_PRIVATE)
        val enabled = BackgroundSearchScheduler.isEnabled(app)
        val state = BackgroundSearchScheduler.lastState(app)
        val now = System.currentTimeMillis()
        val runLease = prefs.getLong(BackgroundSearchScheduler.KEY_RUN_LEASE_UNTIL, 0L)
        val manualLease = prefs.getLong(BackgroundSearchScheduler.KEY_MANUAL_RUN_LEASE_UNTIL, 0L)
        val running = (state == BackgroundSearchScheduler.STATE_RUNNING && runLease > now) ||
            (state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING && manualLease > now)
        val continuing = state == BackgroundSearchScheduler.STATE_CONTINUING ||
            (state == BackgroundSearchScheduler.STATE_RUNNING && runLease <= now &&
                prefs.getString(BackgroundSearchScheduler.KEY_ACTIVE_LINK_ID, "").orEmpty().isNotBlank())
        val progressJson = prefs.getString(
            if (running || continuing) BackgroundSearchScheduler.KEY_PROGRESS else BackgroundSearchScheduler.KEY_LAST_RESULT,
            null
        )
        val counts = runCatching { JSONObject(progressJson ?: "{}") }.getOrDefault(JSONObject())
        val scanned = counts.optInt("scanned", 0).coerceAtLeast(0)
        val extracted = counts.optInt("extracted", 0).coerceAtLeast(0)
        val matched = counts.optInt("thresholdMatched", counts.optInt("qualified", 0)).coerceAtLeast(0)
        val stored = counts.optInt("stored", 0).coerceAtLeast(0)
        val newFirstSeen = counts.optInt("newlyDiscovered", 0).coerceAtLeast(0)
        val pendingAlerts = Trend2NewProductNotifications.pendingCount(app).coerceAtLeast(0)

        val lastCompletedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_RUN_AT, 0L)
        val lastStartedAt = prefs.getLong(BackgroundSearchScheduler.KEY_LAST_STARTED_AT, 0L)
        val lastRunAt = if (running || continuing) lastStartedAt.takeIf { it > 0L } ?: lastCompletedAt
            else lastCompletedAt.takeIf { it > 0L } ?: lastStartedAt
        val blockedUntil = prefs.getLong(BackgroundSearchScheduler.KEY_CHALLENGE_BLOCKED_UNTIL, 0L)
        val nextRunAt = prefs.getLong(BackgroundSearchScheduler.KEY_NEXT_RUN_AT, 0L)
            .takeIf { it > 0L }
            ?: if (enabled) lastRunAt + BackgroundSearchScheduler.intervalMinutes(app) * 60_000L else 0L
        val nextLabel = when {
            !enabled -> "غير مجدول"
            blockedUntil > now -> formatTime(blockedUntil)
            nextRunAt > now -> formatTime(nextRunAt)
            nextRunAt > 0L -> "مستحق الآن"
            else -> "بعد ${BackgroundSearchScheduler.intervalMinutes(app)} د"
        }
        val stateLabel = when {
            running && state == BackgroundSearchScheduler.STATE_MANUAL_RUNNING -> "بحث يدوي يعمل"
            running -> "يبحث الآن"
            continuing -> "يستكمل الرابط نفسه"
            !enabled -> "البحث متوقف"
            blockedUntil > now -> "متوقف مؤقتًا بسبب حماية الموقع"
            state == BackgroundSearchScheduler.STATE_FAILED -> "يحتاج إلى مراجعة"
            else -> "مفعّل وينتظر الموعد"
        }
        val title = "Trend2 · $stateLabel"
        val summary = BackgroundSearchNotificationText.metrics(scanned, matched, newFirstSeen, stored)
        val footer = BackgroundSearchNotificationText.footer(nextLabel, pendingAlerts)
        val lastRunLabel = if (lastRunAt > 0L) formatTime(lastRunAt) else "لم يبدأ بعد"
        val lastUrl = prefs.getString(BackgroundSearchScheduler.KEY_LAST_URL, null).orEmpty()
        val error = prefs.getString(BackgroundSearchScheduler.KEY_LAST_ERROR, null).orEmpty()
        val details = buildString {
            append("مستخرجة: ").append(extracted)
            append(" • آخر بحث: ").append(lastRunLabel)
            if (lastUrl.isNotBlank()) append("\nالرابط: ").append(lastUrl.take(90))
            if (error.isNotBlank() && (state == BackgroundSearchScheduler.STATE_FAILED || blockedUntil > now)) {
                append("\nالتفاصيل: ").append(error.take(100))
            }
        }

        val openIntent = PendingIntent.getActivity(
            app, STATUS_NOTIFICATION_ID,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val startIntent = actionPendingIntent(app, BackgroundSearchControlReceiver.ACTION_START_NOW, START_REQUEST_CODE)
        val stopIntent = actionPendingIntent(app, BackgroundSearchControlReceiver.ACTION_STOP_SEARCH, STOP_REQUEST_CODE)

        val compact = RemoteViews(app.packageName, R.layout.trend2_notification_compact).apply {
            setImageViewResource(R.id.trend2_notification_icon, R.mipmap.ic_launcher)
            setTextViewText(R.id.trend2_notification_title, title)
            setTextViewText(R.id.trend2_notification_summary, summary)
            setTextViewText(R.id.trend2_notification_footer, footer)
            setTextViewText(R.id.trend2_notification_start, BackgroundSearchNotificationText.START_COMPACT)
            setTextViewText(R.id.trend2_notification_stop, BackgroundSearchNotificationText.STOP_COMPACT)
            setOnClickPendingIntent(R.id.trend2_notification_start, startIntent)
            setOnClickPendingIntent(R.id.trend2_notification_stop, stopIntent)
            setViewVisibility(R.id.trend2_notification_stop, android.view.View.VISIBLE)
        }
        val expanded = RemoteViews(app.packageName, R.layout.trend2_notification_expanded).apply {
            setImageViewResource(R.id.trend2_notification_icon, R.mipmap.ic_launcher)
            setTextViewText(R.id.trend2_notification_title, title)
            setTextViewText(R.id.trend2_notification_summary, summary)
            setTextViewText(R.id.trend2_notification_footer, footer)
            setTextViewText(R.id.trend2_notification_details, details)
            setTextViewText(R.id.trend2_notification_start, BackgroundSearchNotificationText.START_EXPANDED)
            setTextViewText(R.id.trend2_notification_stop, BackgroundSearchNotificationText.STOP_EXPANDED)
            setOnClickPendingIntent(R.id.trend2_notification_start, startIntent)
            setOnClickPendingIntent(R.id.trend2_notification_stop, stopIntent)
            setViewVisibility(R.id.trend2_notification_stop, android.view.View.VISIBLE)
        }

        return NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .setContentIntent(openIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, BackgroundSearchControlReceiver::class.java).setAction(action).setPackage(context.packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "حالة البحث في Trend2", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "إشعار صغير وصامت يعرض حالة البحث وعدد المنتجات الجديدة ووقت الفحص التالي."
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        }
    }

    private fun formatTime(timestamp: Long): String = SimpleDateFormat("HH:mm", Locale("ar")).format(Date(timestamp))
}

internal object BackgroundSearchNotificationText {
    const val START_COMPACT = "ابدأ الآن"
    const val START_EXPANDED = "ابدأ الآن"
    const val STOP_COMPACT = "إيقاف"
    const val STOP_EXPANDED = "إيقاف"

    fun metrics(scanned: Int, matched: Int, newProducts: Int, stored: Int): String =
        "مفحوصة ${scanned.coerceAtLeast(0)} • مطابقة ${matched.coerceAtLeast(0)}\\n" +
            "جديدة ${newProducts.coerceAtLeast(0)} • محفوظة ${stored.coerceAtLeast(0)}"

    fun footer(nextRun: String, pendingAlerts: Int): String =
        "البحث القادم $nextRun • تنبيهات ${pendingAlerts.coerceAtLeast(0)}"
}

internal object BackgroundSearchNotificationPolicy {
    fun useForegroundNotification(state: String, runLeaseUntilMs: Long, nowMs: Long): Boolean =
        state == BackgroundSearchScheduler.STATE_RUNNING && runLeaseUntilMs > nowMs
}
